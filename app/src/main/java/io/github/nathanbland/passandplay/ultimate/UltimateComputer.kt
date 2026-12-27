package io.github.nathanbland.passandplay.ultimate

import io.github.nathanbland.passandplay.computer.Computer
import io.github.nathanbland.passandplay.computer.Level
import io.github.nathanbland.passandplay.computer.SearchBoard
import io.github.nathanbland.passandplay.computer.Skill
import io.github.nathanbland.passandplay.computer.WIN
import io.github.nathanbland.passandplay.computer.search
import kotlin.random.Random

private val EASY = Skill(depth = 1, noise = 450, slip = 0.2)
private val MEDIUM = Skill(depth = 2, noise = 40)
private val HARD = Skill(depth = 30, nodes = 500_000, noise = 3)

internal val UltimateComputer: Computer<UltimateState> = Computer { state, level, thinking ->
    val board = UltimateSearchBoard(state)
    val skill = when (level) {
        Level.EASY -> EASY
        Level.MEDIUM -> MEDIUM
        Level.HARD -> HARD
    }
    // Even a beginner takes the game when it is there.
    board.winningMove() ?: search(board, skill, thinking)
}

private const val FULL = 0x1FF
private const val ANY = -1

/** The score of a whole line of small boards sure to be won. */
private const val LINE_SCORE = 1000f
private const val BOARD_SCORE = 60f
private const val FREE_CHOICE = 45
private const val THREAT = 25

private val LINE_MASKS = IntArray(LINES.size) { i -> LINES[i].fold(0) { mask, cell -> mask or (1 shl cell) } }
private val WON = BooleanArray(512) { mask -> LINE_MASKS.any { mask and it == it } }

/** The center matters most, then the corners. */
private val CELL_WEIGHT = intArrayOf(3, 2, 3, 2, 4, 2, 3, 2, 3)
private val BOARD_WEIGHT = floatArrayOf(1.2f, 1f, 1.2f, 1f, 1.45f, 1f, 1.2f, 1f, 1.2f)

/** How likely a player with marks `own` is to win a small board against `other`, by `own shl 9 or other`. */
private val CHANCE: FloatArray by lazy { FloatArray(1 shl 18) { chance(it shr 9, it and FULL) } }

private fun chance(own: Int, other: Int): Float {
    if (WON[own]) return 1f
    if (WON[other] || own or other == FULL) return 0f
    var total = 0f
    for (line in LINE_MASKS) {
        if (line and other != 0) continue
        total += when ((line and own).countOneBits()) {
            2 -> 0.22f
            1 -> 0.06f
            else -> 0.015f
        }
    }
    return minOf(total, 0.85f)
}

/** Whether marking [cell] would finish a line for the marks in [own]. */
private fun completes(own: Int, cell: Int): Boolean = WON[own or (1 shl cell)]

/** The empty cells that would finish a line for [own]. */
private fun threats(own: Int, other: Int): Int {
    var found = 0
    for (cell in 0 until 9) {
        if ((own or other) and (1 shl cell) == 0 && completes(own, cell)) found = found or (1 shl cell)
    }
    return found
}

/** Ultimate Tic-Tac-Toe as bit sets: a mask of marks for each player on each small board. */
internal class UltimateSearchBoard(state: UltimateState) : SearchBoard {
    private val marks = Array(2) { IntArray(9) }
    private val won = IntArray(2)
    private var closed = 0

    /** The board that must be played in, or [ANY]. */
    private var target = state.target ?: ANY
    private var winner = ANY
    override var side = if (state.turn == state.first) 0 else 1
        private set

    private var hash = 0L
    private val moveStack = IntArray(81)
    private val targetStack = IntArray(81)
    private var depth = 0

    init {
        for (board in 0 until 9) {
            state.cells(board).forEachIndexed { cell, player ->
                if (player == null) return@forEachIndexed
                val owner = if (player == state.first) 0 else 1
                marks[owner][board] = marks[owner][board] or (1 shl cell)
                hash = hash xor MARK_KEYS[owner * 81 + board * 9 + cell]
            }
            state.winner(board)?.let {
                val owner = if (it == state.first) 0 else 1
                won[owner] = won[owner] or (1 shl board)
            }
            if (state.isClosed(board)) closed = closed or (1 shl board)
        }
    }

    override val over: Boolean get() = winner != ANY || closed == FULL

