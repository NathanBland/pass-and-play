package io.github.nathanbland.passandplay.hex

internal const val EMPTY = 0
internal const val RED_STONE = 1
internal const val BLUE_STONE = 2

/** The four sides of the board count as cells that always hold a stone: Red's top and bottom, Blue's left and right. */
private const val TOP = CELLS
private const val BOTTOM = CELLS + 1
private const val LEFT = CELLS + 2
private const val RIGHT = CELLS + 3
internal const val NODES = CELLS + 4

/** The cells and sides touching each cell, and the cells along each side. */
internal val NEAR: Array<IntArray> = Array(NODES) { node ->
    if (node < CELLS) {
        val sides = listOfNotNull(
            TOP.takeIf { node / SIZE == 0 },
            BOTTOM.takeIf { node / SIZE == SIZE - 1 },
            LEFT.takeIf { node % SIZE == 0 },
            RIGHT.takeIf { node % SIZE == SIZE - 1 },
        )
        (HexState.neighbors(node) + sides).toIntArray()
    } else {
        IntArray(SIZE) {
            when (node) {
                TOP -> it
                BOTTOM -> CELLS - SIZE + it
                LEFT -> it * SIZE
                else -> it * SIZE + SIZE - 1
            }
        }
    }
}

/**
 * For each cell, the bridges it is half of, three numbers each: the two ends and the other half. A bridge
 * is a pair of stones that share two neighbors, so taking either one still leaves the other to connect them.
 */
internal val BRIDGES: Array<IntArray> = run {
    val found = Array(CELLS) { mutableListOf<Int>() }
    for (a in 0 until NODES) {
        for (b in a + 1 until NODES) {
            if (a >= CELLS && b >= CELLS || b in NEAR[a]) continue
            val shared = NEAR[a].filter { it < CELLS && it in NEAR[b] }
            if (shared.size != 2 || shared[1] !in NEAR[shared[0]]) continue
            for ((x, y) in listOf(shared[0] to shared[1], shared[1] to shared[0])) found[x] += listOf(a, b, y)
        }
    }
    Array(CELLS) { found[it].toIntArray() }
}

internal fun other(color: Int) = RED_STONE + BLUE_STONE - color

/**
 * A Hex board changed in place, which keeps track of the groups of joined stones so that a win is
 * known the moment it is made. It knows nothing of the swap: only colors take turns.
 */
internal class HexFastBoard(first: Int) {
    val stones = IntArray(NODES).also {
        it[TOP] = RED_STONE
        it[BOTTOM] = RED_STONE
        it[LEFT] = BLUE_STONE
        it[RIGHT] = BLUE_STONE
    }

    /** The color to move. */
    var color = first
        private set

    /** The color that has joined its sides, or [EMPTY]. */
    var winner = EMPTY
        private set

    // A union-find over the stones, without path compression so that it can be taken apart again.
    private val parent = IntArray(NODES) { it }
    private val size = IntArray(NODES) { 1 }
    private val joined = IntArray(NODES * 2)
    private var joins = 0
    private val moves = IntArray(CELLS)
    private val joinsBefore = IntArray(CELLS)
    private var count = 0

    constructor(state: HexState) : this(state.colorOf(state.turn).code) {
        for (cell in 0 until CELLS) state[cell]?.let { place(cell, it.code) }
        if (state.winningChain.isNotEmpty()) winner = stones[state.winningChain.first()]
    }

    private fun find(node: Int): Int {
        var at = node
        while (parent[at] != at) at = parent[at]
        return at
    }

    private fun place(cell: Int, of: Int) {
        stones[cell] = of
        var root = find(cell)
        for (near in NEAR[cell]) {
            if (stones[near] != of) continue
            var next = find(near)
            if (next == root) continue
            if (size[next] > size[root]) root = next.also { next = root }
            parent[next] = root
            size[root] += size[next]
            joined[joins++] = next
        }
    }

    /** Whether a stone of [of] on this empty cell would win the game. */
    fun wins(cell: Int, of: Int): Boolean {
        val start = find(if (of == RED_STONE) TOP else LEFT)
        val end = find(if (of == RED_STONE) BOTTOM else RIGHT)
        var touchesStart = false
        var touchesEnd = false
        for (near in NEAR[cell]) {
            if (stones[near] != of) continue
            val root = find(near)
            if (root == start) touchesStart = true
            if (root == end) touchesEnd = true
        }
        return touchesStart && touchesEnd
    }

    fun play(cell: Int) {
        moves[count] = cell
        joinsBefore[count] = joins
        count++
        if (wins(cell, color)) winner = color
        place(cell, color)
        color = other(color)
    }

    /** Takes back the last stone played here. */
    fun undo() {
        count--
        while (joins > joinsBefore[count]) {
            val child = joined[--joins]
            size[parent[child]] -= size[child]
            parent[child] = child
        }
        stones[moves[count]] = EMPTY
        color = other(color)
        winner = EMPTY
    }

    /** The empty cell that would win for [of], or -1. */
    fun winningCell(of: Int): Int {
        for (cell in 0 until CELLS) if (stones[cell] == EMPTY && wins(cell, of)) return cell
        return -1
    }
}

internal val Stone.code: Int get() = if (this == Stone.RED) RED_STONE else BLUE_STONE
