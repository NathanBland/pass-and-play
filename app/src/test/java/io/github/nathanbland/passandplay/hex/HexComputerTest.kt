package io.github.nathanbland.passandplay.hex

import io.github.nathanbland.passandplay.Outcome
import io.github.nathanbland.passandplay.Player.ONE
import io.github.nathanbland.passandplay.computer.Level
import io.github.nathanbland.passandplay.computer.computerMove
import io.github.nathanbland.passandplay.computer.tournament
import io.github.nathanbland.passandplay.isOver
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class HexComputerTest {
    private fun at(row: Int, column: Int) = row * 9 + column

    private fun play(vararg moves: Int) = moves.fold(HexState(ONE)) { state, move ->
        requireNotNull(state.play(move)) { "illegal move $move" }
    }

    private fun HexFastBoard.matches(state: HexState) {
        for (cell in 0 until CELLS) assertEquals(state[cell]?.code ?: EMPTY, stones[cell])
        val winner = (state.outcome as? Outcome.Win)?.let { state.colorOf(it.player).code } ?: EMPTY
        assertEquals(winner, this.winner)
        if (!state.isOver) assertEquals(state.colorOf(state.turn).code, color)
    }

    /** The cells that would win at once for the color to move, found the slow way. */
    private fun winners(state: HexState) = (0 until CELLS).filter { state.play(it)?.outcome is Outcome.Win }

    @Test fun `the fast board agrees with the game and undo restores it`() {
        val random = Random(3)
        repeat(60) {
            var state = HexState(ONE)
            val board = HexFastBoard(state)
            val history = mutableListOf<IntArray>()
            while (!state.isOver) {
                board.matches(state)
                val wins = (0 until CELLS).filter { state[it] == null && board.wins(it, board.color) }
                assertEquals(winners(state), wins)
                var cell = random.nextInt(CELLS)
                while (!state.canPlay(cell)) cell = random.nextInt(CELLS)
                history.add(board.stones.copyOf())
                state = state.play(cell)!!
                board.play(cell)
            }
            board.matches(state)
            while (history.isNotEmpty()) {
                board.undo()
                assertArrayEquals(history.removeAt(history.lastIndex), board.stones)
                assertEquals(EMPTY, board.winner)
            }
            // Taken apart, the groups must work as they did to begin with.
            assertEquals(-1, board.winningCell(RED_STONE))
        }
    }

    @Test fun `a copy of a game in progress knows its groups`() {
        val state = play(*IntArray(16) { if (it % 2 == 0) at(it / 2, 4) else at(it / 2, 0) })
        val board = HexFastBoard(state)
        board.matches(state)
        assertTrue(board.wins(at(8, 4), RED_STONE))
    }

    @Test fun `medium and hard finish their own chain and stop the other's`() {
        // Red has eight of column 4 and Blue eight of column 0, with Red to move.
        val win = play(*IntArray(16) { if (it % 2 == 0) at(it / 2, 4) else at(it / 2, 0) })
        // Blue to move: only (8, 3) and (8, 4) finish Red's chain, and one of them is taken.
        val block = play(*IntArray(15) { if (it % 2 == 0) at(it / 2, 4) else at(8 - it / 2, if (it == 1) 3 else 0) })
        for (level in listOf(Level.MEDIUM, Level.HARD)) {
            for (seed in 0..2) {
                val random = Random(seed)
                assertTrue(win.play(Hex.computerMove(win, level, random))!!.isOver)
                assertEquals(at(8, 4), Hex.computerMove(block, level, random))
            }
        }
        assertTrue(win.play(Hex.computerMove(win, Level.EASY, Random(0)))!!.isOver)
    }

    @Test fun `hard repairs a bridge that is broken into`() {
        // Red holds column 4 except for bridges; Blue takes one half of the middle one.
        val state = play(at(1, 4), at(0, 0), at(3, 3), at(1, 0), at(5, 2), at(2, 0), at(7, 1), at(2, 4))
        assertEquals(at(2, 3), Hex.computerMove(state, Level.HARD, Random(1)))
    }

    @Test fun `the second player takes a strong opening and leaves a weak one`() {
        for (level in listOf(Level.MEDIUM, Level.HARD)) {
            assertEquals(SWAP, Hex.computerMove(play(40), level, Random(1)))
            assertTrue(Hex.computerMove(play(0), level, Random(1)) != SWAP)
            val opening = Hex.computerMove(HexState(ONE), level, Random(2))
            assertTrue(Hex.computerMove(play(opening), level, Random(3)) != SWAP)
        }
    }

    @Test fun `each level beats the one below`() {
        assertTrue(Hex.tournament(Level.EASY, null, 20, opening = 2) >= 16)
        assertTrue(Hex.tournament(Level.MEDIUM, Level.EASY, 10, opening = 2) >= 8)
        assertTrue(Hex.tournament(Level.HARD, Level.MEDIUM, 2, opening = 2) >= 2)
    }
}
