package dev.fitnessapp.app.ui.today

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.FitnessCenter
import androidx.compose.material.icons.rounded.Flag
import androidx.compose.material.icons.rounded.Group
import androidx.compose.material.icons.rounded.HealthAndSafety
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.MonitorWeight
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material.icons.rounded.TrackChanges
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.layoutId
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.fitnessapp.app.ui.common.Banner
import dev.fitnessapp.app.ui.common.BannerKind
import dev.fitnessapp.app.ui.common.LinkButton
import dev.fitnessapp.app.ui.common.LoadingDumbbell
import dev.fitnessapp.app.ui.common.PLANNER_LINES
import dev.fitnessapp.app.ui.common.Pill
import dev.fitnessapp.app.ui.common.PrimaryButton
import dev.fitnessapp.app.ui.common.ProgressBar
import dev.fitnessapp.app.ui.common.Tile
import dev.fitnessapp.app.ui.common.TileDivider
import dev.fitnessapp.app.ui.common.TonalButton
import dev.fitnessapp.app.ui.theme.Fit
import dev.fitnessapp.app.uidet.HeroLine
import dev.fitnessapp.app.uidet.PillTone
import dev.fitnessapp.app.uidet.StartWeight
import dev.fitnessapp.app.uidet.StripDay
import dev.fitnessapp.app.uidet.StripMark
import dev.fitnessapp.app.uidet.TodayHero
import dev.fitnessapp.app.uidet.TodayKind
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

/** One line of the notices tile: an unfinished set-up step, or an [alert] such as a missing permission or a sync problem. */
data class NoticeUi(val text: String, val icon: ImageVector, val action: String, val alert: Boolean = false, val onAction: () -> Unit = {})

/** The answer of the elbow check, or a start that failed: shown until dismissed. */
data class MessageUi(val text: String, val safety: Boolean, val onDismiss: () -> Unit = {})

/** Everything Today draws (UX 9.2, D166); [TodayRoute] gathers it, so every situation is a preview and a screenshot test. */
data class TodayView(
    val date: LocalDate,
    val hero: TodayHero,
    /** This week, and next week when it is planned. */
    val strips: List<List<StripDay>> = emptyList(),
    val safety: Pair<String, String>? = null,
    val messages: List<MessageUi> = emptyList(),
    /** Visits with friends that wait for an answer or were called off: never folded, because somebody waits (UX 28.5). */
    val visits: List<NoticeUi> = emptyList(),
    val notices: List<NoticeUi> = emptyList(),
    val habits: List<HabitRowUi> = emptyList(),
    /** A habit whose checkbox was tapped and that can still be undone. */
    val pendingHabit: String? = null,
    val timesSet: Boolean = true,
    /** "78.4 kg"; null before the first weigh-in. */
    val bodyweight: String? = null,
    /** "23 days ago" once the weigh-in is stale. */
    val bodyweightAge: String? = null,
    /** "session C": the challenge session that may be done today although it is not planned. */
    val instead: String? = null,
    val busy: Boolean = false,
)

class TodayActions(
    val main: () -> Unit = {},
    val change: () -> Unit = {},
    /** The page of the visit with a friend that the card is about. */
    val visit: () -> Unit = {},
    val instead: () -> Unit = {},
    val summary: () -> Unit = {},
    val retry: () -> Unit = {},
    val openDay: (LocalDate) -> Unit = {},
    val setTimes: () -> Unit = {},
    val weighIn: () -> Unit = {},
    val history: () -> Unit = {},
    val habitDone: (String, Boolean) -> Unit = { _, _ -> },
    val habitStart: (String) -> Unit = {},
)

/**
 * Today (UX 9, D166): one card with one answer, one button. Around it only what is due: the week strip, a safety state,
 * open notices in one tile, the home exercises, and two small tiles for bodyweight and past sessions.
 */
