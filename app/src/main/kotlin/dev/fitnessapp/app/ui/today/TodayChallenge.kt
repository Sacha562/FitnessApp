package dev.fitnessapp.app.ui.today

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.fitnessapp.algo.challenge.cds.CompiledDefinition
import dev.fitnessapp.algo.challenge.cds.Modes
import dev.fitnessapp.algo.challenge.contract.ChallengeContract
import dev.fitnessapp.algo.challenge.contract.ContractBuilder
import dev.fitnessapp.algo.challenge.eca.RuleEnv
import dev.fitnessapp.algo.challenge.fitexpr.DateV
import dev.fitnessapp.algo.challenge.fitexpr.QV
import dev.fitnessapp.algo.challenge.materialize.Materializer
import dev.fitnessapp.algo.challenge.plan.TodayAdvisor
import dev.fitnessapp.algo.common.Groups
import dev.fitnessapp.algo.core.clock.Week
import dev.fitnessapp.app.AppContainer
import dev.fitnessapp.app.planning.PromptPlans
import dev.fitnessapp.app.session.SessionService
import dev.fitnessapp.app.together.DayVisit
import dev.fitnessapp.app.together.VisitStart
import dev.fitnessapp.app.ui.challenges.ChallengeLines
import dev.fitnessapp.app.ui.challenges.ChallengeTexts
import dev.fitnessapp.app.ui.challenges.ChallengeWeek
import dev.fitnessapp.app.ui.challenges.HabitDays
import dev.fitnessapp.app.ui.common.ChipButton
import dev.fitnessapp.app.ui.common.ChoiceChips
import dev.fitnessapp.app.ui.live.PAIN_KINDS
import dev.fitnessapp.app.ui.theme.Fit
import dev.fitnessapp.app.uidet.HeroPill
import dev.fitnessapp.app.uidet.PickRisk
import dev.fitnessapp.app.uidet.PillTone
import dev.fitnessapp.app.uidet.SlotFacts
import dev.fitnessapp.app.uidet.UiTrim
import dev.fitnessapp.data.challenge.FoldedEnrollment
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.temporal.ChronoUnit

/**
 * The challenge part of Today (UX 9, CHALLENGE_ENGINE 7.6): today's session or the one "train now" allows, the home
 * exercises, the mode and safety state, and which parts the challenge keeps for itself ([risk], without the days around
 * today, which the week plan adds).
 */
data class TodayChallengeUi(
    val enrollmentId: String,
    val program: String,
    val paused: Boolean = false,
    /** The challenge's session of today, done or not; null on a day without one. */
    val slot: SlotFacts? = null,
    val slotId: String? = null,
    val testSlot: String? = null,
    /** The session "train now" allows today on a day without one (7.6), and its name ("Session C"). */
    val nowSlot: String? = null,
    val nowName: String? = null,
    val mode: HeroPill? = null,
    /** The running safety protocol: "Elbow protocol · day 3 of 14" and what it changes. */
    val safety: Pair<String, String>? = null,
    val risk: PickRisk? = null,
    /** The HOME checklist (UX 9.6). */
    val habits: List<HabitRowUi> = emptyList(),
)

/** How a habit row is completed (UX 9.6): quick-done by its checkbox, or through the home mini-session (Start). */
enum class HabitAction { QUICK, START, NONE }

/** One row of the home habits checklist: "[ ] 2-arm hang 17:15 4-5 sets, 2-3 min total (deload: scaled)". */
data class HabitRowUi(
    val habitId: String,
    val name: String,
    val time: String,
    val dose: String?,
    /** "done", "skipped: session A today", "off: elbow protocol", "deload: scaled"; null while simply due. */
    val status: String?,
    val done: Boolean,
    val action: HabitAction,
    /** The row opens the mini-session (habits with an exercise). */
    val hasSession: Boolean,
    val measureToday: Boolean,
)

