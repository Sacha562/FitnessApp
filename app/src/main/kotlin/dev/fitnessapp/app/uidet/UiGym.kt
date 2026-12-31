package dev.fitnessapp.app.uidet

import dev.fitnessapp.algo.planning.together.Closeness
import dev.fitnessapp.algo.planning.together.Places
import dev.fitnessapp.algo.planning.together.TogetherLane
import dev.fitnessapp.data.together.ChangeKind
import dev.fitnessapp.data.together.GymChange
import dev.fitnessapp.data.together.GymState
import dev.fitnessapp.data.together.Progress

/** How far the phone can trust what it last heard of the friend. */
enum class News {
    /** Nothing has been read so far. */
    NONE,
    FRESH,

    /** The friend's phone has said nothing for a while. */
    OLD,

    /** This phone has no connection. */
    CUT_OFF,
}

/** Where the two are now. [mine] is the exercise the user is doing, and [at] the clock time of what stands in [theirs]. */
data class GymNow(val friend: String, val mine: String?, val resting: Boolean, val theirs: Progress?, val news: News, val at: String? = null)

/** The line above the set card (UX 28.7). [closeness] is null when it does not say how close the two are; [live] is false while the friend cannot be followed. */
data class FriendLine(val title: String, val detail: String, val closeness: Closeness? = null, val live: Boolean = true)

/** The user's next exercise, and how close the friend will be; [closeness] is null when they train without the friend then. */
data class NextUp(val name: String, val closeness: Closeness?)

/** What the friend did about one exercise in the end, after one or more [changes]: they do [to] in place of [from], or nothing when it is null. */
data class Changed(val changes: List<GymChange>, val from: String, val to: String?)

/** The question whether the user does the same as the friend (UX 28.7). */
data class GymAsk(
    /** The friend's changes that one answer settles. */
    val changes: List<GymChange>,
    /** The user's own exercises it is about, as ids of their session's rows. */
    val rows: List<String>,
    /** What a yes swaps to; null when it skips. */
    val to: String?,
    /** `same` as the friend, or `beside` them. */
    val offered: String,
    val title: String,
    val text: String,
    val yes: String,
    val no: String,
) {
    /** It is the same question while the friend goes on changing the same exercise. */
    val id: String get() = changes.first().id
}

/**
 * The friend in the live session (UX 28.7, D174). All that is known of them is where they are, never a load, a repetition or how
 * it went.
 */
object UiGym {
    private const val ALONE = "Your own session goes on."

    /** [names] gives the name of an exercise, null when this phone does not know it. */
    fun line(n: GymNow, names: (String) -> String?, places: Places): FriendLine {
        val f = n.friend
        val p = n.theirs
        return when {
            p?.state == GymState.DONE -> FriendLine("${first(f)} is done", ALONE)
            n.news == News.CUT_OFF || (n.news == News.OLD && p != null) ->
                FriendLine(if (n.news == News.CUT_OFF) "No connection to $f" else "No news from $f", listOfNotNull(p?.let { last(it, n.at, names) }, ALONE).joinToString(" "), live = false)
            n.news == News.NONE -> FriendLine("With $f", "Their progress shows here.")
            p == null -> FriendLine("${first(f)} has not started yet", "You can begin on your own.")
            else -> training(n, p, names, places.closeness(n.mine, p.exercise))
        }
    }

    private fun training(n: GymNow, p: Progress, names: (String) -> String?, closeness: Closeness): FriendLine {
        val f = first(n.friend)
        val what = Words.start(name(p, names))
        val now = when (p.state) {
            GymState.WARMUP -> return FriendLine("$f is warming up", what, closeness)
            GymState.REST -> "$f is resting" + (p.set?.let { " after set $it" } ?: "")
            else -> "$f is doing " + (p.set?.let { "set $it now" } ?: "a set now")
        }
        // Two who share the equipment take turns.
        val turn = p.state == GymState.REST && !n.resting && (closeness == Closeness.SAME || closeness == Closeness.STATION)
        return if (turn) FriendLine("Your turn", now, closeness) else FriendLine(now, what + set(p)?.let { ", $it" }.orEmpty(), closeness)
    }

    /** "Set 2 of bench press at 18:15." */
    private fun last(p: Progress, at: String?, names: (String) -> String?): String {
        val what = name(p, names)
        return (if (p.state == GymState.WARMUP || p.set == null) Words.start(what) else "Set ${p.set} of $what") + at?.let { " at $it" }.orEmpty() + "."
    }

    private fun set(p: Progress): String? = p.set?.let { n -> "set $n" + (p.sets?.let { " of $it" } ?: "") }

