package dev.fitnessapp.app.ui.live

import dev.fitnessapp.algo.challenge.contract.ChallengeContract
import dev.fitnessapp.algo.prescription.warnings.WindowHit
import io.kotest.matchers.shouldBe
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.jupiter.api.Test
import java.util.UUID

/** What the user's own mix lifts in the live session, and what it never lifts (ALGORITHMS_PLANNING 7.10, D166). */
class OwnMixLiftTest {
    private val rules = Json.parseToJsonElement("""{"heavy_grip": {"groups": ["lats", "biceps", "forearms"], "minHardSets": 3}, "heavy_lower": {"groups": ["quads"], "minHardSets": 4}}""").jsonObject
    private val contract = ChallengeContract(
        UUID(0, 1), "sha", "2027-W01", "active", "injury", 1, 1, 1, 1, false, emptyList(), emptyList(), null, emptyList(), listOf("lats", "biceps", "forearms"),
        rules, listOf("heavy_grip"), listOf("unilateral_pull"), mapOf("elbow" to 2), null,
    )
    private val pull = WindowHit("pw.beforeA", listOf("lats", "biceps", "forearms"), emptyList(), emptyList(), false)
    private val test = WindowHit("pw.beforeBT", emptyList(), emptyList(), emptyList(), true)
    private val day = ChallengeConstraints.Day(contract, restDay = true, challengeDay = false, gapTags = listOf("heavy_grip", "unilateral_pull"), windows = listOf(pull, test), addOnSlot = null, slot = null)

    @Test
    fun `picking pull lifts its window and the gap day, but not the rest day, the safety tags or the all-gym window`() {
        val d = ChallengeConstraints.lifted(day, setOf("LEGS", "PULL"))
        d.windows shouldBe listOf(test)
        d.gapDay shouldBe false
        d.gapTags shouldBe listOf("heavy_grip")
        d.restDay shouldBe true
        d.contract.forbiddenExerciseTags shouldBe listOf("unilateral_pull")
        d.contract.jointFlags shouldBe mapOf("elbow" to 2)
    }

    @Test
    fun `a mix without pull lifts nothing`() {
        val d = ChallengeConstraints.lifted(day, setOf("LEGS", "PUSH", "CORE"))
        d.windows shouldBe listOf(pull, test)
        d.gapDay shouldBe true
        d.gapTags shouldBe listOf("heavy_grip", "unilateral_pull")
    }
}
