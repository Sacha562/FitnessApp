package dev.fitnessapp.app.ui.live

import dev.fitnessapp.algo.challenge.materialize.RuleApplication
import dev.fitnessapp.data.db.entity.SessionExerciseEntity
import dev.fitnessapp.data.db.entity.SetLogEntity
import dev.fitnessapp.data.repo.CatalogRepository
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

/** D156: the in-session rule line belongs to its item and goes once that item has no working sets left. */
class RuleLineScopeTest {
    private val ex = CatalogRepository.bundled().exercises.first()

    private fun item(id: String, planned: Int?, done: Int, status: String = "active") = ExerciseItem(
        SessionExerciseEntity(
            id = id, user_id = "u", client_updated_at = 0L, device_id = "d", app_version = "t", session_id = "s",
            block_id = "b", exercise_id = "e", position = 0L, origin = "user", status = status, load_mode = "external",
            progression_mode = "double", rep_scheme = "straight", planned_sets = planned,
        ),
        ex,
        List(done) { i ->
            SetLogEntity(
                id = "$id-$i", user_id = "u", client_updated_at = 0L, device_id = "d", app_version = "t", session_id = "s",
                session_exercise_id = id, exercise_id = "e", set_index = i + 1, load_mode = "external", completed_at = 0L,
            )
        },
    )

    private val line = RuleLine(
        "h90", RuleApplication("ins.h90.fail", "A", null, "suggest", field = "assistPin", from = "20", to = "25"),
        "Rule: pin 20 → 25 · Hold under 6 s: +5 lb on the pin for the remaining rounds.", 0L,
    )

    @Test
    fun `shows only on its own item's card`() {
        LiveSessionViewModel.ruleLineShows(line, "h90") shouldBe true
        LiveSessionViewModel.ruleLineShows(line, "row") shouldBe false
        LiveSessionViewModel.ruleLineShows(line, null) shouldBe false
    }

    @Test
    fun `stays while the item has rounds left`() {
        LiveSessionViewModel.ruleLineLive(line, listOf(item("h90", planned = 3, done = 1), item("row", 3, 0, "pending"))) shouldBe true
        LiveSessionViewModel.ruleLineLive(line, listOf(item("h90", planned = 3, done = 2))) shouldBe true
    }

    @Test
    fun `goes once the item's last round is logged`() {
        LiveSessionViewModel.ruleLineLive(line, listOf(item("h90", planned = 3, done = 3), item("row", 3, 0, "pending"))) shouldBe false
    }

    @Test
    fun `goes when the item is ended, skipped or removed`() {
        LiveSessionViewModel.ruleLineLive(line, listOf(item("h90", planned = 3, done = 1, status = "ended"))) shouldBe false
        LiveSessionViewModel.ruleLineLive(line, listOf(item("h90", planned = 3, done = 1, status = "skipped"))) shouldBe false
        LiveSessionViewModel.ruleLineLive(line, listOf(item("row", 3, 0, "pending"))) shouldBe false
    }

    @Test
    fun `an item without a planned count keeps the line while open`() {
        LiveSessionViewModel.ruleLineLive(line, listOf(item("h90", planned = null, done = 4))) shouldBe true
    }
}
