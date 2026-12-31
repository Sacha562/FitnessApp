package dev.fitnessapp.app.uidet

import dev.fitnessapp.app.together.DayBlock
import dev.fitnessapp.app.together.VisitDay
import dev.fitnessapp.app.uidet.Words.clock
import dev.fitnessapp.app.uidet.Words.list
import dev.fitnessapp.data.together.DayChoice
import dev.fitnessapp.data.together.OwnPart
import dev.fitnessapp.data.together.StepKind
import dev.fitnessapp.data.together.Visit
import dev.fitnessapp.data.together.VisitState
import dev.fitnessapp.data.together.VisitTime
import dev.fitnessapp.data.together.Who
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.TextStyle
import java.time.temporal.ChronoUnit
import java.util.Locale

/** The parts of a visit that are tappable words in its sentences (UX 28.3). */
enum class VisitPart { FRIEND, DAY, TIME, LENGTH, WISH, CHALLENGE }

/** [OLD] is what a proposal replaces and [NEW] what it puts there. */
enum class WordLook { PLAIN, OLD, NEW }

/** Words of a sentence; with [part] they are a button. [tail] is the punctuation that sticks to them. */
data class VisitWord(val text: String, val part: VisitPart? = null, val tail: String = "", val look: WordLook = WordLook.PLAIN)

data class VisitSentence(val words: List<VisitWord>, val quiet: Boolean = false) {
    constructor(text: String, quiet: Boolean = false) : this(listOf(VisitWord(text)), quiet)

    /** The sentence for a screen reader, which cannot show that something is struck through. */
    val text: String
        get() = buildList {
            words.forEachIndexed { i, w ->
                val old = words.getOrNull(i - 1)?.takeIf { it.look == WordLook.OLD && w.look == WordLook.NEW }
                if (w.look != WordLook.OLD) add(w.text + (old?.let { " instead of ${it.text}" } ?: "") + w.tail)
            }
        }.joinToString(" ")
}

enum class VisitStage {
    LOADING,

    /** There is nobody to invite yet. */
    NO_FRIEND,

    /** A new invite. */
    MAKE,

    /** The user asked, and the friend has not answered. */
    WAIT,

    /** The friend asked. */
    ANSWER,

    /** The friend answered with other terms. */
    CHANGED,

    /** The user changes a visit that exists. */
    EDIT,
    AGREED,

    /** Declined, cancelled, not answered in time, or in the past. */
    OVER,
}

enum class VisitAct { ADD_FRIEND, ASK, YES, SUGGEST, SAVE, EDIT, PICK_DAY, DECLINE, CANCEL, KEEP, KEEP_TIME, START, RESUME, CLOSE }

data class VisitButton(val text: String, val act: VisitAct, val enabled: Boolean = true)

/** The switch on a day with a challenge session [slot] (UX 28.6): it stays, or with [other] another session takes its place. */
data class VisitSwitch(val slot: String, val other: Boolean, val lines: List<String>)

/** The joint plan at the top of the page: the session's name, and with whom, when and how long. */
data class VisitPlan(val title: String, val line: String, val plan: PlanUi)

/** One visit page: its sentences, what is worth knowing about them, and at most three buttons (UX 28.3, 28.4, 28.6). */
data class VisitPage(
    val stage: VisitStage = VisitStage.LOADING,
    val pill: String? = null,
    val sentences: List<VisitSentence> = emptyList(),
    val notes: List<String> = emptyList(),
    val main: VisitButton? = null,
    /** What the main button leads to, below it. */
    val hint: String? = null,
    val second: VisitButton? = null,
    val quiet: VisitButton? = null,
    /** What it means to cancel, for the question before [VisitAct.CANCEL]. */
    val cancel: String? = null,
    /** Takes the place of the sentences as soon as there is one. */
    val plan: VisitPlan? = null,
    val switch: VisitSwitch? = null,
)

data class VisitChip(val key: String, val text: String, val selected: Boolean, val enabled: Boolean = true)

/** The choices of one tapped word. [other] is the time of the stepper below the chips, null while it is folded. */
data class VisitChoices(val part: VisitPart, val title: String, val chips: List<VisitChip>, val lines: List<String> = emptyList(), val other: String? = null)

/** What the user has in front of them: the terms they would ask for or say yes to, and what they want themself. */
data class VisitDraft(
    val day: LocalDate,
    val start: LocalTime,
    /** The length somebody asked for or the user chose. */
    val wanted: Int,
    val wish: Set<String> = emptySet(),
    /** Another session takes the place of that day's challenge session. */
    val other: Boolean = false,
    /** [wanted], or more when the challenge session that stays takes longer. */
    val minutes: Int = wanted,
)

/** Where the challenge session goes that makes room for another one. */
sealed interface SessionMove {
    data object Unknown : SessionMove
    data class To(val date: LocalDate) : SessionMove

    /** It has no place left in its week. */
    data object LeftOut : SessionMove
}

