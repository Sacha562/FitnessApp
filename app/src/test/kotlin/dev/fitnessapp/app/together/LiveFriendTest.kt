package dev.fitnessapp.app.together

import android.app.Application
import dev.fitnessapp.algo.planning.together.Closeness
import dev.fitnessapp.app.enrollInOap
import dev.fitnessapp.app.planning.PlanningFacts
import dev.fitnessapp.app.together.TogetherPhone.Companion.SANNE
import dev.fitnessapp.app.ui.live.ExerciseItem
import dev.fitnessapp.app.ui.live.SwapCandidates
import dev.fitnessapp.app.uidet.GymAsk
import dev.fitnessapp.data.repo.LogSetCommand
import dev.fitnessapp.data.together.ChangeKind
import dev.fitnessapp.data.together.ChangeRow
import dev.fitnessapp.data.together.FakeVisitServer
import dev.fitnessapp.data.together.GymChange
import dev.fitnessapp.data.together.GymState
import dev.fitnessapp.data.together.OwnPart
import dev.fitnessapp.data.together.Progress
import dev.fitnessapp.data.together.StepKind
import dev.fitnessapp.data.together.TogetherFailure
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldContain
import io.kotest.matchers.doubles.shouldBeLessThan
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import io.kotest.matchers.shouldNotBe
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDate

