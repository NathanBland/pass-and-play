package io.github.nathanbland.passandplay.walls

import io.github.nathanbland.passandplay.Player
import io.github.nathanbland.passandplay.computer.SearchBoard
import io.github.nathanbland.passandplay.computer.WIN
import kotlin.random.Random

private const val ALL = (1 shl SIZE) - 1

/** The ways a pawn can step, in the order up, down, left, right. */
private val ROWS = intArrayOf(-1, 1, 0, 0)
private val COLUMNS = intArrayOf(0, 0, -1, 1)

/** A player's walls weigh this much against a step of the race. */
private const val WALL_VALUE = 150
private const val STEP_VALUE = 100
private const val TEMPO_VALUE = 30

/** What being ahead in the race is worth extra once the other player can't get in the way. */
private const val SAFE_VALUE = 400

private fun bit(spot: Int) = 1L shl spot

/** The spots a wall would have to take to stand in the way of [row] and [column]'s neighbors. */
private fun spots(row: Int, column: Int): Long = if (row in 0 until SPOTS && column in 0 until SPOTS) {
    bit(row * SPOTS + column)
} else {
    0L
}

/** Spots that touch or extend a wall at each spot, whichever way either of them lies. */
private val AROUND = LongArray(SPOTS * SPOTS) { spot ->
    var mask = 0L
    for (row in -2..2) {
        for (column in -2..2) {
            if (row * column == 0 || row in -1..1 && column in -1..1) {
                mask = mask or spots(spot / SPOTS + row, spot % SPOTS + column)
            }
        }
    }
    mask
}

/** The spots next to each square. */
private val BESIDE = LongArray(CELLS) { cell ->
    val row = cell / SIZE
    val column = cell % SIZE
    spots(row - 1, column - 1) or spots(row - 1, column) or spots(row, column - 1) or spots(row, column)
}

private object Zobrist {
    private val random = Random(8128)
    private fun keys(size: Int) = LongArray(size) { random.nextLong() }
    val pawns = arrayOf(keys(CELLS), keys(CELLS))
    val horizontal = keys(SPOTS * SPOTS)
    val vertical = keys(SPOTS * SPOTS)
    val left = arrayOf(keys(WALLS_EACH + 1), keys(WALLS_EACH + 1))
    val side = random.nextLong()
}

/**
 * Wall Race changed in place, with the open ways between squares kept as bits so that distances are
 * quick to measure. It ignores the draw by repetition.
 *
 * Only walls near the action are offered: those that cut a shortest path, sit beside a pawn or extend
 * another wall. Away from the first move tried, only the [keep] that cost the opponent the most are.
 */
internal class WallsFastBoard(state: WallsState, private val keep: Int, private val wide: Boolean) : SearchBoard {
    val pawns = IntArray(2) { state.pawn(if (it == 0) Player.ONE else Player.TWO) }
    val left = IntArray(2) { state.wallsLeft(if (it == 0) Player.ONE else Player.TWO) }
    override var side = state.turn.ordinal
        private set

    private var horizontal = 0L
    private var vertical = 0L
    private var freeHorizontal = -1L
    private var freeVertical = -1L

    /** For each line between two rows, the columns where a pawn can cross it. */
    private val downOpen = IntArray(SPOTS) { ALL }

    /** For each row, the columns from which a pawn can step right. */
    private val rightOpen = IntArray(SIZE) { ALL shr 1 }

    private var played = 0
    private val moveStack = IntArray(HISTORY)
    private val pawnStack = IntArray(HISTORY)
    private val freeStack = LongArray(HISTORY * 2)
    private var hash = 0L

    // Scratch space for measuring distances.
    private val layers = IntArray((CELLS + 1) * SIZE)
    private var cutHorizontal = 0L
    private var cutVertical = 0L

