package dev.fitnessapp.app.ui.today

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Group
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.fitnessapp.app.ui.common.Banner
import dev.fitnessapp.app.ui.common.BannerKind
import dev.fitnessapp.app.ui.common.ChipButton
import dev.fitnessapp.app.ui.common.LinkButton
import dev.fitnessapp.app.ui.common.LoadingDumbbell
import dev.fitnessapp.app.ui.common.PrimaryButton
import dev.fitnessapp.app.ui.common.TileLabel
import dev.fitnessapp.app.ui.theme.Fit
import dev.fitnessapp.app.uidet.BuiltFacts
import dev.fitnessapp.app.uidet.HeroLine
import dev.fitnessapp.app.uidet.PickWarning
import dev.fitnessapp.app.uidet.SessionNames
import dev.fitnessapp.app.uidet.Suggestion
import dev.fitnessapp.app.uidet.TimeChip

/** "Change today" (UX 9.5, D166): every other choice of the day in one place. */
data class ChangeUi(
    /** The rule a session today breaks (the day before a test), null for none. */
    val hard: String? = null,
    val suggestions: List<Suggestion> = emptyList(),
    /** The [Suggestion.key] of the session on the card; null when it is the user's own mix or a rest day. */
    val selected: String? = null,
    /** The user's own mix on the card: "Legs + pull · ~55 min". */
    val own: String? = null,
    val notToday: String? = null,
    val chips: List<TimeChip> = emptyList(),
    val chip: TimeChip? = null,
    val instead: String? = null,
    /** The friend of the visit that today's card is about; null when a visit can still be planned for today. */
    val friend: String? = null,
    val canPlan: Boolean = false,
    /** The way back to the day's own card after a choice on a rest or done day: "Rest after all". */
    val undo: String? = null,
)

class ChangeActions(
    val pick: (Suggestion) -> Unit = {},
    val custom: () -> Unit = {},
    val chip: (TimeChip) -> Unit = {},
    val instead: () -> Unit = {},
    val friend: () -> Unit = {},
    val empty: () -> Unit = {},
    val repeat: () -> Unit = {},
    val plan: () -> Unit = {},
    val undo: () -> Unit = {},
    val done: () -> Unit = {},
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ChangeContent(u: ChangeUi, a: ChangeActions) = SheetColumn {
    Text("Change today", style = MaterialTheme.typography.titleLarge, modifier = Modifier.semantics { heading() })
    u.hard?.let { Banner(it, BannerKind.SAFETY) }
    TileLabel(if (u.suggestions.isNotEmpty() && u.hard == null) "Suggested" else "Session", Modifier.padding(top = 4.dp))
    // "Custom" is always the last tile.
    TileGrid(u.suggestions + null, columns = if (u.suggestions.isEmpty()) 1 else 2) { s, m ->
        if (s == null) SessionTile("Custom", u.own ?: "Choose the type", u.own != null, m, a.custom)
        else SessionTile(s.title, s.minutes?.let { "~$it min" } ?: "", s.key == u.selected, m, { a.pick(s) })
    }
    u.notToday?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = Fit.Muted) }
    if (u.chips.isNotEmpty()) TimeChoice(u.chips, u.chip, a.chip)
    TileLabel("Something else", Modifier.padding(top = 4.dp))
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        u.instead?.let { IconChip("Do $it today", null, a.instead) }
        IconChip(u.friend?.let { "Visit with $it" } ?: "With a friend", Icons.Rounded.Group, a.friend)
        IconChip("Empty session", null, a.empty)
        IconChip("Repeat past session", null, a.repeat)
    }
    if (u.canPlan || u.undo != null) FlowRow(Modifier.offset(x = (-12).dp)) {
        if (u.canPlan) LinkButton("Add to calendar", a.plan)
        u.undo?.let { LinkButton(it, a.undo) }
    }
    PrimaryButton("Done", a.done, Modifier.fillMaxWidth())
}

/** The custom session (UX 9.5, D166): tick any mix of the four parts; the session builds itself below. Nothing is locked. */
data class CustomUi(
    val hard: String? = null,
    val picked: Set<String> = emptySet(),
    /** Why a part is a poor idea today, by family. */
    val warnings: Map<String, PickWarning> = emptyMap(),
    val chips: List<TimeChip> = emptyList(),
    val chip: TimeChip? = null,
    val built: BuiltFacts? = null,
    val building: Boolean = false,
    /** Why nothing could be built for this mix. */
    val empty: String? = null,
)

class CustomActions(val back: () -> Unit = {}, val toggle: (String) -> Unit = {}, val chip: (TimeChip) -> Unit = {}, val use: () -> Unit = {})

