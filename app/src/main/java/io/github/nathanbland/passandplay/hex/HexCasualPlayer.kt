package io.github.nathanbland.passandplay.hex

import io.github.nathanbland.passandplay.computer.Thinking

private const val FAR = 1000

/** How unsure the beginner is, in stones. */
private const val MUDDLE = 4.0

/**
 * A beginner's play: a stone somewhere along the shortest way across, for either color, judged very
 * roughly. It sees no bridges and looks no further than this move.
 */
internal fun casual(board: HexFastBoard, thinking: Thinking): Int {
    val mine = through(board, board.color)
    val theirs = through(board, other(board.color))
    var best = -1
    var top = -Double.MAX_VALUE
    for (cell in 0 until CELLS) {
        if (board.stones[cell] != EMPTY) continue
        val value = thinking.random.nextDouble() * MUDDLE - mine[cell] - theirs[cell] / 2.0
        if (value > top) {
            top = value
            best = cell
        }
    }
    return best
}

/** For each empty cell, the stones still needed by the shortest chain of [color] that uses it. */
private fun through(board: HexFastBoard, color: Int): IntArray {
    val start = if (color == RED_STONE) 0 else 2
    val from = stonesNeeded(board, color, CELLS + start)
    val to = stonesNeeded(board, color, CELLS + start + 1)
    return IntArray(CELLS) { from[it] + to[it] - 1 }
}

/** The stones [color] needs to join each cell to the side [edge], counting the cell itself. */
private fun stonesNeeded(board: HexFastBoard, color: Int, edge: Int): IntArray {
    val needed = IntArray(NODES) { FAR }
    needed[edge] = 0
    var changed = true
    while (changed) {
        changed = false
        for (node in 0 until NODES) {
            if (needed[node] == FAR) continue
            // Only the side asked about is a place to start from.
            if (node >= CELLS && node != edge) continue
            for (near in NEAR[node]) {
                val stone = board.stones[near]
                if (near >= CELLS || stone == other(color)) continue
                val total = needed[node] + if (stone == EMPTY) 1 else 0
                if (total < needed[near]) {
                    needed[near] = total
                    changed = true
                }
            }
        }
    }
    return needed
}
