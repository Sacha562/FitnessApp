package dev.fitnessapp.app.uidet

import dev.fitnessapp.algo.planning.together.Closeness
import dev.fitnessapp.algo.planning.together.Places
import dev.fitnessapp.algo.planning.together.Stretch
import dev.fitnessapp.algo.planning.together.TogetherLane
import dev.fitnessapp.algo.planning.together.TogetherStep
import java.time.Instant
import java.time.ZoneId

/** Of the [total] minutes in which both train, how many the two are [together] (the same exercise or station) and [near]. */
data class Shares(val together: Int, val near: Int, val total: Int)

/** A piece of the two lines, between the shares [from] and [to] of the session's time. */
data class Strand(val from: Float, val to: Float, val closeness: Closeness)

/** The two lines through a session (UX 28.6). The user's ends at the share [mine] of the time and the friend's at [friend]. */
data class Strands(val pieces: List<Strand>, val mine: Float, val friend: Float, val start: String, val end: String)

/** One of the user's exercises. [closeness] is null when the friend is not there then, and [friend] says what they do instead. */
data class PlanRow(val name: String, val sets: String, val closeness: Closeness?, val friend: String? = null)

/** A joint plan in the words of the screens. */
data class PlanUi(val shares: Shares, val strands: Strands?, val leftOut: List<String>, val rows: List<PlanRow>) {
    val sentence: String? get() = UiPlan.sentence(shares)
}

/** What [UiPlan] reads: both sessions of a joint plan from the user's side, and the names of everything in it. */
class PlanFacts(
    val friend: String,
    val mine: TogetherLane,
    val theirs: TogetherLane,
    val seconds: Map<Closeness, Double>,
    val start: Instant,
    val zone: ZoneId,
    val places: Places,
    /** The name of the exercise with this slug, null when this phone does not know it. */
    val exercise: (String) -> String?,
    /** The name of the equipment with this key. */
    val station: (String) -> String?,
    /** Why a part the user wished for is closed to them that day: an engine reason code per part. */
    val closed: Map<String, String> = emptyMap(),
)

/** The joint plan of a visit on its page and on Today (UX 28.5, 28.6). */
object UiPlan {
    /** What the friend does for less than this along with an exercise is not worth a word. */
    private const val BESIDE_S = 180.0

    /** A change of the two lines that lasts shorter than this cannot be seen. */
    private const val SHORT_S = 120.0

    fun of(f: PlanFacts): PlanUi {
        val track = f.places.track(f.mine, f.theirs)
        return PlanUi(shares(f.seconds), strands(f, track), leftOut(f), rows(f, track))
    }

    fun shares(seconds: Map<Closeness, Double>): Shares {
        fun minutes(vararg levels: Closeness) = Math.round(levels.sumOf { seconds[it] ?: 0.0 } / 60.0).toInt()
        val total = minutes(*Closeness.entries.toTypedArray())
        val together = minOf(total, minutes(Closeness.SAME, Closeness.STATION))
        return Shares(together, minOf(total - together, minutes(Closeness.NEAR)), total)
    }

    /** "Together for 17 of 59 min, close for 22 more."; null when the two never train at the same time. */
    fun sentence(s: Shares): String? = when {
        s.total == 0 -> null
        s.together == s.total -> "Together the whole session."
        s.together > 0 -> "Together for ${s.together} of ${s.total} min" + (if (s.near > 0) ", close for ${s.near} more." else ".")
        s.near > 0 -> "Close to each other for ${s.near} of ${s.total} min."
        else -> "Not close to each other this time."
    }

    /** What the mark of two circles means, for a screen reader (UX 28.1). */
    fun closeness(c: Closeness?, friend: String): String = when (c) {
        Closeness.SAME -> "Same exercise as $friend"
        Closeness.STATION -> "Same equipment as $friend"
        Closeness.NEAR -> "Close to $friend"
        Closeness.APART -> "Apart from $friend"
        null -> "Without $friend"
    }

    // ---- The exercises ----

    /** What the friend does along with one of the user's exercises, and for how long. */
    private class Beside(val step: TogetherStep, val seconds: Double, val closeness: Closeness)

    private fun rows(f: PlanFacts, track: List<Stretch>): List<PlanRow> = f.mine.steps.withIndex().filter { !it.value.warmup }.map { (i, s) ->
        val along = track.filter { it.a == i && it.b != null }
        val all = along.groupBy { it.b!! }.map { (n, l) -> Beside(f.theirs.steps[n], l.sumOf { it.endS - it.startS }, l.first().closeness!!) }
        val beside = all.filter { it.seconds >= BESIDE_S }.ifEmpty { listOfNotNull(all.maxByOrNull { it.seconds }) }
        PlanRow(name(f, s) ?: "Exercise", Words.sets(s.sets), level(along), friendLine(f, s, beside))
    }

