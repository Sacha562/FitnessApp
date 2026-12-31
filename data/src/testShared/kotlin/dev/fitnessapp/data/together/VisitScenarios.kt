package dev.fitnessapp.data.together

import dev.fitnessapp.algo.planning.allocator.SessionType
import dev.fitnessapp.algo.planning.together.Closeness
import dev.fitnessapp.algo.planning.together.TogetherLane
import dev.fitnessapp.algo.planning.together.TogetherPlan
import dev.fitnessapp.algo.planning.together.TogetherSide
import dev.fitnessapp.algo.planning.together.TogetherStep
import dev.fitnessapp.algo.planning.together.VisitInput
import dev.fitnessapp.data.together.FakeVisitServer.Companion.time
import dev.fitnessapp.data.together.FakeVisitServer.Companion.uuid
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldContainExactlyInAnyOrder
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe

/**
 * What two friends do to agree on a visit, through the app's own repository. The same steps run against [FakeVisitServer] in
 * every build and against the real server in `supabase/tests/run_sync_e2e.sh`. [a], [b] and [c] are the phones of three people;
 * the first two are friends.
 */
class VisitScenarios(private val a: Person, private val b: Person, private val c: Person, private val now: () -> Long) {
    class Person(val id: String, val visits: VisitsRepository, val remote: VisitsRemote)

    private suspend fun Person.see(id: String): LiveVisit = visits.refresh().single { it.visit.id == id }

    private suspend fun Person.take(kind: StepKind, id: String, terms: Int? = null, time: VisitTime? = null, friend: Person? = null, own: OwnPart? = null, step: String = uuid()): LiveVisit =
        visits.step(VisitStep(step, id, kind, terms, time, friend?.id), own?.let { { _ -> it } }).single { it.visit.id == id }

    private suspend fun refused(block: suspend () -> Unit): String = (shouldThrow<TogetherException> { block() }.failure as TogetherFailure.Refused).code

    private infix fun Visit.lastStepWas(step: Pair<StepKind, Who>) = last!!.let { it.kind to it.by } shouldBe step

    private suspend fun agreed(days: Int, minutes: Int = 75): String = uuid().also { id ->
        a.take(StepKind.INVITE, id, time = time(now(), days, minutes), friend = b)
        b.take(StepKind.ACCEPT, id, terms = 1)
    }

    suspend fun invitedAcceptedAndPlanned() {
        val id = uuid()
        val asked = time(now(), 1)
        a.take(StepKind.INVITE, id, time = asked, friend = b, own = OwnPart(wish = setOf("LEGS"))).visit.let {
            it.invited shouldBe true
            it.state shouldBe VisitState.OPEN
            it.time shouldBe asked
            it.asked shouldBe asked
            it.askedBy shouldBe Who.ME
            it.friendId shouldBe b.id
            it.own.wish shouldBe setOf("LEGS")
            it lastStepWas (StepKind.INVITE to Who.ME)
        }
        a.visits.sendInput(a.see(id), 1, input("LEGS"))
        b.see(id).visit.let {
            it.invited shouldBe false
            it.askedBy shouldBe Who.FRIEND
            it.friendWish shouldBe setOf("LEGS")
            it.before.shouldBeNull()
            it.asking(now()) shouldBe asked
            it lastStepWas (StepKind.INVITE to Who.FRIEND)
        }
        c.visits.refresh().shouldBeEmpty()

        var live = b.take(StepKind.ACCEPT, id, terms = 1, own = OwnPart(wish = setOf("PULL", "CORE")))
        live.visit.state shouldBe VisitState.AGREED
        live.visit.agreedTerms shouldBe 1
        live.visit.asked.shouldBeNull()
        live.visit lastStepWas (StepKind.ACCEPT to Who.ME)
        live = b.visits.sendInput(live, 1, input("PULL", "CORE"))
        live.inputs.mine(1)!!.rev shouldBe 1
        val made = b.visits.sendPlan(live.visit, 1, live.inputs.theirs(1)!!.rev, live.inputs.mine(1)!!.rev, PLAN)
        made.current.shouldNotBeNull().madeHere shouldBe true

        val seen = a.see(id).visit
        seen lastStepWas (StepKind.ACCEPT to Who.FRIEND)
        seen.friendWish shouldBe setOf("PULL", "CORE")
        seen.current.shouldNotBeNull().let {
            it.version shouldBe 1
            it.madeHere shouldBe false
            it.read() shouldBe PLAN
            seen.lanes(it.read()!!).first shouldBe PLAN.a
        }
        b.visits.all().single { it.id == id }.let { v -> v.lanes(v.current!!.read()!!).first shouldBe PLAN.b }
    }

