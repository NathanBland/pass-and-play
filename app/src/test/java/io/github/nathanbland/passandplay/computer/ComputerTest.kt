package io.github.nathanbland.passandplay.computer

import io.github.nathanbland.passandplay.GAMES
import io.github.nathanbland.passandplay.GameInfo
import io.github.nathanbland.passandplay.Player
import io.github.nathanbland.passandplay.Position
import io.github.nathanbland.passandplay.isOver
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

/** What has to hold for the computer in every game. Each game tests how well its own one plays. */
class ComputerTest {
    private fun <S : Position<S>> GameInfo<S>.randomGames(count: Int, visit: (S, Random) -> Unit) = repeat(count) { seed ->
        val random = Random(seed)
        var state = start(Player.entries[seed % 2])
        while (!state.isOver) {
            if (random.nextInt(8) == 0) visit(state, random)
            state = state.play(randomMove(state, random))!!
        }
    }

    @Test fun `every level always has a legal move`() {
        for (game in GAMES) {
            game.randomGames(4) { state, random ->
                // computerMove checks it.
                game.legalAt(state, listOf(Level.EASY, Level.MEDIUM, Level.HARD)[random.nextInt(3)], random)
            }
        }
    }

    private fun <S : Position<S>> GameInfo<S>.legalAt(state: Position<*>, level: Level, random: Random) {
        @Suppress("UNCHECKED_CAST")
        assertTrue(computerMove(state as S, level, random) >= 0)
    }
}
