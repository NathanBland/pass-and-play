package io.github.nathanbland.passandplay.morris

import io.github.nathanbland.passandplay.Outcome
import io.github.nathanbland.passandplay.computer.Computer
import io.github.nathanbland.passandplay.computer.Level
import io.github.nathanbland.passandplay.computer.SearchBoard
import io.github.nathanbland.passandplay.computer.Skill
import io.github.nathanbland.passandplay.computer.WIN
import io.github.nathanbland.passandplay.computer.search

private val EASY = Skill(depth = 1, noise = 250, slip = 0.2)
private val MEDIUM = Skill(depth = 2, noise = 30)
private val HARD = Skill(depth = 40, nodes = 500_000, noise = 3)

internal val MorrisComputer: Computer<MorrisState> = Computer { state, level, thinking ->
    val board = MorrisSearchBoard(state)
    val skill = when (level) {
        Level.EASY -> EASY
        Level.MEDIUM -> MEDIUM
        Level.HARD -> HARD
    }
    // Even a beginner wins when it is there, and closes a mill when one is offered.
    board.winningMove()
        ?: (if (level == Level.EASY) board.millMoves().randomOrNull(thinking.random) else null)
        ?: search(board, skill, thinking) { state.play(it)?.outcome == Outcome.Draw }
}

private const val ALL_POINTS = 0xFFFFFF

private val LINE_MASKS = IntArray(LINES.size) { i -> LINES[i].fold(0) { mask, point -> mask or (1 shl point) } }

/** The two lines through each point. */
private val POINT_LINES: Array<IntArray> = Array(POINTS) { point ->
    LINE_MASKS.filter { it and (1 shl point) != 0 }.toIntArray()
}

private val ADJACENT = IntArray(POINTS) { point ->
    LINES.fold(0) { mask, (a, b, c) ->
        mask or when (point) {
            a, c -> 1 shl b
            b -> 1 shl a or (1 shl c)
            else -> 0
        }
    }
}

private fun closesMill(men: Int, point: Int): Boolean =
    POINT_LINES[point][0].let { men and it == it } || POINT_LINES[point][1].let { men and it == it }

/** The points next to any of these men. */
private fun around(men: Int): Int {
    var left = men
    var found = 0
    while (left != 0) {
        found = found or ADJACENT[left.countTrailingZeroBits()]
        left = left and (left - 1)
    }
    return found
}

/** What is worth counting, and for how much, while men are still being placed and afterwards. */
private class Weights(
    val man: Int,
    val mill: Int,
    val pair: Int,
    val fork: Int,
    val blocked: Int,
    val mobility: Int,
    val swing: Int,
)

private val PLACING = Weights(man = 300, mill = 45, pair = 30, fork = 70, blocked = 14, mobility = 6, swing = 60)
private val MOVING = Weights(man = 320, mill = 40, pair = 25, fork = 60, blocked = 25, mobility = 9, swing = 140)

/**
 * Nine Men's Morris as a bit set of men for each player. White, who is the first player, is 0.
 * Repetition and the move limit are not tracked.
 */
internal class MorrisSearchBoard(state: MorrisState) : SearchBoard {
    private val men = IntArray(2)
    private val hands = intArrayOf(state.inHand(state.first), state.inHand(state.first.other))
    private var removing = state.removing
    override var side = if (state.turn == state.first) 0 else 1
        private set
    override var over = false
        private set
    private var moveStack = IntArray(64)
    private var flags = IntArray(64)
    private var depth = 0

    init {
        for (point in 0 until POINTS) {
            val owner = state[point]?.player ?: continue
            val index = if (owner == state.first) 0 else 1
            men[index] = men[index] or (1 shl point)
        }
        over = stuck()
    }

    /** Every part of the position fits, and multiplying by an odd number only spreads it out. */
    override val key: Long
        get() = (
            men[0].toLong() or (men[1].toLong() shl 24) or (hands[0].toLong() shl 48) or
                (hands[1].toLong() shl 52) or (side.toLong() shl 56) or ((if (removing) 1L else 0L) shl 57)
            ) * -0x61c8864680b583ebL