class TodayChallengeViewModel(private val c: AppContainer) : ViewModel() {
    private val _ui = MutableStateFlow<TodayChallengeUi?>(null)
    val ui: StateFlow<TodayChallengeUi?> = _ui

    /** Whether [ui] was read at least once: null then means no challenge. */
    private val _loaded = MutableStateFlow(false)
    val loaded: StateFlow<Boolean> = _loaded

    /** Whether the last read failed: [ui] is null then too, but there may be a challenge. */
    private val _failed = MutableStateFlow(false)
    val failed: StateFlow<Boolean> = _failed
    private val _sheet = MutableStateFlow<PreSheet?>(null)

    /**
     * The readiness sheet waiting before a slot's session (UX 16.3): the prompts of `ui.prompts`, with the elbow check
     * required by templates with `requiresReadiness: ["elbow"]` (CHALLENGE_ENGINE 11).
     */
    val sheet: StateFlow<PreSheet?> = _sheet
    private val _notice = MutableStateFlow<Pair<String, String>?>(null)
    val notice: StateFlow<Pair<String, String>?> = _notice
    private val _busy = MutableStateFlow(false)
    val busy: StateFlow<Boolean> = _busy

    /** A quick-done waiting out its Undo window (UX 9.6): nothing is written until it passes. */
    private val _pendingQuick = MutableStateFlow<String?>(null)
    val pendingQuick: StateFlow<String?> = _pendingQuick
    private var quickJob: kotlinx.coroutines.Job? = null
    private var habitDay: dev.fitnessapp.data.challenge.HabitDay? = null

    fun refresh() {
        viewModelScope.launch {
            val r = withContext(Dispatchers.Default) { runCatching { build() }.onFailure { android.util.Log.w("TodayChallenge", "challenge not read", it) } }
            _ui.value = r.getOrNull()
            _failed.value = r.isFailure
            _loaded.value = true
        }
    }

    private suspend fun build(): TodayChallengeUi? {
        val e = c.challenges.open().firstOrNull { it.status == "active" || it.status == "paused" } ?: return null
        val f = c.challenges.folded(e.id)
        val def = f.def
        val program = ChallengeTexts.title(def)
        val testSlot = def.doc.structure.block.testSlot
        if (f.state.status == "paused") return TodayChallengeUi(e.id, program, paused = true, testSlot = testSlot)
        val facts = c.challengeFacts.facts(def, f.state)
        val (input, plan) = ChallengeWeek.plan(c, f, facts, c.clock.now())
        val today = Week.localDate(input.now, input.zone)
        val contract = ContractBuilder.build(def, c.params, f.state, plan, AppContainer.CHANGEOVER_MIN)
        val injury = f.state.mode == Modes.INJURY
        val base = TodayChallengeUi(
            e.id, program, testSlot = testSlot, mode = TodayModes.pill(f.state.mode), safety = if (injury) TodayModes.safety(f, contract, today) else null,
            risk = PickRisk(
                families = (contract.ownsMuscles + def.doc.integration.protectedWindows.flatMap { it.groups }).map { Groups.familyOf(it) }.toSet(),
                protocol = if (injury) ChallengeTexts.mode(f.state.mode) else null, oneArmBan = TodayModes.oneArmBan(contract),
            ),
            habits = habits(f, today, input, plan),
        )
        val advice = TodayAdvisor.advise(def, c.params, input, plan)
        fun name(slot: String) = Materializer.templateFor(def, f.state, slot)?.name?.get("en") ?: "Session $slot"
        val slot = advice.slot
        if (advice.kind == "challenge" && slot != null) {
            val done = plan.sessions.any { it.date == today && it.slot == slot && it.source == "done" }
            val sp = if (done) null else runCatching { c.challengeSessions.materialize(e.id, slot, today, eventMinutes(e.id, slot, today)) }.getOrNull()
            val theme = name(slot).substringAfter(": ", "").replaceFirstChar(Char::uppercase).ifEmpty { null }
            return base.copy(
                slotId = slot,
                slot = SlotFacts(
                    name(slot).substringBefore(':'), if (injury && slot != testSlot) "Lighter version" else theme, advice.start,
                    sp?.estMin?.toDouble()?.let(UiTrim::minutes), test = slot == testSlot, done = done,
                    exercises = sp?.let { ChallengeLines.names(it) }.orEmpty(), note = TodayModes.note(def, f.state.mode),
                ),
            )
        }
        val now = TodayAdvisor.advise(def, c.params, input, plan, trainNow = true)
        val nowSlot = if (now.kind == "challenge" && now.reasons == listOf("train_now")) now.slot else null
        return base.copy(nowSlot = nowSlot, nowName = nowSlot?.let { name(it).substringBefore(':') })
    }

