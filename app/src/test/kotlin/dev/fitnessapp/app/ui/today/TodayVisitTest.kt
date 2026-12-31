package dev.fitnessapp.app.ui.today

import android.app.Application
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isEnabled
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.printToString
import dev.fitnessapp.app.enrollInOap
import dev.fitnessapp.app.together.TogetherPhone
import dev.fitnessapp.app.together.TogetherPhone.Companion.TIM
import dev.fitnessapp.app.together.VisitDays
import dev.fitnessapp.app.together.jointPlan
import dev.fitnessapp.app.ui.theme.Fit
import dev.fitnessapp.app.ui.theme.FitnessTheme
import dev.fitnessapp.data.together.FakeVisitServer
import dev.fitnessapp.data.together.OwnPart
import dev.fitnessapp.data.together.StepKind
import dev.fitnessapp.data.together.Visit
import dev.fitnessapp.data.together.VisitStep
import io.kotest.matchers.shouldBe
import java.time.LocalDate
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Today with visits (UX 28.5), on a real container with a server and a calendar in memory. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w393dp-h852dp-hdpi", application = Application::class)
class TodayVisitTest {
    @get:Rule(order = 0)
    val phone = TogetherPhone()

    @get:Rule(order = 1)
    val compose = createComposeRule()
    private val c get() = phone.c
    private var opened: String? = null
    private var invited: LocalDate? = null
    private var session: String? = null

    /** What the page of a visit asks for with its own Start. */
    private var startVisit by mutableStateOf<String?>(null)

    private fun open() = compose.setContent {
        FitnessTheme {
            Surface(Modifier.fillMaxSize(), color = Fit.Ground) {
                TodayRoute(
                    c, Modifier, onOpenSession = { id, _ -> session = id }, onOpenSync = {}, onInvite = { invited = it }, onOpenVisit = { opened = it },
                    startVisit = startVisit, onStartUsed = { startVisit = null },
                )
            }
        }
    }

    private fun shows(text: String) = compose.onAllNodesWithText(text, substring = true).fetchSemanticsNodes().isNotEmpty()

    /** Reads through the main thread, so that what the screen started there goes on. */
    private fun await(what: String, condition: () -> Boolean = { shows(what) }) = try {
        compose.waitUntil(20_000) {
            compose.waitForIdle()
            condition()
        }
    } catch (e: Throwable) {
        throw AssertionError("waited for $what; on screen:\n" + compose.onAllNodes(isRoot()).printToString(maxDepth = 40), e)
    }

    private fun press(what: SemanticsMatcher) {
        val button = what and hasClickAction() and isEnabled()
        await(button.description) { compose.onAllNodes(button).fetchSemanticsNodes().isNotEmpty() }
        // The last one is the one of a dialog on top.
        val nodes = compose.onAllNodes(button)
        nodes[nodes.fetchSemanticsNodes().lastIndex].performSemanticsAction(SemanticsActions.OnClick)
    }

    private fun <T> beside(block: suspend () -> T): T {
        val work = CoroutineScope(Dispatchers.Default).async { block() }
        await("the work beside the screen") { work.isCompleted }
        return runBlocking { work.await() }
    }

    /** The questions before a session, skipped; then it is open. */
    private fun skipQuestions() {
        press(hasText("Skip questions"))
        await("the session") { session != null }
    }

    /** Slug and planned sets of what is in the session that opened, in order. */
    private fun exercises() = runBlocking { c.sessionRepository.exercises(session!!).sortedBy { it.position }.map { c.catalog.byId(it.exercise_id)!!.slug to it.planned_sets } }

    private fun visit(id: String): Visit = runBlocking { phone.visit(id) }

    private fun planned(id: String) = visit(id).let { v -> v.lanes(v.jointPlan()!!).first.steps.map { it.slug to it.sets } }

    @Test
    fun `an invite waits on Today, and With a friend starts one`() {
        val id = FakeVisitServer.uuid()
        open()
        await("Change")
        beside {
            phone.friend(StepKind.INVITE, id, time = phone.time("2026-12-03T18:00"), invites = c.writeContext.userId())
            c.visitSync.refresh()
        }
        await("Sanne wants to train on Thursday at 18:00")
        press(hasText("Answer"))
        opened shouldBe id

        beside {
            phone.friend(StepKind.CLOSE, id)
            c.visitSync.refresh()
        }
        await("Sanne can't make it on Thursday at 18:00")
        press(hasText("Change"))
        press(hasText("With a friend"))
        invited shouldBe LocalDate.parse("2026-12-01")
    }