/** The user's own session of a visit. */
enum class OwnSession {
    NONE, RUNNING, FINISHED,

    /** A session that does not belong to the visit is running. */
    OTHER,
}

/** Everything the page reads; the view model gathers it, [UiVisit] decides. */
data class VisitFacts(
    val now: Instant,
    val zone: ZoneId,
    /** The friend's name; null for a new invite of somebody without friends. */
    val friend: String?,
    val visit: Visit? = null,
    /** The page is about a visit that the server no longer has. */
    val gone: Boolean = false,
    val draft: VisitDraft? = null,
    /** The user is changing a visit that exists. */
    val editing: Boolean = false,
    /** Today until the end of next week; null until it is known. */
    val days: List<VisitDay>? = null,
    /** How long the challenge session of a day takes, for the days that have one. */
    val needs: Map<LocalDate, Int> = emptyMap(),
    val move: SessionMove = SessionMove.Unknown,
    /** A plan is being made now. */
    val working: Boolean = false,
    /** The server could not be reached just now. */
    val offline: Boolean = false,
    /** The name of the user's own session, and the joint plan once there is one that counts. */
    val title: String = "",
    val plan: PlanUi? = null,
    val mine: OwnSession = OwnSession.NONE,
    /** The time of a visit that is off can become a session of the user's own. */
    val canKeep: Boolean = false,
    /** That has happened. */
    val kept: Boolean = false,
    /** The user's challenge could not be read, so [days] and [needs] know nothing of it. */
    val unread: Boolean = false,
) {
    val today: LocalDate get() = now.atZone(zone).toLocalDate()
}

/**
 * A notification about a visit (UX 28.8): its [id] in the catalogue of UX 18, the friend's [step] it tells of, and [until] when
 * that is worth telling.
 */
data class VisitNews(val id: String, val step: String, val title: String, val text: String, val until: Instant)

/**
 * The page of a visit with a friend (UX 28.3, 28.4): the words, choices and buttons of every state it can be in. Pure, so that
 * every state is a unit test.
 */
object UiVisit {
    /** The lengths that are offered, as everywhere in the app (UX 9.4). */
    val LENGTHS = listOf(45, 60, 75, 90)
    private val EVENING: LocalTime = LocalTime.of(18, 0)
    private val EARLIEST: LocalTime = LocalTime.of(7, 0)
    private val LATEST: LocalTime = LocalTime.of(21, 0)
    private const val HALF_HOUR = 30L
    private const val QUARTER = 15
    private const val TIMES = 6
    private const val FEW_TIMES = 3

    // ---- What the user starts with ----

    /** A new invite: [day] if it can be chosen, else the first day that can. */
    fun fresh(days: List<VisitDay>, day: LocalDate?, defaultMin: Int, needs: Map<LocalDate, Int>, now: Instant, zone: ZoneId): VisitDraft? {
        val open = days.filter { it.block == null && times(it, now, zone).isNotEmpty() }
        val d = open.firstOrNull { it.date == day } ?: open.firstOrNull() ?: return null
        return fit(VisitDraft(d.date, start(d, now, zone), LENGTHS.minBy { kotlin.math.abs(it - defaultMin) }), d, needs)
    }

    /** The terms on the table of [v] with what the user chose for them before. */
    fun of(v: Visit, days: List<VisitDay>, needs: Map<LocalDate, Int>, now: Instant, zone: ZoneId): VisitDraft {
        val t = v.asking(now.toEpochMilli()) ?: v.time
        val date = t.date(zone)
        return fit(VisitDraft(date, t.start.atZone(zone).toLocalTime(), t.minutes, v.own.wish, v.choice(date)?.other == true), days.firstOrNull { it.date == date }, needs)
    }

    /** [d] on another [day]: at the time the user usually trains there, unless they chose a time themself. */
    fun onDay(d: VisitDraft, day: VisitDay, keepTime: Boolean, needs: Map<LocalDate, Int>, now: Instant, zone: ZoneId): VisitDraft {
        val passed = !day.date.atTime(d.start).atZone(zone).toInstant().isAfter(now)
        return fit(d.copy(day = day.date, start = if (keepTime && !passed) d.start else start(day, now, zone), other = false), day, needs)
    }

    /** [d] long enough for the challenge session that stays in it: the challenge goes first (D171). */
    fun fit(d: VisitDraft, day: VisitDay?, needs: Map<LocalDate, Int>): VisitDraft {
        val need = need(d, day, needs) ?: 0
        return d.copy(minutes = if (d.wanted >= need) d.wanted else LENGTHS.firstOrNull { it >= need } ?: up(need))
    }

    /** What the challenge session that stays takes; null when none does. */
    private fun need(d: VisitDraft, day: VisitDay?, needs: Map<LocalDate, Int>): Int? = needs[d.day]?.takeIf { day?.slot != null && !d.other }

    private fun up(minutes: Int): Int = (minutes + 4) / 5 * 5

