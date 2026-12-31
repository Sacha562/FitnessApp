package dev.fitnessapp.app.uidet

import dev.fitnessapp.algo.planning.together.Closeness.APART
import dev.fitnessapp.algo.planning.together.Closeness.NEAR
import dev.fitnessapp.algo.planning.together.Closeness.SAME
import dev.fitnessapp.algo.planning.together.Closeness.STATION
import dev.fitnessapp.app.ui.together.PlanCases
import dev.fitnessapp.app.ui.together.PlanCases.lane
import dev.fitnessapp.app.ui.together.PlanCases.step
import dev.fitnessapp.data.together.ChangeKind
import dev.fitnessapp.data.together.GymChange
import dev.fitnessapp.data.together.GymState
import dev.fitnessapp.data.together.Progress
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

/** The friend in the live session (UX 28.7, D174). */
class UiGymTest {
    private fun names(slug: String) = PlanCases.catalog.exercise(slug)?.nameEn

    private fun line(theirs: Progress?, mine: String? = "bench_press_barbell", resting: Boolean = false, news: News = News.FRESH, at: String? = "18:15") =
        UiGym.line(GymNow("Sanne", mine, resting, theirs, news, at), ::names, PlanCases.places)

    private fun swap(from: String, to: String, id: String = "$from-$to") = GymChange(id, ChangeKind.SWAP, from, to)
    private fun skip(from: String) = GymChange("skip-$from", ChangeKind.SKIP, from)

    @Test
    fun `what the friend does now`() {
        line(Progress(GymState.SET, "cable_crunch", 1, 3), mine = "triceps_pushdown_rope") shouldBe FriendLine("Sanne is doing set 1 now", "Kneeling cable crunch, set 1 of 3", STATION)
        line(Progress(GymState.SET, "bench_press_barbell", 2, 3)) shouldBe FriendLine("Sanne is doing set 2 now", "Bench press, set 2 of 3", SAME)
        line(Progress(GymState.WARMUP, "triceps_pushdown_rope")) shouldBe FriendLine("Sanne is warming up", "Triceps pushdown (rope)", NEAR.takeIf { it == PlanCases.places.closeness("bench_press_barbell", "triceps_pushdown_rope") } ?: APART)
        line(Progress(GymState.DONE)) shouldBe FriendLine("Sanne is done", "Your own session goes on.")
        line(null) shouldBe FriendLine("Sanne has not started yet", "You can begin on your own.")
        line(null, news = News.NONE) shouldBe FriendLine("With Sanne", "Their progress shows here.")
    }

    @Test
    fun `it is the user's turn while the friend rests on the same equipment`() {
        val rests = Progress(GymState.REST, "bench_press_barbell", 2, 3)
        line(rests) shouldBe FriendLine("Your turn", "Sanne is resting after set 2", SAME)
        line(Progress(GymState.REST, "cable_crunch", 1, 3), mine = "triceps_pushdown_rope") shouldBe FriendLine("Your turn", "Sanne is resting after set 1", STATION)
        // Both rest, or nobody waits for the other.
        line(rests, resting = true) shouldBe FriendLine("Sanne is resting after set 2", "Bench press, set 2 of 3", SAME)
        line(rests, mine = "leg_press_45").title shouldBe "Sanne is resting after set 2"
    }

    @Test
    fun `an exercise this phone does not know has no name`() {
        // The friend made it themself: its name is theirs alone.
        line(Progress(GymState.SET, null, 1, 3)) shouldBe FriendLine("Sanne is doing set 1 now", "An exercise of their own, set 1 of 3", APART)
        // Their app is newer.
        line(Progress(GymState.SET, "moon_press", 1, 3)) shouldBe FriendLine("Sanne is doing set 1 now", "Another exercise, set 1 of 3", APART)
        // Another version of the app may leave the numbers out.
        line(Progress(GymState.SET, "leg_press_45")).let { it.title to it.detail } shouldBe ("Sanne is doing a set now" to "45\u00B0 leg press")
        line(Progress(GymState.REST, "bench_press_barbell")).let { it.title to it.detail } shouldBe ("Your turn" to "Sanne is resting")
        line(Progress(GymState.SET, "bench_press_barbell", 1, 3), mine = null).closeness shouldBe APART
    }

