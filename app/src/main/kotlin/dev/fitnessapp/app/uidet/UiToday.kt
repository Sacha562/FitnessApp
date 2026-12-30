package dev.fitnessapp.app.uidet

import dev.fitnessapp.algo.common.Groups
import dev.fitnessapp.algo.planning.today.Excluded
import dev.fitnessapp.algo.planning.today.Reason
import dev.fitnessapp.algo.planning.today.TodayOptions
import dev.fitnessapp.algo.planning.weekplan.FixedItem
import dev.fitnessapp.algo.planning.weekplan.PlanDay
import dev.fitnessapp.algo.planning.weekplan.PlanItem
import dev.fitnessapp.algo.planning.weekplan.WeekPlan
import dev.fitnessapp.algo.planning.weekplan.WeeklyPlanner
import dev.fitnessapp.app.together.PlannedVisit
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.TextStyle
import java.time.temporal.ChronoUnit
import java.util.Locale

/** What Today's one card is about (UX 9.3, D166). */
enum class TodayKind { LOADING, SETUP, ERROR, LIVE, DONE, TEST, TRAIN, VISIT, OPTION, REST, PLANNED_REST }

/** How strongly the app stands behind the main button: do this, your call, against the plan (D166 (2)). */
enum class StartWeight { FILLED, TONAL, TEXT }

/**
 * What the main button does: [SHEET] opens the Change sheet, [SLOT] and [TEST] start the challenge's own session, and [VISIT]
 * starts the user's session of the visit with a friend.
 */
enum class StartAction { NONE, RESUME, GENERAL, SLOT, TEST, VISIT, SHEET, GOALS }

/** [FRIEND] is for what a friend does. */
enum class PillTone { PLAIN, ACCENT, SAFETY, FRIEND }

data class HeroPill(val text: String, val tone: PillTone = PillTone.PLAIN)

data class HeroLine(val name: String, val done: Boolean = false)

/** A later session on a rest or done card: "Session A", "Tomorrow 19:45". */
data class ComingLine(val label: String, val whenText: String)

/** The hero card: one title, one fact line, one reason, the exercise names or the coming sessions, one button. */
data class TodayHero(
    val kind: TodayKind,
    val title: String,
    val pills: List<HeroPill> = emptyList(),
    val facts: String? = null,
    val reason: String? = null,
    val exercises: List<HeroLine> = emptyList(),
    val coming: List<ComingLine> = emptyList(),
    val progress: Float? = null,
    val button: String? = null,
    val weight: StartWeight = StartWeight.FILLED,
    val action: StartAction = StartAction.NONE,
    val canChange: Boolean = false,
    /** The day before a test (REST_BEFORE and the safety rests): training breaks a rule of the challenge. */
    val hard: Boolean = false,
    /** The chip that opens the visit with a friend, on a card whose button belongs to that visit. */
    val visit: String? = null,
)

/** The gym visit with a friend that is today (UX 28.5). */
data class TodayVisit(
    val friend: String,
    val start: Instant,
    val minutes: Int,
    /** The user's own half of the joint plan, null while there is none that counts, and its name. */
    val plan: PlanUi? = null,
    val title: String = "",
    /** Why there is no plan. */
    val note: String? = null,
    /** A challenge session stays in it. */
    val stays: Boolean = false,
    /** The friend has begun. */
    val started: Boolean = false,
    /** The day has become the test day or the rest day before it (`VisitDay.closed`). */
    val closed: Boolean = false,
) {
    val end: Instant get() = start.plusSeconds(minutes * 60L)
}

/** A session that runs or was finished today. */
data class SessionFacts(
    val title: String, val minutes: Int, val setsDone: Int, val setsPlanned: Int = 0, val bests: Int = 0, val exercises: List<HeroLine> = emptyList(),
)

/** The challenge's session of today: [note] is the mode's effect in words ("Half the sets, same weights."). */
data class SlotFacts(
    val name: String, val theme: String?, val start: Instant?, val minutes: Int?, val test: Boolean, val done: Boolean,
    val exercises: List<String> = emptyList(), val note: String? = null,
)

/** A general session as built for the chosen time. */
data class BuiltFacts(val minutes: Int, val exercises: List<String>)

