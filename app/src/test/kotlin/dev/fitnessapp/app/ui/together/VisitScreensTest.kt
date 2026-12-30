package dev.fitnessapp.app.ui.together

import android.app.Application
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.github.takahirom.roborazzi.captureRoboImage
import dev.fitnessapp.app.ui.theme.Fit
import dev.fitnessapp.app.ui.theme.FitnessTheme
import dev.fitnessapp.app.uidet.UiVisit
import dev.fitnessapp.app.uidet.VisitAct
import dev.fitnessapp.app.uidet.VisitPart
import io.kotest.matchers.shouldBe
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The page of a visit in the states of [VisitCases] (UX 28.3, 28.4), the fullest ones at large text. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w393dp-h852dp-hdpi", application = Application::class)
class VisitScreensTest {
    @get:Rule
    val compose = createComposeRule()

    private fun ui(id: String, open: VisitPart? = null, otherTime: Boolean = false, message: String? = null): VisitUi {
        val f = VisitCases.case(id).facts
        val people = listOf(VisitCases.SANNE to "Sanne", VisitCases.TIM to "Tim van den Berg")
        return VisitUi(UiVisit.page(f), "Sanne", open?.let { UiVisit.choices(f, it, people, VisitCases.SANNE, otherTime) }, message = message)
    }

    private fun show(ui: VisitUi, scale: Float = 1f, on: VisitActions = VisitActions()) = compose.setContent {
        val d = LocalDensity.current
        CompositionLocalProvider(LocalDensity provides Density(d.density, scale)) {
            FitnessTheme { Surface(Modifier.fillMaxSize(), color = Fit.Ground) { VisitScreen(ui, on) } }
        }
    }

    private fun shot(name: String, ui: VisitUi, scale: Float = 1f) {
        compose.mainClock.autoAdvance = false
        show(ui, scale)
        compose.mainClock.advanceTimeBy(600)
        compose.onRoot().captureRoboImage("src/test/screenshots/visit_$name.png")
    }

    private fun shot(id: String, scale: Float = 1f) = shot(id + if (scale > LARGEST) "_largest" else if (scale > 1f) "_large" else "", ui(id), scale)

    @Test fun noFriend() = shot("no_friend")
    @Test fun make() = shot("make")
    @Test fun makeDay() = shot("make_day", ui("make", VisitPart.DAY))
    @Test fun makeTime() = shot("make_time", ui("make", VisitPart.TIME))
    @Test fun makeOtherTime() = shot("make_other_time", ui("make", VisitPart.TIME, otherTime = true))
    @Test fun makeLength() = shot("make_length", ui("make_challenge", VisitPart.LENGTH))
    @Test fun makeWish() = shot("make_wish", ui("make_challenge", VisitPart.WISH))
    @Test fun makeFriend() = shot("make_friend", ui("make", VisitPart.FRIEND))
    @Test fun makeDayLarge() = shot("make_day_large", ui("make_challenge_other", VisitPart.DAY), 1.3f)
    @Test fun makeChallengeOther() = shot("make_challenge_other")
    @Test fun makeChallengeOtherLargest() = shot("make_challenge_other", 2f)
    @Test fun makeOffline() = shot("make_offline", ui("make", message = "No connection. Check your internet and try again."))
    @Test fun waiting() = shot("wait")
    @Test fun waitingForAChange() = shot("wait_change")
    @Test fun answer() = shot("answer")
    @Test fun answerLonger() = shot("answer_challenge_longer")
    @Test fun answerLongerLarge() = shot("answer_challenge_longer", 1.3f)
    @Test fun answerTest() = shot("answer_test")
    @Test fun changedLength() = shot("changed_length")
    @Test fun changedAllLarge() = shot("changed_all", 1.3f)
    @Test fun changedAllLargest() = shot("changed_all", 2f)
    @Test fun changedAgreed() = shot("changed_agreed")
    @Test fun editAgreed() = shot("edit_agreed")
    @Test fun agreedWaiting() = shot("agreed_waiting")
    @Test fun agreedNoPlanLarge() = shot("agreed_no_plan", 1.3f)
    @Test fun agreedChallengeSwitched() = shot("agreed_challenge_switched")
    @Test fun dayPlanned() = shot("day_planned")
    @Test fun dayPlannedLarge() = shot("day_planned", 1.3f)
    @Test fun dayWithoutAPlan() = shot("day_no_plan")
    @Test fun dayElsewhereLarge() = shot("day_elsewhere", 1.3f)
    @Test fun dayRunning() = shot("day_running")
    @Test @Config(qualifiers = TALL) fun agreedPlanned() = shot("agreed_planned")
    @Test @Config(qualifiers = TALL) fun agreedChallenge() = shot("agreed_challenge")
    @Test @Config(qualifiers = TALL) fun agreedChallengeLarge() = shot("agreed_challenge", 1.3f)
    @Test @Config(qualifiers = TALLEST) fun agreedChallengeLargest() = shot("agreed_challenge", 2f)
    @Test @Config(qualifiers = TALL) fun agreedChallengeOther() = shot("agreed_challenge_other")
    @Test fun cancelledByFriend() = shot("cancelled_by_friend")

