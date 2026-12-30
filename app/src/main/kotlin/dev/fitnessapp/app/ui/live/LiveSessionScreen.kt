package dev.fitnessapp.app.ui.live

import dev.fitnessapp.app.platform.AppClock
import android.media.AudioManager
import android.media.ToneGenerator
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.platform.ViewConfiguration
import androidx.compose.ui.zIndex
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import dev.fitnessapp.algo.core.load.LoadMode
import dev.fitnessapp.algo.core.load.LoadScheme
import dev.fitnessapp.app.AppContainer
import dev.fitnessapp.app.format.Numbers
import dev.fitnessapp.app.timer.RestDisplay
import dev.fitnessapp.app.timer.RestTimerReducer
import dev.fitnessapp.app.ui.common.Banner
import dev.fitnessapp.app.ui.common.BannerKind
import dev.fitnessapp.app.ui.common.ChipButton
import dev.fitnessapp.app.ui.common.ChoiceChips
import dev.fitnessapp.app.ui.common.FitTextField
import dev.fitnessapp.app.ui.common.LinkButton
import dev.fitnessapp.app.uidet.WarnMarker
import dev.fitnessapp.algo.prescription.autoreg.SuggestionKind
import dev.fitnessapp.algo.prescription.warnings.Warning
import dev.fitnessapp.app.ui.common.LogChip
import dev.fitnessapp.app.ui.common.MoreSection
import dev.fitnessapp.app.ui.common.Pill
import dev.fitnessapp.app.ui.common.PrimaryButton
import dev.fitnessapp.app.ui.common.ProgressBar
import dev.fitnessapp.app.ui.common.RingTimer
import dev.fitnessapp.app.ui.common.RoundIconButton
import dev.fitnessapp.app.ui.common.SectionLabel
import dev.fitnessapp.app.ui.common.StepperRow
import dev.fitnessapp.app.ui.common.Tile
import dev.fitnessapp.app.ui.common.TileDivider
import dev.fitnessapp.app.ui.common.TonalButton
import dev.fitnessapp.app.ui.common.dutchNames
import dev.fitnessapp.app.ui.common.undoTimeoutMs
import dev.fitnessapp.app.ui.equipment.Checklist
import dev.fitnessapp.app.ui.exercises.CatalogQuery
import dev.fitnessapp.app.ui.theme.Fit
import dev.fitnessapp.app.ui.theme.FitType
import dev.fitnessapp.app.uidet.ChipContext
import dev.fitnessapp.app.uidet.ChipRoute
import dev.fitnessapp.app.uidet.UiGym
import dev.fitnessapp.app.uidet.UiReasonChips
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

private sealed interface Sheet {
    data object Add : Sheet
    data class Skip(val seId: String) : Sheet
    data class Occupied(val seId: String) : Sheet
    data class Swap(val seId: String, val reason: String?, val trigger: String) : Sheet
    data class SwapSearch(val seId: String, val reason: String?) : Sheet
    data class End(val seId: String) : Sheet
    /** [fromList]: opened from a finished row in "N done" (D141); a reopening count switches to the exercise view. */
    data class Sets(val seId: String, val fromList: Boolean = false) : Sheet
    data object Finish : Sheet
    data object Pain : Sheet
    data object Keypad : Sheet
    data object Stack : Sheet
    data object Abandon : Sheet
    data object RuleUndo : Sheet
    data class Why(val content: dev.fitnessapp.app.ui.common.WhyContent) : Sheet
    data object Notes : Sheet
    data object TimeBudget : Sheet
    data object AddOnSkip : Sheet
    data object Reasons : Sheet
}

/**
 * Scrolls the set column without animation so a target (a timer that just started) is fully visible: its top when it
 * sits above the viewport or is taller than it, otherwise just enough to show its bottom.
 */
private class Revealer(private val scroll: ScrollState) {
    var viewport: LayoutCoordinates? = null

    suspend fun reveal(target: LayoutCoordinates) {
        val vp = viewport?.takeIf { it.isAttached } ?: return
        if (!target.isAttached) return
        val top = vp.localPositionOf(target, Offset.Zero).y
        val height = target.size.height
        val delta = when {
            top < 0f || height >= vp.size.height -> top
            top + height > vp.size.height -> top + height - vp.size.height
            else -> return
        }
        scroll.scrollTo(scroll.value + delta.roundToInt())
    }
}