/** The user's own choice for today: a suggested alternative or a custom mix. */
data class OwnFacts(val title: String, val built: BuiltFacts?, val warning: PickWarning? = null)

/** Why a part is a poor idea today: [hint] on its tile, [text] once it is picked. Never a lock (D166 (5)). */
data class PickWarning(val hint: String, val text: String, val safety: Boolean = false)

/** A challenge session next to today, by its spoken name ("session C", "your test"). */
data class NearSlot(val name: String, val test: Boolean)

/** The session slots a challenge trained or plans on one day, by date; the days around today decide [UiToday.pickWarning]. */
data class PickRisk(
    /** The parts the challenge trains itself and keeps fresh ("PULL"), from its contract. */
    val families: Set<String>,
    /** The running safety protocol ("Elbow protocol"), null for none; [oneArmBan] when it forbids one-arm pulls. */
    val protocol: String? = null,
    val oneArmBan: Boolean = false,
    val today: NearSlot? = null,
    val todayDone: Boolean = false,
    val tomorrow: NearSlot? = null,
    val yesterday: NearSlot? = null,
)

/** One tile under "Suggested" in the Change sheet; [optionId] is null for the challenge's session. */
data class Suggestion(val key: String, val title: String, val minutes: Int?, val type: String? = null, val optionId: String? = null)

enum class StripMark { DONE, PLANNED, SUGGESTED, TEST, REST }

data class StripDay(val date: LocalDate, val letter: String, val mark: StripMark, val today: Boolean, val description: String)

/** Everything the hero reads; the screen gathers it, [UiToday] decides. */
data class TodayInputs(
    val now: Instant,
    val zone: ZoneId,
    val today: TodayOptions? = null,
    val card: TodayCard? = null,
    val failed: Boolean = false,
    /** Whether the challenge's part of the day has been read. */
    val challengeRead: Boolean = true,
    /** The challenge exists but could not be read: no session is suggested as if there were none (UX 9.9). */
    val challengeFailed: Boolean = false,
    /** No goals saved and no challenge joined. */
    val setup: Boolean = false,
    val live: SessionFacts? = null,
    val finished: SessionFacts? = null,
    val slot: SlotFacts? = null,
    /** The challenge's mode when it is not the normal one ("Deload week", "Elbow protocol"). */
    val mode: HeroPill? = null,
    /** The engine's own option as built for the chosen time; null while it is being built. */
    val built: BuiltFacts? = null,
    val own: OwnFacts? = null,
    val trainedYesterday: Boolean = false,
    /** This week's plan and next week's, in order. */
    val weeks: List<WeekPlan> = emptyList(),
    val groupLabel: (String) -> String = { it },
    /** The agreed visits with friends (D172). */
    val visits: List<PlannedVisit> = emptyList(),
    /** Today's visit while the user has not trained it, and whether the visits have been read. */
    val visit: TodayVisit? = null,
    val visitRead: Boolean = true,
)

/**
 * Today's one answer (UX 9, D166): which card the day gets, its words and its button. Pure, so every situation of the
 * draft is a unit test; the engine's choice, order and rules come from `today` and `ui.todaycard` unchanged.
 */
object UiToday {
    private const val COMING = 3

    fun hero(i: TodayInputs): TodayHero {
        i.live?.let { return live(it, i.mode) }
        val base = base(i)
        val h = i.own?.let { own(base, it, i) } ?: base
        return i.mode?.let { h.copy(pills = h.pills + it) } ?: h
    }

    private fun live(s: SessionFacts, mode: HeroPill?) = TodayHero(
        TodayKind.LIVE, s.title, listOfNotNull(HeroPill("In progress", PillTone.ACCENT), mode),
        facts = "${s.minutes.coerceAtLeast(0)} min" + if (s.setsPlanned > 0) " · ${s.setsDone} of ${s.setsPlanned} sets" else "",
        exercises = s.exercises, progress = if (s.setsPlanned > 0) (s.setsDone.toFloat() / s.setsPlanned).coerceIn(0f, 1f) else null,
        button = "Resume session", action = StartAction.RESUME,
    )

