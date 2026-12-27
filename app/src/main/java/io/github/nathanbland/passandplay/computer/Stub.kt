package io.github.nathanbland.passandplay.computer

import io.github.nathanbland.passandplay.Position

/** Stands in until a game has a computer player of its own. */
fun <S : Position<S>> stub(moves: Int) = Computer<S> { state, _, thinking ->
    (0 until moves).filter { state.play(it) != null }.random(thinking.random)
}