    private fun name(p: Progress, names: (String) -> String?): String = when (val slug = p.exercise) {
        null -> UiPlan.OWN
        else -> names(slug)?.let(Words::inline) ?: "another exercise" // of a newer version of the app
    }

    // ---- What comes next ----

    /**
     * The user's next exercise [now], which the plan had as [planned], with how close the friend will be as far as the plan and what
     * the friend [changed] can tell; null for an exercise that is not in the plan.
     */
    fun next(name: String, now: String, planned: String, mine: TogetherLane, theirs: TogetherLane, changed: List<GymChange>, places: Places): NextUp? {
        val i = mine.steps.indexOfFirst { it.slug == planned && !it.warmup }
        if (i < 0) return null
        val instead = changes(changed).associateBy { it.from }
        val along = places.track(mine, theirs).filter { it.a == i && it.b != null }.mapNotNull { s ->
            val slug = theirs.steps[s.b!!].slug
            val c = instead[slug]
            // What the friend skips leaves nothing beside the user.
            if (c != null && c.to == null) null else s.copy(closeness = places.closeness(now, if (c == null) slug else c.to))
        }
        return NextUp(name, UiPlan.level(along))
    }

    // ---- What the friend changed ----

    /** What came out of [changes], which stand in order: an exercise swapped twice counts once, with the last one. */
    fun changes(changes: List<GymChange>): List<Changed> = changes.fold(emptyList()) { out, c ->
        val to = if (c.kind == ChangeKind.SWAP) c.to else null
        val before = out.lastOrNull { it.to == c.from }
        if (before == null) out + Changed(listOf(c), c.from, to) else out.map { if (it === before) it.copy(changes = it.changes + c, to = to) else it }
    }

    /**
     * Whether a question may come up now. It never interrupts a set: it waits for the rest, or until its exercise is on the card
     * and nothing has been entered for it. It also waits until the bar with Undo is gone ([undo]), because it would cover it.
     */
    fun mayAsk(ask: GymAsk, resting: Boolean, holding: Boolean, undo: Boolean, current: String?, touched: Boolean): Boolean =
        !holding && !undo && (resting || (current in ask.rows && !touched))

    /**
     * The friend swapped the exercise in the user's row [row], and the user could do [to] instead. [names] gives the names of the
     * exercises, and [station] the one that [to] shares with what the friend does now.
     */
    fun swap(friend: String, changed: Changed, row: String, to: String, names: (String) -> String?, station: String?): GymAsk {
        fun the(slug: String?) = Words.the(slug?.let(names).orEmpty())
        val title = "${first(friend)} swapped ${the(changed.from)} for ${the(changed.to)}"
        val no = "Keep ${the(changed.from)}"
        if (to == changed.to) return GymAsk(changed.changes, listOf(row), to, "same", title, "Do the same? It suits you as well.", "Do the same", no)
        val where = station?.let { "on the same ${Words.inline(it.substringBefore(" ("))}" } ?: "right beside them"
        return GymAsk(changed.changes, listOf(row), to, "beside", title, "You could do ${the(to)} $where.", "Do ${the(to)}", no)
    }

    /** The question [ask] as a notification, while the live session is not on the screen (UX 28.8): its title and its text. */
    fun notice(friend: String, ask: GymAsk): Pair<String, String> {
        val what = if (ask.rows.size == 1) "an exercise" else "${ask.rows.size} exercises"
        return "${first(friend)} ${if (ask.to == null) "skips" else "swapped"} $what" to "${ask.title}. ${ask.text}"
    }

    /**
     * Whether one of the user's [changes] is about an exercise that the friend does as well, by their half of the plan and what they
     * [changed] so far. Only then they could want to follow it.
     */
    fun concerns(changes: List<GymChange>, theirs: TogetherLane, changed: List<GymChange>): Boolean {
        val instead = changes(changed).associateBy { it.from }
        val now = theirs.steps.filter { it.key == null && !it.warmup }.map { s -> instead[s.slug].let { c -> if (c == null) s.slug else c.to } }
        return changes.any { it.from in now }
    }

    /** The friend skips the exercises in the user's rows [rows], whose names are [names]. */
    fun skip(friend: String, changed: List<Changed>, rows: List<String>, names: List<String>): GymAsk {
        val one = names.size == 1
        return GymAsk(
            changed.flatMap { it.changes }, rows, null, "same", "${first(friend)} skips ${Words.list(names.map(Words::the))}", if (one) "Skip it too?" else "Skip them too?",
            if (one) "Skip it too" else "Skip them too", if (one) "Keep ${Words.the(names.single())}" else "Keep them",
        )
    }

    /** [friend] as the first word: somebody whose name has not arrived yet is "your friend". */
    private fun first(friend: String) = friend.replaceFirstChar(Char::uppercase)
}
