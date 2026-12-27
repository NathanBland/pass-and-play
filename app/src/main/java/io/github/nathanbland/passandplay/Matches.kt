package io.github.nathanbland.passandplay

import androidx.compose.runtime.Stable
import androidx.compose.runtime.mutableStateMapOf
import io.github.nathanbland.passandplay.computer.Level

/**
 * The matches played on this device: for every game, one between two people and one against the
 * computer at each level, all kept apart. [store] opens the storage with a given name.
 */
@Stable
class Matches(private val games: List<GameInfo<*>>, private val store: (String) -> MatchStore, private val now: () -> Long) {
    private val opponents = store(OPPONENTS)
    private val levels = mutableStateMapOf<String, Level?>()
    private val opened = mutableMapOf<Pair<String, Level?>, Match<*>>()

    init {
        for (game in games) levels[game.id] = Level.entries.find { it.name == opponents[game.id] }
    }

    /** The match last chosen for each game, which is the one between two people to begin with. */
    val current: List<Match<*>> get() = games.map(::at)

    /** Switches [match]'s game to another opponent, or to two people if [level] is null. */
    fun choose(match: Match<*>, level: Level?): Match<*> {
        opponents[match.info.id] = level?.name.orEmpty()
        levels[match.info.id] = level
        return at(match.info)
    }

    private fun at(info: GameInfo<*>): Match<*> {
        val level = levels[info.id]
        return opened.getOrPut(info.id to level) {
            info.match(store(if (level == null) SHARED else "${SHARED}_${level.name.lowercase()}"), level, now)
        }
    }

    companion object {
        const val SHARED = "matches"
        const val OPPONENTS = "opponents"
    }
}
