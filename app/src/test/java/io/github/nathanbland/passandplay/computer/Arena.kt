package io.github.nathanbland.passandplay.computer

import io.github.nathanbland.passandplay.GameInfo
import io.github.nathanbland.passandplay.Outcome
import io.github.nathanbland.passandplay.Player
import io.github.nathanbland.passandplay.Position
import io.github.nathanbland.passandplay.isOver
import kotlinx.coroutines.runBlocking
import kotlin.random.Random
import kotlin.time.Duration.Companion.hours

/** The move the computer makes, checked to be legal. The same [random] always gives the same one. */
fun <S : Position<S>> GameInfo<S>.computerMove(state: S, level: Level, random: Random): Int {
    val move = runBlocking { computer.move(state, level, Thinking(random, 1.hours)) }
    check(state.play(move) != null) { "$id $level played $move, which is illegal" }
    return move
}

/** A legal move picked at random, for a player worse than any computer. */
fun <S : Position<S>> randomMove(state: S, random: Random): Int {
    check(!state.isOver) { "The game is over" }
    while (true) random.nextInt(MOVES).let { if (state.play(it) != null) return it }
}

private const val MOVES = 4096 * 5

/**
 * Plays [games] games between two levels, where null moves at random, each starting half of them after
 * [opening] random moves. Returns [one]'s points out of [games]: a win is 1 and a draw a half.
 */
fun <S : Position<S>> GameInfo<S>.tournament(one: Level?, two: Level?, games: Int, seed: Int = 1, opening: Int = 0): Double {
    var points = 0.0
    for (game in 0 until games) {
        val random = Random(seed * 1000 + game / 2)
        var state = start(if (game % 2 == 0) Player.ONE else Player.TWO)
        var moves = 0
        while (!state.isOver) {
            val level = if (state.turn == Player.ONE) one else two
            state = state.play(
                if (level == null || moves < opening) randomMove(state, random) else computerMove(state, level, random),
            )!!
            moves++
        }
        points += when (val outcome = state.outcome) {
            is Outcome.Win -> if (outcome.player == Player.ONE) 1.0 else 0.0
            else -> 0.5
        }
    }
    return points
}
