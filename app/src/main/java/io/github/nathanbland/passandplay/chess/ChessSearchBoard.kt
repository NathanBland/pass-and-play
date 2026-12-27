package io.github.nathanbland.passandplay.chess

import io.github.nathanbland.passandplay.computer.SearchBoard
import io.github.nathanbland.passandplay.computer.WIN
import kotlin.math.abs
import kotlin.math.max
import kotlin.random.Random

/*
 * A piece is a number: its Kind's ordinal plus one, plus 8 if it is black, and 0 is an empty square.
 * Squares and moves are numbered as in the game. Player 0 is White.
 */
private const val PAWN = 1
private const val KNIGHT = 2
private const val BISHOP = 3
private const val ROOK = 4
private const val QUEEN = 5
private const val KING = 6
private const val BLACK = 8

private const val MAX_PLY = 128
private const val MAX_MOVES = 256
private const val FIFTY_MOVES = 100
private const val UNKNOWN = -1

/** A [ChessState] in a form that is quick to change and judge. Repetition is left to the game. */
internal class ChessSearchBoard(state: ChessState, private val quiesce: Boolean = true) : SearchBoard {
    private val squares = IntArray(SQUARES)
    private val kings = IntArray(2)
    private val counts = IntArray(16)
    override var side = if (state.whiteToMove) 0 else 1
        private set
    private var castling = state.castling
    private var skipped = state.skipped
    private var quiet = state.quietPlies
    private var hash = 0L

    // Material and placement for White, as it counts early and late in the game.
    private var early = 0
    private var late = 0
    private var phase = 0

    private var ply = 0
    private val moveStack = IntArray(MAX_PLY)
    private val takenStack = IntArray(MAX_PLY)
    private val castlingStack = IntArray(MAX_PLY)
    private val skippedStack = IntArray(MAX_PLY)
    private val quietStack = IntArray(MAX_PLY)
    private val hashStack = LongArray(MAX_PLY)
    private val overStack = IntArray(MAX_PLY) { UNKNOWN }

    private val buffer = IntArray(MAX_MOVES)
    private val ranks = IntArray(MAX_MOVES)

    init {
        for (square in 0 until SQUARES) {
            val piece = state[square] ?: continue
            put(square, piece.kind.ordinal + 1 + if (piece.white) 0 else BLACK)
        }
        hash = hash xor Zobrist.castling[castling]
        if (skipped >= 0) hash = hash xor Zobrist.skipped[skipped % SIZE]
        if (side == 1) hash = hash xor Zobrist.BLACK_TO_MOVE
    }

    /** Whether one side has nothing left but its king. */
    val bareKing: Boolean get() = (0..1).any { color -> (PAWN..QUEEN).all { counts[it + color * BLACK] == 0 } }

    override val key: Long get() = hash

    override val over: Boolean
        get() {
            if (overStack[ply] == UNKNOWN) {
                overStack[ply] = if (cannotBeWon() || quiet >= FIFTY_MOVES || !canMove()) 1 else 0
            }
            return overStack[ply] == 1
        }

    override fun moves(): IntArray = ordered(generate(loud = false))

    /** Captures and new queens, leaving out those that plainly give away more than they take. */
    override fun loudMoves(): IntArray = if (quiesce) ordered(generate(loud = true)) else SearchBoard.NONE

    override fun play(move: Int) {
        val from = move.from
        val to = move.to
        val piece = squares[from]
        val kind = piece and 7
        val passing = kind == PAWN && to == skipped
        val takenAt = if (passing) from / SIZE * SIZE + to % SIZE else to
        val taken = squares[takenAt]
        moveStack[ply] = move
        takenStack[ply] = taken
        castlingStack[ply] = castling
        skippedStack[ply] = skipped
        quietStack[ply] = quiet
        hashStack[ply] = hash
        ply++
        overStack[ply] = UNKNOWN

        if (skipped >= 0) hash = hash xor Zobrist.skipped[skipped % SIZE]
        hash = hash xor Zobrist.castling[castling]
        if (taken != 0) take(takenAt)
        take(from)
        put(to, if (move.promotion == 0) piece else PROMOTIONS[move.promotion - 1].ordinal + 1 + (piece and BLACK))
        if (kind == KING && abs(to - from) == 2) shift(if (to > from) from + 3 else from - 4, (from + to) / 2)
        castling = castling and RIGHTS_KEPT[from] and RIGHTS_KEPT[to]
        skipped = if (kind == PAWN && abs(to - from) == 2 * SIZE) (from + to) / 2 else -1
        quiet = if (kind == PAWN || taken != 0) 0 else quiet + 1
        side = 1 - side
        hash = hash xor Zobrist.castling[castling] xor Zobrist.BLACK_TO_MOVE
        if (skipped >= 0) hash = hash xor Zobrist.skipped[skipped % SIZE]
    }

