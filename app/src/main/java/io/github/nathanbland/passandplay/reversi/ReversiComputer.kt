package io.github.nathanbland.passandplay.reversi

import io.github.nathanbland.passandplay.Outcome
import io.github.nathanbland.passandplay.Player
import io.github.nathanbland.passandplay.computer.Computer
import io.github.nathanbland.passandplay.computer.Level
import io.github.nathanbland.passandplay.computer.SearchBoard
import io.github.nathanbland.passandplay.computer.Skill
import io.github.nathanbland.passandplay.computer.Thinking
import io.github.nathanbland.passandplay.computer.WIN
import io.github.nathanbland.passandplay.computer.search

internal val ReversiComputer: Computer<ReversiState> = Computer { state, level, thinking ->
    val board = ReversiSearchBoard(state)
    val solved = if (level == Level.HARD && board.empties <= SOLVE_EMPTIES) board.solve(thinking) else null
    solved ?: search(board, skill(level), thinking) { state.play(it)?.outcome == Outcome.Draw }
}

private fun skill(level: Level) = when (level) {
    Level.EASY -> Skill(depth = 1, noise = 60)
    Level.MEDIUM -> Skill(depth = 2, noise = 12)
    Level.HARD -> Skill(depth = 60, nodes = HARD_NODES, noise = 3)
}

private const val HARD_NODES = 1_200_000

/** With this few squares left, HARD plays every game out instead of judging positions. */
private const val SOLVE_EMPTIES = 14

/** Positions the solver may look at before it gives up, which leaves the choice to the ordinary search. */
private const val SOLVE_NODES = 3_000_000

/** A finished game is worth this, plus the margin, so a bigger win is better. */
private const val FINISHED = WIN / 2
private const val PER_DISC = 100

private const val CORNERS = (1L shl 0) or (1L shl 7) or (1L shl 56) or (1L shl 63)

/** Every square, the usually good ones first and those beside the corners last. */
private val ORDER: IntArray = intArrayOf(
    0, 7, 56, 63,
    2, 5, 16, 23, 40, 47, 58, 61,
    18, 21, 42, 45,
    3, 4, 24, 31, 32, 39, 59, 60,
    19, 20, 26, 29, 34, 37, 43, 44,
    27, 28, 35, 36,
    10, 11, 12, 13, 17, 22, 25, 30, 33, 38, 41, 46, 50, 51, 52, 53,
    1, 6, 8, 15, 48, 55, 57, 62,
    9, 14, 49, 54,
)

/** A corner, the squares beside it along both edges and diagonally, and the steps that leave it along the edges. */
private class Corner(val square: Int, val across: Int, val down: Int) {
    val bit = 1L shl square
    val diagonal = 1L shl (square + across + down)
    val beside = (1L shl (square + across)) or (1L shl (square + down))
}

private val CORNER_LIST = listOf(Corner(0, 1, 8), Corner(7, -1, 8), Corner(56, 1, -8), Corner(63, -1, -8))

/** Discs for [Player.ONE] and [Player.TWO] as bit sets, changed in place. */
internal class ReversiSearchBoard(state: ReversiState) : SearchBoard {
    private val discs = LongArray(2)
    override var side = state.turn.ordinal
        private set
    override var over = false
        private set

    /** The moves open to [side]. */
    private var open = 0L

    private val past = LongArray(3 * SQUARES)
    private val pastSides = IntArray(SQUARES)
    private var plies = 0

    init {
        for (square in 0 until SQUARES) state[square]?.let { discs[it.ordinal] = discs[it.ordinal] or (1L shl square) }
        open = legalMoves(discs[side], discs[1 - side])
        over = state.outcome != Outcome.InProgress
    }

    val empties: Int get() = SQUARES - (discs[0] or discs[1]).countOneBits()

    fun discs(player: Player): Long = discs[player.ordinal]

    override fun moves(): IntArray {
        val moves = IntArray(open.countOneBits())
        var count = 0
        for (square in ORDER) if (open and (1L shl square) != 0L) moves[count++] = square
        return moves
    }

    override fun play(move: Int) {
        past[3 * plies] = discs[0]
        past[3 * plies + 1] = discs[1]
        past[3 * plies + 2] = open
        pastSides[plies++] = side
        val turned = flips(discs[side], discs[1 - side], move)
        discs[side] = discs[side] or turned or (1L shl move)
        discs[1 - side] = discs[1 - side] and turned.inv()
        open = legalMoves(discs[1 - side], discs[side])
        if (open != 0L) {
            side = 1 - side
        } else {
            open = legalMoves(discs[side], discs[1 - side])
            over = open == 0L
        }
    }

    override fun undo() {
        side = pastSides[--plies]
        discs[0] = past[3 * plies]
        discs[1] = past[3 * plies + 1]
        open = past[3 * plies + 2]
        over = false
    }