    @Test
    fun theWordsAreButtonsAndTheSentenceIsReadAsOne() {
        val tapped = mutableListOf<VisitPart>()
        show(ui("make_challenge"), on = VisitActions(onTap = { tapped += it }))
        compose.onNodeWithContentDescription("Train with Sanne tomorrow at 19:45 for 90 min.").assertIsDisplayed()
        listOf("Friend: Sanne", "Day: tomorrow", "Start: 19:45", "Length: 90 min", "What you would like: legs", "Challenge session: stays").forEach {
            compose.onNodeWithContentDescription(it).assertHeightIsAtLeast(48.dp).performClick()
        }
        tapped shouldBe listOf(VisitPart.FRIEND, VisitPart.DAY, VisitPart.TIME, VisitPart.LENGTH, VisitPart.WISH, VisitPart.CHALLENGE)
        // Every word once: nothing of the sentence is read a second time.
        compose.onAllNodesWithText("Train").assertCountEquals(0)
    }

    @Test
    fun cancellingAnAgreedVisitAsksOnce() {
        val acts = mutableListOf<VisitAct>()
        show(ui("agreed_planned"), on = VisitActions(onAct = { acts += it }))
        compose.onNodeWithText("Cancel the visit").performClick()
        compose.onNodeWithText("Keep it").performClick()
        acts shouldBe emptyList()
        compose.onNodeWithText("Cancel the visit").performClick()
        compose.onAllNodesWithText("Cancel the visit")[1].performClick()
        acts shouldBe listOf(VisitAct.CANCEL)
    }

    @Test
    fun theSwitchOfAnAgreedVisitIsOneTap() {
        val chosen = mutableListOf<Boolean>()
        show(ui("agreed_challenge"), on = VisitActions(onChoose = { chosen += it }))
        compose.onNodeWithText("Another session").performClick()
        chosen shouldBe listOf(true)
    }

    @Test
    fun theMarkOfEveryExerciseIsRead() {
        show(ui("agreed_planned"))
        compose.onAllNodesWithContentDescription("Same exercise as Sanne", useUnmergedTree = true).assertCountEquals(3)
        listOf("Close to Sanne", "Same equipment as Sanne", "Without Sanne").forEach { compose.onAllNodesWithContentDescription(it, useUnmergedTree = true).assertCountEquals(1) }
    }

    private companion object {
        const val LARGEST = 1.9f

        /** High enough for a whole plan. */
        const val TALL = "w393dp-h1250dp-hdpi"
        const val TALLEST = "w393dp-h2600dp-hdpi"
    }
}
