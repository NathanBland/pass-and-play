package io.github.nathanbland.passandplay.dots

import io.github.nathanbland.passandplay.Player
import io.github.nathanbland.passandplay.computer.Level
import io.github.nathanbland.passandplay.computer.computerMove
import io.github.nathanbland.passandplay.computer.tournament
import io.github.nathanbland.passandplay.isOver
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class DotsComputerTest {
    private val levels = listOf(Level.MEDIUM, Level.HARD)

    private fun board(state: DotsAndBoxesState) = DotsSearchBoard(state, Random(1))

    private fun DotsAndBoxesState.draw(vararg moves: Int) = moves.fold(this) { state, move -> state.play(move)!! }

    private fun DotsAndBoxesState.open() = (0 until LINES).filter { canDraw(it) }

    private fun DotsAndBoxesState.move(level: Level) = DotsAndBoxes.computerMove(this, level, Random(1))

    @Test fun `the fast board agrees with the real game`() {
        for (seed in 0 until 100) {
            val random = Random(seed)
            var state = DotsAndBoxes.start(Player.entries[seed % 2])
            val board = board(state)
            while (!state.isOver) {
                assertTrue(board.moves().all { state.canDraw(it) })
                assertEquals(state.turn.ordinal, board.side)
                val before = listOf(board.drawn, board.key, board.score.toList(), board.sidesDrawn.toList())
                val move = state.open().random(random)
                board.play(move)
                board.undo()
                board.playOut(IntArray(LINES) { it })
                assertEquals(before, listOf(board.drawn, board.key, board.score.toList(), board.sidesDrawn.toList()))
                board.play(move)
                state = state.play(move)!!
                assertEquals(Player.entries.map { state.count(it) }, board.score.toList())
            }
            assertTrue(board.over)
            assertEquals(state.count(Player.ONE) > state.count(Player.TWO), board.score() > 0)
        }
    }

    @Test fun `chains and loops are worth what playing them out says`() {
        /** The best lead in boxes still to be had, found by trying every line. */
        fun best(state: DotsAndBoxesState, known: HashMap<Long, Int>): Int {
            if (state.isOver) return 0
            var drawn = 0L
            state.lines.forEachIndexed { line, owner -> if (owner != null) drawn = drawn or (1L shl line) }
            known[drawn]?.let { return it }
            val value = state.open().maxOf { move ->
                val next = state.play(move)!!
                if (next.claimed > 0) next.claimed + best(next, known) else -best(next, known)
            }
            known[drawn] = value
            return value
        }
        var checked = 0
        for (seed in 0 until 100) {
            val random = Random(seed)
            var state = DotsAndBoxes.start(Player.ONE)
            while (!state.isOver) {
                val board = board(state)
                val settled = board.settledLead()
                if (settled != null && state.open().size <= 14) {
                    val lead = state.count(state.turn) - state.count(state.turn.other)
                    assertEquals("seed $seed", lead + best(state, HashMap()), settled)
                    checked++
                    break
                }
                // Claim what there is, or else draw without giving anything away for as long as that lasts.
                val claim = (0 until BOXES).firstOrNull { board.sidesDrawn[it] == 3 }?.let { board.openLine(it) }
                val safe = state.open().filter { board.isSafe(it) }
                state = state.play(claim ?: (safe.ifEmpty { state.open() }).random(random))!!
            }
        }
        assertTrue("$checked", checked > 30)
    }

    @Test fun `claims a box and gives none away`() {
        // Three sides of the top left box, then three lines well away from it.
        val ready = DotsAndBoxes.start(Player.ONE).draw(0, 30, 5)
        for (level in levels) assertEquals(31, ready.move(level))

        // Two sides of the top left box.
        val careful = DotsAndBoxes.start(Player.ONE).draw(0, 30)
        for (level in levels) assertTrue(careful.move(level) !in listOf(5, 31))
    }

    @Test fun `HARD keeps control by declining the last two boxes of a chain`() {
        // Every horizontal line leaves five chains of five boxes; then the first one is opened.
        var state = DotsAndBoxes.start(Player.ONE).draw(*IntArray(HORIZONTAL_LINES) { it }).draw(30)
        for (take in 31..33) {
            assertEquals(take, state.move(Level.HARD))
            state = state.draw(take)
        }
        assertEquals(35, state.move(Level.HARD))
        assertEquals(34, state.move(Level.MEDIUM))
    }

    @Test fun `each level beats the one below`() {
        assertTrue(DotsAndBoxes.tournament(Level.EASY, null, 40) >= 32)
        assertTrue(DotsAndBoxes.tournament(Level.MEDIUM, Level.EASY, 40, opening = 2) >= 30)
        assertTrue(DotsAndBoxes.tournament(Level.HARD, Level.MEDIUM, 2, opening = 2) >= 1.5)
    }
}