    override fun undo() {
        ply--
        side = 1 - side
        val move = moveStack[ply]
        val from = move.from
        val to = move.to
        val piece = if (move.promotion == 0) squares[to] else PAWN + side * BLACK
        take(to)
        put(from, piece)
        if (piece and 7 == KING && abs(to - from) == 2) shift((from + to) / 2, if (to > from) from + 3 else from - 4)
        castling = castlingStack[ply]
        skipped = skippedStack[ply]
        quiet = quietStack[ply]
        val taken = takenStack[ply]
        if (taken != 0) put(if (piece and 7 == PAWN && to == skipped) from / SIZE * SIZE + to % SIZE else to, taken)
        hash = hashStack[ply]
    }

    private fun put(square: Int, piece: Int) {
        squares[square] = piece
        counts[piece]++
        hash = hash xor Zobrist.pieces[piece][square]
        early += Tables.early[piece][square]
        late += Tables.late[piece][square]
        phase += Tables.PHASE[piece and 7]
        if (piece and 7 == KING) kings[piece shr 3] = square
    }

    private fun take(square: Int) {
        val piece = squares[square]
        squares[square] = 0
        counts[piece]--
        hash = hash xor Zobrist.pieces[piece][square]
        early -= Tables.early[piece][square]
        late -= Tables.late[piece][square]
        phase -= Tables.PHASE[piece and 7]
    }

    private fun shift(from: Int, to: Int) {
        val piece = squares[from]
        take(from)
        put(to, piece)
    }

    private fun attacked(square: Int, by: Int): Boolean {
        val color = by * BLACK
        for (at in Geometry.pawnAttackers[by][square]) if (squares[at] == PAWN + color) return true
        for (at in Geometry.knight[square]) if (squares[at] == KNIGHT + color) return true
        for (at in Geometry.king[square]) if (squares[at] == KING + color) return true
        val rays = Geometry.rays[square]
        for (direction in rays.indices) {
            val slider = color + if (direction < Geometry.DIAGONAL) ROOK else BISHOP
            for (at in rays[direction]) {
                val piece = squares[at]
                if (piece == 0) continue
                if (piece == slider || piece == QUEEN + color) return true
                break
            }
        }
        return false
    }

    /** Whether a move that fits the piece making it keeps that side's king out of check. */
    private fun safe(move: Int): Boolean {
        val from = move.from
        val to = move.to
        val piece = squares[from]
        val target = squares[to]
        val passing = if (piece and 7 == PAWN && to == skipped) from / SIZE * SIZE + to % SIZE else -1
        val passed = if (passing >= 0) squares[passing] else 0
        squares[from] = 0
        squares[to] = piece
        if (passing >= 0) squares[passing] = 0
        val safe = !attacked(if (piece and 7 == KING) to else kings[side], 1 - side)
        squares[from] = piece
        squares[to] = target
        if (passing >= 0) squares[passing] = passed
        return safe
    }

    private fun canMove(): Boolean {
        val count = pseudoMoves(loud = false)
        for (i in 0 until count) if (safe(buffer[i])) return true
        return false
    }

    /** Puts the legal moves at the start of [buffer] and returns how many there are. */
    private fun generate(loud: Boolean): Int {
        val count = pseudoMoves(loud)
        var legal = 0
        for (i in 0 until count) {
            val move = buffer[i]
            if (loud && losing(move) || !safe(move)) continue
            buffer[legal] = move
            ranks[legal] = rank(move)
            legal++
        }
        return legal
    }