    /** The card without the user's own choice. */
    private fun base(i: TodayInputs): TodayHero {
        val slot = i.slot
        if (!i.challengeRead || !i.visitRead) return TodayHero(TodayKind.LOADING, "")
        visit(i)?.let { return visitHero(it, i) }
        if (slot != null && !slot.done) return slotHero(slot, i)
        val st = i.card?.state
        val planned = st == CardState.PLANNED || st == CardState.PLANNED_BUT_REST
        if (!planned && (i.finished != null || slot?.done == true)) return doneHero(i)
        if (i.challengeFailed) return error()
        if (i.setup) return TodayHero(
            TodayKind.SETUP, "Set your goals", reason = "Pick what to improve. Your sessions follow.", button = "Set goals", action = StartAction.GOALS,
        )
        val t = i.today
        val c = i.card
        if (t == null || c == null) return if (i.failed) error() else TodayHero(TodayKind.LOADING, "")
        return when (st) {
            CardState.PLANNED -> if (c.variant == "GENERAL") {
                optionHero(TodayKind.TRAIN, i, pill = t.planned?.let { atPill(it.start, it.end, i) })
            } else {
                // The challenge's session has its own card above; without it the challenge could not be read.
                error()
            }
            CardState.OPTIONAL -> optionHero(TodayKind.OPTION, i, pill = "Nothing planned, this fits best")
            CardState.REST, CardState.PLANNED_BUT_REST -> restHero(i, planned)
            CardState.DONE -> doneHero(i)
            else -> error()
        }
    }

    private fun error() = TodayHero(
        TodayKind.ERROR, "No suggestion", reason = "Couldn't work one out. You can still train.", button = "Choose a session", action = StartAction.SHEET,
    )

    /** The visit the card is about. A test and the rest day before it go first, and without the challenge its rules are unknown. */
    private fun visit(i: TodayInputs): TodayVisit? = i.visit?.takeIf { !it.closed && !i.challengeFailed && !(i.slot?.test == true && !i.slot.done) }

    /** The visit with a friend (UX 28.5): the user's half of the joint plan, or until there is one their own session at that time. */
    private fun visitHero(v: TodayVisit, i: TodayInputs): TodayHero {
        val c = i.card
        val slot = i.slot?.takeIf { v.stays && !it.done }
        if (v.plan == null && slot == null && c == null && !i.failed) return TodayHero(TodayKind.LOADING, "")
        val own = if (v.plan != null) null else if (slot != null) slotHero(slot, i) else if (c?.primary != null) optionHero(TodayKind.VISIT, i, null) else null
        val minutes = if (v.plan != null) v.minutes else if (slot != null) slot.minutes else if (own != null) i.built?.minutes ?: UiTrim.minutes(c!!.primary!!.estMinutes) else null
        return TodayHero(
            TodayKind.VISIT, if (v.plan != null) v.title else own?.title ?: "Gym",
            listOfNotNull(HeroPill(atPill(v.start, v.end, i)), if (v.started) HeroPill("${v.friend} has started", PillTone.FRIEND) else null),
            facts = withFriend(v, minutes), reason = if (v.plan != null) v.plan.sentence else v.note,
            exercises = v.plan?.rows?.map { HeroLine(it.name) } ?: own?.exercises.orEmpty(),
            // Nothing to begin with: the user chooses.
            button = if (v.plan == null && own == null) "Choose a session" else "Start with ${v.friend}",
            // Without a plan the engine's advice to rest stands, but two people have agreed to go.
            weight = if (v.plan == null && slot == null && c?.state == CardState.PLANNED_BUT_REST) StartWeight.TONAL else StartWeight.FILLED,
            action = if (v.plan == null && own == null) StartAction.SHEET else StartAction.VISIT, canChange = true,
            visit = if (v.plan != null) "See the plan" else "Open the visit",
        )
    }

    private fun withFriend(v: TodayVisit, minutes: Int?): String = "With ${v.friend}" + (minutes?.let { " · ~$it min" } ?: "")

