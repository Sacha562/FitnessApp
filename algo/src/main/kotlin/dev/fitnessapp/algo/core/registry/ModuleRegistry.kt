package dev.fitnessapp.algo.core.registry

/** Registry module id (E49), e.g. "rx" or "calendar.classify". */
@JvmInline
value class ModuleId(val value: String) {
    init {
        require(PATTERN.matches(value)) { "invalid module id: $value" }
    }

    override fun toString(): String = value

    private companion object {
        val PATTERN = Regex("^[a-z]+(\\.[a-z]+)*$")
    }
}

data class SemVer(val major: Int, val minor: Int, val patch: Int) : Comparable<SemVer> {
    init {
        require(major >= 0 && minor >= 0 && patch >= 0) { "negative semver part" }
    }

    override fun compareTo(other: SemVer): Int =
        compareValuesBy(this, other, SemVer::major, SemVer::minor, SemVer::patch)

    override fun toString(): String = "$major.$minor.$patch"

    companion object {
        private val PATTERN = Regex("^(0|[1-9][0-9]*)\\.(0|[1-9][0-9]*)\\.(0|[1-9][0-9]*)$")

        fun parse(text: String): SemVer {
            val m = requireNotNull(PATTERN.matchEntire(text)) { "invalid semver: $text" }
            return SemVer(m.groupValues[1].toInt(), m.groupValues[2].toInt(), m.groupValues[3].toInt())
        }
    }
}

/** Rendered `id@semver`, e.g. "rx@1.0.0" (C30). */
data class ModuleRef(val id: ModuleId, val version: SemVer) {
    override fun toString(): String = "$id@$version"
}

enum class Layer { CORE, CHALLENGE, ACCOUNTING, ESTIMATION, TARGETS, PLANNING, SELECTION, PRESCRIPTION, UI, OFFLINE }

/**
 * The 52 registry modules (DATA_MODEL 9.1.9, C30). Every module starts at 1.0.0; a module's version moves
 * here ([BUMPED]) when its behaviour changes (ALGORITHMS.md A7), together with ENGINE_VERSION.
 */
object ModuleRegistry {
    data class Entry(val ref: ModuleRef, val layer: Layer)

    private val V1 = SemVer(1, 0, 0)