@Composable
fun TodayContent(v: TodayView, a: TodayActions, modifier: Modifier = Modifier, snackbar: @Composable () -> Unit = {}) {
    val pager = rememberPagerState { v.strips.size.coerceAtLeast(1) }
    Column(modifier.fillMaxSize()) {
        BoxWithConstraints(Modifier.weight(1f)) {
            val height = maxHeight
            GrowColumn(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 12.dp), minHeight = height - 24.dp) {
                Header(v.date, nextWeek = pager.currentPage > 0)
                if (v.strips.isNotEmpty()) WeekStrip(v.strips, pager, a.openDay)
                v.safety?.let { (title, line) -> SafetyBanner(title, line) }
                v.messages.forEach { m -> Banner(m.text, if (m.safety) BannerKind.SAFETY else BannerKind.ADVISORY, action = "OK", onAction = m.onDismiss) }
                if (v.visits.isNotEmpty()) RowsTile { v.visits.forEachIndexed { i, n -> if (i > 0) TileDivider(); NoticeRow(n) } }
                if (v.notices.isNotEmpty()) Notices(v.notices)
                Hero(v, a, Modifier.layoutId(GROW))
                if (v.hero.kind == TodayKind.SETUP) SetupRows(v, a) else if (dueHabits(v).isNotEmpty()) Habits(v, a)
                if (v.hero.kind != TodayKind.SETUP) Footer(v, a)
            }
        }
        snackbar()
        MainButton(v, a.main)
    }
}

private const val GROW = "grow"

/** A column at least [minHeight] high whose child [GROW] takes the height the others leave, and more when its content needs it. */
@Composable
private fun GrowColumn(modifier: Modifier, minHeight: Dp, content: @Composable () -> Unit) {
    Layout(content, modifier) { ms, c ->
        val gap = 12.dp.roundToPx()
        val loose = Constraints(minWidth = c.maxWidth, maxWidth = c.maxWidth)
        val fixed = ms.map { if (it.layoutId == GROW) null else it.measure(loose) }
        val left = minHeight.roundToPx() - fixed.sumOf { it?.height ?: 0 } - gap * (ms.size - 1).coerceAtLeast(0)
        val all = ms.mapIndexed { i, m -> fixed[i] ?: m.measure(loose.copy(minHeight = left.coerceAtLeast(0))) }
        layout(c.maxWidth, all.sumOf { it.height } + gap * (all.size - 1).coerceAtLeast(0)) {
            var y = 0
            all.forEach { p ->
                p.placeRelative(0, y)
                y += p.height + gap
            }
        }
    }
}

@Composable
private fun Header(date: LocalDate, nextWeek: Boolean) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 2.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(
            date.format(DateTimeFormatter.ofPattern("EEEE", Locale.ENGLISH)), style = MaterialTheme.typography.headlineMedium,
            modifier = Modifier.weight(1f).alignByBaseline().semantics { heading() },
        )
        Text(
            if (nextWeek) "Next week" else date.format(DateTimeFormatter.ofPattern("d MMMM", Locale.ENGLISH)), style = MaterialTheme.typography.titleSmall, color = Fit.Muted,
            modifier = Modifier.alignByBaseline(),
        )
    }
}