    @Test
    fun `without news it says when the last was`() {
        val p = Progress(GymState.SET, "bench_press_barbell", 2, 3)
        line(p, news = News.CUT_OFF) shouldBe FriendLine("No connection to Sanne", "Set 2 of bench press at 18:15. Your own session goes on.", live = false)
        line(p.copy(state = GymState.REST), news = News.OLD) shouldBe FriendLine("No news from Sanne", "Set 2 of bench press at 18:15. Your own session goes on.", live = false)
        line(Progress(GymState.WARMUP, "bench_press_barbell"), news = News.OLD).detail shouldBe "Bench press at 18:15. Your own session goes on."
        line(null, news = News.CUT_OFF) shouldBe FriendLine("No connection to Sanne", "Your own session goes on.", live = false)
        // Somebody who has not started or is done has nothing new to tell.
        line(null, news = News.OLD).title shouldBe "Sanne has not started yet"
        line(Progress(GymState.DONE), news = News.CUT_OFF).title shouldBe "Sanne is done"
    }

    @Test
    fun `the next exercise tells how close the friend will be`() {
        val mine = lane(
            step("bench_press_barbell", 3, 5.0, 17.0), step("leg_extension", 3, 17.5, 26.0), step("triceps_pushdown_rope", 3, 26.5, 35.5), step("db_lateral_raise", 2, 36.0, 42.0),
            step("cable_curl", 3, 42.5, 50.0),
        )
        val theirs = lane(
            step("bench_press_barbell", 3, 5.0, 17.0), step("leg_extension", 3, 17.5, 26.0), step("cable_crunch", 3, 26.5, 35.5), step("db_lateral_raise", 2, 36.0, 42.0),
        )
        fun next(now: String, planned: String = now, changed: List<GymChange> = emptyList()) = UiGym.next("It", now, planned, mine, theirs, changed, PlanCases.places)
        next("leg_extension") shouldBe NextUp("It", SAME)
        next("triceps_pushdown_rope") shouldBe NextUp("It", STATION)
        // Sanne is done by then.
        next("cable_curl") shouldBe NextUp("It", null)
        // The user does something else than planned, or something that nobody planned.
        next("cable_curl", planned = "triceps_pushdown_rope") shouldBe NextUp("It", STATION)
        next("leg_press_45").shouldBeNull()
        // What Sanne changed counts, also when they changed it twice.
        next("triceps_pushdown_rope", changed = listOf(swap("cable_crunch", "plank"), swap("plank", "triceps_pushdown_rope"))) shouldBe NextUp("It", SAME)
        next("leg_extension", changed = listOf(skip("leg_extension"))) shouldBe NextUp("It", null)
        next("leg_extension", changed = listOf(swap("leg_extension", GymChange.OWN))) shouldBe NextUp("It", APART)
        // A challenge session has a warm-up that nobody waits for.
        UiGym.next("It", "scap_pull_bar", "scap_pull_bar", lane(step("scap_pull_bar", 2, 0.0, 5.0, warmup = true)), theirs, emptyList(), PlanCases.places).shouldBeNull()
    }

    @Test
    fun `an exercise changed more than once counts with what came out of it`() {
        fun came(vararg c: GymChange) = UiGym.changes(c.toList()).map { it.from to it.to }
        came() .shouldBeEmpty()
        came(swap("a", "b"), swap("c", "d")) shouldBe listOf("a" to "b", "c" to "d")
        came(swap("a", "b"), swap("b", "c")) shouldBe listOf("a" to "c")
        came(swap("a", "b"), swap("b", "a")) shouldBe listOf("a" to "a")
        came(swap("a", "b"), skip("c"), skip("b")) shouldBe listOf("a" to null, "c" to null)
        came(swap("a", GymChange.OWN), swap(GymChange.OWN, "b")) shouldBe listOf("a" to "b")
        UiGym.changes(listOf(swap("a", "b"), skip("x"), swap("b", "c")))[0].changes.map { it.id } shouldBe listOf("a-b", "b-c")
    }

    @Test
    fun `the question names what the friend did and what the user could do`() {
        fun ask(from: String, to: String, offer: String, station: String? = null) =
            UiGym.swap("Sanne", UiGym.changes(listOf(swap(from, to))).single(), "row", offer, ::names, station).let { listOf(it.offered, it.title, it.text, it.yes, it.no) }
        ask("bench_press_barbell", "machine_chest_press", "machine_chest_press") shouldBe
            listOf("same", "Sanne swapped bench press for the chest press machine", "Do the same? It suits you as well.", "Do the same", "Keep bench press")
        ask("triceps_pushdown_rope", "cable_crunch", "cable_curl", "Cable station (dual)") shouldBe
            listOf("beside", "Sanne swapped triceps pushdown (rope) for kneeling cable crunch", "You could do cable curl on the same cable station.", "Do cable curl", "Keep triceps pushdown (rope)")

        fun skips(vararg slugs: String) = UiGym.skip("Sanne", UiGym.changes(slugs.map(::skip)), slugs.toList(), slugs.map { names(it)!! })
        skips("bench_press_barbell").let {
            listOf(it.title, it.text, it.yes, it.no) shouldBe listOf("Sanne skips bench press", "Skip it too?", "Skip it too", "Keep bench press")
            it.to.shouldBeNull()
        }
        skips("bench_press_barbell", "bulgarian_split_squat_db", "machine_chest_press").let {
            listOf(it.title, it.text, it.yes, it.no) shouldBe
                listOf("Sanne skips bench press, Bulgarian split squat and the chest press machine", "Skip them too?", "Skip them too", "Keep them")
            it.rows.size shouldBe 3
            it.changes.size shouldBe 3
        }
    }