    /** Today by the app's clock, as the rest of the screen reads it. */
    private fun today(): LocalDate = Week.localDate(c.clock.now(), ChallengeWeek.ZONE)

    /** C49: a calendar event matched to this slot today sets the time budget (its length minus the changeover). */
    private fun eventMinutes(enrollmentId: String, slot: String, today: LocalDate): Int? {
        val event = c.calendar.snapshot.value.anchors.firstOrNull {
            it.kind == dev.fitnessapp.algo.core.calendar.AnchorKind.CHALLENGE_SESSION && it.enrollmentId == enrollmentId && it.slot == slot && it.localDate == today
        }
        return event?.let { java.time.Duration.between(it.beginUtc, it.endUtc).toMinutes().toInt() }?.takeIf { it > AppContainer.CHANGEOVER_MIN }
    }

    /** UX 9.6: today's habits with their dose, state and how they are completed. */
    private suspend fun habits(
        f: dev.fitnessapp.data.challenge.FoldedEnrollment, today: LocalDate,
        input: dev.fitnessapp.algo.challenge.plan.PlanInput, plan: dev.fitnessapp.algo.challenge.plan.ChallengeWeekPlan,
    ): List<HabitRowUi> {
        val day = HabitDays.of(c, f, today, input, plan)
        habitDay = day
        return day.rows.map { r ->
            val h = f.def.doc.habits.single { it.id == r.habitId }
            val p = h.prescription
            val hasSession = p["exercise"] != null
            // Per-set targets or stop flags need the per-set log (the plank, D33); otherwise the checkbox logs it as prescribed.
            val quick = !hasSession || (p["hold_s"] == null && p["stopSetOn"] == null)
            val due = r.state == "DUE" || r.state == "SCALED"
            HabitRowUi(
                habitId = r.habitId, name = h.name["en"] ?: r.habitId, time = r.time.toString(), dose = HabitTexts.dose(r.dose),
                status = HabitTexts.status(r, day.input.facts.weekPlanSlots[today].orEmpty(), f.state.vars), done = r.state == "DONE",
                action = when {
                    !due -> HabitAction.NONE
                    quick -> HabitAction.QUICK
                    else -> HabitAction.START
                },
                hasSession = hasSession && (due || r.state == "DONE"), measureToday = r.measureToday,
            )
        }
    }

    /** The checkbox (UX 9.6): logged after the Undo window, so an undone tap writes nothing. */
    fun quickDone(habitId: String) {
        val u = _ui.value ?: return
        quickJob?.cancel()
        _pendingQuick.value = habitId
        quickJob = viewModelScope.launch {
            kotlinx.coroutines.delay(QUICK_UNDO_MS)
            quickEnded = habitId to System.currentTimeMillis()
            _pendingQuick.value = null
            c.appScope.launch {
                runCatching { c.challengeSessions.quickDone(u.enrollmentId, habitId) }
                refresh()
            }
        }
    }

    fun undoQuick() {
        quickJob?.cancel()
        quickJob = null
        _pendingQuick.value?.let { quickEnded = it to System.currentTimeMillis() }
        _pendingQuick.value = null
    }