    private fun slotHero(s: SlotFacts, i: TodayInputs): TodayHero = TodayHero(
        if (s.test) TodayKind.TEST else TodayKind.TRAIN, s.name, listOfNotNull(s.start?.let { HeroPill(atPill(it, it.plusSeconds(60L * (s.minutes ?: 0)), i)) }),
        facts = listOfNotNull(s.theme, s.minutes?.let { "~$it min" }).joinToString(" · ").ifEmpty { null },
        reason = if (s.test) "These tests decide your next block." else s.note,
        exercises = s.exercises.map { HeroLine(it) }, button = "Start " + SessionNames.inline(s.name),
        action = if (s.test) StartAction.TEST else StartAction.SLOT, canChange = !s.test,
    )

    /** "Today 19:45", and "Planned 19:45, still open" once that session's time has passed (D42). */
    private fun atPill(start: Instant, end: Instant, i: TodayInputs): String =
        if (i.now.isAfter(end)) "Planned ${time(start, i.zone)}, still open" else "Today ${time(start, i.zone)}"

    private fun optionHero(kind: TodayKind, i: TodayInputs, pill: String?): TodayHero {
        val c = i.card!!
        val p = c.primary ?: return error()
        val minutes = i.built?.minutes ?: UiTrim.minutes(p.estMinutes)
        return TodayHero(
            kind, SessionNames.label(p.label), listOfNotNull(pill?.let { HeroPill(it) }), facts = "~$minutes min",
            reason = closeLine(c) ?: reasonLine(p.reasons, i), exercises = i.built?.exercises.orEmpty().map { HeroLine(it) },
            button = "Start " + SessionNames.inline(SessionNames.label(p.label)), action = StartAction.GENERAL, canChange = true,
        )
    }

    private fun restHero(i: TodayInputs, planned: Boolean): TodayHero {
        val c = i.card!!
        val t = i.today!!
        val hard = c.variant == "HARD"
        val name = SessionNames.type(t.planned?.type) ?: "Gym"
        return TodayHero(
            if (planned) TodayKind.PLANNED_REST else TodayKind.REST, if (planned && !hard) "Better to rest" else "Rest day",
            if (planned) listOf(HeroPill("$name planned" + (t.planned?.start?.let { " " + time(it, i.zone) } ?: ""))) else emptyList(),
            reason = (if (planned) stopped(t.restReasons) else null) ?: reasonLine(t.restReasons, i), coming = coming(i),
            button = if (hard) "Log a session anyway" else if (planned) "Start anyway" else "Train anyway",
            weight = if (hard) StartWeight.TEXT else StartWeight.TONAL,
            action = if (planned && !hard && c.primary != null) StartAction.GENERAL else StartAction.SHEET, hard = hard,
        )
    }

    private fun doneHero(i: TodayInputs): TodayHero {
        val f = i.finished
        val sets = f?.setsDone ?: 0
        return TodayHero(
            TodayKind.DONE, f?.title ?: i.slot?.name ?: "Session", listOf(HeroPill("Done today")),
            facts = f?.let {
                listOfNotNull(
                    "${it.minutes} min", if (sets == 1) "1 set" else "$sets sets",
                    if (it.bests == 1) "1 new best" else if (it.bests > 1) "${it.bests} new bests" else null,
                ).joinToString(" · ")
            },
            coming = coming(i), button = "Start another session", weight = StartWeight.TEXT, action = StartAction.SHEET,
        )
    }