    init {
        for (move in state.walls) set(move - FIRST_WALL)
        hash = Zobrist.pawns[0][pawns[0]] xor Zobrist.pawns[1][pawns[1]] xor
            Zobrist.left[0][left[0]] xor Zobrist.left[1][left[1]]
        for (move in state.walls) hash = hash xor wallKey(move - FIRST_WALL)
        if (side == 1) hash = hash xor Zobrist.side
    }

    override val key: Long get() = hash

    override val over: Boolean get() = pawns[0] / SIZE == 0 || pawns[1] / SIZE == SIZE - 1

    private fun wallKey(at: Int) = if (at < SPOTS * SPOTS) Zobrist.horizontal[at] else Zobrist.vertical[at - SPOTS * SPOTS]

    /** Puts up the wall numbered [at], counting from the first wall move. */
    private fun set(at: Int) {
        val spot = at % (SPOTS * SPOTS)
        val row = spot / SPOTS
        val column = spot % SPOTS
        if (at < SPOTS * SPOTS) {
            horizontal = horizontal or bit(spot)
            var taken = bit(spot)
            if (column > 0) taken = taken or bit(spot - 1)
            if (column < SPOTS - 1) taken = taken or bit(spot + 1)
            freeHorizontal = freeHorizontal and taken.inv()
            freeVertical = freeVertical and bit(spot).inv()
            downOpen[row] = downOpen[row] and (3 shl column).inv()
        } else {
            vertical = vertical or bit(spot)
            var taken = bit(spot)
            if (row > 0) taken = taken or bit(spot - SPOTS)
            if (row < SPOTS - 1) taken = taken or bit(spot + SPOTS)
            freeVertical = freeVertical and taken.inv()
            freeHorizontal = freeHorizontal and bit(spot).inv()
            rightOpen[row] = rightOpen[row] and (1 shl column).inv()
            rightOpen[row + 1] = rightOpen[row + 1] and (1 shl column).inv()
        }
    }

    /** Opens the ways the wall numbered [at] closed. The spots it took are restored by the caller. */
    private fun clear(at: Int) {
        val spot = at % (SPOTS * SPOTS)
        val row = spot / SPOTS
        val column = spot % SPOTS
        if (at < SPOTS * SPOTS) {
            horizontal = horizontal and bit(spot).inv()
            downOpen[row] = downOpen[row] or (3 shl column)
        } else {
            vertical = vertical and bit(spot).inv()
            rightOpen[row] = rightOpen[row] or (1 shl column)
            rightOpen[row + 1] = rightOpen[row + 1] or (1 shl column)
        }
    }

    override fun play(move: Int) {
        moveStack[played] = move
        if (move < FIRST_WALL) {
            pawnStack[played] = pawns[side]
            hash = hash xor Zobrist.pawns[side][pawns[side]] xor Zobrist.pawns[side][move]
            pawns[side] = move
        } else {
            freeStack[played * 2] = freeHorizontal
            freeStack[played * 2 + 1] = freeVertical
            set(move - FIRST_WALL)
            hash = hash xor wallKey(move - FIRST_WALL) xor Zobrist.left[side][left[side]] xor
                Zobrist.left[side][left[side] - 1]
            left[side]--
        }
        played++
        side = 1 - side
        hash = hash xor Zobrist.side
    }

    override fun undo() {
        played--
        side = 1 - side
        hash = hash xor Zobrist.side
        val move = moveStack[played]
        if (move < FIRST_WALL) {
            hash = hash xor Zobrist.pawns[side][pawns[side]] xor Zobrist.pawns[side][pawnStack[played]]
            pawns[side] = pawnStack[played]
        } else {
            clear(move - FIRST_WALL)
            freeHorizontal = freeStack[played * 2]
            freeVertical = freeStack[played * 2 + 1]
            left[side]++
            hash = hash xor wallKey(move - FIRST_WALL) xor Zobrist.left[side][left[side]] xor
                Zobrist.left[side][left[side] - 1]
        }
    }

