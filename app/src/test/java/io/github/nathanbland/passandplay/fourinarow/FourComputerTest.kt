package io.github.nathanbland.passandplay.fourinarow

import io.github.nathanbland.passandplay.Outcome
import io.github.nathanbland.passandplay.Player
import io.github.nathanbland.passandplay.computer.Level
import io.github.nathanbland.passandplay.computer.WIN
import io.github.nathanbland.passandplay.computer.computerMove
import io.github.nathanbland.passandplay.computer.randomMove
import io.github.nathanbland.passandplay.computer.tournament
import io.github.nathanbland.passandplay.isOver
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class FourComputerTest {
    private fun position(vararg columns: Int) =
        columns.fold(FourState(Player.ONE)) { state, column -> state.play(column)!! }

    private fun move(state: FourState, level: Level) = FourInARow.computerMove(state, level, Random(1))

    @Test fun `the fast board agrees with the game`() {
        for (seed in 0 until 300) {
            val random = Random(seed)
            var state = FourState(Player.entries[seed % 2])
            val board = FourBits(state)
            while (true) {
                assertEquals(state.isOver, board.over)
                if (state.isOver) break
                assertEquals(state.turn.ordinal, board.side)
                assertEquals(FourBits(state).key, board.key)
                val key = board.key
                val moves = board.moves()
                assertTrue(moves.isNotEmpty() && moves.all(state::canDrop))
                for (column in 0 until COLUMNS) if (state.canDrop(column)) {
                    board.play(column)
                    board.undo()
                    assertEquals(key, board.key)
                    assertEquals(state.turn.ordinal, board.side)
                    assertTrue(!board.over)
                }
                val column = randomMove(state, random)
                board.play(column)
                state = state.play(column)!!
            }
            val outcome = state.outcome
            val score = if (outcome is Outcome.Win) (if (outcome.player == Player.ONE) WIN else -WIN) else 0
            assertEquals(score, board.score())
        }
    }

    @Test fun `takes a win and stops a loss`() {
        var wins = 0
        var losses = 0
        for (seed in 0 until 300) {
            val random = Random(seed)
            var state = FourState(Player.ONE)
            repeat(6 + random.nextInt(14)) { if (!state.isOver) state = state.play(randomMove(state, random))!! }
            if (state.isOver) continue
            val legal = (0 until COLUMNS).filter(state::canDrop)
            val winning = legal.filter { state.play(it)!!.outcome is Outcome.Win }
            val safe = legal.filter { move ->
                val next = state.play(move)!!
                (0 until COLUMNS).none { next.play(it)?.outcome is Outcome.Win }
            }
            val wanted = winning.ifEmpty { safe }
            if (wanted.isEmpty() || wanted.size == legal.size) continue
            if (winning.isNotEmpty()) wins++ else losses++
            assertTrue(move(state, Level.MEDIUM) in wanted)
            if (seed % 4 == 0) assertTrue(move(state, Level.HARD) in wanted)
        }
        assertTrue(wins > 20 && losses > 20)
    }

    @Test fun `hard builds an open three and stops one`() {
        assertTrue(move(position(3, 3, 2, 2), Level.HARD) in listOf(1, 4))
        assertTrue(move(position(3, 3, 2), Level.HARD) in listOf(1, 4))
    }

    @Test fun `each level beats the one below`() {
        assertTrue(FourInARow.tournament(Level.EASY, null, 40, opening = 2) >= 32)
        assertTrue(FourInARow.tournament(Level.MEDIUM, Level.EASY, 40, opening = 2) >= 30)
        assertTrue(FourInARow.tournament(Level.HARD, Level.MEDIUM, 4, opening = 2) >= 3)
    }
}