    override val key: Long
        get() {
            val mixed = (discs[0] * -0x61c8864680b583ebL) xor (discs[1] * -0x4b47d9b4a5b8c7a3L).rotateLeft(29)
            return (mixed xor (mixed ushr 31)) + side
        }

    override fun score(): Int {
        val one = discs[0]
        val two = discs[1]
        if (over) {
            val lead = one.countOneBits() - two.countOneBits()
            return if (lead == 0) 0 else (if (lead > 0) FINISHED else -FINISHED) + lead * PER_DISC
        }
        val empty = (one or two).inv()
        var score = 40 * ((one and CORNERS).countOneBits() - (two and CORNERS).countOneBits())
        for (corner in CORNER_LIST) score += around(corner, one, empty) - around(corner, two, empty)
        // Having many moves, and leaving few discs next to empty squares, keeps the choice open.
        score += 8 * (legalMoves(one, two).countOneBits() - legalMoves(two, one).countOneBits())
        val frontier = neighbors(empty)
        score -= 3 * ((one and frontier).countOneBits() - (two and frontier).countOneBits())
        return score
    }

    /** What the discs near one corner are worth: danger while it is empty, safety once it is held. */
    private fun around(corner: Corner, own: Long, empty: Long): Int {
        if (empty and corner.bit != 0L) {
            return -(if (own and corner.diagonal != 0L) 24 else 0) - 8 * (own and corner.beside).countOneBits()
        }
        if (own and corner.bit == 0L) return 0
        // A row of discs running out from an own corner can never be turned back.
        return 10 * (run(corner.square, corner.across, own) + run(corner.square, corner.down, own))
    }

    private fun run(from: Int, step: Int, own: Long): Int {
        var length = 0
        while (length < SIZE - 2 && own and (1L shl (from + step * (length + 1))) != 0L) length++
        return length
    }

    private fun neighbors(set: Long): Long {
        val wide = set or ((set shl 1) and -0x0101010101010102L) or ((set ushr 1) and 0x7F7F7F7F7F7F7F7FL)
        return wide or (wide shl SIZE) or (wide ushr SIZE)
    }

    /** The move that ends with the most discs against best play, or null if there is no time to tell. */
    suspend fun solve(thinking: Thinking): Int? {
        val solver = Solver(thinking)
        val own = discs[side]
        val other = discs[1 - side]
        var best: Int? = null
        var alpha = -SQUARES - 1
        for (move in moves().toList().shuffled(thinking.random)) {
            thinking.rest()
            val value = solver.after(own, other, move, alpha, SQUARES + 1)
            if (solver.stopped) return null
            if (value > alpha) {
                alpha = value
                best = move
            }
        }
        return best
    }
}

/** Plays the last moves out to the end, counting in discs for whoever is to move. */
private class Solver(private val thinking: Thinking) {
    private var nodes = 0
    var stopped = false
        private set

    fun after(own: Long, other: Long, move: Int, alpha: Int, beta: Int): Int {
        val turned = flips(own, other, move)
        val mine = own or turned or (1L shl move)
        val theirs = other and turned.inv()
        val replies = legalMoves(theirs, mine)
        return when {
            replies != 0L -> -value(theirs, mine, replies, -beta, -alpha)
            else -> legalMoves(mine, theirs).let {
                if (it != 0L) value(mine, theirs, it, alpha, beta) else mine.countOneBits() - theirs.countOneBits()
            }
        }
    }

    private fun value(own: Long, other: Long, moves: Long, low: Int, beta: Int): Int {
        if (++nodes >= SOLVE_NODES || nodes % 1024 == 0 && thinking.outOfTime) stopped = true
        if (stopped) return 0
        var alpha = low
        var best = -SQUARES - 1
        for (move in ordered(own, other, moves)) {
            val value = after(own, other, move, alpha, beta)
            if (value > best) best = value
            if (value > alpha) alpha = value
            if (alpha >= beta) break
        }
        return best
    }

    /** The replies that leave the opponent the fewest answers first, which cuts off the most. */
    private fun ordered(own: Long, other: Long, moves: Long): IntArray {
        val count = moves.countOneBits()
        val sorted = IntArray(count)
        val ranks = IntArray(count)
        val deep = SQUARES - (own or other).countOneBits() > 5
        var size = 0
        for (square in ORDER) {
            if (moves and (1L shl square) == 0L) continue
            var rank = 0
            if (deep) {
                val turned = flips(own, other, square)
                rank = legalMoves(other and turned.inv(), own or turned or (1L shl square)).countOneBits()
            }
            var at = size++
            while (at > 0 && ranks[at - 1] > rank) {
                sorted[at] = sorted[at - 1]
                ranks[at] = ranks[at - 1]
                at--
            }
            sorted[at] = square
            ranks[at] = rank
        }
        return sorted
    }
}