    /**
     * The user's own choice on top of [base]: it keeps the planned gym time of a general day, and is "Your choice" next to
     * a challenge session, which keeps its own. The button turns grey when the app advises against it. In a visit without a plan
     * it is what the user does there; a plan for two stays, and the choice is a session next to it.
     */
    private fun own(base: TodayHero, o: OwnFacts, i: TodayInputs): TodayHero {
        val visit = visit(i)?.takeIf { base.kind == TodayKind.VISIT }
        if (visit != null && visit.plan == null && !(visit.stays && i.slot?.done == false)) return base.copy(
            title = o.title, facts = withFriend(visit, o.built?.minutes), reason = o.warning?.text ?: visit.note, exercises = o.built?.exercises.orEmpty().map { HeroLine(it) },
            button = "Start with ${visit.friend}", weight = if (o.warning != null) StartWeight.TONAL else StartWeight.FILLED, action = StartAction.VISIT,
        )
        val rest = base.kind == TodayKind.REST || base.kind == TodayKind.PLANNED_REST
        val at = i.today?.planned?.takeIf { it.kind == "general" }
        val slotOpen = i.slot?.takeIf { !it.done }
        val keepsTime = at != null && slotOpen == null && (base.kind == TodayKind.TRAIN || base.kind == TodayKind.PLANNED_REST)
        return TodayHero(
            if (keepsTime) TodayKind.TRAIN else TodayKind.OPTION, o.title,
            listOf(HeroPill(if (keepsTime) atPill(at!!.start, at.end, i) else "Your choice")),
            facts = o.built?.let { "~${it.minutes} min" },
            reason = when {
                base.hard -> hardLine(i.today?.restReasons.orEmpty())
                o.warning != null -> o.warning.text
                visit != null -> if (i.now.isAfter(visit.end)) "Your visit with ${visit.friend} stays open today." else "You still train with ${visit.friend} at ${time(visit.start, i.zone)}."
                slotOpen != null -> "${slotOpen.name} stays open this week."
                else -> null
            },
            exercises = o.built?.exercises.orEmpty().map { HeroLine(it) }, button = "Start " + SessionNames.inline(o.title),
            weight = if (rest || o.warning != null) StartWeight.TONAL else StartWeight.FILLED,
            action = StartAction.GENERAL, canChange = true, hard = base.hard,
        )
    }

    private fun hardLine(rs: List<Reason>): String {
        val r = rs.firstOrNull() ?: return "Today is a rest day."
        return if (r.code == "REST_BEFORE") "Breaks the rest day before ${spokenSlot(r.params["slot"], your = true)}." else "Your safety protocol asks for rest today."
    }

    /** The red line in the sheets on a hard rest day. */
    fun hardBanner(t: TodayOptions?): String = hardLine(t?.restReasons.orEmpty()).let { if (it.startsWith("Breaks")) "This b" + it.drop(1) else it }

    // ---- Sentences ----

    /** "Legs or push alone are about as good." for a close call (UX 9.3, C53). */
    private fun closeLine(c: TodayCard): String? {
        if (c.variant != "CLOSE") return null
        val names = c.alternatives.take(2).map { SessionNames.label(it.label) }
        if (names.isEmpty()) return null
        val parts = c.primary?.label?.let { SessionNames.label(it) }?.takeIf { " + " in it }?.lowercase()?.split(" + ").orEmpty()
        val alone = names.all { it.lowercase() in parts }
        val list = names.mapIndexed { n, s -> if (n == 0) s else SessionNames.inline(s) }.joinToString(" or ")
        return list + (if (alone) " alone" else "") + (if (names.size > 1 || names[0] == "Legs") " are" else " is") + " about as good."
    }

    /** What stops a planned session (D167), for the codes that other cards show as a chip or not at all. */
    private fun stopped(reasons: List<Reason>): String? = when (reasons.firstOrNull()?.code) {
        "TIME_SHORT" -> "There is too little time for a useful session."
        "GAP_DAY" -> "It is too close to another heavy pull session."
        "HEAVY_LOWER_GAP" -> "It is too close to another heavy leg session."
        else -> null
    }

    /** The one reason a card shows: the volume it closes first, then the others in their precedence. */
    internal fun reasonLine(reasons: List<Reason>, i: TodayInputs): String? = reasons
        .sortedWith(compareBy<Reason>({ WHY_FIRST.indexOf(it.code).let { n -> if (n < 0) WHY_FIRST.size else n } }, { it.cls }, { -kotlin.math.abs(it.weight) }, { it.code }))
        .firstNotNullOfOrNull { sentence(it, i) }

    private val WHY_FIRST = listOf("SAFETY_PROTOCOL", "SAFETY_JOINT", "REST_BEFORE", "VOLUME_DEFICIT")