    /** When a habit's Undo window closed: a late tap on the Undo spot must not open the row (P5). */
    private var quickEnded: Pair<String, Long>? = null

    /** The row or its Start chip: the home mini-session (a Live Session with `kind = home`, C34). */
    fun startHabit(habitId: String, onOpen: (String) -> Unit) {
        val day = habitDay ?: return
        val ended = quickEnded
        if (ended != null && ended.first == habitId && System.currentTimeMillis() - ended.second < QUICK_TAP_GUARD_MS) return
        viewModelScope.launch {
            _busy.value = true
            val id = runCatching { withContext(Dispatchers.Default) { c.challengeSessions.startHabit(day, habitId, "today") } }
                .onFailure { _notice.value = "warn" to (it.message ?: "The habit could not start.") }.getOrNull()
            _busy.value = false
            if (id != null) {
                SessionService.start(c.appContext)
                onOpen(id)
            }
            refresh()
        }
    }

    /** Start: the prompt plan first (UX 9.8); with nothing to ask the session starts at once. [visit]: it is the session of that visit. */
    fun start(slot: String, visit: DayVisit? = null, onOpen: (String) -> Unit) {
        val u = _ui.value ?: return
        if (_busy.value) return
        viewModelScope.launch {
            _busy.value = true
            val sheet = runCatching {
                withContext(Dispatchers.Default) {
                    val f = c.challenges.folded(u.enrollmentId)
                    val elbowRequired = "elbow" in Materializer.templateFor(f.def, f.state, slot)?.requiresReadiness.orEmpty()
                    val plan = c.challengeSessions.materialize(u.enrollmentId, slot, today())
                    val prompts = PromptPlans.plan(c, home = false, plannedFs = PreSession.plannedFs(c, f.def, plan), elbowRequired = elbowRequired)
                    PreSheet(prompts, elbowRequired, System.currentTimeMillis(), slot, visit)
                }
            }.getOrNull()
            _busy.value = false
            if (sheet == null || sheet.plan.pre.isEmpty()) {
                launchSession(slot, visit, onOpen)?.let { id -> sheet?.let { PreSession.record(c, id, null, it.plan, PreAnswers(), System.currentTimeMillis()) } }
            } else {
                _sheet.value = sheet
            }
        }
    }

    /** The sheet's Start (UX 16.3): the elbow answer runs through the safety rules before the session is materialized. */
    fun submitSheet(a: PreAnswers, onOpen: (String) -> Unit) {
        val sheet = _sheet.value ?: return
        val slot = sheet.slot ?: return
        _sheet.value = null
        viewModelScope.launch {
            a.elbow?.let { score -> PreSession.elbow(c, score, a.symptoms).notice?.let(::tell) }
            val id = launchSession(slot, sheet.visit, onOpen) ?: return@launch
            PreSession.record(c, id, sheet, sheet.plan, a, System.currentTimeMillis())
        }
    }

    fun cancelSheet() {
        _sheet.value = null
    }

    /** A message of the challenge (kind, text) on Today, until the user dismisses it; also while another screen is open. */
    fun tell(notice: Pair<String, String>) {
        _notice.value = notice
    }

    fun dismissNotice() {
        _notice.value = null
    }

    private suspend fun launchSession(slot: String, visit: DayVisit?, onOpen: (String) -> Unit): String? {
        val u = _ui.value ?: return null
        _busy.value = true
        val refusal = visit?.let { VisitStart.refusal(c, it) }
        if (refusal != null) {
            tell("info" to refusal)
            _busy.value = false
            refresh()
            return null
        }
        val eventMin = eventMinutes(u.enrollmentId, slot, today())
        // Both or neither, also when the user leaves the page: the session belongs to the visit from its start.
        val (id, planned) = withContext(NonCancellable + Dispatchers.Default) {
            val id = runCatching { c.challengeSessions.start(u.enrollmentId, slot, eventMin) }
                .onFailure { _notice.value = "warn" to (it.message ?: "The session could not start.") }.getOrNull()
            id to (id != null && visit != null && runCatching { VisitStart.challenge(c, visit.visit, id) }.getOrDefault(false))
        }
        _busy.value = false
        if (id != null) {
            SessionService.start(c.appContext)
            onOpen(id)
            // The add-on block after C and A (D62) is built in the background; the live list shows it when stored.
            if (!planned) c.appScope.launch { runCatching { dev.fitnessapp.app.planning.SessionBuild.planAddOn(c, id) } }
        }
        refresh()
        return id
    }
}