@Composable
fun LiveSessionRoute(c: AppContainer, sessionId: String, onMinimise: (via: String) -> Unit, onFinished: (String) -> Unit, onAbandoned: () -> Unit) {
    val vm: LiveSessionViewModel = viewModel(key = sessionId, factory = viewModelFactory { initializer { LiveSessionViewModel(c, sessionId) } })
    val ui by vm.ui.collectAsState()
    var sheet by remember { mutableStateOf<Sheet?>(null) }
    val profile by remember { c.profiles.observe() }.collectAsState(initial = null)
    // What the in-session time budget trimmed (UX 11.3, D62), shown until OK.
    var trimNotice by remember { mutableStateOf<String?>(null) }
    val routeScope = rememberCoroutineScope()
    BackHandler(onBack = { onMinimise("back") })

    // Keep screen on during the session (F20, ANDROID.md 14.3); holds force it on.
    val view = LocalView.current
    val holding = ui.card?.holdPhase in setOf(HoldPhase.LEAD_IN, HoldPhase.HOLDING)
    DisposableEffect(profile?.keep_screen_on, holding) {
        view.keepScreenOn = (profile?.keep_screen_on ?: true) || holding
        onDispose { view.keepScreenOn = false }
    }

    // The friend of the visit (UX 28.7). A question about what they changed comes up between two sets and stays until it is answered.
    val friend by vm.friend.ui.collectAsState()
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(vm, lifecycle) { lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) { vm.friend.watch() } }
    val ask = friend?.ask
    var asked by remember { mutableStateOf<String?>(null) }
    val askNow = ask != null && sheet == null && UiGym.mayAsk(
        ask, resting = ui.rest?.let { it.purpose == "rest" && it.state == "running" } == true, holding = holding,
        current = ui.card?.item?.se?.id, touched = ui.card?.let { it.taps > 0 || it.holdPhase != HoldPhase.READY } == true,
    )
    LaunchedEffect(ask?.id, askNow) { if (askNow) asked = ask?.id }

    // A timer that starts (a hold's lead-in and clock, a timed item's countdown) snaps fully into view, no animation.
    val setScroll = rememberScrollState()
    val revealer = remember(setScroll) { Revealer(setScroll) }
    val intervalRunning = ui.rest?.let { it.purpose == "interval" && it.state == "running" } == true
    LaunchedEffect(intervalRunning) {
        // The countdown sits in the rest card, the first thing in the column.
        if (intervalRunning) { withFrameNanos {}; setScroll.scrollTo(0) }
    }

    // D124: two full-height views, Exercise (page 0) and Schedule (page 1); the screen always opens on Exercise.
    val pager = rememberPagerState(pageCount = { 2 })
    fun showPage(page: Int) { routeScope.launch { pager.animateScrollToPage(page) } }

    Surface(Modifier.fillMaxSize(), color = Fit.Ground) {
        Column(Modifier.safeDrawingPadding().fillMaxSize().padding(horizontal = 12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Header(ui, { onMinimise("chevron") }, onFinish = {
                if (vm.openExercises().isEmpty()) vm.finish(null, onFinished) else sheet = Sheet.Finish
            }, onAdd = { sheet = Sheet.Add }, onPain = { sheet = Sheet.Pain }, onAbandon = { sheet = Sheet.Abandon },
                onTimeBudget = { sheet = Sheet.TimeBudget })
            ViewSwitch(c, pager.currentPage, ui.rest, onSelect = ::showPage)
            // Swiping is off during a hold's lead-in and hold, so "tap anywhere to stop" never changes the view (D124).
            HorizontalPager(
                pager, Modifier.weight(1f).fillMaxWidth(), pageSpacing = 12.dp, beyondViewportPageCount = 1,
                userScrollEnabled = !holding, verticalAlignment = Alignment.Top,
            ) { page ->
                if (page == 1) {
                    ScheduleList(
                        ui, Modifier.fillMaxSize(), onFocus = { id -> vm.focus(id); showPage(0) },
                        onSets = { id -> sheet = Sheet.Sets(id, fromList = true) }, onAdd = { sheet = Sheet.Add },
                        onReorder = { ids, moved -> vm.reorder(ids, moved, via = "drag") },
                        onAddOnSkip = { sheet = Sheet.AddOnSkip }, onAddOnFamily = { vm.setAddOnFamily(it) },
                    )
                    return@HorizontalPager
                }
                Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (ui.banner == "pain") Banner(
                        "Pain noted, exercise ended. If it hurts, stop and get it checked.",
                        BannerKind.SAFETY, action = "OK", onAction = vm::dismissBanner,
                    )
                    if (ui.banner == "log_failed") Banner("That set could not be saved. Log it again.", BannerKind.SAFETY, action = "OK", onAction = vm::dismissBanner)
                    // UX 17: SAFETY notices stay until acknowledged.
                    ui.warn?.safety?.forEach { n ->
                        Banner(vm.warningText(n), BannerKind.SAFETY, action = "OK", onAction = { vm.dismissWarning(n) },
                            onClick = { sheet = Sheet.Why(vm.warningWhy(n)) })
                    }
                    // UX 11.10 (D14): an in-session rule changed the remaining sets at once; Undo takes it back with a reason.
                    // D156: only on the card of the item it changed; X hides it without undoing the rule.
                    ui.ruleLine?.takeIf { LiveSessionViewModel.ruleLineShows(it, ui.card?.item?.se?.id) }?.let { line ->
                        Banner(line.text, BannerKind.ADVISORY, action = "Undo", onAction = { sheet = Sheet.RuleUndo }, onClose = vm::dismissRuleLine)
                    }
                    // D124: one advisory banner at a time, the next once it is dismissed; the rest behind "N more notes".
                    val warnBanner = ui.warn?.banner
                    when {
                        trimNotice != null -> Banner(trimNotice!!, BannerKind.ADVISORY, action = "OK", onAction = { trimNotice = null })
                        ui.ruleNotice != null -> Banner(ui.ruleNotice!!, BannerKind.ADVISORY, action = "OK", onAction = vm::dismissRuleNotice)
                        warnBanner != null -> Banner(vm.warningText(warnBanner), BannerKind.ADVISORY, action = "Dismiss", onAction = { vm.dismissWarning(warnBanner) },
                            onClick = { sheet = Sheet.Why(vm.warningWhy(warnBanner)) })
                    }
                    // D130: "more" only when an advisory banner shows above the link.
                    val bannerShown = trimNotice != null || ui.ruleNotice != null || warnBanner != null
                    ui.warn?.moreNotes?.takeIf { it > 0 }?.let { n ->
                        LinkButton("$n " + (if (bannerShown) "more " else "") + "note" + if (n == 1) "" else "s", { sheet = Sheet.Notes })
                    }
                    Column(
                        Modifier.weight(1f).onGloballyPositioned { revealer.viewport = it }.verticalScroll(setScroll),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        friend?.let { FriendTile(it.name, it.line) }
                        ui.rest?.let { RestCard(c, it, vm) }
                        ui.suggestion?.let { sg -> SuggestionCard(sg, onApply = vm::applySuggestion, onKeep = vm::keepSuggestion, onWhy = { sheet = Sheet.Why(sg.why) }) }
                        if (ui.switchHint) Pill("Switch to your right side", container = Fit.Accent, content = Fit.OnAccent)
                        val card = ui.card
                        if (card == null) {
                            EmptyAction(ui, onAdd = { sheet = Sheet.Add }, onFinish = { vm.finish(null, onFinished) })
                        } else {
                            val attempt = card.attempt
                            if (attempt != null) {
                                // Phase 3's attempts block uses the test day's attempt card (UX 14.9): Clean or Not clean.
                                dev.fitnessapp.app.ui.testday.AttemptCard(
                                    dev.fitnessapp.app.ui.testday.CardHead(
                                        card.item.ex.nameEn, when (card.side) { "L" -> "Left"; "R" -> "Right"; else -> null },
                                        "Attempt ${card.setNumber} of ${maxOf(card.item.planned, card.setNumber)}",
                                    ),
                                    onClean = { vm.logAttempt(true) }, onFail = { vm.logAttempt(false) }, enabled = ui.rest?.state != "running",
                                    checklist = attempt.checklist,
                                )
                            } else SetCard(card, vm, intervalRunning, onMenu = { action ->
                                when (action) {
                                    "skip" -> sheet = Sheet.Skip(card.item.se.id)
                                    "swap" -> sheet = Sheet.Swap(card.item.se.id, null, "user")
                                    "end" -> sheet = Sheet.End(card.item.se.id)
                                    "sets" -> sheet = Sheet.Sets(card.item.se.id)
                                    "pain" -> sheet = Sheet.Pain
                                    "stack" -> sheet = Sheet.Stack
                                }
                            }, onKeypad = { sheet = Sheet.Keypad }, onWhy = { vm.why(card)?.let { sheet = Sheet.Why(it) } },
                                onReasons = { sheet = Sheet.Reasons },
                                marker = ui.warn?.markers?.get("session_exercise:${card.item.se.id}"), reveal = revealer::reveal)
                        }
                        friend?.let { f -> f.next?.let { NextUpRow(it, f.name) } }
                        Spacer(Modifier.height(2.dp))
                    }
                    // The log row is pinned in the thumb zone (P3, D9); it waits while a rest is counting down, when only
                    // a warm-up card's "Skip warm-up" shows (D132).
                    ui.card?.let { card ->
                        when {
                            card.attempt != null -> {}
                            ui.rest?.state != "running" -> LogRow(card, vm)
                            else -> SkipWarmupRow(card, vm)
                        }
                    }
                }
            }
            UndoBar(ui, vm)
        }
    }

    when (val s = sheet) {
        Sheet.Add -> AddExerciseSheet(c, onDismiss = { sheet = null }) { ex -> vm.addExercise(ex); sheet = null }
        is Sheet.Skip -> ReasonSheet(c, ChipContext.SKIP, "Skip ${nameOf(ui, s.seId)}?", onDismiss = { sheet = null }) { code, pos ->
            when (UiReasonChips.route(code, ChipContext.SKIP)) {
                ChipRoute.DO_LATER -> sheet = Sheet.Occupied(s.seId)
                ChipRoute.PAIN_SHEET -> { vm.skip(s.seId, code, pos); sheet = Sheet.Pain }
                else -> { vm.skip(s.seId, code, pos); sheet = null }
            }
        }
        is Sheet.Occupied -> OccupiedSheet(
            nameOf(ui, s.seId), canSwap = vm.canSwap(s.seId), swapPrimary = vm.swapPrimary(s.seId),
            doNow = vm.doNowTarget(s.seId)?.ex?.nameEn, onDismiss = { sheet = null }, onDoNow = { vm.doNow(s.seId); sheet = null },
            onSwap = { sheet = Sheet.Swap(s.seId, "occupied", "occupied") }, onSkip = { vm.skip(s.seId, "occupied", 1); sheet = null },
        )
        is Sheet.Swap -> SwapSheet(
            nameOf(ui, s.seId), s.reason, s.trigger, options = { vm.swapOptions(s.seId, s.trigger) }, onDismiss = { sheet = null },
            onPick = { option, reason -> vm.swap(s.seId, option.ex, reason, option); sheet = null },
            // D118: a challenge item swaps only within its options, so its sheet has no catalog search.
            onSearch = if (vm.swapPinned(s.seId)) null else { reason -> sheet = Sheet.SwapSearch(s.seId, reason) },
            onSkip = { reason -> if (reason != null) { vm.skip(s.seId, reason, 1); sheet = null } else sheet = Sheet.Skip(s.seId) },
        )
        is Sheet.SwapSearch -> AddExerciseSheet(c, onDismiss = { sheet = null }, title = "Replace ${nameOf(ui, s.seId)}") { ex ->
            vm.swap(s.seId, ex, s.reason, null); sheet = null
        }
        is Sheet.End -> ReasonSheet(c, ChipContext.SKIP, "End ${nameOf(ui, s.seId)}? Logged sets stay.", onDismiss = { sheet = null }) { code, _ ->
            vm.endExercise(s.seId, code)
            sheet = if (code == "pain") Sheet.Pain else null
        }
        Sheet.Finish -> FinishSheet(c, vm.openExercises().map { it.ex.nameEn }, onDismiss = { sheet = null }) { reason ->
            sheet = null
            vm.finish(reason, onFinished)
        }
        Sheet.Pain -> PainSheet(onDismiss = { sheet = null }) { region, side, severity, symptoms ->
            vm.reportPain(region, side, severity, symptoms)
            sheet = null
        }
        Sheet.Keypad -> ui.card?.let { card -> KeypadSheet(card, vm, onDismiss = { sheet = null }) }
        Sheet.Stack -> (ui.card?.scheme as? LoadScheme.Stack)?.let { stack ->
            StackSheet(ui.card?.item?.ex?.nameEn ?: "Machine", stack, onDismiss = { sheet = null }) { unit, start, step, max ->
                vm.saveStack(unit, start, step, max)
                sheet = null
            }
        }
        is Sheet.Sets -> ui.items.firstOrNull { it.se.id == s.seId }?.let { item ->
            SetsDialog(item.planned, minOf(MAX_SETS, maxOf(1, item.workingDone)), onDismiss = { sheet = null }) { n ->
                sheet = null
                vm.setSets(s.seId, n)
                if (s.fromList && n > item.workingDone) showPage(0)
            }
        }
        Sheet.RuleUndo -> AlertDialog(
            onDismissRequest = { sheet = null },
            title = { Text("Undo the rule?") },
            text = { Text("The remaining sets go back to their earlier values. Why?") },
            confirmButton = {
                Row {
                    TextButton(onClick = { sheet = null; vm.undoRule("too_hard") }) { Text("Too hard") }
                    TextButton(onClick = { sheet = null; vm.undoRule("too_easy") }) { Text("Too easy") }
                    TextButton(onClick = { sheet = null; vm.undoRule("other") }) { Text("Other") }
                }
            },
            dismissButton = { TextButton(onClick = { sheet = null }) { Text("Keep") } },
        )
        Sheet.Abandon -> AlertDialog(
            onDismissRequest = { sheet = null },
            title = { Text("Abandon session?") },
            text = { Text("Logged sets are kept; the session is marked abandoned.") },
            confirmButton = { TextButton(onClick = { sheet = null; vm.abandon(onAbandoned) }) { Text("Abandon") } },
            dismissButton = { TextButton(onClick = { sheet = null }) { Text("Keep going") } },
        )
        is Sheet.Why -> dev.fitnessapp.app.ui.common.WhySheet(s.content, onDismiss = { sheet = null }, onShown = { vm.whyOpened(s.content) }, onCopied = vm::traceExported)
        Sheet.Notes -> NotesSheet(ui.warn?.notes.orEmpty(), vm, onDismiss = { sheet = null }) { w -> sheet = Sheet.Why(vm.warningWhy(w)) }
        Sheet.TimeBudget -> TimeBudgetSheet(c, ui.session?.time_budget_min, onDismiss = { sheet = null }) { minutes ->
            sheet = null
            routeScope.launch { trimNotice = vm.setTimeBudget(minutes) ?: "Time budget: $minutes min. Everything still fits." }
        }
        Sheet.Reasons -> ui.card?.let { card -> ReasonFlagSheet(card, vm, onDismiss = { sheet = null }, onPain = { sheet = Sheet.Pain }) }
        Sheet.AddOnSkip -> ReasonSheet(c, ChipContext.SKIP, "Skip the add-on?", onDismiss = { sheet = null }) { code, _ ->
            vm.skipAddOn(code)
            sheet = null
        }
        null -> if (ask != null && ask.id == asked) {
            FriendSheet(ask, friend!!.name, onAnswer = { same -> vm.answerFriend(ask, same); asked = null }, onLater = { asked = null })
        }
    }
}

private fun nameOf(ui: LiveUi, seId: String) = ui.items.firstOrNull { it.se.id == seId }?.ex?.nameEn ?: "exercise"

