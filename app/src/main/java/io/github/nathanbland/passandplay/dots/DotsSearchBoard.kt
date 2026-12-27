package io.github.nathanbland.passandplay.dots

import io.github.nathanbland.passandplay.Player
import io.github.nathanbland.passandplay.computer.SearchBoard
import io.github.nathanbland.passandplay.computer.WIN
import kotlin.random.Random

internal const val BOXES = SIZE * SIZE

/** The four lines around each box. */
private val SIDES: Array<IntArray> = Array(BOXES) { sides(it).toIntArray() }

/** The box on either side of each line, -1 past the edge. */
private val FIRST_BOX = IntArray(LINES) { line -> (0 until BOXES).first { line in SIDES[it] } }
private val SECOND_BOX = IntArray(LINES) { line ->
    (FIRST_BOX[line] + 1 until BOXES).firstOrNull { line in SIDES[it] } ?: -1
}

/** One of the two edge lines of each corner box: drawing either comes to the same, so one is enough. */
private val CORNER_PAIRS: List<Pair<Int, Int>> = listOf(0, SIZE - 1, BOXES - SIZE, BOXES - 1).map { box ->
    val (first, second) = SIDES[box].filter { SECOND_BOX[it] < 0 }
    first to second
}

/** With this few safe lines left, giving a box away is worth looking at too. */
private const val SACRIFICE_AT = 6

/** A finished game is worth this, plus the margin, so a bigger win is better. */
private const val FINISHED = WIN / 2
private const val PER_BOX = 100

/**
 * The lines as a bit set and the drawn sides of each box, changed in place. A position with nothing
 * left but separate chains and loops counts as [over], because its best play is known exactly.
 * [moves] leaves out lines that are never better than another one in the list.
 */
internal class DotsSearchBoard(state: DotsAndBoxesState, private val random: Random) : SearchBoard {
    var drawn = 0L
        private set
    val sidesDrawn = IntArray(BOXES)
    val score = IntArray(2)
    override var side = state.turn.ordinal
        private set

    private val pastMoves = IntArray(LINES)
    private val pastSides = IntArray(LINES)
    private var plies = 0

    private val chains = Chains()
    private val pieces = Pieces(sidesDrawn)

    init {
        state.lines.forEachIndexed { line, owner -> if (owner != null) drawn = drawn or (1L shl line) }
        for (box in 0 until BOXES) sidesDrawn[box] = SIDES[box].count { isDrawn(it) }
        for (player in Player.entries) score[player.ordinal] = state.count(player)
    }

    fun isDrawn(line: Int): Boolean = drawn and (1L shl line) != 0L

    /** Whether drawing [line] leaves no box with only one side to go. */
    fun isSafe(line: Int): Boolean =
        !isDrawn(line) && sidesDrawn[FIRST_BOX[line]] < 2 && (SECOND_BOX[line] < 0 || sidesDrawn[SECOND_BOX[line]] < 2)

    fun safeCount(): Int = (0 until LINES).count { isSafe(it) }

    /** How far ahead the player to move is. */
    private fun lead(): Int = score[side] - score[1 - side]

    /** The lead the player to move will finish with, or null if it takes a search to tell. */
    fun settledLead(): Int? {
        for (box in 0 until BOXES) if (sidesDrawn[box] != 2 && sidesDrawn[box] != 4) return null
        for (line in 0 until LINES) if (isSafe(line)) return null
        pieces.find()
        return lead() + chains.value(pieces)
    }

    override val over: Boolean get() = settledLead() != null

    override fun score(): Int {
        val settled = settledLead()
        val lead = if (side == 0) settled ?: lead() else -(settled ?: lead())
        if (settled == null || lead == 0) return lead * PER_BOX
        return (if (lead > 0) FINISHED else -FINISHED) + lead * PER_BOX
    }

    override fun play(move: Int) {
        pastMoves[plies] = move
        pastSides[plies++] = side
        drawn = drawn or (1L shl move)
        val claimed = fill(FIRST_BOX[move]) + fill(SECOND_BOX[move])
        if (claimed == 0) side = 1 - side else score[side] += claimed
    }

    /** Adds a side to [box] and says whether that completed it. */
    private fun fill(box: Int): Int = if (box >= 0 && ++sidesDrawn[box] == 4) 1 else 0

