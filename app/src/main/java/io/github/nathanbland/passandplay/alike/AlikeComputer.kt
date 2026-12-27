package io.github.nathanbland.passandplay.alike

import io.github.nathanbland.passandplay.computer.Computer
import io.github.nathanbland.passandplay.computer.Level
import io.github.nathanbland.passandplay.computer.SearchBoard
import io.github.nathanbland.passandplay.computer.Skill
import io.github.nathanbland.passandplay.computer.WIN
import io.github.nathanbland.passandplay.computer.search
import kotlin.random.Random

/** How often a beginner hands over a piece without looking where it could go. */
private const val CARELESS_GIFT = 0.45
private const val EASY_NOISE = 100
private const val MEDIUM_DEPTH = 2
private const val HARD_NODES = 400_000
private const val SHUFFLE = 2

internal val AlikeComputer: Computer<AlikeState> = Computer { state, level, thinking ->
    val board = AlikeSearchBoard(state)
    if (level == Level.EASY && state.hand == null && thinking.random.nextDouble() < CARELESS_GIFT) {
        board.pieces().random(thinking.random)
    } else {
        val skill = when (level) {
            Level.EASY -> Skill(depth = 1, noise = EASY_NOISE)
            Level.MEDIUM -> Skill(depth = MEDIUM_DEPTH, noise = SHUFFLE)
            // Deep enough to reach the last cell, and no deeper: the endgame is then solved exactly.
            Level.HARD -> Skill(depth = 2 * board.empties + 1, nodes = HARD_NODES, noise = SHUFFLE)
        }
        search(board, skill, thinking)
    }
}

private const val NONE = -1
private const val ALL_PIECES = 0xFFFF

/** A position where the game is as good as won, short of the win itself. */
private const val NEARLY = WIN / 2
private const val PARITY = 40

/** For each trait, the pieces that have it, one bit for each piece. */
private val HAVING = IntArray(Trait.entries.size) { trait ->
    (0 until PIECES).filter { it and (1 shl trait) != 0 }.fold(0) { mask, piece -> mask or (1 shl piece) }
}

/** For each value of the four trait bits, the pieces that share any of the traits set in it. */
private val SHARING = IntArray(PIECES) { traits ->
    HAVING.indices.filter { traits and (1 shl it) != 0 }.fold(0) { mask, trait -> mask or HAVING[trait] }
}
private val LACKING = IntArray(PIECES) { traits ->
    HAVING.indices.filter { traits and (1 shl it) != 0 }
        .fold(0) { mask, trait -> mask or (HAVING[trait].inv() and ALL_PIECES) }
}

private val CELL_LINES: Array<IntArray> =
    Array(CELLS) { cell -> LINES.indices.filter { cell in LINES[it] }.toIntArray() }

/**
 * Four Alike with what each line has in common kept up to date, so the pieces that could win are
 * a few bit operations away. A move is as in [AlikeState].
 */
internal class AlikeSearchBoard(state: AlikeState) : SearchBoard {
    private val cells = IntArray(CELLS) { NONE }

    /** Pieces neither placed nor in hand. */
    private var unused = ALL_PIECES
    private var hand = state.hand ?: NONE
    private var winner = NONE
    var empties = CELLS
        private set
    override var side = if (state.turn == state.first) 0 else 1
        private set

    private val count = IntArray(LINES.size)

    /** The traits every piece on a line has, and the ones every piece lacks. */
    private val having = IntArray(LINES.size) { PIECES - 1 }
    private val lacking = IntArray(LINES.size) { PIECES - 1 }
    private val saved = IntArray(2 * LINES.size * CELLS)
    private val moveStack = IntArray(2 * CELLS)
    private val handStack = IntArray(2 * CELLS)
    private var depth = 0
    private var hash = 0L

    init {
        state.board.forEachIndexed { cell, piece -> if (piece != null) put(cell, piece) }
        if (hand != NONE) {
            unused = unused and (1 shl hand).inv()
            hash = hash xor HAND_KEYS[hand]
        }
    }

    override val over: Boolean get() = winner != NONE || empties == 0

    override val key: Long get() = hash xor if (side == 0) 0L else SIDE_KEY

    private fun put(cell: Int, piece: Int) {
        cells[cell] = piece
        unused = unused and (1 shl piece).inv()
        empties--
        hash = hash xor CELL_KEYS[cell * PIECES + piece]
        for (line in CELL_LINES[cell]) {
            count[line]++
            having[line] = having[line] and piece
            lacking[line] = lacking[line] and piece.inv()
        }
    }

