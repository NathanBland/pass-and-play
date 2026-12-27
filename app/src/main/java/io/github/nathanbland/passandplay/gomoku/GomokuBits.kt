package io.github.nathanbland.passandplay.gomoku

import io.github.nathanbland.passandplay.Player
import io.github.nathanbland.passandplay.computer.SearchBoard
import io.github.nathanbland.passandplay.computer.WIN
import kotlin.random.Random

/*
 * What a stone would make along one line, weakest first. An open shape has room at both ends, so it
 * can grow in two ways.
 */
private const val NOTHING = 0
private const val TWO = 1
private const val OPEN_TWO = 2
private const val THREE = 3
private const val OPEN_THREE = 4
private const val FOUR = 5
private const val OPEN_FOUR = 6
private const val FIVE = 7

/* What a stone would make all told: nothing decisive, two open threes, a win next turn, or five. */
private const val QUIET = 0
private const val DOUBLE_THREE = 1
internal const val FORCING = 2
internal const val WINNING = 3

private const val REACH = CONNECT - 1
private const val LINE = 2 * REACH + 1

/** The four cells either side of a point, as base 3 digits: empty, the player's own, or blocked. */
private const val CODES = 6561
private const val OWN = 1
private const val BLOCKED = 2

private val POWERS = IntArray(2 * REACH) { digit -> (0 until digit).fold(1) { power, _ -> power * 3 } }

/** The shape each surrounding code makes. */
private val SHAPES: IntArray by lazy {
    val shapes = IntArray(CODES) { -1 }
    for (code in 0 until CODES) {
        val line = IntArray(LINE) { OWN }
        for (digit in 0 until 2 * REACH) line[cellOf(digit)] = code / POWERS[digit] % 3
        shapeOf(line, shapes)
    }
    shapes
}

private fun cellOf(digit: Int) = if (digit < REACH) digit else digit + 1

/** Works out a shape from what one more stone would turn it into. */
private fun shapeOf(line: IntArray, shapes: IntArray): Int {
    var code = 0
    for (digit in 0 until 2 * REACH) code += line[cellOf(digit)] * POWERS[digit]
    if (shapes[code] < 0) shapes[code] = if (makesFive(line)) FIVE else grow(line, shapes)
    return shapes[code]
}

private fun grow(line: IntArray, shapes: IntArray): Int {
    var fives = 0
    var best = NOTHING
    for (cell in line.indices) {
        if (line[cell] != 0) continue
        line[cell] = OWN
        val next = shapeOf(line, shapes)
        line[cell] = 0
        if (next == FIVE) fives++
        best = maxOf(best, next)
    }
    return when {
        fives >= 2 -> OPEN_FOUR
        fives == 1 -> FOUR
        best == OPEN_FOUR -> OPEN_THREE
        best == FOUR -> THREE
        best == OPEN_THREE -> OPEN_TWO
        best == THREE -> TWO
        else -> NOTHING
    }
}

private fun makesFive(line: IntArray): Boolean {
    var run = 1
    var cell = REACH - 1
    while (cell >= 0 && line[cell--] == OWN) run++
    cell = REACH + 1
    while (cell < LINE && line[cell++] == OWN) run++
    return run >= CONNECT
}

/** How much a shape is worth when choosing where to move, and when judging a position. */
private val URGENCY = intArrayOf(0, 4, 14, 20, 120, 140, 1_000, 10_000)
private val PROMISE = intArrayOf(0, 1, 4, 5, 20, 18, 40, 60)

private val ROW_STEP = intArrayOf(0, 1, 1, 1)
private val COLUMN_STEP = intArrayOf(1, 0, 1, -1)
private val STEPS = ROW_STEP.size

/**
 * A Gomoku position that knows at all times what each player would make at every empty point, so
 * threats never need looking for. Player 0 is [Player.ONE]. Only the [width] most promising moves
 * are tried when nothing is forced.
 */