/** The week strip (UX 9.7): trained, planned, suggested, test or rest per day; a day opens Plan, a swipe shows next week. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun WeekStrip(weeks: List<List<StripDay>>, pager: PagerState, onOpen: (LocalDate) -> Unit) {
    HorizontalPager(pager, pageSpacing = 16.dp) { page ->
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            weeks.getOrNull(page).orEmpty().forEach { d ->
                val ink = if (d.today) Fit.OnAccent else Fit.Ink
                Column(
                    Modifier.weight(1f).heightIn(min = 52.dp).clip(RoundedCornerShape(16.dp)).background(if (d.today) Fit.Accent else Fit.Tile)
                        .clickable(role = Role.Button) { onOpen(d.date) }.semantics(mergeDescendants = true) { contentDescription = d.description }.padding(vertical = 6.dp),
                    horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(3.dp, Alignment.CenterVertically),
                ) {
                    Text(d.letter, style = MaterialTheme.typography.labelMedium, color = if (d.today) Fit.OnAccent else Fit.Muted)
                    Box(Modifier.size(16.dp), contentAlignment = Alignment.Center) {
                        when (d.mark) {
                            StripMark.DONE -> Icon(Icons.Rounded.Check, null, tint = if (d.today) Fit.OnAccent else Fit.Accent, modifier = Modifier.size(16.dp))
                            StripMark.TEST -> Icon(Icons.Rounded.Flag, null, tint = ink, modifier = Modifier.size(15.dp))
                            StripMark.PLANNED -> Box(Modifier.size(8.dp).clip(CircleShape).background(ink))
                            StripMark.SUGGESTED -> Box(Modifier.size(8.dp).border(2.dp, ink, CircleShape))
                            StripMark.REST -> Box(Modifier.size(8.dp, 2.dp).clip(CircleShape).background(if (d.today) Fit.OnAccent.copy(alpha = 0.5f) else Fit.Line))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SafetyBanner(title: String, line: String) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(Fit.SafetyContainer).border(1.dp, Fit.Safety.copy(alpha = 0.4f), RoundedCornerShape(18.dp))
            .padding(horizontal = 14.dp, vertical = 10.dp).semantics(mergeDescendants = true) {},
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Icon(Icons.Rounded.HealthAndSafety, "Safety", tint = Fit.Safety, modifier = Modifier.size(20.dp))
        Column {
            Text(title, style = MaterialTheme.typography.titleSmall)
            Text(line, style = MaterialTheme.typography.bodyMedium)
        }
    }
}

/** Problems and unfinished set-up share one tile: one line, or a count that folds open (UX 9.2). */
@Composable
private fun Notices(list: List<NoticeUi>) {
    var open by rememberSaveable { mutableStateOf(false) }
    Tile(radius = 18.dp, padding = PaddingValues(start = 14.dp, end = 4.dp), spacing = 0.dp) {
        if (list.size == 1) {
            NoticeRow(list[0])
        } else {
            val alert = list.any { it.alert }
            if (open) list.forEach { NoticeRow(it); TileDivider() }
            Row(
                Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable(role = Role.Button) { open = !open }.padding(end = 10.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Icon(if (open) Icons.Rounded.KeyboardArrowUp else list.first { it.alert == alert }.icon, null, tint = if (alert && !open) Fit.Advisory else Fit.Muted, modifier = Modifier.size(20.dp))
                Text(if (open) "Show less" else "${list.size} things need attention", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                if (!open) Icon(Icons.Rounded.KeyboardArrowDown, null, tint = Fit.Muted, modifier = Modifier.size(20.dp))
            }
        }
    }
}

@Composable
private fun NoticeRow(n: NoticeUi) {
    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Icon(n.icon, null, tint = if (n.alert) Fit.Advisory else Fit.Muted, modifier = Modifier.size(20.dp))
        Text(n.text, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f).padding(vertical = 6.dp))
        LinkButton(n.action, n.onAction, color = if (n.alert) Fit.Advisory else Fit.Accent)
    }
}