    private fun losing(move: Int): Boolean {
        val target = squares[move.to] and 7
        val mover = squares[move.from] and 7
        if (move.promotion != 0 || target == 0 || Tables.VALUE[target] >= Tables.VALUE[mover]) return false
        val pawn = PAWN + (1 - side) * BLACK
        return Geometry.pawnAttackers[1 - side][move.to].any { squares[it] == pawn }
    }

    /** Biggest victim first, cheapest attacker, then quiet moves by the squares they improve on. */
    private fun rank(move: Int): Int {
        val piece = squares[move.from]
        var taken = squares[move.to] and 7
        if (piece and 7 == PAWN && move.to == skipped) taken = PAWN
        val queening = if (move.promotion == 1) Tables.VALUE[QUEEN] else 0
        if (taken != 0 || queening != 0) return 100_000 + 10 * (Tables.VALUE[taken] + queening) - (piece and 7)
        val gain = Tables.early[piece][move.to] - Tables.early[piece][move.from]
        return if (side == 0) gain else -gain
    }

    private fun ordered(count: Int): IntArray {
        for (i in 1 until count) {
            val move = buffer[i]
            val rank = ranks[i]
            var at = i
            while (at > 0 && ranks[at - 1] < rank) {
                buffer[at] = buffer[at - 1]
                ranks[at] = ranks[at - 1]
                at--
            }
            buffer[at] = move
            ranks[at] = rank
        }
        return buffer.copyOf(count)
    }

    private fun pseudoMoves(loud: Boolean): Int {
        var count = 0
        for (from in 0 until SQUARES) {
            val piece = squares[from]
            if (piece == 0 || piece shr 3 != side) continue
            count = when (piece and 7) {
                PAWN -> pawnMoves(from, loud, count)
                KNIGHT -> stepMoves(from, Geometry.knight[from], loud, count)
                BISHOP -> slideMoves(from, Geometry.DIAGONAL, 8, loud, count)
                ROOK -> slideMoves(from, 0, Geometry.DIAGONAL, loud, count)
                QUEEN -> slideMoves(from, 0, 8, loud, count)
                else -> castlingMoves(from, loud, stepMoves(from, Geometry.king[from], loud, count))
            }
        }
        return count
    }

    private fun pawnMoves(from: Int, loud: Boolean, start: Int): Int {
        var count = start
        val forward = if (side == 0) -SIZE else SIZE
        val ahead = from + forward
        val last = ahead / SIZE == 0 || ahead / SIZE == SIZE - 1
        if (squares[ahead] == 0 && (!loud || last)) {
            count = addPawn(from, ahead, last, loud, count)
            val home = from / SIZE == if (side == 0) SIZE - 2 else 1
            if (!loud && home && squares[ahead + forward] == 0) buffer[count++] = chessMove(from, ahead + forward)
        }
        // A pawn attacks the squares from which a pawn of the other color would attack it.
        for (to in Geometry.pawnAttackers[1 - side][from]) {
            val target = squares[to]
            if (target != 0 && target shr 3 != side || to == skipped) count = addPawn(from, to, last, loud, count)
        }
        return count
    }

    private fun addPawn(from: Int, to: Int, last: Boolean, loud: Boolean, start: Int): Int {
        var count = start
        if (!last) {
            buffer[count++] = chessMove(from, to)
        } else {
            for (promotion in 1..if (loud) 1 else PROMOTIONS.size) buffer[count++] = chessMove(from, to, promotion)
        }
        return count
    }

    private fun stepMoves(from: Int, targets: IntArray, loud: Boolean, start: Int): Int {
        var count = start
        for (to in targets) {
            val target = squares[to]
            if (if (target == 0) !loud else target shr 3 != side) buffer[count++] = chessMove(from, to)
        }
        return count
    }

    private fun slideMoves(from: Int, first: Int, end: Int, loud: Boolean, start: Int): Int {
        var count = start
        for (direction in first until end) {
            for (to in Geometry.rays[from][direction]) {
                val target = squares[to]
                if (target == 0) {
                    if (!loud) buffer[count++] = chessMove(from, to)
                    continue
                }
                if (target shr 3 != side) buffer[count++] = chessMove(from, to)
                break
            }
        }
        return count
    }