    fun time(d: VisitDraft, zone: ZoneId): VisitTime = VisitTime(d.day.toString(), d.day.atTime(d.start).atZone(zone).toInstant().toEpochMilli(), d.minutes)

    /** The user's own part with the choices of [d]. */
    fun own(before: OwnPart, d: VisitDraft, day: VisitDay?): OwnPart =
        before.with(d.wish, before.days + (d.day.toString() to (day?.choice() ?: DayChoice()).let { it.copy(other = d.other && it.slot != null) }))

    /** [before] with another choice about the challenge session of [day]. */
    fun own(before: OwnPart, day: LocalDate, other: Boolean): OwnPart {
        val choice = before.days[day.toString()] ?: return before
        return before.with(before.wish, before.days + (day.toString() to choice.copy(other = other && choice.slot != null)))
    }

    /** That nothing suited both says nothing about another wish or choice. */
    private fun OwnPart.with(wish: Set<String>, days: Map<String, DayChoice>) = copy(wish = wish, days = days, noPlan = noPlan && wish == this.wish && days == this.days)

    /** The start times around the usual one of [day] that are still to come. */
    private fun times(day: VisitDay, now: Instant, zone: ZoneId): List<LocalTime> {
        val base = (day.gymAt ?: day.usual ?: EVENING).let { it.withMinute(if (it.minute < HALF_HOUR) 0 else HALF_HOUR.toInt()) }.coerceIn(EARLIEST, LATEST)
        val all = (-2 until TIMES - 2).map { base.plusMinutes(HALF_HOUR * it) }
        val local = now.atZone(zone)
        if (day.date != local.toLocalDate()) return all
        val ahead = all.filter { it.isAfter(local.toLocalTime()) }
        if (ahead.size > FEW_TIMES) return ahead
        // It is that time already: from the next quarter of an hour on.
        val minute = local.hour * 60 + local.minute
        val first = (minute / QUARTER + 1) * QUARTER
        return (0 until TIMES).map { first + it * HALF_HOUR.toInt() }.filter { it < 24 * 60 }.map { LocalTime.of(it / 60, it % 60) }
    }

    private fun start(day: VisitDay, now: Instant, zone: ZoneId): LocalTime {
        val times = times(day, now, zone)
        val usual = day.gymAt ?: day.usual ?: EVENING
        val passed = !day.date.atTime(usual).atZone(zone).toInstant().isAfter(now)
        return if (passed) times.firstOrNull() ?: usual else usual
    }

    // ---- The page ----

    fun page(f: VisitFacts): VisitPage {
        val v = f.visit
        if (v == null && f.gone) return VisitPage(VisitStage.OVER, sentences = listOf(VisitSentence("This visit is no longer there.")), main = VisitButton("OK", VisitAct.CLOSE))
        val friend = f.friend ?: return VisitPage(
            VisitStage.NO_FRIEND, sentences = listOf(VisitSentence("Plan gym visits together.")),
            notes = listOf("Your friend needs this app too. You add each other with a code, once."), main = VisitButton("Add a friend", VisitAct.ADD_FRIEND),
        )
        if (v == null) return if (f.draft == null) VisitPage() else make(f, f.draft, friend)
        val state = v.stateAt(f.now.toEpochMilli())
        val asked = v.asking(f.now.toEpochMilli())
        // The whole day long somebody can still start, as with any session that was planned.
        val past = asked == null && v.time.date(f.zone).isBefore(f.today) && f.mine != OwnSession.RUNNING
        return when {
            state == VisitState.CLOSED || state == VisitState.DONE || f.mine == OwnSession.FINISHED || past -> over(f, v, friend)
            f.editing && v.startedMs == null -> if (f.draft == null) VisitPage() else edit(f, v, f.draft, asked, friend)
            asked == null -> agreed(f, v, friend)
            v.askedBy == Who.ME -> wait(f, v, asked, friend)
            f.draft == null -> VisitPage()
            v.before == null -> answer(f, v, f.draft, asked, friend)
            else -> changed(f, v, v.before!!, f.draft, asked, friend)
        }
    }

    private fun make(f: VisitFacts, d: VisitDraft, friend: String) = VisitPage(
        VisitStage.MAKE,
        sentences = listOfNotNull(VisitSentence(listOf(VisitWord("Train with"), VisitWord(friend, VisitPart.FRIEND)) + terms(d, f.today)), would(d), session(f, d)),
        notes = notes(f, d), main = VisitButton("Ask $friend", VisitAct.ASK, enabled = problem(f, d) == null), hint = "$friend can say yes or suggest something else.",
    )