    private fun open(cell: Int, way: Int): Boolean {
        val row = cell / SIZE
        val column = cell % SIZE
        return when (way) {
            0 -> row > 0 && downOpen[row - 1] shr column and 1 == 1
            1 -> row < SIZE - 1 && downOpen[row] shr column and 1 == 1
            2 -> column > 0 && rightOpen[row] shr (column - 1) and 1 == 1
            else -> rightOpen[row] shr column and 1 == 1
        }
    }

    private fun next(cell: Int, way: Int) = cell + ROWS[way] * SIZE + COLUMNS[way]

    /**
     * Writes the squares the pawn on [from] can move to, with the other one on [other], into [into]
     * starting at [at], and says where it stopped.
     */
    fun steps(from: Int, other: Int, into: IntArray, at: Int): Int {
        var end = at
        for (way in 0 until 4) {
            if (!open(from, way)) continue
            val to = next(from, way)
            if (to != other) {
                into[end++] = to
            } else if (open(other, way)) {
                into[end++] = next(other, way)
            } else {
                // The two ways across the one that is blocked.
                for (side in if (way < 2) 2..3 else 0..1) if (open(other, side)) into[end++] = next(other, side)
            }
        }
        return end
    }

    /**
     * The steps [player] needs to reach their goal, ignoring pawns, or -1 if walls shut them out. It
     * spreads out from the goal row one step at a time.
     */
    fun distance(player: Int): Int {
        val row = pawns[player] / SIZE
        val mask = 1 shl (pawns[player] % SIZE)
        layers.fill(0, 0, SIZE)
        layers[if (player == 0) 0 else SIZE - 1] = ALL
        var steps = 0
        var at = 0
        while (layers[at + row] and mask == 0) {
            var changed = false
            var above = 0
            for (r in 0 until SIZE) {
                val here = layers[at + r]
                var grown = here or ((here and rightOpen[r]) shl 1) or ((here ushr 1) and rightOpen[r])
                if (r > 0) grown = grown or (above and downOpen[r - 1])
                if (r < SIZE - 1) grown = grown or (layers[at + r + 1] and downOpen[r])
                layers[at + SIZE + r] = grown
                if (grown != here) changed = true
                above = here
            }
            if (!changed) return -1
            at += SIZE
            steps++
        }
        return steps
    }

    /** [distance], also noting in [cutHorizontal] and [cutVertical] the walls that would block the path found. */
    private fun path(player: Int): Int {
        val length = distance(player)
        cutHorizontal = 0L
        cutVertical = 0L
        var cell = pawns[player]
        for (left in length - 1 downTo 0) {
            var way = 0
            while (!open(cell, way) || !inLayer(left, next(cell, way))) way++
            val to = next(cell, way)
            val row = minOf(cell, to) / SIZE
            val column = minOf(cell, to) % SIZE
            if (way < 2) {
                cutHorizontal = cutHorizontal or spots(row, column - 1) or spots(row, column)
            } else {
                cutVertical = cutVertical or spots(row - 1, column) or spots(row, column)
            }
            cell = to
        }
        return length
    }

    private fun inLayer(steps: Int, cell: Int) = layers[steps * SIZE + cell / SIZE] shr (cell % SIZE) and 1 == 1

    override fun score(): Int {
        if (pawns[0] / SIZE == 0) return WIN
        if (pawns[1] / SIZE == SIZE - 1) return -WIN
        val first = distance(0)
        val second = distance(1)
        var score = (second - first) * STEP_VALUE + (left[0] - left[1]) * WALL_VALUE
        score += if (side == 0) TEMPO_VALUE else -TEMPO_VALUE
        if (left[1] == 0 && (first < second || first == second && side == 0)) score += SAFE_VALUE
        if (left[0] == 0 && (second < first || second == first && side == 1)) score -= SAFE_VALUE
        return score
    }

