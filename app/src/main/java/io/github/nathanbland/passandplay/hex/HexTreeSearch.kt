package io.github.nathanbland.passandplay.hex

import io.github.nathanbland.passandplay.computer.Thinking
import kotlin.math.ln
import kotlin.math.sqrt

/** Visits before a node's moves are looked at one by one. */
private const val EXPAND_AFTER = 6

/** How many nodes there is room for, a few megabytes' worth. */
private const val ROOM = 1 shl 18

/** How long the all-moves-as-first guesses are trusted over a move's own results. */
private const val RAVE_TRUST = 600.0

private const val PRIOR_GAMES = 8
private const val EXPLORE = 0.03

/**
 * Monte Carlo tree search: many games are played out at random, saving bridges, and the moves that
 * win most often are tried most. A move's results are also guessed from every game in which its
 * color ended up with that cell, which tells a lot from few games.
 */
internal class HexTreeSearch(
    private val board: HexFastBoard,
    private val thinking: Thinking,
    /** How many games to play out. */
    private val games: Int,
) {
    // Every few games add one node's moves, so a short search needs much less than the most there is.
    private val room = minOf(ROOM, CELLS * (games / EXPAND_AFTER + 2))
    private val cellOf = IntArray(room)
    private val visits = IntArray(room)
    private val wins = IntArray(room)
    private val raveVisits = IntArray(room)
    private val raveWins = IntArray(room)
    private val firstChild = IntArray(room)
    private val childCount = IntArray(room)
    private var used = 1
    private val path = IntArray(CELLS + 1)
    private val playout = Playout(thinking)
    private val candidates = IntArray(CELLS)

    /** The empty cell to play, after [games] played out or as many as there is time for. */
    suspend fun best(): Int {
        expand(0)
        for (game in 0 until games) {
            if (game % 64 == 0) {
                thinking.rest()
                if (thinking.outOfTime) break
            }
            simulate()
        }
        var best = firstChild[0]
        for (child in firstChild[0] until firstChild[0] + childCount[0]) {
            if (visits[child] > visits[best]) best = child
        }
        return cellOf[best]
    }

    private fun simulate() {
        var node = 0
        var depth = 0
        path[0] = 0
        while (board.winner == EMPTY) {
            if (childCount[node] == 0) {
                if (visits[node] < EXPAND_AFTER || !expand(node)) break
            }
            node = select(node)
            path[++depth] = node
            board.play(cellOf[node])
        }
        val played = playout.run(board)
        val winner = if (board.winner != EMPTY) board.winner else played
        for (i in depth downTo 0) {
            val at = path[i]
            visits[at]++
            // The color to move here chose among the children, and the other color moved here.
            val mover = board.color
            if (winner != mover) wins[at]++
            for (child in firstChild[at] until firstChild[at] + childCount[at]) {
                if (playout.owner(cellOf[child]) != mover) continue
                raveVisits[child]++
                if (winner == mover) raveWins[child]++
            }
            if (i > 0) board.undo()
        }
    }

    /** Gives [node] its children: only the win or the forced replies if there are any. */
    private fun expand(node: Int): Boolean {
        val color = board.color
        var count = 0
        val win = board.winningCell(color)
        if (win >= 0) {
            candidates[count++] = win
        } else {
            for (cell in 0 until CELLS) {
                if (board.stones[cell] == EMPTY && board.wins(cell, other(color))) candidates[count++] = cell
            }
            if (count == 0) {
                for (cell in 0 until CELLS) if (board.stones[cell] == EMPTY) candidates[count++] = cell
            }
        }
        if (used + count > room) return false
        firstChild[node] = used
        childCount[node] = count
        for (i in 0 until count) {
            val child = used++
            cellOf[child] = candidates[i]
            raveVisits[child] = PRIOR_GAMES
            raveWins[child] = prior(candidates[i], color)
        }
        return true
    }

    /** A head start for cells that bridge to a stone or a side: they are usually worth a look. */
    private fun prior(cell: Int, color: Int): Int {
        var mine = 0
        var theirs = 0
        val bridges = BRIDGES[cell]
        for (i in bridges.indices step 3) {
            val a = board.stones[bridges[i]]
            val b = board.stones[bridges[i + 1]]
            if (a == color || b == color) mine = 1
            if (a == other(color) || b == other(color)) theirs = 1
        }
        return PRIOR_GAMES / 2 - 1 + mine + theirs
    }

    private fun select(node: Int): Int {
        var best = firstChild[node]
        var top = -1.0
        val explore = EXPLORE * sqrt(ln(visits[node] + 1.0))
        for (child in firstChild[node] until firstChild[node] + childCount[node]) {
            val n = visits[child]
            val guess = raveWins[child].toDouble() / raveVisits[child]
            val value = if (n == 0) {
                guess + explore
            } else {
                val trust = sqrt(RAVE_TRUST / (3.0 * n + RAVE_TRUST))
                trust * guess + (1 - trust) * wins[child] / n + explore / sqrt(n.toDouble())
            }
            if (value > top) {
                top = value
                best = child
            }
        }
        return best
    }
}

/**
 * Fills the rest of the board at random, except that a bridge being broken into is repaired at once.
 * A full board always has exactly one winner.
 */
internal class Playout(private val thinking: Thinking) {
    private val stones = IntArray(NODES)
    private val empty = IntArray(CELLS)
    private val where = IntArray(CELLS)
    private var left = 0
    private val replies = IntArray(8)
    private val queue = IntArray(CELLS)
    private val reached = BooleanArray(CELLS)

    /** The color on [cell] at the end of the last game. */
    fun owner(cell: Int): Int = stones[cell]

    /** The winner of one game played out from [board]. */
    fun run(board: HexFastBoard): Int {
        board.stones.copyInto(stones)
        left = 0
        for (cell in 0 until CELLS) {
            if (stones[cell] == EMPTY) {
                where[cell] = left
                empty[left++] = cell
            }
        }
        var color = board.color
        var reply = -1
        while (left > 0) {
            val cell = if (reply >= 0) reply else empty[thinking.random.nextInt(left)]
            take(cell, color)
            color = other(color)
            reply = repair(cell, color)
        }
        return if (redJoined()) RED_STONE else BLUE_STONE
    }

    private fun take(cell: Int, color: Int) {
        stones[cell] = color
        val last = empty[--left]
        empty[where[cell]] = last
        where[last] = where[cell]
    }

    /** Where [color] answers an intrusion at [cell] into one of its bridges, or -1. */
    private fun repair(cell: Int, color: Int): Int {
        val bridges = BRIDGES[cell]
        var count = 0
        for (i in bridges.indices step 3) {
            if (stones[bridges[i]] == color && stones[bridges[i + 1]] == color && stones[bridges[i + 2]] == EMPTY) {
                if (count < replies.size) replies[count++] = bridges[i + 2]
            }
        }
        return if (count == 0) -1 else replies[if (count == 1) 0 else thinking.random.nextInt(count)]
    }

    private fun redJoined(): Boolean {
        reached.fill(false)
        var size = 0
        for (cell in 0 until SIZE) {
            if (stones[cell] == RED_STONE) {
                reached[cell] = true
                queue[size++] = cell
            }
        }
        while (size > 0) {
            val cell = queue[--size]
            if (cell >= CELLS - SIZE) return true
            for (near in NEAR[cell]) {
                if (near < CELLS && !reached[near] && stones[near] == RED_STONE) {
                    reached[near] = true
                    queue[size++] = near
                }
            }
        }
        return false
    }
}