    /** The king may not castle out of or through check. Landing in check is caught by [safe]. */
    private fun castlingMoves(from: Int, loud: Boolean, start: Int): Int {
        var count = start
        val rights = castling shr (2 * side)
        if (loud || rights and 3 == 0 || attacked(from, 1 - side)) return count
        if (rights and 1 != 0 && squares[from + 1] == 0 && squares[from + 2] == 0 && !attacked(from + 1, 1 - side)) {
            buffer[count++] = chessMove(from, from + 2)
        }
        val longClear = rights and 2 != 0 && squares[from - 1] == 0 && squares[from - 2] == 0 && squares[from - 3] == 0
        if (longClear && !attacked(from - 1, 1 - side)) buffer[count++] = chessMove(from, from - 2)
        return count
    }

    /** As the game has it: a lone knight, or nothing but bishops all on one square color. */
    private fun cannotBeWon(): Boolean {
        fun total(kind: Int) = counts[kind] + counts[kind + BLACK]
        if (total(PAWN) + total(ROOK) + total(QUEEN) != 0) return false
        if (total(KNIGHT) != 0) return total(KNIGHT) == 1 && total(BISHOP) == 0
        var colors = 0
        for (square in 0 until SQUARES) {
            if (squares[square] and 7 == BISHOP) colors = colors or (1 shl ((square / SIZE + square % SIZE) % 2))
        }
        return colors != 3
    }

    override fun score(): Int {
        if (over) {
            val mated = !canMove() && attacked(kings[side], 1 - side)
            return if (!mated) 0 else if (side == 0) -WIN else WIN
        }
        val middle = minOf(phase, Tables.FULL_PHASE)
        var opening = early
        var ending = late
        val pawns = Pawns(squares)
        for (square in 0 until SQUARES) {
            val piece = squares[square]
            if (piece == 0) continue
            val color = piece shr 3
            val sign = 1 - 2 * color
            when (piece and 7) {
                PAWN -> {
                    val passed = pawns.passedBonus(square, color)
                    val weak = pawns.weakness(square, color)
                    opening += sign * (passed / 2 - weak)
                    ending += sign * (passed - weak)
                }
                ROOK -> opening += sign * pawns.openness(color, square % SIZE)
                BISHOP, KNIGHT -> {
                    val reach = sign * 3 * reach(square, piece)
                    opening += reach
                    ending += reach
                }
                KING -> opening += sign * pawns.shelter(square, color)
            }
        }
        for (color in 0..1) {
            if (counts[BISHOP + color * BLACK] >= 2) {
                opening += (1 - 2 * color) * 30
                ending += (1 - 2 * color) * 45
            }
        }
        val blended = (opening * middle + ending * (Tables.FULL_PHASE - middle)) / Tables.FULL_PHASE
        return blended + mopUp(blended) + if (side == 0) 10 else -10
    }

    /** How many squares a minor piece has to go to. */
    private fun reach(square: Int, piece: Int): Int {
        val color = piece shr 3
        var count = 0
        if (piece and 7 == KNIGHT) {
            for (to in Geometry.knight[square]) if (squares[to] == 0 || squares[to] shr 3 != color) count++
            return count - 4
        }
        for (direction in Geometry.DIAGONAL until 8) {
            for (to in Geometry.rays[square][direction]) {
                if (squares[to] == 0) count++ else break
            }
        }
        return count - 6
    }

    /** With the other side down to a king and perhaps pieces, drive the king to the edge and close in. */
    private fun mopUp(balance: Int): Int {
        if (abs(balance) < 300) return 0
        val winner = if (balance > 0) 0 else 1
        val loser = 1 - winner
        if (counts[PAWN + loser * BLACK] != 0) return 0
        val king = kings[loser]
        val row = king / SIZE
        val column = king % SIZE
        val outward = max(3 - row, row - 4) + max(3 - column, column - 4)
        val apart = abs(kings[winner] / SIZE - row) + abs(kings[winner] % SIZE - column)
        val bonus = 15 * outward + 6 * (14 - apart)
        return if (winner == 0) bonus else -bonus
    }
}

/** Where the pawns are, file by file, for judging their structure and the kings' cover. */
private class Pawns(private val squares: IntArray) {
    // For each color and file, a bit for every row with a pawn on it.
    private val rows = IntArray(2 * SIZE)

    init {
        for (square in SIZE until SQUARES - SIZE) {
            val piece = squares[square]
            if (piece and 7 == PAWN) rows[(piece shr 3) * SIZE + square % SIZE] += 1 shl (square / SIZE)
        }
    }

