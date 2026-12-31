package dev.fitnessapp.app.ui.live

import dev.fitnessapp.app.platform.AppClock
import dev.fitnessapp.algo.challenge.cds.ProtectedWindowSpec
import dev.fitnessapp.algo.challenge.contract.ChallengeContract
import dev.fitnessapp.algo.challenge.contract.ContractBuilder
import dev.fitnessapp.algo.challenge.enrollment.EnrollmentState
import dev.fitnessapp.algo.common.Groups
import dev.fitnessapp.algo.core.params.ParamView
import dev.fitnessapp.algo.planning.SessionTagRule
import dev.fitnessapp.algo.prescription.warnings.ConstraintFacts
import dev.fitnessapp.algo.prescription.warnings.Warning
import dev.fitnessapp.algo.prescription.warnings.Warnings
import dev.fitnessapp.algo.prescription.warnings.WindowHit
import dev.fitnessapp.algo.selection.catalog.CatalogExercise
import dev.fitnessapp.algo.selection.elig.AddOnFilter
import dev.fitnessapp.algo.selection.elig.EligContext
import dev.fitnessapp.algo.selection.elig.HardWindow
import dev.fitnessapp.algo.selection.elig.LightPullRule
import dev.fitnessapp.app.AppContainer
import dev.fitnessapp.app.together.VisitView
import dev.fitnessapp.app.ui.challenges.ChallengeWeek
import dev.fitnessapp.app.ui.challenges.HabitDays
import dev.fitnessapp.data.challenge.HabitExercise
import dev.fitnessapp.data.db.entity.WorkoutSessionEntity
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.time.Instant
import java.time.LocalDate

/**
 * WE-S4 for a session and the exercises the user added to it (B15.2, C11, C12, C50, D5): the active challenge's week plan
 * says whether the day is a rest day before a slot (OAP: the test, D164) and which session tags a gap day keeps out; its
 * contract gives the hard protected windows and the add-on limits of a challenge session. Session tags follow the definition's
 * `sessionTagRules` over the session's general exercises and their planned sets (CHALLENGE_ENGINE 8.3).
 */
object ChallengeConstraints {
    private val PULL_FAMILY = listOf("lats", "upper_back", "biceps", "forearms")

    /** What the active challenge says about a session's day and time (C11, C12, C33, C34); null without an active one. */
    class Day(
        val contract: ChallengeContract,
        val restDay: Boolean,
        val challengeDay: Boolean,
        val gapTags: List<String>,
        val windows: List<WindowHit>,
        val addOnSlot: dev.fitnessapp.algo.challenge.contract.AddOnSlot?,
        val slot: String?,
        /** The definition's protected windows by id, for the warning text. */
        val windowSpecs: Map<String, ProtectedWindowSpec> = emptyMap(),
        /** The habits due on the session's day with their exercise and dose (D59). */
        val habits: List<HabitExercise> = emptyList(),
        /** The slots of the rule that makes the day a rest day ([restDay]), for the notice's text. */
        val restDaySlots: List<String> = emptyList(),
        /** The gap day's light-pull rule applies (C50): not on a challenge day, nor when the user picked pull themself (D166). */
        val gapDay: Boolean = !challengeDay,
    ) {
        /** The session tags no general work of the day may carry: the gap day's and the safety state's ([forbiddenSessionTags]). */
        val forbiddenSessionTags: List<String> get() = forbiddenSessionTags(contract, gapTags)

        /** The groups that direct work of the day leaves alone: the challenge's own, those of a hard window, and those its add-on may not train. */
        val keptGroups: Set<String> get() = (contract.ownsMuscles + windows.filter { !it.allGym }.flatMap { it.groups } + addOnSlot?.forbidGroups.orEmpty()).toSet()
    }

    /**
     * The day's forbidden session tags (ALGORITHMS_PLANNING 12.3): the gap rule's [gapTags] (C11) and the safety
     * state's from the [contract] (C33). The one place that joins them: suggested sessions, add-ons, swaps and the week
     * plan's availability all read it. A challenge day has no gap tags and no light-pull rule, so there the safety state's
     * tags are the only thing that keeps grip and elbow-flexor work out during the elbow protocol.
     */
    fun forbiddenSessionTags(contract: ChallengeContract, gapTags: List<String>): List<String> = (gapTags + contract.forbiddenSessionTags).distinct()