@Composable
private fun Header(
    ui: LiveUi, onMinimise: () -> Unit, onFinish: () -> Unit, onAdd: () -> Unit, onPain: () -> Unit, onAbandon: () -> Unit,
    onTimeBudget: () -> Unit,
) {
    var now by remember { mutableLongStateOf(AppClock.nowMs()) }
    LaunchedEffect(Unit) { while (true) { now = AppClock.nowMs(); delay(1000) } }
    var menu by remember { mutableStateOf(false) }
    val started = ui.session?.started_at ?: now
    val done = ui.items.sumOf { minOf(it.workingDone, maxOf(it.planned, it.workingDone)) }
    val total = ui.items.filter { it.se.status != "skipped" }.sumOf { maxOf(it.planned, it.workingDone) }
    Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        RoundIconButton(Icons.Rounded.KeyboardArrowDown, "Minimise", onMinimise)
        Column(Modifier.weight(1f).padding(start = 2.dp)) {
            Text(ui.title ?: "Free session", style = MaterialTheme.typography.titleMedium, color = Fit.Ink)
            Text(Numbers.clock((now - started) / 1000) + " · $done of $total sets", style = MaterialTheme.typography.bodySmall, color = Fit.Muted)
        }
        if (ui.pendingCount > 0) Icon(Icons.Rounded.CloudOff, "Changes waiting to upload", tint = Fit.Muted, modifier = Modifier.size(18.dp))
        TonalButton("Finish", onFinish, height = 48.dp, container = Fit.Tile)
        Box {
            RoundIconButton(Icons.Rounded.MoreVert, "Session menu", { menu = true })
            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                DropdownMenuItem(text = { Text("Add exercise") }, onClick = { menu = false; onAdd() })
                DropdownMenuItem(text = { Text("Report pain") }, onClick = { menu = false; onPain() })
                DropdownMenuItem(text = { Text("Time budget") }, onClick = { menu = false; onTimeBudget() })
                DropdownMenuItem(text = { Text("Abandon session") }, onClick = { menu = false; onAbandon() })
            }
        }
    }
    ProgressBar(if (total == 0) 0f else done.toFloat() / total, Modifier.padding(horizontal = 4.dp))
    // C63: the overrun line, once the session runs more than the margin over its budget; it opens the time chips.
    ui.overrun?.let { o ->
        Text(
            "About ${o.overMin} min over your ${o.budgetMin} min. Options: Time budget",
            style = MaterialTheme.typography.bodySmall, color = Fit.Muted,
            modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).clickable(onClick = onTimeBudget).padding(horizontal = 4.dp, vertical = 6.dp),
        )
    }
}

/**
 * Drag-to-reorder of the exercise list (UX 11.4): the dragged row follows the finger and swaps with the row its middle
 * crosses; [order] is the order shown while dragging and after the drop until Room emits it.
 */
private class ListDrag(val list: LazyListState) {
    var order by mutableStateOf<List<String>?>(null)
    var dragged by mutableStateOf<String?>(null)
    private var startOrder: List<String> = emptyList()
    private var startOffset = 0
    private var distance by mutableFloatStateOf(0f)

    private fun info(key: Any?) = list.layoutInfo.visibleItemsInfo.firstOrNull { it.key == key }

    /** [y] is the finger in the list's own coordinates; only an open exercise row can be dragged. */
    fun start(y: Float, ids: List<String>, draggable: (String) -> Boolean): Boolean {
        val at = y + list.layoutInfo.viewportStartOffset
        val row = list.layoutInfo.visibleItemsInfo.firstOrNull { at.toInt() in it.offset until it.offset + it.size } ?: return false
        val id = (row.key as? String)?.takeIf { it in ids && draggable(it) } ?: return false
        startOrder = ids
        order = ids
        dragged = id
        startOffset = row.offset
        distance = 0f
        return true
    }

    /** Moves the dragged row by [dy]; returns how far the list should scroll to keep it in view. */
    fun drag(dy: Float): Float {
        val id = dragged ?: return 0f
        val ids = order ?: return 0f
        distance += dy
        val row = info(id) ?: return 0f
        val top = startOffset + distance
        val middle = (top + row.size / 2f).toInt()
        val target = list.layoutInfo.visibleItemsInfo.firstOrNull { it.key != id && it.key in ids && middle in it.offset until it.offset + it.size }
        if (target != null) {
            val from = ids.indexOf(id)
            val to = ids.indexOf(target.key)
            // Skips a layout that still shows the order before the last swap (the target must lie on the side it moves to).
            if ((to > from) == (target.offset > row.offset)) order = ids.toMutableList().apply { add(to, removeAt(from)) }
        }
        val info = list.layoutInfo
        return when {
            top < info.viewportStartOffset -> top - info.viewportStartOffset
            top + row.size > info.viewportEndOffset -> top + row.size - info.viewportEndOffset
            else -> 0f
        }
    }

    /** The dragged row's shift from its laid-out place. */
    fun shift(id: String): Float = info(id)?.let { startOffset + distance - it.offset } ?: 0f

    /** An interrupted drag puts the rows back. */
    fun cancel() {
        dragged = null
        order = null
    }

    /** Ends the drag; returns the new order and the moved id when the order changed. */
    fun end(): Pair<List<String>, String>? {
        val id = dragged
        dragged = null
        val ids = order
        if (id == null || ids == null || ids == startOrder) { order = null; return null }
        return ids to id
    }
}

@Composable
private fun EmptyAction(ui: LiveUi, onAdd: () -> Unit, onFinish: () -> Unit) {
    Tile(radius = 28.dp, padding = PaddingValues(18.dp), spacing = 12.dp) {
        if (ui.items.isEmpty()) {
            Text("Add your first exercise", style = MaterialTheme.typography.titleLarge)
            PrimaryButton("Add exercise", onAdd, Modifier.fillMaxWidth(), icon = Icons.Rounded.Add)
        } else {
            Text("All exercises done", style = MaterialTheme.typography.titleLarge)
            PrimaryButton("Finish session", onFinish, Modifier.fillMaxWidth())
            TonalButton("Add another exercise", onAdd, Modifier.fillMaxWidth())
        }
    }
}

/**
 * The schedule view (D124, UX 11.4, schedule S1): one row per open exercise with its set dots; done, ended and skipped
 * exercises fold into one "N done" row at the top. Tap jumps; long-press drags an open row (Move up / down in the
 * exercise menu is the accessible alternative).
 */
@Composable
private fun ScheduleList(
    ui: LiveUi, modifier: Modifier, onFocus: (String) -> Unit, onSets: (String) -> Unit, onAdd: () -> Unit, onReorder: (List<String>, String) -> Unit,
    onAddOnSkip: () -> Unit, onAddOnFamily: (dev.fitnessapp.algo.planning.allocator.SessionType) -> Unit,
) {
    val list = rememberLazyListState()
    val drag = remember(list) { ListDrag(list) }
    val scope = rememberCoroutineScope()
    val haptic = LocalHapticFeedback.current
    val openItems = ui.items.filter { it.open }
    val openIds = openItems.map { it.se.id }
    val closed = ui.items.filter { !it.open }
    // The dropped order stays until Room has it, or the open exercises themselves change.
    LaunchedEffect(openIds) { drag.order?.let { o -> if (drag.dragged == null && (o == openIds || o.toSet() != openIds.toSet())) drag.order = null } }
    val byId = ui.items.associateBy { it.se.id }
    val shown = drag.order?.let { o -> o.mapNotNull(byId::get).filter { it.open } + openItems.filter { it.se.id !in o } } ?: openItems
    var doneOpen by rememberSaveable { mutableStateOf(false) }
    // The add-on label sits on its first open exercise.
    val addOn = ui.addOn
    val addOnAnchor = addOn?.let { a ->
        val from = ui.items.indexOfFirst { it.se.id == a.firstItemId }
        if (from < 0) null else ui.items.drop(from).firstOrNull { it.open }?.se?.id
    }
    // The gesture outlives recompositions: it reads the latest rows and callback.
    val items by rememberUpdatedState(ui.items)
    val reorder by rememberUpdatedState(onReorder)
    // Long-press 300 ms starts the drag (UX 11.4).
    val base = LocalViewConfiguration.current
    val config = remember(base) { object : ViewConfiguration by base { override val longPressTimeoutMillis = 300L } }
    CompositionLocalProvider(LocalViewConfiguration provides config) {
    LazyColumn(
        modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(Fit.Tile).pointerInput(drag) {
            detectDragGesturesAfterLongPress(
                onDragStart = { o ->
                    val open = items.filter { it.open }.map { it.se.id }
                    if (drag.start(o.y, drag.order ?: open) { true }) haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                },
                onDrag = { change, d ->
                    if (drag.dragged != null) {
                        change.consume()
                        val scroll = drag.drag(d.y)
                        if (scroll != 0f) scope.launch { list.scrollBy(scroll) }
                    }
                },
                onDragEnd = {
                    drag.end()?.let { (o, id) ->
                        // Only open rows move: the closed ones keep their places in the session's order.
                        val now = items
                        if (o.size == now.count { it.open }) {
                            val next = o.iterator()
                            reorder(now.map { if (it.open) next.next() else it.se.id }, id)
                        } else drag.order = null
                    }
                },
                onDragCancel = drag::cancel,
            )
        },
        state = list, contentPadding = PaddingValues(6.dp),
    ) {
        if (closed.isNotEmpty()) {
            item(key = "done") {
                Row(
                    Modifier.animateItem().fillMaxWidth().heightIn(min = 48.dp).clip(RoundedCornerShape(16.dp))
                        .clickable(role = Role.Button) { doneOpen = !doneOpen }.padding(horizontal = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(Icons.Rounded.Check, null, tint = Fit.Accent, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(10.dp))
                    Text("${closed.size} done", style = MaterialTheme.typography.bodyLarge, color = Fit.Muted, modifier = Modifier.weight(1f))
                    Icon(if (doneOpen) Icons.Rounded.KeyboardArrowUp else Icons.Rounded.KeyboardArrowDown, if (doneOpen) "Hide done" else "Show done", tint = Fit.Muted)
                }
            }
            if (doneOpen) items(closed, key = { it.se.id }) { item ->
                ScheduleRow(item, current = false, Modifier.animateItem(), enabled = drag.dragged == null,
                    onClick = when (LiveSessionViewModel.doneRowTap(item)) {
                        DoneRowTap.SETS -> { { onSets(item.se.id) } }
                        DoneRowTap.FOCUS -> { { onFocus(item.se.id) } }
                        DoneRowTap.NONE -> null
                    })
            }
        }
        items(shown, key = { it.se.id }) { item ->
            val dragging = item.se.id == drag.dragged
            Column(if (dragging) Modifier.zIndex(1f).graphicsLayer { translationY = drag.shift(item.se.id) } else Modifier.animateItem()) {
                if (addOn != null && item.se.id == addOnAnchor) AddOnLabel(addOn, onAddOnSkip, onAddOnFamily)
                ScheduleRow(
                    item, current = item.se.id == ui.focusedId || dragging, Modifier,
                    // Disabled while dragging so lifting the finger after a long-press does not also jump to the row.
                    enabled = drag.dragged == null, onClick = { onFocus(item.se.id) },
                )
            }
        }
        item(key = "add") {
            Row(
                Modifier.animateItem().fillMaxWidth().heightIn(min = 48.dp).clip(RoundedCornerShape(16.dp)).clickable(onClick = onAdd).padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Rounded.Add, null, tint = Fit.Muted, modifier = Modifier.size(22.dp))
                Spacer(Modifier.width(12.dp))
                Text("Add exercise", color = Fit.Muted, style = MaterialTheme.typography.labelLarge)
            }
        }
    }
    }
}