/** What a challenge's mode means on Today, from its definition (never per challenge in code, D166). */
internal object TodayModes {
    /** "Deload week", or the safety protocol in the safety colours; null in the normal mode. */
    fun pill(mode: String): HeroPill? = when (mode) {
        "normal" -> null
        Modes.INJURY -> HeroPill(ChallengeTexts.mode(mode), PillTone.SAFETY)
        Modes.DELOAD, Modes.EXTRA_DELOAD -> HeroPill(ChallengeTexts.mode(mode) + " week")
        else -> HeroPill(ChallengeTexts.mode(mode))
    }

    /** "Half the sets, same weights." from the mode's `sets` and `loadFactor` (`inherits` followed); null when it changes neither. */
    fun note(def: CompiledDefinition, mode: String): String? {
        if (mode == Modes.INJURY) return null
        val m = generateSequence(def.modes[mode]?.spec) { s -> s.inherits?.let { def.modes[it]?.spec } }.take(MAX_INHERIT).toList()
        val sets = m.firstNotNullOfOrNull { it.sets }
        val load = m.firstNotNullOfOrNull { it.loadFactor } ?: 1.0
        val volume = if (sets == null) null else if (Regex("sets\\s*/\\s*2\\b").containsMatchIn(sets)) "Half the sets" else "Fewer sets"
        val weights = if (load < 1.0) "lighter weights" else if (volume != null) "same weights" else null
        return listOfNotNull(volume, weights).joinToString(", ").ifEmpty { null }?.let { it.replaceFirstChar(Char::uppercase) + "." }
    }

    fun oneArmBan(contract: ChallengeContract): Boolean = "unilateral_pull" in contract.forbiddenExerciseTags

    /** "Elbow protocol · day 3 of 14" (its start and length when the definition keeps them) and what the protocol changes. */
    fun safety(f: FoldedEnrollment, contract: ChallengeContract, today: LocalDate): Pair<String, String> {
        val start = (f.state.vars["injuryStart"] as? DateV)?.d
        val days = (RuleEnv.effectiveParams(f.def, f.state)["injuryDays"] as? QV)?.v?.toInt()
        val day = start?.let { ChronoUnit.DAYS.between(it, today).toInt() + 1 }?.takeIf { days != null && it in 1..days }
        return ChallengeTexts.mode(f.state.mode) + (day?.let { " · day $it of $days" } ?: "") to
            if (oneArmBan(contract)) "No one-arm pulls, only light two-arm ones." else "Only light work for that joint."
    }

    private const val MAX_INHERIT = 4
}

/** The dose and state wording of a habit row (UX 9.6). */
internal object HabitTexts {
    fun dose(d: dev.fitnessapp.algo.challenge.materialize.HabitDose): String? {
        val parts = ArrayList<String>()
        if (d.sets.isNotEmpty()) parts += d.sets.distinct().joinToString("-") + if (d.sets.max() == 1) " set" else " sets"
        if (d.totalS.isNotEmpty()) {
            val min = d.totalS.map { it.toDouble() / 60.0 }
            parts += min.distinct().joinToString("-") { dev.fitnessapp.app.format.Numbers.num(it, 1) } + " min total"
        }
        d.holdS?.let { parts += dev.fitnessapp.app.format.Numbers.num(it.toDouble(), 1) + " s" + if (d.perSide) "/side" else "" }
        d.addedKg?.takeIf { it.signum() > 0 }?.let { parts += "+ " + dev.fitnessapp.app.format.Numbers.num(it.toDouble(), 2) + " kg" }
        // "4-5 sets, 2-3 min total" (a total over the sets) or "3 sets × 20 s/side" (per set).
        return parts.joinToString(if (d.totalS.isNotEmpty()) ", " else " × ").ifEmpty { null }
    }

