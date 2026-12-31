package dev.fitnessapp.algo.planning.together

import dev.fitnessapp.algo.planning.SessionTagRule
import dev.fitnessapp.algo.planning.allocator.SessionType

/** How close the two are during an exercise, best first (ALGORITHMS_PLANNING 27.1). */
enum class Closeness(val code: String) {
    /** The same exercise. */
    SAME("same"),

    /** Two exercises on the same station. */
    STATION("station"),

    /** Equipment in the same area of the gym, or an exercise that needs no equipment. */
    NEAR("near"),

    /** Anything else. */
    APART("apart");

    companion object {
        fun of(code: String): Closeness = requireNotNull(entries.firstOrNull { it.code == code }) { "unknown closeness $code" }
    }
}

/**
 * One item of a challenge session that stays as it is: the exercise and the sets are its owner's, and the plan never
 * changes them. [seconds] is the whole item at the owner's pace, [workS] one set of it and [restS] the rest after a set,
 * which say when the station is free for the other person (27.5). [slug] is null for an exercise outside the catalog,
 * which then has a [name].
 */
data class BlockItem(
    val key: String, val slug: String?, val name: String?, val sets: Int, val seconds: Double, val workS: Double, val restS: Double, val warmup: Boolean = false,
)

/**
 * What a person still needs in one session type, or in an add-on of that type: SEL-1's [target] (FS per group), the
 * disliked exercises the necessity gate let in ([unlocked], C26), the set factor of the week's transform ([mult]), and
 * for an add-on the exercises its slot allows ([only]) and its set cap ([maxSets]).
 */
data class Need(
    val target: Map<String, Double>,
    val unlocked: Set<String> = emptySet(),
    val mult: Double = 1.0,
    val only: Set<String>? = null,
    val maxSets: Int? = null,
    val minutes: Double? = null,
)

/**
 * What one person brings to a visit (27.2), made by their own phone (`TogetherSides`) and exchanged for that visit only.
 * Every hard limit is in it already: [pool] holds the exercises that person may do that day, without the reason why
 * another one is missing, and [suits] how well one suits them when that is not 1. [needs] is keyed by session type;
 * [block] is the challenge session that stays, with [addOns] the needs after it. [norm] makes the values of two people
 * comparable and [own] is the value of the best session for this person alone, on that scale. [restRatio] and
 * [transitionS] are the person's own pace (TIME-1, 17.4).
 */
data class TogetherSide(
    val catalogVersion: String,
    val goals: Map<String, String>,
    val capS: Map<String, Double>,
    val pool: Set<String>,
    val norm: Double,
    val own: Double,
    val restRatio: Double,
    val transitionS: Double,
    val needs: Map<SessionType, Need> = emptyMap(),
    val focus: Set<String> = emptySet(),
    val suits: Map<String, Double> = emptyMap(),
    /** The exercises of the current mesocycle, which SEL-1 favours (13.3 `CONSISTENCY`). */
    val regular: Set<String> = emptySet(),
    /** The session tags the day forbids and the rules that count them (C11, C33). */
    val tags: Set<String> = emptySet(),
    val tagRules: List<SessionTagRule> = emptyList(),
    /** The parts this person asked for ("LEGS", "PUSH", "PULL", "CORE"), and the ones their own week plan has that day. */
    val wish: Set<String> = emptySet(),
    val planned: Set<String> = emptySet(),
    val block: List<BlockItem> = emptyList(),
    val addOns: Map<SessionType, Need> = emptyMap(),
)

/**
 * What a phone sends for one visit (27.7): the [side] of its own user and, from the person who invited, the [stations] of the
 * gym the two train in.
 */
data class VisitInput(val side: TogetherSide, val stations: Set<String>? = null)

/**
 * One step of a person's session: an exercise of the plan ([slug]), or an item of the challenge session that stays
 * ([key]). [closeness] and [with] describe the other person's step it runs along with most (null when there is none).
 */
data class TogetherStep(
    val slug: String?,
    val sets: Int,
    val startS: Double,
    val endS: Double,
    val closeness: Closeness,
    val with: Int?,
    val key: String? = null,
    val name: String? = null,
    val warmup: Boolean = false,
)

/**
 * One person's session in the plan. [type] is null when a challenge session stays; [addOn] then names what comes after
 * it. [label] is the session's name (7.5), [value] the share of the best own session, [leftOut] the wished parts the
 * plan does not train.
 */
data class TogetherLane(
    val type: SessionType?,
    val addOn: SessionType?,
    val label: String,
    val value: Double,
    val steps: List<TogetherStep>,
    val leftOut: List<String> = emptyList(),
)

/**
 * The joint plan (27.6): one lane per person, its [score], its length in [minutes] and how many seconds of the time both
 * train the two are at each closeness.
 */
data class TogetherPlan(val a: TogetherLane, val b: TogetherLane, val score: Double, val minutes: Double, val seconds: Map<Closeness, Double>)
