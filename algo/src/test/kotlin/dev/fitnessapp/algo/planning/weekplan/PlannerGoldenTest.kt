package dev.fitnessapp.algo.planning.weekplan

import io.kotest.matchers.shouldBe
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import org.junit.jupiter.api.Test
import java.io.File

/**
 * The week planner, Today and the allocator still give the answers they were recorded with. The file was first written by
 * the planner from before it was made fast, and again when each plan got its own sessions' readiness (D168).
 * `gradlew :algo:test -PupdateGoldens` rewrites it when behaviour changes on purpose; the diff is reviewed in git.
 * Weeks 4, 14, 41 and 67 hold a planned gym event that cannot be trained and had no plan before D167.
 */
class PlannerGoldenTest {
    private val file = File(requireNotNull(System.getProperty("fitness.repoRoot")) { "fitness.repoRoot not set" }, "fixtures/golden/planner/generated-weeks.json")
    private val pretty = Json { prettyPrint = true }

    @Test
    fun `generated weeks have the recorded plans`() {
        val actual = PlannerGolden.build()
        if (System.getProperty("fitness.updateGoldens") == "true") {
            file.parentFile.mkdirs()
            file.writeText(pretty.encodeToString(JsonObject.serializer(), actual) + "\n", Charsets.UTF_8)
            return
        }
        val expected = Json.parseToJsonElement(file.readText(Charsets.UTF_8)).jsonObject
        val weeks = expected.getValue("weeks").jsonArray
        actual.getValue("weeks").jsonArray.forEachIndexed { i, week -> week shouldBe weeks[i] }
        actual shouldBe expected
    }
}
