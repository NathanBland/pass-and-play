package io.github.nathanbland.passandplay

import android.content.Context
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.waitUntilExactlyOneExists
import androidx.compose.ui.test.waitUntilDoesNotExist
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Plays against the computer in the real activity. */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
class ComputerUiTest {
    @get:Rule val rule = createEmptyComposeRule()
    private lateinit var activity: ActivityScenario<MainActivity>

    @Before fun launchClean() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        for (name in listOf("", "_easy", "_medium", "_hard").map { Matches.SHARED + it } + Matches.OPPONENTS) {
            context.getSharedPreferences(name, Context.MODE_PRIVATE).edit().clear().commit()
        }
        activity = ActivityScenario.launch(MainActivity::class.java)
    }

    @After fun close() = activity.close()

    private fun open(game: String) {
        rule.onNodeWithTag("home").performScrollToNode(hasTestTag("game-$game"))
        rule.onNodeWithTag("game-$game").performClick()
    }

    private fun choose(opponent: String) {
        rule.onNodeWithTag("opponent").performClick()
        rule.onNodeWithTag("opponent-$opponent").performClick()
        rule.waitForIdle()
    }

    private fun waitForYourTurn() =
        rule.waitUntilExactlyOneExists(hasText("Your turn"), timeoutMillis = 15_000)

    private fun drop(column: Int) {
        rule.onNodeWithTag("column-$column").performClick()
        rule.waitUntilDoesNotExist(hasText("Your turn"), timeoutMillis = 5_000)
    }

    @Test fun computerAnswersAtEveryLevel() {
        open("four")
        rule.onNodeWithText("Two players").assertIsDisplayed()
        for (level in listOf("EASY", "MEDIUM", "HARD")) {
            choose(level)
            rule.onNodeWithText("Red (you)").assertIsDisplayed()
            rule.onNodeWithText("Yellow (computer)").assertIsDisplayed()
            drop(3)
            waitForYourTurn()
            rule.onNodeWithTag("not-your-turn").assertDoesNotExist()
            // Undo takes back the computer's answer along with your own move.
            rule.onNodeWithContentDescription("Undo").performClick()
            rule.onNodeWithContentDescription("Undo").assertIsNotEnabled()
        }
    }

    @Test fun switchingOpponentsKeepsEveryGame() {
        open("four")
        rule.onNodeWithTag("column-0").performClick()
        rule.onNodeWithText("Yellow’s turn").assertIsDisplayed()
        choose("MEDIUM")
        drop(6)
        waitForYourTurn()
        activity.recreate()
        rule.onNodeWithTag("opponent").assertTextContains("Computer, medium")
        rule.onNodeWithTag("opponent").performClick()
        rule.onNodeWithTag("opponent-MEDIUM").assertIsSelected()
        rule.onNodeWithTag("opponent-PERSON").performClick()
        rule.onNodeWithText("Yellow’s turn").assertIsDisplayed()
    }

    /** A move of the computer's that is due is made even if the app was closed in between. */
    @Test fun computerCarriesOnAfterARestart() {
        open("four")
        choose("EASY")
        drop(3)
        activity.recreate()
        waitForYourTurn()
    }

    @Test fun everyGameCanBePlayedAgainstTheComputer() {
        for (game in GAMES) {
            open(game.id)
            choose("HARD")
            rule.onNodeWithText("Your turn").assertIsDisplayed()
            rule.onNodeWithTag("opponent").assertTextContains("Computer, hard")
            rule.onNodeWithContentDescription("Back to all games").performClick()
            rule.onNodeWithTag("home").assertIsDisplayed()
        }
    }
}
