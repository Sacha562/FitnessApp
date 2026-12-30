package dev.fitnessapp.app.ui.challenges

import dev.fitnessapp.algo.challenge.enrollment.ChallengeEvent
import dev.fitnessapp.algo.challenge.enrollment.EnrollmentFold
import dev.fitnessapp.algo.challenge.enrollment.EventPayload
import dev.fitnessapp.algo.challenge.enrollment.EventTypes
import dev.fitnessapp.algo.challenge.enrollment.ImportBlock
import dev.fitnessapp.algo.challenge.fitexpr.QV
import dev.fitnessapp.algo.challenge.fitexpr.Values
import dev.fitnessapp.algo.core.params.ParamView
import dev.fitnessapp.app.AppContainer
import dev.fitnessapp.data.challenge.ChallengeLibrary
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import java.math.BigDecimal
import java.time.Instant
import java.time.LocalDate
import java.util.TreeMap
import java.util.UUID

/** What "Correct a value" offers (UX 14.2). */
class CorrectTargetsTest {
    private fun resource(path: String): String =
        requireNotNull(javaClass.getResource("/fitness/$path")) { "missing $path" }.readText(Charsets.UTF_8)

    private val params = ParamView.fromParamsFile(resource("params/default-params-${AppContainer.PARAMS_VERSION}.json"))
    private val def = ChallengeLibrary(params, 5, ::resource).load(resource("challenges/oap.challenge.v1.json")).orThrow()

    private val state = EnrollmentFold.fold(
        def, params,
        listOf(
            ChallengeEvent(
                UUID.fromString("00000000-0000-4000-8000-000000000001"), EventTypes.CREATED, Instant.parse("2026-12-01T11:00:00Z"), LocalDate.parse("2026-12-01"),
                EventPayload.Created(
                    UUID.fromString("00000000-0000-4000-8000-000000000002"), sortedMapOf(),
                    TreeMap(mapOf("bw" to Values.mass("71"), "wpu3rmAdded" to Values.mass("32.5"), "bwMaxReps" to Values.int(18), "anchorLoad" to Values.mass("20"), "pinA" to Values.pin("40"), "pinC" to Values.pin("50"), "pinHold90" to Values.pin("35"))),
                    ImportBlock(phase = 1, blockIndex = 1, blockWeek = 2, mode = "normal", weekOrdinal = 7), def.version, def.jcsSha256,
                ),
            ),
        ),
    ).state

    @Test
    fun `D177 the Pallof load can be corrected, one stack step at a time, and shows its lb`() {
        val t = correctTargets(def, state).single { it.target == "pallofKg" }
        t.label shouldBe "Pallof press"
        shown(t, t.current) shouldBe "11.34 kg (25 lb)"
        val up = (t.current as QV).let { QV(it.dim, it.v.add(t.step)) }
        up.v.compareTo(BigDecimal("13.61")) shouldBe 0
        shown(t, up) shouldBe "13.61 kg (30 lb)"
    }

    @Test
    fun `a belt load keeps its 2,5 kg step and shows no lb`() {
        val t = correctTargets(def, state).single { it.target == "wpuC" }
        t.step!!.compareTo(BigDecimal("2.5")) shouldBe 0
        t.stackLb shouldBe false
    }
}