    override val key: Long
        get() = hash xor TARGET_KEYS[target + 1] xor if (side == 0) 0L else SIDE_KEY

    override fun play(move: Int) {
        val board = move / 9
        val cell = move % 9
        moveStack[depth] = move
        targetStack[depth] = target
        depth++
        marks[side][board] = marks[side][board] or (1 shl cell)
        hash = hash xor MARK_KEYS[side * 81 + move]
        if (WON[marks[side][board]]) {
            won[side] = won[side] or (1 shl board)
            closed = closed or (1 shl board)
            if (WON[won[side]]) winner = side
        } else if (marks[0][board] or marks[1][board] == FULL) {
            closed = closed or (1 shl board)
        }
        target = if (closed and (1 shl cell) != 0) ANY else cell
        side = 1 - side
    }

    override fun undo() {
        side = 1 - side
        depth--
        val move = moveStack[depth]
        val board = move / 9
        // Only an open board could have been played in, so this move is what closed or won it.
        closed = closed and (1 shl board).inv()
        won[side] = won[side] and (1 shl board).inv()
        winner = ANY
        marks[side][board] = marks[side][board] and (1 shl move % 9).inv()
        hash = hash xor MARK_KEYS[side * 81 + move]
        target = targetStack[depth]
    }

    /** A move that wins the whole game at once, if there is one. */
    fun winningMove(): Int? = moves().firstOrNull { move ->
        play(move)
        val wins = winner != ANY
        undo()
        wins
    }

    override fun moves(): IntArray {
        val boards = if (target == ANY) FULL and closed.inv() else 1 shl target
        val found = IntArray(81)
        val ranks = IntArray(81)
        var count = 0
        for (board in 0 until 9) {
            if (boards and (1 shl board) == 0) continue
            var empty = FULL and (marks[0][board] or marks[1][board]).inv()
            while (empty != 0) {
                val cell = empty.countTrailingZeroBits()
                empty = empty and (empty - 1)
                val rank = rank(board, cell)
                var at = count++
                while (at > 0 && ranks[at - 1] < rank) {
                    ranks[at] = ranks[at - 1]
                    found[at] = found[at - 1]
                    at--
                }
                ranks[at] = rank
                found[at] = board * 9 + cell
            }
        }
        return found.copyOf(count)
    }

    /** How promising a mark looks, for the order moves are tried in. */
    private fun rank(board: Int, cell: Int): Int {
        var rank = CELL_WEIGHT[cell]
        if (completes(marks[side][board], cell)) rank += 100 + CELL_WEIGHT[board] * 10
        if (completes(marks[1 - side][board], cell)) rank += 60
        // Sending the other player anywhere at all is usually a mistake.
        if (closed and (1 shl cell) != 0) rank -= 50
        else if (threats(marks[1 - side][cell], marks[side][cell]) != 0) rank -= 30
        return rank
    }

    override fun score(): Int {
        if (winner != ANY) return if (winner == 0) WIN else -WIN
        if (closed == FULL) return 0
        val chances = CHANCE
        var total = 0f
        for (line in LINES.indices) total += lineChance(chances, 0, line) - lineChance(chances, 1, line)
        total *= LINE_SCORE
        for (board in 0 until 9) {
            val x = chances[marks[0][board] shl 9 or marks[1][board]]
            val o = chances[marks[1][board] shl 9 or marks[0][board]]
            total += (x - o) * BOARD_WEIGHT[board] * BOARD_SCORE
        }
        return total.toInt() + if (side == 0) initiative() else -initiative()
    }

    private fun lineChance(chances: FloatArray, player: Int, line: Int): Float {
        var chance = 1f
        for (board in LINES[line]) chance *= chances[marks[player][board] shl 9 or marks[1 - player][board]]
        return chance
    }

    /** What it is worth to have the move: a free choice of board, or a small board ready to be taken. */
    private fun initiative(): Int = when {
        target == ANY -> FREE_CHOICE
        threats(marks[side][target], marks[1 - side][target]) != 0 -> THREAT
        else -> 0
    }

    private companion object {
        val MARK_KEYS: LongArray
        val TARGET_KEYS: LongArray
        val SIDE_KEY: Long

        init {
            val random = Random(81)
            MARK_KEYS = LongArray(162) { random.nextLong() }
            TARGET_KEYS = LongArray(10) { random.nextLong() }
            SIDE_KEY = random.nextLong()
        }
    }
}
