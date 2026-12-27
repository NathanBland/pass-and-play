package io.github.nathanbland.passandplay.ultimate

import io.github.nathanbland.passandplay.Outcome
import io.github.nathanbland.passandplay.Player
import io.github.nathanbland.passandplay.computer.Level
import io.github.nathanbland.passandplay.computer.computerMove
import io.github.nathanbland.passandplay.computer.tournament
import io.github.nathanbland.passandplay.isOver
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

private const val CODES = 81

class UltimateComputerTest {
    @Test
    fun `the fast board agrees with the game and undo restores it`() {
        val random = Random(1)
        repeat(200) {
            var state = UltimateState(if (it % 2 == 0) Player.ONE else Player.TWO)
            val board = UltimateSearchBoard(state)
            val start = board.moves().sortedArray() to board.key
            var played = 0
            while (!state.isOver) {
                val legal = state.legal(CODES)
                assertEquals(legal, board.moves().sorted())
                assertEquals(if (state.turn == state.first) 0 else 1, board.side)
                assertEquals(UltimateSearchBoard(state).key, board.key)
                assertEquals(false, board.over)
                val move = legal.random(random)
                state = state.play(move)!!
                board.play(move)
                played++
            }
            assertTrue(board.over)
            val winner = (state.outcome as? Outcome.Win)?.player
            assertEquals(winner?.let { if (it == state.first) 1 else -1 } ?: 0, Integer.signum(board.score()))
            repeat(played) { board.undo() }
            assertArrayEquals(start.first, board.moves().sortedArray())
            assertEquals(start.second, board.key)
        }
    }

    @Test
    fun `medium and hard take a win and stop one`() {
        val positions = randomPositions(::UltimateState, CODES, seed = 2)
        val winnable = positions.filter { state -> state.legal(CODES).any { state.winsNow(it, CODES) } }.take(20)
        val threatened = positions.filter { state ->
            val legal = state.legal(CODES)
            legal.none { state.winsNow(it, CODES) } && legal.count { state.isSafe(it, CODES) } in 1 until legal.size
        }.take(6).toList()
        for (level in listOf(Level.MEDIUM, Level.HARD)) {
            for (state in winnable) assertTrue(state.winsNow(Ultimate.computerMove(state, level, Random(3)), CODES))
            for (state in threatened) assertTrue(state.isSafe(Ultimate.computerMove(state, level, Random(3)), CODES))
        }
    }

    @Test
    fun `hard sets up a win that cannot be stopped`() {
        val forced = randomPositions(::UltimateState, CODES, seed = 4).filter { state ->
            val legal = state.legal(CODES)
            legal.none { state.winsNow(it, CODES) } && legal.any { state.forces(it) }
        }.take(4)
        for (state in forced) assertTrue(state.forces(Ultimate.computerMove(state, Level.HARD, Random(5))))
    }

    private fun UltimateState.forces(move: Int): Boolean {
        val next = play(move)!!
        return !next.isOver && next.legal(CODES).all { reply ->
            val after = next.play(reply)!!
            !after.isOver && after.legal(CODES).any { after.winsNow(it, CODES) }
        }
    }

    @Test
    fun `each level beats the one below`() {
        assertTrue(Ultimate.tournament(Level.EASY, null, games = 20, opening = 2) >= 15.0)
        assertTrue(Ultimate.tournament(Level.MEDIUM, Level.EASY, games = 20, opening = 2) >= 15.0)
        assertTrue(Ultimate.tournament(Level.HARD, Level.MEDIUM, games = 6, seed = 2, opening = 2) >= 4.5)
    }
}
