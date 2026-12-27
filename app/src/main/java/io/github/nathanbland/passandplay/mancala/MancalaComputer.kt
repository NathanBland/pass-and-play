package io.github.nathanbland.passandplay.mancala

import io.github.nathanbland.passandplay.Outcome
import io.github.nathanbland.passandplay.Player
import io.github.nathanbland.passandplay.computer.Computer
import io.github.nathanbland.passandplay.computer.Level
import io.github.nathanbland.passandplay.computer.SearchBoard
import io.github.nathanbland.passandplay.computer.Skill
import io.github.nathanbland.passandplay.computer.WIN
import io.github.nathanbland.passandplay.computer.search
import io.github.nathanbland.passandplay.isOver

internal val MancalaComputer: Computer<MancalaState> = Computer { state, level, thinking ->
    search(MancalaSearchBoard(state), skill(level), thinking) { state.play(it)?.outcome == Outcome.Draw }
}

private fun skill(level: Level) = when (level) {
    Level.EASY -> Skill(depth = 1, noise = 110)
    Level.MEDIUM -> Skill(depth = 3, noise = 60)
    Level.HARD -> Skill(depth = 60, nodes = HARD_NODES, noise = 2)
}

private const val HARD_NODES = 1_600_000

/**
 * A finished game is worth this, less something for every move it took, so that a win comes soon and a loss
 * late, and then plus the margin.
 */
private const val FINISHED = WIN * 4 / 5
private const val PER_PLY = 5_000
private const val PER_SEED = 100

/** The most moves a search can be ahead of where it started. */
private const val MAX_PLIES = 128

private const val TOTAL = 2 * SIDE_PITS * SEEDS

/** The holes in one array, changed in place, with every earlier position kept for [undo]. */
internal class MancalaSearchBoard(state: MancalaState) : SearchBoard {
    val holes = state.holes.toIntArray()
    override var side = state.turn.ordinal
        private set
    override var over = state.isOver
        private set

    private val past = IntArray(MAX_PLIES * HOLES)
    private val pastSides = IntArray(MAX_PLIES)
    private var plies = 0

    private fun first(player: Int) = player * (SIDE_PITS + 1)

    private fun seeds(player: Int): Int {
        var total = 0
        for (pit in first(player) until first(player) + SIDE_PITS) total += holes[pit]
        return total
    }

    /** Where the last seed from [pit] of the player to move would fall. */
    private fun landing(pit: Int): Int {
        // Sowing skips the other store, so it goes round in one hole less than there are.
        val from = first(side)
        val at = (pit + holes[from + pit]) % (HOLES - 1)
        return (from + at) % HOLES
    }

    private fun extraTurn(pit: Int) = landing(pit) == first(side) + SIDE_PITS

    private fun captures(pit: Int): Boolean {
        val from = first(side) + pit
        val count = holes[from]
        val at = landing(pit)
        if (at - first(side) !in 0 until SIDE_PITS || count >= HOLES) return false
        val opposite = 2 * SIDE_PITS - at
        return (holes[at] == 0 || at == from) && (holes[opposite] > 0 || passes(from, count, opposite))
    }

    /** Whether sowing [count] seeds from [from] drops one into [hole]. */
    private fun passes(from: Int, count: Int, hole: Int) = (hole - from + HOLES) % HOLES <= count

    /** Moves that earn another turn first, nearest the store first, then captures, then the rest. */
    override fun moves(): IntArray {
        val moves = IntArray(SIDE_PITS)
        var count = 0
        for (kind in 0..2) {
            for (pit in SIDE_PITS - 1 downTo 0) {
                if (holes[first(side) + pit] > 0 && kind(pit) == kind) moves[count++] = pit
            }
        }
        return moves.copyOf(count)
    }

    private fun kind(pit: Int) = if (extraTurn(pit)) 0 else if (captures(pit)) 1 else 2

    override fun play(move: Int) {
        holes.copyInto(past, plies * HOLES)
        pastSides[plies++] = side
        val from = first(side) + move
        val otherStore = first(1 - side) + SIDE_PITS
        var seeds = holes[from]
        holes[from] = 0
        var at = from
        while (seeds > 0) {
            at = (at + 1) % HOLES
            if (at == otherStore) continue
            holes[at]++
            seeds--
        }
        val store = first(side) + SIDE_PITS
        val opposite = 2 * SIDE_PITS - at
        if (at - first(side) in 0 until SIDE_PITS && holes[at] == 1 && holes[opposite] > 0) {
            holes[store] += holes[opposite] + 1
            holes[opposite] = 0
            holes[at] = 0
        }
        if (seeds(0) == 0 || seeds(1) == 0) sweep()
        if (at != store) side = 1 - side
    }

    private fun sweep() {
        for (player in 0..1) {
            for (pit in first(player) until first(player) + SIDE_PITS) {
                holes[first(player) + SIDE_PITS] += holes[pit]
                holes[pit] = 0
            }
        }
        over = true
    }

    override fun undo() {
        side = pastSides[--plies]
        past.copyInto(holes, 0, plies * HOLES, (plies + 1) * HOLES)
        over = false
    }

    override val key: Long
        get() {
            var hash = side + 1L
            for (seeds in holes) hash = (hash * (TOTAL + 1) + seeds) * -0x61c8864680b583ebL
            return hash xor (hash ushr 29)
        }

    override fun score(): Int {
        val lead = holes[first(0) + SIDE_PITS] - holes[first(1) + SIDE_PITS]
        if (over) {
            val finished = FINISHED - plies * PER_PLY
            return if (lead == 0) 0 else (if (lead > 0) finished else -finished) + lead * PER_SEED
        }
        // Seeds kept at home tend to end up in one's own store.
        return lead * PER_SEED + (seeds(Player.ONE.ordinal) - seeds(Player.TWO.ordinal)) * PER_SEED / 4
    }
}
