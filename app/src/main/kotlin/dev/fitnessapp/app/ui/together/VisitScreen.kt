package dev.fitnessapp.app.ui.together

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.PersonAdd
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import dev.fitnessapp.app.AppContainer
import dev.fitnessapp.app.ui.common.Banner
import dev.fitnessapp.app.ui.common.BannerKind
import dev.fitnessapp.app.ui.common.ChipButton
import dev.fitnessapp.app.ui.common.DockedBar
import dev.fitnessapp.app.ui.common.FitScaffold
import dev.fitnessapp.app.ui.common.LinkButton
import dev.fitnessapp.app.ui.common.LoadingDumbbell
import dev.fitnessapp.app.ui.common.PrimaryButton
import dev.fitnessapp.app.ui.common.StepperRow
import dev.fitnessapp.app.ui.common.Tile
import dev.fitnessapp.app.ui.common.TileLabel
import dev.fitnessapp.app.ui.common.TonalButton
import dev.fitnessapp.app.ui.friends.FriendAccess
import dev.fitnessapp.app.ui.friends.NoFriendsButton
import dev.fitnessapp.app.ui.friends.NoFriendsText
import dev.fitnessapp.app.ui.theme.Fit
import dev.fitnessapp.app.ui.today.IconChip
import dev.fitnessapp.app.uidet.UiVisit
import dev.fitnessapp.app.uidet.VisitAct
import dev.fitnessapp.app.uidet.VisitChoices
import dev.fitnessapp.app.uidet.VisitPart
import dev.fitnessapp.app.uidet.VisitSentence
import dev.fitnessapp.app.uidet.VisitStage
import dev.fitnessapp.app.uidet.VisitWord
import dev.fitnessapp.app.uidet.WordLook
import java.time.LocalDate
import kotlinx.coroutines.launch

/** What the page can ask for; the view model's functions, or nothing in a picture. */
data class VisitActions(
    val onBack: () -> Unit = {},
    val onTap: (VisitPart) -> Unit = {},
    val onPick: (VisitPart, String) -> Unit = { _, _ -> },
    /** "Other time", earlier or later by quarters of an hour. */
    val onStep: (Int) -> Unit = {},
    val onAct: (VisitAct) -> Unit = {},
    val onAddFriend: () -> Unit = {},
    /** The switch of 28.6: another session takes the place of the challenge session, or it stays. */
    val onChoose: (Boolean) -> Unit = {},
)

/**
 * A gym visit with a friend (UX 28.3, 28.4, 28.6): [visitId], or a new invite, for [day] when it was opened from one. [onStart]
 * begins the user's session of the visit, and [onOpenSession] opens the one that is running.
 */
@Composable
fun VisitRoute(
    c: AppContainer, visitId: String?, day: LocalDate?, access: FriendAccess, onClose: () -> Unit, onAddFriend: () -> Unit, onSetUpAccount: () -> Unit, onSignIn: () -> Unit,
    onStart: (String) -> Unit = {}, onOpenSession: (String) -> Unit = {},
) {
    if (access != FriendAccess.OK) {
        FitScaffold(TITLE, onClose, bottomBar = { DockedBar { NoFriendsButton(access, onSetUpAccount, onSignIn) } }) { pad ->
            Column(Modifier.padding(pad).fillMaxSize().padding(horizontal = 16.dp, vertical = 4.dp)) { NoFriendsText(access) }
        }
        return
    }
    // Both are there again after Android has closed the app: the invite that was sent, and what was not sent yet.
    val id = rememberSaveable { visitId ?: c.ids.next() }
    var kept by rememberSaveable(stateSaver = VisitKept.Saver) { mutableStateOf(null) }
    val vm: VisitViewModel = viewModel(factory = viewModelFactory { initializer { VisitViewModel(c, id, visitId != null, day, kept) } })
    LaunchedEffect(vm) { vm.kept.collect { kept = it } }
    val ui by vm.ui.collectAsState()
    val back = { if (!vm.back()) onClose() }
    BackHandler(onBack = back)
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(vm) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            launch { c.push.reading(vm.id) }
            vm.watch()
        }
    }
    LaunchedEffect(ui.page.stage) { if (ui.page.stage == VisitStage.OVER) vm.seen() }
    val act = { act: VisitAct ->
        when (act) {
            VisitAct.ADD_FRIEND -> onAddFriend()
            VisitAct.START -> onStart(id)
            VisitAct.RESUME -> ui.running?.let(onOpenSession) ?: Unit
            else -> vm.act(act, onClose)
        }
    }
    VisitScreen(ui, VisitActions(back, vm::tap, vm::pick, vm::stepTime, act, onAddFriend, vm::choose))
}

