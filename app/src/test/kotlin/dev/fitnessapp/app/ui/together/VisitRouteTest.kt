package dev.fitnessapp.app.ui.together

import android.app.Application
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.printToString
import dev.fitnessapp.app.enrollInOap
import dev.fitnessapp.app.together.TogetherPhone
import dev.fitnessapp.app.together.TogetherPhone.Companion.SANNE
import dev.fitnessapp.app.together.isAt
import dev.fitnessapp.app.ui.friends.FriendAccess
import dev.fitnessapp.app.ui.theme.Fit
import dev.fitnessapp.app.ui.theme.FitnessTheme
import dev.fitnessapp.data.together.FakeVisitServer
import dev.fitnessapp.data.together.StepKind
import dev.fitnessapp.data.together.VisitRow
import io.kotest.matchers.collections.shouldBeEmpty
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

/** A visit as somebody plans it (UX 28.3, 28.4, D171), on a real container with a server and a calendar in memory. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w393dp-h852dp-hdpi", application = Application::class)
class VisitRouteTest {
    @get:Rule(order = 0)
    val phone = TogetherPhone()

    @get:Rule(order = 1)
    val compose = createComposeRule()
    private val c get() = phone.c
    private var closed = false

    private fun open(visitId: String? = null, day: String? = null) = compose.setContent {
        FitnessTheme {
            Surface(Modifier.fillMaxSize(), color = Fit.Ground) {
                VisitRoute(c, visitId, day?.let(LocalDate::parse), FriendAccess.OK, onClose = { closed = true }, onAddFriend = {}, onSetUpAccount = {}, onSignIn = {})
            }
        }
    }

    private fun shows(text: String) = compose.onAllNodesWithText(text, substring = true).fetchSemanticsNodes().isNotEmpty()

    private fun word(name: String, value: String) = hasContentDescription("$name: $value", substring = true)

    private fun await(what: String, condition: () -> Boolean = { shows(what) }) = try {
        compose.waitUntil(20_000) { condition() }
    } catch (e: Throwable) {
        throw AssertionError("waited for $what; on screen:\n" + compose.onAllNodes(isRoot()).printToString(maxDepth = 40), e)
    }

    private fun await(what: SemanticsMatcher) = await(what.description) { compose.onAllNodes(what).fetchSemanticsNodes().isNotEmpty() }

    /** Through the click action, not a touch; the last one is the one of a dialog on top. */
    private fun press(what: SemanticsMatcher) {
        await(what and hasClickAction())
        val nodes = compose.onAllNodes(what and hasClickAction())
        nodes[nodes.fetchSemanticsNodes().lastIndex].performSemanticsAction(SemanticsActions.OnClick)
    }

    private fun press(text: String) = press(hasText(text))

    /** Work beside the screen: the page may need the main thread to finish what this waits for. */
    private fun <T> beside(block: suspend () -> T): T {
        val work = CoroutineScope(Dispatchers.Default).async { block() }
        compose.waitUntil(20_000) { work.isCompleted }
        return runBlocking { work.await() }
    }

    private fun onServer(): VisitRow = beside { phone.sanne.visits(0).single() }

    @Test
    fun `from the invite to an agreed plan, and off again`() {
        open(day = "2026-12-03")
        await("Ask Sanne")
        press(word("Length", "75 min"))
        press("60 min")
        press(word("What you would like", "anything"))
        press("Legs")
        await(word("What you would like", "legs"))
        press("Ask Sanne")
        await("Waiting for Sanne")
        val row = onServer()
        (row.state to row.minutes) shouldBe ("open" to 60)

        // Sanne wants to come later and stay longer.
        beside {
            phone.friend(StepKind.PROPOSE, row.id, terms = 2, time = phone.time("2026-12-03T18:30", 75))
            c.visitSync.refresh()
        }
        await("Sanne suggests a change")
        press("18:30 and 75 min are fine")
        await("Agreed")
        await("The plan follows as soon as the phone of Sanne is online.")
        beside {
            c.visitSync.refresh()
            phone.friendSendsTheSame(row.id, terms = 2)
            c.visitSync.refresh()
        }
        await("the plan") { !shows("The plan follows") && !shows("Working out") }
        beside { phone.visit(row.id) }.let { v ->
            v.time shouldBe phone.time("2026-12-03T18:30", 75)
            v.own.wish shouldBe setOf("LEGS")
            v.own.used shouldBe 1
        }

        press("Cancel the visit")
        await("Cancel the visit?")
        press("Cancel the visit")
        await("You cancelled the visit with Sanne.")
        onServer().state shouldBe "closed"
        press("OK")
        closed shouldBe true
    }

    @Test
    fun `an invite on a challenge day is answered with another session instead`() {
        val id = FakeVisitServer.uuid()
        runBlocking {
            c.enrollInOap()
            phone.friend(StepKind.INVITE, id, time = phone.time("2026-12-02T19:45", 45), invites = c.writeContext.userId())
        }
        open(id)
        await("Invite from Sanne")
        // The session of the challenge stays unless the user says otherwise, and it takes longer than Sanne asked for.
        await(word("Challenge session", "stays"))
        await("and Sanne asked for 45.")
        shows("Yes, train together") shouldBe false
        press(word("Challenge session", "stays"))
        await(word("Challenge session", "moves to "))
        press("Yes, train together")
        await("Agreed")
        beside { phone.visit(id) }.own.days.getValue("2026-12-02").let { (it.slot to it.other) shouldBe ("C" to true) }
    }

    @Test
    fun `an invite whose answer got lost is not sent twice`() {
        open(day = "2026-12-03")
        await("Ask Sanne")
        phone.mine.answersLost = true
        press("Ask Sanne")
        await("No connection.")
        onServer().state shouldBe "open"
        phone.mine.answersLost = false
        press("Ask Sanne")
        await("Waiting for Sanne")
        onServer().terms shouldBe 1
    }

    @Test
    fun `an invite that crosses one of the friend is refused in words`() {
        open(day = "2026-12-03")
        await("Ask Sanne")
        beside { phone.friend(StepKind.INVITE, FakeVisitServer.uuid(), time = phone.time("2026-12-03T19:00"), invites = c.writeContext.userId()) }
        press("Ask Sanne")
        await("You two already have a visit or an invite on that day.")
        // The page stays as it was, so that another day is two taps away.
        press(word("Day", "Thursday"))
        press("Fri 4")
        press("Ask Sanne")
        await("Waiting for Sanne")
    }

    @Test
    fun `the friend cannot come and the user keeps the time`() {
        val id = runBlocking { phone.invite(phone.time("2026-12-03T18:00")) }
        open(id)
        await("Waiting for Sanne")
        beside {
            phone.friend(StepKind.CLOSE, id)
            c.visitSync.refresh()
        }
        await("Sanne can't make it on Thursday at 18:00.")
        press("Keep the time for me")
        await("The time is yours")
        phone.calendar.events().single().isAt(phone.time("2026-12-03T18:00")) shouldBe true
        phone.visitEvents().shouldBeEmpty()
        // Today says nothing about it any more.
        beside { phone.visit(id) }.own.seen shouldBe true
        beside { c.db.friends().all() }.single().friend_id shouldBe SANNE
    }

    @Test
    fun `leaving a change forgets it`() {
        val id = runBlocking { phone.agreed(phone.time("2026-12-03T18:00")) }
        open(id)
        press("Change")
        press(word("Length", "75 min"))
        press("90 min")
        await("Suggest 90 min")
        press(hasContentDescription("Back"))
        await("With Sanne · 18:00 · 75")
        closed shouldBe false
        press("Change")
        await(word("Length", "75 min"))
        press(word("What you would like", "anything"))
        press("Core")
        press("Save")
        // The wish needs nobody's yes, and the plan is made again with it.
        await("the wish") { runBlocking { phone.visit(id) }.own.wish == setOf("CORE") }
        beside { c.visitSync.refresh() }
        beside { phone.visit(id) }.checked?.version shouldBe 2
        await("With Sanne · 18:00 · 75")
        press(hasContentDescription("Back"))
        await("the page to close") { closed }
    }
}
