package io.github.nathanbland.passandplay.checkers

import io.github.nathanbland.passandplay.computer.SearchBoard
import io.github.nathanbland.passandplay.computer.WIN
import kotlin.math.abs
import kotlin.math.max

private const val MAX_PLY = 128
private const val MAX_MOVES = 64

/** A forced jump that leaves a side without a move, found while judging a position. */
private const val NEARLY_WON = WIN / 2

private const val MAN = 100
private const val KING = 160

/** The playing squares in each home row, and the middle of the board. */
private const val TOP_ROW = 0xFFL
private const val BOTTOM_ROW = 0xFFL shl (SQUARES - SIZE)
private const val MIDDLE = 0x00003C3C3C3C0000L

/**
 * A [CheckersState] as bit sets, one bit to a square. Player 0 is whoever moved first, going up the
 * board. Repetition and the 40-move rule are left to the game. With [seesJumps], a position with
 * jumps still to be made is judged by how they turn out, since they cannot be declined.
 */
internal class CheckersSearchBoard(state: CheckersState, private val seesJumps: Boolean = true) : SearchBoard {
    private val pieces = LongArray(2)
    private var kings = 0L
    private var jumping = state.jumping ?: -1
    override var side = if (state.turn == state.first) 0 else 1
        private set

    private var ply = 0
    private val pieceStack = LongArray(2 * MAX_PLY)
    private val kingStack = LongArray(MAX_PLY)
    private val jumpingStack = IntArray(MAX_PLY)
    private val sideStack = IntArray(MAX_PLY)
    private val buffer = IntArray(MAX_MOVES)

    init {
        for (square in 0 until SQUARES) {
            val piece = state[square] ?: continue
            val owner = if (piece.player == state.first) 0 else 1
            pieces[owner] = pieces[owner] or (1L shl square)
            if (piece.king) kings = kings or (1L shl square)
        }
    }

    override val key: Long
        get() {
            var key = mix(pieces[0])
            key = mix(key xor pieces[1])
            key = mix(key xor kings)
            return mix(key xor (side + 2 * (jumping + 1)).toLong())
        }

    override val over: Boolean get() = !canJump() && (jumping >= 0 || !canStep())

    override fun moves(): IntArray {
        var count = jumps()
        if (count == 0 && jumping < 0) count = steps()
        return buffer.copyOf(count)
    }

    override fun play(move: Int) {
        val from = move / SQUARES
        val to = move % SQUARES
        pieceStack[2 * ply] = pieces[0]
        pieceStack[2 * ply + 1] = pieces[1]
        kingStack[ply] = kings
        jumpingStack[ply] = jumping
        sideStack[ply] = side
        ply++

        val king = kings and (1L shl from) != 0L
        val jump = abs(to / SIZE - from / SIZE) == 2
        val crown = !king && to / SIZE == if (side == 0) 0 else SIZE - 1
        pieces[side] = pieces[side] xor (1L shl from) xor (1L shl to)
        kings = kings and (1L shl from).inv()
        if (king || crown) kings = kings or (1L shl to)
        if (jump) {
            val over = (1L shl ((from + to) / 2)).inv()
            pieces[1 - side] = pieces[1 - side] and over
            kings = kings and over
        }
        // Crowning ends the turn, even if the new king could jump again.
        jumping = if (jump && !crown) to else -1
        if (jumping < 0 || !canJump()) {
            jumping = -1
            side = 1 - side
        }
    }

    override fun undo() {
        ply--
        pieces[0] = pieceStack[2 * ply]
        pieces[1] = pieceStack[2 * ply + 1]
        kings = kingStack[ply]
        jumping = jumpingStack[ply]
        side = sideStack[ply]
    }

    /** The ways a piece may go: a man forwards only, a king every way. */
    private fun firstWay(square: Int) = if (kings and (1L shl square) != 0L || side == 0) 0 else 2

    private fun endWay(square: Int) = if (kings and (1L shl square) != 0L || side == 1) 4 else 2

    private fun movers() = if (jumping >= 0) 1L shl jumping else pieces[side]

    private fun occupied() = pieces[0] or pieces[1]

    private fun canJump(): Boolean {
        var left = movers()
        while (left != 0L) {
            val from = left.countTrailingZeroBits()
            left = left and (left - 1)
            for (way in firstWay(from) until endWay(from)) {
                if (jumpTarget(from, way) >= 0) return true
            }
        }
        return false
    }

    /** Where [from] lands jumping that way, or -1 if it can't. */
    private fun jumpTarget(from: Int, way: Int): Int {
        val to = JUMPS[4 * from + way]
        if (to < 0 || occupied() and (1L shl to) != 0L) return -1
        return if (pieces[1 - side] and (1L shl STEPS[4 * from + way]) != 0L) to else -1
    }

    private fun canStep(): Boolean {
        var left = pieces[side]
        while (left != 0L) {
            val from = left.countTrailingZeroBits()
            left = left and (left - 1)
            for (way in firstWay(from) until endWay(from)) {
                val to = STEPS[4 * from + way]
                if (to >= 0 && occupied() and (1L shl to) == 0L) return true
            }
        }
        return false
    }