    suspend fun anotherLengthIsConfirmed() {
        val id = uuid()
        val asked = time(now(), 2)
        a.take(StepKind.INVITE, id, time = asked, friend = b)
        b.take(StepKind.PROPOSE, id, terms = 2, time = asked.copy(minutes = 60)).visit.askedBy shouldBe Who.ME
        a.see(id).visit.let {
            it.terms shouldBe 2
            it.askedBy shouldBe Who.FRIEND
            it.asked!!.minutes shouldBe 60
            it.before shouldBe asked
            it lastStepWas (StepKind.PROPOSE to Who.FRIEND)
        }
        // The one who asked cannot answer, and an answer to the first terms comes too late.
        refused { b.take(StepKind.ACCEPT, id, terms = 2) } shouldBe "terms_changed"
        refused { a.take(StepKind.ACCEPT, id, terms = 1) } shouldBe "terms_changed"
        a.take(StepKind.ACCEPT, id, terms = 2).visit.time.minutes shouldBe 60
        a.take(StepKind.CLOSE, id)
    }

    suspend fun aChangeAfterAgreeing() {
        val id = agreed(3)
        val first = a.see(id).visit.time
        val next = time(now(), 4, 90)
        var live = a.visits.sendInput(a.see(id), 1, input())
        val theirs = b.visits.sendInput(b.see(id), 1, input()).inputs.mine(1)!!.rev
        a.visits.sendPlan(live.visit, 1, live.inputs.mine(1)!!.rev, theirs, PLAN)

        b.take(StepKind.PROPOSE, id, terms = 2, time = next).visit.time shouldBe first
        live = a.see(id)
        live.visit.let {
            it.state shouldBe VisitState.AGREED
            it.time shouldBe first
            it.asked shouldBe next
            it.before shouldBe first
            it.current.shouldNotBeNull()
        }
        // What the agreed plan was made from stays while the other terms are open.
        live.inputs.theirs(1).shouldNotBeNull()
        a.take(StepKind.KEEP, id, terms = 2).visit.let {
            it.asked.shouldBeNull()
            it.time shouldBe first
            it lastStepWas (StepKind.KEEP to Who.ME)
        }
        b.see(id).visit.let {
            it lastStepWas (StepKind.KEEP to Who.FRIEND)
            it.askedBy shouldBe Who.ME // so it was a no, and not a proposal taken back
        }
        b.take(StepKind.PROPOSE, id, terms = 3, time = next)
        a.take(StepKind.ACCEPT, id, terms = 3).visit.let {
            it.time shouldBe next
            it.agreedTerms shouldBe 3
            it.plan!!.version shouldBe 1
            it.current.shouldBeNull() // made for other terms
        }
        b.take(StepKind.CLOSE, id)
        a.see(id).visit.let {
            it.state shouldBe VisitState.CLOSED
            it.closedBy shouldBe Who.FRIEND
            it.agreedTerms shouldBe 3
            it lastStepWas (StepKind.CLOSE to Who.FRIEND)
        }
        refused { a.take(StepKind.PROPOSE, id, terms = 4, time = next) } shouldBe "visit_closed"
    }

