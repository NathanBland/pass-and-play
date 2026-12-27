package io.github.nathanbland.passandplay.reversi

import io.github.nathanbland.passandplay.Outcome
import io.github.nathanbland.passandplay.Player
import io.github.nathanbland.passandplay.computer.Level
import io.github.nathanbland.passandplay.computer.computerMove
import io.github.nathanbland.passandplay.computer.tournament
import io.github.nathanbland.passandplay.isOver
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class ReversiComputerTest {
    private val moves = 0 until SQUARES

    /** Positions from random games. */
    private fun positions(games: Int) = (0 until games).asSequence().flatMap { seed ->
        val random = Random(seed)
        generateSequence(Reversi.start(Player.entries[seed % 2])) { state ->
            moves.filter { state.isLegal(it) }.randomOrNull(random)?.let { state.play(it) }
        }.filter { !it.isOver }
    }

    private fun ReversiState.wins(move: Int) = play(move)?.outcome == Outcome.Win(turn)

    private fun ReversiState.loses(move: Int): Boolean {
        val next = play(move) ?: return false
        if (next.outcome == Outcome.Win(turn.other)) return true
        return next.turn != turn && moves.any { next.wins(it) }
    }

    @Test fun `the fast board agrees with the real game`() {
        for (seed in 0 until 100) {
            val random = Random(seed)
            var state = Reversi.start(Player.entries[seed % 2])
            val board = ReversiSearchBoard(state)
            while (!state.isOver) {
                assertEquals(moves.filter { state.isLegal(it) }.toSet(), board.moves().toSet())
                assertEquals(state.turn.ordinal, board.side)
                val before = listOf(board.discs(Player.ONE), board.discs(Player.TWO), board.key)
                val move = board.moves().random(random)
                board.play(move)
                board.undo()
                assertEquals(before, listOf(board.discs(Player.ONE), board.discs(Player.TWO), board.key))
                board.play(move)
                state = state.play(move)!!
                assertEquals(state.isOver, board.over)
                for (player in Player.entries) assertEquals(state.count(player), board.discs(player).countOneBits())
            }
            val lead = state.count(Player.ONE) - state.count(Player.TWO)
            assertEquals(Integer.signum(lead), Integer.signum(board.score()))
        }
    }

    @Test fun `takes a win and stops a loss`() {
        val wins = positions(400).filter { state -> moves.any { state.wins(it) } }.take(20).toList()
        val dangers = positions(2000).filter { state ->
            moves.any { state.loses(it) } && moves.any { state.isLegal(it) && !state.loses(it) }
        }.take(20).toList()
        assertTrue(wins.isNotEmpty() && dangers.isNotEmpty())
        for (level in listOf(Level.MEDIUM, Level.HARD)) {
            for (state in wins) assertTrue(state.wins(Reversi.computerMove(state, level, Random(1))))
            for (state in dangers) assertTrue(!state.loses(Reversi.computerMove(state, level, Random(1))))
        }
    }

    @Test fun `HARD plays the last moves perfectly`() {
        /** Who wins with best play from both: 1, 0 or -1 for [player]. */
        fun result(state: ReversiState, player: Player): Int = when (val outcome = state.outcome) {
            is Outcome.Win -> if (outcome.player == player) 1 else -1
            Outcome.Draw -> 0
            Outcome.InProgress -> {
                val results = moves.asSequence().mapNotNull { state.play(it) }.map { result(it, player) }
                if (state.turn == player) results.max() else results.min()
            }
        }
        val late = positions(30).filter { it.count(Player.ONE) + it.count(Player.TWO) == SQUARES - 7 }.toList()
        assertTrue(late.size > 10)
        for (state in late) {
            val next = state.play(Reversi.computerMove(state, Level.HARD, Random(1)))!!
            assertEquals(result(state, state.turn), result(next, state.turn))
        }
    }

    @Test fun `each level beats the one below`() {
        assertTrue(Reversi.tournament(Level.EASY, null, 20) >= 15)
        assertTrue(Reversi.tournament(Level.MEDIUM, Level.EASY, 20, opening = 2) >= 15)
        assertTrue(Reversi.tournament(Level.HARD, Level.MEDIUM, 2, opening = 2) >= 1.5)
    }
}
