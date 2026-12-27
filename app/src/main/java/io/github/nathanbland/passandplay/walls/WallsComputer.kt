package io.github.nathanbland.passandplay.walls

import io.github.nathanbland.passandplay.Outcome
import io.github.nathanbland.passandplay.computer.Computer
import io.github.nathanbland.passandplay.computer.Level
import io.github.nathanbland.passandplay.computer.Skill
import io.github.nathanbland.passandplay.computer.Thinking
import io.github.nathanbland.passandplay.computer.search

/** How hard each level looks, and how many of the walls it considers below its first move. */
private enum class Style(val skill: Skill, val keep: Int, val wide: Boolean) {
    EASY(Skill(depth = 1, noise = 130, slip = 0.1), keep = 4, wide = false),
    MEDIUM(Skill(depth = 2, noise = 45), keep = 10, wide = false),
    HARD(Skill(depth = 30, nodes = 70_000, noise = 4), keep = 14, wide = true),
}

internal val WallsComputer: Computer<WallsState> = Computer { state, level, thinking -> move(state, level, thinking) }

private suspend fun move(state: WallsState, level: Level, thinking: Thinking): Int {
    val style = Style.valueOf(level.name)
    val board = WallsFastBoard(state, style.keep, style.wide)
    if (level == Level.HARD && board.left[0] == 0 && board.left[1] == 0) return WallsRace(board).best()
    // Winning, HARD also steps round positions it has been in, so that it doesn't dither.
    val ahead = level == Level.HARD && (if (board.side == 0) board.score() else -board.score()) > 0
    return search(board, style.skill, thinking) { move ->
        val after = state.play(move)!!
        after.outcome == Outcome.Draw || ahead && after.repeats >= 2
    }
}