    /** Whoever changes what they asked for themself answers nothing with it. */
    suspend fun anInviteChangedBeforeItsAnswer() {
        val id = uuid()
        a.take(StepKind.INVITE, id, time = time(now(), 9), friend = b)
        val next = time(now(), 10, 60)
        a.take(StepKind.PROPOSE, id, terms = 2, time = next).visit.before.shouldBeNull()
        b.see(id).visit.let {
            it.askedBy shouldBe Who.FRIEND
            it.asked shouldBe next
            it.before.shouldBeNull()
        }
        // The same with an answer: it stays one to what the other person said last.
        for (terms in 3..4) {
            b.take(StepKind.PROPOSE, id, terms = terms, time = next.copy(minutes = 30 * terms))
            a.see(id).visit.let {
                it.asked!!.minutes shouldBe 30 * terms
                it.before shouldBe next
            }
        }
        b.take(StepKind.CLOSE, id)
    }

    /** The agreed day is over while a change of it waits: the phones still get the visit, and a yes moves it. */
    suspend fun aChangeThatOutlivesTheAgreedDay() {
        val id = uuid()
        val first = time(now(), 0).let { it.copy(startsMs = it.startsMs - 20 * MINUTE) }
        // As a phone reads it that keeps nothing of what has started.
        suspend fun Person.reads() = remote.visits(now()).any { it.id == id }
        a.take(StepKind.INVITE, id, time = first, friend = b)
        b.take(StepKind.ACCEPT, id, terms = 1)
        b.reads() shouldBe false
        val next = time(now(), 11)
        a.take(StepKind.PROPOSE, id, terms = 2, time = next)
        b.reads() shouldBe true
        b.take(StepKind.KEEP, id, terms = 2)
        b.reads() shouldBe false
        a.take(StepKind.PROPOSE, id, terms = 3, time = next)
        a.visits.sendInput(a.see(id), 3, input("LEGS"))
        b.see(id).visit.friendWish shouldBe setOf("LEGS")
        b.take(StepKind.ACCEPT, id, terms = 3).visit.time shouldBe next
        a.reads() shouldBe true
        a.take(StepKind.CLOSE, id)
    }

    /** Nobody answered an invite in time: another visit of the two can move to its day. */
    suspend fun anUnansweredInviteMakesRoom() {
        val late = time(now(), 0).let { it.copy(startsMs = it.startsMs - 45 * MINUTE) }
        val soon = late.copy(startsMs = late.startsMs + 90 * MINUTE)
        suspend fun missed(): String = uuid().also { a.take(StepKind.INVITE, it, time = late, friend = b).visit.state shouldBe VisitState.OPEN }
        val open = uuid()
        a.take(StepKind.INVITE, open, time = time(now(), 12), friend = b)
        val one = missed()
        b.take(StepKind.PROPOSE, open, terms = 2, time = soon).visit.time shouldBe soon
        b.see(one).visit.state shouldBe VisitState.CLOSED
        b.take(StepKind.CLOSE, open)

        val id = agreed(13)
        b.take(StepKind.PROPOSE, id, terms = 2, time = soon)
        val two = missed()
        a.take(StepKind.ACCEPT, id, terms = 2).visit.time shouldBe soon
        a.see(two).visit.let {
            it.state shouldBe VisitState.CLOSED
            it.closedBy.shouldBeNull()
        }
        a.take(StepKind.CLOSE, id)
    }

    suspend fun twoAtOnce() {
        val id = uuid()
        val asked = time(now(), 5)
        a.take(StepKind.INVITE, id, time = asked, friend = b)
        // The other person's invite for that day, sent before this one was seen.
        refused { b.take(StepKind.INVITE, uuid(), time = asked, friend = a) } shouldBe "visit_exists"
        b.visits.all().single { it.time.day == asked.day }.id shouldBe id
        // Both suggest something else: the first counts, and the second phone then shows it.
        b.take(StepKind.PROPOSE, id, terms = 2, time = asked.copy(minutes = 45))
        refused { a.take(StepKind.PROPOSE, id, terms = 2, time = asked.copy(minutes = 90)) } shouldBe "terms_changed"
        a.visits.all().single { it.id == id }.let {
            it.asked!!.minutes shouldBe 45
            it.askedBy shouldBe Who.FRIEND
        }
        b.take(StepKind.CLOSE, id)
    }