    override fun play(move: Int) {
        moveStack[depth] = move
        handStack[depth] = hand
        if (move < PIECES) {
            hand = move
            unused = unused and (1 shl move).inv()
            hash = hash xor HAND_KEYS[move]
            side = 1 - side
        } else {
            val cell = move - PIECES
            var slot = depth * LINES.size
            for (line in CELL_LINES[cell]) {
                saved[slot++] = having[line]
                saved[slot++] = lacking[line]
            }
            if (wins(cell, hand)) winner = side
            hash = hash xor HAND_KEYS[hand]
            put(cell, hand)
            hand = NONE
        }
        depth++
    }

    override fun undo() {
        depth--
        val move = moveStack[depth]
        if (move < PIECES) {
            side = 1 - side
            unused = unused or (1 shl move)
            hash = hash xor HAND_KEYS[move]
        } else {
            val cell = move - PIECES
            val piece = cells[cell]
            var slot = depth * LINES.size
            for (line in CELL_LINES[cell]) {
                count[line]--
                having[line] = saved[slot++]
                lacking[line] = saved[slot++]
            }
            cells[cell] = NONE
            empties++
            winner = NONE
            hash = hash xor CELL_KEYS[cell * PIECES + piece] xor HAND_KEYS[piece]
        }
        hand = handStack[depth]
    }

    /** Whether [piece] would finish a line of four alike on [cell]. */
    private fun wins(cell: Int, piece: Int): Boolean = CELL_LINES[cell].any { line ->
        count[line] == SIZE - 1 && (having[line] and piece) or (lacking[line] and piece.inv()) != 0
    }

    /** The pieces, one bit for each, that would win at once if handed over. */
    private fun dangerous(): Int {
        var found = 0
        for (line in LINES.indices) {
            if (count[line] == SIZE - 1) found = found or SHARING[having[line]] or LACKING[lacking[line]]
        }
        return found
    }

    private fun winningCell(): Int {
        for (cell in 0 until CELLS) if (cells[cell] == NONE && wins(cell, hand)) return cell
        return NONE
    }

    /** Every piece that can be given, safe or not. */
    fun pieces(): List<Int> = (0 until PIECES).filter { unused and (1 shl it) != 0 }

    override fun moves(): IntArray = if (hand == NONE) gives() else places()

    /** Only safe pieces, unless there are none. */
    private fun gives(): IntArray {
        val safe = unused and dangerous().inv()
        var left = if (safe != 0) safe else unused
        return IntArray(left.countOneBits()) {
            val piece = left.countTrailingZeroBits()
            left = left and (left - 1)
            piece
        }
    }

    /** A win if there is one, or else every empty cell, those that leave something safe to give first. */
    private fun places(): IntArray {
        val win = winningCell()
        if (win != NONE) return intArrayOf(place(win))
        val found = IntArray(empties)
        val ranks = IntArray(empties)
        var total = 0
        for (cell in 0 until CELLS) {
            if (cells[cell] != NONE) continue
            val rank = rank(cell)
            var at = total++
            while (at > 0 && ranks[at - 1] < rank) {
                ranks[at] = ranks[at - 1]
                found[at] = found[at - 1]
                at--
            }
            ranks[at] = rank
            found[at] = place(cell)
        }
        return found
    }

    /** An odd number of safe pieces left to give is what the player giving wants. */
    private fun rank(cell: Int): Int {
        play(place(cell))
        val safe = (unused and dangerous().inv()).countOneBits()
        undo()
        return if (safe == 0) -1 else (safe and 1) * 100 + CELL_LINES[cell].size
    }

    override fun score(): Int {
        if (winner != NONE) return if (winner == 0) WIN else -WIN
        if (empties == 0) return 0
        val mine = judgment()
        return if (side == 0) mine else -mine
    }

    /** How things look to the player to move. */
    private fun judgment(): Int {
        if (hand != NONE && winningCell() != NONE) return NEARLY
        val safe = (unused and dangerous().inv()).countOneBits()
        if (hand == NONE && safe == 0 && unused != 0) return -NEARLY
        return if (safe and 1 == 1) PARITY else -PARITY
    }

    private companion object {
        val CELL_KEYS: LongArray
        val HAND_KEYS: LongArray
        val SIDE_KEY: Long

        init {
            val random = Random(16)
            CELL_KEYS = LongArray(CELLS * PIECES) { random.nextLong() }
            HAND_KEYS = LongArray(PIECES) { random.nextLong() }
            SIDE_KEY = random.nextLong()
        }
    }
}
