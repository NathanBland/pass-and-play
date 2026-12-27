package io.github.nathanbland.passandplay.ultimate

import io.github.nathanbland.passandplay.Outcome
import io.github.nathanbland.passandplay.Player
import io.github.nathanbland.passandplay.Position
import io.github.nathanbland.passandplay.isOver
import kotlin.random.Random

/** Every legal move among the codes below [codes]. */
internal fun <S : Position<S>> S.legal(codes: Int): List<Int> = (0 until codes).filter { play(it) != null }

/** The positions of random games, in the order they came up. */
internal fun <S : Position<S>> randomPositions(start: (Player) -> S, codes: Int, seed: Int): Sequence<S> = sequence {
    val random = Random(seed)
    while (true) {
        var state = start(Player.ONE)
        while (!state.isOver) {
            yield(state)
            state = state.play(state.legal(codes).random(random))!!
        }
    }
}

/** Whether [move] wins before the other player gets to do anything. */
internal fun <S : Position<S>> S.winsNow(move: Int, codes: Int): Boolean {
    val next = play(move)!!
    return next.outcome == Outcome.Win(turn) ||
        !next.isOver && next.turn == turn && next.legal(codes).any { next.winsNow(it, codes) }
}

/** Whether [move] leaves the other player no way to win on their next turn. */
internal fun <S : Position<S>> S.isSafe(move: Int, codes: Int, mover: Player = turn): Boolean {
    val next = play(move)!!
    return when {
        next.isOver -> next.outcome != Outcome.Win(mover.other)
        next.turn == mover -> next.legal(codes).any { next.isSafe(it, codes, mover) }
        else -> next.legal(codes).none { next.winsNow(it, codes) }
    }
}