    suspend fun sentAgainAfterALostAnswer() {
        val id = uuid()
        val step = uuid()
        val asked = time(now(), 6)
        repeat(2) { a.take(StepKind.INVITE, id, time = asked, friend = b, step = step).visit.terms shouldBe 1 }
        val yes = uuid()
        repeat(2) { b.take(StepKind.ACCEPT, id, terms = 1, step = yes).visit.state shouldBe VisitState.AGREED }
        b.take(StepKind.CLOSE, id)
    }

    suspend fun aPlanFromSomethingOlderIsRefused() {
        val id = agreed(7)
        val mine = a.visits.sendInput(a.see(id), 1, input())
        val theirs = b.visits.sendInput(b.see(id), 1, input())
        val old = theirs.inputs.mine(1)!!.rev
        b.visits.sendInput(theirs, 1, input()).inputs.mine(1)!!.rev shouldBe old // the same again is no change
        val newer = b.visits.sendInput(theirs, 1, input("LEGS")).inputs.mine(1)!!.rev
        newer shouldBe old + 1
        refused { a.visits.sendPlan(mine.visit, 1, mine.inputs.mine(1)!!.rev, old, PLAN) } shouldBe "inputs_changed"
        a.visits.sendPlan(mine.visit, 1, mine.inputs.mine(1)!!.rev, newer, PLAN).current!!.version shouldBe 1
        // The other phone made one from the same inputs in the meantime.
        refused { b.visits.sendPlan(theirs.visit, 1, mine.inputs.mine(1)!!.rev, newer, PLAN) } shouldBe "plan_changed"
        b.visits.sendPlan(b.see(id).visit, 1, mine.inputs.mine(1)!!.rev, newer, PLAN).current!!.version shouldBe 2
        a.see(id).visit.current!!.version shouldBe 2
        a.take(StepKind.CLOSE, id)
        a.see(id).inputs.theirs(1).shouldBeNull()
        refused { a.visits.sendInput(a.see(id), 1, input()) } shouldBe "visit_fixed"
    }

    suspend fun onlyFriendsAndOnlyTwoWeeks() {
        refused { a.take(StepKind.INVITE, uuid(), time = time(now(), 1), friend = c) } shouldBe "not_friends"
        refused { a.take(StepKind.INVITE, uuid(), time = time(now(), 16), friend = b) } shouldBe "outside_two_weeks"
        val id = agreed(8)
        refused { c.take(StepKind.CLOSE, id) } shouldBe "no_visit"
        a.take(StepKind.CLOSE, id)
    }

