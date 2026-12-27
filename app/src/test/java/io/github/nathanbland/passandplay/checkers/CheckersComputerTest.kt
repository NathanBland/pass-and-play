package io.github.nathanbland.passandplay.checkers

import io.github.nathanbland.passandplay.Player
import io.github.nathanbland.passandplay.computer.Level
import io.github.nathanbland.passandplay.computer.computerMove
import io.github.nathanbland.passandplay.computer.tournament
import io.github.nathanbland.passandplay.isOver
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class CheckersComputerTest {
    private fun check(state: CheckersState, board: CheckersSearchBoard) {
        val fresh = CheckersSearchBoard(state)
        assertEquals(if (state.turn == state.first) 0 else 1, board.side)
        assertEquals(fresh.key, board.key)
        // Draws by repetition and the 40-move rule are left to the game.
        if (state.drawReason != null) return
        assertEquals(state.isOver, board.over)
        if (state.isOver) {
            assertEquals(state.turn == state.first, board.score() < 0)
        } else {
            assertEquals(state.legalMoves.toSet(), board.moves().toSet())
            assertEquals(fresh.score(), board.score())
        }
    }

    @Test fun `the fast board follows the rules`() {
        val random = Random(1)
        repeat(300) { game ->
            var state = CheckersState(if (game % 2 == 0) Player.ONE else Player.TWO)
            val board = CheckersSearchBoard(state)
            var plies = 0
            while (!state.isOver && plies < 120) {
                check(state, board)
                val key = board.key
                val moves = board.moves()
                board.play(moves.random(random))
                board.undo()
                assertEquals(key, board.key)
                assertArrayEquals(moves, board.moves())
                val move = state.legalMoves.random(random)
                state = state.play(move)!!
                board.play(move)
                plies++
            }
            check(state, board)
        }
    }

    /** A square named as on a chessboard, a1 being red's lower left. */
    private fun square(name: String) = (8 - (name[1] - '0')) * 8 + (name[0] - 'a')

    private fun move(from: String, to: String) = square(from) * 64 + square(to)

    /** Pieces such as "rc3 Wd4": r and w are red and white men, R and W kings. Red moves first. */
    private fun position(pieces: String): CheckersState {
        val cells = CharArray(64) { '.' }
        for (piece in pieces.split(" ")) cells[square(piece.drop(1))] = piece[0]
        return CheckersState.at(Player.ONE, Player.ONE, *Array(8) { String(cells, it * 8, 8) })
    }

    private fun choice(pieces: String, level: Level, seed: Int = 1) =
        Checkers.computerMove(position(pieces), level, Random(seed))

    /** Stepping to b2 leaves White no move; stepping there from c1 would let White jump it. */
    @Test fun `wins at once and does not give a piece away`() {
        for (level in Level.entries) {
            for (seed in 1..5) assertEquals("$level", move("a1", "b2"), choice("rc1 ra1 wa3", level, seed))
        }
    }

    @Test fun `does not walk into a jump`() {
        for (level in listOf(Level.MEDIUM, Level.HARD)) {
            for (seed in 1..5) assertNotEquals("$level", move("c3", "d4"), choice("rc3 rh2 we5 wh8", level, seed))
        }
    }

    @Test fun `takes the double jump`() {
        for (level in Level.entries) {
            assertEquals(move("c1", "e3"), choice("rc1 rg1 wd2 wd4 wh8", level))
        }
    }

    /** Red gives up a man so that the jump which takes it lands where two more can be jumped. */
    @Test fun `hard gives one man to take two`() {
        val state = position("rc3 re3 rg1 rh2 wb6 wd6 wf6 wh8 wa7")
        var next = state
        val random = Random(1)
        repeat(3) { next = next.play(Checkers.computerMove(next, Level.HARD, random))!! }
        assertTrue(next.count(Player.ONE) - next.count(Player.TWO) >= state.count(Player.ONE) - state.count(Player.TWO))
    }

    @Test fun `each level is stronger than the one below`() {
        assertTrue(Checkers.tournament(Level.EASY, null, 10, opening = 2) >= 8.0)
        assertTrue(Checkers.tournament(Level.MEDIUM, Level.EASY, 10, opening = 2) >= 8.0)
        assertTrue(Checkers.tournament(Level.HARD, Level.MEDIUM, 2, opening = 2) >= 1.5)
    }
}