    private fun wait(f: VisitFacts, v: Visit, asked: VisitTime, friend: String) = VisitPage(
        VisitStage.WAIT, "Waiting for $friend",
        if (held(v, f)) listOf(VisitSentence("You suggested ${changes(v.time, asked, f)}."), VisitSentence("Until $friend says yes, you train ${whole(v.time, f)}.", quiet = true))
        else listOf(VisitSentence("You asked $friend to train ${whole(asked, f)}."), VisitSentence("You would like ${wish(v.own.wish)}.", quiet = true)),
        second = VisitButton(if (v.stands) "Change it" else "Change the invite", VisitAct.EDIT),
        quiet = if (v.stands) VisitButton("Take it back", VisitAct.KEEP) else VisitButton("Cancel the invite", VisitAct.DECLINE),
    )

    /** It was agreed and its day has not passed, so it holds for as long as nobody says yes to something else. */
    private fun held(v: Visit, f: VisitFacts): Boolean = v.stands && !v.time.date(f.zone).isBefore(f.today)

    private fun answer(f: VisitFacts, v: Visit, d: VisitDraft, asked: VisitTime, friend: String): VisitPage {
        val theirs = if (v.friendWish.isEmpty()) "Anything is fine for $friend." else "$friend would like ${wish(v.friendWish)}."
        return VisitPage(
            VisitStage.ANSWER, "Invite from $friend",
            listOfNotNull(
                VisitSentence(listOf(VisitWord("$friend wants to train")) + terms(d, f.today)),
                would(d).let { it.copy(words = listOf(VisitWord(theirs)) + it.words) }, session(f, d),
            ),
            notes(f, d, asked.minutes, friend), main = yesOrSuggest(f, d, asked, "Yes, train together"), quiet = VisitButton("Not this time", VisitAct.DECLINE),
        )
    }

    private fun changed(f: VisitFacts, v: Visit, before: VisitTime, d: VisitDraft, asked: VisitTime, friend: String): VisitPage {
        val stopped = problem(f, d) != null || !same(d, asked, f.zone)
        val fine = parts(before, asked, f)
        val held = held(v, f)
        return VisitPage(
            VisitStage.CHANGED,
            pill = "$friend suggests " + when (fine.size) {
                1 -> if (minutesOnly(before, asked)) "another length" else if (day(before, f) != day(asked, f)) "another day" else "another time"
                else -> "a change"
            },
            sentences = listOfNotNull(
                VisitSentence(compared(before, asked, f)),
                VisitSentence(if (held) "If you keep it as it was, you train ${whole(v.time, f)}." else "The rest is fine for $friend.", quiet = true).takeIf { held || fine.size < PARTS_OF_TERMS },
                session(f, d),
            ),
            notes = notes(f, d, asked.minutes, friend),
            main = if (stopped) VisitButton("Suggest something else", VisitAct.EDIT)
            else VisitButton(list(fine).replaceFirstChar(Char::uppercase) + (if (fine.size == 1) " is fine" else " are fine"), VisitAct.YES),
            second = if (stopped) null else VisitButton("Suggest something else", VisitAct.EDIT),
            quiet = if (v.stands) VisitButton(if (held) "Keep it as it was" else "Not this time", VisitAct.KEEP) else VisitButton(if (v.invited) "Cancel the invite" else "Not this time", VisitAct.DECLINE),
        )
    }

    private fun edit(f: VisitFacts, v: Visit, d: VisitDraft, asked: VisitTime?, friend: String): VisitPage {
        val table = asked ?: v.time
        val theirs = asked != null && v.askedBy == Who.FRIEND
        val main = yesOrSuggest(f, d, table, if (theirs) "Yes, train together" else "Save").let { if (it.act == VisitAct.YES && !theirs) it.copy(act = VisitAct.SAVE) else it }
        return VisitPage(
            VisitStage.EDIT,
            sentences = listOfNotNull(VisitSentence(listOf(VisitWord("Train with $friend")) + terms(d, f.today)), would(d), session(f, d)), notes = notes(f, d), main = main,
            hint = if (held(v, f) && main.act == VisitAct.SUGGEST) "Until $friend says yes, you train ${whole(v.time, f)}." else null,
        )
    }

