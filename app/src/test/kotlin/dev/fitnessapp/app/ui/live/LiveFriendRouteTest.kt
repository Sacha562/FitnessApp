package dev.fitnessapp.app.ui.live

import android.app.Application
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isEnabled
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.printToString
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import com.github.takahirom.roborazzi.captureRoboImage
import dev.fitnessapp.app.together.TogetherPhone
import dev.fitnessapp.app.together.TogetherPhone.Companion.SANNE
import dev.fitnessapp.app.together.VisitStart
import dev.fitnessapp.app.ui.theme.FitnessTheme
import dev.fitnessapp.app.uidet.Words
import dev.fitnessapp.data.db.entity.SessionExerciseEntity
import dev.fitnessapp.data.repo.LogSetCommand
import dev.fitnessapp.data.together.ChangeKind
import dev.fitnessapp.data.together.FakeVisitServer
import dev.fitnessapp.data.together.GymChange
import dev.fitnessapp.data.together.GymState
import dev.fitnessapp.data.together.Progress
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.shouldBe
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The live session of a visit (UX 28.7), on a real container with a server in memory: Sanne trains along on another phone. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w393dp-h852dp-hdpi", application = Application::class)
class LiveFriendRouteTest {
    @get:Rule(order = 0)
    val phone = TogetherPhone()

    @get:Rule(order = 1)
    val compose = createComposeRule()
    private val c get() = phone.c
    private lateinit var visit: String
    private lateinit var session: String
    private lateinit var models: ViewModelStoreOwner

    /** Both have agreed and the user has just started. */
    private fun open() {
        runBlocking {
            visit = phone.agreed(phone.time("2026-12-01T12:00"))
            phone.now = phone.ms("2026-12-01T12:00")
            session = VisitStart.session(c, phone.visit(visit))
        }
        compose.setContent {
            models = LocalViewModelStoreOwner.current!!
            FitnessTheme { LiveSessionRoute(c, session, onMinimise = {}, onFinished = {}, onAbandoned = {}) }
        }
    }

    private fun shows(text: String) = compose.onAllNodesWithText(text, substring = true).fetchSemanticsNodes().isNotEmpty()

    /** The view model works on the main thread, which only gets its turn when the rule waits for it. */
    private fun await(what: String, condition: () -> Boolean = { shows(what) }) = try {
        compose.waitUntil(30_000) {
            compose.waitForIdle()
            condition()
        }
    } catch (e: Throwable) {
        throw AssertionError("waited for $what; on screen:\n" + compose.onAllNodes(isRoot()).printToString(maxDepth = 40), e)
    }

    private fun press(text: String) {
        val what: SemanticsMatcher = hasText(text) and hasClickAction() and isEnabled()
        await(text) { compose.onAllNodes(what).fetchSemanticsNodes().isNotEmpty() }
        // Buttons that come up by themselves ignore the first half second.
        phone.now += 1_000
        val nodes = compose.onAllNodes(what)
        nodes[nodes.fetchSemanticsNodes().lastIndex].performSemanticsAction(SemanticsActions.OnClick)
    }

    private fun <T> beside(block: suspend () -> T): T {
        val work = CoroutineScope(Dispatchers.Default).async { block() }
        await("the work beside the screen") { work.isCompleted }
        return runBlocking { work.await() }
    }

    private fun rows(): List<SessionExerciseEntity> = beside { c.sessionRepository.exercises(session).filter { it.status != "removed" }.sortedBy { it.position } }

    private fun slug(r: SessionExerciseEntity) = c.catalog.byId(r.exercise_id)!!.slug
    private fun name(r: SessionExerciseEntity) = c.catalog.byId(r.exercise_id)!!.nameEn

    private fun sanne(state: GymState, r: SessionExerciseEntity, set: Int?) = beside { phone.sanne.sendProgress(visit, Progress(state, slug(r), set, set?.let { 3 })) }

    private fun sanneChanges(from: SessionExerciseEntity, to: String?) =
        beside { phone.sanne.sendChanges(visit, listOf(GymChange(FakeVisitServer.uuid(), if (to == null) ChangeKind.SKIP else ChangeKind.SWAP, slug(from), to))) }

    private fun log(r: SessionExerciseEntity) = beside {
        val set = c.sessionRepository.logSet(
            LogSetCommand(session, r.id, r.exercise_id, 1, "both", "working", null, 8, null, 2.0, false, null, false, emptyList(), null, null, null, null, phone.now, emptyMap()),
        )
        c.restTimer.startAfter(session, set, r.exercise_id, "both", phone.now, 120, 600, "rest", "rest_module")
    }

