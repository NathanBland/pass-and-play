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

class PopOutComputerTest {
    private val all = 0 until 2 * COLUMNS

    private fun move(state: PopOutState, level: Level) = PopOut.computerMove(state, level, Random(1))

    private fun PopOutState.winsFor(player: Player) = all.filter { play(it)?.outcome == Outcome.Win(player) }

    @Test fun `the fast board agrees with the game`() {
        for (seed in 0 until 300) {
            val random = Random(seed)
            var state = PopOutState(Player.entries[seed % 2])
            val board = PopOutBits(state)
            var turns = 0
            while (!state.isOver && turns++ < 100) {
                assertEquals(state.turn.ordinal, board.side)
                assertEquals(PopOutBits(state).key, board.key)
                val key = board.key
                val legal = all.filter { state.play(it) != null }
                assertEquals(legal, all.filter(board::canPlay))
                assertTrue(board.moves().all { it in legal })
                for (move in legal) {
                    val outcome = state.play(move)!!.outcome
                    board.play(move)
                    assertEquals(outcome is Outcome.Win, board.over)
                    if (outcome is Outcome.Win) {
                        assertEquals(if (outcome.player == Player.ONE) WIN else -WIN, board.score())
                    }
                    board.undo()
                    assertEquals(key, board.key)
                    assertEquals(state.turn.ordinal, board.side)
                    assertTrue(!board.over)
                }
                val move = randomMove(state, random)
                board.play(move)
                state = state.play(move)!!
            }
        }
    }

    @Test fun `takes a win and stops a loss, by popping too`() {
        var wins = 0
        var losses = 0
        var pops = 0
        for (seed in 0 until 300) {
            val random = Random(seed)
            var state = PopOutState(Player.ONE)
            repeat(8 + random.nextInt(20)) { if (!state.isOver) state = state.play(randomMove(state, random))!! }
            if (state.isOver) continue
            val legal = all.filter { state.play(it) != null }
            val winning = state.winsFor(state.turn)
            val safe = legal.filter { move ->
                val next = state.play(move)!!
                next.outcome != Outcome.Win(state.turn.other) && next.winsFor(state.turn.other).isEmpty()
            }
            val wanted = winning.ifEmpty { safe }
            if (wanted.isEmpty() || wanted.size == legal.size) continue
            if (winning.isNotEmpty()) wins++ else losses++
            if (wanted.all { it >= COLUMNS }) pops++
            assertTrue(move(state, Level.MEDIUM) in wanted)
            if (seed % 4 == 0) assertTrue(move(state, Level.HARD) in wanted)
        }
        assertTrue(wins > 20 && losses > 20 && pops > 0)
    }

    @Test fun `hard builds an open three`() {
        val state = listOf(3, 3, 2, 2).fold(PopOutState(Player.ONE)) { state, column -> state.play(column)!! }
        assertTrue(move(state, Level.HARD) in listOf(1, 4))
    }

    @Test fun `each level beats the one below`() {
        assertTrue(PopOut.tournament(Level.EASY, null, 40, opening = 2) >= 32)
        assertTrue(PopOut.tournament(Level.MEDIUM, Level.EASY, 40, opening = 2) >= 30)
        val points = PopOut.tournament(Level.HARD, Level.MEDIUM, 20, opening = 2)
        assertTrue("$points", points >= 14)
    }
}