internal class GomokuBits(state: GomokuState, private val width: Int) : SearchBoard {
    private val stones = IntArray(POINTS) { -1 }

    /** The surroundings of each point in each direction, as each player sees them. */
    private val codes = Array(2) { IntArray(POINTS * STEPS) }

    private val urgency = Array(2) { IntArray(POINTS) }
    private val promise = Array(2) { IntArray(POINTS) }
    private val strongest = Array(2) { IntArray(POINTS) }
    private val kind = Array(2) { IntArray(POINTS) }

    /** How many empty points are of each kind, and their total promise. */
    private val kinds = Array(2) { IntArray(WINNING + 1) }
    private val total = IntArray(2)

    /** How many stones are within two of each point. */
    private val near = IntArray(POINTS)
    private val history = IntArray(POINTS)
    private var count = 0
    private var winner = -1
    private var hash = 0L
    private var played = 0

    override var side = 0
        private set

    /** Stands in for [moves] before anything has been played, to keep a search off moves known to be bad. */
    var rootMoves: IntArray? = null

    init {
        for (point in 0 until POINTS) for (step in 0 until STEPS) for (digit in 0 until 2 * REACH) {
            if (neighbor(point, step, cellOf(digit) - REACH) < 0) {
                codes[0][point * STEPS + step] += BLOCKED * POWERS[digit]
                codes[1][point * STEPS + step] += BLOCKED * POWERS[digit]
            }
        }
        for (point in 0 until POINTS) judge(point)
        for (point in 0 until POINTS) state[point]?.let { put(point, it.ordinal) }
        side = state.turn.ordinal
        played = count
    }

    override val over: Boolean get() = winner >= 0 || count == POINTS

    override val key: Long get() = hash xor (if (side == 0) 0L else SIDE_KEY)

    private fun neighbor(point: Int, step: Int, offset: Int): Int {
        val row = point / SIZE + offset * ROW_STEP[step]
        val column = point % SIZE + offset * COLUMN_STEP[step]
        return if (row in 0 until SIZE && column in 0 until SIZE) row * SIZE + column else -1
    }

    override fun play(move: Int) {
        if (kind[side][move] == WINNING) winner = side
        put(move, side)
        side = 1 - side
    }

    override fun undo() {
        val point = history[count - 1]
        side = 1 - side
        winner = -1
        lift(point)
    }

    private fun put(point: Int, player: Int) {
        forget(point)
        stones[point] = player
        history[count++] = point
        change(point, player, 1)
    }

    private fun lift(point: Int) {
        val player = stones[point]
        stones[point] = -1
        count--
        change(point, player, -1)
        judge(point)
    }

    /** Tells every point around [point] that a stone has come or, with a [sign] of -1, gone. */
    private fun change(point: Int, player: Int, sign: Int) {
        hash = hash xor STONE_KEYS[point * 2 + player]
        for (step in 0 until STEPS) for (digit in 0 until 2 * REACH) {
            val other = neighbor(point, step, cellOf(digit) - REACH)
            if (other < 0) continue
            // Seen from there, this stone is in the mirrored place.
            val power = sign * POWERS[2 * REACH - 1 - digit]
            codes[player][other * STEPS + step] += OWN * power
            codes[1 - player][other * STEPS + step] += BLOCKED * power
            if (stones[other] < 0) {
                forget(other)
                judge(other)
            }
        }
        val row = point / SIZE
        val column = point % SIZE
        for (r in maxOf(row - 2, 0)..minOf(row + 2, SIZE - 1)) {
            for (c in maxOf(column - 2, 0)..minOf(column + 2, SIZE - 1)) near[r * SIZE + c] += sign
        }
    }

    /** Drops an empty point from the running counts, before it is judged again or filled. */
    private fun forget(point: Int) {
        for (player in 0..1) {
            kinds[player][kind[player][point]]--
            total[player] -= promise[player][point]
        }
    }

