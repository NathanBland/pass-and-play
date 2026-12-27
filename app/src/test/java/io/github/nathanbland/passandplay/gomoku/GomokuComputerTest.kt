package io.github.nathanbland.passandplay.gomoku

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

class GomokuComputerTest {
    private fun at(row: Int, column: Int) = row * SIZE + column

    /** A position with [one]'s and [two]'s stones, and [Player.ONE] or [Player.TWO] to move by their number. */
    private fun position(one: List<Int>, two: List<Int>): GomokuState {
        var state = GomokuState(Player.ONE)
        for (i in 0 until one.size + two.size) state = state.play(if (i % 2 == 0) one[i / 2] else two[i / 2])!!
        return state
    }

    private fun move(state: GomokuState, level: Level) = Gomoku.computerMove(state, level, Random(1))

    private fun snapshot(board: GomokuBits) = (0 until POINTS).filter(board::isEmpty).map {
        listOf(it, board.urgency(0, it), board.urgency(1, it))
    } to listOf(board.side, board.key, board.over, board.score())

    @Test fun `the fast board agrees with the game`() {
        for (seed in 0 until 30) {
            val random = Random(seed)
            var state = GomokuState(Player.entries[seed % 2])
            val board = GomokuBits(state, 12)
            var turns = 0
            while (!state.isOver) {
                assertTrue(!board.over)
                assertEquals(state.turn.ordinal, board.side)
                val before = snapshot(board)
                if (turns++ % 16 == 0) assertEquals(snapshot(GomokuBits(state, 12)), before)
                val moves = board.moves()
                assertTrue(moves.isNotEmpty() && moves.all(state::canPlay))
                for (move in moves) {
                    board.play(move)
                    assertEquals(state.play(move)!!.outcome is Outcome.Win, board.over)
                    board.undo()
                }
                assertEquals(before, snapshot(board))
                // Mostly sensible moves, so that games end in a line rather than a full board.
                val move = if (random.nextInt(3) == 0) randomMove(state, random) else moves.random(random)
                board.play(move)
                state = state.play(move)!!
            }
            assertTrue(board.over)
            val outcome = state.outcome
            val score = if (outcome is Outcome.Win) (if (outcome.player == Player.ONE) WIN else -WIN) else 0
            assertEquals(score, board.score())
        }
    }

    @Test fun `opens in the middle`() {
        for (level in Level.entries) assertEquals(at(7, 7), move(GomokuState(Player.ONE), level))
    }

    @Test fun `takes five and stops five`() {
        val four = listOf(at(7, 3), at(7, 4), at(7, 5), at(7, 6))
        val others = listOf(at(7, 2), at(2, 2), at(2, 5), at(12, 9))
        val mine = position(four, others)
        val theirs = position(four.dropLast(1) + at(7, 6), others.dropLast(1))
        for (level in listOf(Level.MEDIUM, Level.HARD)) {
            assertEquals(at(7, 7), move(mine, level))
            assertEquals(at(7, 7), move(theirs, level))
        }
    }

    @Test fun `stops an open three`() {
        val state = position(listOf(at(7, 5), at(7, 6), at(7, 7)), listOf(at(2, 2), at(12, 11)))
        for (level in listOf(Level.MEDIUM, Level.HARD)) {
            assertTrue(move(state, level) in listOf(at(7, 4), at(7, 8)))
        }
    }

    @Test fun `hard wins with a four and a three`() {
        val state = position(
            listOf(at(7, 3), at(7, 4), at(7, 5), at(5, 6), at(6, 6)),
            listOf(at(7, 2), at(2, 2), at(2, 12), at(12, 2), at(12, 12)),
        )
        assertEquals(at(7, 6), move(state, Level.HARD))
    }

    @Test fun `hard makes two open threes at once`() {
        val state = position(
            listOf(at(7, 5), at(7, 6), at(5, 7), at(6, 7)),
            listOf(at(2, 2), at(2, 12), at(12, 2), at(12, 12)),
        )
        assertEquals(at(7, 7), move(state, Level.HARD))
    }

    @Test fun `hard stops two open threes before they are made`() {
        val state = position(
            listOf(at(7, 5), at(7, 6), at(5, 7), at(6, 7)),
            listOf(at(2, 2), at(2, 12), at(12, 2)),
        )
        val next = state.play(move(state, Level.HARD))!!
        val board = GomokuBits(next, 12)
        // No single stone can now give the other side an unstoppable threat.
        assertEquals(-1, FourHunt(board).winningMove())
        assertEquals(0, board.count(board.side, FORCING))
    }

    @Test fun `each level beats the one below`() {
        assertTrue(Gomoku.tournament(Level.EASY, null, 20, opening = 2) >= 16)
        assertTrue(Gomoku.tournament(Level.MEDIUM, Level.EASY, 20, opening = 2) >= 15)
        assertEquals(2.0, Gomoku.tournament(Level.HARD, Level.MEDIUM, 2, opening = 2), 0.0)
    }
}
