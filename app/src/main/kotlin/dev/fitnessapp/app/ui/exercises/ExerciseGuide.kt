package dev.fitnessapp.app.ui.exercises

import android.content.Context
import android.content.res.AssetManager
import android.graphics.SurfaceTexture
import android.media.MediaPlayer
import android.provider.Settings
import android.view.Surface
import android.view.TextureView
import android.view.View
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.LifecycleResumeEffect
import dev.fitnessapp.app.ui.common.Tile
import dev.fitnessapp.app.ui.common.TileLabel
import dev.fitnessapp.app.ui.theme.Fit
import java.io.IOException
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** The text under an exercise's animation (D175, UX 13.3). */
@Serializable
data class ExerciseGuide(val setup: String, val move: String, val watch: String)

/**
 * The bundled guides (D175): `assets/exercise_guide/guide.json` holds the texts, and next to it lies one clip per
 * catalog slug, rendered by `tools/exercise-animations`. `ExerciseGuideAssetsTest` keeps both complete.
 */
object ExerciseGuides {
    const val DIR = "exercise_guide"

    fun clip(slug: String): String = "$DIR/$slug.mp4"

    fun parse(json: String): Map<String, ExerciseGuide> = Json.decodeFromString(json)

    @Volatile
    private var cache: Map<String, ExerciseGuide>? = null

    /** Null for an exercise without a guide: the caller then shows nothing. */
    fun of(assets: AssetManager, slug: String): ExerciseGuide? {
        val all = cache ?: parse(assets.open("$DIR/guide.json").use { it.readBytes().decodeToString() }).also { cache = it }
        return all[slug]
    }
}

/** The first tile of the exercise page (D175): the animation, and under it how to do the exercise. */
@Composable
fun ExerciseGuideTile(guide: ExerciseGuide, clip: @Composable () -> Unit) {
    Tile(spacing = 12.dp) {
        clip()
        listOf("Set-up" to guide.setup, "Movement" to guide.move, "Watch" to guide.watch).forEach { (label, text) ->
            Column {
                TileLabel(label)
                Text(text, style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}

/**
 * The looping animation of one exercise. It plays while the page is in front, without sound and without audio focus, so
 * music goes on. A tap pauses or resumes. With "Remove animations" on it waits on its first frame (UX 4.6). When the
 * phone cannot play the clip, nothing is drawn and the text stays.
 */
@Composable
fun ExerciseClip(slug: String, name: String, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    var playing by rememberSaveable(slug) { mutableStateOf(!animationsRemoved(context)) }
    var failed by remember(slug) { mutableStateOf(false) }
    if (failed) return
    val player = remember(slug) { ClipPlayer(context.assets, ExerciseGuides.clip(slug)) { failed = true } }
    DisposableEffect(player) { onDispose { player.release() } }
    LifecycleResumeEffect(player, playing) {
        player.update(front = true, playing = playing)
        onPauseOrDispose { player.update(front = false, playing = playing) }
    }
    ClipPanel(name, playing, onToggle = { playing = !playing }, modifier) {
        AndroidView(
            factory = {
                TextureView(it).apply {
                    isOpaque = false
                    importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO // the panel describes the clip
                }
            },
            modifier = Modifier.fillMaxSize(),
            update = { it.surfaceTextureListener = player },
        )
    }
}

/** The 4:3 panel around the picture, in the clip's own background colour, with a play badge while it is paused. */
@Composable
fun ClipPanel(name: String, playing: Boolean, onToggle: () -> Unit, modifier: Modifier = Modifier, picture: @Composable () -> Unit) {
    Box(
        modifier.fillMaxWidth().aspectRatio(4f / 3f).clip(RoundedCornerShape(16.dp)).background(Fit.Raised)
            .clickable(onClickLabel = if (playing) "Pause" else "Play", onClick = onToggle)
            .semantics {
                contentDescription = "Animation of $name"
                stateDescription = if (playing) "Playing" else "Paused"
            },
    ) {
        picture()
        if (!playing) {
            Box(Modifier.align(Alignment.BottomEnd).padding(10.dp).size(36.dp).clip(CircleShape).background(Fit.Accent), Alignment.Center) {
                Icon(Icons.Rounded.PlayArrow, contentDescription = null, tint = Fit.OnAccent)
            }
        }
    }
}

/** Android's "Remove animations" (UX 4.6). */
private fun animationsRemoved(context: Context): Boolean =
    Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f

/**
 * Plays one bundled clip in a loop on a [TextureView], only while the page is in front. A picture appears only once
 * playback has begun, so a clip that should wait is started too, and stops as soon as its first frame is on the screen.
 */
internal class ClipPlayer(
    private val assets: AssetManager,
    private val path: String,
    private val onFail: () -> Unit,
) : TextureView.SurfaceTextureListener {
    internal var player: MediaPlayer? = null
        private set
    private var surface: Surface? = null
    private var prepared = false
    private var frameShown = false
    private var front = false
    private var playing = false

    fun update(front: Boolean, playing: Boolean) {
        this.front = front
        this.playing = playing
        apply()
    }

    fun release() {
        prepared = false
        frameShown = false
        player?.release()
        player = null
        surface?.release()
        surface = null
    }

    override fun onSurfaceTextureAvailable(texture: SurfaceTexture, width: Int, height: Int) {
        release()
        val s = Surface(texture).also { surface = it }
        val p = MediaPlayer().also { player = it }
        p.setOnPreparedListener {
            prepared = true
            apply()
        }
        p.setOnErrorListener { _, _, _ ->
            fail()
            true
        }
        try {
            assets.openFd(path).use { p.setDataSource(it.fileDescriptor, it.startOffset, it.length) }
            p.setSurface(s)
            p.isLooping = true
            p.prepareAsync()
        } catch (_: IOException) {
            fail()
        }
    }

    override fun onSurfaceTextureSizeChanged(texture: SurfaceTexture, width: Int, height: Int) = Unit

    override fun onSurfaceTextureUpdated(texture: SurfaceTexture) {
        if (frameShown) return
        frameShown = true
        apply()
    }

    override fun onSurfaceTextureDestroyed(texture: SurfaceTexture): Boolean {
        release()
        return true
    }

    private fun apply() {
        val p = player ?: return
        if (!prepared) return
        val run = front && (playing || !frameShown)
        if (run && !p.isPlaying) p.start() else if (!run && p.isPlaying) p.pause()
    }

    private fun fail() {
        release()
        onFail()
    }
}
