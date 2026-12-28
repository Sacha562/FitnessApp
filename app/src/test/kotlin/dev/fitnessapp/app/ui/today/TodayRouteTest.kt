package dev.fitnessapp.app.ui.today

import android.app.Application
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isEnabled
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.printToString
import androidx.test.core.app.ApplicationProvider
import com.russhwolf.settings.SettingsInitializer
import dev.fitnessapp.algo.challenge.enrollment.ImportBlock
import dev.fitnessapp.algo.challenge.fitexpr.Value
import dev.fitnessapp.algo.challenge.fitexpr.Values
import dev.fitnessapp.app.AppContainer
import dev.fitnessapp.app.planning.PlanningFacts
import dev.fitnessapp.app.planning.TrainingWindows
import dev.fitnessapp.app.platform.AppClock
import dev.fitnessapp.app.ui.equipment.BasicFitSetup
import dev.fitnessapp.app.ui.theme.Fit
import dev.fitnessapp.app.ui.theme.FitnessTheme
import dev.fitnessapp.app.uidet.SessionNames
import dev.fitnessapp.data.repo.Setting
import io.kotest.matchers.shouldBe
import kotlinx.coroutines.runBlocking
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.ExternalResource
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDateTime
import java.util.TreeMap

/**
 * Today end to end on a real container (Room, planner, session builder; UX 9, D166): from the card or the user's own mix
 * to a started session with exactly the exercises that were shown.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w393dp-h852dp-hdpi", application = Application::class)
class TodayRouteTest {
    /** Outside the screen's rule: the database closes after the screen and its work are gone. */
    @get:Rule(order = 0)
    val closing = object : ExternalResource() {
        override fun after() {
            c.db.close()
            AppClock.nowMs = appClock
        }
    }

    @get:Rule(order = 1)
    val compose = createComposeRule()

    private lateinit var c: AppContainer
    private var opened: String? = null
    private val appClock = AppClock.nowMs

    /** Tuesday 1 December 2026, 10:00: with the enrollment below, the day before session C. */
    private val now = LocalDateTime.of(2026, 12, 1, 10, 0).atZone(PlanningFacts.ZONE).toInstant().toEpochMilli()

    @Before
    fun setUp() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        // androidx.startup does this in the app; the auth client Today reads the sync state through needs it. No account, so no network.
        SettingsInitializer().create(app)
        c = AppContainer(app) { now }
        c.account.startLocal()
        runBlocking {
            BasicFitSetup.apply(c.equipment, ownBelt = true)
            c.goals.applyPreset(c.goalPresets, "balanced")
            c.bodyweight.logWeighIn(70.7)
            // Two training days keep the planner's search, and so the test, short.
            c.profiles.set(Setting.AVAILABILITY, TrainingWindows.json(mapOf("tue" to ("09:00" to "16:00"), "fri" to ("09:00" to "16:00"))))
        }
    }

    private fun open() = compose.setContent {
        FitnessTheme { Surface(Modifier.fillMaxSize(), color = Fit.Ground) { TodayRoute(c, Modifier, onOpenSession = { id, _ -> opened = id }, onOpenSync = {}) } }
    }

    private fun shows(text: String, substring: Boolean = false) = compose.onAllNodesWithText(text, substring = substring).fetchSemanticsNodes().isNotEmpty()

    private fun await(what: String, condition: () -> Boolean) = try {
        compose.waitUntil(20_000) { condition() }
    } catch (e: Throwable) {
        throw AssertionError("waited for $what; on screen:\n" + compose.onAllNodes(isRoot()).printToString(maxDepth = 40), e)
    }

    /** Through the click action, not a touch: a sheet that still slides in would move away under it. */
    private fun press(what: SemanticsMatcher) {
        compose.onNode(what and hasClickAction()).performSemanticsAction(SemanticsActions.OnClick)
    }

    /** The exercises the card names, unfolded first when it only gives their number. */
    private fun shownExercises(): Set<String> {
        val catalog = c.catalog.doc.exercises.map { it.nameEn }.toSet()
        fun names() = compose.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsProperties.Text)).fetchSemanticsNodes()
            .flatMap { n -> n.config[SemanticsProperties.Text].map { it.text } }.filter { it in catalog }.toSet()
        val count = hasText("exercises", substring = true) and hasClickAction()
        await("the session's exercises") { names().isNotEmpty() || compose.onAllNodes(count).fetchSemanticsNodes().isNotEmpty() }
        if (names().isEmpty()) press(count)
        await("the exercise names") { names().isNotEmpty() }
        return names()
    }

    /** The names of the started session's exercises. */
    private fun started(): List<String> = runBlocking { c.sessionRepository.exercises(opened!!).map { c.catalog.byId(it.exercise_id)!!.nameEn } }

    private fun enroll() = runBlocking {
        c.challenges.ensureBundled()
        val row = c.db.challengeDefinitions().all().filter { it.slug == "oap" }.maxBy { dev.fitnessapp.algo.core.registry.SemVer.parse(it.version) }
        val onboard = TreeMap<String, Value>(
            mapOf(
                "bw" to Values.mass("70.7"), "wpu3rmAdded" to Values.mass("32.5"), "bwMaxReps" to Values.int(18), "anchorLoad" to Values.mass("20"),
                "pinA" to Values.pin("40"), "pinC" to Values.pin("50"), "pinHold90" to Values.pin("35"),
            ),
        )
        c.challenges.create(
            row.id, sortedMapOf(), onboard, ImportBlock(blockWeek = 2, mode = "normal", weekOrdinal = 7),
            c.challenges.definition(row.id).doc.proposals.associate { it.id to "approved" },
        )
    }

    /** The card's button and the questions before a session (UX 16.3), skipped. */
    private fun start(button: SemanticsMatcher) {
        press(button)
        await("the questions") { shows("Skip questions") }
        press(hasText("Skip questions"))
        await("the session") { opened != null }
    }

    /** Change, Custom, the four families' tiles and "Use ..."; returns the mix's name inside a sentence. */
    private fun pickOwn(vararg families: String): String {
        val name = SessionNames.inline(SessionNames.mix(families.map { it.uppercase() }.toSet()))
        await("the card") { shows("Change") }
        press(hasText("Change"))
        await("the Change sheet") { shows("Custom") }
        press(hasText("Custom"))
        await("the Custom session sheet") { shows("Custom session") }
        families.forEach { press(hasText(it)) }
        await("the built mix") { shows("Use $name") && compose.onAllNodes(hasText("Use $name") and isEnabled()).fetchSemanticsNodes().isNotEmpty() }
        press(hasText("Use $name"))
        await("the mix on the card") { shows("Start $name") && !shows("Custom session") }
        return name
    }

    @Test
    fun `the suggested session starts from the card with the exercises it shows`() {
        open()
        val shown = shownExercises()
        start(hasText("Start ", substring = true))
        started().toSet() shouldBe shown
    }

    @Test
    fun `an own mix of legs, pull and core starts with the exercises that were shown`() {
        open()
        val name = pickOwn("Legs", "Pull", "Core")
        val shown = shownExercises()
        start(hasText("Start $name"))
        started().toSet() shouldBe shown
        runBlocking { c.db.sessions().get(opened!!)!! }.families shouldBe listOf("legs", "pull", "core")
        runBlocking { c.sessionRepository.eventsOfTypes(listOf("today_action")) }.count { "start_custom" in it.payload } shouldBe 1
    }

    @Test
    fun `pull on the day before a challenge session warns and still starts`() {
        enroll()
        open()
        val name = pickOwn("Pull")
        await("the warning") { shows("Pull today can weaken session C tomorrow.") }
        val shown = shownExercises()
        start(hasText("Start $name"))
        started().toSet() shouldBe shown
        runBlocking { c.db.sessions().get(opened!!)!! }.families shouldBe listOf("pull")
    }

    /** The card's button, the elbow answer [score] with its kind of pain when there is one, and the sheet's own Start. */
    private fun answerElbow(button: SemanticsMatcher, score: String, kind: String? = null) {
        press(button)
        await("the elbow question") { shows(score) }
        press(hasText(score))
        if (kind != null) {
            await("the kinds of pain") { shows(kind) }
            press(hasText(kind))
        }
        press(hasText("Start"))
    }

    @Test
    fun `elbow pain reported before an own pull session changes the session before it starts`() {
        enroll()
        open()
        val name = pickOwn("Pull")
        val before = shownExercises()
        answerElbow(hasText("Start $name"), "3 Pain", "Ache on the inner elbow afterwards")

        // The protocol starts and nothing opens: Today says so and shows the session that is left (C33, UX 9.8).
        await("the protocol's warning") { opened != null || shows("Elbow protocol: only light two-arm pulls.") }
        opened shouldBe null
        await("the protocol's message") { shows("Elbow protocol", substring = true) }
        await("the lighter session") { shownExercises() != before }
        val shown = shownExercises()

        start(hasText("Start $name"))
        started().toSet() shouldBe shown
        val rows = runBlocking { c.sessionRepository.exercises(opened!!) }
        val grip = rows.filter { c.catalogModel.exercise(c.catalog.byId(it.exercise_id)!!.slug)!!.gripDemand >= 2 }
        grip.map { c.catalog.byId(it.exercise_id)!!.slug } shouldBe emptyList()
    }

    @Test
    fun `an elbow answer that changes nothing starts the session at once`() {
        enroll()
        open()
        val name = pickOwn("Pull")
        val shown = shownExercises()
        answerElbow(hasText("Start $name"), "0 None")
        await("the session") { opened != null }
        started().toSet() shouldBe shown
    }
}
