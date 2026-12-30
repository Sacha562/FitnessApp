package dev.fitnessapp.app.ui.today

import android.app.Application
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.printToString
import dev.fitnessapp.app.together.TogetherPhone
import dev.fitnessapp.app.ui.theme.Fit
import dev.fitnessapp.app.ui.theme.FitnessTheme
import dev.fitnessapp.data.together.FakeVisitServer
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

    private fun open() = compose.setContent {
        FitnessTheme {
            Surface(Modifier.fillMaxSize(), color = Fit.Ground) {
                TodayRoute(c, Modifier, onOpenSession = { _, _ -> }, onOpenSync = {}, onInvite = { invited = it }, onOpenVisit = { opened = it })
            }
        }
    }

    private fun shows(text: String) = compose.onAllNodesWithText(text, substring = true).fetchSemanticsNodes().isNotEmpty()

    private fun await(what: String, condition: () -> Boolean = { shows(what) }) = try {
        compose.waitUntil(20_000) { condition() }
    } catch (e: Throwable) {
        throw AssertionError("waited for $what; on screen:\n" + compose.onAllNodes(isRoot()).printToString(maxDepth = 40), e)
    }

    private fun press(what: SemanticsMatcher) {
        await(what.description) { compose.onAllNodes(what and hasClickAction()).fetchSemanticsNodes().isNotEmpty() }
        compose.onNode(what and hasClickAction()).performSemanticsAction(SemanticsActions.OnClick)
    }

    private fun <T> beside(block: suspend () -> T): T {
        val work = CoroutineScope(Dispatchers.Default).async { block() }
        compose.waitUntil(20_000) { work.isCompleted }
        return runBlocking { work.await() }
    }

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
}