    @Test
    fun `the plan for two starts from the card, long before its time only after a question`() {
        val id = runBlocking { phone.agreed(phone.time("2026-12-01T12:00")) }
        open()
        press(hasText("Start with Sanne"))
        await("Start now?")
        shows("You agreed on 12:00.") shouldBe true
        press(hasText("Wait"))
        await("the card") { !shows("Start now?") }
        session shouldBe null

        // Close to the time nothing is asked.
        phone.now = phone.ms("2026-12-01T11:30")
        press(hasText("Start with Sanne"))
        skipQuestions()
        shows("Start now?") shouldBe false
        exercises() shouldBe planned(id)
        visit(id).own.session shouldBe session
    }

    @Test
    fun `a visit that changed a moment ago does not start`() {
        val id = runBlocking { phone.agreed(phone.time("2026-12-01T10:30")) }
        open()
        await("Start with Sanne")
        // Sanne cancels, and this phone has not heard of it.
        beside { phone.friend(StepKind.CLOSE, id) }
        press(hasText("Start with Sanne"))
        await("The visit has just changed.")
        await("the card without the visit") { !shows("Start with Sanne") }
        shows("Skip questions") shouldBe false
        session shouldBe null
    }

    @Test
    fun `without a plan the user starts a session of their own, and it is still the visit's`() {
        // Sanne's phone never sent what the plan needs.
        val id = runBlocking {
            phone.invite(phone.time("2026-12-01T10:30")).also {
                phone.friend(StepKind.ACCEPT, it, terms = 1)
                c.visitSync.refresh()
            }
        }
        open()
        await("The plan follows as soon as the phone of Sanne is online.")
        press(hasText("Start", substring = true))
        skipQuestions()
        exercises().isEmpty() shouldBe false
        visit(id).own.session shouldBe session
    }

    @Test
    fun `Start on the page of the visit goes before the user's own choice for today`() {
        val id = runBlocking { phone.agreed(phone.time("2026-12-01T10:30")) }
        open()
        await("Start with Sanne")
        press(hasText("Change"))
        press(hasText("Custom"))
        listOf("Legs", "Core").forEach { press(hasText(it)) }
        press(hasText("Use legs + core"))
        await("Start legs + core")
        // The card is about something else now, so the visit has a line of its own.
        await("You train with Sanne today at 10:30.")
        startVisit = id
        skipQuestions()
        startVisit shouldBe null
        exercises() shouldBe planned(id)
    }

    @Test
    fun `a second visit of the day has a line, and Start on its page brings it onto the card`() {
        val tims = FakeVisitServer.uuid()
        val id = runBlocking {
            val tim = phone.tim()
            c.visitSync.step(VisitStep(FakeVisitServer.uuid(), tims, StepKind.INVITE, null, phone.time("2026-12-01T10:45"), TIM), null)
            // Tim says yes after the user has agreed with Sanne.
            phone.agreed(phone.time("2026-12-01T10:15")).also {
                tim.step(VisitStep(FakeVisitServer.uuid(), tims, StepKind.ACCEPT, 1))
                c.visitSync.refresh()
            }
        }
        open()
        await("Start with Sanne")
        await("You train with Tim today at 10:45.")
        press(hasText("Open"))
        opened shouldBe tims
        startVisit = tims
        skipQuestions()
        visit(tims).own.session shouldBe session
        visit(id).own.session shouldBe null
        await("You train with Sanne today at 10:15.")
        await("the line of the visit that has begun to go") { !shows("You train with Tim today") }
    }

    @Test
    fun `on a challenge day the challenge session starts, with what both do after it`() {
        val (id, choice) = runBlocking {
            c.enrollInOap()
            c.calendar.refresh("test")
            val choice = VisitDays.one(c, null, LocalDate.parse("2026-12-02")).choice()
            phone.agreed(phone.time("2026-12-02T18:30", minutes = 100), OwnPart(days = mapOf("2026-12-02" to choice))) to choice
        }
        phone.now = phone.ms("2026-12-02T18:20")
        open()
        press(hasText("Start with Sanne"))
        // The challenge asks about the elbow before each of its sessions.
        press(hasText("0 None"))
        press(hasText("Start"))
        await("the session") { session != null }
        val s = runBlocking { c.sessionRepository.session(session!!)!! }
        s.challenge_slot shouldBe choice.slot
        val rows = runBlocking { c.sessionRepository.exercises(session!!) }
        val (block, after) = visit(id).let { v -> v.lanes(v.jointPlan()!!).first.steps.partition { it.key != null } }
        block.isEmpty() shouldBe false
        exercises().takeLast(after.size) shouldBe after.map { it.slug to it.sets }
        rows.count { it.challenge_item_key == null } shouldBe after.size
        visit(id).own.session shouldBe session
    }
}
