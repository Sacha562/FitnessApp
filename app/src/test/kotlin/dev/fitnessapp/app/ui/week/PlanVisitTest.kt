package dev.fitnessapp.app.ui.week

import android.app.Application
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isEnabled
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.printToString
import dev.fitnessapp.app.together.TogetherPhone
import dev.fitnessapp.app.ui.theme.Fit
import dev.fitnessapp.app.ui.theme.FitnessTheme
import dev.fitnessapp.data.together.StepKind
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

/** The Plan tab with an agreed visit with a friend (UX 28.5, D172), on a real container with a server and a calendar in memory. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w393dp-h852dp-hdpi", application = Application::class)
class PlanVisitTest {
    @get:Rule(order = 0)
    val phone = TogetherPhone()

    @get:Rule(order = 1)
    val compose = createComposeRule()
    private val c get() = phone.c
    private var opened: String? = null
    private var invited: LocalDate? = null

    private fun open() = compose.setContent {
        FitnessTheme { Surface(Modifier.fillMaxSize(), color = Fit.Ground) { PlanRoute(c, Modifier, onInvite = { invited = it }, onOpenVisit = { opened = it }) } }
    }

    private fun shows(text: String) = compose.onAllNodesWithText(text, substring = true).fetchSemanticsNodes().isNotEmpty()

    /** Lets the main thread go on while it waits, so that what the screen started there gets done. */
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
        compose.onNode(button).performSemanticsAction(SemanticsActions.OnClick)
    }

    private fun <T> beside(block: suspend () -> T): T {
        val work = CoroutineScope(Dispatchers.Default).async { block() }
        await("the work beside the screen") { work.isCompleted }
        return runBlocking { work.await() }
    }

    @Test
    fun `the day of a visit shows it with its exercises, and has room for nothing else`() {
        val id = runBlocking { phone.agreed(phone.time("2026-12-03T18:00")) }
        val lane = runBlocking { phone.visit(id) }.let { v -> v.lanes(v.checked!!.read()!!).first }
        open()
        press(hasContentDescription("with Sanne at 18:00", substring = true))
        await("With Sanne")
        await("18:00–19:15")
        lane.steps.forEach { s -> await(c.catalog.bySlug(s.slug!!)!!.nameEn) }
        shows("Train with a friend") shouldBe false
        press(hasText("Open the visit"))
        opened shouldBe id

        // A tap on an empty spot of that day says who has it, and opens no sheet for a new session.
        val header = compose.onNode(hasContentDescription("Thursday 3 December")).fetchSemanticsNode().boundsInRoot
        compose.onRoot().performTouchInput { click(Offset(header.center.x, header.bottom + 60f)) }
        await("You already train with Sanne that day.")
        shows("New gym session") shouldBe false

        // Another day can get a visit of its own.
        press(hasContentDescription("Friday 4 December"))
        press(hasText("Train with a friend"))
        invited shouldBe LocalDate.parse("2026-12-04")
    }

    @Test
    fun `a visit that is agreed while the week is open appears in it`() {
        val id = runBlocking { phone.invite(phone.time("2026-12-03T18:00")) }
        open()
        await("Gym visits") { shows("Gym visits:") }
        beside {
            c.visitSync.refresh()
            phone.friend(StepKind.ACCEPT, id, terms = 1)
            c.visitSync.refresh()
        }
        press(hasContentDescription("Gym with Sanne at 18:00", substring = true))
        await("The plan for you two follows.")
    }
}