@Composable
fun CustomContent(u: CustomUi, a: CustomActions) = SheetColumn {
    Row(Modifier.offset(x = (-12).dp), verticalAlignment = Alignment.CenterVertically) {
        IconButton(a.back) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back", tint = Fit.Ink) }
        Text("Custom session", style = MaterialTheme.typography.titleLarge, modifier = Modifier.semantics { heading() })
    }
    u.hard?.let { Banner(it, BannerKind.SAFETY) }
    TileLabel("What to train")
    TileGrid(SessionNames.PARTS, columns = 2) { p, m ->
        val w = u.warnings[p]
        SessionTile(SessionNames.part(p), w?.hint ?: PART_LINES.getValue(p), p in u.picked, m, { a.toggle(p) }, hint = w != null, role = Role.Checkbox)
    }
    SessionNames.PARTS.firstOrNull { it in u.picked && it in u.warnings }?.let { u.warnings.getValue(it) }?.let { w ->
        Banner(w.text, if (w.safety) BannerKind.SAFETY else BannerKind.ADVISORY, icon = if (w.safety) BannerKind.SAFETY.icon else Icons.Rounded.Warning)
    }
    if (u.chips.isNotEmpty()) TimeChoice(u.chips, u.chip, a.chip)
    val title = SessionNames.mix(u.picked)
    val b = u.built
    // A fixed minimum keeps the button in place while the preview changes.
    Column(Modifier.heightIn(min = 118.dp).padding(top = 4.dp)) {
        when {
            title.isEmpty() -> Text("Pick one or more to see your session.", style = MaterialTheme.typography.bodyMedium, color = Fit.Muted)
            b != null -> {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(title, style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.ExtraBold), modifier = Modifier.weight(1f).alignByBaseline())
                    Text("~${b.minutes} min", style = MaterialTheme.typography.bodyMedium, color = Fit.Muted, modifier = Modifier.alignByBaseline())
                }
                ExerciseNames(b.exercises.map { HeroLine(it) }, two = b.exercises.size > 3, color = Fit.Muted)
            }
            u.building -> LoadingDumbbell(listOf("Building your session…"), height = 40.dp)
            else -> Text(u.empty ?: "Couldn't build this session.", style = MaterialTheme.typography.bodyMedium, color = Fit.Muted)
        }
    }
    PrimaryButton(if (title.isEmpty()) "Use this session" else "Use " + SessionNames.inline(title), a.use, Modifier.fillMaxWidth(), enabled = b != null)
}

private val PART_LINES = mapOf("LEGS" to "Quads, hamstrings", "PUSH" to "Chest, shoulders", "PULL" to "Back, biceps", "CORE" to "Abs, lower back")

@Composable
private fun SheetColumn(content: @Composable ColumnScope.() -> Unit) = Column(
    Modifier.verticalScroll(rememberScrollState()).padding(start = 20.dp, end = 20.dp, bottom = 16.dp).navigationBarsPadding(),
    verticalArrangement = Arrangement.spacedBy(12.dp), content = content,
)

/** A session as a tile: its name in bold, the time or a hint on its own quieter line. */
@Composable
private fun SessionTile(title: String, line: String, selected: Boolean, modifier: Modifier, onClick: () -> Unit, hint: Boolean = false, role: Role = Role.RadioButton) {
    val tap = if (role == Role.Checkbox) Modifier.toggleable(selected, role = role, onValueChange = { onClick() }) else Modifier.selectable(selected, role = role, onClick = onClick)
    Column(
        modifier.heightIn(min = 64.dp).clip(RoundedCornerShape(20.dp)).background(if (selected) Fit.Accent else Fit.Raised).then(tap).padding(horizontal = 16.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp, Alignment.CenterVertically),
    ) {
        Text(title, style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.ExtraBold), color = if (selected) Fit.OnAccent else Fit.Ink)
        if (line.isNotEmpty()) Text(line, style = MaterialTheme.typography.bodySmall, color = if (selected) Fit.OnAccent.copy(alpha = 0.8f) else if (hint) Fit.Advisory else Fit.Muted)
    }
}

/** Equal tiles in [columns]; the tiles of a row share its height. */
@Composable
private fun <T> TileGrid(items: List<T>, columns: Int, tile: @Composable (T, Modifier) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        items.chunked(columns).forEach { row ->
            Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                row.forEach { tile(it, Modifier.weight(1f).fillMaxHeight()) }
                repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

/** "Time you have" (UX 9.4): four equal chips, fewer per row when a calendar chip or large text needs the room. */
@Composable
private fun TimeChoice(chips: List<TimeChip>, chip: TimeChip?, onChip: (TimeChip) -> Unit) {
    TileLabel("Time you have", Modifier.padding(top = 4.dp))
    val columns = if (LocalDensity.current.fontScale >= LARGE_TEXT) 2 else if (chips.size > 4) 3 else 4
    TileGrid(chips, columns) { ch, m -> ChipButton(ch.label, ch == chip, { onChip(ch) }, m, padding = 4.dp) }
}

private const val LARGE_TEXT = 1.2f
