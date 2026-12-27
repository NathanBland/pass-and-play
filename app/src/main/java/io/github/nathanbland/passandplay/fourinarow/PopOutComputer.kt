package io.github.nathanbland.passandplay.fourinarow

import io.github.nathanbland.passandplay.Outcome
import io.github.nathanbland.passandplay.computer.Computer
import io.github.nathanbland.passandplay.computer.Level
import io.github.nathanbland.passandplay.computer.SearchBoard
import io.github.nathanbland.passandplay.computer.Skill
import io.github.nathanbland.passandplay.computer.WIN
import io.github.nathanbland.passandplay.computer.search
import kotlin.random.Random

/** Room for every move a search can have played and not yet taken back. */
private const val UNDO = 128

/** Drops, then pops, each center first. */
private val TRY_ORDER = CENTER_FIRST + IntArray(COLUMNS) { COLUMNS + CENTER_FIRST[it] }

/**
 * A Pop Out position as bits; see [FourBits]. It ignores the repetition rule. A player who isn't
 * [sharp] judges a position without noticing that the next move can win it.
 */
internal class PopOutBits(state: PopOutState, private val sharp: Boolean = true) : SearchBoard {
    private val discs = LongArray(2)
    private val before = LongArray(2 * UNDO)
    private var count = 0
    private var winner = -1

    override var side = state.turn.ordinal
        private set

    init {
        for ((disc, cell) in state.discs) {
            val player = disc.player.ordinal
            discs[player] = discs[player] or (1L shl (cell.column * HEIGHT + cell.row))
        }
        winner = (state.outcome as? Outcome.Win)?.player?.ordinal ?: -1
    }

    private val filled: Long get() = discs[0] or discs[1]

    override val over: Boolean get() = winner >= 0

    override val key: Long get() = mix(mix(discs[0]) + discs[1] + side.toLong() * FULL)

    fun canPlay(move: Int): Boolean =
        if (move < COLUMNS) filled and (1L shl (move * HEIGHT + ROWS - 1)) == 0L
        else discs[side] and (1L shl ((move - COLUMNS) * HEIGHT)) != 0L

    /** What [player]'s discs would be after the player to move makes [move]. */
    private fun after(player: Int, move: Int): Long {
        val bits = discs[player]
        if (move < COLUMNS) {
            return if (player == side) bits or (landingSlots(filled) and columnMask(move)) else bits
        }
        val column = columnMask(move - COLUMNS)
        return (bits and column.inv()) or ((bits and column) shr 1 and column)
    }

    /** Who would have won after [move], or -1. A pop that gives both four in a row favors whoever popped. */
    fun winnerAfter(move: Int): Int = when {
        hasFour(after(side, move)) -> side
        move >= COLUMNS && hasFour(after(1 - side, move)) -> 1 - side
        else -> -1
    }

    override fun play(move: Int) {
        before[2 * count] = discs[0]
        before[2 * count + 1] = discs[1]
        count++
        winner = winnerAfter(move)
        val first = after(0, move)
        discs[1] = after(1, move)
        discs[0] = first
        side = 1 - side
    }

    override fun undo() {
        count--
        discs[0] = before[2 * count]
        discs[1] = before[2 * count + 1]
        side = 1 - side
        winner = -1
    }

    /** A move that wins at once, or -1. */
    fun winningMove(): Int {
        for (move in TRY_ORDER) if (canPlay(move) && winnerAfter(move) == side) return move
        return -1
    }

    /** Whether the other player could win at once if it were their turn now. */
    fun threatened(): Boolean {
        side = 1 - side
        val threat = winningMove() >= 0
        side = 1 - side
        return threat
    }

    /** Whether after [move] the other player can't win straight away. */
    fun isSafe(move: Int): Boolean {
        play(move)
        val safe = if (over) winner != side else winningMove() < 0
        undo()
        return safe
    }

    /** A winning move alone; otherwise all but those that hand the other player the game. */
    override fun moves(): IntArray {
        val moves = IntArray(TRY_ORDER.size)
        var found = 0
        var losing = -1
        for (move in TRY_ORDER) {
            if (!canPlay(move)) continue
            when (winnerAfter(move)) {
                side -> return intArrayOf(move)
                -1 -> moves[found++] = move
                else -> losing = move
            }
        }
        return if (found == 0) intArrayOf(losing) else moves.copyOf(found)
    }

    override fun score(): Int = when {
        winner >= 0 -> if (winner == 0) WIN else -WIN
        sharp && winningMove() >= 0 -> if (side == 0) NEXT_WINS else -NEXT_WINS
        else -> worth(0) - worth(1)
    }

    /** Threats, discs that can still be popped, and the middle. */
    private fun worth(player: Int): Int {
        val threats = winningSlots(discs[player]) and filled.inv()
        val soon = threats and landingSlots(filled)
        return 30 * threats.countOneBits() + 30 * soon.countOneBits() +
            14 * (discs[player] and BOTTOM).countOneBits() + 3 * centerWeight(discs[player])
    }

    private companion object {
        const val NEXT_WINS = 50_000
    }
}

private val EASY = Skill(depth = 1, noise = 70, slip = 0.1)
private val MEDIUM = Skill(depth = 3, noise = 30)
private val HARD = Skill(depth = 40, nodes = 1_200_000, noise = 3)
private const val EASY_BLOCKS = 0.6

internal val PopOutComputer: Computer<PopOutState> = Computer { state, level, thinking ->
    val draws = { move: Int -> state.play(move)?.outcome == Outcome.Draw }
    when (level) {
        Level.EASY -> {
            val board = PopOutBits(state, sharp = false)
            easyThreat(board, thinking.random) ?: search(board, EASY, thinking, draws)
        }
        Level.MEDIUM -> search(PopOutBits(state), MEDIUM, thinking, draws)
        Level.HARD -> search(PopOutBits(state), HARD, thinking, draws)
    }
}

/** A beginner always takes a win, but only usually notices the other side's. */
private fun easyThreat(board: PopOutBits, random: Random): Int? {
    val win = board.winningMove()
    if (win >= 0) return win
    if (!board.threatened() || random.nextDouble() >= EASY_BLOCKS) return null
    return TRY_ORDER.firstOrNull { board.canPlay(it) && board.isSafe(it) }
}
