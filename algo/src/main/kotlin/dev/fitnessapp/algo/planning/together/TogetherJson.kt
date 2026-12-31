package dev.fitnessapp.algo.planning.together

import dev.fitnessapp.algo.core.det.GridKind
import dev.fitnessapp.algo.core.det.JsonNumbers
import dev.fitnessapp.algo.planning.SessionTagRule
import dev.fitnessapp.algo.planning.allocator.SessionType
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * The JSON of a visit's two sides and its plan (ALGORITHMS_PLANNING 27.7), as both phones exchange and store them.
 * `decode(encode(x)) == x` for what `TogetherSides` and [Together.plan] produce: every number is on the ratio or the
 * seconds grid. A document with another `v` is refused; the app then asks for an update instead of guessing.
 */
object TogetherJson {
    const val VERSION: Int = 1

    fun encode(s: TogetherSide): JsonObject = obj(
        "v" to int(VERSION), "catalog" to str(s.catalogVersion),
        "goals" to JsonObject(s.goals.toSortedMap().mapValues { str(it.value) }), "focus" to strings(s.focus), "cap_s" to numbers(s.capS),
        "pool" to strings(s.pool), "suits" to numbers(s.suits), "regular" to strings(s.regular),
        "tags" to strings(s.tags), "tag_rules" to JsonArray(s.tagRules.map(::rule)),
        "rest_ratio" to num(s.restRatio), "transition_s" to num(s.transitionS), "norm" to num(s.norm), "own" to num(s.own),
        "needs" to needs(s.needs), "wish" to strings(s.wish), "planned" to strings(s.planned),
        "block" to JsonArray(s.block.map(::item)), "add_ons" to needs(s.addOns),
    )

    fun side(o: JsonObject): TogetherSide {
        version(o)
        return TogetherSide(
            catalogVersion = o.text("catalog"), goals = o.getValue("goals").jsonObject.mapValues { it.value.jsonPrimitive.content }.toSortedMap(),
            capS = o.numbers("cap_s"), pool = o.set("pool"), norm = o.number("norm"), own = o.number("own"), restRatio = o.number("rest_ratio"),
            transitionS = o.number("transition_s"), needs = o.needs("needs"), focus = o.set("focus"), suits = o.numbers("suits"), regular = o.set("regular"),
            tags = o.set("tags"), tagRules = o.getValue("tag_rules").jsonArray.map { rule(it.jsonObject) }, wish = o.set("wish"), planned = o.set("planned"),
            block = o.getValue("block").jsonArray.map { item(it.jsonObject) }, addOns = o.needs("add_ons"),
        )
    }

    fun encode(i: VisitInput): JsonObject = obj("v" to int(VERSION), "stations" to i.stations?.let(::strings), "side" to encode(i.side))

    fun input(o: JsonObject): VisitInput {
        version(o)
        return VisitInput(side(o.getValue("side").jsonObject), if ("stations" in o) o.set("stations") else null)
    }

    fun encode(p: TogetherPlan): JsonObject = obj(
        "v" to int(VERSION), "score" to num(p.score), "minutes" to seconds(p.minutes),
        "seconds" to JsonObject(p.seconds.entries.sortedBy { it.key }.associate { it.key.code to seconds(it.value) }),
        "a" to lane(p.a), "b" to lane(p.b),
    )

    fun plan(o: JsonObject): TogetherPlan {
        version(o)
        return TogetherPlan(
            lane(o.getValue("a").jsonObject), lane(o.getValue("b").jsonObject), o.number("score"), o.number("minutes"),
            o.getValue("seconds").jsonObject.entries.associate { Closeness.of(it.key) to it.value.jsonPrimitive.content.toDouble() }.toSortedMap(),
        )
    }

    private fun version(o: JsonObject) {
        val v = (o["v"] as? JsonPrimitive)?.contentOrNull
        require(v == VERSION.toString()) { "together document version $v" }
    }

    private fun lane(l: TogetherLane): JsonObject = obj(
        "type" to l.type?.let { str(it.code) }, "add_on" to l.addOn?.let { str(it.code) }, "label" to str(l.label), "value" to num(l.value),
        "left_out" to JsonArray(l.leftOut.map(::str)), "steps" to JsonArray(l.steps.map(::step)),
    )

    private fun lane(o: JsonObject): TogetherLane = TogetherLane(
        o.textOrNull("type")?.let { SessionType.of(it) }, o.textOrNull("add_on")?.let { SessionType.of(it) }, o.text("label"), o.number("value"),
        o.getValue("steps").jsonArray.map { step(it.jsonObject) }, o.getValue("left_out").jsonArray.map { it.jsonPrimitive.content },
    )

    private fun step(s: TogetherStep): JsonObject = obj(
        "slug" to s.slug?.let(::str), "key" to s.key?.let(::str), "name" to s.name?.let(::str), "sets" to int(s.sets), "start_s" to seconds(s.startS),
        "end_s" to seconds(s.endS), "closeness" to str(s.closeness.code), "with" to s.with?.let(::int), "warmup" to if (s.warmup) JsonPrimitive(true) else null,
    )

