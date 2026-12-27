package io.github.nathanbland.passandplay.gomoku

import io.github.nathanbland.passandplay.computer.Computer
import io.github.nathanbland.passandplay.computer.Level
import io.github.nathanbland.passandplay.computer.Skill
import io.github.nathanbland.passandplay.computer.Thinking
import io.github.nathanbland.passandplay.computer.search
import kotlin.random.Random

private val MEDIUM = Skill(depth = 2, noise = 12)
private val HARD = Skill(depth = 16, nodes = 100_000, noise = 3)
private const val MEDIUM_WIDTH = 10
private const val HARD_WIDTH = 12

private const val EASY_BLOCKS = 0.7
private const val EASY_SLIPS = 0.08
private const val EASY_NOISE = 60

/** How many positions a hunt for a run of fours may look at. */
private const val HUNT = 3_000

internal val GomokuComputer: Computer<GomokuState> = Computer { state, level, thinking ->
    when (level) {
        Level.EASY -> easy(GomokuBits(state, MEDIUM_WIDTH), state, thinking.random)
        Level.MEDIUM -> search(GomokuBits(state, MEDIUM_WIDTH), MEDIUM, thinking)
        Level.HARD -> hard(GomokuBits(state, HARD_WIDTH), thinking)
    }
}

/**
 * A beginner builds their own lines and only half watches the other side's: they usually block a
 * four, but don't see an open three for what it is.
 */
private fun easy(board: GomokuBits, state: GomokuState, random: Random): Int {
    if (state.moveCount == 0) return POINTS / 2
    val win = board.find(board.side, WINNING)
    if (win >= 0) return win
    val threat = board.find(1 - board.side, WINNING)
    if (threat >= 0 && random.nextDouble() < EASY_BLOCKS) return threat
    val near = (0 until POINTS).filter(board::isNear)
    if (near.isEmpty()) return (0 until POINTS).filter(board::isEmpty).random(random)
    if (random.nextDouble() < EASY_SLIPS) return near.random(random)
    // Capped, so that the other side's threats never stand out too much.
    val values = near.associateWith {
        minOf(board.urgency(board.side, it), EASY_NOISE * 3) +
            minOf(board.urgency(1 - board.side, it), EASY_NOISE * 2) / 2 + random.nextInt(EASY_NOISE)
    }
    return near.maxBy(values::getValue)
}

/** Takes a forced win by fours if there is one, and searches only moves that don't allow the other side one. */
private suspend fun hard(board: GomokuBits, thinking: Thinking): Int {
    val win = FourHunt(board).winningMove()
    if (win >= 0) return win
    val moves = board.moves()
    if (moves.size > 1) {
        val safe = moves.filter { move ->
            thinking.rest()
            board.play(move)
            val lost = !board.over && FourHunt(board).winningMove() >= 0
            board.undo()
            !lost
        }
        if (safe.isNotEmpty()) board.rootMoves = safe.toIntArray()
    }
    return search(board, HARD, thinking)
}

/**
 * Looks for a win by one four after another. Each leaves the other side a single reply, so the hunt
 * can go far deeper than a full search.
 */
internal class FourHunt(private val board: GomokuBits) {
    private var positions = 0

    /** The first move of a forced win for the player to move, or -1. */
    fun winningMove(): Int {
        val side = board.side
        val other = 1 - side
        val five = board.find(side, WINNING)
        if (five >= 0) return five
        if (board.count(other, WINNING) > 1) return -1
        val must = board.find(other, WINNING)
        for (point in 0 until POINTS) {
            if (!board.isEmpty(point) || must >= 0 && point != must || !board.makesFour(side, point)) continue
            if (++positions > HUNT) return -1
            if (wins(point)) return point
        }
        return -1
    }

    /** Whether making a four at [point] leads to five. */
    private fun wins(point: Int): Boolean {
        val side = board.side
        board.play(point)
        val fives = board.count(side, WINNING)
        val won = when {
            board.over || fives == 0 || board.count(1 - side, WINNING) > 0 -> false
            fives > 1 -> true
            else -> {
                board.play(board.find(side, WINNING))
                val further = !board.over && winningMove() >= 0
                board.undo()
                further
            }
        }
        board.undo()
        return won
    }
}