    /**
     * Modules past 1.0.0 (ALGORITHMS.md A7): structured test protocols (D36, ENGINE_VERSION 1.1.0) and a slot that goes
     * first in its week (D38, ENGINE_VERSION 1.2.0); the setup's decisions fold with the creation (D40, ENGINE_VERSION 1.3.0); the comparison baseline per measurement (D41, ENGINE_VERSION 1.4.0); train now tries every slot not done yet, at any time of day (D42, ENGINE_VERSION 1.5.0); definition updates of a running enrollment (D44, ENGINE_VERSION 1.6.0); a creation that corrects the imported earlier tests (D48, ENGINE_VERSION 1.7.0); REST-1's modifiers, pair and superset rests, readout and adaptation (M3.3, ENGINE_VERSION 1.8.0); the rest multiplier, also in RX-1's inputs (D50, ENGINE_VERSION 1.9.0); no WE-V1 in a deload week (D61, ENGINE_VERSION 1.10.0); SUB-1's "Do {k} now" in ORD-1 order with busy stations ranked last (D62, ENGINE_VERSION 1.11.0); a plate-loaded machine's own mass counted outside the shown load (D68, ENGINE_VERSION 1.12.0); the next set's target refitted to the last set and the actual rest, and RANGE rep proposals across the whole range (D69, ENGINE_VERSION 1.13.0); the re-entry reason names the group with the most direct sets, shown as "Lighter start for {group}" (D71, ENGINE_VERSION 1.14.0); H6 and H1 see the previous week's general sessions (D74, ENGINE_VERSION 1.15.0); no free slot is a soft rest with options from now (D76, ENGINE_VERSION 1.16.0); a free day's start chosen among candidates every START_STEP_MIN (D77, ENGINE_VERSION 1.17.0); each Today option carries its week's later sessions (D78, ENGINE_VERSION 1.18.0); the allocator's time fit prices the sets done after the transforms (D79, ENGINE_VERSION 1.19.0); WE-P12 suggests the dip belt on a bodyweight lift past the ladder's top (D80, ENGINE_VERSION 1.20.0); session builds take the mesocycle's main lifts, consistency set and rotated-out accessories (D86, ENGINE_VERSION 1.21.0); TIME-1 calibrates the rest ratio and the changeover from the user's sessions, and ORD-1's superset time takes the rest ratio (D93, ENGINE_VERSION 1.22.0); a logged RIR 0 on a high-risk lift raises no WE-S1 notice (D96, ENGINE_VERSION 1.23.0); AUTO-1 proposals follow the triggering evidence and a safety drop after easier sets needs the last set's own capacity to agree (D97, ENGINE_VERSION 1.24.0); a skip goal is not a priority: ELIG-1 removes only exercises for skip groups alone and SEL-1 charges a light penalty for direct work on them (D99, ENGINE_VERSION 1.25.0); warm-ups prefill from last time (D105) and WARMUP-1 takes a coarser warm-up grid and the user's warm-up count (D106, ENGINE_VERSION 1.26.0); AUTO-1's fatigue stop needs the last set to fall short of its plan and judges by that set's own capacity (D121, ENGINE_VERSION 1.27.0); an `anyOf` exercise choice adds the catalog exercises of its `where` filter (D122, ENGINE_VERSION 1.28.0); SSE-1 widens its level variance after two sessions in a row beyond the drift gate on the same side (D123, ENGINE_VERSION 1.29.0); the rest refit goes to a lighter load when even r_lo misses the aim, and DOUBLE restarts its ladder after planned sets below its load (D129, ENGINE_VERSION 1.30.0); no WE-P4 on prehab exercises, its numbers name the bound (D133, ENGINE_VERSION 1.31.0); a load chosen over the plan carries to the next sets (D136, ENGINE_VERSION 1.32.0); DOUBLE counts the RIR check set at its chip reps with the measured reserve (D137, ENGINE_VERSION 1.33.0); SSE-1 cold-starts from the session's median set (D143) and a restarted DOUBLE ladder backs off set 1 too (D144, ENGINE_VERSION 1.35.0); a dumbbell lift may hold a pair per side or one dumbbell in both hands, from its catalog tags (D142, ENGINE_VERSION 1.36.0); after easier sets AUTO-1 plans from the last set's own capacity and a raise may always reach one loadable step (D147, ENGINE_VERSION 1.37.0); AUTO-1's fatigue stop floor follows the next set's planned load (D157, ENGINE_VERSION 1.38.0); a challenge item may set a rest between the sides (D158, ENGINE_VERSION 1.39.0); a challenge session not done yet stays today's plan after its booked time (D162, ENGINE_VERSION 1.40.0); a user's own mix of families trains every picked one, and a ban on one-arm pulls covers the general catalog (D166, ENGINE_VERSION 1.41.0); a planned gym event that cannot be trained stays in the week plan without sets (D167, ENGINE_VERSION 1.42.0); the week planner scores every plan on its own sessions (D168, ENGINE_VERSION 1.43.0); the new module `together` plans one visit for two people, and the week planner knows such a visit (D171, D172, ENGINE_VERSION 1.44.0).
     */
    private val BUMPED: Map<String, SemVer> = mapOf(
        "allocator" to SemVer(1, 2, 0),
        "autoreg" to SemVer(1, 6, 0),
        "challenge.cds" to SemVer(1, 4, 0),
        "challenge.materialize" to SemVer(1, 3, 0),
        "challenge.plan" to SemVer(1, 2, 0),
        "challenge.enrollment" to SemVer(1, 4, 0),
        "elig" to SemVer(1, 2, 0),
        "load" to SemVer(1, 2, 0),
        "order" to SemVer(1, 1, 0),
        "rest" to SemVer(1, 2, 0),
        "rx" to SemVer(1, 4, 0),
        "select" to SemVer(1, 1, 0),
        "sse" to SemVer(1, 2, 0),
        "substitute" to SemVer(1, 1, 0),
        "time" to SemVer(1, 1, 0),
        "today" to SemVer(1, 8, 0),
        "ui.prefill" to SemVer(1, 2, 0),
        "ui.todaycard" to SemVer(1, 1, 0),
        "warmup" to SemVer(1, 1, 0),
        "warnings" to SemVer(1, 4, 0),
        "weekplan" to SemVer(1, 5, 0),
    )

    private fun layer(layer: Layer, vararg ids: String): List<Entry> =
        ids.map { Entry(ModuleRef(ModuleId(it), BUMPED[it] ?: V1), layer) }

    val entries: List<Entry> = listOf(
        layer(Layer.CORE, "clock", "load", "bodyweight", "calendar.classify", "safety"),
        layer(
            Layer.CHALLENGE, "challenge.cds", "challenge.fitexpr", "challenge.enrollment", "challenge.eca",
            "challenge.materialize", "challenge.plan", "challenge.contract", "challenge.calendar",
        ),
        layer(Layer.ACCOUNTING, "setcredit", "readiness"),
        layer(Layer.ESTIMATION, "rircal", "rcm", "sse", "fatigue", "hold", "stall"),
        layer(Layer.TARGETS, "targets", "runs"),
        layer(Layer.PLANNING, "allocator", "today", "together", "weekplan"),
        layer(Layer.SELECTION, "catalog", "pref", "elig", "select", "order", "substitute", "rotate", "time", "injury"),
        layer(Layer.PRESCRIPTION, "rx", "warmup", "rest", "reason", "autoreg", "warnings"),
        layer(
            Layer.UI, "ui.todaycard", "ui.prefill", "ui.reasonchips", "ui.prompts", "ui.volumebars",
            "ui.warndisplay", "ui.progress",
        ),
        layer(Layer.OFFLINE, "tuner", "sim", "replay"),
    ).flatten()

    fun ref(id: String): ModuleRef =
        requireNotNull(entries.firstOrNull { it.ref.id.value == id }) { "unknown module id: $id" }.ref
}