    private fun step(o: JsonObject): TogetherStep = TogetherStep(
        o.textOrNull("slug"), o.getValue("sets").jsonPrimitive.int, o.number("start_s"), o.number("end_s"), Closeness.of(o.text("closeness")),
        o["with"]?.jsonPrimitive?.int, o.textOrNull("key"), o.textOrNull("name"), o["warmup"]?.jsonPrimitive?.boolean ?: false,
    )

    private fun needs(m: Map<SessionType, Need>): JsonObject = JsonObject(m.entries.sortedBy { it.key }.associate { it.key.code to need(it.value) })

    private fun need(n: Need): JsonObject = obj(
        "target" to numbers(n.target), "unlocked" to n.unlocked.takeIf { it.isNotEmpty() }?.let(::strings), "mult" to if (n.mult != 1.0) num(n.mult) else null,
        "only" to n.only?.let(::strings), "max_sets" to n.maxSets?.let(::int), "minutes" to n.minutes?.let(::num),
    )

    private fun JsonObject.needs(key: String): Map<SessionType, Need> = getValue(key).jsonObject.entries.associate { (t, v) ->
        val o = v.jsonObject
        SessionType.of(t) to Need(
            o.numbers("target"), if ("unlocked" in o) o.set("unlocked") else emptySet(), o["mult"]?.jsonPrimitive?.content?.toDouble() ?: 1.0,
            if ("only" in o) o.set("only") else null, o["max_sets"]?.jsonPrimitive?.int, o["minutes"]?.jsonPrimitive?.content?.toDouble(),
        )
    }.toSortedMap()

    private fun item(i: BlockItem): JsonObject = obj(
        "key" to str(i.key), "slug" to i.slug?.let(::str), "name" to i.name?.let(::str), "sets" to int(i.sets), "seconds" to seconds(i.seconds),
        "work_s" to seconds(i.workS), "rest_s" to seconds(i.restS), "warmup" to if (i.warmup) JsonPrimitive(true) else null,
    )

    private fun item(o: JsonObject): BlockItem = BlockItem(
        o.text("key"), o.textOrNull("slug"), o.textOrNull("name"), o.getValue("sets").jsonPrimitive.int, o.number("seconds"), o.number("work_s"), o.number("rest_s"),
        o["warmup"]?.jsonPrimitive?.boolean ?: false,
    )

    private fun rule(r: SessionTagRule): JsonObject = obj(
        "tag" to str(r.tag), "groups" to JsonArray(r.groups.map(::str)), "min_hard_sets" to num(r.minHardSets), "min_grip_demand" to r.minGripDemand?.let(::int),
        "or_joint_stress" to r.orJointStress.takeIf { it.isNotEmpty() }?.let { m -> JsonObject(m.toSortedMap().mapValues { int(it.value) }) },
    )

    private fun rule(o: JsonObject): SessionTagRule = SessionTagRule(
        o.text("tag"), o.getValue("groups").jsonArray.map { it.jsonPrimitive.content }, o.number("min_hard_sets"), o["min_grip_demand"]?.jsonPrimitive?.int,
        o["or_joint_stress"]?.jsonObject?.mapValues { it.value.jsonPrimitive.int }?.toSortedMap().orEmpty(),
    )

    private fun obj(vararg fields: Pair<String, JsonElement?>): JsonObject = JsonObject(fields.mapNotNull { (k, v) -> v?.let { k to it } }.toMap())
    private fun str(s: String): JsonPrimitive = JsonPrimitive(s)
    private fun int(i: Int): JsonPrimitive = JsonNumbers.int(i.toLong())
    private fun num(x: Double): JsonPrimitive = JsonNumbers.grid(x, GridKind.RATIO)
    private fun seconds(x: Double): JsonPrimitive = JsonNumbers.grid(x, GridKind.S)
    private fun strings(s: Collection<String>): JsonArray = JsonArray(s.sorted().map(::str))
    private fun numbers(m: Map<String, Double>): JsonObject = JsonObject(m.toSortedMap().mapValues { num(it.value) })
    private fun JsonObject.text(key: String): String = getValue(key).jsonPrimitive.content
    private fun JsonObject.textOrNull(key: String): String? = this[key]?.jsonPrimitive?.contentOrNull
    private fun JsonObject.number(key: String): Double = getValue(key).jsonPrimitive.content.toDouble()
    private fun JsonObject.numbers(key: String): Map<String, Double> = getValue(key).jsonObject.mapValues { it.value.jsonPrimitive.content.toDouble() }.toSortedMap()
    private fun JsonObject.set(key: String): Set<String> = getValue(key).jsonArray.map { it.jsonPrimitive.content }.toSortedSet()
}