    fun status(r: dev.fitnessapp.algo.challenge.materialize.HabitToday, todaySlots: List<String>, vars: Map<String, dev.fitnessapp.algo.challenge.fitexpr.Value>): String? = when (r.state) {
        "DONE" -> "done"
        "SCALED" -> r.reason?.removePrefix("mode:")?.let { "${ChallengeTexts.mode(it).lowercase()}: scaled" }
        "OFF" -> r.reason?.let { reason ->
            when {
                reason.startsWith("mode:") -> "off: " + ChallengeTexts.mode(reason.removePrefix("mode:")).lowercase()
                reason.startsWith("status:") -> "off: " + ChallengeTexts.status(reason.removePrefix("status:")).lowercase()
                else -> "off"
            }
        }
        "SKIPPED" -> "skipped: " + skipReason(r, todaySlots, vars)
        else -> null
    }

    /** Which part of `skipIf` holds today: a `todayHas('<slot>')` with that slot today, or a true `s.<flag>`. */
    private fun skipReason(r: dev.fitnessapp.algo.challenge.materialize.HabitToday, todaySlots: List<String>, vars: Map<String, dev.fitnessapp.algo.challenge.fitexpr.Value>): String {
        if (r.reason?.startsWith("error:") == true) return "could not check the rule"
        val src = r.skipIf.orEmpty()
        Regex("todayHas\\('([A-Z0-9_]+)'\\)").findAll(src).map { it.groupValues[1] }.firstOrNull { it in todaySlots }?.let { return if (it == "TEST") "test day" else "session $it today" }
        Regex("s\\.([a-zA-Z0-9_]+)").findAll(src).map { it.groupValues[1] }
            .firstOrNull { (vars[it] as? dev.fitnessapp.algo.challenge.fitexpr.BoolV)?.b == true }
            ?.let { v -> return v.replace(Regex("([a-z])([A-Z])"), "$1 $2").lowercase() }
        return "today"
    }
}

/** UX 16.3 elbow check: 0-3, with the kind asked at 2 or more (C69); the stop signals start the elbow protocol. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ElbowCheckDialog(onDismiss: () -> Unit, onSubmit: (Int, List<String>) -> Unit) {
    var score by remember { mutableStateOf<Int?>(null) }
    var kinds by remember { mutableStateOf(emptySet<String>()) }
    val labels = listOf(0 to "Fine", 1 to "A trace", 2 to "Some ache", 3 to "Pain")
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("How do your elbows feel?") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                ChoiceChips(labels, labels.firstOrNull { it.first == score }, { it.second }) { score = it.first }
                if ((score ?: 0) >= 2) {
                    Text("What kind?", style = MaterialTheme.typography.labelMedium, color = Fit.Muted)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        PAIN_KINDS.filter { it.second.any { r -> r.startsWith("elbow") } }.forEach { (code, _, label) ->
                            ChipButton(label, code in kinds, { kinds = if (code in kinds) kinds - code else kinds + code }, role = Role.Checkbox)
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = { onSubmit(score!!, kinds.toList()) }, enabled = score != null) { Text("Continue") } },
        dismissButton = { TextButton(onDismiss) { Text("Cancel") } },
    )
}

/** The Undo window of a quick-done habit (UX 9.6 "Undo snackbar"). */
private const val QUICK_UNDO_MS = 5_000L

/** Taps on a row right after its Undo disappeared are ignored for this long (P5: nothing acts under a moving finger). */
private const val QUICK_TAP_GUARD_MS = 1_500L