    private fun file(color: Int, column: Int) = if (column in 0 until SIZE) rows[color * SIZE + column] else 0

    fun none(color: Int, column: Int) = file(color, column) == 0

    /** A bonus for a rook on a file its own pawns do not block, more if no pawn does. */
    fun openness(color: Int, column: Int): Int =
        if (!none(color, column)) 0 else if (none(1 - color, column)) 25 else 12

    /** A penalty for pawns that share a file or have no neighbor to guard them. */
    fun weakness(square: Int, color: Int): Int {
        val column = square % SIZE
        var penalty = 0
        if (file(color, column) and (file(color, column) - 1) != 0) penalty += 8
        if (none(color, column - 1) && none(color, column + 1)) penalty += 14
        return penalty
    }

    fun passedBonus(square: Int, color: Int): Int {
        val row = square / SIZE
        val column = square % SIZE
        val ahead = if (color == 0) (1 shl row) - 1 else 0xFF shl (row + 1)
        for (near in column - 1..column + 1) if (file(1 - color, near) and ahead != 0) return 0
        return PASSED[if (color == 0) SIZE - 1 - row else row]
    }

    /** Pawns in front of a king that stays at home are worth keeping; open files beside it are not. */
    fun shelter(king: Int, color: Int): Int {
        val row = king / SIZE
        val column = king % SIZE
        val forward = if (color == 0) -1 else 1
        var total = 0
        for (near in column - 1..column + 1) {
            if (near !in 0 until SIZE) continue
            val pawns = file(color, near)
            total += when {
                row + forward in 0 until SIZE && pawns and (1 shl (row + forward)) != 0 -> 15
                row + 2 * forward in 0 until SIZE && pawns and (1 shl (row + 2 * forward)) != 0 -> 8
                pawns == 0 -> -20
                else -> -5
            }
        }
        return total
    }

    private companion object {
        val PASSED = intArrayOf(0, 10, 15, 25, 45, 75, 120, 0)
    }
}

/** Which squares lie in each direction from each square. */
private object Geometry {
    /** Rays 0 to 3 are straight and the rest diagonal. */
    const val DIAGONAL = 4

    private val straight = listOf(-1 to 0, 1 to 0, 0 to -1, 0 to 1)
    private val diagonal = listOf(-1 to -1, -1 to 1, 1 to -1, 1 to 1)
    private val jumps = listOf(-2 to -1, -2 to 1, -1 to -2, -1 to 2, 1 to -2, 1 to 2, 2 to -1, 2 to 1)

    val knight = Array(SQUARES) { from -> targets(from, jumps) }
    val king = Array(SQUARES) { from -> targets(from, straight + diagonal) }

    val rays = Array(SQUARES) { from ->
        Array(8) { direction ->
            val (down, across) = (straight + diagonal)[direction]
            (1 until SIZE).mapNotNull { offset(from, it * down, it * across) }.toIntArray()
        }
    }

    /** Where a pawn of each color stands to attack a square: White's attack from the row below. */
    val pawnAttackers = Array(2) { color ->
        Array(SQUARES) { to -> targets(to, listOf((1 - 2 * color) to -1, (1 - 2 * color) to 1)) }
    }

    private fun targets(from: Int, steps: List<Pair<Int, Int>>): IntArray =
        steps.mapNotNull { (down, across) -> offset(from, down, across) }.toIntArray()

    private fun offset(from: Int, down: Int, across: Int): Int? {
        val row = from / SIZE + down
        val column = from % SIZE + across
        return if (row in 0 until SIZE && column in 0 until SIZE) row * SIZE + column else null
    }
}

/** The castling rights that survive a piece leaving or arriving on each square. */
private val RIGHTS_KEPT = IntArray(SQUARES) {
    when (it) {
        60 -> (WHITE_SHORT or WHITE_LONG).inv()
        63 -> WHITE_SHORT.inv()
        56 -> WHITE_LONG.inv()
        4 -> (BLACK_SHORT or BLACK_LONG).inv()
        7 -> BLACK_SHORT.inv()
        0 -> BLACK_LONG.inv()
        else -> -1
    }
}