    /** Puts the jumps in [buffer], those that take a king first, and returns how many there are. */
    private fun jumps(): Int {
        var count = 0
        var kingsTaken = 0
        var left = movers()
        while (left != 0L) {
            val from = left.countTrailingZeroBits()
            left = left and (left - 1)
            for (way in firstWay(from) until endWay(from)) {
                val to = jumpTarget(from, way)
                if (to < 0) continue
                buffer[count] = from * SQUARES + to
                if (kings and (1L shl STEPS[4 * from + way]) != 0L) {
                    buffer[count] = buffer[kingsTaken]
                    buffer[kingsTaken++] = from * SQUARES + to
                }
                count++
            }
        }
        return count
    }

    /** Puts the plain moves in [buffer], crowning moves first, and returns how many there are. */
    private fun steps(): Int {
        var count = 0
        var crowning = 0
        var left = pieces[side]
        while (left != 0L) {
            val from = left.countTrailingZeroBits()
            left = left and (left - 1)
            val man = kings and (1L shl from) == 0L
            for (way in firstWay(from) until endWay(from)) {
                val to = STEPS[4 * from + way]
                if (to < 0 || occupied() and (1L shl to) != 0L) continue
                buffer[count] = from * SQUARES + to
                if (man && (to / SIZE == 0 || to / SIZE == SIZE - 1)) {
                    buffer[count] = buffer[crowning]
                    buffer[crowning++] = from * SQUARES + to
                }
                count++
            }
        }
        return count
    }

    override fun score(): Int {
        if (over) return if (side == 0) -WIN else WIN
        return if (seesJumps) afterJumps(-WIN, WIN) else judge()
    }

    /** The judgment for player 0 once every forced jump from here has been made. */
    private fun afterJumps(low: Int, high: Int): Int {
        if (!canJump()) return judge()
        var alpha = low
        var beta = high
        val mover = side
        var best = if (mover == 0) -WIN else WIN
        val count = jumps()
        val moves = buffer.copyOf(count)
        for (move in moves) {
            play(move)
            val value = if (over) if (side == 0) -NEARLY_WON else NEARLY_WON else afterJumps(alpha, beta)
            undo()
            if (mover == 0) {
                best = max(best, value)
                alpha = max(alpha, value)
            } else {
                best = minOf(best, value)
                beta = minOf(beta, value)
            }
            if (alpha >= beta) break
        }
        return best
    }

    private fun judge(): Int {
        val first = material(0)
        val second = material(1)
        var score = first - second + placement(0) - placement(1)
        val total = (pieces[0] or pieces[1]).countOneBits()
        // Ahead in material, fewer pieces make the win easier, so trading is good.
        if (first != second) {
            val ahead = if (first > second) 0 else 1
            val sign = 1 - 2 * ahead
            score += sign * 4 * (24 - total)
            if (total <= 10) score -= sign * distance(ahead)
        }
        return score + if (side == 0) 4 else -4
    }

    private fun material(player: Int): Int =
        MAN * (pieces[player] and kings.inv()).countOneBits() + KING * (pieces[player] and kings).countOneBits()

    /** Men gain by advancing and by guarding home; everything gains in the middle. */
    private fun placement(player: Int): Int {
        val men = pieces[player] and kings.inv()
        var score = 4 * (pieces[player] and MIDDLE).countOneBits()
        score += 9 * (men and if (player == 0) BOTTOM_ROW else TOP_ROW).countOneBits()
        var left = men
        while (left != 0L) {
            val square = left.countTrailingZeroBits()
            left = left and (left - 1)
            val advanced = if (player == 0) SIZE - 1 - square / SIZE else square / SIZE
            score += advanced * advanced / 2 + advanced
        }
        return score
    }

    /** How far the stronger side's kings still are from the pieces they should be hunting. */
    private fun distance(player: Int): Int {
        var total = 0
        var hunters = pieces[player] and kings
        while (hunters != 0L) {
            val from = hunters.countTrailingZeroBits()
            hunters = hunters and (hunters - 1)
            var nearest = SIZE
            var prey = pieces[1 - player]
            while (prey != 0L) {
                val to = prey.countTrailingZeroBits()
                prey = prey and (prey - 1)
                nearest = minOf(nearest, max(abs(from / SIZE - to / SIZE), abs(from % SIZE - to % SIZE)))
            }
            total += 5 * nearest
        }
        return total
    }
}

private val WAYS = arrayOf(-1 to -1, -1 to 1, 1 to -1, 1 to 1)

/** For every square and way, the square that many diagonal steps off, or -1. */
private fun reach(steps: Int) = IntArray(4 * SQUARES) {
    val (down, across) = WAYS[it % 4]
    val row = it / 4 / SIZE + steps * down
    val column = it / 4 % SIZE + steps * across
    if (row in 0 until SIZE && column in 0 until SIZE) row * SIZE + column else -1
}

private val STEPS = reach(1)
private val JUMPS = reach(2)

/** Spreads every bit of a number over all of the result. */
private fun mix(value: Long): Long {
    var x = value + -0x61c8864680b583ebL
    x = (x xor (x ushr 30)) * -0x40a7b892e31b1a47L
    x = (x xor (x ushr 27)) * -0x6b2fb644ecceee15L
    return x xor (x ushr 31)
}
