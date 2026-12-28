package dev.fitnessapp.app.uidet

import dev.fitnessapp.algo.planning.allocator.SessionType
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

/** The names of general sessions (UX 9.5, D166). */
class SessionNamesTest {
    @Test
    fun `every mix of the four parts has its own name`() {
        val mixes = (1..15).map { bits -> SessionNames.PARTS.filterIndexed { n, _ -> bits shr n and 1 == 1 }.toSet() }
        mixes.map(SessionNames::mix).toSet().size shouldBe 15
        SessionNames.mix(setOf("LEGS")) shouldBe "Legs"
        SessionNames.mix(setOf("PULL", "LEGS")) shouldBe "Legs + pull"
        SessionNames.mix(setOf("PUSH", "PULL")) shouldBe "Upper body"
        SessionNames.mix(setOf("PUSH", "PULL", "CORE")) shouldBe "Upper body + core"
        SessionNames.mix(setOf("PUSH", "PULL", "LEGS")) shouldBe "Full body"
        SessionNames.mix(setOf("CORE")) shouldBe "Core"
        SessionNames.mix(emptySet()) shouldBe ""
    }

    @Test
    fun `the engine's types and labels use the same names`() {
        SessionNames.type(SessionType.FULL) shouldBe "Full body"
        SessionNames.type(SessionType.PUSH_LEGS.code) shouldBe "Legs + push"
        SessionNames.type("nonsense").shouldBeNull()
        SessionNames.label("Legs + push + pull") shouldBe "Full body"
        SessionNames.label("Legs + push + rear delts") shouldBe "Legs + push + rear delts"
        SessionNames.inline("Upper body") shouldBe "upper body"
    }

    @Test
    fun `a logged session is named after its slot or its families`() {
        SessionNames.logged("A", listOf("pull")) shouldBe "Session A"
        SessionNames.logged("TEST", emptyList()) shouldBe "Test day"
        SessionNames.logged(null, listOf("push", "legs", "core")) shouldBe "Legs + push + core"
        SessionNames.logged(null, listOf("full")) shouldBe "Full body"
        SessionNames.logged(null, emptyList()) shouldBe "Gym session"
    }
}
