package io.github.nathanbland.passandplay.updates

import androidx.compose.runtime.Stable

/** Finds and installs new versions of the app. */
@Stable
interface Updates {
    val version: String
    /** The newest version found, or null if it is this one or has no number. */
    val newest: String?
    val stage: UpdateStage
    /** Whether to look for, download and install new versions without being asked. */
    var automatic: Boolean

    fun check()

    /** Moves to the newest version now, downloading it first if needed. */
    fun install()
}

enum class UpdateStage {
    UNKNOWN,
    CHECKING,
    CURRENT,
    /** There is a new version that hasn't been downloaded. */
    AVAILABLE,
    DOWNLOADING,
    READY,
    INSTALLING,
    FAILED,
    /** The new version is signed with another key, so it can't replace this one. */
    REFUSED,
}

/** Whether version [this], such as "2.10", comes after [other]. */
fun String.isNewerThan(other: String): Boolean {
    val mine = numbers()
    val others = other.numbers()
    for (i in 0 until maxOf(mine.size, others.size)) {
        val difference = mine.getOrElse(i) { 0 } - others.getOrElse(i) { 0 }
        if (difference != 0) return difference > 0
    }
    return false
}

private fun String.numbers() = removePrefix("v").split('.').map { it.toIntOrNull() ?: 0 }
