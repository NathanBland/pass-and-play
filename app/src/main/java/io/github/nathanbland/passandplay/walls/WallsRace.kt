package io.github.nathanbland.passandplay.walls

private const val STATES = CELLS * CELLS * 2
private const val MAX = WallsFastBoard.MAX_STEPS

/**
 * Once neither player has walls left, the board never changes and there are few enough positions to
 * work every one of them out: who wins from it, and in how many moves. Works backwards from the wins.
 */
internal class WallsRace(private val board: WallsFastBoard) {
    /** For the player to move: n to win in n moves, -n to lose in n, 0 if neither can force it. */
    private val value = IntArray(STATES)
    private val next = IntArray(STATES * MAX)
    private val count = IntArray(STATES)

    init {
        val to = IntArray(MAX)
        for (state in 0 until STATES) {
            val first = state / 2 / CELLS
            val second = state / 2 % CELLS
            if (first == second || first / SIZE == 0 || second / SIZE == SIZE - 1) continue
            val side = state % 2
            val steps = board.steps(if (side == 0) first else second, if (side == 0) second else first, to, 0)
            for (i in 0 until steps) {
                val goal = if (side == 0) to[i] / SIZE == 0 else to[i] / SIZE == SIZE - 1
                if (goal) value[state] = 1
                val after = index(if (side == 0) to[i] else first, if (side == 1) to[i] else second, 1 - side)
                next[state * MAX + count[state]++] = after
            }
        }
        solve()
    }

    private fun index(first: Int, second: Int, side: Int) = (first * CELLS + second) * 2 + side

    private fun solve() {
        var moves = 2
        var changed = true
        while (changed) {
            changed = false
            for (state in 0 until STATES) {
                if (value[state] != 0 || count[state] == 0) continue
                var every = true
                for (i in 0 until count[state]) {
                    val after = value[next[state * MAX + i]]
                    if (after < 0 && -after == moves - 1) {
                        value[state] = moves
                        changed = true
                        break
                    }
                    if (after <= 0 || after >= moves) every = false
                }
                if (every && value[state] == 0) {
                    value[state] = -moves
                    changed = true
                }
            }
            moves++
        }
    }

    /** The fastest win, or failing that a draw or the slowest loss, for the player to move. */
    fun best(): Int {
        val side = board.side
        val from = board.pawns[side]
        val other = board.pawns[1 - side]
        val to = IntArray(MAX)
        val steps = board.steps(from, other, to, 0)
        var best = to[0]
        var top = Int.MIN_VALUE
        for (i in 0 until steps) {
            val score = worth(to[i], side)
            if (score > top) {
                top = score
                best = to[i]
            }
        }
        return best
    }

    private fun worth(to: Int, side: Int): Int {
        if (to / SIZE == if (side == 0) 0 else SIZE - 1) return 3 * STATES
        val after = value[index(if (side == 0) to else board.pawns[0], if (side == 1) to else board.pawns[1], 1 - side)]
        // Between drawn moves, the one that leaves the shortest way home.
        val from = board.pawns[side]
        board.pawns[side] = to
        val distance = board.distance(side)
        board.pawns[side] = from
        return when {
            after < 0 -> 2 * STATES + after
            after > 0 -> after - 2 * STATES
            else -> -distance
        }
    }
}
