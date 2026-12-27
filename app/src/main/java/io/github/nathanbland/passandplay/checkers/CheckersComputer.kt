package io.github.nathanbland.passandplay.checkers

import io.github.nathanbland.passandplay.Outcome
import io.github.nathanbland.passandplay.computer.Computer
import io.github.nathanbland.passandplay.computer.Level
import io.github.nathanbland.passandplay.computer.Skill
import io.github.nathanbland.passandplay.computer.search

/**
 * EASY looks two moves ahead but no further, so it misjudges exchanges. MEDIUM follows every jump to
 * its end. HARD searches as far as it can.
 */
internal val CheckersComputer: Computer<CheckersState> = Computer { state, level, thinking ->
    val board = CheckersSearchBoard(state, seesJumps = level != Level.EASY)
    // A win on the spot is taken even by a level that sometimes moves without thinking.
    state.legalMoves.firstOrNull { state.play(it)?.outcome == Outcome.Win(state.turn) }
        ?: search(board, skill(level), thinking) { state.play(it)?.outcome == Outcome.Draw }
}

private fun skill(level: Level): Skill = when (level) {
    Level.EASY -> Skill(depth = 2, noise = 60, slip = 0.2)
    Level.MEDIUM -> Skill(depth = 2, noise = 25)
    Level.HARD -> Skill(depth = 40, nodes = HARD_NODES, noise = 3)
}

private const val HARD_NODES = 500_000
