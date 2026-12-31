package dev.fitnessapp.algo.golden

import dev.fitnessapp.algo.core.params.ParamView
import dev.fitnessapp.algo.golden.PlanningGolden.d
import dev.fitnessapp.algo.planning.together.Together
import dev.fitnessapp.algo.planning.together.TogetherJson
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

/**
 * Golden adapter for TOG-1 (ALGORITHMS_PLANNING 27.8): the payload carries both sides as the phones exchange them, the
 * catalog rows they use, the station keys and the agreed minutes; the output is the plan as the phones store it.
 */
internal object TogetherGolden {
    fun together(p: JsonObject, params: ParamView): JsonObject {
        val stations = p.getValue("stations").jsonArray.map { it.jsonPrimitive.content }.toSet()
        val a = TogetherJson.side(p.getValue("a").jsonObject)
        val b = TogetherJson.side(p.getValue("b").jsonObject)
        val plan = Together.plan(a, b, d(p.getValue("minutes")), stations, PlanningGolden.catalog(p), params)
        return buildJsonObject { put("plan", plan?.let { TogetherJson.encode(it) } ?: JsonNull) }
    }
}
