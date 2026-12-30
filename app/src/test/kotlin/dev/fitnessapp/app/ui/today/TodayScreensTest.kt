package dev.fitnessapp.app.ui.today

import android.app.Application
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.FitnessCenter
import androidx.compose.material.icons.rounded.Group
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.github.takahirom.roborazzi.captureRoboImage
import dev.fitnessapp.app.ui.common.FitNavBar
import dev.fitnessapp.app.ui.common.NavItem
import dev.fitnessapp.app.ui.theme.Fit
import dev.fitnessapp.app.ui.theme.FitnessTheme
import dev.fitnessapp.app.uidet.BuiltFacts
import dev.fitnessapp.app.uidet.OwnFacts
import dev.fitnessapp.app.uidet.TodayVisit
import dev.fitnessapp.app.uidet.UiToday
import dev.fitnessapp.app.uidet.UiTrim
import io.kotest.matchers.shouldBe
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Today in every situation of the redesign (UX 9, D166) at normal text, the fullest ones at large text, and both sheets.
 * It runs on a plain [Application]: the app's own one loads every challenge definition per test, about 65 MB each that stay in memory.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w393dp-h852dp-hdpi", application = Application::class)
class TodayScreensTest {
    @get:Rule
    val compose = createComposeRule()

    /** The loader never settles, so the clock is stepped by hand unless a test acts on the screen ([auto]). */
    private fun show(large: Boolean = false, auto: Boolean = false, content: @Composable () -> Unit) {
        compose.mainClock.autoAdvance = auto
        compose.setContent {
            val d = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(d.density, if (large) 1.3f else 1f)) {
                FitnessTheme { Surface(Modifier.fillMaxSize(), color = Fit.Ground) { content() } }
            }
        }
        compose.mainClock.advanceTimeBy(600)
    }

    @Composable
    private fun Phone(v: TodayView, a: TodayActions = TodayActions()) = Column(Modifier.fillMaxSize().statusBarsPadding().padding(top = 28.dp)) {
        TodayContent(v, a, Modifier.weight(1f))
        FitNavBar(listOf(NavItem("Today", Icons.Rounded.FitnessCenter), NavItem("Plan", Icons.Rounded.CalendarMonth), NavItem("Settings", Icons.Rounded.Settings)), 0, {})
    }

    private fun shot(id: String, v: TodayView = TodayCases.case(id).view, large: Boolean = false) {
        show(large) { Phone(v) }
        v.hero.button?.let { compose.onAllNodesWithText(it)[0].assertIsDisplayed() }
        compose.onRoot().captureRoboImage("src/test/screenshots/today_$id${if (large) "_large" else ""}.png")
    }

    @Test fun challenge() = shot("challenge")
    @Test fun late() = shot("late")
    @Test fun deload() = shot("deload")
    @Test fun testDay() = shot("test")
    @Test fun gym() = shot("gym")
    @Test fun open() = shot("open")
    @Test fun close() = shot("close")
    @Test fun nochallenge() = shot("nochallenge")
    @Test fun paused() = shot("paused")
    @Test fun soft() = shot("soft")
    @Test fun hard() = shot("hard")
    @Test fun plannedSoft() = shot("planned-soft")
    @Test fun plannedHard() = shot("planned-hard")
    @Test fun live() = shot("live")
    @Test fun done() = shot("done")
    @Test fun doneHabit() = shot("done-habit")
    @Test fun new() = shot("new")
    @Test fun injury() = shot("injury")
    @Test fun everything() = shot("everything")
    @Test fun loading() = shot("loading")
    @Test fun error() = shot("error")
    /** Two friends wait: one asks, one cannot come. */
    @Test fun visits() = shot(
        "visits",
        TodayCases.case("open").view.copy(
            visits = listOf(
                NoticeUi("Sanne wants to train on Thursday at 18:00", Icons.Rounded.Group, "Answer", onAction = {}),
                NoticeUi("Tim can't make it on Friday at 19:45", Icons.Rounded.Group, "Open", onAction = {}),
            ),
        ),
    )
    /** The day of a visit (UX 28.5): with a plan for both, with a challenge session in it, and before there is a plan. */
    private fun visit(id: String, base: String, visit: TodayVisit, large: Boolean = false, own: OwnFacts? = null) {
        val c = TodayCases.case(base)
        shot(id, c.view.copy(hero = UiToday.hero(c.inputs.copy(visit = visit, own = own))), large)
    }

    @Test fun visitDay() = visit("visit", "gym", VisitDays.free)
    @Test fun visitDayLarge() = visit("visit", "gym", VisitDays.free, large = true)
    @Test fun visitDayChallenge() = visit("visit_challenge", "challenge", VisitDays.stays.copy(started = true))
    @Test fun visitDayChallengeLarge() = visit("visit_challenge", "challenge", VisitDays.stays.copy(started = true), large = true)
    @Test fun visitDayNoPlan() = visit("visit_no_plan", "gym", VisitDays.noPlan)
    @Test fun visitDayOwn() = visit("visit_own", "gym", VisitDays.free, own = OwnFacts("Legs", BuiltFacts(45, listOf("Leg press", "Leg curl", "Leg extension", "Calf raise"))))

    @Test
    fun changeVisit() {
        val c = TodayCases.case("gym")
        val i = c.inputs.copy(visit = VisitDays.free)
        show {
            ChangeContent(
                ChangeUi(suggestions = UiToday.suggestions(i), selected = "visit", notToday = UiToday.notToday(i.today!!.excluded, 2, i.now, i.zone), friend = "Sanne"), ChangeActions(),
            )
        }
        compose.onRoot().captureRoboImage("src/test/screenshots/today_change_visit.png")
    }

    @Test fun challengeLarge() = shot("challenge", large = true)
    @Test fun everythingLarge() = shot("everything", large = true)
    @Test fun plannedHardLarge() = shot("planned-hard", large = true)

    private val chips = UiTrim.chips(null, listOf(45, 60, 75), 180)
    private val mix = BuiltFacts(70, listOf("Leg press", "Lat pulldown", "Leg curl", "Seated row", "Pallof press", "Back extension"))

    /** The card after "Custom" with pull on the day before session C: a warning and a grey Start, never a lock. */
    @Test
    fun ownMixAgainstAdvice() {
        val c = TodayCases.case("open")
        val pick = setOf("LEGS", "PULL", "CORE")
        val i = c.inputs.copy(own = OwnFacts("Legs + pull + core", mix, UiToday.pickWarning(c.risk, pick)))
        shot("own_mix", c.view.copy(hero = UiToday.hero(i), habits = emptyList()))
    }

    private fun change(id: String, large: Boolean = false) {
        val c = TodayCases.case(id)
        val hero = c.view.hero
        show(large) {
            ChangeContent(
                ChangeUi(
                    hard = if (hero.hard) UiToday.hardBanner(c.inputs.today) else null, suggestions = UiToday.suggestions(c.inputs),
                    selected = UiToday.suggestions(c.inputs).firstOrNull()?.key.takeIf { hero.canChange },
                    notToday = UiToday.notToday(c.inputs.today!!.excluded, 2, c.inputs.now, c.inputs.zone), chips = chips, chip = chips[2], canPlan = hero.canChange,
                ),
                ChangeActions(),
            )
        }
        compose.onRoot().captureRoboImage("src/test/screenshots/today_change_$id${if (large) "_large" else ""}.png")
    }

    @Test fun changeSheet() = change("open")
    @Test fun changeSheetLarge() = change("open", large = true)
    @Test fun changeSheetHardRest() = change("hard")

    private fun custom(id: String, picked: Set<String>, built: BuiltFacts?, large: Boolean = false, name: String = id) {
        val c = TodayCases.case(id)
        show(large) {
            CustomContent(
                CustomUi(picked = picked, warnings = listOf("LEGS", "PUSH", "PULL", "CORE").mapNotNull { f -> UiToday.pickWarning(c.risk, f)?.let { f to it } }.toMap(), chips = chips, chip = chips[2], built = built),
                CustomActions(),
            )
        }
        compose.onRoot().captureRoboImage("src/test/screenshots/today_custom_$name${if (large) "_large" else ""}.png")
    }

    @Test fun customSheet() = custom("open", setOf("LEGS", "PULL", "CORE"), mix)
    @Test fun customSheetLarge() = custom("open", setOf("LEGS", "PULL", "CORE"), mix, large = true)
    @Test fun customSheetEmpty() = custom("open", emptySet(), null, name = "none")
    @Test fun customSheetInjury() = custom("injury", setOf("PULL"), BuiltFacts(30, listOf("Seated row", "Face pull", "Wrist extension")), name = "injury")

    @Test
    fun `every part can be ticked and the mix used, whatever the challenge says`() {
        val ticked = ArrayList<String>()
        var used = 0
        show {
            CustomContent(
                CustomUi(picked = setOf("PULL"), warnings = mapOf("PULL" to UiToday.pickWarning(TodayCases.case("injury").risk, "PULL")!!), chips = chips, built = mix),
                CustomActions(toggle = { ticked += it }, use = { used++ }),
            )
        }
        listOf("Legs", "Push", "Core").forEach { compose.onNodeWithText(it).assertHeightIsAtLeast(48.dp).performClick() }
        compose.onAllNodesWithText("Pull")[0].performClick()
        compose.onNodeWithText("Use pull").performScrollTo().performClick()
        ticked shouldBe listOf("LEGS", "PUSH", "CORE", "PULL")
        used shouldBe 1
    }

    @Test
    fun `the notices fold open and each opens its own screen`() {
        var opened = ""
        val v = TodayCases.case("everything").view
        show(auto = true) { Phone(v.copy(notices = v.notices.map { n -> n.copy(onAction = { opened = n.text }) })) }
        compose.onNodeWithText("3 things need attention").performClick()
        compose.onNodeWithText("Details").performClick()
        opened shouldBe "3 changes could not be uploaded"
        compose.onNodeWithText("Show less").assertIsDisplayed()
    }

    @Test
    fun `a busy day folds the exercise names behind their count`() {
        show(auto = true) { Phone(TodayCases.case("everything").view) }
        compose.onAllNodesWithText("Leg press").fetchSemanticsNodes().size shouldBe 0
        compose.onNodeWithText("6 exercises").performScrollTo().performClick()
        compose.onNodeWithText("Leg press").assertExists()
        compose.onNodeWithText("Hide").assertExists()
    }

    @Test
    fun `the text button of a hard rest day can be pressed`() {
        var pressed = 0
        show { Phone(TodayCases.case("hard").view, TodayActions(main = { pressed++ })) }
        compose.onNodeWithText("Log a session anyway").performClick()
        pressed shouldBe 1
    }
}
