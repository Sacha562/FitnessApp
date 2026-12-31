package dev.fitnessapp.app.ui.live

import android.Manifest
import android.app.Application
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.printToString
import androidx.test.core.app.ApplicationProvider
import dev.fitnessapp.app.enrollInOap
import dev.fitnessapp.app.planning.SessionBuild
import dev.fitnessapp.app.together.TogetherPhone
import dev.fitnessapp.app.together.VisitDays
import dev.fitnessapp.app.together.VisitStart
import dev.fitnessapp.app.ui.theme.FitnessTheme
import dev.fitnessapp.data.db.entity.SessionBlockEntity
import dev.fitnessapp.data.together.OwnPart
import io.kotest.matchers.shouldBe
import kotlinx.coroutines.runBlocking
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.LocalDate

/** What follows a challenge session once its own exercises are done (D62, D172). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w393dp-h852dp-hdpi", application = Application::class)
class LiveAddOnTest {
    @get:Rule(order = 0)
    val phone = TogetherPhone()

    @get:Rule(order = 1)
    val compose = createComposeRule()
    private val c get() = phone.c
    private lateinit var session: String

    private fun await(what: String, condition: () -> Boolean) = try {
        compose.waitUntil(30_000) {
            compose.waitForIdle()
            condition()
        }
    } catch (e: Throwable) {
        throw AssertionError("waited for $what; on screen:\n" + compose.onAllNodes(isRoot()).printToString(maxDepth = 40), e)
    }

    private fun addOn(): SessionBlockEntity = runBlocking { c.db.blocks().bySession(session).single { it.origin == "addon" } }

    /**
     * Session C of Wednesday 2 December, started at [hour]:30 for 100 minutes, whose own exercises took an hour. Returns the add-on
     * as it was planned at the start, before the screen opens. The week suggests C at 19:45, and with a [calendar] writes it there.
     */
    private fun afterTheBlock(visit: Boolean, hour: Int = 18, calendar: Boolean = true): SessionBlockEntity {
        if (!calendar) shadowOf(ApplicationProvider.getApplicationContext<Application>()).denyPermissions(Manifest.permission.READ_CALENDAR, Manifest.permission.WRITE_CALENDAR)
        runBlocking {
            c.enrollInOap()
            c.calendar.refresh("test")
            val choice = VisitDays.one(c, null, LocalDate.parse("2026-12-02")).choice()
            val id = if (visit) phone.agreed(phone.time("2026-12-02T18:30", minutes = 100), OwnPart(days = mapOf("2026-12-02" to choice))) else null
            phone.now = phone.ms("2026-12-02T$hour:30")
            session = c.challengeSessions.start(choice.enrollmentId!!, "C", 100)
            if (id != null) VisitStart.challenge(c, phone.visit(id), session) else SessionBuild.planAddOn(c, session)
            c.sessionRepository.exercises(session).filter { it.challenge_item_key != null }.forEach { c.sessionRepository.markDone(it.id) }
            phone.now = phone.ms("2026-12-02T${hour + 1}:30")
        }
        val planned = addOn()
        compose.setContent { FitnessTheme { LiveSessionRoute(c, session, onMinimise = {}, onFinished = {}, onAbandoned = {}) } }
        return planned
    }

    @Test
    fun `an add-on of a session alone is built again for the time that is left`() {
        val before = afterTheBlock(visit = false)
        await("the new add-on") { addOn().recommendation_id != before.recommendation_id }
        addOn().budget_min shouldBe runBlocking { c.sessionRepository.session(session)!!.time_budget_min!! } - 60
    }

    @Test
    fun `without a calendar event a session keeps its add-on after the time the week suggests`() {
        // Begun before that time and still going on after it.
        val before = afterTheBlock(visit = false, calendar = false)
        await("the new add-on") { addOn().recommendation_id != before.recommendation_id }
    }

    @Test
    fun `without a calendar event a session begun after that time has an add-on too`() {
        val before = afterTheBlock(visit = false, hour = 20, calendar = false)
        await("the new add-on") { addOn().recommendation_id != before.recommendation_id }
    }

    @Test
    fun `a session on another day than the week has it keeps the rules of its add-on`() {
        runBlocking { c.enrollInOap() }
        // The week has session C on Wednesday, and it is Tuesday.
        val day = runBlocking { ChallengeConstraints.day(c, phone.instant("2026-12-01T10:00"), LocalDate.parse("2026-12-01"), "C") }!!
        day.addOnSlot!!.forbidGroups shouldBe day.contract.ownsMuscles
    }

    @Test
    fun `an add-on planned for two stays as both have it`() {
        val before = afterTheBlock(visit = true)
        // Slug and sets of what both have after the challenge session.
        fun rows() = runBlocking { c.sessionRepository.exercises(session) }.filter { it.block_id == before.id }.sortedBy { it.position }.map { c.catalog.byId(it.exercise_id)!!.slug to it.planned_sets }
        val rows = rows()
        val first = c.catalog.bySlug(rows.first().first)!!.nameEn
        await(first) { compose.onAllNodesWithText(first, substring = true).fetchSemanticsNodes().isNotEmpty() }
        // Long enough for the add-on of a session alone to be built again.
        val until = System.nanoTime() + 6_000_000_000
        await("the add-on") { System.nanoTime() > until }
        addOn() shouldBe before
        rows() shouldBe rows
    }
}