/** One schedule row (D124): name on the left, one dot per set on the right ("3/8" past six sets). */
@Composable
private fun ScheduleRow(item: ExerciseItem, current: Boolean, modifier: Modifier, enabled: Boolean, onClick: (() -> Unit)?) {
    val skipped = item.se.status == "skipped"
    val closed = !item.open
    val total = maxOf(item.planned, item.workingDone)
    val name = item.ex.nameEn + if (item.unilateral) " (L/R)" else ""
    val state = when {
        skipped -> "skipped"
        closed -> "done"
        current -> "current"
        item.se.status == "deferred" -> "later"
        else -> null
    }
    val each = if (item.unilateral && !item.warmupItem) " each side" else ""
    val desc = listOfNotNull(name, state, if (skipped) null else "${item.workingDone} of $total sets done$each").joinToString(", ")
    Row(
        modifier.fillMaxWidth().heightIn(min = 48.dp).clip(RoundedCornerShape(16.dp)).background(if (current) Fit.Raised else Fit.Tile)
            .then(if (onClick != null) Modifier.clickable(enabled = enabled, onClick = onClick) else Modifier)
            .semantics(mergeDescendants = true) { contentDescription = desc }
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (closed && !skipped) {
            Icon(Icons.Rounded.Check, null, tint = Fit.Muted, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(10.dp))
        }
        Text(
            name,
            style = (if (current) MaterialTheme.typography.titleMedium else MaterialTheme.typography.bodyLarge).copy(
                textDecoration = if (skipped) TextDecoration.LineThrough else null,
            ),
            color = if (closed) Fit.Muted else Fit.Ink, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f),
        )
        if (item.se.status == "deferred") Text("later", style = MaterialTheme.typography.labelMedium, color = Fit.Muted, modifier = Modifier.padding(horizontal = 8.dp))
        when {
            skipped -> Text("skipped", style = MaterialTheme.typography.labelLarge, color = Fit.Muted, modifier = Modifier.padding(start = 8.dp))
            total == 0 -> {}
            total > MAX_SET_DOTS -> Text("${item.workingDone}/$total", style = MaterialTheme.typography.labelLarge, color = if (current) Fit.Ink else Fit.Muted, modifier = Modifier.padding(start = 8.dp))
            else -> Row(Modifier.padding(start = 8.dp), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                repeat(total) { i ->
                    val dot = Modifier.size(10.dp).clip(CircleShape)
                    when {
                        i < item.workingDone -> Box(dot.background(if (closed) Fit.Muted else Fit.Accent))
                        i == item.workingDone && current && !closed -> Box(dot.border(2.dp, Fit.Accent, CircleShape))
                        else -> Box(dot.border(1.5.dp, Fit.Outline, CircleShape))
                    }
                }
            }
        }
    }
}

/** More sets than this show as "3/8" instead of dots. */
private const val MAX_SET_DOTS = 6

/** The add-on block's label (D62, D124): muted text, with Skip and the family choice in its menu. */
@Composable
private fun AddOnLabel(a: AddOnUi, onSkip: () -> Unit, onFamily: (dev.fitnessapp.algo.planning.allocator.SessionType) -> Unit) {
    var menu by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth().padding(start = 12.dp, top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        val family = a.family?.let { dev.fitnessapp.app.planning.SessionBuild.label(it) }
        val text = if (a.working) "Add-on · building…" else listOfNotNull("Add-on", family, "~${a.estMin} min").joinToString(" · ")
        Text(text, style = MaterialTheme.typography.labelMedium, color = Fit.Muted, modifier = Modifier.weight(1f))
        Box {
            IconButton(onClick = { menu = true }) { Icon(Icons.Rounded.MoreVert, "Add-on menu", tint = Fit.Muted) }
            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                if (!a.working && a.choices.size > 1) a.choices.filter { it != a.family }.forEach { t ->
                    DropdownMenuItem(text = { Text("Switch to " + dev.fitnessapp.app.planning.SessionBuild.label(t)) }, onClick = { menu = false; onFamily(t) })
                }
                DropdownMenuItem(text = { Text("Skip the add-on") }, onClick = { menu = false; onSkip() })
            }
        }
    }
}

/** The view switch under the header (D124): Exercise · Schedule; on the schedule a running rest shows on Exercise. */
@Composable
private fun ViewSwitch(c: AppContainer, page: Int, rest: dev.fitnessapp.data.db.local.RestTimerEntity?, onSelect: (Int) -> Unit) {
    val digits = rest?.takeIf { it.state == "running" }?.let { t -> (rememberRestDisplay(c, t) as? RestDisplay.Countdown)?.digits }
    Row(Modifier.fillMaxWidth().clip(CircleShape).background(Fit.Tile).padding(2.dp).selectableGroup()) {
        listOf("Exercise", "Schedule").forEachIndexed { i, label ->
            val on = i == page
            val shownDigits = digits?.takeIf { i == 0 && !on }
            Box(
                Modifier.weight(1f).heightIn(min = 48.dp).clip(CircleShape).background(if (on) Fit.Raised else Fit.Tile)
                    .selectable(selected = on, role = Role.Tab, onClick = { onSelect(i) }),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    if (shownDigits != null) "$label · $shownDigits" else label, style = MaterialTheme.typography.labelLarge,
                    color = if (on || shownDigits != null) Fit.Accent else Fit.Muted,
                )
            }
        }
    }
}

@Composable
private fun rememberRestDisplay(c: AppContainer, t: dev.fitnessapp.data.db.local.RestTimerEntity): RestDisplay? {
    var display by remember(t.id) { mutableStateOf<RestDisplay?>(null) }
    LaunchedEffect(t) {
        while (true) {
            display = RestTimerReducer.display(t, AppClock.nowMs(), c.device.elapsedRealtime(), c.device.bootCount())
            delay(200)
        }
    }
    return display
}

/**
 * UX 11.13.2 (D124): a compact row, the countdown in a 112 dp depleting ring beside -15 / Skip / +15 (500 ms input
 * guard). The next set's card sits right under it, so there is no "Up next" box. In overtime the tile hides itself so
 * the set card needs no Skip; the timer stays open until the next set closes it.
 */
@Composable
private fun RestCard(c: AppContainer, t: dev.fitnessapp.data.db.local.RestTimerEntity, vm: LiveSessionViewModel) {
    var display by remember(t.id) { mutableStateOf<RestDisplay?>(null) }
    val haptic = LocalHapticFeedback.current
    var prewarned by remember(t.id) { mutableStateOf(false) }
    LaunchedEffect(t) {
        while (true) {
            val r = RestTimerReducer.remainingMs(t, AppClock.nowMs(), c.device.elapsedRealtime(), c.device.bootCount())
            display = RestTimerReducer.display(t, AppClock.nowMs(), c.device.elapsedRealtime(), c.device.bootCount())
            // Pre-warning: one light tick at 10 s left, only while the UI is visible (ANDROID.md 12.4, C72).
            if (!prewarned && t.state == "running" && r in 1..(c.platformConfig.timerPrewarnS * 1000L)) {
                prewarned = true
                haptic.performHapticFeedback(HapticFeedbackType.SegmentTick)
                vm.prewarned(t.id)
            }
            delay(200)
        }
    }
    if (display is RestDisplay.Overtime) return
    val shownAt = remember(t.id) { AppClock.nowMs() }
    val guard = { AppClock.nowMs() - shownAt > 500 }
    // An interval is the countdown of a timed warm-up item (D33): its name, and Done instead of Skip.
    val interval = t.purpose == "interval"
    val running = t.state == "running"
    Tile(radius = 28.dp, padding = PaddingValues(12.dp), spacing = 6.dp) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Box(Modifier.size(112.dp), contentAlignment = Alignment.Center) {
                (display as? RestDisplay.Countdown)?.let { d ->
                    RingTimer(d.barFraction.toFloat(), Modifier.size(112.dp), stroke = 8.dp) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(d.digits, style = FitType.RestDigits.copy(fontSize = 30.sp, lineHeight = 32.sp, letterSpacing = (-0.5).sp), color = Fit.Ink)
                            Text(if (interval) t.label ?: "Interval" else "Rest", style = MaterialTheme.typography.labelMedium, color = Fit.Muted,
                                maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(horizontal = 14.dp))
                        }
                    }
                }
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    // Holding repeats in timer.longPressStepS steps (UX 11.13.6).
                    TonalButton("−15 s", { if (guard()) vm.adjustRest(-c.platformConfig.timerAdjustStepS) }, Modifier.weight(1f), enabled = running, height = 52.dp,
                        onRepeat = { if (guard()) vm.adjustRest(-c.platformConfig.timerLongPressStepS) })
                    TonalButton("+15 s", { if (guard()) vm.adjustRest(c.platformConfig.timerAdjustStepS) }, Modifier.weight(1f), enabled = running, height = 52.dp,
                        onRepeat = { if (guard()) vm.adjustRest(c.platformConfig.timerLongPressStepS) })
                }
                TonalButton(if (interval) "Done" else "Skip", { if (guard()) vm.skipRest() }, Modifier.fillMaxWidth(), height = 52.dp)
            }
        }
        if (t.alarm_mode == "inexact") Text("Alarm may ring late", color = Fit.Advisory, style = MaterialTheme.typography.bodySmall)
    }
}

