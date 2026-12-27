package io.github.nathanbland.passandplay.computer

import io.github.nathanbland.passandplay.Position
import kotlinx.coroutines.delay
import kotlin.random.Random
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.TimeSource

/** How well the computer plays. The names are used for saved matches, so never change them. */
enum class Level { EASY, MEDIUM, HARD }

/** Plays one game. */
fun interface Computer<S : Position<S>> {
    /** A legal move for whoever's turn it is. The game must not be over. */
    suspend fun move(state: S, level: Level, thinking: Thinking): Int
}

/** One move's worth of luck and time. */
class Thinking(val random: Random = Random.Default, private val limit: Duration = LIMIT) {
    private val started = TimeSource.Monotonic.markNow()
    private var rested = started

    /** Whether a move is due, however little has been worked out. Only slow devices get this far. */
    val outOfTime: Boolean get() = started.elapsedNow() > limit

    /**
     * Call this often from long searches. It stops them when the game is closed, and in a browser,
     * where everything shares one thread, it lets the page respond.
     */
    suspend fun rest() {
        if (rested.elapsedNow() < 20.milliseconds) return
        delay(1.milliseconds)
        rested = TimeSource.Monotonic.markNow()
    }

    private companion object {
        val LIMIT = 1500.milliseconds
    }
}
