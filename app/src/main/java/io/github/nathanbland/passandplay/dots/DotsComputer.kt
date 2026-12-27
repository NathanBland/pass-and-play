package io.github.nathanbland.passandplay.dots

import io.github.nathanbland.passandplay.computer.Computer
import io.github.nathanbland.passandplay.computer.Level
import io.github.nathanbland.passandplay.computer.Skill
import io.github.nathanbland.passandplay.computer.Thinking
import io.github.nathanbland.passandplay.computer.search
import kotlin.math.ln
import kotlin.math.sqrt

internal val DotsComputer: Computer<DotsAndBoxesState> = Computer { state, level, thinking ->
    val board = DotsSearchBoard(state, thinking.random)
    when (level) {
        Level.EASY -> easyMove(board, thinking)
        Level.MEDIUM -> mediumMove(board, thinking)
        Level.HARD -> hardMove(board, thinking)
    }
}

/** How often EASY draws a safe line rather than any line, when there is nothing to claim. */
private const val EASY_CARE = 0.6

/** How often EASY walks past a box it could claim. */
private const val EASY_OVERSIGHT = 0.1

/** With this few safe lines left, HARD plays every game out instead of sampling. */
private const val EXACT_SAFE = 10

private const val HARD_NODES = 400_000
private const val PLAYOUTS = 100_000

private fun open(board: DotsSearchBoard) = (0 until LINES).filter { !board.isDrawn(it) }

private fun claim(board: DotsSearchBoard): Int? =
    (0 until BOXES).firstOrNull { board.sidesDrawn[it] == 3 }?.let { board.openLine(it) }

/** Claims what it sees, but gives boxes away without much care. */
private fun easyMove(board: DotsSearchBoard, thinking: Thinking): Int {
    val random = thinking.random
    val winning = board.score[board.side] >= BOXES / 2
    claim(board)?.let { if (winning || random.nextDouble() >= EASY_OVERSIGHT) return it }
    val safe = open(board).filter { board.isSafe(it) }
    return if (safe.isNotEmpty() && random.nextDouble() < EASY_CARE) safe.random(random) else open(board).random(random)
}

/** Claims every box, never gives one away needlessly, and gives away as few as it can. */
private fun mediumMove(board: DotsSearchBoard, thinking: Thinking): Int {
    claim(board)?.let { return it }
    val safe = open(board).filter { board.isSafe(it) }
    if (safe.isNotEmpty()) return safe.random(thinking.random)
    val costs = open(board).associateWith { board.givenAway(it) }
    val least = costs.values.min()
    return costs.filterValues { it == least }.keys.random(thinking.random)
}

/** Samples games while the grid is open, and works the ending out once it has taken shape. */
private suspend fun hardMove(board: DotsSearchBoard, thinking: Thinking): Int =
    if (board.safeCount() > EXACT_SAFE) {
        Sampler(board, thinking).run()
    } else {
        search(board, Skill(depth = LINES, nodes = HARD_NODES), thinking)
    }

/** A move tried by the [Sampler], with what has come of it for [mover]. */
private class Node(val move: Int, val mover: Int) {
    var visits = 0
    var reward = 0.0
    var children: Array<Node>? = null
}

/**
 * Monte Carlo tree search: plays out many games, spending more of them on the lines that have done
 * well. Far from the end this judges a position better than any simple score.
 */
private class Sampler(private val board: DotsSearchBoard, private val thinking: Thinking) {
    private val order = IntArray(LINES) { it }
    private val path = ArrayList<Node>(LINES)

    suspend fun run(): Int {
        val root = Node(-1, 1 - board.side)
        root.children = children()
        var played = 0
        while (played < PLAYOUTS && !(played > 0 && thinking.outOfTime)) {
            if (played % 64 == 0) thinking.rest()
            sample(root)
            played++
        }
        return root.children!!.maxBy { it.visits }.move
    }

    private fun children(): Array<Node> {
        val moves = board.moves()
        return Array(moves.size) { Node(moves[it], board.side) }
    }

    /** Follows the most promising moves to a new position, plays it out and records the result. */
    private fun sample(root: Node) {
        path.clear()
        path += root
        var node = root
        var settled = board.settledLead()
        while (settled == null) {
            val children = node.children
                ?: if (node.visits >= EXPAND_AFTER) children().also { node.children = it } else break
            node = pick(node, children)
            board.play(node.move)
            path += node
            settled = board.settledLead()
        }
        val side = board.side
        val lead = settled ?: board.playOut(order)
        for (step in path) {
            step.visits++
            step.reward += reward(if (step.mover == side) lead else -lead)
        }
        repeat(path.size - 1) { board.undo() }
    }

    private fun reward(lead: Int) = (if (lead > 0) WINNING else 0.0) + (1 - WINNING) * (lead + BOXES) / (2 * BOXES)

    private fun pick(parent: Node, children: Array<Node>): Node {
        val scale = EXPLORE * sqrt(ln(parent.visits + 1.0))
        var best = children[0]
        var top = -1.0
        for (child in children) {
            if (child.visits == 0) return child
            val value = child.reward / child.visits + scale / sqrt(child.visits.toDouble())
            if (value > top) {
                top = value
                best = child
            }
        }
        return best
    }

    private companion object {
        const val EXPAND_AFTER = 16
        const val EXPLORE = 0.5
        const val WINNING = 0.8
    }
}