/** Two people in the gym (UX 28.7, D174): what the friend learns of this session, and what becomes of what they changed. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class LiveFriendTest {
    @get:Rule
    val phone = TogetherPhone()
    private val c get() = phone.c
    private lateinit var visit: String
    private lateinit var session: String
    private lateinit var friend: LiveFriend

    /** Both have agreed on a plan and the user has started their session of it. */
    private suspend fun started() {
        visit = phone.agreed(phone.time("2026-12-01T12:00"))
        phone.now = phone.ms("2026-12-01T12:00")
        session = VisitStart.session(c, phone.visit(visit))
        friend = LiveFriend(c, session)
        now()
    }

    @After
    fun close() {
        if (::friend.isInitialized) friend.close()
    }

    private suspend fun rows() = c.sessionRepository.exercises(session).sortedBy { it.position }

    private suspend fun items(): List<ExerciseItem> {
        val sets = c.sessionRepository.sets(session)
        return rows().filter { it.status != "removed" }.map { r -> ExerciseItem(r, c.catalog.byId(r.exercise_id)!!, sets.filter { it.session_exercise_id == r.id }) }
    }

    /** What the live screen does each time something changed: the card is on the first open exercise, or on [on]. */
    private suspend fun now(on: String? = null) {
        val items = items()
        val card = items.firstOrNull { it.ex.slug == on } ?: items.firstOrNull { it.open }
        val rest = c.db.restTimers().active()
        friend.mine(OwnNow.of(c.catalog, c.sessionRepository.session(session), rows(), items, card, warmup = false, rest))
        friend.round()
    }

    private suspend fun look() {
        friend.look()
        friend.round()
    }

    private suspend fun add(slug: String): String = c.sessionRepository.addExercise(session, c.catalog.bySlug(slug)!!).also { now() }

    private suspend fun row(slug: String): String = items().single { it.ex.slug == slug }.se.id

    private suspend fun logged(slug: String): String {
        val item = items().single { it.ex.slug == slug }
        return c.sessionRepository.logSet(
            LogSetCommand(
                session, item.se.id, item.se.exercise_id, item.sets.size + 1, "both", "working", null, 8, null, 2.0, false, null, false, emptyList(), null, null, null, null, phone.now, emptyMap(),
            ),
        )
    }

    private suspend fun rest(slug: String, setId: String) =
        c.restTimer.startAfter(session, setId, c.catalog.idOf(c.catalog.bySlug(slug)!!), "both", phone.now, 120, 600, "rest", "rest_module")

    private fun ask(): GymAsk? = friend.ui.value?.ask

    /** What the user's phone has told the friend, and what it answered. */
    private suspend fun gym() = phone.sanne.gym(visit)!!
    private suspend fun mine() = gym().visit_progress.firstOrNull { it.user_id != SANNE }?.let { Progress(GymState.of(it.state)!!, it.exercise, it.set_no, it.set_count) }
    private suspend fun told(): List<ChangeRow> = gym().visit_changes.filter { it.user_id != SANNE }
    private suspend fun answers(): List<String?> = gym().visit_changes.filter { it.user_id == SANNE }.map { it.answer }

    private suspend fun sanne(state: GymState, slug: String? = null, set: Int? = null, sets: Int? = null) {
        phone.sanne.sendProgress(visit, Progress(state, slug, set, sets))
        look()
    }

    private suspend fun sanneChanges(vararg changes: Pair<String, String?>) {
        for ((from, to) in changes) {
            phone.now += 1
            phone.sanne.sendChanges(visit, listOf(GymChange(FakeVisitServer.uuid(), if (to == null) ChangeKind.SKIP else ChangeKind.SWAP, from, to)))
        }
        look()
    }

    /** What the live screen does with a yes to a swap. */
    private suspend fun follow() {
        val ask = ask()!!
        friend.answer(ask) { c.sessionRepository.swap(ask.rows.single(), c.catalog.bySlug(ask.to!!)!!, null, null, null, "friend")?.let { setOf(it.first) } }
        now()
    }

    @Test
    fun `the friend sees which set the user is on`(): Unit = runBlocking {
        started()
        val (first, planned) = items().first().let { it.ex.slug to it.planned }
        mine() shouldBe Progress(GymState.SET, first, 1, planned)
        // The first progress of either of the two starts the visit.
        phone.sanne.visits(0).single().started_at.shouldNotBeNull()

        val set = logged(first)
        rest(first, set).shouldNotBeNull()
        now()
        mine() shouldBe Progress(GymState.REST, first, 1, planned)
        c.restTimer.skip("test")
        now()
        mine() shouldBe Progress(GymState.SET, first, 2, planned)

        // Nothing new, nothing sent.
        val calls = phone.mine.calls.size
        now()
        phone.mine.calls.size shouldBe calls

        // An exercise the user made themself carries a name they wrote.
        val like = c.catalog.bySlug("leg_extension")!!
        val own = like.copy(slug = c.customExercises.slugFor("Physio exercise for my knee"), nameEn = "Physio exercise for my knee")
        c.customExercises.create(own, like.slug, coefficientsEdited = false)
        c.sessionRepository.addExercise(session, c.catalog.bySlug(own.slug)!!)
        now(own.slug)
        mine() shouldBe Progress(GymState.SET, null, 1, 3)
        c.sessionRepository.skip(row(own.slug))
        phone.now += 10_000
        look()
        now()
        told().single().let { it.kind to it.from_exercise } shouldBe ("skip" to GymChange.OWN)

        c.sessionRepository.finish(session, "user")
        now()
        mine()!!.state shouldBe GymState.SET // the end is told by the visits' own sync, also without this screen
        c.visitSync.refresh()
        mine()!!.state shouldBe GymState.DONE
    }

    @Test
    fun `the line follows the friend, and says when it cannot`(): Unit = runBlocking {
        started()
        fun line() = friend.ui.value!!.line
        val first = items().first().ex.slug
        line().title shouldBe "With Sanne"
        look()
        line().title shouldBe "Sanne has not started yet"
        sanne(GymState.SET, first, 1, 3)
        line().let { it.title to it.closeness } shouldBe ("Sanne is doing set 1 now" to Closeness.SAME)
        sanne(GymState.REST, first, 1, 3)
        line().title shouldBe "Your turn"

        // One lost answer is no news.
        phone.mine.failure = TogetherFailure.Offline
        phone.now += 5_000
        look()
        line().title shouldBe "Your turn"
        phone.now += 20_000
        look()
        line().let { it.title to it.live } shouldBe ("No connection to Sanne" to false)
        phone.mine.failure = null
        look()
        line().title shouldBe "Your turn"

        // Sanne's phone says nothing for a long time.
        phone.now += 9 * 60_000
        look()
        line().title shouldBe "Your turn"
        phone.now += 60_000
        look()
        line().title shouldBe "No news from Sanne"
        sanne(GymState.SET, first, 2, 3)
        line().title shouldBe "Sanne is doing set 2 now"
        sanne(GymState.DONE)
        line().title shouldBe "Sanne is done"

        phone.friend(StepKind.CLOSE, visit)
        look()
        friend.ui.value.shouldBeNull()
        val calls = phone.mine.calls.size
        logged(first)
        now()
        phone.mine.calls.size shouldBe calls
    }

    @Test
    fun `the next exercise shows whether the two stay together`(): Unit = runBlocking {
        started()
        look()
        val (now, next) = items().let { it[0] to it[1] }
        friend.ui.value!!.next!!.let { it.name to it.closeness } shouldBe (next.ex.nameEn to Closeness.SAME)
        sanneChanges(next.ex.slug to null)
        friend.ui.value!!.next!!.closeness.shouldBeNull()
        // Something the user added is in nobody's plan.
        c.sessionRepository.reorder(session, listOf(now.se.id, add("wrist_roller"), next.se.id) + items().drop(2).filter { it.ex.slug != "wrist_roller" }.map { it.se.id }, now.se.id, false, "drag")
        now()
        friend.ui.value!!.next.shouldBeNull()
    }

    @Test
    fun `a swap is told once its Undo has gone, and only once`(): Unit = runBlocking {
        started()
        look()
        val from = items().first()
        val to = other(from)
        val (new, event) = c.sessionRepository.swap(from.se.id, c.catalog.bySlug(to)!!, "occupied", 1, 0.9, "list")!!
        now()
        mine()!!.exercise shouldBe to
        told().shouldBeEmpty()
        // The phone knows by itself when it is time.
        friend.round() shouldBe 9_000L

        c.sessionRepository.undoSwap(new, event, 3_000)
        phone.now += 10_000
        now()
        told().shouldBeEmpty()

        c.sessionRepository.swap(from.se.id, c.catalog.bySlug(to)!!, "occupied", 1, 0.9, "list")
        phone.now += 10_000
        now()
        told().single().let { Triple(it.kind, it.from_exercise, it.to_exercise) } shouldBe Triple("swap", from.ex.slug, to)

        // The app was closed in between: the server knows what it has.
        val calls = phone.mine.calls.count { it == "change" }
        friend.close()
        friend = LiveFriend(c, session)
        now()
        look()
        phone.mine.calls.count { it == "change" } shouldBe calls
    }

    @Test
    fun `what was changed without a connection is told when it is back`(): Unit = runBlocking {
        started()
        look()
        val (a, b) = items().let { it[1] to it[2] }
        phone.mine.failure = TogetherFailure.Offline
        c.sessionRepository.skip(a.se.id)
        c.sessionRepository.skip(b.se.id)
        phone.now += 60_000
        now()
        told().shouldBeEmpty()
        phone.mine.failure = null
        val calls = phone.mine.calls.count { it == "change" }
        friend.round()
        told().map { it.from_exercise }.toSet() shouldBe setOf(a.ex.slug, b.ex.slug)
        // In one request, so that the friend is asked once.
        phone.mine.calls.count { it == "change" } shouldBe calls + 1
    }

    /** The first exercise the Swap sheet offers for [item]. */
    private suspend fun other(item: ExerciseItem): String =
        SwapCandidates.forSession(c, c.sessionRepository.session(session)!!, item.ex, items().map { it.ex.slug }.toSet(), false).first().ex.slug

    @Test
    fun `a yes does what the friend did, and says nothing about the user's taste`(): Unit = runBlocking {
        started()
        val from = items()[1]
        val to = other(from)
        sanneChanges(from.ex.slug to to)
        ask().shouldNotBeNull().let {
            it.offered shouldBe "same"
            it.rows shouldBe listOf(from.se.id)
            it.to shouldBe to
        }
        val before = c.selection.prefs(LocalDate.parse("2026-12-01"))[from.ex.slug]
        follow()
        ask().shouldBeNull()
        answers() shouldBe listOf("same")
        items()[1].ex.slug shouldBe to
        c.selection.prefs(LocalDate.parse("2026-12-01"))[from.ex.slug] shouldBe before
        // It is no news to the friend.
        phone.now += 60_000
        look()
        now()
        told().shouldBeEmpty()
        // A swap of the user's own does count, and is told.
        val third = items()[2]
        c.sessionRepository.swap(third.se.id, c.catalog.bySlug(other(third))!!, null, null, null, "search")
        c.selection.prefs(LocalDate.parse("2026-12-01")).getValue(third.ex.slug).z shouldBeLessThan 0.0
        phone.now += 10_000
        now()
        told().size shouldBe 1
    }

    @Test
    fun `somebody who may not do the same is offered the machine next to it`(): Unit = runBlocking {
        started()
        val row = items().firstOrNull { it.ex.slug == "bench_press_barbell" }?.se?.id ?: add("bench_press_barbell")
        c.preferences.set(c.catalog.idOf(c.catalog.bySlug("incline_machine_press")!!), "never", "exercise")
        sanneChanges("bench_press_barbell" to "incline_machine_press")
        ask().shouldNotBeNull().let {
            (it.offered to it.to) shouldBe ("beside" to "machine_chest_press")
            it.rows shouldBe listOf(row)
            it.text shouldBe "You could do the chest press machine on the same chest press machine."
        }
        friend.answer(ask()!!) { null }
        now()
        ask().shouldBeNull()
        answers() shouldBe listOf("keep")
        look()
        ask().shouldBeNull()
    }

    /** The user did [sets] sets of [slug] in a session at [at], none of them easy. */
    private suspend fun trained(slug: String, sets: Int, at: String) {
        phone.now = phone.ms(at)
        val id = c.sessionRepository.start(c.params)
        val ex = c.catalog.bySlug(slug)!!
        val row = c.sessionRepository.addExercise(id, ex)
        for (n in 1..sets) {
            phone.now += 180_000
            c.sessionRepository.logSet(
                LogSetCommand(id, row, c.catalog.idOf(ex), n, "both", "working", null, 8, null, 0.0, false, null, false, emptyList(), null, null, null, null, phone.now, emptyMap()),
            )
        }
        c.sessionRepository.finish(id, "user")
    }

    /** What the user is offered when Sanne swaps their second exercise for [to]. */
    private suspend fun offered(to: String): Pair<String, String?> {
        sanneChanges(items()[1].ex.slug to to)
        return ask()?.let { it.offered to it.to }.also { if (it != null) friend.answer(ask()!!) { null } } ?: ("none" to null)
    }

    @Test
    fun `a lift with the whole bodyweight is not offered to somebody who never did it`(): Unit = runBlocking {
        started()
        offered("pullup_bw").first shouldNotBe "same"
    }

    @Test
    fun `a lift with the whole bodyweight is offered to somebody who did it before`(): Unit = runBlocking {
        trained("pullup_bw", 1, "2026-11-20T18:00")
        started()
        offered("pullup_bw") shouldBe ("same" to "pullup_bw")
    }

    @Test
    fun `a muscle that was not recovered at the start is spared, one trained in this session is not`(): Unit = runBlocking {
        trained("bench_press_barbell", 10, "2026-11-30T20:00")
        started()
        offered("machine_chest_press").first shouldBe "none"
        // The legs are fresh: what was done for them in the last minutes is no reason to stop.
        val leg = add("leg_press_45")
        repeat(8) { logged("leg_press_45") }
        c.sessionRepository.exercises(session).any { it.id == leg } shouldBe true
        offered("leg_extension") shouldBe ("same" to "leg_extension")
    }

    @Test
    fun `what the challenge trains is left to it, also on another day`(): Unit = runBlocking {
        c.enrollInOap()
        started()
        offered("straight_arm_pulldown").first shouldNotBe "same"
        offered("cable_crunch") shouldBe ("same" to "cable_crunch")
    }

    @Test
    fun `nobody is asked about something they cannot follow`(): Unit = runBlocking {
        started()
        val (a, b, d) = items()
        // Begun already, not in the session, one that only Sanne knows, and changed back.
        logged(a.ex.slug)
        now()
        val gone = if (items().any { it.ex.slug == "wrist_roller" }) "tibialis_raise" else "wrist_roller"
        sanneChanges(a.ex.slug to other(a), gone to "plank", b.ex.slug to GymChange.OWN, d.ex.slug to "plank", "plank" to d.ex.slug)
        ask().shouldBeNull()
        answers() shouldBe List(5) { "keep" }
        val events = c.db.events().exportAll().filter { it.event_type == "visit_change_answered" }
        events.size shouldBe 5
    }

    @Test
    fun `an exercise the friend changes twice is one question`(): Unit = runBlocking {
        started()
        val from = items()[1]
        val to = other(from)
        sanneChanges(from.ex.slug to "plank", "plank" to to)
        ask().shouldNotBeNull().let {
            it.to shouldBe to
            it.changes.size shouldBe 2
        }
        follow()
        answers() shouldBe listOf("same", "same")
    }

    @Test
    fun `what the friend skips is one question`(): Unit = runBlocking {
        started()
        val (_, b, d) = items()
        phone.sanne.sendChanges(visit, listOf(b, d).map { GymChange(FakeVisitServer.uuid(), ChangeKind.SKIP, it.ex.slug) })
        look()
        ask().shouldNotBeNull().let {
            it.rows.toSet() shouldBe setOf(b.se.id, d.se.id)
            it.yes shouldBe "Skip them too"
        }
        // The user begins one of them: that is an answer.
        logged(b.ex.slug)
        now()
        ask()!!.rows shouldBe listOf(d.se.id)
        friend.answer(ask()!!) { ask()!!.rows.onEach { c.sessionRepository.skip(it) }.map(OwnNow::skipId).toSet() }
        now()
        answers().toSet() shouldBe setOf("keep", "same")
        phone.now += 60_000
        look()
        now()
        told().shouldBeEmpty()
    }

    @Test
    fun `a challenge session is never changed for the friend`(): Unit = runBlocking {
        c.enrollInOap()
        visit = phone.agreed(phone.time("2026-12-02T19:45", 90))
        phone.now = phone.ms("2026-12-02T19:45")
        val day = DayVisit.all(c, c.visits.all(), mapOf(SANNE to "Sanne"), LocalDate.parse("2026-12-02")).single()
        val slot = day.slot.shouldNotBeNull()
        val enrollment = day.visit.challenge!!.enrollmentId!!
        session = c.challengeSessions.start(enrollment, slot, 90)
        VisitStart.challenge(c, day.visit, session)
        friend = LiveFriend(c, session)
        now()
        val item = items().first { it.se.challenge_item_key != null && !it.ex.slug.startsWith("custom") }
        sanneChanges(item.ex.slug to "plank")
        ask().shouldBeNull()
        sanneChanges(item.ex.slug to null)
        ask().shouldBeNull()
        answers() shouldBe listOf("keep", "keep")
    }

    /** The friend's phone has been told [n] times that there is something to read. That goes on in the background. */
    private suspend fun pushed(n: Int) {
        withTimeout(10_000) { while (phone.pushes.told.size < n) delay(20) }
        delay(100)
        phone.pushes.told.toList() shouldBe List(n) { visit }
    }

    @Test
    fun `the friend's phone is told of a change when they could follow it`(): Unit = runBlocking {
        started()
        look()
        pushed(1) // the invite
        suspend fun skip(row: String) {
            c.sessionRepository.skip(row)
            phone.now += 10_000
            now()
        }
        val (a, b, d) = items()
        // Sanne has not begun: they see it when they do.
        skip(d.se.id)
        pushed(1)
        sanne(GymState.SET, a.ex.slug, 1, 3)
        skip(b.se.id)
        pushed(2)
        // Nothing they have to do.
        skip(add("wrist_roller"))
        pushed(2)
        val gone = items().last { it.open && it.ex.slug != a.ex.slug }
        sanneChanges(gone.ex.slug to null)
        friend.answer(ask()!!) { null }
        skip(gone.se.id)
        pushed(2)
        // What the server did not get is no news either.
        phone.mine.fails["change"] = TogetherFailure.Offline
        skip(a.se.id)
        pushed(2)
        phone.mine.fails.clear()
        friend.round()
        pushed(3)
        // They are done.
        sanne(GymState.DONE)
        skip(add("bench_press_barbell"))
        pushed(3)
        told().size shouldBe 6
    }

    @Test
    fun `without a visit there is no friend`(): Unit = runBlocking {
        val calls = phone.mine.calls.size
        session = c.sessionRepository.start(c.params)
        friend = LiveFriend(c, session)
        c.sessionRepository.addExercise(session, c.catalog.bySlug("bench_press_barbell")!!)
        now()
        look()
        friend.ui.value.shouldBeNull()
        phone.mine.calls.size shouldBe calls
        friend.watch() // ends at once
    }

    @Test
    fun `what is to be sent goes out after the screen is gone`(): Unit = runBlocking {
        started()
        look()
        val first = items().first().ex.slug
        logged(first)
        val items = items()
        friend.mine(OwnNow.of(c.catalog, c.sessionRepository.session(session), rows(), items, items.first(), warmup = false, rest = null))
        friend.close()
        withTimeout(10_000) { while (mine()?.set != 2) delay(50) }
        phone.mine.calls shouldContain "progress"
    }
}
