package dev.fitnessapp.app.ui.exercises

import android.graphics.BitmapFactory
import android.graphics.SurfaceTexture
import android.media.MediaPlayer
import android.provider.Settings
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import com.github.takahirom.roborazzi.captureRoboImage
import dev.fitnessapp.app.ui.theme.FitnessTheme
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowMediaPlayer

/** D175: the animation panel and its text, and when the clip plays, waits and gives up. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-xxhdpi")
class ExerciseGuideTest {
    @get:Rule
    val compose = createComposeRule()

    private val app = ApplicationProvider.getApplicationContext<android.app.Application>()
    private val texture = SurfaceTexture(0)
    private var failed = false

    @Before
    fun media() = ShadowMediaPlayer.setMediaInfoProvider { ShadowMediaPlayer.MediaInfo(3000, 0) }

    private fun opened(slug: String = "leg_press_45", play: Boolean): ClipPlayer =
        ClipPlayer(app.assets, ExerciseGuides.clip(slug)) { failed = true }.also {
            it.update(front = true, playing = play)
            it.onSurfaceTextureAvailable(texture, 400, 300)
            shadowOf(android.os.Looper.getMainLooper()).idle()
        }

    @Test
    fun playsInALoopAndPauses() {
        val clip = opened(play = true)
        val p = clip.player.shouldNotBeNull()
        p.isLooping shouldBe true
        clip.onSurfaceTextureUpdated(texture)
        p.isPlaying shouldBe true
        clip.update(front = true, playing = false)
        p.isPlaying shouldBe false
        clip.update(front = true, playing = true)
        p.isPlaying shouldBe true
        clip.release()
        clip.player.shouldBeNull()
        failed shouldBe false
    }

    @Test
    fun aWaitingClipStopsOnItsFirstFrame() {
        val clip = opened(play = false)
        val p = clip.player.shouldNotBeNull()
        p.isPlaying shouldBe true
        clip.onSurfaceTextureUpdated(texture)
        p.isPlaying shouldBe false
        clip.release()
    }

    @Test
    fun aClipStopsWhenThePageLeavesTheFront() {
        val clip = opened(play = true)
        val p = clip.player.shouldNotBeNull()
        clip.update(front = false, playing = true) // also before the first frame
        p.isPlaying shouldBe false
        clip.update(front = true, playing = true)
        p.isPlaying shouldBe true
        clip.release()
    }

    @Test
    fun aMissingOrBrokenClipGivesUpWithoutACrash() {
        opened(slug = "no_such_exercise", play = true).player.shouldBeNull()
        failed shouldBe true
        failed = false
        val clip = opened(play = true)
        shadowOf(clip.player.shouldNotBeNull()).invokeErrorListener(MediaPlayer.MEDIA_ERROR_UNKNOWN, 0)
        clip.player.shouldBeNull()
        failed shouldBe true
    }

    @Test
    fun aTapPausesAndResumes() {
        compose.setContent { FitnessTheme { ExerciseClip("leg_press_45", "Leg press") } }
        val panel = compose.onNodeWithContentDescription("Animation of Leg press")
        panel.state() shouldBe "Playing"
        panel.performClick()
        panel.state() shouldBe "Paused"
        panel.performClick()
        panel.state() shouldBe "Playing"
    }

    @Test
    fun removeAnimationsStartsPaused() {
        Settings.Global.putFloat(app.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 0f)
        compose.setContent { FitnessTheme { ExerciseClip("leg_press_45", "Leg press") } }
        compose.onNodeWithContentDescription("Animation of Leg press").state() shouldBe "Paused"
    }

    private fun androidx.compose.ui.test.SemanticsNodeInteraction.state(): String =
        fetchSemanticsNode().config[androidx.compose.ui.semantics.SemanticsProperties.StateDescription]

    private fun shot(name: String, playing: Boolean) {
        val guide = ExerciseGuides.of(app.assets, "leg_press_45").shouldNotBeNull()
        val frame = BitmapFactory.decodeStream(requireNotNull(javaClass.getResourceAsStream("/exercise_guide_frame.png"))).asImageBitmap()
        compose.setContent {
            FitnessTheme {
                Surface {
                    androidx.compose.foundation.layout.Box(Modifier.padding(16.dp)) {
                        ExerciseGuideTile(guide) { ClipPanel("45° leg press", playing, {}) { Image(frame, null, Modifier.fillMaxSize()) } }
                    }
                }
            }
        }
        compose.onNodeWithText(guide.setup).assertExists()
        compose.onRoot().captureRoboImage("src/test/screenshots/exercise_guide_$name.png")
    }

    /** A still of the clip stands in for the video: Robolectric has no video decoder. */
    @Test
    fun playing() = shot("playing", true)

    @Test
    @Config(fontScale = 2f, qualifiers = "w360dp-h1600dp-xxhdpi")
    fun pausedLarge() = shot("paused_large", false)
}
