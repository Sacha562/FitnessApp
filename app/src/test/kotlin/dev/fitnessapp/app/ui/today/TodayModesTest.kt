package dev.fitnessapp.app.ui.today

import dev.fitnessapp.algo.EngineVersion
import dev.fitnessapp.algo.challenge.cds.Cds
import dev.fitnessapp.algo.challenge.cds.Modes
import dev.fitnessapp.algo.challenge.cds.ValidationContext
import dev.fitnessapp.algo.challenge.fitexpr.FitExprLimits
import dev.fitnessapp.algo.core.params.ParamView
import dev.fitnessapp.app.uidet.PillTone
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

/** The mode pill and note come from the definition's modes, never from the challenge's id (D166). */
class TodayModesTest {
    private fun resource(path: String) = requireNotNull(javaClass.getResource("/fitness/$path")).readText(Charsets.UTF_8)
    private val params = ParamView.fromParamsFile(resource("params/default-params-1.0.10.json"))
    private val def by lazy {
        Cds.load(
            resource("challenges/oap.challenge.v1.json"),
            ValidationContext.fromTexts(
                resource("catalog/catalog-1.0.10.json"), resource("reference/muscle_groups.json"), resource("reference/muscle_regions.json"),
                resource("reference/metric_defs.json"), resource("reference/reason_codes.json"), resource("reference/equipment_types.json"),
                resource("reference/body_regions.json"), resource("reference/symptom_codes.json"), FitExprLimits.from(params), 5,
                EngineVersion.ENGINE_VERSION, params.int("challenge.eca.max_conditional_nesting"),
            ),
        ).orThrow()
    }

    @Test
    fun `each mode has its pill`() {
        TodayModes.pill(Modes.NORMAL).shouldBeNull()
        TodayModes.pill(Modes.DELOAD)?.text shouldBe "Deload week"
        TodayModes.pill(Modes.INJURY)?.tone shouldBe PillTone.SAFETY
    }

    @Test
    fun `a deload says what it changes and the normal mode says nothing`() {
        TodayModes.note(def, Modes.DELOAD) shouldBe "Half the sets, same weights."
        TodayModes.note(def, Modes.NORMAL).shouldBeNull()
        TodayModes.note(def, Modes.INJURY).shouldBeNull()
    }
}