/**
 * The set card's reason and flag line (D124, UX 11.6 item 6): "Why the change" (only when deviating) and "Flag"
 * (only for exercises that define flags) open [ReasonFlagSheet]; a chosen reason or flag shows as a pill instead.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ReasonFlagLine(card: Card, onOpen: () -> Unit) {
    val chips = card.chips
    // Without the flag the chosen reason already sets (D89).
    val flagsShown = card.item.ex.flagsOffered.filter { it != card.impliedFlag }
    if (chips == null && flagsShown.isEmpty()) return
    val reasonLabel = card.reason?.let { r -> chips?.let { (it.visible + it.more).firstOrNull { ch -> ch.code == r }?.label } }
    val chosenFlags = flagsShown.filter { it in card.flags }
    FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        if (chips != null) {
            if (reasonLabel != null) ChipButton(reasonLabel, selected = true, onClick = onOpen) else LinkButton("Why the change", onOpen, color = Fit.Muted)
        }
        if (flagsShown.isNotEmpty()) {
            if (chosenFlags.isEmpty()) LinkButton("Flag", onOpen, color = Fit.Muted)
            else chosenFlags.forEach { f -> ChipButton(flagLabel(f), selected = true, onClick = onOpen, role = Role.Button) }
        }
    }
}

/** The reasons and flags of the current set in a sheet (D124): optional, never blocking (UX 11.8, 11.9). */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun ReasonFlagSheet(card: Card, vm: LiveSessionViewModel, onDismiss: () -> Unit, onPain: () -> Unit) {
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.padding(SheetPadding).navigationBarsPadding(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            card.chips?.let { chips ->
                Text("Why the change?", style = MaterialTheme.typography.titleLarge)
                var more by remember { mutableStateOf(false) }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    (chips.visible + if (more) chips.more else emptyList()).forEach { chip ->
                        ChipButton(chip.label, selected = card.reason == chip.code, onClick = {
                            vm.chooseReason(chip.code, chip.position, chip.position >= chips.visible.size)
                            if (chip.code == "pain") onPain()
                        })
                    }
                    if (!more && chips.more.isNotEmpty()) LinkButton("More", { more = true })
                }
            }
            val flagsShown = card.item.ex.flagsOffered.filter { it != card.impliedFlag }
            if (flagsShown.isNotEmpty()) {
                Text("Flag something", style = MaterialTheme.typography.titleMedium)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    flagsShown.forEach { f -> ChipButton(flagLabel(f), selected = f in card.flags, onClick = { vm.toggleFlag(f) }, role = Role.Checkbox) }
                }
            }
            TonalButton("Done", onDismiss, Modifier.fillMaxWidth())
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SetCard(
    card: Card, vm: LiveSessionViewModel, intervalRunning: Boolean, onMenu: (String) -> Unit, onKeypad: () -> Unit,
    onWhy: () -> Unit, onReasons: () -> Unit, marker: WarnMarker? = null, reveal: suspend (LayoutCoordinates) -> Unit = {},
) {
    val haptic = LocalHapticFeedback.current
    var menu by remember { mutableStateOf(false) }
    val item = card.item
    // The pacing beep (UX 11.7.4, 11.7.5) is switched in the exercise menu to keep the set card short (D35).
    val beepable = when { card.isTimed -> false; card.isRound -> true; card.isHold -> false; else -> card.isEcc }
    var beep by remember(item.se.id) { mutableStateOf(false) }
    Tile(radius = 28.dp, padding = PaddingValues(start = 16.dp, end = 12.dp, top = 16.dp, bottom = 16.dp), spacing = 10.dp) {
        Row(verticalAlignment = Alignment.Top) {
            Column(Modifier.weight(1f).padding(top = 4.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(item.ex.nameEn, style = MaterialTheme.typography.titleLarge)
                val sideLabel = when (card.side) { "L" -> " · Left"; "R" -> " · Right"; else -> "" }
                // An L+R pair is one set (C7), so the count of a sided item says it is per side.
                val each = if (item.unilateral) " each side" else ""
                val count = when {
                    // D104 (4), D135: the warm-ups done, this one, and those still planned after it at the card's load.
                    card.warmup && card.warmupTarget != null -> "Warm-up ${item.warmupsDone.size + 1} of ${item.warmupsDone.size + card.warmupsLeft}"
                    card.warmup -> "Warm-up set"
                    card.isRound -> "Round ${card.setNumber} of ${maxOf(item.planned, card.setNumber)}$each"
                    else -> "Set ${card.setNumber} of ${maxOf(item.planned, card.setNumber)}$each"
                }
                Pill(count + sideLabel)
            }
            Box {
                RoundIconButton(Icons.Rounded.MoreVert, "Exercise menu", { menu = true }, container = Fit.Raised)
                ExerciseMenu(
                    menu, card, vm, beep = beep.takeIf { beepable }, onBeep = { menu = false; beep = !beep },
                    onDismiss = { menu = false }, onAction = { menu = false; onMenu(it) },
                )
            }
        }
        // UX 11.6 item 2: the engine's target with (i) for the Why sheet.
        vm.targetLine(card)?.let { line ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(line, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                // UX 17: an amber dot (WARN, STRONG), a muted dot (INFO) or "your choice" next to the affected target.
                when (marker) {
                    WarnMarker.AMBER_DOT -> Box(Modifier.size(8.dp).clip(CircleShape).background(Fit.Advisory))
                    WarnMarker.MUTED_DOT -> Box(Modifier.size(8.dp).clip(CircleShape).background(Fit.Muted))
                    WarnMarker.YOUR_CHOICE -> Text("your choice", style = MaterialTheme.typography.labelSmall, color = Fit.Muted)
                    null -> {}
                }
                if (card.rxTarget != null) IconButton(onClick = onWhy) { Icon(Icons.Outlined.Info, "Why this target", tint = Fit.Muted) }
            }
        }
        card.lastLine?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = Fit.Muted) }
        if (card.calibration) Pill("RIR check", container = Fit.Accent, content = Fit.OnAccent)
        if (card.sideCapApplied) Text("Right ≤ left: ${card.reps} clean reps", style = MaterialTheme.typography.bodySmall, color = Fit.Accent)
        if (card.deviation.fields.any { it.field == "side_rule" }) Text("Right above left", style = MaterialTheme.typography.bodySmall, color = Fit.Advisory)

        // Load row (UX 11.7); a timed item (the warm-up row) has none.
        when {
            card.isTimed -> {}
            // Finger assistance (UX 11.7): fewer fingers is harder.
            card.mode == LoadMode.ASSISTED_ORDINAL -> StepperRow(
                value = (card.fingers ?: 0).let { "$it finger" + if (it == 1) "" else "s" }, secondary = card.plannedFingers?.let { "planned $it" },
                onMinus = { haptic.performHapticFeedback(HapticFeedbackType.SegmentTick); vm.stepFingers(up = false) },
                onPlus = { haptic.performHapticFeedback(HapticFeedbackType.SegmentTick); vm.stepFingers(up = true) },
                minusLabel = "harder", plusLabel = "easier",
            )
            card.mode == LoadMode.BODYWEIGHT -> Row(verticalAlignment = Alignment.CenterVertically) {
                Text("BW", style = MaterialTheme.typography.displayMedium, modifier = Modifier.weight(1f))
                if (LoadMode.BODYWEIGHT_PLUS_EXTERNAL.code in item.ex.allowedLoadModes) LinkButton("+ Add weight", { vm.setLoadMode(LoadMode.BODYWEIGHT_PLUS_EXTERNAL) })
            }
            // An external load without equipment (a plate on the back of a plank) has nothing to calibrate.
            card.points.isEmpty() && item.ex.equipment.all { it == "bodyweight" || it == "other" } ->
                card.target.native?.takeIf { it > 0 }?.let { Text("+ " + Numbers.num(it, 2) + " kg", style = MaterialTheme.typography.titleMedium) }
            card.points.isEmpty() -> Text("No loadable values known for this machine. Set them in Settings > Equipment.", style = MaterialTheme.typography.bodyMedium, color = Fit.Advisory)
            else -> {
                val assisted = card.mode == LoadMode.ASSISTED_MACHINE
                StepperRow(
                    value = vm.loadLabel(card), secondary = vm.loadSecondary(card),
                    // Assisted: lower pin = harder; the buttons are labelled by effect (UX 6.1).
                    onMinus = { haptic.performHapticFeedback(HapticFeedbackType.SegmentTick); if (assisted) vm.stepLoad(harder = true) else vm.stepLoad(harder = false) },
                    onPlus = { haptic.performHapticFeedback(HapticFeedbackType.SegmentTick); if (assisted) vm.stepLoad(harder = false) else vm.stepLoad(harder = true) },
                    minusLabel = if (assisted) "harder" else null, plusLabel = if (assisted) "easier" else null,
                    onValueClick = onKeypad,
                )
                card.keypadMessage?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = Fit.Advisory) }
                if (card.mode == LoadMode.BODYWEIGHT_PLUS_EXTERNAL && LoadMode.BODYWEIGHT.code in item.ex.allowedLoadModes) {
                    LinkButton("Bodyweight only", { vm.setLoadMode(LoadMode.BODYWEIGHT) })
                }
            }
        }

        when {
            card.isTimed -> TimedSection(card, intervalRunning, vm)
            card.isRound -> RoundSection(card, vm, beep)
            card.isHold -> HoldSection(card, vm, reveal)
            else -> {
                StepperRow(value = "${card.reps ?: 0} reps", secondary = null, onMinus = { vm.stepReps(false) }, onPlus = { vm.stepReps(true) })
                if (card.isEcc) EccSection(card, vm, beep)
            }
        }

        // D124: one quiet line instead of two collapsed sections; its links open the reasons sheet, a choice shows as a pill.
        ReasonFlagLine(card, onReasons)

    }
}

/**
 * The log action of the current set (D9), pinned below the set card: one tap logs; the RIR is never prefilled or
 * highlighted. A row that appears under the finger ignores taps for 500 ms (P5).
 */
@Composable
private fun LogRow(card: Card, vm: LiveSessionViewModel) {
    if (card.isHold && !card.isTimed && !card.isRound && card.holdPhase != HoldPhase.RESULT) return
    val haptic = LocalHapticFeedback.current
    val shownAt = remember(card.slotKey) { AppClock.nowMs() }
    fun guarded(action: () -> Unit) {
        if (AppClock.nowMs() - shownAt < 500) return
        haptic.performHapticFeedback(HapticFeedbackType.Confirm)
        action()
    }
    Tile(radius = 28.dp, padding = PaddingValues(start = 12.dp, end = 12.dp, top = 12.dp, bottom = 12.dp), spacing = 8.dp) {
        when {
            card.warmup -> {
                PrimaryButton("Done", { guarded { vm.log(control = "done") } }, Modifier.fillMaxWidth(), height = 64.dp)
                // D104 (5): one tap to the working sets; a challenge warm-up item is the work.
                if (!card.item.warmupItem) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
                        LinkButton(skipWarmupLabel(card), { guarded { vm.setWarmup(false) } })
                    }
                }
            }
            // F14 (UX 15.4, B4.3): at the target reps tap the reserve you predict, keep going to failure, enter the extra reps.
            card.calibration && card.calibRir == null -> {
                Text("RIR check: at ${card.reps ?: 0} reps, how many are left?", style = MaterialTheme.typography.labelMedium, color = Fit.Muted,
                    modifier = Modifier.padding(start = 4.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    (0..5).forEach { r -> LogChip(if (r == 5) "5+" else r.toString(), { guarded { vm.calibChip(r) } }, Modifier.weight(1f)) }
                }
            }
            card.calibration -> {
                Text("Now keep going to technical failure. Extra reps after the ${card.reps ?: 0}:", style = MaterialTheme.typography.labelMedium,
                    color = Fit.Muted, modifier = Modifier.padding(start = 4.dp))
                StepperRow(value = "+${card.calibExtra} reps", secondary = "you said ${card.calibRir} left", onMinus = { vm.stepCalibExtra(false) }, onPlus = { vm.stepCalibExtra(true) })
                PrimaryButton("Log check", { guarded { vm.logCalibration() } }, Modifier.fillMaxWidth(), height = 64.dp)
            }
            card.isHold || card.isEcc -> {
                Text("How did it feel?", style = MaterialTheme.typography.labelMedium, color = Fit.Muted, modifier = Modifier.padding(start = 4.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf("Max" to 0.0, "Hard" to 2.0, "OK" to 5.0, "Easy" to 10.0).forEach { (label, s) ->
                        LogChip(label, { guarded { vm.log(feltReserveS = s, feltLowerBound = s == 10.0, control = "felt_chip") } }, Modifier.weight(1f))
                    }
                }
            }
            else -> {
                // The side is on the set card's pill.
                Text("Reps left in the tank?", style = MaterialTheme.typography.labelMedium, color = Fit.Muted, modifier = Modifier.padding(start = 4.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    (0..5).forEach { r ->
                        LogChip(if (r == 5) "5+" else r.toString(), { guarded { vm.log(rir = r, control = "rir_chip") } }, Modifier.weight(1f))
                    }
                }
            }
        }
    }
}

private fun skipWarmupLabel(card: Card) = if (card.warmupsLeft > 1) "Skip warm-ups" else "Skip warm-up"

/**
 * D132: while the rest before a warm-up counts down, the warm-up card's "Skip warm-up" shows in place of the log row;
 * it switches the card to the working sets and leaves the rest running. It ignores taps for 500 ms after it appears,
 * since it shows where the Done button was (P5).
 */
@Composable
private fun SkipWarmupRow(card: Card, vm: LiveSessionViewModel) {
    if (!card.warmup || card.item.warmupItem) return
    val shownAt = remember(card.slotKey) { AppClock.nowMs() }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
        LinkButton(skipWarmupLabel(card), { if (AppClock.nowMs() - shownAt >= 500) vm.setWarmup(false) })
    }
}