    private fun empties(): Int = ALL_POINTS and (men[0] or men[1]).inv()

    private fun canFly(player: Int): Boolean = hands[player] == 0 && men[player].countOneBits() == 3

    /** Whether the player to move has lost: too few men, or nowhere to go. */
    private fun stuck(): Boolean {
        if (removing) return false
        val total = men[side].countOneBits() + hands[side]
        if (total < 3) return true
        if (hands[side] > 0 || canFly(side)) return empties() == 0
        return around(men[side]) and empties() == 0
    }

    override fun play(move: Int) {
        if (depth == moveStack.size) {
            moveStack = moveStack.copyOf(depth * 2)
            flags = flags.copyOf(depth * 2)
        }
        moveStack[depth] = move
        flags[depth] = (if (removing) 1 else 0) or (side shl 1) or (if (over) 4 else 0)
        depth++
        val from = fromOf(move)
        val to = toOf(move)
        if (to == HAND) {
            men[1 - side] = men[1 - side] and (1 shl from).inv()
            removing = false
            side = 1 - side
        } else {
            if (from == HAND) hands[side]-- else men[side] = men[side] and (1 shl from).inv()
            men[side] = men[side] or (1 shl to)
            if (closesMill(men[side], to) && men[1 - side] != 0) removing = true else side = 1 - side
        }
        over = stuck()
    }

    override fun undo() {
        depth--
        val from = fromOf(moveStack[depth])
        val to = toOf(moveStack[depth])
        removing = flags[depth] and 1 != 0
        side = flags[depth] shr 1 and 1
        over = flags[depth] and 4 != 0
        if (to == HAND) {
            men[1 - side] = men[1 - side] or (1 shl from)
        } else {
            men[side] = men[side] and (1 shl to).inv()
            if (from == HAND) hands[side]++ else men[side] = men[side] or (1 shl from)
        }
    }

    /** A move that wins at once, if there is one. */
    fun winningMove(): Int? {
        val mover = side
        return moves().firstOrNull { move ->
            play(move)
            val wins = over && side != mover
            undo()
            wins
        }
    }

    /** The moves that close a mill. */
    fun millMoves(): List<Int> = loudMoves().filter { toOf(it) != HAND }

    override fun moves(): IntArray = if (removing) removals() else steps(millsOnly = false)

    override fun loudMoves(): IntArray = if (removing) removals() else steps(millsOnly = true)

    /** A man in a mill is safe unless they all are. Men about to make trouble go first. */
    private fun removals(): IntArray {
        val theirs = men[1 - side]
        var loose = 0
        var left = theirs
        while (left != 0) {
            val point = left.countTrailingZeroBits()
            left = left and (left - 1)
            if (!closesMill(theirs, point)) loose = loose or (1 shl point)
        }
        var open = if (loose != 0) loose else theirs
        val found = IntArray(open.countOneBits())
        val ranks = IntArray(found.size)
        var count = 0
        while (open != 0) {
            val point = open.countTrailingZeroBits()
            open = open and (open - 1)
            insert(found, ranks, count++, moveOf(point, HAND), usefulness(1 - side, point))
        }
        return found
    }

    /** How much the man on [point] is doing for [player]: its part in lines, and the mills it blocks. */
    private fun usefulness(player: Int, point: Int): Int {
        var total = (ADJACENT[point] and empties()).countOneBits()
        for (line in POINT_LINES[point]) {
            if (line and men[1 - player] == 0) total += 10 * (line and men[player]).countOneBits()
            if ((line and men[1 - player]).countOneBits() == 2) total += 25
        }
        return total
    }