    @Test
    fun `the question is a notification while the phone is put away`() {
        fun swapped(offer: String, station: String? = null) =
            UiGym.notice("Sanne", UiGym.swap("Sanne", UiGym.changes(listOf(swap("bench_press_barbell", "machine_chest_press"))).single(), "row", offer, ::names, station))
        swapped("machine_chest_press") shouldBe ("Sanne swapped an exercise" to "Sanne swapped bench press for the chest press machine. Do the same? It suits you as well.")
        swapped("db_bench_press") shouldBe ("Sanne swapped an exercise" to "Sanne swapped bench press for the chest press machine. You could do ${Words.the(names("db_bench_press")!!)} right beside them.")

        fun skipped(vararg slugs: String, friend: String = "Sanne") =
            UiGym.notice(friend, UiGym.skip(friend, UiGym.changes(slugs.map(::skip)), slugs.toList(), slugs.map { names(it)!! }))
        skipped("bench_press_barbell") shouldBe ("Sanne skips an exercise" to "Sanne skips bench press. Skip it too?")
        skipped("bench_press_barbell", "leg_extension") shouldBe ("Sanne skips 2 exercises" to "Sanne skips bench press and leg extension. Skip them too?")
        // Their name has not arrived yet.
        skipped("bench_press_barbell", friend = "your friend") shouldBe ("Your friend skips an exercise" to "Your friend skips bench press. Skip it too?")
        UiGym.line(GymNow("your friend", null, false, Progress(GymState.REST, "leg_extension", 1, 3), News.FRESH), ::names, PlanCases.places).title shouldBe "Your friend is resting after set 1"
        UiGym.line(GymNow("your friend", null, false, null, News.FRESH), ::names, PlanCases.places).title shouldBe "Your friend has not started yet"
    }

    @Test
    fun `the friend hears of a change only when they do that exercise too`() {
        val theirs = lane(
            step("bench_press_barbell", 3, 5.0, 17.0), step("leg_extension", 3, 17.5, 26.0), step("scap_pull_bar", 2, 26.5, 30.0, warmup = true),
            step("plank", 2, 30.0, 35.0, key = "core", name = "Core"), step(null, 2, 35.0, 40.0),
        )
        fun concerns(vararg mine: GymChange, changed: List<GymChange> = emptyList()) = UiGym.concerns(mine.toList(), theirs, changed)
        concerns(swap("bench_press_barbell", "db_bench_press")) shouldBe true
        concerns(skip("leg_extension")) shouldBe true
        concerns(skip("cable_curl"), skip("leg_extension")) shouldBe true
        concerns(skip("cable_curl")) shouldBe false
        // Their own challenge and its warm-up stay as they are.
        concerns(skip("plank")) shouldBe false
        concerns(skip("scap_pull_bar")) shouldBe false
        concerns(swap(GymChange.OWN, "plank")) shouldBe false
        // They do something else by now, or nothing in its place.
        concerns(skip("bench_press_barbell"), changed = listOf(swap("bench_press_barbell", "db_bench_press"))) shouldBe false
        concerns(skip("db_bench_press"), changed = listOf(swap("bench_press_barbell", "db_bench_press"))) shouldBe true
        concerns(skip("leg_extension"), changed = listOf(skip("leg_extension"))) shouldBe false
    }

    @Test
    fun `a question waits until no set is interrupted`() {
        val ask = UiGym.skip("Sanne", UiGym.changes(listOf(skip("bench_press_barbell"))), listOf("row"), listOf("Bench press"))
        fun may(resting: Boolean = false, holding: Boolean = false, undo: Boolean = false, current: String? = "other", touched: Boolean = false) = UiGym.mayAsk(ask, resting, holding, undo, current, touched)
        may() shouldBe false
        may(resting = true) shouldBe true
        // Its own exercise is about to begin.
        may(current = "row") shouldBe true
        may(current = "row", touched = true) shouldBe false
        may(resting = true, holding = true) shouldBe false
        // The question would cover the bar with Undo of the set that was just logged.
        may(resting = true, undo = true) shouldBe false
        may(current = "row", undo = true) shouldBe false
        may(current = null) shouldBe false
    }
}
