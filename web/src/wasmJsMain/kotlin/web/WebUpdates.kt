@file:OptIn(ExperimentalWasmJsInterop::class)

package web

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import io.github.nathanbland.passandplay.updates.UpdateStage
import io.github.nathanbland.passandplay.updates.Updates
import kotlinx.browser.document
import kotlinx.browser.window

/**
 * Moves an open page to a new version by reloading it while nobody is looking, or when they come
 * back to it. [isBusy] says whether that would interrupt something, and [openGame] which game to
 * come back to.
 */
class WebUpdates(
    private val now: () -> Long,
    private val isBusy: () -> Boolean,
    private val openGame: () -> String?,
) : Updates {
    private val store = BrowserStore("updates")
    private var script = ""
    private var checkedAt = now()
    private var hiddenAt: Long? = null

    override val version = pageVersion()
    override var newest by mutableStateOf<String?>(null)
        private set
    override var stage by mutableStateOf(UpdateStage.UNKNOWN)
        private set

    private var automaticState by mutableStateOf(store["automatic"] != "no")
    override var automatic: Boolean
        get() = automaticState
        set(value) {
            automaticState = value
            store["automatic"] = if (value) "yes" else "no"
        }

    /** Call once. */
    fun start() {
        window.setInterval({ if (automatic) checkAgain(HOUR_MILLIS); null }, MINUTE_MILLIS)
        document.addEventListener("visibilitychange") { if (isHidden()) onHidden() else onShown() }
    }

    private fun onHidden() {
        hiddenAt = now()
        window.setTimeout({ if (isHidden()) reloadUnseen(); null }, AWAY_MILLIS)
    }

    private fun onShown() {
        val away = now() - (hiddenAt ?: return)
        hiddenAt = null
        // Phones stop a page's timers while it is hidden, so this may be the first chance.
        if (away >= AWAY_MILLIS) reloadUnseen()
        if (automatic) checkAgain(BACK_MILLIS)
    }

    private fun checkAgain(after: Int) {
        if (stage != UpdateStage.READY && now() - checkedAt >= after) check()
    }

    override fun check() {
        if (stage == UpdateStage.CHECKING) return
        stage = UpdateStage.CHECKING
        checkedAt = now()
        findUpdate(
            { found, version ->
                script = found
                newest = version.ifEmpty { null }.takeIf { it != this.version }
                stage = if (found.isEmpty()) UpdateStage.CURRENT else UpdateStage.READY
                if (hiddenAt?.let { now() - it >= AWAY_MILLIS } == true) reloadUnseen()
            },
            { stage = UpdateStage.FAILED },
        )
    }

    private fun reloadUnseen() {
        // Only once for each version, in case a cache keeps answering with the old page.
        if (!automatic || stage != UpdateStage.READY || isBusy() || session(TRIED) == script) return
        install()
    }

    override fun install() {
        stage = UpdateStage.INSTALLING
        setSession(TRIED, script)
        setSession(OPEN, openGame().orEmpty())
        reload {
            setSession(TRIED, "")
            setSession(OPEN, "")
            stage = UpdateStage.FAILED
        }
    }

    companion object {
        private const val TRIED = "updates/tried"
        private const val OPEN = "updates/open"
        private const val MINUTE_MILLIS = 60_000
        private const val HOUR_MILLIS = 60 * MINUTE_MILLIS
        private const val BACK_MILLIS = 10 * MINUTE_MILLIS
        private const val AWAY_MILLIS = 30_000

        /** The game that was open before an update reloaded the page, only told once. */
        fun reopen(): String? = session(OPEN).ifEmpty { null }.also { setSession(OPEN, "") }
    }
}

private fun isHidden(): Boolean = js("document.hidden")

// Kept for this tab only. Private windows may refuse, which only loses the place.
private fun session(key: String): String = js("{ try { return sessionStorage.getItem(key) ?? '' } catch { return '' } }")
private fun setSession(key: String, value: String): Unit = js("{ try { sessionStorage.setItem(key, value) } catch {} }")