    override fun moves(): IntArray {
        if (over) return SearchBoard.NONE
        val mine = path(side)
        val myH = cutHorizontal
        val myV = cutVertical
        val theirs = path(1 - side)
        val theirH = cutHorizontal
        val theirV = cutVertical
        val cutsH = myH or theirH
        val cutsV = myV or theirV

        val to = IntArray(MAX_STEPS)
        val steps = steps(pawns[side], pawns[1 - side], to, 0)
        val forward = IntArray(steps)
        val other = IntArray(steps)
        var ahead = 0
        var behind = 0
        val from = pawns[side]
        for (i in 0 until steps) {
            pawns[side] = to[i]
            if (distance(side) < mine) forward[ahead++] = to[i] else other[behind++] = to[i]
            pawns[side] = from
        }

        val found = IntArray(2 * SPOTS * SPOTS)
        var count = 0
        // The first move gets every wall worth a look.
        val all = wide && played == 0
        if (left[side] > 0) {
            var near = BESIDE[pawns[0]] or BESIDE[pawns[1]]
            var standing = horizontal or vertical
            while (standing != 0L) {
                near = near or AROUND[standing.countTrailingZeroBits()]
                standing = standing and (standing - 1)
            }
            for (turned in 0..1) {
                val flat = turned == 0
                var spots = (if (flat) freeHorizontal else freeVertical) and (near or if (flat) cutsH else cutsV)
                while (spots != 0L) {
                    val spot = spots.countTrailingZeroBits()
                    spots = spots and (spots - 1)
                    val at = turned * SPOTS * SPOTS + spot
                    val hitsMe = (if (flat) myH else myV) and bit(spot) != 0L
                    val hitsThem = (if (flat) theirH else theirV) and bit(spot) != 0L
                    val gain = gain(at, if (hitsMe) mine else -1, if (hitsThem) theirs else -1)
                    if (gain == SHUT || gain <= 0 && !all) continue
                    // Sorted by gain as they come, the best first.
                    var place = count++
                    val entry = (gain + OFFSET shl 8) or at
                    while (place > 0 && found[place - 1] shr 8 < entry shr 8) {
                        found[place] = found[place - 1]
                        place--
                    }
                    found[place] = entry
                }
            }
        }
        val walls = if (all) count else minOf(count, keep)
        var good = 0
        while (good < walls && found[good] shr 8 > OFFSET) good++

        val moves = IntArray(steps + walls)
        var size = 0
        for (i in 0 until ahead) moves[size++] = forward[i]
        for (i in 0 until good) moves[size++] = FIRST_WALL + (found[i] and 0xFF)
        for (i in 0 until behind) moves[size++] = other[i]
        for (i in good until walls) moves[size++] = FIRST_WALL + (found[i] and 0xFF)
        return moves
    }

    /**
     * How many steps more the wall numbered [at] costs the opponent than the player putting it up, or
     * [SHUT] if it leaves somebody no way through. [mine] and [theirs] are the distances of those whose
     * path it cuts, or -1 for a path it leaves alone.
     */
    private fun gain(at: Int, mine: Int, theirs: Int): Int {
        if (mine < 0 && theirs < 0) return 0
        val wasHorizontal = freeHorizontal
        val wasVertical = freeVertical
        set(at)
        val meAfter = if (mine < 0) 0 else distance(side)
        val themAfter = if (theirs < 0) 0 else distance(1 - side)
        clear(at)
        freeHorizontal = wasHorizontal
        freeVertical = wasVertical
        if (meAfter < 0 || themAfter < 0) return SHUT
        return (if (theirs < 0) 0 else themAfter - theirs) - (if (mine < 0) 0 else meAfter - mine)
    }

    companion object {
        /** The most squares a pawn can ever choose from. */
        const val MAX_STEPS = 6
        private const val HISTORY = 128
        private const val SHUT = Int.MIN_VALUE
        private const val OFFSET = 1000
    }
}