    /** An agreed visit until it is over: its joint plan (28.6), or why there is none, and on the day itself the start. */
    private fun agreed(f: VisitFacts, v: Visit, friend: String): VisitPage {
        val date = v.time.date(f.zone)
        val running = f.mine == OwnSession.RUNNING
        val started = v.startedMs != null || running
        val elsewhere = f.mine == OwnSession.OTHER && date == f.today
        val closed = f.days?.firstOrNull { it.date == date }?.takeIf { it.closed }
        val choice = v.choice(date)?.takeIf { !started && it.slot != null }
        // A session that takes longer than the visit cannot stay in it.
        val need = choice?.takeIf { it.other }?.let { f.needs[date] }?.takeIf { it > v.time.minutes }
        return VisitPage(
            VisitStage.AGREED,
            pill = when {
                running -> "You train now"
                begun(v) -> "$friend has started"
                f.plan != null -> day(date, f.today).replaceFirstChar(Char::uppercase)
                else -> "Agreed"
            },
            sentences = if (f.plan != null) emptyList() else listOf(VisitSentence("You train with $friend ${whole(v.time, f)}."), VisitSentence("You would like ${wish(v.own.wish)}.", quiet = true)),
            plan = f.plan?.let { VisitPlan(f.title, "With $friend · ${clock(v.time, f.zone)} · ${v.time.minutes} min", it) },
            switch = choice?.takeIf { need == null }?.slot?.let { VisitSwitch(it, choice.other, listOfNotNull(choiceLine(it, choice.other, f, friend), otherwise(v, it, choice.other))) },
            notes = listOfNotNull(
                if (f.unread) UNREAD else null,
                f.days?.firstOrNull { it.date == date }?.let { blocked(it, f.today) },
                need?.let { "${choiceLine(choice.slot!!, true, f, friend)} It takes $it min, and this visit ${v.time.minutes}." },
                if (f.plan == null) noPlan(v, friend, f.now, running, f.working, f.offline) else null,
                if (elsewhere) "You have another session open. Finish it before you start with $friend." else null,
            ),
            main = when {
                running || elsewhere -> VisitButton("Open your session", VisitAct.RESUME)
                date == f.today && closed == null -> VisitButton("Start with $friend", VisitAct.START)
                else -> null
            },
            hint = if (date == f.today && closed == null && !running && !elsewhere && f.plan == null) "Without a plan you start a session of your own." else null,
            second = if (started) null else VisitButton("Change", VisitAct.EDIT), quiet = if (running) null else VisitButton("Cancel the visit", VisitAct.CANCEL),
            cancel = "$friend sees that you can't make it" + (v.choice(date)?.takeIf { it.stays }?.let { ". Session ${it.slot} stays." } ?: if (v.own.event != null) ", and the session leaves your calendar." else "."),
        )
    }

    /** The friend has begun. After a session of the user's own that they gave up nobody can tell who it was. */
    fun begun(v: Visit): Boolean = v.startedMs != null && v.own.session == null

    /**
     * Why an agreed visit has no joint plan that counts, here and on Today. With somebody at work already ([running]: the user)
     * the plan stands as it is, or there is none.
     */
    fun noPlan(v: Visit, friend: String, now: Instant, running: Boolean, working: Boolean, offline: Boolean): String = when {
        v.needsUpdate -> "The app of $friend is newer than yours. Update your app to see the plan."
        v.startedMs != null || running -> v.current.let { plan ->
            if (plan == null) "There is no plan for you two."
            else if (plan.version == v.own.refused) "The plan for you two does not suit you any more."
            else "The plan follows in a moment."
        }
        !v.time.end.isAfter(now) -> "There is no plan for you two."
        v.own.noPlan -> "Nothing suits you both in ${v.time.minutes} min. Suggest a longer visit, or change what you would like."
        offline -> "No connection. The plan follows as soon as you are online."
        // A plan that was checked and does not count any more was made for another choice of the user's.
        working || v.checked != null || (v.own.refused != null && v.own.refused == v.current?.version) -> "Working out the best session for you two…"
        else -> "The plan follows as soon as the phone of $friend is online."
    }

    private fun choiceLine(slot: String, other: Boolean, f: VisitFacts, friend: String): String =
        if (other) "Session $slot ${stay(true, f.move, f.today)}." else "Session $slot stays as it is, and $friend trains along with it."

    /** What the other choice about the challenge session would bring; null until it is known, and when it would bring nothing. */
    private fun otherwise(v: Visit, slot: String, other: Boolean): String? {
        val o = v.own.otherChoice?.takeIf { it.total > 0 && it.from == (v.checked?.from ?: v.own.madeFrom) } ?: return null
        return (if (other) "With session $slot" else "With another session") + when (o.together) {
            0 -> " you would do nothing together."
            o.total -> " you would be together the whole time."
            else -> " you would do ${o.together} of ${o.total} min together."
        }
    }

    private fun over(f: VisitFacts, v: Visit, friend: String): VisitPage {
        val at = "${on(v.time.date(f.zone), f.today)} at ${clock(v.time, f.zone)}"
        val off = v.state == VisitState.CLOSED && v.closedBy == Who.FRIEND
        val first = when {
            v.state == VisitState.DONE || f.mine == OwnSession.FINISHED -> "You trained with $friend $at."
            off -> "$friend can't make it $at."
            v.closedBy == Who.ME -> if (v.invited || v.agreedTerms != null) "You cancelled the visit with $friend." else "You said no to $friend."
            v.stands -> "You wanted to train with $friend $at."
            v.askedBy == Who.ME -> "$friend did not answer in time."
            else -> "$friend wanted to train $at."
        }
        return VisitPage(
            VisitStage.OVER, sentences = listOf(VisitSentence(first)),
            notes = listOfNotNull(
                when {
                    f.kept -> "The time is yours: you find the session in your calendar and in Plan."
                    off && v.own.event != null -> STAYS
                    else -> null
                },
            ),
            main = VisitButton("OK", VisitAct.CLOSE), second = if (off && f.canKeep && !f.kept && v.own.event == null) VisitButton("Keep the time for me", VisitAct.KEEP_TIME) else null,
        )
    }