@Composable
fun VisitScreen(ui: VisitUi, on: VisitActions) {
    val page = ui.page
    var cancelling by remember { mutableStateOf(false) }
    FitScaffold(
        TITLE, on.onBack,
        bottomBar = {
            if (page.main != null || page.second != null || page.quiet != null) DockedBar {
                Buttons(ui) { act -> if (act == VisitAct.CANCEL) cancelling = true else on.onAct(act) }
            }
        },
    ) { pad ->
        Column(
            Modifier.padding(pad).fillMaxSize().verticalScroll(rememberScrollState()).padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            if (page.stage == VisitStage.LOADING) LoadingDumbbell(LOADING_LINES, Modifier.padding(vertical = 96.dp))
            page.pill?.let { FriendPill(it, waiting = page.stage == VisitStage.WAIT) }
            page.plan?.let { PlanTitle(it, ui.friend) }
            page.sentences.forEach { Sentence(it, ui.open?.part, on.onTap) }
            page.switch?.let { ChallengeSwitch(it, on.onChoose) }
            ui.open?.let { Choices(it, on) }
            page.notes.forEach { Text(it, style = MaterialTheme.typography.bodyMedium, color = Fit.Muted) }
            page.plan?.let { PlanBody(it.plan, ui.friend) }
        }
    }
    if (cancelling) AlertDialog(
        onDismissRequest = { cancelling = false },
        title = { Text("Cancel the visit?") },
        text = { Text(page.cancel.orEmpty()) },
        confirmButton = { TextButton(onClick = { cancelling = false; on.onAct(VisitAct.CANCEL) }) { Text("Cancel the visit", color = Fit.Safety) } },
        dismissButton = { TextButton(onClick = { cancelling = false }) { Text("Keep it") } },
    )
}

