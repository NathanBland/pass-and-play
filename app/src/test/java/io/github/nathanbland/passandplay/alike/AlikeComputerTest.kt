package io.github.nathanbland.passandplay.alike

import io.github.nathanbland.passandplay.Outcome
import io.github.nathanbland.passandplay.Player
import io.github.nathanbland.passandplay.computer.Level
import io.github.nathanbland.passandplay.computer.computerMove
import io.github.nathanbland.passandplay.computer.tournament
import io.github.nathanbland.passandplay.isOver
import io.github.nathanbland.passandplay.ultimate.isSafe
import io.github.nathanbland.passandplay.ultimate.legal
import io.github.nathanbland.passandplay.ultimate.randomPositions
import io.github.nathanbland.passandplay.ultimate.winsNow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

private const val CODES = PIECES + CELLS

class AlikeComputerTest {
    @Test
    fun `the fast board agrees with the game and undo restores it`() {
        val random = Random(1)
        repeat(300) {
            var state = AlikeState(if (it % 2 == 0) Player.ONE else Player.TWO)
            val board = AlikeSearchBoard(state)
            val start = board.moves().toList() to board.key
            var played = 0
            while (!state.isOver) {
                assertEquals(expectedMoves(state), board.moves().sorted())
                assertEquals(if (state.turn == state.first) 0 else 1, board.side)
                assertEquals(AlikeSearchBoard(state).key, board.key)
                assertEquals(false, board.over)
                val move = state.legal(CODES).random(random)
                state = state.play(move)!!
                board.play(move)
                played++
            }
            assertTrue(board.over)
            val winner = (state.outcome as? Outcome.Win)?.player
            assertEquals(winner?.let { if (it == state.first) 1 else -1 } ?: 0, Integer.signum(board.score()))
            repeat(played) { board.undo() }
            assertEquals(start, board.moves().toList() to board.key)
        }
    }

    /** The legal moves, less the ones the board rightly leaves out. */
    private fun expectedMoves(state: AlikeState): List<Int> {
        val legal = state.legal(CODES)
        if (state.hand == null) return legal.filter { state.isSafe(it, CODES) }.ifEmpty { legal }
        val win = legal.firstOrNull { state.winsNow(it, CODES) }
        return if (win == null) legal else listOf(win)
    }

    @Test
    fun `medium and hard take a win and never hand one over`() {
        val positions = randomPositions(::AlikeState, CODES, seed = 2)
        val winnable = positions.filter { state -> state.legal(CODES).any { state.winsNow(it, CODES) } }.take(20)
        val risky = positions.filter { state ->
            val legal = state.legal(CODES)
            state.hand == null && legal.count { state.isSafe(it, CODES) } in 1 until legal.size
        }.take(10).toList()
        for (level in listOf(Level.MEDIUM, Level.HARD)) {
            for (state in winnable) assertTrue(state.winsNow(Alike.computerMove(state, level, Random(3)), CODES))
            for (state in risky) assertTrue(state.isSafe(Alike.computerMove(state, level, Random(3)), CODES))
        }
    }

    @Test
    fun `hard plays the end of the game perfectly`() {
        val endings = randomPositions(::AlikeState, CODES, seed = 4)
            .filter { state -> state.board.count { it == null } == 6 && state.hand != null }
            .take(20)
        for (state in endings) {
            var at = state
            // Both moves of a turn must hold on to the best result there is.
            do {
                val best = result(at)
                val move = Alike.computerMove(at, Level.HARD, Random(5))
                val next = at.play(move)!!
                assertEquals(best, if (next.turn == at.turn) result(next) else -result(next))
                at = next
            } while (!at.isOver && at.turn == state.turn)
        }
    }

    /** 1 if the player to move can force a win, -1 if they are sure to lose, and 0 for a draw. */
    private fun result(state: AlikeState): Int {
        when (val outcome = state.outcome) {
            is Outcome.Win -> return if (outcome.player == state.turn) 1 else -1
            Outcome.Draw -> return 0
            Outcome.InProgress -> Unit
        }
        var best = -1
        for (move in state.legal(CODES)) {
            val next = state.play(move)!!
            best = maxOf(best, if (next.turn == state.turn) result(next) else -result(next))
            if (best == 1) break
        }
        return best
    }

    @Test
    fun `each level beats the one below`() {
        assertTrue(Alike.tournament(Level.EASY, null, games = 40, opening = 2) >= 32.0)
        assertTrue(Alike.tournament(Level.MEDIUM, Level.EASY, games = 40, opening = 2) >= 30.0)
        assertTrue(Alike.tournament(Level.HARD, Level.MEDIUM, games = 20, opening = 2) >= 14.0)
    }
}