    /** A reason code as one plain sentence; null for the codes the card already shows elsewhere. */
    internal fun sentence(r: Reason, i: TodayInputs): String? {
        val p = r.params
        return when (r.code) {
            "SAFETY_PROTOCOL" -> "Your safety protocol asks for rest today."
            "SAFETY_JOINT" -> "Your ${p["joint"]?.lowercase() ?: "joint"} needs rest today."
            "REST_BEFORE" -> {
                val at = instant(p["when"])
                val day = at?.let { dayWord(it.atZone(i.zone).toLocalDate(), i) }
                val who = spokenSlot(p["slot"], your = true)
                (if (day != null) "${who.replaceFirstChar(Char::uppercase)} is $day at ${time(at, i.zone)}. " else "") +
                    if (day == "tomorrow") "No gym the day before." else "No gym before $who."
            }
            "DELOAD_WEEK" -> "Deload week: fewer sets."
            "VOLUME_DEFICIT" -> p["group"]?.let { g ->
                val name = i.groupLabel(g)
                "$name ${if (g in SINGULAR) "has" else "have"} had ${whole(p["done"], up = false)} of ${whole(p["target"], up = true)} sets this week."
            }
            "REENTRY" -> p["group"]?.let { "A lighter start for ${i.groupLabel(it).lowercase()} after a break." }
            "BETTER_OTHER_DAY" -> p["type"]?.let { label ->
                val name = SessionNames.label(label)
                "$name ${if (name == "Legs") "fit" else "fits"} better on ${p["day"]?.lowercase()?.replaceFirstChar(Char::uppercase)}."
            }
            "MAX_VISITS" -> "This week's ${p["max"]} gym visits are taken."
            "NO_SLOT" -> "No free time left today."
            "RECOVERING" -> if (i.trainedYesterday) "You are still recovering from yesterday." else "Your muscles are still recovering."
            "LOW_SYSTEMIC" -> p["pct"]?.let { "Your body is $it % recovered." }
            "HEAVY_LOWER_GAP" -> "Your last heavy leg session was too recent."
            "RUN_NEAR" -> "There is a run close to this session."
            "NOT_NEEDED" -> "You are on track for this week."
            else -> null
        }
    }

    private fun spokenSlot(slot: String?, your: Boolean = false): String = when {
        slot == null || slot.isEmpty() -> "your next session"
        slot == "TEST" -> if (your) "your test" else "the test"
        slot.length <= 2 -> "session $slot"
        else -> SessionNames.inline(slot)
    }

    /** The groups whose English name is singular ("Chest has had ..."). */
    private val SINGULAR = setOf("chest", "upper_back", "lower_back")

    /** Whole sets, as nobody counts "3.42 of 6" sets: done rounds down and the target up, so an open group never reads as met. */
    private fun whole(s: String?, up: Boolean): String {
        val v = s?.toDoubleOrNull() ?: 0.0
        return (if (up) kotlin.math.ceil(v - 1e-6) else kotlin.math.floor(v + 1e-6)).toInt().toString()
    }

    private fun instant(s: String?): Instant? = s?.let { runCatching { Instant.parse(it) }.getOrNull() }

    private fun whenWord(s: String?, i: TodayInputs): String = instant(s)?.let { " " + dayWord(it.atZone(i.zone).toLocalDate(), i) } ?: ""

    /** "today", "tomorrow", then the weekday. */
    private fun dayWord(d: LocalDate, i: TodayInputs): String = when (ChronoUnit.DAYS.between(i.now.atZone(i.zone).toLocalDate(), d)) {
        0L -> "today"
        1L -> "tomorrow"
        else -> "on " + d.dayOfWeek.getDisplayName(TextStyle.FULL, Locale.ENGLISH)
    }

    internal fun time(t: Instant, zone: ZoneId): String = t.atZone(zone).let { "%02d:%02d".format(Locale.ROOT, it.hour, it.minute) }

    // ---- Coming sessions and the week strip ----

    private val COMING_KINDS = setOf(FixedItem.KIND_CHALLENGE, FixedItem.KIND_TEST, FixedItem.KIND_PLANNED_GYM, FixedItem.KIND_VISIT, WeeklyPlanner.KIND_RECOMMENDED)

    /** What a visit adds after the challenge session that stays in it is no session of its own. */
    private fun addsToSession(x: PlanItem) = x.kind == FixedItem.KIND_VISIT && x.slot != null