    /** In the gym: each sees where the other is and what they changed, and the visit ends when both are done. */
    suspend fun inTheGym() {
        val id = agreed(0, 60)
        a.visits.sendInput(a.see(id), 1, input("LEGS"))
        a.visits.friendNow(id) shouldBe nobody(over = false)

        a.visits.sendProgress(id, Progress(GymState.WARMUP))
        b.visits.friendNow(id).let {
            it.progress shouldBe Progress(GymState.WARMUP)
            it.sinceMs.shouldNotBeNull()
            it.over shouldBe false
        }
        // The first one to start fixes the plan and the terms.
        a.see(id).let {
            it.visit.startedMs.shouldNotBeNull()
            it.visit.state shouldBe VisitState.AGREED
            it.inputs.mine(1).shouldBeNull()
        }
        refused { b.visits.sendInput(b.see(id), 1, input()) } shouldBe "visit_fixed"
        refused { b.take(StepKind.PROPOSE, id, terms = 2, time = time(now(), 1)) } shouldBe "visit_started"

        a.visits.sendProgress(id, Progress(GymState.REST, "leg_press_45", 2, 3))
        b.visits.friendNow(id).progress shouldBe Progress(GymState.REST, "leg_press_45", 2, 3)
        a.visits.sendProgress(id, Progress(GymState.SET)) // of an exercise only their own phone knows
        b.visits.friendNow(id).progress shouldBe Progress(GymState.SET)
        a.visits.friendNow(id).progress.shouldBeNull() // the other one has not started

        val swap = GymChange(uuid(), ChangeKind.SWAP, "leg_press_45", "hack_squat")
        repeat(2) { a.visits.sendChanges(id, listOf(swap)) } // the second time as after a lost answer
        val skip = GymChange(uuid(), ChangeKind.SKIP, "cable_crunch")
        val other = GymChange(uuid(), ChangeKind.SKIP, "lying_leg_curl")
        b.visits.sendProgress(id, Progress(GymState.SET, "leg_press_45", 1, 3))
        b.visits.sendChanges(id, listOf(skip))
        b.visits.sendChanges(id, listOf(skip, other)) // one the server has already, and one it has not
        a.visits.friendNow(id).let {
            it.asks shouldContainExactlyInAnyOrder listOf(skip, other)
            it.arrived shouldBe setOf(swap.id)
        }
        b.visits.friendNow(id).let {
            it.asks shouldBe listOf(swap)
            it.arrived shouldBe setOf(skip.id, other.id)
        }
        // Whoever changed it cannot answer it, an answer counts once, and one sent again is no error.
        a.visits.answer(swap, same = true, offered = "same")
        b.visits.friendNow(id).asks shouldBe listOf(swap)
        b.visits.answer(swap, same = true, offered = "same")
        b.visits.answer(swap, same = false, offered = "same")
        b.visits.friendNow(id).let {
            it.asks.shouldBeEmpty()
            it.changes shouldBe listOf(swap)
        }
        a.visits.answer(skip, same = false, offered = "none")
        a.visits.friendNow(id).asks shouldBe listOf(other)

        c.visits.friendNow(id) shouldBe nobody(over = true)
        refused { c.visits.sendProgress(id, Progress(GymState.SET)) } shouldBe "no_visit"
        refused { c.visits.sendChanges(id, listOf(GymChange(uuid(), ChangeKind.SKIP, "leg_press_45"))) } shouldBe "visit_closed"

        a.visits.sendProgress(id, Progress(GymState.DONE))
        b.visits.friendNow(id).let { it.progress shouldBe Progress(GymState.DONE); it.over shouldBe false }
        b.visits.sendProgress(id, Progress(GymState.DONE))
        a.visits.friendNow(id) shouldBe nobody(over = true)
        a.see(id).visit.state shouldBe VisitState.DONE
        refused { a.visits.sendProgress(id, Progress(GymState.SET)) } shouldBe "visit_closed"
    }

    private fun nobody(over: Boolean) = FriendNow(null, null, emptyList(), emptySet(), emptySet(), over)

    companion object {
        private const val MINUTE = 60_000L

        fun input(vararg wish: String) = VisitInput(
            TogetherSide("1.0.10", mapOf("quads" to "improve"), mapOf("quads" to 6.0), setOf("leg_press_45"), 4.0, 5.0, 1.0, 60.0, wish = wish.toSortedSet()), setOf("cable_station"),
        )

        private fun lane(type: SessionType, slug: String) = TogetherLane(type, null, "Legs", 0.8, listOf(TogetherStep(slug, 3, 300.0, 900.0, Closeness.SAME, 0)))
        val PLAN = TogetherPlan(
            lane(SessionType.LEGS, "leg_press_45"), lane(SessionType.PULL_LEGS, "leg_press_45"), 3.2, 60.0,
            sortedMapOf(Closeness.SAME to 600.0, Closeness.STATION to 0.0, Closeness.NEAR to 0.0, Closeness.APART to 0.0),
        )
    }
}
