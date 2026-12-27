package io.github.nathanbland.passandplay.fourinarow

import io.github.nathanbland.passandplay.Player
import io.github.nathanbland.passandplay.computer.Computer
import io.github.nathanbland.passandplay.computer.Level
import io.github.nathanbland.passandplay.computer.SearchBoard
import io.github.nathanbland.passandplay.computer.Skill
import io.github.nathanbland.passandplay.computer.WIN
import io.github.nathanbland.passandplay.computer.search
import kotlin.random.Random

/*
 * The grid as bits, for both games played on it. Each column takes HEIGHT bits, bottom first, and the
 * spare top bit keeps lines from running from one column into the next.
 */
internal const val HEIGHT = ROWS + 1

/** The bottom slot of every column. */
internal val BOTTOM = (0 until COLUMNS).fold(0L) { bits, column -> bits or (1L shl (column * HEIGHT)) }

/** Every slot on the board. */
internal val FULL = BOTTOM * ((1L shl ROWS) - 1)

/** Columns, center first, as that is where most lines of four go through. */
internal val CENTER_FIRST = intArrayOf(3, 2, 4, 1, 5, 0, 6)

internal fun columnMask(column: Int): Long = ((1L shl ROWS) - 1) shl (column * HEIGHT)

/** The slot the next disc in each column that has room would land in. */
internal fun landingSlots(filled: Long): Long = (filled + BOTTOM) and FULL

internal fun hasFour(discs: Long): Boolean =
    inLine(discs, 1) || inLine(discs, HEIGHT) || inLine(discs, HEIGHT - 1) || inLine(discs, HEIGHT + 1)

private fun inLine(discs: Long, step: Int): Boolean {
    val pairs = discs and (discs shr step)
    return pairs and (pairs shr 2 * step) != 0L
}

/** Every slot, taken or not, where one more disc would give [discs] four in a row. */
internal fun winningSlots(discs: Long): Long {
    val upward = (discs shl 1) and (discs shl 2) and (discs shl 3)
    val others = slotsAlong(discs, HEIGHT) or slotsAlong(discs, HEIGHT - 1) or slotsAlong(discs, HEIGHT + 1)
    return (upward or others) and FULL
}

private fun slotsAlong(discs: Long, step: Int): Long {
    val before = (discs shl step) and (discs shl 2 * step)
    val after = (discs shr step) and (discs shr 2 * step)
    return (before and ((discs shl 3 * step) or (discs shr step))) or
        (after and ((discs shl step) or (discs shr 3 * step)))
}

/** Discs near the middle are part of more lines. */
internal fun centerWeight(discs: Long): Int =
    4 * (discs and columnMask(3)).countOneBits() + 2 * (discs and (columnMask(2) or columnMask(4))).countOneBits()

/** Spreads nearby positions over the search's table. */
internal fun mix(bits: Long): Long = bits * -0x61c8864680b583ebL

/**
 * A Four in a Row position. Player 0 is [Player.ONE]. A [sharp] player also sees the other side's
 * threats coming, and never puts a disc right under one if there's anywhere else to go.
 */
internal class FourBits(state: FourState, private val sharp: Boolean = true) : SearchBoard {
    private val discs = LongArray(2)
    private var filled = 0L
    private val firstSide = state.first.ordinal
    private val history = IntArray(COLUMNS * ROWS)
    private var count = 0
    private var won = false

    override var side = firstSide
        private set

    init {
        state.moves.forEach(::play)
    }

    override val over: Boolean get() = won || count == COLUMNS * ROWS

    override val key: Long get() = mix(discs[side] + filled + BOTTOM)

    override fun play(move: Int) {
        val slot = landingSlots(filled) and columnMask(move)
        discs[side] = discs[side] or slot
        filled = filled or slot
        won = hasFour(discs[side])
        history[count++] = move
        side = 1 - side
    }

    override fun undo() {
        val column = history[--count]
        side = 1 - side
        // The highest disc in the column is the one that went in last.
        val slot = (filled and columnMask(column)).takeHighestOneBit()
        discs[side] = discs[side] xor slot
        filled = filled xor slot
        won = false
    }

    /** Columns that would win at once for [player]. */
    fun winsFor(player: Int): IntArray = columnsOf(winningSlots(discs[player]) and landingSlots(filled))

    private fun columnsOf(slots: Long): IntArray {
        if (slots == 0L) return SearchBoard.NONE
        val columns = IntArray(slots.countOneBits())
        var found = 0
        for (column in CENTER_FIRST) if (slots and columnMask(column) != 0L) columns[found++] = column
        return columns
    }

    override fun moves(): IntArray {
        val landing = landingSlots(filled)
        val mine = winningSlots(discs[side]) and landing
        if (mine != 0L) return columnsOf(mine)
        val threats = winningSlots(discs[1 - side])
        val forced = threats and landing
        if (forced != 0L) return columnsOf(forced)
        val safe = landing and (threats shr 1).inv()
        return ordered(if (sharp && safe != 0L) safe else landing)
    }

    /** Columns that make the most threats first, then the middle ones. */
    private fun ordered(slots: Long): IntArray {
        val columns = IntArray(slots.countOneBits())
        val worth = IntArray(columns.size)
        var found = 0
        for (column in CENTER_FIRST) {
            val slot = slots and columnMask(column)
            if (slot == 0L) continue
            val threats = (winningSlots(discs[side] or slot) and (filled or slot).inv()).countOneBits()
            var at = found++
            while (at > 0 && worth[at - 1] < threats) {
                worth[at] = worth[at - 1]
                columns[at] = columns[at - 1]
                at--
            }
            worth[at] = threats
            columns[at] = column
        }
        return columns
    }

    override fun score(): Int = when {
        won -> if (side == 1) WIN else -WIN
        over -> 0
        sharp && winningSlots(discs[side]) and landingSlots(filled) != 0L -> if (side == 0) NEXT_WINS else -NEXT_WINS
        else -> worth(0) - worth(1)
    }

    /**
     * Threats count most, above all on the rows that tend to come to their owner as the board fills
     * up: the first, third and fifth for whoever started, the others for the second player.
     */
    private fun worth(player: Int): Int {
        val threats = winningSlots(discs[player]) and filled.inv()
        val rows = if (player == firstSide) ODD_ROWS else FULL xor ODD_ROWS
        return 40 * threats.countOneBits() + 60 * (threats and rows).countOneBits() + 3 * centerWeight(discs[player])
    }

    private companion object {
        val ODD_ROWS = BOTTOM * 0b010101
        const val NEXT_WINS = 50_000
    }
}

private val MEDIUM = Skill(depth = 4, noise = 25)
private val HARD = Skill(depth = COLUMNS * ROWS, nodes = 2_200_000, noise = 3)
private val EASY = Skill(depth = 1, noise = 60, slip = 0.1)
private const val EASY_BLOCKS = 0.6

internal val FourComputer: Computer<FourState> = Computer { state, level, thinking ->
    when (level) {
        Level.EASY -> {
            val board = FourBits(state, sharp = false)
            easyThreat(board, thinking.random) ?: search(board, EASY, thinking)
        }
        Level.MEDIUM -> search(FourBits(state), MEDIUM, thinking)
        Level.HARD -> search(FourBits(state), HARD, thinking)
    }
}

/** A beginner always takes a win, but only usually notices the other side's. */
private fun easyThreat(board: FourBits, random: Random): Int? =
    board.winsFor(board.side).firstOrNull()
        ?: board.winsFor(1 - board.side).firstOrNull()?.takeIf { random.nextDouble() < EASY_BLOCKS }
