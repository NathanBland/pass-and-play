package io.github.nathanbland.passandplay.computer

/** The score of a game player 0 has won. Every other score must be well below it. */
const val WIN = 1_000_000

private const val INFINITY = 2 * WIN

/** Scores beyond this are wins, some number of moves away. */
private const val SURE = WIN - 1_000

/**
 * A board built for speed that is changed in place, for [search] to try moves on. The players are 0
 * and 1, and either may move several times in a row if the game works that way.
 */
interface SearchBoard {
    /** Who moves next, 0 or 1. */
    val side: Int

    val over: Boolean

    /** How good things look for player 0. Once the game is [over]: [WIN], -[WIN], or 0 for a draw. */
    fun score(): Int

    /** Every sensible move, most promising first: the better the order, the faster the search. */
    fun moves(): IntArray

    /**
     * Moves too violent to stop in front of, such as captures. When the search is as deep as it
     * goes it still follows these, unless the player to move would rather leave things as they are.
     */
    fun loudMoves(): IntArray = NONE

    fun play(move: Int)

    /** Takes back the last move played. */
    fun undo()

    /** The same for equal positions, including whose turn it is, and different for others. 0 to not remember any. */
    val key: Long get() = 0

    companion object {
        val NONE = IntArray(0)
    }
}

/** How hard [search] tries. */
class Skill(
    /** How many moves it looks ahead. */
    val depth: Int,
    /** Roughly how many positions it looks at before it settles for less depth. */
    val nodes: Int = Int.MAX_VALUE,
    /** How far off its judgment of a move can be, as a score. It never misjudges a certain win or loss. */
    val noise: Int = 0,
    /** The chance of playing any move at all without thinking, unless one wins at once. */
    val slip: Double = 0.0,
)

/**
 * Finds a move by alpha-beta search, one move deeper each time. [draws] says which moves would end
 * the real game in a draw, for draws the board doesn't know about, such as by repetition.
 */
suspend fun search(board: SearchBoard, skill: Skill, thinking: Thinking, draws: (Int) -> Boolean = { false }): Int =
    Search(board, skill, thinking).run(draws)

private class Search(private val board: SearchBoard, private val skill: Skill, private val thinking: Thinking) {
    private var nodes = 0
    private var stopped = false

    // What is known about positions seen before, in the slot their key picks.
    private val keys = LongArray(if (skill.depth > 2) SLOTS else 1)
    private val facts = LongArray(keys.size)

    suspend fun run(draws: (Int) -> Boolean): Int {
        val moves = board.moves()
        if (moves.size == 1) return moves[0]
        if (skill.slip > 0 && thinking.random.nextDouble() < skill.slip) {
            return moves.firstOrNull(::wins) ?: moves[thinking.random.nextInt(moves.size)]
        }
        val drawn = moves.filter(draws).toSet()
        val noise = moves.associateWith { if (skill.noise > 0) thinking.random.nextInt(-skill.noise, skill.noise + 1) else 0 }
        var order = moves.toList()
        var best = order[0]
        for (depth in 1..skill.depth) {
            val scores = HashMap<Int, Int>()
            var top = -INFINITY
            for (move in order) {
                thinking.rest()
                val off = noise.getValue(move)
                // Moves that can't beat the best so far don't need an exact score.
                val floor = if (top == -INFINITY) -INFINITY else top - off
                val exact = if (move in drawn) 0 else after(move, depth, floor, INFINITY, 0)
                if (stopped) break
                val score = if (exact > SURE || exact < -SURE) exact else exact + off
                scores[move] = score
                if (score > top) {
                    top = score
                    best = move
                }
            }
            // A sure win won't get any better, nor a sure loss.
            if (stopped || top > SURE || top < -SURE) break
            order = listOf(best) + (order - best).sortedByDescending { scores.getValue(it) }
        }
        return best
    }

    private fun wins(move: Int) = after(move, 1, -INFINITY, INFINITY, 0) > SURE

    /** What playing [move] is worth to whoever plays it. */
    private fun after(move: Int, depth: Int, alpha: Int, beta: Int, ply: Int): Int {
        val side = board.side
        board.play(move)
        // The turn doesn't always pass.
        val score = if (!board.over && board.side == side) value(depth - 1, alpha, beta, ply + 1)
        else if (board.over) sooner(if (side == 0) board.score() else -board.score(), ply + 1)
        else -value(depth - 1, -beta, -alpha, ply + 1)
        board.undo()
        return score
    }

    private fun sooner(score: Int, ply: Int) = if (score > SURE) score - ply else if (score < -SURE) score + ply else score

    /** What the position is worth to the player to move. */
    private fun value(depth: Int, low: Int, beta: Int, ply: Int): Int {
        if (++nodes >= skill.nodes || nodes % 256 == 0 && thinking.outOfTime) stopped = true
        if (stopped) return 0
        if (depth <= 0) return settle(low, beta, ply, LOUD_DEPTH)

        val key = board.key
        val slot = (key xor (key ushr 32)).toInt() and (keys.size - 1)
        var hint = -1
        if (key != 0L && keys[slot] == key) {
            val fact = facts[slot]
            hint = (fact and 0xFFFFFF).toInt() - 1
            val bound = (fact shr 24 and 3).toInt()
            if ((fact shr 26 and 0x3F).toInt() >= depth) {
                var known = (fact shr 32).toInt()
                if (known > SURE) known -= ply else if (known < -SURE) known += ply
                if (bound == EXACT || bound == AT_LEAST && known >= beta || bound == AT_MOST && known <= low) return known
            }
        }

        var alpha = low
        var best = -INFINITY
        var bestMove = -1
        val moves = board.moves()
        val first = if (hint >= 0) moves.indexOf(hint) else -1
        for (i in moves.indices) {
            // The best move from last time goes first, and the ones before it move up.
            val move = if (first < 0 || i > first) moves[i] else if (i == 0) hint else moves[i - 1]
            val score = after(move, depth, alpha, beta, ply)
            if (stopped) return 0
            if (score > best) {
                best = score
                bestMove = move
            }
            if (score > alpha) alpha = score
            if (alpha >= beta) break
        }
        if (key != 0L) {
            val bound = if (best >= beta) AT_LEAST else if (best > low) EXACT else AT_MOST
            val saved = if (best > SURE) best + ply else if (best < -SURE) best - ply else best
            keys[slot] = key
            facts[slot] = (saved.toLong() shl 32) or (minOf(depth, 63).toLong() shl 26) or (bound.toLong() shl 24) or
                (bestMove + 1).toLong()
        }
        return best
    }

    /** The value once only loud moves are left to look at. */
    private fun settle(low: Int, beta: Int, ply: Int, depth: Int): Int {
        val still = if (board.side == 0) board.score() else -board.score()
        if (still >= beta || depth == 0) return still
        var alpha = maxOf(low, still)
        var best = still
        for (move in board.loudMoves()) {
            if (++nodes >= skill.nodes) stopped = true
            if (stopped) return 0
            val side = board.side
            board.play(move)
            val score = if (board.over) sooner(if (side == 0) board.score() else -board.score(), ply + 1)
            else if (board.side == side) settle(alpha, beta, ply + 1, depth - 1)
            else -settle(-beta, -alpha, ply + 1, depth - 1)
            board.undo()
            if (stopped) return 0
            if (score > best) best = score
            if (score > alpha) alpha = score
            if (alpha >= beta) break
        }
        return best
    }

    private companion object {
        const val SLOTS = 1 shl 16
        const val LOUD_DEPTH = 12
        const val EXACT = 0
        const val AT_LEAST = 1
        const val AT_MOST = 2
    }
}
