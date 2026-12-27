package io.github.nathanbland.passandplay.morris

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

private const val CODES = (POINTS + 1) * (POINTS + 1)

class MorrisComputerTest {
    @Test
    fun `the fast board agrees with the game and undo restores it`() {
        val random = Random(1)
        repeat(100) {
            var state = MorrisState(if (it % 2 == 0) Player.ONE else Player.TWO)
            val board = MorrisSearchBoard(state)
            val start = board.moves().toList() to board.key
            var played = 0
            while (!state.isOver) {
                assertEquals(state.legalMoves.sorted(), board.moves().sorted())
                assertEquals(if (state.turn == state.first) 0 else 1, board.side)
                assertEquals(MorrisSearchBoard(state).key, board.key)
                assertEquals(false, board.over)
                val move = state.legalMoves.random(random)
                state = state.play(move)!!
                board.play(move)
                played++
            }
            // The board knows nothing of draws.
            val winner = (state.outcome as? Outcome.Win)?.player
            assertEquals(winner != null, board.over)
            if (winner != null) assertEquals(if (winner == state.first) 1 else -1, Integer.signum(board.score()))
            repeat(played) { board.undo() }
            assertEquals(start, board.moves().toList() to board.key)
        }
    }

    @Test
    fun `medium and hard take a win and stop one`() {
        val positions = randomPositions(::MorrisState, CODES, seed = 2)
        val winnable = positions.filter { state -> state.legalMoves.any { state.winsNow(it, CODES) } }.take(10)
        val threatened = positions.filter { state ->
            val legal = state.legalMoves
            legal.none { state.winsNow(it, CODES) } && legal.count { state.isSafe(it, CODES) } in 1 until legal.size
        }.take(4).toList()
        for (level in listOf(Level.MEDIUM, Level.HARD)) {
            for (state in winnable) assertTrue(state.winsNow(Morris.computerMove(state, level, Random(3)), CODES))
            for (state in threatened) assertTrue(state.isSafe(Morris.computerMove(state, level, Random(3)), CODES))
        }
    }

    @Test
    fun `every level closes or blocks a mill`() {
        val closing = at("ww.......bb.............", whiteHand = 7, blackHand = 7)
        for (level in Level.entries) assertEquals(moveOf(HAND, 2), Morris.computerMove(closing, level, Random(1)))
        val blocking = at("ww.......b..............", turn = Player.TWO, whiteHand = 7, blackHand = 8)
        for (level in listOf(Level.MEDIUM, Level.HARD)) {
            assertEquals(moveOf(HAND, 2), Morris.computerMove(blocking, level, Random(1)))
        }
    }

    @Test
    fun `hard threatens two mills at once`() {
        // White at 1 and 9 can take the corner between them, and black cannot cover both ends.
        val state = at(".w.......w..b......b....", whiteHand = 7, blackHand = 7)
        val next = state.play(Morris.computerMove(state, Level.HARD, Random(1)))!!
        val threats = LINES.count { line ->
            line.count { next[it]?.player == Player.ONE } == 2 && line.count { next[it] == null } == 1
        }
        assertTrue(threats >= 2)
    }

    private fun at(points: String, turn: Player = Player.ONE, whiteHand: Int, blackHand: Int) =
        MorrisState.at(Player.ONE, turn, points, whiteHand, blackHand)

    @Test
    fun `each level beats the one below`() {
        assertTrue(Morris.tournament(Level.EASY, null, games = 20, opening = 2) >= 16.0)
        assertTrue(Morris.tournament(Level.MEDIUM, Level.EASY, games = 20, opening = 2) >= 15.0)
        assertTrue(Morris.tournament(Level.HARD, Level.MEDIUM, games = 4, opening = 2) >= 3.0)
    }
}
