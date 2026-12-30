package dev.fitnessapp.app.ui.live

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.fitnessapp.app.platform.AppClock
import dev.fitnessapp.app.ui.common.PrimaryButton
import dev.fitnessapp.app.ui.common.TonalButton
import dev.fitnessapp.app.ui.friends.FriendInitial
import dev.fitnessapp.app.ui.theme.Fit
import dev.fitnessapp.app.ui.together.ClosenessMark
import dev.fitnessapp.app.uidet.FriendLine
import dev.fitnessapp.app.uidet.GymAsk
import dev.fitnessapp.app.uidet.NextUp

/** Where the friend is, in one line above the set card (UX 28.7). */
@Composable
fun FriendTile(friend: String, line: FriendLine, modifier: Modifier = Modifier) {
    Row(
        modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp)).background(if (line.live) Fit.FriendContainer else Fit.Tile).padding(horizontal = 16.dp, vertical = 12.dp)
            .semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite },
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (line.live) FriendInitial(friend, size = 28.dp, style = MaterialTheme.typography.labelLarge, solid = true)
        else Icon(Icons.Rounded.CloudOff, null, tint = Fit.Muted, modifier = Modifier.size(28.dp).padding(2.dp))
        Column(Modifier.weight(1f)) {
            Text(line.title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.ExtraBold)
            Text(line.detail, style = MaterialTheme.typography.bodyMedium, color = if (line.live) Fit.OnFriendContainer else Fit.Muted)
        }
        line.closeness?.let { ClosenessMark(it, friend) }
    }
}

/** What the user does after this exercise, and how close the friend will be then. */
@Composable
fun NextUpRow(next: NextUp, friend: String, modifier: Modifier = Modifier) {
    Row(
        modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp).semantics(mergeDescendants = true) {},
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text("Next", style = MaterialTheme.typography.bodyMedium, color = Fit.Muted)
        Text(next.name, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
        ClosenessMark(next.closeness, friend)
    }
}

/** The question after the friend swapped or skipped an exercise. Closing it leaves the user's own session as it is. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FriendSheet(ask: GymAsk, friend: String, onAnswer: (same: Boolean) -> Unit, onLater: () -> Unit) {
    val shownAt = remember { AppClock.nowMs() }
    // It comes up by itself: a tap that was meant for what stood there is no answer.
    val meant = { AppClock.nowMs() - shownAt > GUARD_MS }
    ModalBottomSheet(onDismissRequest = { if (meant()) onAnswer(false) else onLater() }, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        FriendQuestion(ask, friend, Modifier.navigationBarsPadding()) { if (meant()) onAnswer(it) }
    }
}

@Composable
fun FriendQuestion(ask: GymAsk, friend: String, modifier: Modifier = Modifier, onAnswer: (same: Boolean) -> Unit) {
    Column(modifier.verticalScroll(rememberScrollState()).padding(PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp)), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(Modifier.fillMaxWidth().padding(bottom = 8.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            FriendInitial(friend, solid = true)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(ask.title, style = MaterialTheme.typography.titleLarge, modifier = Modifier.semantics { heading() })
                Text(ask.text, style = MaterialTheme.typography.bodyLarge, color = Fit.Muted)
            }
        }
        PrimaryButton(ask.yes, { onAnswer(true) }, Modifier.fillMaxWidth())
        TonalButton(ask.no, { onAnswer(false) }, Modifier.fillMaxWidth())
    }
}

private const val GUARD_MS = 500L