    suspend fun day(c: AppContainer, session: WorkoutSessionEntity): Day? {
        val d = day(
            c, Instant.ofEpochMilli(session.started_at ?: AppClock.nowMs()), LocalDate.parse(session.local_date),
            session.challenge_slot, session.habit_id,
        ) ?: return null
        return if (pickedByUser(c, session)) lifted(d, session.families.map { it.uppercase() }.toSet()) else d
    }

    /** Whether [session] is the user's own mix: Today recorded `start_custom` on it when it started (UX 9.5, D166). */
    private suspend fun pickedByUser(c: AppContainer, session: WorkoutSessionEntity): Boolean =
        session.families.isNotEmpty() && c.sessionRepository.eventsOfTypes(listOf("today_action")).any { it.session_id == session.id && action(it.payload) == "start_custom" }

    /**
     * [d] without what the user's own choice of [families] overrides (ALGORITHMS_PLANNING 7.10, D166), as `Building.pick`
     * does for the build: the hard windows on those groups, the gap day's tags and its light-pull rule. The warning came
     * with the choice, so the session does not repeat it per exercise. A window on all training and the safety state stay.
     */
    internal fun lifted(d: Day, families: Set<String>): Day {
        val groups = families.flatMap { Groups.FAMILIES[it].orEmpty() }.toSet()
        val tags = SessionTagRule.parse(d.contract.sessionTagRules).any { r -> r.tag in d.gapTags && r.groups.any { it in groups } }
        return Day(
            d.contract, d.restDay, d.challengeDay, if (tags) d.contract.forbiddenSessionTags else d.gapTags,
            d.windows.filter { w -> w.allGym || w.groups.none { it in groups } }, d.addOnSlot, d.slot, d.windowSpecs, d.habits, d.restDaySlots,
            gapDay = d.gapDay && "PULL" !in families,
        )
    }

    private fun action(payload: String): String? = runCatching { Json.parseToJsonElement(payload).jsonObject["action"]?.jsonPrimitive?.contentOrNull }.getOrNull()

    /** [day] for a session that does not exist yet (the New session sheet, D62): its start [at], [date] and [slot]; [view] for a visit being planned (D172). */
    suspend fun day(c: AppContainer, at: Instant, date: LocalDate, slot: String?, habitId: String? = null, view: VisitView? = null): Day? {
        val enrollment = c.challenges.open().firstOrNull() ?: return null
        val f = c.challenges.folded(enrollment.id)
        if (f.state.status != EnrollmentState.ACTIVE) return null
        val (input, plan) = ChallengeWeek.plan(c, f, c.challengeFacts.facts(f.def, f.state), at, view = view)
        val contract = ContractBuilder.build(f.def, c.params, f.state, plan, AppContainer.CHANGEOVER_MIN)
        val habits = if (slot == null && habitId == null) {
            runCatching { c.challengeSessions.habitExercises(HabitDays.of(c, f, date, input, plan)) }.getOrDefault(emptyList())
        } else {
            emptyList()
        }
        val rest = plan.blockedDays.firstOrNull { it.date == date && it.scope == "all_gym" }
        return Day(
            contract,
            restDay = rest != null,
            challengeDay = slot != null || plan.sessions.any { it.date == date },
            gapTags = plan.blockedDays.filter { it.date == date && it.scope == "tags" }.flatMap { it.tags }.distinct(),
            windows = contract.protectedWindows.filter { it.mode == "hard" && !at.isBefore(it.from) && at.isBefore(it.to) }
                .map { WindowHit(it.id, it.groups, it.regions, it.sessionTags, it.scope == "all_gym") },
            // Its own slot's, not the week plan's: that has the slot on another day when the user trains it earlier or later, and
            // without a calendar event it no longer has a slot whose suggested time is near (`challenge.plan.lead_min`).
            addOnSlot = slot?.let { ContractBuilder.addOnSlot(f.def, it) },
            slot = slot,
            windowSpecs = f.def.doc.integration.protectedWindows.associateBy { it.id },
            habits = habits,
            restDaySlots = f.def.doc.schedule.hard.firstOrNull { it.id == rest?.ruleId }?.slots.orEmpty(),
        )
    }

