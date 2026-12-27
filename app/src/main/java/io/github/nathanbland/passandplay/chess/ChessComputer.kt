package io.github.nathanbland.passandplay.chess

import io.github.nathanbland.passandplay.Outcome
import io.github.nathanbland.passandplay.computer.Computer
import io.github.nathanbland.passandplay.computer.Level
import io.github.nathanbland.passandplay.computer.Skill
import io.github.nathanbland.passandplay.computer.search

/**
 * EASY looks two moves ahead without following captures to their end and misjudges a lot, so it
 * leaves pieces to be taken. MEDIUM finishes exchanges but plans little. HARD searches as far as it can.
 */
internal val ChessComputer: Computer<ChessState> = Computer { state, level, thinking ->
    val board = ChessSearchBoard(state, quiesce = level != Level.EASY)
    // A win on the spot is taken even by a level that sometimes moves without thinking.
    state.legalMoves.firstOrNull { state.play(it)?.outcome == Outcome.Win(state.turn) }
        ?: search(board, skill(level, board), thinking) { state.play(it)?.outcome == Outcome.Draw }
}

private fun skill(level: Level, board: ChessSearchBoard): Skill = when (level) {
    Level.EASY -> Skill(depth = 2, noise = 130, slip = 0.1)
    Level.MEDIUM -> Skill(depth = 2, nodes = 8_000, noise = 30)
    // Against a bare king the differences between moves are too small to be blurred.
    Level.HARD -> Skill(depth = 40, nodes = HARD_NODES, noise = if (board.bareKing) 0 else 6)
}

private const val HARD_NODES = 250_000