/** "Add/remove sets" (D132): the planned working sets, from the sets done (at least 1) to [MAX_SETS]. */
@Composable
private fun SetsDialog(planned: Int, min: Int, onDismiss: () -> Unit, onSet: (Int) -> Unit) {
    var n by remember { mutableStateOf(planned.coerceIn(min, MAX_SETS)) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Working sets") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                StepperRow(value = "$n " + if (n == 1) "set" else "sets", secondary = if (n == planned) "planned" else "planned $planned",
                    onMinus = { n = (n - 1).coerceAtLeast(min) }, onPlus = { n = (n + 1).coerceAtMost(MAX_SETS) })
                if (min > 1 && n == min && planned > min) Text("$min done: the exercise ends.", style = MaterialTheme.typography.bodySmall, color = Fit.Muted)
            }
        },
        confirmButton = { TextButton(onClick = { onSet(n) }) { Text("OK") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

private const val MAX_SETS = 10

/** An engine suggestion in the rest area (UX 11.10): Keep is the default; nothing changes until Apply. */
@Composable
private fun SuggestionCard(sg: SuggestionUi, onApply: () -> Unit, onKeep: () -> Unit, onWhy: () -> Unit) {
    Tile(radius = 24.dp, padding = PaddingValues(16.dp), spacing = 8.dp) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Pill("Suggestion")
            Spacer(Modifier.weight(1f))
            IconButton(onClick = onWhy) { Icon(Icons.Outlined.Info, "Why this suggestion", tint = Fit.Muted) }
        }
        Text(sg.title, style = MaterialTheme.typography.titleMedium)
        Text(sg.reason, style = MaterialTheme.typography.bodyMedium, color = Fit.Muted)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TonalButton(if (sg.kind == SuggestionKind.STOP) "End exercise" else "Apply", onApply, Modifier.weight(1f), height = 56.dp)
            TonalButton(if (sg.kind == SuggestionKind.STOP) "Keep going" else "Keep", onKeep, Modifier.weight(1f), height = 56.dp)
        }
    }
}

/** The warnings list sheet (UX 16.12): every current note of the session, each with its Why and a dismiss. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun NotesSheet(notes: List<Warning>, vm: LiveSessionViewModel, onDismiss: () -> Unit, onWhy: (Warning) -> Unit) {
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.padding(start = 20.dp, end = 20.dp, bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Notes", style = MaterialTheme.typography.titleLarge)
            if (notes.isEmpty()) Text("No notes.", style = MaterialTheme.typography.bodyMedium, color = Fit.Muted)
            notes.forEach { w ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(vm.warningText(w), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f).clickable { onWhy(w) })
                    LinkButton("Dismiss", { vm.dismissWarning(w) }) // D131: every note, enforced SAFETY included
                }
            }
        }
    }
}

/** The readable label of an exercise flag code (C74); History and the set edit sheet use it too. */
internal fun flagLabel(f: String) = when (f) {
    "grip_slip_before_last" -> "Grip slipped before last rep"
    "torso_rotation" -> "Torso rotated"
    "jerky" -> "Jerky lowering"
    "hip_rotation" -> "Hips rotated"
    "hand_shift" -> "Hand shifted"
    "technique_breakdown" -> "Technique broke down"
    "failed_rep" -> "Failed rep"
    "used_straps" -> "Used straps"
    else -> f.replace('_', ' ')
}

@Composable
private fun ExerciseMenu(open: Boolean, card: Card, vm: LiveSessionViewModel, beep: Boolean?, onBeep: () -> Unit, onDismiss: () -> Unit, onAction: (String) -> Unit) {
    val se = card.item.se
    DropdownMenu(expanded = open, onDismissRequest = onDismiss) {
        if (vm.canSwap(se.id)) DropdownMenuItem(text = { Text("Swap") }, onClick = { onDismiss(); onAction("swap") })
        // D132: no "Log working sets" (the warm-up card's Skip link does it), Remove (Skip covers it) or Move up / down
        // (drag on the Schedule view).
        if (card.item.workingDone == 0) DropdownMenuItem(text = { Text("Skip exercise") }, onClick = { onAction("skip") })
        if (vm.canDoLater(se.id)) DropdownMenuItem(text = { Text("Do later") }, onClick = { onDismiss(); vm.doLater(se.id) })
        DropdownMenuItem(text = { Text("Add/remove sets") }, onClick = { onAction("sets") })
        if (!card.warmup) DropdownMenuItem(text = { Text("Log a warm-up set") }, onClick = { onDismiss(); vm.setWarmup(true) })
        if (card.item.workingDone > 0) DropdownMenuItem(text = { Text("End exercise") }, onClick = { onAction("end") })
        card.item.ex.allowedLoadModes.map(LoadMode::of).filter { it != card.mode && it != LoadMode.ASSISTED_ORDINAL }.forEach { m ->
            val label = when (m) {
                LoadMode.BODYWEIGHT -> "Bodyweight only"
                LoadMode.BODYWEIGHT_PLUS_EXTERNAL ->
                    if (dev.fitnessapp.algo.selection.catalog.CatalogDomains.HELD_LOAD in card.item.ex.tags) "Add weight (held plates)" else "Add weight (belt)"
                LoadMode.ASSISTED_MACHINE -> "Use the assisted machine"
                else -> "External load"
            }
            DropdownMenuItem(text = { Text(label) }, onClick = { onDismiss(); vm.setLoadMode(m) })
        }
        if (card.stackRowId != null) DropdownMenuItem(text = { Text("Stack setup") }, onClick = { onAction("stack") })
        // The optional beep per second; null when this set has none.
        beep?.let { on -> DropdownMenuItem(text = { Text(if (on) "Stop the beep" else "Beep each second") }, onClick = onBeep) }
        DropdownMenuItem(text = { Text("Something hurts", color = Fit.Safety) }, onClick = { onAction("pain") })
    }
}

/**
 * UX 11.7.6: "Row 3:00 [Start 3:00]". Start runs the alarm-backed countdown in the rest card (D33); zero logs the item
 * done with its seconds. Done below logs the planned seconds without a countdown.
 */
@Composable
private fun TimedSection(card: Card, intervalRunning: Boolean, vm: LiveSessionViewModel) {
    val s = card.holdS ?: return
    val clock = Numbers.clock(s.toLong())
    Text(card.item.ex.nameEn + " " + clock, style = MaterialTheme.typography.titleMedium)
    // While it runs, the rest card above shows the countdown.
    if (!intervalRunning) PrimaryButton("Start $clock", vm::startInterval, Modifier.fillMaxWidth(), height = 64.dp)
}

/**
 * UX 11.7.5 negatives: "Shortest lowering" is the minimum lowering time of the set's reps (`ecc_s_actual`), because
 * the rules compare the minimum; the optional beep (exercise menu) paces the lowering.
 */
@Composable
private fun EccSection(card: Card, vm: LiveSessionViewModel, beep: Boolean) {
    card.eccTargetS?.let { Text("Lower in " + Numbers.num(it, 1) + " s or more", style = MaterialTheme.typography.titleMedium) }
    StepperRow(
        value = card.eccS?.let { Numbers.num(it, 1) + " s" } ?: "– s", secondary = "shortest lowering",
        onMinus = { vm.stepEcc(false) }, onPlus = { vm.stepEcc(true) },
    )
    if (beep) CountAloud()
}

/** UX 11.7.4 top-hold round: one field per short attempt (0.5 s steps), the felt chip logs them all. */
@Composable
private fun RoundSection(card: Card, vm: LiveSessionViewModel, beep: Boolean) {
    val attempts = card.attemptsS ?: return
    // D158: a round on the assisted machine has a pin (the load row above) and holds with a 5-8 s aim.
    val assisted = card.mode == LoadMode.ASSISTED_MACHINE
    val aim = card.roundAimS?.let { (lo, hi) -> " · aim " + Numbers.num(lo, 1) + (hi?.let { "-" + Numbers.num(it, 1) } ?: "") + " s" } ?: ""
    val word = if (assisted || card.roundAimS != null) "holds" else "short attempts"
    Text("${attempts.size} $word" + (if (assisted) "" else " · no help") + aim, style = MaterialTheme.typography.titleMedium)
    attempts.forEachIndexed { i, s ->
        StepperRow(value = Numbers.num(s, 1) + " s", secondary = (if (word == "holds") "hold" else "attempt") + " ${i + 1}", onMinus = { vm.stepAttempt(i, false) }, onPlus = { vm.stepAttempt(i, true) })
    }
    if (beep) CountAloud()
}

/**
 * The optional beep per second while the user does the set (UX 11.7.4, 11.7.5): switched in the exercise menu, off by
 * default, never logged. Composed only while on.
 */
@Composable
private fun CountAloud() {
    val haptic = LocalHapticFeedback.current
    val tone = remember { runCatching { ToneGenerator(AudioManager.STREAM_NOTIFICATION, 80) }.getOrNull() }
    DisposableEffect(Unit) { onDispose { tone?.release() } }
    LaunchedEffect(Unit) {
        while (true) {
            tone?.startTone(ToneGenerator.TONE_PROP_BEEP, 60)
            haptic.performHapticFeedback(HapticFeedbackType.SegmentTick)
            delay(1000)
        }
    }
}