    /** WE-S4 notices with their copy (keyed by [textKey]): the window or rule and what of the exercise it keeps out. */
    class Checked(val warnings: List<Warning>, val texts: Map<String, String>)

    fun textKey(w: Warning): String = w.entity + "|" + w.suggestion

    /**
     * ELIG-1's constraints for a general exercise of [session] (12.2, D53): stations, preferences, the contract's joint
     * flags and forbidden tags, the day's forbidden session tags (C11, C33) and light pull (C50), the hard windows and the add-on slot.
     */
    suspend fun eligContext(c: AppContainer, session: WorkoutSessionEntity, prefs: Map<String, dev.fitnessapp.algo.selection.pref.PrefValue>): EligContext =
        eligContext(c, day(c, session), prefs)

    /** [eligContext] from a [Day] already read (null without an active challenge). */
    suspend fun eligContext(c: AppContainer, d: Day?, prefs: Map<String, dev.fitnessapp.algo.selection.pref.PrefValue>): EligContext =
        eligContext(d, c.selection.stations(), prefs, c.params.fork())

    /** [eligContext] on the facts alone: the [stations] of the gym (null: not known), [prefs] and the params. */
    internal fun eligContext(d: Day?, stations: Set<String>?, prefs: Map<String, dev.fitnessapp.algo.selection.pref.PrefValue>, p: ParamView): EligContext {
        if (d == null) return EligContext(availableStations = stations, prefs = prefs)
        return eligContext(
            d.contract, stations, prefs, p, d.gapDay, d.gapTags, d.windows.filter { !it.allGym }.map { HardWindow(it.id, it.groups, it.regions) },
        ).copy(addOn = d.addOnSlot?.let { AddOnFilter(it.allowPatterns, it.maxGripDemand, it.forbidGroups, emptyList()) })
    }

    /** ELIG-1's context for a general session under [contract] (12.2), also for the days the week plan weighs. */
    internal fun eligContext(
        contract: ChallengeContract, stations: Set<String>?, prefs: Map<String, dev.fitnessapp.algo.selection.pref.PrefValue>, p: ParamView,
        gapDay: Boolean, gapTags: List<String>, hard: List<HardWindow>,
    ): EligContext = EligContext(
        availableStations = stations, prefs = prefs, jointFlags = contract.jointFlags, forbidExerciseTags = contract.forbiddenExerciseTags,
        gapDay = gapDay, forbiddenSessionTags = forbiddenSessionTags(contract, gapTags), hardWindows = hard,
        lightPull = LightPullRule(p.int("challenge.contract.gap_day_pull_max_grip_demand"), p.double("challenge.contract.gap_day_pull_biceps_coef_below")),
    )

