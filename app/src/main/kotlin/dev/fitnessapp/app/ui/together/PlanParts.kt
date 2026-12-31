package dev.fitnessapp.app.ui.together

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathOperation
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.fitnessapp.algo.planning.together.Closeness
import dev.fitnessapp.app.ui.common.Segmented
import dev.fitnessapp.app.ui.common.Tile
import dev.fitnessapp.app.ui.common.TileDivider
import dev.fitnessapp.app.ui.friends.FriendInitial
import dev.fitnessapp.app.ui.theme.Fit
import dev.fitnessapp.app.uidet.PlanRow
import dev.fitnessapp.app.uidet.PlanUi
import dev.fitnessapp.app.uidet.Strands
import dev.fitnessapp.app.uidet.UiPlan
import dev.fitnessapp.app.uidet.VisitPlan
import dev.fitnessapp.app.uidet.VisitSwitch

/** Two circles, the user's and the friend's, as close as the two are (UX 28.1); only the user's when the friend is not there. */
@Composable
fun ClosenessMark(closeness: Closeness?, friend: String, modifier: Modifier = Modifier) {
    val text = UiPlan.closeness(closeness, friend)
    Canvas(modifier.size(34.dp, 18.dp).semantics { contentDescription = text }) {
        fun circle(x: Float, r: Float) = Path().apply { addOval(Rect(Offset(x.dp.toPx(), center.y), r.dp.toPx())) }
        val (mine, theirs, r) = when (closeness) {
            Closeness.SAME -> Triple(13f, 21f, 8f)
            Closeness.STATION -> Triple(9f, 25f, 7.5f)
            Closeness.NEAR -> Triple(7.5f, 26.5f, 7f)
            Closeness.APART -> Triple(5f, 29f, 4.5f)
            null -> Triple(17f, null, 7f)
        }
        drawPath(circle(mine, r), Fit.Accent)
        if (theirs != null) drawPath(circle(theirs, r), Fit.Friend)
        if (closeness == Closeness.SAME) drawPath(Path.combine(PathOperation.Intersect, circle(mine, r), circle(theirs!!, r)), Fit.Ink)
    }
}

/** Two lines from the start to the end of the session: they touch while both do the same and drift apart as the two do (UX 28.6). */
@Composable
private fun TwoLines(s: Strands, modifier: Modifier = Modifier) {
    Canvas(modifier.fillMaxWidth().height(52.dp).semantics { contentDescription = "How close you are during the session" }) {
        val edge = 6.dp.toPx()
        fun x(share: Float) = edge + share * (size.width - 2 * edge)
        fun line(side: Int, until: Float) = Path().apply {
            fun y(i: Int) = center.y + side * GAP.getValue(s.pieces[i].closeness).dp.toPx()
            // The curve from piece i to the next one, not wider than the shorter of the two.
            fun bend(i: Int) = minOf(9.dp.toPx(), (x(s.pieces[i].to) - x(s.pieces[i].from)) / 2, (x(s.pieces[i + 1].to) - x(s.pieces[i + 1].from)) / 2)
            moveTo(x(0f), y(0))
            for (i in s.pieces.indices) {
                val to = s.pieces[i].to
                if (i == s.pieces.lastIndex || to >= until) return@apply lineTo(x(minOf(to, until)), y(i))
                lineTo(x(to) - bend(i), y(i))
                cubicTo(x(to), y(i), x(to), y(i + 1), x(to) + bend(i), y(i + 1))
            }
        }
        val stroke = Stroke(6.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
        drawPath(line(-1, s.mine), Fit.Accent, style = stroke)
        drawPath(line(1, s.friend), Fit.Friend, style = stroke)
    }
}

/** Half the distance between the two lines at each level, in dp. */
private val GAP = mapOf(Closeness.SAME to 3f, Closeness.STATION to 6.5f, Closeness.NEAR to 12f, Closeness.APART to 21f)

/** "Legs + push", with the friend, the time and the length below it. */
@Composable
internal fun PlanTitle(p: VisitPlan, friend: String) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(p.title, style = MaterialTheme.typography.headlineMedium, modifier = Modifier.semantics { heading() })
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FriendInitial(friend, size = 24.dp, style = MaterialTheme.typography.labelMedium)
            Text(p.line.replace(" min", "\u00A0min"), style = MaterialTheme.typography.bodyLarge, color = Fit.Muted)
        }
    }
}

/** What happens to the challenge session of the day, and what the other choice would bring. */
@Composable
internal fun ChallengeSwitch(s: VisitSwitch, onChoose: (Boolean) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Segmented(listOf(false, true), s.other, { if (it) "Another session" else "Session ${s.slot}" }, onChoose, Modifier.fillMaxWidth())
        s.lines.forEach { Text(it, style = MaterialTheme.typography.bodyMedium, color = Fit.Muted) }
    }
}

/** The joint plan: how close the two are, what was left out, and the user's own exercises. */
@Composable
internal fun PlanBody(p: PlanUi, friend: String) {
    val sentence = p.sentence
    if (sentence != null) Tile(spacing = 4.dp) {
        p.strands?.let { s ->
            TwoLines(s)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                listOf(s.start, s.end).forEach { Text(it, style = MaterialTheme.typography.bodySmall, color = Fit.Muted) }
            }
        }
        Text(sentence, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 4.dp))
    }
    p.leftOut.forEach { Text(it, style = MaterialTheme.typography.bodyMedium, color = Fit.Muted) }
    Column {
        p.rows.forEachIndexed { i, r ->
            if (i > 0) TileDivider()
            PlanLine(r, friend)
        }
    }
}

@Composable
private fun PlanLine(r: PlanRow, friend: String) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 11.dp).semantics(mergeDescendants = true) {}, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        ClosenessMark(r.closeness, friend, Modifier.padding(top = 3.dp))
        Column(Modifier.weight(1f)) {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(r.name, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f).alignByBaseline())
                Text(r.sets, style = MaterialTheme.typography.bodyMedium, color = Fit.Muted, modifier = Modifier.alignByBaseline())
            }
            r.friend?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = Fit.Friend) }
        }
    }
}
