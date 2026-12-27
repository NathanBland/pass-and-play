package io.github.nathanbland.passandplay.computer

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.TimeSource

/** Compares the search with looking at every possible game of a made-up one. */
class SearchTest {
    /**
     * A tree of random scores, six moves deep at most. A move of 2 keeps the turn. Some positions
     * have won or lost the game.
     */
    private class Tree(private val seed: Int, private val remember: Boolean) : SearchBoard {
        val path = mutableListOf<Int>()
        private val hash get() = Random(path.fold(seed) { h, m -> h * 31 + m + 1 }.toLong() * 7_919).nextInt(1_000_000)
        override val side get() = path.count { it != 2 } % 2
        override val over get() = path.size == 6 || path.isNotEmpty() && hash % 11 == 0
        override fun score() = if (!over) hash % 201 - 100 else when (hash % 3) { 0 -> WIN; 1 -> -WIN; else -> 0 }
        override fun moves() = intArrayOf(0, 1, 2, 3)
        override fun play(move: Int) { path += move }
        override fun undo() { path.removeAt(path.lastIndex) }
        override val key get() = if (remember) path.fold(1L) { h, m -> h * 5 + m + 1 } * 0x9E3779B97F4A7C15uL.toLong() else 0L
    }

    /** The value for player 0, with sooner wins and later losses better. */
    private fun Tree.minimax(depth: Int): Int {
        if (over) return score().let { if (it == WIN) it - path.size else if (it == -WIN) it + path.size else it }
        if (depth == 0) return score()
        val values = moves().map { play(it); minimax(depth - 1).also { undo() } }
        return if (side == 0) values.max() else values.min()
    }

    private fun Tree.after(move: Int, depth: Int): Int {
        play(move)
        return minimax(depth - 1).also { undo() }
    }

    @Test fun `finds the best move of every tree`() {
        for (remember in listOf(false, true)) for (seed in 0 until 400) for (depth in 1..6) for (start in listOf(0, 1)) {
            val tree = Tree(seed, remember)
            tree.play(start)
            if (start == 1) tree.play(2)
            if (tree.over || start == 1 && Tree(seed, remember).run { play(1); over }) continue
            val move = runBlocking { search(tree, Skill(depth), Thinking(Random(seed), 1.hours)) }
            val values = tree.moves().map { tree.after(it, depth) }
            val best = if (tree.side == 0) values.max() else values.min()
            // A shorter search may already have found a sure result.
            if (values[move] != best) assertTrue("seed $seed depth $depth", values[move] >= WIN - 10 || values[move] <= -WIN + 10 || (1 until depth).any { d -> kotlin.math.abs(tree.after(move, d)) > WIN - 10 })
            assertEquals(if (start == 1) listOf(1, 2) else listOf(0), tree.path)
        }
    }

    @Test fun `a draw by the real rules is worth nothing`() {
        for (seed in 0 until 100) {
            val tree = Tree(seed, false)
            if (tree.moves().any { tree.after(it, 1) > 100 }) continue
            val move = runBlocking { search(tree, Skill(1), Thinking(Random(1), 1.hours)) { it != 3 } }
            assertEquals(tree.after(3, 1) > 0, move == 3)
        }
    }

    @Test fun `stops when time or positions run out`() {
        val endless = object : SearchBoard {
            var plies = 0
            override val side get() = plies % 2
            override val over get() = false
            override fun score() = 0
            override fun moves() = IntArray(20) { it }
            override fun play(move: Int) { plies++ }
            override fun undo() { plies-- }
        }
        val started = TimeSource.Monotonic.markNow()
        runBlocking { search(endless, Skill(60), Thinking(Random(1), 50.milliseconds)) }
        runBlocking { search(endless, Skill(60, nodes = 10_000), Thinking(Random(1), 1.hours)) }
        assertTrue(started.elapsedNow() < 5_000.milliseconds)
        assertEquals(0, endless.plies)
    }

    @Test fun `neither noise nor slips miss a win`() {
        for (seed in 0 until 200) {
            val tree = Tree(seed, true)
            val wins = tree.moves().filter { tree.after(it, 1) > 1000 }
            if (wins.isEmpty()) continue
            for (skill in listOf(Skill(1, noise = 5000), Skill(1, slip = 1.0))) {
                assertTrue(runBlocking { search(tree, skill, Thinking(Random(seed), 1.hours)) } in wins)
            }
        }
    }
}