    private fun judge(point: Int) {
        for (player in 0..1) {
            var value = 0
            var worth = 0
            var top = NOTHING
            var fours = 0
            var threes = 0
            for (step in 0 until STEPS) {
                val shape = SHAPES[codes[player][point * STEPS + step]]
                value += URGENCY[shape]
                worth += PROMISE[shape]
                top = maxOf(top, shape)
                if (shape == FOUR) fours++
                if (shape == OPEN_THREE) threes++
            }
            val made = when {
                top == FIVE -> WINNING
                top == OPEN_FOUR || fours >= 2 || fours == 1 && threes >= 1 -> FORCING
                threes >= 2 -> DOUBLE_THREE
                else -> QUIET
            }
            kinds[player][made]++
            kind[player][point] = made
            urgency[player][point] = value + COMBINED[made]
            promise[player][point] = worth
            total[player] += worth
            strongest[player][point] = top
        }
    }

    fun isEmpty(point: Int): Boolean = stones[point] < 0

    fun isNear(point: Int): Boolean = stones[point] < 0 && near[point] > 0

    fun urgency(player: Int, point: Int): Int = urgency[player][point]

    fun makesFour(player: Int, point: Int): Boolean = strongest[player][point] >= FOUR

    /** An empty point where [player] would make something of [made]'s kind, or -1. */
    fun find(player: Int, made: Int): Int {
        if (kinds[player][made] == 0) return -1
        for (point in 0 until POINTS) if (stones[point] < 0 && kind[player][point] == made) return point
        return -1
    }

    fun count(player: Int, made: Int): Int = kinds[player][made]

    override fun moves(): IntArray {
        if (count == played) rootMoves?.let { return it }
        if (count == 0) return intArrayOf(POINTS / 2)
        val other = 1 - side
        for (player in intArrayOf(side, other)) {
            val five = find(player, WINNING)
            if (five >= 0) return intArrayOf(five)
        }
        val win = find(side, FORCING)
        if (win >= 0) return intArrayOf(win)
        // Against an open three or the like: block it, or attack first with a four.
        if (kinds[other][FORCING] > 0) return best(POINTS) { makesFour(other, it) || makesFour(side, it) }
        return best(width) { near[it] > 0 }
    }

    /** The [limit] most urgent empty points that pass [wanted], attack counting a little more than defense. */
    private inline fun best(limit: Int, wanted: (Int) -> Boolean): IntArray {
        val points = IntArray(minOf(limit, POINTS - count))
        val values = IntArray(points.size)
        var found = 0
        for (point in 0 until POINTS) {
            if (stones[point] >= 0 || !wanted(point)) continue
            val value = urgency[side][point] * 9 + urgency[1 - side][point] * 8
            if (found == points.size && value <= values[found - 1]) continue
            var at = if (found == points.size) found - 1 else found++
            while (at > 0 && values[at - 1] < value) {
                values[at] = values[at - 1]
                points[at] = points[at - 1]
                at--
            }
            values[at] = value
            points[at] = point
        }
        return points.copyOf(found)
    }

    override fun score(): Int {
        if (winner >= 0) return if (winner == 0) WIN else -WIN
        if (over) return 0
        val other = 1 - side
        val mine = when {
            kinds[side][WINNING] > 0 -> WIN / 2
            kinds[other][WINNING] > 1 -> -WIN / 3
            kinds[other][WINNING] == 0 && kinds[side][FORCING] > 0 -> WIN / 4
            else -> total[side] * 5 / 4 - total[other] +
                60 * kinds[side][DOUBLE_THREE] - 40 * kinds[other][DOUBLE_THREE] - 80 * kinds[other][FORCING]
        }
        return if (side == 0) mine else -mine
    }

    private companion object {
        val COMBINED = intArrayOf(0, 1_000, 5_000, 100_000)
        val STONE_KEYS = Random(15).let { random -> LongArray(POINTS * 2) { random.nextLong() } }
        const val SIDE_KEY = 0x5DEECE66D1234567L
    }
}