/** UX 11.7.3: ready, 5 s lead-in with 3-2-1, holding (tap anywhere to stop), result. */
@Composable
private fun HoldSection(card: Card, vm: LiveSessionViewModel, reveal: suspend (LayoutCoordinates) -> Unit) {
    val haptic = LocalHapticFeedback.current
    // The lead-in digits and the hold clock snap fully into view when they appear (the log row hides at the same time).
    val timerAt = remember { arrayOfNulls<LayoutCoordinates>(1) }
    LaunchedEffect(card.holdPhase) {
        if (card.holdPhase == HoldPhase.LEAD_IN || card.holdPhase == HoldPhase.HOLDING) {
            withFrameNanos {}
            timerAt[0]?.let { reveal(it) }
        }
    }
    var now by remember { mutableLongStateOf(AppClock.nowMs()) }
    val tone = remember { runCatching { ToneGenerator(AudioManager.STREAM_NOTIFICATION, 80) }.getOrNull() }
    DisposableEffect(Unit) { onDispose { tone?.release() } }
    LaunchedEffect(card.holdPhase, card.holdPhaseStart) {
        var lastSecond = -1L
        while (card.holdPhase == HoldPhase.LEAD_IN || card.holdPhase == HoldPhase.HOLDING) {
            now = AppClock.nowMs()
            val sec = (now - card.holdPhaseStart) / 1000
            if (card.holdPhase == HoldPhase.LEAD_IN) {
                val left = 5 - sec
                if (sec != lastSecond && left in 1..3) { haptic.performHapticFeedback(HapticFeedbackType.SegmentTick); tone?.startTone(ToneGenerator.TONE_PROP_BEEP, 80) }
                if (left <= 0) { haptic.performHapticFeedback(HapticFeedbackType.Confirm); tone?.startTone(ToneGenerator.TONE_PROP_BEEP2, 150); vm.holdGo(); return@LaunchedEffect }
            } else {
                val target = card.holdTargetS
                if (sec != lastSecond && sec > 0) {
                    if (target != null && sec == target.toLong()) { tone?.startTone(ToneGenerator.TONE_PROP_BEEP2, 200); haptic.performHapticFeedback(HapticFeedbackType.Confirm) }
                    else if (sec % 5 == 0L && (target == null || sec < target)) { tone?.startTone(ToneGenerator.TONE_PROP_BEEP, 60); haptic.performHapticFeedback(HapticFeedbackType.SegmentTick) }
                }
                if (sec >= 300) { vm.stopHold(auto = true); return@LaunchedEffect }
            }
            lastSecond = sec
            delay(100)
        }
    }
    card.holdTargetS?.let { Text("Target " + Numbers.num(it, 1) + " s", style = MaterialTheme.typography.titleMedium) }
    when (card.holdPhase) {
        HoldPhase.READY -> PrimaryButton("Start (5 s lead-in)", vm::startHold, Modifier.fillMaxWidth(), height = 64.dp)
        HoldPhase.LEAD_IN -> Column(Modifier.fillMaxWidth().onGloballyPositioned { timerAt[0] = it }, horizontalAlignment = Alignment.CenterHorizontally) {
            Text(maxOf(1, 5 - (now - card.holdPhaseStart) / 1000).toString(), style = FitType.HoldDigits, color = Fit.Ink)
            Text("Get on the bar", style = MaterialTheme.typography.titleMedium, color = Fit.Muted)
            LinkButton("Cancel", vm::cancelHold)
        }
        HoldPhase.HOLDING -> Box(
            Modifier.fillMaxWidth().height(260.dp).onGloballyPositioned { timerAt[0] = it }
                .clip(RoundedCornerShape(24.dp)).background(Fit.Raised).clickable { vm.stopHold() },
            contentAlignment = Alignment.Center,
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(Numbers.clock((now - card.holdPhaseStart) / 1000), style = FitType.HoldDigits, color = Fit.Accent)
                Text("Tap anywhere to stop", style = MaterialTheme.typography.titleMedium, color = Fit.Ink)
            }
        }
        HoldPhase.RESULT -> {
            StepperRow(
                value = Numbers.num(card.holdS ?: 0.0, 1) + " s", secondary = card.holdTimerS?.let { "timer ran " + Numbers.oneDecimal(it) + " s" },
                onMinus = { vm.stepHold(false) }, onPlus = { vm.stepHold(true) },
            )
        }
    }
}

@Composable
private fun UndoBar(ui: LiveUi, vm: LiveSessionViewModel) {
    val context = LocalContext.current
    ui.swapUndo?.let { u ->
        LaunchedEffect(u.newId) { delay(undoTimeoutMs(context)); vm.dismissSwapUndo() }
        Row(
            Modifier.fillMaxWidth().padding(bottom = 8.dp).clip(CircleShape).background(Fit.Line).padding(start = 18.dp, end = 4.dp).heightIn(min = 52.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("Swapped to ${u.label}", style = MaterialTheme.typography.bodyMedium, color = Fit.Ink, modifier = Modifier.weight(1f))
            LinkButton("Undo", vm::undoSwap)
        }
        return
    }
    val l = ui.lastLogged ?: return
    LaunchedEffect(l.setId) { delay(undoTimeoutMs(context)); vm.dismissUndo() }
    Row(
        Modifier.fillMaxWidth().padding(bottom = 8.dp).clip(CircleShape).background(Fit.Line).padding(start = 18.dp, end = 4.dp).heightIn(min = 52.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Rounded.Check, null, tint = Fit.Accent, modifier = Modifier.size(18.dp))
        Text("Logged: ${l.label}", style = MaterialTheme.typography.bodyMedium, color = Fit.Ink, modifier = Modifier.weight(1f).padding(start = 10.dp))
        LinkButton("Undo", vm::undoLast)
    }
}

// ---------------------------------------------------------------------------------------------------- sheets

/** Sheet content padding: 16 dp sides, room for the gesture bar at the bottom. */
private val SheetPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp)

@Composable
fun AddExerciseSheet(c: AppContainer, onDismiss: () -> Unit, title: String = "Add exercise", onPick: (dev.fitnessapp.algo.selection.catalog.CatalogExercise) -> Unit) {
    var query by remember { mutableStateOf("") }
    val dutch = dutchNames()
    val prefs by c.preferences.observe().collectAsState(initial = emptyMap())
    val results = remember(query, dutch, prefs) { CatalogQuery.pick(c.catalog.exercises, query, prefs, c.catalog::idOf, dutch) }
    val rows = remember(results, prefs, dutch) {
        results.map { ex ->
            val pref = when (prefs[c.catalog.idOf(ex)]) { "favorite" -> "favorite"; "like" -> "liked"; else -> null }
            ExerciseRow(ex.slug, ex.nameEn, listOfNotNull(pref, ex.nameNl?.takeIf { dutch }, ex.equipment.joinToString()).joinToString(" · "))
        }
    }
    ExerciseSearchSheet(
        title, if (dutch) "Search (English or Dutch)" else "Search", query, { query = it }, rows, onDismiss,
        onPick = { slug -> results.firstOrNull { it.slug == slug }?.let(onPick) },
    )
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun ReasonSheet(c: AppContainer, context: ChipContext, title: String, onDismiss: () -> Unit, onChoose: (String, Int) -> Unit) {
    val chips = remember(context) { UiReasonChips.chipsFor(context, dev.fitnessapp.app.uidet.ExerciseFlags(emptyList()), c.reasons, c.params.fork()).value }
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.padding(SheetPadding), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Text(title, style = MaterialTheme.typography.titleLarge)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                (chips.visible + chips.more).forEach { chip ->
                    ChipButton(chip.label, selected = false, onClick = { onChoose(chip.code, chip.position) }, role = Role.Button)
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun OccupiedSheet(
    name: String, canSwap: Boolean, swapPrimary: Boolean, doNow: String?, onDismiss: () -> Unit,
    onDoNow: () -> Unit, onSwap: () -> Unit, onSkip: () -> Unit,
) {
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.padding(SheetPadding), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("$name is occupied", style = MaterialTheme.typography.titleLarge)
            val now = doNow?.let { "Do $it now, come back after" }
            // UX 11.12, D88: Do k now first; Swap becomes primary after `max_defers` defers or with nothing to do instead.
            if (canSwap && (swapPrimary || now == null)) {
                PrimaryButton("Swap", onSwap, Modifier.fillMaxWidth())
                now?.let { TonalButton(it, onDoNow, Modifier.fillMaxWidth()) }
            } else {
                now?.let { PrimaryButton(it, onDoNow, Modifier.fillMaxWidth()) }
                if (canSwap) TonalButton("Swap", onSwap, Modifier.fillMaxWidth())
            }
            LinkButton("Skip anyway", onSkip)
        }
    }
}

/**
 * UX 16.5: up to three SUB-1 candidates with tags and how the first set is found, "Search catalog" and "Skip instead".
 * A swap from the exercise menu ([trigger] `user`) may name a reason (the `substitute` chips, C69); it is optional.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun SwapSheet(
    name: String, reason: String?, trigger: String, options: suspend () -> List<SwapOption>, onDismiss: () -> Unit,
    onPick: (SwapOption, String?) -> Unit, onSearch: ((String?) -> Unit)?, onSkip: (String?) -> Unit,
) {
    var list by remember { mutableStateOf<List<SwapOption>?>(null) }
    var why by remember { mutableStateOf(reason) }
    LaunchedEffect(Unit) { list = options() }
    // No half-height stop (D163): one back closes the sheet.
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.padding(SheetPadding), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            val suffix = when (reason) { "occupied" -> " (occupied)"; "equipment_missing" -> " (equipment missing)"; else -> "" }
            Text("Replace ${name.replaceFirstChar { it.lowercase() }}$suffix", style = MaterialTheme.typography.titleLarge)
            if (trigger == "user") {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("occupied" to "Occupied", "equipment_missing" to "Equipment missing").forEach { (code, label) ->
                        FilterChip(selected = why == code, onClick = { why = if (why == code) null else code }, label = { Text(label) })
                    }
                }
            }
            val l = list
            when {
                l == null -> Text("Finding alternatives…", style = MaterialTheme.typography.bodyMedium, color = Fit.Muted)
                l.isEmpty() -> Text(
                    if (onSearch != null) "No close alternative here. Search the catalog instead." else "No other option of this challenge exercise is available here.",
                    style = MaterialTheme.typography.bodyMedium, color = Fit.Muted,
                )
                else -> l.forEach { o ->
                    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).clickable { onPick(o, why) }.padding(horizontal = 8.dp, vertical = 12.dp)) {
                        Text(o.ex.nameEn, style = MaterialTheme.typography.titleMedium)
                        Text(o.tags.joinToString(" · "), style = MaterialTheme.typography.bodySmall, color = Fit.Accent)
                        Text(o.start, style = MaterialTheme.typography.bodySmall, color = Fit.Muted)
                    }
                    TileDivider()
                }
            }
            if (onSearch != null) {
                Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).clickable { onSearch(why) }.padding(horizontal = 8.dp, vertical = 14.dp)) {
                    Text("Search catalog", style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
                    Text(">", color = Fit.Muted)
                }
            }
            LinkButton("Skip instead", { onSkip(why) })
        }
    }
}

/** UX 16.13: the remaining exercises and a reason (no time preselected). */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun FinishSheet(c: AppContainer, remaining: List<String>, onDismiss: () -> Unit, onFinish: (String) -> Unit) {
    val chips = remember { UiReasonChips.chipsFor(ChipContext.SESSION_END, dev.fitnessapp.app.uidet.ExerciseFlags(emptyList()), c.reasons, c.params.fork()).value }
    var reason by remember { mutableStateOf(chips.preselected ?: "no_time") }
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            Modifier.verticalScroll(rememberScrollState()).navigationBarsPadding().padding(SheetPadding),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text("Not done yet", style = MaterialTheme.typography.titleLarge)
            Tile(color = Fit.Raised, radius = 18.dp, padding = PaddingValues(horizontal = 14.dp, vertical = 12.dp), spacing = 4.dp) {
                remaining.forEach { Text(it, style = MaterialTheme.typography.bodyLarge) }
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                chips.visible.forEach { chip -> ChipButton(chip.label, selected = reason == chip.code, onClick = { reason = chip.code }) }
            }
            PrimaryButton("Finish", { onFinish(reason) }, Modifier.fillMaxWidth())
            TonalButton("Keep going", onDismiss, Modifier.fillMaxWidth())
        }
    }
}