    override fun undo() {
        val move = pastMoves[--plies]
        side = pastSides[plies]
        drawn = drawn and (1L shl move).inv()
        for (box in intArrayOf(FIRST_BOX[move], SECOND_BOX[move])) {
            if (box >= 0 && sidesDrawn[box]-- == 4) score[side]--
        }
    }

    override val key: Long
        get() {
            val mixed = (drawn * -0x61c8864680b583ebL) xor ((lead() + BOXES) * -0x4b47d9b4a5b8c7a3L)
            return (mixed xor (mixed ushr 31)) * 2 + side
        }

    override fun moves(): IntArray = captures() ?: quietMoves()

    override fun loudMoves(): IntArray = captures() ?: SearchBoard.NONE

    /** The undrawn line of a box that has only one. */
    fun openLine(box: Int): Int = SIDES[box].first { !isDrawn(it) }

    private fun across(line: Int, box: Int): Int = if (FIRST_BOX[line] == box) SECOND_BOX[line] else FIRST_BOX[line]

    /**
     * What to do when boxes are there to be claimed, or null if none is. Claiming is right except at
     * the last two boxes of a chain or four of a loop, where declining them keeps control.
     */
    private fun captures(): IntArray? {
        var lastTwo: IntArray? = null
        var lastFour: IntArray? = null
        var held = 0
        for (box in 0 until BOXES) {
            if (sidesDrawn[box] != 3) continue
            val take = openLine(box)
            var length = 1
            var at = box
            var line = take
            var far = -1
            var middle = -1
            var closed = false
            while (!closed) {
                val next = across(line, at)
                if (next < 0 || sidesDrawn[next] < 2) break
                length++
                closed = sidesDrawn[next] == 3
                if (!closed) {
                    line = SIDES[next].first { it != line && !isDrawn(it) }
                    at = next
                    if (length == 2) {
                        far = line
                        middle = line
                    }
                }
            }
            if (!closed && length == 2) {
                lastTwo = intArrayOf(take, far)
                held++
            } else if (closed && length == 4) {
                lastFour = intArrayOf(take, middle)
                held++
            } else {
                return intArrayOf(take)
            }
        }
        // Both ends of a loop show up, and only the last group to be claimed can be declined.
        val loopOnly = lastTwo == null && held == 2
        if (held > 1 && !loopOnly) return intArrayOf((lastFour ?: lastTwo!!)[0])
        return lastTwo ?: lastFour
    }

    /** The safe lines, then, when those run short, one way of giving away each chain and loop. */
    private fun quietMoves(): IntArray {
        val moves = IntArray(LINES)
        var count = 0
        var left = 0L
        for (line in 0 until LINES) if (isSafe(line)) left = left or (1L shl line)
        for ((one, two) in CORNER_PAIRS) if (isSafe(one) && isSafe(two)) left = left and (1L shl two).inv()
        for (line in 0 until LINES) if (left and (1L shl line) != 0L) moves[count++] = line
        // Luck decides between equals, so games differ.
        for (i in count - 1 downTo 1) {
            val j = random.nextInt(i + 1)
            moves[i] = moves[j].also { moves[j] = moves[i] }
        }
        if (count <= SACRIFICE_AT) count = addSacrifices(moves, count)
        return moves.copyOf(count)
    }

    private fun addSacrifices(moves: IntArray, from: Int): Int {
        var count = from
        var added = 0L
        fun add(line: Int) {
            if (added and (1L shl line) != 0L) return
            added = added or (1L shl line)
            moves[count++] = line
        }
        pieces.find()
        // Short ones first: they cost the least.
        for (piece in (0 until pieces.count).sortedBy { pieces.length[it] }) {
            val member = pieces.members[piece]
            var first = -1
            var middle = -1
            for (box in 0 until BOXES) {
                if (member and (1 shl box) == 0) continue
                for (line in SIDES[box]) {
                    if (isDrawn(line)) continue
                    val next = across(line, box)
                    if (first < 0) first = line
                    if (next >= 0 && member and (1 shl next) != 0) middle = line
                    // A line into a box that is not part of the chain changes that box too.
                    else if (next >= 0 && sidesDrawn[next] < 2) add(line)
                }
            }
            // Two boxes offered from the middle cannot be declined.
            add(if (pieces.length[piece] == 2 && middle >= 0) middle else first)
        }
        return count
    }