    /** How close the two are during one exercise: the level that covers most of [along], and of two that cover as much the closer one. */
    fun level(along: List<Stretch>): Closeness? =
        along.mapNotNull { it.closeness }.distinct().sorted().maxByOrNull { c -> along.filter { it.closeness == c }.sumOf { it.endS - it.startS } }

    /** "Sanne: cable crunch, same cable station, then leg press"; null when the two do the same. */
    private fun friendLine(f: PlanFacts, mine: TogetherStep, beside: List<Beside>): String? {
        if (beside.isEmpty()) return when {
            f.theirs.steps.none { it.endS > mine.startS } -> "${f.friend} is done by then"
            f.theirs.steps.none { it.startS < mine.endS } -> "${f.friend} is still warming up"
            else -> null
        }
        if (beside.all { it.closeness == Closeness.SAME }) return null
        val parts = beside.map { b ->
            when {
                b.closeness == Closeness.SAME -> "the same"
                b.step.warmup -> "warm-up"
                else -> (name(f, b.step)?.let(Words::inline) ?: OWN) + (f.places.shared(mine.slug, b.step.slug)?.let(f.station)?.let { ", same ${Words.inline(it.substringBefore(" ("))}" } ?: "")
            }
        }
        return "${f.friend}: " + parts.filterIndexed { i, p -> i == 0 || p != parts[i - 1] }.joinToString(", then ")
    }

    private fun name(f: PlanFacts, s: TogetherStep): String? = s.slug?.let(f.exercise) ?: s.name

    /** An exercise that only its owner's phone knows (D174). */
    const val OWN = "an exercise of their own"

    // ---- What is not in it ----

    private fun leftOut(f: PlanFacts): List<String> {
        val (closed, other) = f.mine.leftOut.partition { because(f.closed[it]) != null }
        return closed.map { "You wished for ${part(it)}. It is left out, because ${because(f.closed[it])}." } +
            listOfNotNull(
                if (other.isEmpty()) null else "You wished for ${Words.list(other.map(::part))}. ${didNotFit(other)}",
                if (f.theirs.leftOut.isEmpty()) null else "${f.friend} would like ${Words.list(f.theirs.leftOut.map(::part))}. ${didNotFit(f.theirs.leftOut)}",
            )
    }

    private fun part(family: String): String = SessionNames.part(family).lowercase()

    private fun didNotFit(parts: List<String>) = (if (parts.size == 1) "It" else "They") + " did not fit the two of you this time."

    private fun because(code: String?): String? = when (code) {
        "RECOVERING" -> "those muscles are still recovering"
        "PROTECT_REST" -> "your challenge needs those muscles rested"
        "COVERED_BY_CHALLENGE" -> "your challenge trains it already"
        "NO_ELIGIBLE_EXERCISE" -> "there is no exercise for it that you can do that day"
        else -> null
    }

    // ---- The two lines ----

    private data class Piece(val from: Double, val to: Double, val closeness: Closeness) {
        val seconds: Double get() = to - from
    }

    /**
     * The two lines of [track], from the start of the visit until the last of the two is done. Where only one of them trains the
     * distance stays as it was, and a change too short to see is left out.
     */
    private fun strands(f: PlanFacts, track: List<Stretch>): Strands? {
        val both = track.filter { it.closeness != null }
        if (both.isEmpty()) return null
        val mine = f.mine.steps.maxOf { it.endS }
        val theirs = f.theirs.steps.maxOf { it.endS }
        val end = maxOf(mine, theirs)
        var pieces = merged(both.mapIndexed { i, s -> Piece(if (i == 0) 0.0 else s.startS, both.getOrNull(i + 1)?.startS ?: end, s.closeness!!) })
        while (pieces.size > 1) {
            val i = pieces.indices.minBy { pieces[it].seconds }
            if (pieces[i].seconds >= SHORT_S) break
            // Its time goes to the piece before it, and at the start to the one after it.
            pieces = merged(
                pieces.mapIndexedNotNull { n, p ->
                    when {
                        n == i -> null
                        n == i - 1 -> p.copy(to = pieces[i].to)
                        i == 0 && n == 1 -> p.copy(from = 0.0)
                        else -> p
                    }
                },
            )
        }
        fun clock(seconds: Double) = Words.clock(f.start.plusSeconds(Math.round(seconds)).atZone(f.zone).toLocalTime())
        return Strands(pieces.map { Strand((it.from / end).toFloat(), (it.to / end).toFloat(), it.closeness) }, (mine / end).toFloat(), (theirs / end).toFloat(), clock(0.0), clock(end))
    }

    private fun merged(pieces: List<Piece>): List<Piece> = pieces.fold(emptyList()) { done, p ->
        val last = done.lastOrNull()
        if (last?.closeness == p.closeness) done.dropLast(1) + last.copy(to = p.to) else done + p
    }
}