    private fun steps(millsOnly: Boolean): IntArray {
        val empty = empties()
        // Nine men with four neighbors at most, or three flying men with 18 empty points.
        val found = IntArray(MAX_STEPS)
        val ranks = IntArray(MAX_STEPS)
        var count = 0
        var sources = if (hands[side] > 0) 1 else men[side]
        while (sources != 0) {
            val placing = hands[side] > 0
            val from = if (placing) HAND else sources.countTrailingZeroBits()
            sources = sources and (sources - 1)
            val stay = if (placing) men[side] else men[side] and (1 shl from).inv()
            var targets = if (placing || canFly(side)) empty else ADJACENT[from] and empty
            while (targets != 0) {
                val to = targets.countTrailingZeroBits()
                targets = targets and (targets - 1)
                val mill = closesMill(stay or (1 shl to), to)
                if (millsOnly && !mill) continue
                insert(found, ranks, count++, moveOf(from, to), rank(stay, to, mill))
            }
        }
        return found.copyOf(count)
    }

    private fun rank(stay: Int, to: Int, mill: Boolean): Int {
        var rank = ADJACENT[to].countOneBits()
        if (mill) rank += 100
        if (closesMill(men[1 - side] or (1 shl to), to)) rank += 50
        for (line in POINT_LINES[to]) {
            if (line and men[1 - side] == 0 && (line and stay).countOneBits() == 1) rank += 10
        }
        return rank
    }

    private fun insert(found: IntArray, ranks: IntArray, size: Int, move: Int, rank: Int) {
        var at = size
        while (at > 0 && ranks[at - 1] < rank) {
            ranks[at] = ranks[at - 1]
            found[at] = found[at - 1]
            at--
        }
        ranks[at] = rank
        found[at] = move
    }

    override fun score(): Int {
        if (over) return if (side == 1) WIN else -WIN
        val weights = if (hands[0] + hands[1] > 0) PLACING else MOVING
        var total = strength(0, weights) - strength(1, weights)
        // A man about to come off counts already, and a mill ready to be closed counts for the mover.
        if (removing) total += if (side == 0) weights.man else -weights.man
        else if (canClose(side)) total += if (side == 0) weights.swing else -weights.swing
        return total
    }

    private fun strength(player: Int, weights: Weights): Int {
        val own = men[player]
        val other = men[1 - player]
        var mills = 0
        var pairs = 0
        var forks = 0
        var seen = 0
        for (line in LINE_MASKS) {
            if (line and other != 0) continue
            val held = line and own
            when (held.countOneBits()) {
                3 -> mills++
                2 -> {
                    pairs++
                    // A man shared by two unfinished mills threatens both.
                    if (seen and held != 0) forks++
                    seen = seen or held
                }
            }
        }
        var total = (own.countOneBits() + hands[player]) * weights.man +
            mills * weights.mill + pairs * weights.pair + forks * weights.fork
        if (!canFly(player)) total += freedom(own, weights)
        return total
    }

    private fun freedom(own: Int, weights: Weights): Int {
        val empty = empties()
        var left = own
        var moves = 0
        var blocked = 0
        while (left != 0) {
            val free = (ADJACENT[left.countTrailingZeroBits()] and empty).countOneBits()
            left = left and (left - 1)
            moves += free
            if (free == 0) blocked++
        }
        return moves * weights.mobility - blocked * weights.blocked
    }

    /** Whether [player] could close a mill with their next move. */
    private fun canClose(player: Int): Boolean {
        val own = men[player]
        val empty = empties()
        val anywhere = hands[player] > 0 || canFly(player)
        return LINE_MASKS.any { line ->
            val gap = line and empty
            if (gap == 0 || (line and own).countOneBits() != 2) return@any false
            val point = gap.countTrailingZeroBits()
            // While placing, a man comes from the hand; flying, it must not come from the line itself.
            if (hands[player] > 0) true
            else if (anywhere) own and line.inv() != 0
            else ADJACENT[point] and own and line.inv() != 0
        }
    }

    private companion object {
        const val MAX_STEPS = 64
    }
}