    /**
     * WE-S4 for [session]: the rest-day notice once, from the start of a general gym session, also while it is still
     * empty (D103, D164); then the checks of its general exercises. A due habit's exercise within the habit's dose is that habit (D59):
     * it is checked like the habit, which the challenge plans itself, so neither its own window check nor its sets
     * toward a session tag apply. A session tag is charged only to the exercises that contribute to it: three
     * pressing exercises do not become grip-heavy because a hang made the session so.
     */
    suspend fun warnings(c: AppContainer, session: WorkoutSessionEntity, items: List<ExerciseItem>): Checked {
        val none = Checked(emptyList(), emptyMap())
        val general = items.filter { it.se.challenge_item_key == null && it.se.status != "removed" }
        // The challenge plans its own sessions and habits: no rest-day notice for those.
        val generalGym = session.kind == "gym" && session.challenge_slot == null && session.habit_id == null
        if (general.isEmpty() && !generalGym) return none
        val d = day(c, session) ?: return none
        val out = ArrayList<Warning>()
        val texts = HashMap<String, String>()
        // None when the user already chose "Log a session anyway" on the Today screen that day before starting it (UX 9.3):
        // that choice is the acknowledgement (D103).
        if (generalGym) {
            restNotice(session.id, d.restDay, d.restDaySlots, d.windows, d.windowSpecs)?.takeUnless { loggedAnyway(c, session) }?.let { (w, text) ->
                out += w
                texts[textKey(w)] = text
            }
        }
        val added = general.filterNot { habitDose(it, general, d.habits) }
        if (added.isEmpty()) return Checked(out, texts)
        val p = c.params.fork()
        val contract = d.contract
        // The add-on block of a challenge session (D5, C34): its forbidden groups and tags bind like a hard window.
        val addOn = d.addOnSlot?.let { a -> WindowHit("addon.${d.slot}", a.forbidGroups, emptyList(), a.forbidSessionTags, allGym = false) }
        val windows = exerciseWindows(d.windows) + listOfNotNull(addOn)
        val tags = sessionTags(c, added, contract.sessionTagRules)
        val maxGrip = p.int("challenge.contract.gap_day_pull_max_grip_demand")
        val bicepsBelow = p.double("challenge.contract.gap_day_pull_biceps_coef_below")
        for (item in added) {
            val groups = groups(c, item.ex)
            val regions = item.ex.jointStress.filterValues { it >= 2 }.keys.toList()
            val own = tags.filter { contributes(c, item, contract.sessionTagRules[it]) }.toSet()
            val facts = ConstraintFacts(
                // D103: the rest day is about the session, not each exercise; it is raised once above.
                restDayBefore = false, hardWindows = windows,
                gapDay = d.gapDay, gapForbiddenTags = d.gapTags, sessionTags = own, groups = groups, regions = regions,
                pullFamily = PULL_FAMILY.any { (groups[it] ?: 0.0) >= CREDIT_COEFF },
                lightPull = item.ex.gripDemand <= maxGrip && (groups["biceps"] ?: 0.0) < bicepsBelow,
            )
            for (w in Warnings.constraint("session_exercise:${item.se.id}", facts)) {
                out += w
                val id = w.suggestion?.removePrefix("rule_override:") ?: continue
                val hit = windows.firstOrNull { it.id == id } ?: continue
                windowText(c, item.ex.nameEn, hit, d.windowSpecs[id], groups, regions, own)?.let { texts[textKey(w)] = it }
            }
        }
        return Checked(out, texts)
    }

    /**
     * The one notice about training at all (entity `session:<id>`) with its text: the session's day is a rest day, or it
     * starts inside an `all_gym` protected window (D164). Null when neither holds.
     */
    internal fun restNotice(
        sessionId: String, restDay: Boolean, restDaySlots: List<String>, windows: List<WindowHit>, specs: Map<String, ProtectedWindowSpec>,
    ): Pair<Warning, String>? {
        val entity = "session:$sessionId"
        if (restDay) {
            val before = restDaySlots.takeIf { it.isNotEmpty() }?.let(::slotNames) ?: "a challenge session"
            return Warnings.constraint(entity, ConstraintFacts(restDayBefore = true)).single() to "No gym session the day before $before."
        }
        val hit = windows.filter { it.allGym }.minByOrNull { it.id } ?: return null
        val text = specs[hit.id]?.let { "No gym training within ${it.hours} h ${it.relation} ${slotNames(it.slots)}." } ?: "No gym training at this time."
        return Warnings.constraint(entity, ConstraintFacts(hardWindows = listOf(hit))).single() to text
    }

    /** The windows checked per exercise: an `all_gym` window concerns the session, whatever the exercise ([restNotice]). */
    internal fun exerciseWindows(windows: List<WindowHit>): List<WindowHit> = windows.filterNot { it.allGym }

    private fun slotNames(slots: List<String>): String = slots.joinToString(" or ") { if (it == "TEST") "a test day" else "session $it" }

    /** "Log a session anyway" (`today_action` `log_anyway`) on [session]'s local date, at most a few minutes after it started. */
    private suspend fun loggedAnyway(c: AppContainer, session: WorkoutSessionEntity): Boolean {
        val start = session.started_at ?: return false
        return c.sessionRepository.eventsOfTypes(listOf("today_action")).any { ev ->
            action(ev.payload) == "log_anyway" && ev.occurred_at <= start + LOG_ANYWAY_SLACK_MS &&
                java.time.Instant.ofEpochMilli(ev.occurred_at).atZone(dev.fitnessapp.app.planning.PlanningFacts.ZONE).toLocalDate().toString() == session.local_date
        }
    }

    /** The `log_anyway` event is written from a coroutine as the session starts, so it may land just after `started_at`. */
    private const val LOG_ANYWAY_SLACK_MS = 5 * 60_000L