    /** The next sessions of the coming six days, at most [COMING]. */
    internal fun coming(i: TodayInputs): List<ComingLine> {
        val today = i.now.atZone(i.zone).toLocalDate()
        return i.weeks.flatMap { it.days }.filter { it.date.isAfter(today) && it.date.isBefore(today.plusDays(7)) }
            .flatMap { d -> d.items.filter { it.kind == FixedItem.KIND_TEST || (it.kind in COMING_KINDS && !addsToSession(it) && d.status != "blocked") }.map { d.date to it } }
            .sortedBy { it.second.start }.take(COMING)
            .map { (d, x) ->
                val day = if (d == today.plusDays(1)) "Tomorrow" else d.dayOfWeek.getDisplayName(TextStyle.FULL, Locale.ENGLISH)
                val visit = i.visits.firstOrNull { it.has(x) && it.date(i.zone) == d }
                ComingLine(visit?.let(SessionNames::visit) ?: itemName(x), day + " " + time(x.start, i.zone))
            }
    }

    private fun itemName(x: PlanItem): String =
        if (x.kind == FixedItem.KIND_PLANNED_GYM) SessionNames.type(x.type) ?: "Gym" else SessionNames.label(x.label)

    /** Monday to Sunday of [week] for the strip (UX 9.7); [trained] adds the days with a finished session. */
    fun strip(week: WeekPlan, today: LocalDate, trained: Set<LocalDate>): List<StripDay> = week.days.map { stripDay(it, today, it.date in trained) }

    /** The strip before the planner has run: only what was trained. */
    fun strip(monday: LocalDate, today: LocalDate, trained: Set<LocalDate>): List<StripDay> =
        (0L..6L).map { monday.plusDays(it) }.map { d -> stripDay(PlanDay(d, "free", emptyList(), null), today, d in trained) }

    private fun stripDay(d: PlanDay, today: LocalDate, trained: Boolean): StripDay {
        val kinds = d.items.map { it.kind }
        val mark = when {
            trained || kinds.any { it == FixedItem.KIND_DONE || it == FixedItem.KIND_DONE_GENERAL } -> StripMark.DONE
            FixedItem.KIND_TEST in kinds -> StripMark.TEST
            d.status == "blocked" -> StripMark.REST
            kinds.any { it == FixedItem.KIND_CHALLENGE || it == FixedItem.KIND_PLANNED_GYM || it == FixedItem.KIND_VISIT } -> StripMark.PLANNED
            WeeklyPlanner.KIND_RECOMMENDED in kinds -> StripMark.SUGGESTED
            else -> StripMark.REST
        }
        val name = d.date.dayOfWeek.getDisplayName(TextStyle.FULL, Locale.ENGLISH)
        val word = when (mark) {
            StripMark.DONE -> "trained"
            StripMark.TEST -> "test day"
            StripMark.PLANNED -> "planned"
            StripMark.SUGGESTED -> "suggested"
            StripMark.REST -> "rest"
        }
        return StripDay(d.date, name.take(1), mark, d.date == today, "$name, $word" + if (d.date == today) ", today" else "")
    }

    // ---- The Change and Custom sheets ----

    /** The challenge sessions next to [today] from the plans' [weeks]; [trained] are the challenge slots finished per day. */
    fun risk(base: PickRisk?, weeks: List<WeekPlan>, trained: Map<LocalDate, List<String>>, today: LocalDate, testSlot: String?): PickRisk? {
        base ?: return null
        fun near(slot: String) = if (slot == testSlot) NearSlot("your test", true) else NearSlot("session $slot", false)
        fun planned(d: LocalDate) = weeks.flatMap { it.days }.filter { it.date == d }.flatMap { it.items }
            .firstOrNull { it.kind == FixedItem.KIND_CHALLENGE || it.kind == FixedItem.KIND_TEST }?.slot?.let(::near)
        val done = trained[today]?.firstOrNull()?.let(::near)
        return base.copy(today = done ?: planned(today), todayDone = done != null, tomorrow = planned(today.plusDays(1)), yesterday = trained[today.minusDays(1)]?.firstOrNull()?.let(::near))
    }