    /** The main button for the terms [d] next to the ones on the table. */
    private fun yesOrSuggest(f: VisitFacts, d: VisitDraft, table: VisitTime, yes: String): VisitButton {
        val day = f.days?.firstOrNull { it.date == d.day }
        if (day?.block != null) return VisitButton("Suggest another day", VisitAct.PICK_DAY)
        if (same(d, table, f.zone)) return VisitButton(yes, VisitAct.YES, enabled = problem(f, d) == null)
        return VisitButton("Suggest " + list(parts(table, time(d, f.zone), f)), VisitAct.SUGGEST, enabled = problem(f, d) == null)
    }

    // ---- What stops the terms ----

    /** Why the terms of [d] cannot be asked for or agreed to; null when they can. */
    private fun problem(f: VisitFacts, d: VisitDraft): String? {
        val day = f.days?.firstOrNull { it.date == d.day }
        return when {
            f.days == null -> ""
            day == null -> "You can plan visits until the end of next week."
            day.block != null -> blocked(day, f.today)
            !d.day.atTime(d.start).atZone(f.zone).toInstant().plusMillis(Visit.ANSWER_UNTIL_MS).isAfter(f.now) -> "That time has passed."
            else -> null
        }
    }

    private fun notes(f: VisitFacts, d: VisitDraft, askedMin: Int? = null, friend: String? = null): List<String> {
        val day = f.days?.firstOrNull { it.date == d.day }
        val need = need(d, day, f.needs)
        return listOfNotNull(
            if (f.unread) UNREAD else null,
            problem(f, d)?.ifEmpty { null },
            // The friend asked for less than the challenge session needs, so the terms in front of the user are longer.
            if (need != null && askedMin != null && askedMin < need && d.minutes >= need) "${takes(day!!.slot!!, need)}, and $friend asked for $askedMin." else null,
            when {
                day == null || day.block != null -> null
                day.slot != null -> if (d.other) "You do another session with ${f.friend}." else "It stays as it is, and ${f.friend} trains along with it."
                day.gymAt != null -> "It takes the place of your own session ${on(d.day, f.today)}."
                else -> null
            },
        )
    }

    private fun takes(slot: String, minutes: Int) = "Session $slot takes $minutes min"

    private fun blocked(d: VisitDay, today: LocalDate): String? {
        val name = day(d.date, today).replaceFirstChar(Char::uppercase)
        return when (val b = d.block) {
            null -> null
            DayBlock.Test -> "$name is your test day."
            DayBlock.RestBeforeTest -> "$name is the rest day before your test."
            is DayBlock.Taken -> "You already train with ${b.friend} ${on(d.date, today)}."
        }
    }

    // ---- The choices ----

    /** The choices of [part]; [friends] are the ids and names to choose from, [chosen] the one in the sentence. */
    fun choices(f: VisitFacts, part: VisitPart, friends: List<Pair<String, String>> = emptyList(), chosen: String? = null, otherTime: Boolean = false): VisitChoices? {
        val d = f.draft
        if (part == VisitPart.FRIEND) return VisitChoices(part, "Friend", friends.map { (id, name) -> VisitChip(id, name, id == chosen) } + VisitChip(ADD, "Add a friend", false))
        if (d == null || f.days == null) return null
        val day = f.days.firstOrNull { it.date == d.day }
        return when (part) {
            VisitPart.DAY -> VisitChoices(
                part, "Day", f.days.map { VisitChip(it.date.toString(), chipDay(it.date, f.today), it.date == d.day, enabled = it.block == null && times(it, f.now, f.zone).isNotEmpty()) },
                f.days.mapNotNull { blocked(it, f.today) },
            )
            VisitPart.TIME -> {
                val times = (day?.let { times(it, f.now, f.zone) }.orEmpty() + listOf(d.start).filter { !otherTime }).distinct().sorted()
                VisitChoices(
                    part, "Start", times.map { VisitChip(clock(it), clock(it), it == d.start) } + VisitChip(OTHER, "Other time", otherTime && d.start !in times),
                    other = if (otherTime) clock(d.start) else null,
                )
            }
            VisitPart.LENGTH -> {
                val need = need(d, day, f.needs)
                VisitChoices(
                    part, "Length", (LENGTHS + d.minutes + listOfNotNull(need?.takeIf { it > LENGTHS.last() }?.let(::up))).distinct().sorted()
                        .map { VisitChip(it.toString(), "$it min", it == d.minutes, enabled = need == null || it >= need) },
                    listOfNotNull(need?.let { takes(day!!.slot!!, it) + "." }),
                )
            }
            VisitPart.WISH -> VisitChoices(part, "What you would like", SessionNames.PARTS.map { VisitChip(it, SessionNames.part(it), it in d.wish) }, listOf("The app weighs this for both of you and tells you what it leaves out."))
            else -> null
        }
    }

