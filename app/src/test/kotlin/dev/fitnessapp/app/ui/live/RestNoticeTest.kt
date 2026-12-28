package dev.fitnessapp.app.ui.live

import dev.fitnessapp.algo.challenge.cds.ProtectedWindowSpec
import dev.fitnessapp.algo.prescription.warnings.Severity
import dev.fitnessapp.algo.prescription.warnings.WindowHit
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

/** D103, D164: a rule about training at all gives one notice for the session and none per exercise. */
class RestNoticeTest {
    private val beforeA = WindowHit("pw.beforeA", listOf("lats"), listOf("brachialis"), listOf("grip_heavy"), allGym = false)
    private val beforeTest = WindowHit("pw.beforeBT", emptyList(), emptyList(), emptyList(), allGym = true)
    private val specs = mapOf(
        "pw.beforeBT" to ProtectedWindowSpec("pw.beforeBT", "before", listOf("TEST"), 24, "hard", scope = "all_gym", tag = "D"),
    )

    @Test
    fun `the day before a test gives one notice on the session`() {
        // The day rule and the 24 h window hold together on the afternoon before a test.
        val (w, text) = ChallengeConstraints.restNotice("s1", true, listOf("TEST"), listOf(beforeTest), specs)!!
        w.ruleId shouldBe "WE-S4"
        w.severity shouldBe Severity.SAFETY
        w.entity shouldBe "session:s1"
        text shouldBe "No gym session the day before a test day."
    }

    @Test
    fun `the morning of a test falls in the window and gives the same single notice`() {
        val (w, text) = ChallengeConstraints.restNotice("s1", false, emptyList(), listOf(beforeA, beforeTest), specs)!!
        w.entity shouldBe "session:s1"
        w.suggestion shouldBe "rule_override:pw.beforeBT"
        text shouldBe "No gym training within 24 h before a test day."
    }

    @Test
    fun `an all-gym window is never checked per exercise`() {
        ChallengeConstraints.exerciseWindows(listOf(beforeA, beforeTest)) shouldBe listOf(beforeA)
    }

    @Test
    fun `no notice on another day`() {
        ChallengeConstraints.restNotice("s1", false, emptyList(), listOf(beforeA), specs) shouldBe null
    }

    @Test
    fun `an older definition names its own slots`() {
        ChallengeConstraints.restNotice("s1", true, listOf("B", "TEST"), emptyList(), specs)!!.second shouldBe
            "No gym session the day before session B or a test day."
    }
}