    /**
     * The sessions the Change sheet offers: the plan with a friend first, then today's challenge session, or the engine's
     * options with its choice first. None when the challenge could not be read, as on the card (UX 9.9): the options may miss
     * its rules.
     */
    fun suggestions(i: TodayInputs): List<Suggestion> {
        if (i.challengeFailed) return emptyList()
        val visit = visit(i)?.takeIf { it.plan != null } ?: return options(i)
        val first = Suggestion("visit", "With ${visit.friend}", visit.minutes)
        // The challenge session that stays is part of the plan.
        return if (visit.stays) listOf(first) else (listOf(first) + options(i)).take(COMING)
    }

    private fun options(i: TodayInputs): List<Suggestion> {
        val slot = i.slot
        if (slot != null && !slot.done) return if (slot.test) emptyList() else listOf(Suggestion("slot", slot.name, slot.minutes))
        val c = i.card ?: return emptyList()
        val t = i.today ?: return emptyList()
        return when (c.state) {
            CardState.PLANNED, CardState.OPTIONAL -> listOfNotNull(c.primary) + c.alternatives
            CardState.PLANNED_BUT_REST, CardState.REST -> if (c.variant == "HARD") emptyList() else listOfNotNull(c.primary) + c.alternatives
            else -> emptyList()
        }.filter { it.sessionType != null }.distinctBy { it.optionId }.map { o ->
            val built = i.built?.minutes.takeIf { o.optionId == t.primaryOptionId && c.primary != null }
            Suggestion(o.optionId, SessionNames.label(o.label), built ?: UiTrim.minutes(o.estMinutes), o.sessionType, o.optionId)
        }.take(COMING)
    }

    /**
     * "Not today: pull (session C tomorrow)" (UX 9.5): the parts the suggestions leave out and why, null for none. The
     * gap day's light pull is not repeated next to the family it belongs to.
     */
    fun notToday(excluded: List<Excluded>, max: Int, now: Instant, zone: ZoneId): String? {
        val i = TodayInputs(now, zone)
        val out = excluded.sortedBy { it.cls }.mapNotNull { x ->
            when (x.reasonCode) {
                "PROTECT_REST" -> x.subject to "${x.subject.lowercase()} (${bareSlot(x.params["slot"])}${whenWord(x.params["when"], i)})"
                "GAP_DAY" -> Groups.familyOf(x.subject).let { f -> f to "heavy ${f.lowercase()} (next to ${bareSlot(x.params["slot"])})" }
                "HEAVY_LOWER_GAP" -> "LEGS" to "legs (heavy legs too recently)"
                else -> null
            }
        }.distinctBy { it.first }.take(max).joinToString(", ") { it.second }
        return out.ifEmpty { null }?.let { "Not today: $it" }
    }

    private fun bareSlot(slot: String?): String = if (slot == "TEST") "test" else spokenSlot(slot)

    /** Why [family] is a poor idea today; null when nothing speaks against it. */
    fun pickWarning(r: PickRisk?, family: String): PickWarning? {
        if (r == null || family !in r.families) return null
        val part = SessionNames.part(family)
        val low = part.lowercase()
        r.protocol?.let { return PickWarning("Light only", "$it: only light ${if (r.oneArmBan) "two-arm " else ""}${low}s.", safety = true) }
        val t = r.today
        val n = r.tomorrow
        val y = r.yesterday
        fun up(s: NearSlot) = if (s.test) "Test" else s.name.replaceFirstChar(Char::uppercase)
        return when {
            t != null && r.todayDone -> PickWarning("Trained today", "You already trained $low today in ${t.name}.")
            t != null -> PickWarning("${up(t)} today", "${up(t)} today already trains $low.")
            n != null && n.test -> PickWarning("Test tomorrow", "$part today can lower your test result.")
            n != null -> PickWarning("${up(n)} tomorrow", "$part today can weaken ${n.name} tomorrow.")
            y != null -> PickWarning("${up(y)} yesterday", "You are still recovering from ${y.name}.")
            else -> null
        }
    }

    /** The warning of a whole mix: that of its first protected part. */
    fun pickWarning(r: PickRisk?, families: Set<String>): PickWarning? =
        SessionNames.PARTS.filter { it in families }.firstNotNullOfOrNull { pickWarning(r, it) }
}