/** Random numbers that, combined, give nearly every position its own key. */
private object Zobrist {
    private val random = Random(20_240_517)
    val pieces = Array(16) { LongArray(SQUARES) { random.nextLong() } }
    val castling = LongArray(16) { random.nextLong() }
    val skipped = LongArray(SIZE) { random.nextLong() }
    const val BLACK_TO_MOVE = 0x5851F42D4C957F2DL
}

/** What each piece is worth on each square, for White, so Black's are negative. */
private object Tables {
    val VALUE = intArrayOf(0, 100, 320, 330, 500, 950, 0)
    private val LATE_VALUE = intArrayOf(0, 120, 300, 320, 540, 960, 0)
    val PHASE = intArrayOf(0, 0, 1, 1, 2, 4, 0)
    const val FULL_PHASE = 24

    // Each table is White's view with the far rank first, the left half only; the right mirrors it.
    private val PAWN_EARLY = intArrayOf(
        0, 0, 0, 0, 50, 50, 50, 50, 15, 15, 20, 30, 5, 5, 10, 27,
        0, 0, 0, 22, 4, -4, -8, 0, 5, 10, 10, -22, 0, 0, 0, 0,
    )
    private val PAWN_LATE = intArrayOf(
        0, 0, 0, 0, 70, 70, 70, 70, 45, 45, 45, 45, 25, 25, 25, 25,
        12, 12, 12, 12, 4, 4, 4, 4, 0, 0, 0, 0, 0, 0, 0, 0,
    )
    private val KNIGHT_TABLE = intArrayOf(
        -50, -40, -30, -30, -40, -20, 0, 0, -30, 0, 10, 15, -30, 5, 15, 20,
        -30, 0, 15, 20, -30, 5, 10, 15, -40, -20, 0, 5, -50, -40, -30, -30,
    )
    private val BISHOP_TABLE = intArrayOf(
        -20, -10, -10, -10, -10, 0, 0, 0, -10, 0, 5, 10, -10, 5, 5, 10,
        -10, 0, 10, 10, -10, 10, 10, 10, -10, 12, 0, 0, -20, -10, -15, -10,
    )
    private val ROOK_TABLE = intArrayOf(
        0, 0, 0, 0, 10, 15, 15, 15, -5, 0, 0, 0, -5, 0, 0, 0,
        -5, 0, 0, 0, -5, 0, 0, 0, -5, 0, 0, 0, 0, 0, 2, 8,
    )
    private val QUEEN_TABLE = intArrayOf(
        -20, -10, -10, -5, -10, 0, 0, 0, -10, 0, 5, 5, -5, 0, 5, 5,
        -5, 0, 5, 5, -10, 5, 5, 5, -10, 0, 5, 0, -20, -10, -10, -5,
    )
    private val KING_EARLY = intArrayOf(
        -30, -40, -40, -50, -30, -40, -40, -50, -30, -40, -40, -50, -30, -40, -40, -50,
        -20, -30, -30, -40, -10, -20, -20, -20, 20, 20, -5, -10, 20, 35, 10, -5,
    )
    private val KING_LATE = intArrayOf(
        -50, -35, -25, -20, -30, -10, 0, 0, -20, 0, 20, 30, -20, 5, 30, 40,
        -20, 5, 30, 40, -20, 0, 20, 30, -30, -15, 0, 0, -50, -35, -25, -20,
    )

    val early = table(VALUE, listOf(PAWN_EARLY, KNIGHT_TABLE, BISHOP_TABLE, ROOK_TABLE, QUEEN_TABLE, KING_EARLY))
    val late = table(LATE_VALUE, listOf(PAWN_LATE, KNIGHT_TABLE, BISHOP_TABLE, ROOK_TABLE, QUEEN_TABLE, KING_LATE))

    private fun table(values: IntArray, placement: List<IntArray>): Array<IntArray> = Array(16) { piece ->
        val kind = piece and 7
        val black = piece >= BLACK
        IntArray(SQUARES) { square ->
            if (kind !in PAWN..KING) {
                0
            } else {
                val seen = if (black) square xor (SQUARES - SIZE) else square
                val column = minOf(seen % SIZE, SIZE - 1 - seen % SIZE)
                val value = values[kind] + placement[kind - 1][seen / SIZE * SIZE / 2 + column]
                if (black) -value else value
            }
        }
    }
}
