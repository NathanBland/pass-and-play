package io.github.nathanbland.passandplay.chess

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

class ChessComputerTest {
    private fun ChessSearchBoard.leaves(depth: Int): Int {
        if (depth == 0) return 1
        var total = 0
        for (move in moves()) {
            play(move)
            total += leaves(depth - 1)
            undo()
        }
        return total
    }

    private fun leaves(text: String, depth: Int) = ChessSearchBoard(fen(text)).leaves(depth)

    /** The published move counts of the usual positions for testing move generators. */
    @Test fun `counts the same games as other programs`() {
        assertEquals(197_281, leaves("rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq - 0 1", 4))
        assertEquals(97_862, leaves("r3k2r/p1ppqpb1/bn2pnp1/3PN3/1p2P3/2N2Q1p/PPPBBPPP/R3K2R w KQkq - 0 1", 3))
        assertEquals(43_238, leaves("8/2p5/3p4/KP5r/1R3p1k/8/4P1P1/8 w - - 0 1", 4))
        assertEquals(9_467, leaves("r3k2r/Pppp1ppp/1b3nbN/nP6/BBP1P3/q4N2/Pp1P2PP/R2Q1RK1 w kq - 0 1", 3))
        assertEquals(62_379, leaves("rnbq1k1r/pp1Pbppp/2p5/8/2B5/8/PPP1NnPP/RNBQK2R w KQ - 1 8", 3))
    }

    private fun check(state: ChessState, board: ChessSearchBoard) {
        val fresh = ChessSearchBoard(state)
        assertEquals(if (state.whiteToMove) 0 else 1, board.side)
        assertEquals(fresh.key, board.key)
        if (state.end == End.REPETITION) return
        assertEquals(state.isOver, board.over)
        assertEquals(fresh.score(), board.score())
        if (!state.isOver) assertEquals(state.legalMoves.toSet(), board.moves().toSet())
        if (state.end == End.CHECKMATE) assertEquals(state.whiteToMove, board.score() < 0)
        if (state.isOver && state.end != End.CHECKMATE) assertEquals(0, board.score())
    }

    @Test fun `the fast board follows the rules`() {
        val random = Random(1)
        repeat(60) {
            var state = ChessState(Player.ONE)
            val board = ChessSearchBoard(state)
            var plies = 0
            while (!state.isOver && plies < 100) {
                check(state, board)
                val key = board.key
                val moves = board.moves()
                val score = board.score()
                board.play(moves.random(random))
                board.undo()
                assertEquals(key, board.key)
                assertEquals(score, board.score())
                assertArrayEquals(moves, board.moves())
                // Captures as often as not, to reach bare endgames.
                val captures = board.loudMoves()
                val move = if (captures.isNotEmpty() && random.nextBoolean()) captures.random(random) else {
                    state.legalMoves.random(random)
                }
                state = state.play(move)!!
                board.play(move)
                // The stacks only need to be as deep as a search goes.
                plies++
            }
            check(state, board)
        }
    }

    private fun choice(text: String, level: Level): Int = Chess.computerMove(fen(text), level, Random(1))

    @Test fun `mates when it can`() {
        for (level in Level.entries) {
            assertEquals(move("a1a8"), choice("6k1/5ppp/8/8/8/8/5PPP/R5K1 w - - 0 1", level))
        }
    }

    @Test fun `stops a mate`() {
        val text = "r5k1/5ppp/8/8/8/8/5PPP/1N4K1 w - - 0 1"
        for (level in listOf(Level.MEDIUM, Level.HARD)) {
            val after = fen(text).play(choice(text, level))!!
            assertTrue("$level", after.legalMoves.none { after.play(it)!!.end == End.CHECKMATE })
        }
    }

    @Test fun `takes a free queen`() {
        for (level in Level.entries) {
            assertEquals(move("d1d5"), choice("4k3/8/8/3q4/8/8/8/3RK3 w - - 0 1", level))
        }
    }

    @Test fun `hard sees combinations`() {
        // A knight forks king and queen.
        assertEquals(move("d5c7"), choice("r3k3/8/8/1q1N4/8/7P/5PP1/6K1 w - - 0 1", Level.HARD))
        // Mate in two: the queen is given up on the back rank.
        assertEquals(move("e2e8"), choice("2r3k1/5ppp/8/8/8/8/4QPPP/4R1K1 w - - 0 1", Level.HARD))
    }

    private fun playOut(text: String): ChessState {
        val random = Random(1)
        var state = fen(text)
        while (!state.isOver) state = state.play(Chess.computerMove(state, Level.HARD, random))!!
        return state
    }

    @Test fun `hard mates a bare king with a queen or a rook`() {
        for (piece in listOf("Q", "R")) {
            val state = playOut("8/8/8/4k3/8/8/8/${piece}3K3 w - - 0 1")
            assertEquals(piece, End.CHECKMATE, state.end)
            assertEquals(Outcome.Win(Player.ONE), state.outcome)
        }
    }

    @Test fun `each level is stronger than the one below`() {
        assertTrue(Chess.tournament(Level.EASY, null, 10, opening = 2) >= 8.0)
        assertTrue(Chess.tournament(Level.MEDIUM, Level.EASY, 10, opening = 2) >= 8.0)
    }
}