    /** D59: [item] is a due habit's exercise and the session's sets of it stay within the habit's dose. */
    private fun habitDose(item: ExerciseItem, items: List<ExerciseItem>, habits: List<HabitExercise>): Boolean {
        val h = habits.firstOrNull { it.exerciseId == item.se.exercise_id } ?: return false
        return items.filter { it.se.exercise_id == h.exerciseId }.sumOf { sets(it) } <= h.maxRows
    }

    /** "<name>: <what> within <n> h before|after session <slot>; the challenge keeps this out." from the definition. */
    private fun windowText(
        c: AppContainer, name: String, hit: WindowHit, spec: ProtectedWindowSpec?, groups: Map<String, Double>, regions: List<String>, tags: Set<String>,
    ): String? {
        spec ?: return null
        val window = "within ${spec.hours} h ${spec.relation} ${slotNames(spec.slots)}"
        val labels = c.catalogModel.taxonomy
        val what = hit.groups.filter { (groups[it] ?: 0.0) >= CREDIT_COEFF }.map { g -> labels.activeGroups.firstOrNull { it.id == g }?.labelEn ?: g } +
            hit.regions.filter { it in regions }.map { r -> labels.regions.firstOrNull { it.id == r }?.labelEn ?: r.replace('_', ' ') } +
            hit.sessionTags.filter { it in tags }.map { it.replace('_', '-') + " work" }
        if (what.isEmpty()) return null
        return "$name: ${what.distinct().joinToString(", ")} $window; the challenge keeps this out."
    }

    private fun groups(c: AppContainer, ex: CatalogExercise): Map<String, Double> =
        c.catalogModel.taxonomy.activeGroups.associate { it.id to c.catalogModel.groupCoeff(ex, it.id) }.filterValues { it > 0.0 }

    private fun sets(i: ExerciseItem) = maxOf(i.planned, i.workingDone).toDouble()

    /** The session tags of the general exercises (planned sets times the group credit, C44), per the definition's rules. */
    private fun sessionTags(c: AppContainer, items: List<ExerciseItem>, rules: JsonObject): Set<String> {
        val out = HashSet<String>()
        for ((tag, rule) in rules) {
            val r = runCatching { rule.jsonObject }.getOrNull() ?: continue
            val min = r["minHardSets"]?.jsonPrimitive?.intOrNull ?: continue
            val groups = r["groups"]?.jsonArray?.mapNotNull { it.jsonPrimitive.contentOrNull }.orEmpty()
            val credit = if (groups.isNotEmpty()) {
                items.sumOf { i -> val g = groups(c, i.ex); sets(i) * (groups.maxOfOrNull { g[it] ?: 0.0 }?.takeIf { it >= CREDIT_COEFF } ?: 0.0) }
            } else {
                val grip = r["minGripDemand"]?.jsonPrimitive?.intOrNull ?: continue
                items.filter { it.ex.gripDemand >= grip }.sumOf { sets(it) }
            }
            val joint = r["orJointStress"]?.jsonObject?.any { (k, v) -> items.any { (it.ex.jointStress[k] ?: 0) >= (v.jsonPrimitive.intOrNull ?: Int.MAX_VALUE) } } == true
            if (credit >= min || joint) out += tag
        }
        return out
    }

    /** Whether [item] counts toward a session tag under its [rule]: the rule's group credit, grip demand or joint stress. */
    private fun contributes(c: AppContainer, item: ExerciseItem, rule: kotlinx.serialization.json.JsonElement?): Boolean {
        val r = runCatching { rule?.jsonObject }.getOrNull() ?: return false
        val groups = r["groups"]?.jsonArray?.mapNotNull { it.jsonPrimitive.contentOrNull }.orEmpty()
        val g = groups(c, item.ex)
        val byGroup = groups.isNotEmpty() && groups.any { (g[it] ?: 0.0) >= CREDIT_COEFF }
        val byGrip = groups.isEmpty() && r["minGripDemand"]?.jsonPrimitive?.intOrNull?.let { item.ex.gripDemand >= it } == true
        val byJoint = r["orJointStress"]?.jsonObject?.any { (k, v) -> (item.ex.jointStress[k] ?: 0) >= (v.jsonPrimitive.intOrNull ?: Int.MAX_VALUE) } == true
        return byGroup || byGrip || byJoint
    }

    /** A group coefficient that earns set credit (C44). */
    private const val CREDIT_COEFF = 0.5
}
