package io.github.nathanbland.passandplay.updates

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.nathanbland.passandplay.HomeScreen
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class UpdatesUiTest {
    @get:Rule val rule = createComposeRule()

    private class FakeUpdates : Updates {
        override val version = "1.2"
        override var newest by mutableStateOf<String?>(null)
        override var stage by mutableStateOf(UpdateStage.UNKNOWN)
        override var automatic by mutableStateOf(true)
        var checks = 0
        var installs = 0
        override fun check() { checks++ }
        override fun install() { installs++ }
    }

    private val updates = FakeUpdates()

    @Test fun cardOnlyShowsForANewVersion() {
        rule.setContent { HomeScreen(emptyList(), {}, updates = updates) }
        for (stage in UpdateStage.entries - UpdateStage.AVAILABLE - UpdateStage.READY) {
            updates.stage = stage
            rule.onNodeWithTag("update").assertDoesNotExist()
        }
        updates.newest = "1.3"
        updates.stage = UpdateStage.READY
        rule.onNodeWithText("Version 1.3 is ready").assertIsDisplayed()
        rule.onNodeWithTag("update").performClick()
        assertEquals(1, updates.installs)
    }

    @Test fun dialogChecksInstallsAndTurnsOff() {
        rule.setContent { HomeScreen(emptyList(), {}, updates = updates) }
        rule.onNodeWithText("Version 1.2").performClick()
        rule.onNodeWithText("Check now").performClick()
        assertEquals(1, updates.checks)
        updates.stage = UpdateStage.CHECKING
        rule.onNodeWithText("Check now").assertIsNotEnabled()
        updates.stage = UpdateStage.CURRENT
        rule.onNodeWithText("This is the newest version.").assertIsDisplayed()
        updates.newest = "1.3"
        updates.stage = UpdateStage.AVAILABLE
        rule.onNodeWithText("Update now").performClick()
        assertEquals(1, updates.installs)
        rule.onNodeWithTag("update-automatic").assertIsOn().performClick().assertIsOff()
        assertEquals(false, updates.automatic)
    }

    @Test fun readsGitHubsReleases() {
        fun answer(digest: String) = """{"tag_name": "v1.3", "assets": [
            {"name": "notes.txt", "size": 5, "digest": "sha256:00", "browser_download_url": "https://example.com/notes.txt"},
            {"name": "app.apk", "size": 12, $digest "browser_download_url": "https://example.com/app.apk"}]}"""
        val release = Release("1.3", "https://example.com/app.apk", 12, "ab12")
        assertEquals(release, Release.fromGitHub(answer(""""digest": "sha256:ab12",""")))
        assertEquals(release, Release.fromJson(release.toJson()))
        // Without a checksum there is no telling whether the download is right.
        assertNull(Release.fromGitHub(answer("")))
        assertNull(Release.fromGitHub(answer(""""digest": null,""")))
        assertNull(Release.fromGitHub("""{"tag_name": "v1.3", "assets": []}"""))
        assertNull(Release.fromGitHub("Not found"))
    }
}