    @Test
    fun `the friend stands above the card, and a swap of theirs is asked in the rest`() {
        open()
        await("Sanne has not started yet")
        val (a, b) = rows()
        // Sanne knows which exercise the user is on as soon as the screen is there.
        await("the user's progress") { runBlocking { phone.sanne.gym(visit)!!.visit_progress.any { it.user_id != SANNE && it.exercise == slug(a) } } }
        sanne(GymState.SET, a, 1)
        await("Sanne is doing set 1 now")
        shows(Words.start(Words.inline(name(a))) + ", set 1 of 3") shouldBe true
        shows("Next") shouldBe true

        val to = beside {
            val s = c.sessionRepository.session(session)!!
            SwapCandidates.forSession(c, s, c.catalog.byId(b.exercise_id)!!, c.sessionRepository.exercises(session).map { slug(it) }.toSet(), false).first().ex
        }
        sanneChanges(b, to.slug)
        sanne(GymState.REST, a, 1)
        await("Your turn")
        // It is about an exercise for later: the set comes first.
        shows("Do the same") shouldBe false
        compose.onRoot().captureRoboImage("src/test/screenshots/live_friend_screen.png")

        log(a)
        await("Sanne swapped")
        press("Do the same")
        await("the swap") { rowsNow().map(::slug).let { to.slug in it && slug(b) !in it } }
        rows()[1].let { slug(it) to it.origin } shouldBe (to.slug to "substitute")
        await("the answer") { runBlocking { phone.sanne.gym(visit)!!.visit_changes.single().answer == "same" } }
        // The set card stays on the exercise the user was on.
        shows(name(a)) shouldBe true
    }

    private fun rowsNow() = runBlocking { c.sessionRepository.exercises(session).filter { it.status != "removed" } }

    @Test
    fun `the exercise on the card is asked about at once, and closing the question keeps it`() {
        open()
        val (a, b) = rows()
        sanneChanges(a, null)
        await("Sanne skips")
        press("Keep ${Words.the(name(a))}")
        await("the answer") { runBlocking { phone.sanne.gym(visit)!!.visit_changes.single().answer == "keep" } }
        rows().first().status shouldBe a.status
        shows("Sanne skips") shouldBe false

        // The same for the next one, but now the user goes along.
        log(a)
        sanneChanges(b, null)
        await("Sanne skips")
        press("Skip it too")
        await("the skip") { rowsNow().single { it.id == b.id }.status == "skipped" }
        await("the answer") { runBlocking { phone.sanne.gym(visit)!!.visit_changes.map { it.answer } } == listOf("keep", "same") }
        await("${name(b)} skipped")
        // Going along is no news for Sanne.
        phone.now += 60_000
        beside { c.visitSync.refresh() }
        beside { phone.sanne.gym(visit)!!.visit_changes.filter { it.user_id != SANNE } }.shouldBeEmpty()
    }

    @Test
    fun `what the user skips along with the friend comes back with one Undo`() {
        open()
        val (a, b, d) = rows()
        beside { phone.sanne.sendChanges(visit, listOf(b, d).map { GymChange(FakeVisitServer.uuid(), ChangeKind.SKIP, slug(it)) }) }
        // Both are for later: the question waits for the rest.
        await("the friend's news") { runBlocking { c.db.events().exportAll() }.isNotEmpty() && phone.mine.calls.count { it == "gym" } > 1 }
        shows("Skip them too") shouldBe false
        log(a)
        press("Skip them too")
        await("2 exercises skipped")
        rowsNow().filter { it.status == "skipped" }.map { it.id }.toSet() shouldBe setOf(b.id, d.id)
        press("Undo")
        await("the exercises") { rowsNow().none { it.status == "skipped" } }
        // The card stays on the exercise the user was on.
        shows(name(a)) shouldBe true
    }

    @Test
    fun `an exercise the user has begun by the time they answer is not skipped along`() {
        open()
        val (a, b, d) = rows()
        log(a)
        beside { phone.sanne.sendChanges(visit, listOf(b, d).map { GymChange(FakeVisitServer.uuid(), ChangeKind.SKIP, slug(it)) }) }
        await("Skip them too")
        val vm = ViewModelProvider(models)[session, LiveSessionViewModel::class.java]
        val both = vm.friend.ui.value!!.ask!!
        both.rows.toSet() shouldBe setOf(b.id, d.id)
        // Logged from the notification. The app soon asks about the other exercise only, but the tap can be quicker than that.
        log(b)
        vm.answerFriend(both, same = true)
        await("${name(d)} skipped")
        rowsNow().filter { it.status == "skipped" }.map { it.id } shouldBe listOf(d.id)
    }

    @Test
    fun `a session of the user's own shows no friend`() {
        runBlocking {
            session = c.sessionRepository.start(c.params)
            c.sessionRepository.addExercise(session, c.catalog.bySlug("machine_chest_press")!!)
        }
        compose.setContent { FitnessTheme { LiveSessionRoute(c, session, onMinimise = {}, onFinished = {}, onAbandoned = {}) } }
        await("Chest press machine")
        shows("Sanne") shouldBe false
        shows("Next") shouldBe false
    }
}