    /** How many boxes the one who is offered [line] can claim. */
    fun givenAway(line: Int): Int {
        pieces.find()
        val piece = (0 until pieces.count).firstOrNull {
            pieces.members[it] and (1 shl FIRST_BOX[line]) != 0 ||
                SECOND_BOX[line] >= 0 && pieces.members[it] and (1 shl SECOND_BOX[line]) != 0
        }
        return if (piece == null) 0 else pieces.length[piece]
    }

    /**
     * A guess at the lead the player to move now will finish with: claim everything, fill in safe
     * lines at random, then count the chains. Leaves the board as it was.
     */
    fun playOut(order: IntArray): Int {
        val mover = side
        val start = plies
        var box = 0
        while (box < BOXES) {
            if (sidesDrawn[box] == 3) {
                play(openLine(box))
                box = 0
            } else {
                box++
            }
        }
        for (i in order.indices) {
            val j = i + random.nextInt(order.size - i)
            val line = order[j]
            order[j] = order[i]
            order[i] = line
            if (isSafe(line)) play(line)
        }
        pieces.find()
        val lead = lead() + chains.value(pieces)
        val result = if (side == mover) lead else -lead
        while (plies > start) undo()
        return result
    }

    /** The groups of unfinished boxes that are joined through undrawn lines. */
    inner class Pieces(private val sides: IntArray) {
        val members = IntArray(BOXES)
        val length = IntArray(BOXES)
        val loop = BooleanArray(BOXES)
        var count = 0
            private set
        private val stack = IntArray(BOXES)

        fun find() {
            count = 0
            var seen = 0
            for (start in 0 until BOXES) {
                // A box with fewer than two sides is a junction: it joins chains without being one.
                if (seen and (1 shl start) != 0 || sides[start] != 2) continue
                var member = 1 shl start
                var size = 0
                var closed = true
                var top = 0
                stack[top++] = start
                while (top > 0) {
                    val box = stack[--top]
                    size++
                    for (line in SIDES[box]) {
                        if (isDrawn(line)) continue
                        val next = across(line, box)
                        if (next < 0 || sides[next] != 2) {
                            closed = false
                        } else if (member and (1 shl next) == 0) {
                            member = member or (1 shl next)
                            stack[top++] = next
                        }
                    }
                }
                seen = seen or member
                members[count] = member
                length[count] = size
                loop[count++] = closed
            }
        }
    }
}

/**
 * The exact value of separate chains and loops to the player who has to open one of them, as boxes
 * ahead of the opponent from here on.
 */
internal class Chains {
    private val chains = IntArray(BOXES + 1)
    private val loops = IntArray(BOXES + 1)
    private var hash = 0L
    private val known = HashMap<Long, Int>()

    fun value(pieces: DotsSearchBoard.Pieces): Int {
        for (i in 0 until pieces.count) add(if (pieces.loop[i]) loops else chains, pieces.length[i], 1)
        val value = best()
        for (i in 0 until pieces.count) add(if (pieces.loop[i]) loops else chains, pieces.length[i], -1)
        return value
    }

    private fun add(kind: IntArray, length: Int, count: Int) {
        kind[length] += count
        // A multiplier of its own for every kind and length tells the collections apart.
        val which = (if (kind === loops) BOXES + 1 else 0) + length
        hash += count * ((which + 1) * -0x61c8864680b583ebL).let { it xor (it ushr 29) }
    }

    private fun best(): Int {
        if (hash == 0L) return 0
        known[hash]?.let { return it }
        var best = -BOXES
        for (length in 1..BOXES) {
            if (chains[length] > 0) best = maxOf(best, opening(chains, length, if (length < 3) 0 else 4))
            if (loops[length] > 0) best = maxOf(best, opening(loops, length, 8))
        }
        known[hash] = best
        return best
    }

    /**
     * Whoever is given [length] boxes claims them all, or, if [declined] is not 0, leaves the last
     * ones so as to have the opponent open the next group.
     */
    private fun opening(kind: IntArray, length: Int, declined: Int): Int {
        add(kind, length, -1)
        val rest = best()
        add(kind, length, 1)
        val all = length + rest
        return if (declined == 0) -all else -maxOf(all, length - declined - rest)
    }
}
