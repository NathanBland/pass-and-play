package io.github.nathanbland.passandplay.mancala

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

class MancalaComputerTest {
    private val pits = 0 until SIDE_PITS

    private fun positions(games: Int) = (0 until games).asSequence().flatMap { seed ->
        val random = Random(seed)
        generateSequence(Mancala.start(Player.entries[seed % 2])) { state ->
            pits.filter { state.canSow(it) }.randomOrNull(random)?.let { state.play(it) }
        }.filter { !it.isOver }
    }

    private fun MancalaState.wins(move: Int) = play(move)?.outcome == Outcome.Win(turn)

    private fun MancalaState.loses(move: Int): Boolean {
        val next = play(move) ?: return false
        if (next.outcome == Outcome.Win(turn.other)) return true
        return next.turn != turn && pits.any { next.wins(it) }
    }

    @Test fun `the fast board agrees with the real game`() {
        for (seed in 0 until 300) {
            val random = Random(seed)
            var state = Mancala.start(Player.entries[seed % 2])
            val board = MancalaSearchBoard(state)
            while (!state.isOver) {
                assertEquals(pits.filter { state.canSow(it) }.toSet(), board.moves().toSet())
                assertEquals(state.turn.ordinal, board.side)
                val before = board.holes.toList() to board.key
                val move = board.moves().random(random)
                board.play(move)
                board.undo()
                assertEquals(before, board.holes.toList() to board.key)
                board.play(move)
                state = state.play(move)!!
                assertEquals(state.isOver, board.over)
                assertEquals(state.holes, board.holes.toList())
            }
            val lead = state.holes[store(Player.ONE)] - state.holes[store(Player.TWO)]
            assertEquals(Integer.signum(lead), Integer.signum(board.score()))
        }
    }

    @Test fun `takes a win and stops a loss`() {
        val wins = positions(200).filter { state -> pits.any { state.wins(it) } }.take(20).toList()
        val dangers = positions(2000).filter { state ->
            pits.any { state.loses(it) } && pits.any { state.canSow(it) && !state.loses(it) }
        }.take(20).toList()
        assertTrue(wins.isNotEmpty() && dangers.isNotEmpty())
        for (level in listOf(Level.MEDIUM, Level.HARD)) {
            for (state in wins) assertTrue(state.wins(Mancala.computerMove(state, level, Random(1))))
            for (state in dangers) assertTrue(!state.loses(Mancala.computerMove(state, level, Random(1))))
        }
    }

    @Test fun `HARD opens with the known best moves`() {
        val start = Mancala.start(Player.ONE)
        assertEquals(2, Mancala.computerMove(start, Level.HARD, Random(1)))
        assertEquals(5, Mancala.computerMove(start.play(2)!!, Level.HARD, Random(1)))
    }

    @Test fun `each level beats the one below`() {
        assertTrue(Mancala.tournament(Level.EASY, null, 100) >= 75)
        assertTrue(Mancala.tournament(Level.MEDIUM, Level.EASY, 40, opening = 2) >= 30)
        assertTrue(Mancala.tournament(Level.HARD, Level.MEDIUM, 2, opening = 2) >= 1.5)
    }
}