/** What waits for whom, in the friend's colour; the dot moves while the friend's answer is awaited. */
@Composable
private fun FriendPill(text: String, waiting: Boolean) {
    Row(
        Modifier.clip(CircleShape).background(Fit.FriendContainer).heightIn(min = 32.dp).padding(horizontal = 14.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (waiting) {
            val pulse by rememberInfiniteTransition(label = "waiting").animateFloat(1f, 0.25f, infiniteRepeatable(tween(PULSE_MS), RepeatMode.Reverse), label = "dot")
            Box(Modifier.size(8.dp).alpha(pulse).clip(CircleShape).background(Fit.Friend))
        }
        Text(text, style = MaterialTheme.typography.labelMedium, color = Fit.Friend)
    }
}

/**
 * A sentence whose changeable words are buttons (UX 28.1). A screen reader hears it as a whole once, and then the buttons.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Sentence(s: VisitSentence, open: VisitPart?, onTap: (VisitPart) -> Unit) {
    val style = if (s.quiet) MaterialTheme.typography.bodyLarge else MaterialTheme.typography.headlineMedium
    val color = if (s.quiet) Fit.Muted else Fit.Ink
    if (s.words.all { it.part == null && it.look == WordLook.PLAIN }) {
        // "75 min" stays on one line.
        Text(s.text.replace(" min", "\u00A0min"), style = style, color = color, modifier = if (s.quiet) Modifier else Modifier.semantics { heading() })
        return
    }
    val space = with(LocalDensity.current) { style.fontSize.toDp() / 4 }
    FlowRow(
        Modifier.semantics { contentDescription = s.text; heading() },
        horizontalArrangement = Arrangement.spacedBy(space), verticalArrangement = Arrangement.spacedBy(6.dp), itemVerticalAlignment = Alignment.CenterVertically,
    ) {
        s.words.forEach { w ->
            if (w.part == null && w.look == WordLook.PLAIN) {
                // Word by word, so that the sentence breaks where text would.
                (w.text + w.tail).split(' ').forEach { Text(it, style = style, color = color, modifier = Modifier.clearAndSetSemantics {}) }
            } else {
                BoxedWord(w, style, open = w.part != null && w.part == open, onTap)
            }
        }
    }
}

@Composable
private fun BoxedWord(w: VisitWord, style: TextStyle, open: Boolean, onTap: (VisitPart) -> Unit) {
    val part = w.part
    val shape = RoundedCornerShape(12.dp)
    Row(verticalAlignment = Alignment.CenterVertically) {
        when {
            part != null -> Box(
                Modifier.weight(1f, fill = false).heightIn(min = 48.dp).clip(shape).background(if (open) Fit.Accent else Fit.Accent.copy(alpha = WORD_ALPHA))
                    .clickable(role = Role.Button) { onTap(part) }.semantics { contentDescription = "${NAMES.getValue(part)}: ${w.text}"; selected = open }
                    .padding(horizontal = 10.dp, vertical = 5.dp),
                contentAlignment = Alignment.Center,
            ) { Text(w.text, style = style, color = if (open) Fit.OnAccent else Fit.Accent) }
            w.look == WordLook.OLD -> Text(w.text, style = style, color = Fit.Muted, textDecoration = TextDecoration.LineThrough, modifier = Modifier.weight(1f, fill = false).clearAndSetSemantics {})
            else -> Text(
                w.text, style = style, color = Fit.Friend,
                modifier = Modifier.weight(1f, fill = false).clearAndSetSemantics {}.clip(shape).background(Fit.FriendContainer).padding(horizontal = 10.dp, vertical = 5.dp),
            )
        }
        if (w.tail.isNotEmpty()) Text(w.tail, style = style, modifier = Modifier.clearAndSetSemantics {})
    }
}

/** The choices of the tapped word, below the sentences. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Choices(ch: VisitChoices, on: VisitActions) {
    val view = remember { BringIntoViewRequester() }
    LaunchedEffect(ch.part, ch.other != null) { view.bringIntoView() }
    Tile(Modifier.bringIntoViewRequester(view), spacing = 12.dp) {
        TileLabel(ch.title)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            ch.chips.forEach { chip ->
                when (chip.key) {
                    UiVisit.ADD -> IconChip(chip.text, Icons.Rounded.PersonAdd, on.onAddFriend)
                    UiVisit.OTHER -> if (ch.other == null) IconChip(chip.text, Icons.Rounded.Schedule, { on.onPick(ch.part, chip.key) })
                    else -> ChipButton(
                        chip.text, chip.selected, { on.onPick(ch.part, chip.key) }, role = if (ch.part == VisitPart.WISH) Role.Checkbox else Role.RadioButton, enabled = chip.enabled,
                    )
                }
            }
        }
        ch.other?.let { StepperRow(it, null, { on.onStep(-1) }, { on.onStep(1) }, "Earlier", "Later") }
        ch.lines.forEach { Text(it, style = MaterialTheme.typography.bodySmall, color = Fit.Muted) }
    }
}

@Composable
private fun ColumnScope.Buttons(ui: VisitUi, onAct: (VisitAct) -> Unit) {
    val page = ui.page
    ui.message?.let { Banner(it, BannerKind.ADVISORY, Modifier.semantics { liveRegion = LiveRegionMode.Polite }) }
    page.main?.let { PrimaryButton(it.text, { onAct(it.act) }, Modifier.fillMaxWidth(), enabled = it.enabled && !ui.busy, icon = if (it.act == VisitAct.START) Icons.Rounded.PlayArrow else null) }
    page.hint?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = Fit.Muted, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth()) }
    page.second?.let { TonalButton(it.text, { onAct(it.act) }, Modifier.fillMaxWidth(), enabled = it.enabled && !ui.busy) }
    page.quiet?.let { LinkButton(it.text, { onAct(it.act) }, Modifier.align(Alignment.CenterHorizontally), color = Fit.Muted, enabled = it.enabled && !ui.busy) }
}

private const val TITLE = "Train together"
private const val WORD_ALPHA = 0.16f
private const val PULSE_MS = 900
private val LOADING_LINES = listOf("Looking at your week…")
private val NAMES = mapOf(
    VisitPart.FRIEND to "Friend", VisitPart.DAY to "Day", VisitPart.TIME to "Start", VisitPart.LENGTH to "Length", VisitPart.WISH to "What you would like", VisitPart.CHALLENGE to "Challenge session",
)