/** The one answer: when, what, how long, why, and what it holds; its button is docked below the screen. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Hero(v: TodayView, a: TodayActions, modifier: Modifier) {
    val h = v.hero
    Box(modifier.fillMaxWidth().clip(RoundedCornerShape(28.dp)).background(Fit.Tile), propagateMinConstraints = true) {
        if (h.kind == TodayKind.LOADING) {
            Box(Modifier.padding(20.dp), contentAlignment = Alignment.Center) { LoadingDumbbell(PLANNER_LINES) }
            return@Box
        }
        Box(Modifier.matchParentSize()) {
            Icon(
                glyph(h.kind), null, tint = Fit.Raised.copy(alpha = 0.5f),
                modifier = Modifier.align(Alignment.TopEnd).wrapContentSize(Alignment.TopEnd, unbounded = true).offset(x = 34.dp, y = 18.dp).size(210.dp),
            )
        }
        Column(Modifier.padding(20.dp).animateContentSize(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (h.pills.isNotEmpty()) FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                h.pills.forEach { p ->
                    when (p.tone) {
                        PillTone.PLAIN -> Pill(p.text)
                        PillTone.ACCENT -> Pill(p.text, container = Fit.Accent, content = Fit.OnAccent)
                        PillTone.SAFETY -> Pill(p.text, container = Fit.SafetyContainer, content = Fit.Safety)
                        PillTone.FRIEND -> Pill(p.text, container = Fit.FriendContainer, content = Fit.Friend)
                    }
                }
            }
            val big = MaterialTheme.typography.displayMedium
            Text(
                h.title, style = if (h.title.length > LONG_TITLE) big.copy(fontSize = 31.sp, lineHeight = 38.sp) else big,
                modifier = Modifier.padding(top = 8.dp).semantics { heading() },
            )
            h.facts?.let { Text(it, style = MaterialTheme.typography.bodyLarge) }
            h.reason?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = Fit.Muted) }
            h.progress?.let { ProgressBar(it, Modifier.padding(top = 8.dp)) }
            val due = dueHabits(v).size + v.visits.size + v.notices.size + (if (v.safety != null) 1 else 0)
            Coming(h, max = if (due > 1) 1 else 3)
            // The names fill the room a quiet day leaves; a busy day folds them behind a chip.
            val live = h.kind == TodayKind.LIVE
            val roomy = live || due < 2
            var open by rememberSaveable(h.title) { mutableStateOf(false) }
            if (h.exercises.isNotEmpty() && (roomy || open)) ExerciseNames(h.exercises, two = !live && (due > 0 || h.exercises.size > ONE_COLUMN))
            Spacer(Modifier.weight(1f))
            HeroChips(v, a, folds = h.exercises.isNotEmpty() && !roomy, open = open, onFold = { open = !open })
        }
    }
}

@Composable
private fun Coming(h: TodayHero, max: Int) {
    if (h.coming.isEmpty()) return
    Column(Modifier.padding(top = 8.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
        h.coming.take(max).forEach { c ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(c.label, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                Text(c.whenText, style = MaterialTheme.typography.bodyMedium, color = Fit.Muted)
            }
        }
    }
}

/** The exercise names only (D166): sets and loads belong to the session. */
@Composable
internal fun ExerciseNames(list: List<HeroLine>, two: Boolean, color: Color = Fit.Ink) {
    @Composable
    fun names(part: List<HeroLine>, modifier: Modifier) = Column(modifier, verticalArrangement = Arrangement.spacedBy(7.dp)) {
        part.forEach { e ->
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(e.name, style = MaterialTheme.typography.bodyMedium, color = if (e.done) Fit.Muted else color, modifier = Modifier.weight(1f))
                if (e.done) Icon(Icons.Rounded.Check, "Done", tint = Fit.Accent, modifier = Modifier.size(16.dp))
            }
        }
    }
    if (two) {
        val half = (list.size + 1) / 2
        Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(20.dp)) {
            names(list.take(half), Modifier.weight(1f))
            names(list.drop(half), Modifier.weight(1f))
        }
    } else {
        names(list, Modifier.padding(top = 8.dp))
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun HeroChips(v: TodayView, a: TodayActions, folds: Boolean, open: Boolean, onFold: () -> Unit) {
    val h = v.hero
    val instead = v.instead?.takeIf { h.kind == TodayKind.REST && !h.hard }
    if (!folds && !h.canChange && instead == null && h.kind != TodayKind.DONE && h.kind != TodayKind.ERROR && h.kind != TodayKind.SETUP) return
    FlowRow(Modifier.padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (folds) IconChip(if (open) "Hide" else if (h.exercises.size == 1) "1 exercise" else "${h.exercises.size} exercises", if (open) Icons.Rounded.KeyboardArrowUp else Icons.Rounded.KeyboardArrowDown, onFold, end = true)
        if (h.canChange) IconChip("Change", Icons.Rounded.Tune, a.change)
        h.visit?.let { IconChip(it, null, a.visit) }
        if (instead != null) IconChip("Do $instead today", null, a.instead)
        if (h.kind == TodayKind.DONE) IconChip("See summary", null, a.summary)
        if (h.kind == TodayKind.ERROR) IconChip("Try again", Icons.Rounded.Refresh, a.retry)
        if (h.kind == TodayKind.SETUP) IconChip("Train without goals", null, a.change)
    }
}

/** A raised pill with an optional icon, 48 dp high: the hero's and the sheets' secondary actions. */
@Composable
internal fun IconChip(text: String, icon: ImageVector?, onClick: () -> Unit, end: Boolean = false) {
    Row(
        Modifier.heightIn(min = 48.dp).clip(CircleShape).background(Fit.Raised).clickable(role = Role.Button, onClick = onClick).padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        if (icon != null && !end) Icon(icon, null, modifier = Modifier.size(20.dp))
        Text(text, style = MaterialTheme.typography.labelLarge, color = Fit.Ink)
        if (icon != null && end) Icon(icon, null, modifier = Modifier.size(20.dp))
    }
}

/** The home exercises still due today, or done (UX 9.6); a skipped or switched-off one is not shown. */
private fun dueHabits(v: TodayView): List<HabitRowUi> = v.habits.filter { it.done || it.action != HabitAction.NONE }

@Composable
private fun Habits(v: TodayView, a: TodayActions) {
    RowsTile {
        dueHabits(v).forEachIndexed { i, r ->
            if (i > 0) TileDivider()
            val pending = v.pendingHabit == r.habitId
            val done = r.done || pending
            val canStart = r.hasSession && !v.busy && !pending && v.hero.kind != TodayKind.LIVE
            IconRow(
                r.name, listOfNotNull(if (done) "Done" else r.time, if (done) null else if (r.measureToday) "measure today" else null, r.dose.takeIf { !done }).joinToString(" · "),
                muted = done, onClick = if (canStart) ({ a.habitStart(r.habitId) }) else null,
                lead = {
                    if (r.action == HabitAction.START) Icon(Icons.Rounded.Timer, null, tint = Fit.Muted, modifier = Modifier.size(20.dp))
                    else RoundCheck(done, r.name, enabled = r.action == HabitAction.QUICK) { on -> a.habitDone(r.habitId, on) }
                },
            ) {
                when {
                    pending -> LinkButton("Undo", { a.habitDone(r.habitId, false) })
                    r.action == HabitAction.START -> SmallButton("Start", enabled = canStart) { a.habitStart(r.habitId) }
                }
            }
        }
    }
}

/** What a new account still sets next to its goals (UX 9.3 SETUP). */
@Composable
private fun SetupRows(v: TodayView, a: TodayActions) {
    if (v.timesSet && v.bodyweight != null) return
    RowsTile {
        if (!v.timesSet) IconRow("Usual training times", null, lead = { Icon(Icons.Rounded.Schedule, null, tint = Fit.Muted, modifier = Modifier.size(20.dp)) }) { SmallButton("Set", onClick = a.setTimes) }
        if (!v.timesSet && v.bodyweight == null) TileDivider()
        if (v.bodyweight == null) IconRow("Bodyweight", null, lead = { Icon(Icons.Rounded.MonitorWeight, null, tint = Fit.Muted, modifier = Modifier.size(20.dp)) }) { SmallButton("Log", onClick = a.weighIn) }
    }
}

@Composable
private fun RowsTile(content: @Composable ColumnScope.() -> Unit) =
    Tile(padding = PaddingValues(start = 8.dp, end = 8.dp, top = 4.dp, bottom = 4.dp), spacing = 0.dp, content = content)

@Composable
private fun IconRow(title: String, line: String?, muted: Boolean = false, onClick: (() -> Unit)? = null, lead: @Composable () -> Unit, trail: @Composable RowScope.() -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 60.dp).then(if (onClick != null) Modifier.clip(RoundedCornerShape(16.dp)).clickable(onClick = onClick) else Modifier).padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) { lead() }
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.labelLarge, color = if (muted) Fit.Muted else Fit.Ink)
            if (!line.isNullOrEmpty()) Text(line, style = MaterialTheme.typography.bodySmall, color = Fit.Muted)
        }
        trail()
    }
}

