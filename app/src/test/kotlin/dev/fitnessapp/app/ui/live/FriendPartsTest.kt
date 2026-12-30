package dev.fitnessapp.app.ui.live

import android.app.Application
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.github.takahirom.roborazzi.captureRoboImage
import dev.fitnessapp.algo.planning.together.Closeness
import dev.fitnessapp.app.ui.theme.Fit
import dev.fitnessapp.app.ui.theme.FitnessTheme
import dev.fitnessapp.app.ui.together.PlanCases
import dev.fitnessapp.app.uidet.GymAsk
import dev.fitnessapp.app.uidet.GymNow
import dev.fitnessapp.app.uidet.News
import dev.fitnessapp.app.uidet.NextUp
import dev.fitnessapp.app.uidet.UiGym
import dev.fitnessapp.data.together.ChangeKind
import dev.fitnessapp.data.together.GymChange
import dev.fitnessapp.data.together.GymState
import dev.fitnessapp.data.together.Progress
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The friend in the live session (UX 28.7): every state of the line, the next exercise, and the questions. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w393dp-h1000dp-hdpi", application = Application::class)
class FriendPartsTest {
    @get:Rule
    val compose = createComposeRule()

    private fun name(slug: String) = PlanCases.catalog.exercise(slug)?.nameEn

    private fun shot(file: String, scale: Float, content: @Composable () -> Unit) {
        compose.setContent {
            val d = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(d.density, scale)) {
                FitnessTheme { Surface(Modifier.fillMaxWidth(), color = Fit.Ground) { content() } }
            }
        }
        compose.onRoot().captureRoboImage("src/test/screenshots/live_friend_$file.png")
    }

    @Composable
    private fun Lines(friend: String, vararg nows: GymNow) = Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        nows.forEach { FriendTile(friend, UiGym.line(it, ::name, PlanCases.places)) }
    }

    private fun now(state: GymState?, theirs: String? = null, mine: String? = null, set: Int? = null, resting: Boolean = false, news: News = News.FRESH, friend: String = "Sanne") =
        GymNow(friend, mine, resting, state?.let { Progress(it, theirs, set, set?.let { 3 }) }, news, "18:15")

    private val beside = now(GymState.SET, "cable_crunch", "triceps_pushdown_rope", 1)
    private val turn = now(GymState.REST, "cable_crunch", "triceps_pushdown_rope", 1)
    private val near = now(GymState.SET, "seated_leg_curl", "leg_extension", 2)
    private val apart = now(GymState.REST, "leg_press_45", "bench_press_barbell", 2, resting = true)

    @Test fun training() = shot("training", 1f) {
        Lines("Sanne", beside, turn, now(GymState.SET, "bench_press_barbell", "bench_press_barbell", 2), near, apart, now(GymState.WARMUP, "bench_press_barbell", "bench_press_barbell"), now(GymState.SET, null, "leg_extension", 1))
    }

    @Test fun quiet() = shot("quiet", 1f) {
        Lines("Sanne", now(null, news = News.NONE), now(null), now(GymState.DONE), now(GymState.SET, "cable_crunch", set = 2, news = News.OLD), now(GymState.SET, "cable_crunch", set = 2, news = News.CUT_OFF), now(null, news = News.CUT_OFF))
    }

    private val tim = "Tim van den Berg"

    @Test fun trainingLarge() = shot("training_large", 1.3f) {
        Lines(tim, now(GymState.SET, "bulgarian_split_squat_db", "bulgarian_split_squat_db", 1, friend = tim), beside.copy(friend = tim), turn.copy(friend = tim), apart.copy(friend = tim))
    }

    @Test fun trainingLargest() = shot("training_largest", 2f) { Lines(tim, beside.copy(friend = tim), turn.copy(friend = tim), now(GymState.SET, "cable_crunch", set = 2, news = News.CUT_OFF, friend = tim)) }

    @Composable
    private fun NextUps() = Column(Modifier.padding(12.dp)) {
        NextUpRow(NextUp("Bench press", Closeness.SAME), "Sanne")
        NextUpRow(NextUp("Triceps pushdown, rope", Closeness.STATION), "Sanne")
        NextUpRow(NextUp("Assisted one-arm pull-up (machine)", Closeness.NEAR), "Sanne")
        NextUpRow(NextUp("Leg extension", Closeness.APART), "Sanne")
        NextUpRow(NextUp("Dumbbell lateral raise", null), "Sanne")
    }

    @Test fun next() = shot("next", 1f) { NextUps() }

    @Test fun nextLargest() = shot("next_largest", 2f) { NextUps() }

    private fun change(from: String, to: String?) = GymChange("$from-$to", if (to == null) ChangeKind.SKIP else ChangeKind.SWAP, from, to)
    private fun swap(from: String, to: String, offer: String, station: String? = null, friend: String = "Sanne"): GymAsk =
        UiGym.swap(friend, UiGym.changes(listOf(change(from, to))).single(), "row", offer, ::name, station)
    private fun skip(vararg slugs: String): GymAsk = UiGym.skip("Sanne", UiGym.changes(slugs.map { change(it, null) }), slugs.toList(), slugs.map { name(it)!! })

    private val same = swap("bench_press_barbell", "machine_chest_press", "machine_chest_press")

    @Test fun askSame() = shot("ask_same", 1f) { FriendQuestion(same, "Sanne") {} }

    @Test fun askBesideLarge() = shot("ask_beside_large", 1.3f) { FriendQuestion(swap("triceps_pushdown_rope", "cable_crunch", "cable_curl", "Cable station (dual)", tim), tim) {} }

    @Test fun askSkip() = shot("ask_skip", 1f) { FriendQuestion(skip("bench_press_barbell"), "Sanne") {} }

    @Test fun askSkipsLargest() = shot("ask_skips_largest", 2f) { FriendQuestion(skip("bench_press_barbell", "bulgarian_split_squat_db", "machine_chest_press"), "Sanne") {} }
}
