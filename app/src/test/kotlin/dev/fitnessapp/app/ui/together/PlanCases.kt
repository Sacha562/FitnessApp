package dev.fitnessapp.app.ui.together

import dev.fitnessapp.algo.core.params.ParamView
import dev.fitnessapp.algo.planning.allocator.SessionType
import dev.fitnessapp.algo.planning.together.Closeness
import dev.fitnessapp.algo.planning.together.Places
import dev.fitnessapp.algo.planning.together.TogetherLane
import dev.fitnessapp.algo.planning.together.TogetherStep
import dev.fitnessapp.algo.selection.catalog.Catalog
import dev.fitnessapp.algo.selection.catalog.Taxonomy
import dev.fitnessapp.app.AppContainer
import dev.fitnessapp.app.uidet.PlanFacts
import dev.fitnessapp.app.uidet.PlanUi
import dev.fitnessapp.app.uidet.UiPlan
import dev.fitnessapp.data.repo.CatalogRepository
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.time.Instant

/** Joint plans for the tests of the screens: real exercises, and times in minutes after the start. */
internal object PlanCases {
    private fun resource(p: String) = requireNotNull(AppContainer::class.java.getResource(p)).readText(Charsets.UTF_8)

    private val repo = CatalogRepository.bundled()
    val catalog = Catalog(repo.doc, Taxonomy.parse(resource("/fitness/reference/muscle_groups.json"), resource("/fitness/reference/muscle_regions.json")))

    /** Equipment that stands in one place, with its name. */
    private val stations: Map<String, String> = Json.parseToJsonElement(resource("/fitness/reference/equipment_types.json")).jsonObject.getValue("rows").jsonArray.map { it.jsonObject }
        .filter { it.getValue("category").jsonPrimitive.content == "station" }.associate { it.getValue("key").jsonPrimitive.content to it.getValue("label_en").jsonPrimitive.content }
    val places = Places(stations.keys, catalog, ParamView.fromParamsFile(resource("/fitness/params/default-params-${AppContainer.PARAMS_VERSION}.json")))

    fun step(slug: String?, sets: Int, from: Double, to: Double, key: String? = null, name: String? = null, warmup: Boolean = false) =
        TogetherStep(slug, sets, from * 60, to * 60, Closeness.APART, null, key, name, warmup)

    fun lane(vararg steps: TogetherStep, leftOut: List<String> = emptyList(), type: SessionType? = SessionType.PUSH_LEGS) =
        TogetherLane(type, null, "", 1.0, steps.toList(), leftOut)

    fun facts(mine: TogetherLane, theirs: TogetherLane, start: String = "2026-12-03T18:00", closed: Map<String, String> = emptyMap()): PlanFacts {
        val seconds = places.track(mine, theirs).filter { it.closeness != null }.groupBy { it.closeness!! }.mapValues { (_, l) -> l.sumOf { it.endS - it.startS } }
        return PlanFacts("Sanne", mine, theirs, seconds, start(start), VisitCases.zone, places, { catalog.exercise(it)?.nameEn }, stations::get, closed)
    }

    private fun start(local: String): Instant = VisitCases.at(local)

    /** Two free people: nearly everything is the same. The user goes on when Sanne is done. */
    fun free(start: String = "2026-12-03T18:00"): PlanUi = UiPlan.of(
        facts(
            lane(
                step("bench_press_barbell", 3, 5.0, 17.0), step("bulgarian_split_squat_db", 3, 17.5, 30.0), step("machine_chest_press", 3, 30.5, 40.0), step("leg_extension", 3, 40.5, 49.0),
                step("triceps_pushdown_rope", 3, 49.5, 58.5), step("db_lateral_raise", 2, 59.0, 65.0),
            ),
            lane(
                step("bench_press_barbell", 3, 5.0, 17.0), step("bulgarian_split_squat_db", 3, 17.5, 30.0), step("machine_chest_press", 3, 30.5, 40.0), step("seated_leg_curl", 3, 40.5, 49.0),
                step("cable_crunch", 3, 49.5, 58.5), leftOut = listOf("PULL"),
            ),
            start,
        ),
    )

    /** The user's challenge session stays, and Sanne trains along with it; afterwards both train legs. */
    fun stays(start: String = "2026-12-02T19:45"): PlanUi = UiPlan.of(
        facts(
            lane(
                step("scap_pull_bar", 2, 0.0, 5.0, key = "warm", warmup = true), step("oap_assisted_machine", 5, 5.0, 27.0, key = "assisted"), step(null, 4, 27.0, 41.0, key = "iso", name = "One-arm holds"),
                step("dip_neutral", 4, 41.0, 56.0, key = "dips"), step("leg_press_45", 3, 60.0, 71.0), step("lying_leg_curl", 3, 71.5, 81.0),
                leftOut = listOf("PULL", "CORE"), type = null,
            ),
            lane(
                step("assisted_pullup_machine", 3, 5.0, 16.0), step("lat_pulldown_wide", 3, 16.5, 27.0), step("seated_cable_row_neutral", 3, 27.5, 38.0), step("cable_curl", 3, 38.5, 47.0),
                step("face_pull_cable", 3, 47.5, 56.0), step("leg_press_45", 3, 60.0, 71.0), step("lying_leg_curl", 3, 71.5, 81.0), type = SessionType.PULL_LEGS,
            ),
            start, closed = mapOf("PULL" to "COVERED_BY_CHALLENGE"),
        ),
    )
}
