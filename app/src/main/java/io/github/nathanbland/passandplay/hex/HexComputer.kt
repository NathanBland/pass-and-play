package io.github.nathanbland.passandplay.hex

import io.github.nathanbland.passandplay.computer.Computer
import io.github.nathanbland.passandplay.computer.Level
import io.github.nathanbland.passandplay.computer.Thinking

private const val MEDIUM_GAMES = 300
private const val HARD_GAMES = 40_000

internal val HexComputer: Computer<HexState> = Computer { state, level, thinking -> move(state, level, thinking) }

private suspend fun move(state: HexState, level: Level, thinking: Thinking): Int {
    if (state.moveCount == 0) return opening(level, thinking)
    if (state.canSwap && wantsSwap(state.lastMove!!, level, thinking)) return SWAP
    val board = HexFastBoard(state)
    val color = board.color
    val win = board.winningCell(color)
    if (win >= 0) return win
    val block = board.winningCell(other(color))
    if (block >= 0 && (level != Level.EASY || thinking.random.nextBoolean())) return block
    return when (level) {
        Level.EASY -> casual(board, thinking)
        Level.MEDIUM -> HexTreeSearch(board, thinking, MEDIUM_GAMES).best()
        Level.HARD -> HexTreeSearch(board, thinking, HARD_GAMES).best()
    }
}

/*
 * Opening stones, worked out by playing many games from each. Only one of each pair is listed: a board
 * turned half way round is the same game. A fair opening is one that isn't worth taking over.
 */
private val FAIR = intArrayOf(8, 13, 25, 28, 34, 37)
private val STRONG = setOf(15, 16, 20, 21, 22, 23, 24, 29, 30, 31, 32, 33, 38, 39, 40)

private fun opening(level: Level, thinking: Thinking): Int {
    val random = thinking.random
    // A beginner heads for the middle, which the other player is sure to like too.
    if (level == Level.EASY) return (random.nextInt(2, SIZE - 2)) * SIZE + random.nextInt(2, SIZE - 2)
    val cell = FAIR[random.nextInt(FAIR.size)]
    return if (random.nextBoolean()) cell else CELLS - 1 - cell
}

private fun wantsSwap(stone: Int, level: Level, thinking: Thinking): Boolean {
    val strong = minOf(stone, CELLS - 1 - stone) in STRONG
    return strong && (level != Level.EASY || thinking.random.nextBoolean())
}
