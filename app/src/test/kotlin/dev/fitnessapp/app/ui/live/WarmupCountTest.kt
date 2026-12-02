package dev.fitnessapp.app.ui.live

import dev.fitnessapp.data.db.entity.SessionExerciseEntity
import dev.fitnessapp.data.db.entity.SetLogEntity
import dev.fitnessapp.data.engine.Prescription
import dev.fitnessapp.data.engine.WarmupTarget
import dev.fitnessapp.data.repo.CatalogRepository
import io.kotest.matchers.shouldBe
import kotlinx.serialization.json.JsonObject
import org.junit.jupiter.api.Test

/** D135: "Warm-up i of n" counts only the planned warm-ups that still follow the load on the card. */
class WarmupCountTest {
    private val ex = CatalogRepository.bundled().exercises.first()

    // Leg press, 1 December 2026: 20 kg x 8 and 70 kg x 3 on a 75.7 kg sled.
    private val rx = Prescription(
        recommendationId = "r", sessionExerciseId = "se", mode = "model", probe = false, sets = emptyList(),
        warmup = listOf(WarmupTarget(95.7, 8, 45.0, false), WarmupTarget(145.7, 3, 90.0, false)),
        rLo = 8, rHi = 10, qStar = 1.0, mUse = null, steps = emptyList(), moduleVersion = "1.2.0", paramsHash = "h",
        outputs = JsonObject(emptyMap()), trace = JsonObject(emptyMap()), inputs = null,
    )

    private fun item(warmupsKg: List<Double>) = ExerciseItem(
        SessionExerciseEntity(
            id = "se", user_id = "u", client_updated_at = 0L, device_id = "d", app_version = "t", session_id = "s",
            block_id = "b", exercise_id = "e", position = 0L, origin = "planner", status = "active", load_mode = "external",
            progression_mode = "none", rep_scheme = "range", planned_sets = 3,
        ),
        ex,
        warmupsKg.mapIndexed { i, w ->
            SetLogEntity(
                id = "w$i", user_id = "u", client_updated_at = 0L, device_id = "d", app_version = "t", session_id = "s",
                session_exercise_id = "se", exercise_id = "e", set_index = i + 1, set_kind = "warmup", load_mode = "external",
                effective_load_kg = Math.round(w * 100), completed_at = 0L,
            )
        },
        rx = rx,
    )

    @Test
    fun `a card heavier than the last planned warm-up is the only one`() {
        item(emptyList()).warmupsLeftWith(155.7) shouldBe 1
    }

    @Test
    fun `a card at the planned load keeps the warm-ups after it`() {
        item(emptyList()).warmupsLeftWith(95.7) shouldBe 2
        item(emptyList()).warmupsLeftWith(null) shouldBe 2
    }

    @Test
    fun `after the first warm-up the card counts the one left`() {
        item(listOf(95.7)).warmupsLeftWith(145.7) shouldBe 1
        item(listOf(155.7)).warmupsLeftWith(null) shouldBe 0
    }
}