    /** The keys of the chips that are no choice themselves. */
    const val ADD = "+"
    const val OTHER = "other"

    // ---- Elsewhere in the app ----

    /** What Today says about [v] (UX 28.5): the text and its action; null when nothing waits for the user. */
    fun notice(v: Visit, friend: String, now: Instant, zone: ZoneId): Pair<String, String>? {
        val f = VisitFacts(now, zone, friend)
        val asked = v.asking(now.toEpochMilli())
        val before = v.before
        return when {
            v.state == VisitState.CLOSED -> if (v.closedBy == Who.FRIEND && !v.own.seen && v.time.start.isAfter(now)) "$friend can't make it ${at(v.time, f)}" to "Open" else null
            asked == null || v.startedMs != null -> null
            v.askedBy == Who.ME -> if (held(v, f)) null else "You asked $friend to train ${at(asked, f)}" to "Open"
            before == null -> "$friend wants to train ${at(asked, f)}" to "Answer"
            else -> "$friend suggests ${changes(before, asked, f)}" to "Answer"
        }
    }

    /**
     * What a notification says about the friend's last step (UX 28.8, D173); null when there is nothing to tell, also because the
     * user has answered it. [session] is the name of the user's own session, once there is a plan.
     */
    fun news(v: Visit, friend: String, session: String?, now: Instant, zone: ZoneId): VisitNews? {
        val step = v.last?.takeIf { it.by == Who.FRIEND && v.own.session == null } ?: return null
        val f = VisitFacts(now, zone, friend)
        val asked = v.asking(now.toEpochMilli())?.takeIf { v.askedBy == Who.FRIEND }
        val until = asked?.start?.plusMillis(Visit.ANSWER_UNTIL_MS) ?: if (step.kind == StepKind.CLOSE) v.time.start else v.time.end
        fun news(id: String, title: String, text: String) = VisitNews(id, step.id, title.replaceFirstChar(Char::uppercase), text, until).takeIf { until.isAfter(now) }
        return when (step.kind) {
            StepKind.INVITE -> asked?.let { news("N-INVITE", "$friend wants to train together", start(whole(it, f))) }
            StepKind.PROPOSE -> asked?.let {
                val before = v.before
                // The title says what is different; when that is all there is to it, the text only says what the visit is about.
                val rest = if (before != null && minutesOnly(before, it)) at(it, f) else whole(it, f)
                // Without terms to compare with it is still the friend's own invite.
                news("N-TERMS", if (before == null) "$friend changed the invite" else "$friend suggests ${changes(before, it, f)}", "${start(rest)}. Tap to answer.")
            }
            StepKind.ACCEPT -> if (v.stands) news("N-AGREED", "$friend said yes", listOfNotNull(start(whole(v.time, f)), session).joinToString(" · ")) else null
            // A friend who takes a proposal of their own back changes nothing for the user.
            StepKind.KEEP -> if (v.stands && v.askedBy == Who.ME) news("N-KEPT", "$friend keeps it as it was", "You train ${whole(v.time, f)}.") else null
            StepKind.CLOSE -> news("N-DECLINED", "$friend can't make it", start(at(v.time, f)) + if (v.own.event != null) ". $STAYS" else "")
        }
    }

    /** What Today says about an agreed visit of today that its card cannot be about, because of [block] or for another reason. */
    fun aside(friend: String, start: Instant, block: DayBlock?, zone: ZoneId): String = "You train with $friend today at ${clock(start.atZone(zone).toLocalTime())}" + when (block) {
        DayBlock.Test -> ", but it is your test day."
        DayBlock.RestBeforeTest -> ", but it is the rest day before your test."
        else -> "."
    }

    /** A line of the friends page: when, and how it stands. Null for a visit that is over. */
    fun row(v: Visit, friend: String, now: Instant, zone: ZoneId): Pair<String, String>? {
        val f = VisitFacts(now, zone, friend)
        val asked = v.asking(now.toEpochMilli())
        val held = held(v, f)
        if (v.state == VisitState.CLOSED || v.state == VisitState.DONE || (asked == null && !held)) return null
        val status = when {
            asked == null -> "With $friend, ${v.time.minutes} min"
            v.askedBy == Who.ME -> "Waiting for $friend"
            else -> "$friend waits for your answer"
        }
        return start(at(if (held) v.time else asked!!, f)) to status
    }

    // ---- Words ----

    /** "on Thursday at 18:00 for 75 min", each part a tappable word. */
    private fun terms(d: VisitDraft, today: LocalDate): List<VisitWord> {
        val name = day(d.day, today)
        return listOfNotNull(
            if (name in NEAR_DAYS) null else VisitWord("on"), VisitWord(name, VisitPart.DAY), VisitWord("at"), VisitWord(clock(d.start), VisitPart.TIME), VisitWord("for"),
            VisitWord("${d.minutes} min", VisitPart.LENGTH, "."),
        )
    }

