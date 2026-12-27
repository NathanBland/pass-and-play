package io.github.nathanbland.passandplay.walls

import io.github.nathanbland.passandplay.Outcome
import io.github.nathanbland.passandplay.Player.ONE
import io.github.nathanbland.passandplay.Player.TWO
import io.github.nathanbland.passandplay.computer.Level
import io.github.nathanbland.passandplay.computer.computerMove
import io.github.nathanbland.passandplay.computer.tournament
import io.github.nathanbland.passandplay.isOver
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class WallsComputerTest {
    private fun at(row: Int, column: Int) = row * 9 + column

    private fun play(vararg moves: Int) = moves.fold(WallsState(ONE)) { state, move ->
        requireNotNull(state.play(move)) { "illegal move $move" }
    }

    private fun board(state: WallsState, wide: Boolean = false) = WallsFastBoard(state, 200, wide)

    /** A random move, leaning towards walls so that plenty of them go up. */
    private fun any(state: WallsState, random: Random): Int {
        if (random.nextInt(3) == 0 || state.wallsLeft(state.turn) == 0) return state.steps.random(random)
        repeat(20) {
            val wall = random.nextInt(FIRST_WALL, MOVES)
            if (state.play(wall) != null) return wall
        }
        return state.steps.random(random)
    }

    @Test fun `the fast board agrees with the game and undo restores it`() {
        val random = Random(5)
        repeat(25) {
            var state = WallsState(if (it % 2 == 0) ONE else TWO)
            val board = board(state)
            val keys = mutableListOf<Long>()
            val moves = mutableListOf<IntArray>()
            while (!state.isOver) {
                assertEquals(state.turn.ordinal, board.side)
                assertEquals(board(state).key, board.key)
                assertArrayEquals(board(state).moves(), board.moves())
                val offered = board(state, wide = true).moves()
                assertEquals(state.steps, offered.filter { move -> move < FIRST_WALL }.toSet())
                for (move in offered) assertTrue("$move", state.play(move) != null)
                keys.add(board.key)
                moves.add(board.moves())
                val move = any(state, random)
                state = state.play(move)!!
                board.play(move)
            }
            assertEquals(state.outcome is Outcome.Win, board.over)
            while (keys.isNotEmpty()) {
                board.undo()
                assertEquals(keys.removeAt(keys.lastIndex), board.key)
                assertArrayEquals(moves.removeAt(moves.lastIndex), board.moves())
            }
        }
    }

    /** Both pawns walk past each other until player one is a step from the goal, with [TWO] to move. */
    private val oneStepShort = intArrayOf(
        at(8, 3), at(0, 5), at(7, 3), at(1, 5), at(6, 3), at(2, 5), at(5, 3), at(3, 5), at(4, 3), at(4, 5),
        at(3, 3), at(5, 5), at(2, 3), at(6, 5), at(1, 3),
    )

    @Test fun `every level steps home`() {
        val state = play(*oneStepShort, at(6, 4))
        for (level in Level.entries) {
            for (seed in 0..2) {
                val next = state.play(WallRace.computerMove(state, level, Random(seed)))!!
                assertEquals(Outcome.Win(ONE), next.outcome)
            }
        }
    }

    @Test fun `medium and hard wall off a player about to get home`() {
        val state = play(*oneStepShort)
        for (level in listOf(Level.MEDIUM, Level.HARD)) {
            for (seed in 0..2) {
                val next = state.play(WallRace.computerMove(state, level, Random(seed)))!!
                assertTrue(next.steps.none { it / SIZE == 0 })
            }
        }
    }

    @Test fun `with no walls left hard runs the race out without dithering`() {
        val random = Random(11)
        repeat(4) {
            var state = WallsState(ONE)
            while (!state.isOver && (state.wallsLeft(ONE) > 0 || state.wallsLeft(TWO) > 0)) {
                val wall = random.nextInt(FIRST_WALL, MOVES)
                state = state.play(wall) ?: continue
            }
            var moves = 0
            while (!state.isOver) {
                state = state.play(WallRace.computerMove(state, Level.HARD, random))!!
                assertTrue(++moves < 120)
            }
            assertTrue(state.outcome is Outcome.Win)
        }
    }

    @Test fun `each level beats the one below`() {
        assertTrue(WallRace.tournament(Level.EASY, null, 20, opening = 2) >= 16)
        assertTrue(WallRace.tournament(Level.MEDIUM, Level.EASY, 12, opening = 2) >= 9)
        assertTrue(WallRace.tournament(Level.HARD, Level.MEDIUM, 4, opening = 2) >= 3)
    }
}