/** A round 28 dp checkbox with a 48 dp target. */
@Composable
private fun RoundCheck(checked: Boolean, name: String, enabled: Boolean, onChange: (Boolean) -> Unit) {
    Box(
        Modifier.size(48.dp).clip(CircleShape).toggleable(checked, enabled = enabled, role = Role.Checkbox, onValueChange = onChange).semantics { contentDescription = "$name done" },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier.size(28.dp).clip(CircleShape).then(if (checked) Modifier.background(Fit.Accent) else Modifier.border(2.dp, Fit.Outline, CircleShape)),
            contentAlignment = Alignment.Center,
        ) { if (checked) Icon(Icons.Rounded.Check, null, tint = Fit.OnAccent, modifier = Modifier.size(18.dp)) }
    }
}

@Composable
private fun SmallButton(text: String, enabled: Boolean = true, onClick: () -> Unit) {
    Box(
        Modifier.heightIn(min = 48.dp).clip(CircleShape).background(Fit.Raised).clickable(enabled = enabled, role = Role.Button, onClick = onClick).padding(horizontal = 18.dp),
        contentAlignment = Alignment.Center,
    ) { Text(text, style = MaterialTheme.typography.titleSmall, color = if (enabled) Fit.Ink else Fit.Muted) }
}

@Composable
private fun Footer(v: TodayView, a: TodayActions) {
    Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        FooterTile(v.bodyweight ?: "Log bodyweight", Icons.Rounded.MonitorWeight, a.weighIn, Modifier.weight(1f).fillMaxHeight(), v.bodyweightAge)
        FooterTile("Past sessions", Icons.Rounded.History, a.history, Modifier.weight(1f).fillMaxHeight())
    }
}