    private fun would(d: VisitDraft) = VisitSentence(listOf(VisitWord("I would like"), VisitWord(wish(d.wish), VisitPart.WISH, ".")))

    /** What happens to the challenge session of the day; null on a day without one. */
    private fun session(f: VisitFacts, d: VisitDraft): VisitSentence? {
        val slot = f.days?.firstOrNull { it.date == d.day }?.takeIf { it.block == null }?.slot ?: return null
        return VisitSentence(listOf(VisitWord("Session $slot"), VisitWord(stay(d.other, f.move, f.today), VisitPart.CHALLENGE, ".")))
    }

    private fun stay(other: Boolean, move: SessionMove, today: LocalDate): String = when {
        !other -> "stays"
        move is SessionMove.To -> "moves to " + day(move.date, today)
        move == SessionMove.LeftOut -> "is left out this week"
        else -> "moves to another day"
    }

    private fun compared(old: VisitTime, new: VisitTime, f: VisitFacts): List<VisitWord> {
        fun pair(a: String, b: String, tail: String = "") = if (a == b) listOf(VisitWord(b, tail = tail)) else listOf(VisitWord(a, look = WordLook.OLD), VisitWord(b, tail = tail, look = WordLook.NEW))
        val days = pair(day(old, f).replaceFirstChar(Char::uppercase), day(new, f).replaceFirstChar(Char::uppercase))
        return days + VisitWord("at") + pair(clock(old, f.zone), clock(new, f.zone)) + VisitWord("for") + pair("${old.minutes} min", "${new.minutes} min", ".")
    }

    /** What is different in [new], in words: "Saturday", "18:30", "60 min". */
    private fun parts(old: VisitTime, new: VisitTime, f: VisitFacts): List<String> = listOfNotNull(
        day(new, f).takeIf { it != day(old, f) }, clock(new, f.zone).takeIf { it != clock(old, f.zone) }, "${new.minutes} min".takeIf { new.minutes != old.minutes },
    )

    private fun changes(old: VisitTime, new: VisitTime, f: VisitFacts): String = list(parts(old, new, f)).ifEmpty { whole(new, f) }

    private fun minutesOnly(old: VisitTime, new: VisitTime) = old.start == new.start && old.minutes != new.minutes

    private fun same(d: VisitDraft, t: VisitTime, zone: ZoneId): Boolean = time(d, zone).let { it.startsMs == t.startsMs && it.minutes == t.minutes }

    private fun at(t: VisitTime, f: VisitFacts) = "${on(t.date(f.zone), f.today)} at ${clock(t, f.zone)}"

    private fun whole(t: VisitTime, f: VisitFacts) = "${at(t, f)} for ${t.minutes} min"

    /** [time] of [at] or [whole] at the start of a line: "Thursday at 18:00". */
    private fun start(time: String) = time.removePrefix("on ").replaceFirstChar(Char::uppercase)

    private fun day(t: VisitTime, f: VisitFacts) = day(t.date(f.zone), f.today)

    private fun clock(t: VisitTime, zone: ZoneId): String = clock(t.start.atZone(zone).toLocalTime())

    /** "today", "tomorrow", "Thursday" in the coming days, and with the date after that. */
    fun day(d: LocalDate, today: LocalDate): String = when (ChronoUnit.DAYS.between(today, d)) {
        0L -> NEAR_DAYS[0]
        1L -> NEAR_DAYS[1]
        in 2L..6L -> weekday(d, TextStyle.FULL)
        else -> "${weekday(d, TextStyle.FULL)} ${d.dayOfMonth} ${d.month.getDisplayName(TextStyle.FULL, Locale.ENGLISH)}"
    }

    private fun weekday(d: LocalDate, style: TextStyle): String = d.dayOfWeek.getDisplayName(style, Locale.ENGLISH)

    /** "on Thursday", "today". */
    fun on(d: LocalDate, today: LocalDate): String = day(d, today).let { if (it in NEAR_DAYS) it else "on $it" }

    private fun chipDay(d: LocalDate, today: LocalDate): String = if (d < today.plusDays(2)) day(d, today).replaceFirstChar(Char::uppercase) else "${weekday(d, TextStyle.SHORT)} ${d.dayOfMonth}"

    /** "legs and push"; "anything" without a wish. */
    fun wish(parts: Set<String>): String = list(SessionNames.PARTS.filter { it in parts }.map { SessionNames.part(it).lowercase() }).ifEmpty { "anything" }

    private val NEAR_DAYS = listOf("today", "tomorrow")
    private const val STAYS = "Your own session stays in your calendar."
    private const val UNREAD = "Your challenge could not be read, so its sessions and test day are not counted here."
    private const val PARTS_OF_TERMS = 3
}