/** UX 16.2: location, side, severity (mild 2 / moderate 5 / sharp 8, C64). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PainSheet(onDismiss: () -> Unit, preselectedRegion: String? = null, onSubmit: (String, String, String, List<String>) -> Unit) {
    val regions = PAIN_REGIONS
    var region by remember { mutableStateOf(preselectedRegion) }
    var side by remember { mutableStateOf("none") }
    var severity by remember { mutableStateOf<String?>(null) }
    var symptoms by remember { mutableStateOf(emptySet<String>()) }
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.padding(SheetPadding).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Where does it hurt?", style = MaterialTheme.typography.titleLarge)
            ChoiceChips(regions.map { it.first }, region, { code -> regions.first { it.first == code }.second }) { region = it }
            SectionLabel("Side")
            ChoiceChips(listOf("L", "R", "both", "none"), side, { mapOf("L" to "Left", "R" to "Right", "both" to "Both", "none" to "No side")[it]!! }) { side = it }
            SectionLabel("How bad")
            ChoiceChips(listOf("mild", "moderate", "sharp"), severity, { it.replaceFirstChar(Char::uppercase) }) { severity = it }
            // The kind of pain (DATA_MODEL 9.1.6): the elbow kinds are the challenge's stop signals (C33).
            val kinds = PAIN_KINDS.filter { (_, regions, _) -> regions.isEmpty() || region in regions }
            if (kinds.isNotEmpty()) {
                SectionLabel("What kind")
                kinds.forEach { (code, _, label) ->
                    ChipButton(label, code in symptoms, { symptoms = if (code in symptoms) symptoms - code else symptoms + code }, role = androidx.compose.ui.semantics.Role.Checkbox)
                }
            }
            Banner("Not medical advice. If something hurts, stop and get it checked.", BannerKind.SAFETY, Modifier.padding(top = 8.dp))
            PrimaryButton("Save", { onSubmit(region!!, side, severity!!, symptoms.toList()) }, Modifier.fillMaxWidth().padding(top = 4.dp), enabled = region != null && severity != null)
        }
    }
}

/**
 * "Stack setup" (D43): this machine's stack as marked on it, in kg or lb. Switching the unit restarts the steps at the
 * unit's default and keeps the heaviest at the same kg, floored to the step.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun StackSheet(name: String, stack: LoadScheme.Stack, onDismiss: () -> Unit, onSave: (unit: String, start: Double, step: Double, max: Double) -> Unit) {
    var unit by remember { mutableStateOf(stack.unit) }
    var step by remember { mutableStateOf(Numbers.num(stack.step)) }
    var start by remember { mutableStateOf(Numbers.num(stack.start)) }
    var max by remember { mutableStateOf(Numbers.num(stack.max)) }
    fun parse(t: String) = t.replace(',', '.').toDoubleOrNull()
    val stepV = parse(step)?.takeIf { it > 0 }
    val startV = parse(start)?.takeIf { it >= 0 }
    val maxV = parse(max)?.takeIf { m -> startV != null && m >= startV }
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            Modifier.verticalScroll(rememberScrollState()).navigationBarsPadding().padding(SheetPadding),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text("Stack setup · $name", style = MaterialTheme.typography.titleLarge)
            Text("As marked on this machine. Only this machine changes.", style = MaterialTheme.typography.bodySmall, color = Fit.Muted)
            ChoiceChips(listOf("lb", "kg"), unit, { it }) { u ->
                if (u != unit) {
                    val maxKg = (parse(max) ?: stack.max) * Checklist.unitKg(unit)
                    val d = Checklist.defaultStackStep(u)
                    unit = u
                    step = Numbers.num(d)
                    start = Numbers.num(d)
                    max = Numbers.num(kotlin.math.floor(maxKg / Checklist.unitKg(u) / d + 1e-9) * d)
                }
            }
            listOf(Triple("Step", step) { t: String -> step = t }, Triple("Lightest", start) { t: String -> start = t }, Triple("Heaviest", max) { t: String -> max = t })
                .forEach { (label, value, set) ->
                    FitTextField(
                        value = value, onValueChange = set, label = "$label ($unit)", singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), modifier = Modifier.fillMaxWidth(),
                    )
                }
            if (unit == "lb" && stepV != null) {
                Text("${Numbers.num(stepV)} lb ≈ ${Numbers.oneDecimal(stepV * Checklist.LB_KG)} kg; the set card shows both.", style = MaterialTheme.typography.bodySmall, color = Fit.Muted)
            }
            PrimaryButton("Save", { onSave(unit, startV!!, stepV!!, maxV!!) }, Modifier.fillMaxWidth(), enabled = stepV != null && startV != null && maxV != null)
            TonalButton("Cancel", onDismiss, Modifier.fillMaxWidth())
        }
    }
}

/** UX 16.7: type a value; chips with the nearest lower and higher loadable; "Set" snaps (ties to easier). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun KeypadSheet(card: Card, vm: LiveSessionViewModel, onDismiss: () -> Unit) {
    var text by remember { mutableStateOf("") }
    val typed = text.replace(',', '.').toDoubleOrNull()
    val (lo, hi) = remember(typed) { typed?.let { vm.keypadChips(it) } ?: (null to null) }
    val unit = if (card.mode == LoadMode.ASSISTED_MACHINE) "pin, lb" else card.point?.nativeUnit ?: "kg"
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.padding(SheetPadding), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("Type a load", style = MaterialTheme.typography.titleLarge)
            FitTextField(
                value = text, onValueChange = { text = it }, label = "Load ($unit)", singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), modifier = Modifier.fillMaxWidth(),
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOfNotNull(lo, hi).distinct().forEach { p ->
                    TonalButton(Numbers.loadMain(p, card.mode), { vm.keypad(p.assistPinNative ?: p.nativeValue ?: 0.0); onDismiss() })
                }
            }
            PrimaryButton("Set", { typed?.let(vm::keypad); onDismiss() }, Modifier.fillMaxWidth(), enabled = typed != null)
        }
    }
}

/** Body regions of the Pain sheet (UX 16.2): code and label. */
internal val PAIN_REGIONS = listOf(
    "elbow_medial" to "Elbow, inner side", "elbow_lateral" to "Elbow, outer side", "elbow_anterior" to "Elbow crease",
    "elbow_posterior" to "Elbow, back", "forearm" to "Forearm",
    "shoulder" to "Shoulder", "wrist" to "Wrist", "hand_fingers" to "Hand and fingers", "neck" to "Neck", "upper_back" to "Upper back",
    "lower_back" to "Lower back", "hip" to "Hip", "knee" to "Knee", "ankle_foot" to "Ankle and foot", "other" to "Other",
)

/** The readable label of a pain region code, for lines that show a saved report. */
internal fun painRegionLabel(code: String): String = PAIN_REGIONS.firstOrNull { it.first == code }?.second ?: code.replace('_', ' ')

/** `symptom_codes` (DATA_MODEL 9.1.6): code, the body regions it belongs to (empty = any), label. */
internal val PAIN_KINDS = listOf(
    Triple("medial_elbow_ache_after", listOf("elbow_medial"), "Ache on the inner elbow afterwards"),
    Triple("elbow_crease_pain_on_extension", listOf("elbow_anterior"), "Pain in the elbow crease when straightening"),
    Triple("ulnar_tingling", listOf("elbow_medial", "hand_fingers"), "Tingling in the ring and little finger"),
    Triple("sharp_pain_during", emptyList(), "Sharp pain during the set"),
    Triple("dull_ache_during", emptyList(), "Dull ache during the set"),
    Triple("ache_after", emptyList(), "Ache afterwards"),
    Triple("stiffness", emptyList(), "Stiffness"),
    Triple("swelling", emptyList(), "Swelling"),
)

/** The time chips again (UX 11.3): 45 / 60 / 75 / 90+, the current budget selected; a pick trims the rest of the session. */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun TimeBudgetSheet(c: AppContainer, current: Int?, onDismiss: () -> Unit, onPick: (Int) -> Unit) {
    val max = c.params.fork().int("today.max_budget_min")
    val chips = dev.fitnessapp.app.uidet.UiTrim.chips(current?.takeIf { it !in listOf(45, 60, 75, max) }, listOf(45, 60, 75), max)
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.padding(start = 20.dp, end = 20.dp, bottom = 24.dp).navigationBarsPadding(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("Time budget", style = MaterialTheme.typography.titleLarge)
            Text("The rest of the session is trimmed to fit; challenge exercises stay.", style = MaterialTheme.typography.bodyMedium, color = Fit.Muted)
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                chips.forEach { ch -> ChipButton(ch.label, selected = ch.minutes == current, onClick = { onPick(ch.minutes) }) }
            }
        }
    }
}