@Composable
private fun FooterTile(text: String, icon: ImageVector, onClick: () -> Unit, modifier: Modifier, alert: String? = null) {
    Row(
        modifier.heightIn(min = 48.dp).clip(RoundedCornerShape(18.dp)).background(Fit.Tile).clickable(role = Role.Button, onClick = onClick).padding(horizontal = 14.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Icon(icon, null, tint = if (alert != null) Fit.Advisory else Fit.Muted, modifier = Modifier.size(20.dp))
        Column {
            Text(text, style = MaterialTheme.typography.titleSmall)
            if (alert != null) Text(alert, style = MaterialTheme.typography.bodySmall, color = Fit.Advisory)
        }
    }
}

/** The screen's one button (P1); its weight says how strong the advice is (D166 (2)). */
@Composable
private fun MainButton(v: TodayView, onClick: () -> Unit) {
    val h = v.hero
    Box(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 8.dp), contentAlignment = Alignment.Center) {
        val m = Modifier.fillMaxWidth()
        val text = h.button
        val starts = h.kind != TodayKind.SETUP && h.kind != TodayKind.ERROR
        when {
            text == null -> Box(m.heightIn(min = 58.dp).clip(CircleShape).background(Fit.Raised.copy(alpha = 0.4f)))
            h.weight == StartWeight.FILLED -> PrimaryButton(text, onClick, m, enabled = !v.busy, icon = Icons.Rounded.PlayArrow.takeIf { starts })
            h.weight == StartWeight.TONAL -> TonalButton(text, onClick, m, enabled = !v.busy, height = 58.dp)
            else -> Box(m.heightIn(min = 58.dp).clip(CircleShape).clickable(enabled = !v.busy, role = Role.Button, onClick = onClick), contentAlignment = Alignment.Center) {
                Text(text, style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold), color = Fit.Accent, textAlign = TextAlign.Center)
            }
        }
    }
}

private fun glyph(k: TodayKind): ImageVector = when (k) {
    TodayKind.REST, TodayKind.PLANNED_REST -> Icons.Rounded.Bedtime
    TodayKind.TEST -> Icons.Rounded.Flag
    TodayKind.DONE -> Icons.Rounded.Check
    TodayKind.SETUP -> Icons.Rounded.TrackChanges
    TodayKind.VISIT -> Icons.Rounded.Group
    else -> Icons.Rounded.FitnessCenter
}

/** A title longer than this is set smaller, so it stays on two lines at most. */
private const val LONG_TITLE = 16

/** More names than this go into two columns. */
private const val ONE_COLUMN = 7
