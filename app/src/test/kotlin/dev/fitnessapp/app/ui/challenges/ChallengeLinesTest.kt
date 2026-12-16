package dev.fitnessapp.app.ui.challenges

import dev.fitnessapp.algo.challenge.materialize.LogMode
import dev.fitnessapp.algo.challenge.materialize.PlannedItem
import dev.fitnessapp.algo.challenge.materialize.PlannedRow
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import java.math.BigDecimal

/** The detail line of a planned challenge item (UX 14.8 step 3, CHALLENGE_ENGINE 9.4). */
class ChallengeLinesTest {
    private fun item(rows: List<PlannedRow>) = PlannedItem(
        key = "top", exerciseKey = "oa_top_hold_machine", catalogSlug = "oa_top_hold_machine", name = mapOf("en" to "One-arm top hold (machine)"),
        role = "main", status = "planned", rows = rows, progressionMode = "rule",
    )

    private fun row(side: String, round: Int, hold: String? = null, holdMax: String? = null, pin: String? = null, attempts: Int) = PlannedRow(
        side = side, setKind = "working", setIndex = round, pairIndex = round, targetHoldS = hold?.let(::BigDecimal), targetHoldMaxS = holdMax?.let(::BigDecimal),
        pin = pin?.let(::BigDecimal), attempts = attempts, restS = 90, logMode = LogMode.HOLD_CHIPS,
    )

    @Test
    fun `D158 rounds of assisted holds name the holds, the aim and the pin`() {
        val rows = (1..2).flatMap { r -> listOf(row("L", r, "5", "8", "20", 2), row("R", r, "5", "8", "20", 2)) }
        ChallengeLines.detailOf(item(rows)) shouldBe "2 rounds × 2 holds 5-8 s · pin 20 lb"
    }

    @Test
    fun `rounds without a target stay tries`() {
        val rows = (1..2).flatMap { r -> listOf(row("L", r, attempts = 4), row("R", r, attempts = 4)) }
        ChallengeLines.detailOf(item(rows)) shouldBe "2 rounds × 4 tries"
    }
}
