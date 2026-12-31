package dev.fitnessapp.app.ui.friends

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel
import com.google.zxing.qrcode.encoder.Encoder
import dev.fitnessapp.app.ui.theme.Fit
import kotlin.math.floor

/** The dark squares of a QR code: [size] rows of [size]. */
class QrSquares private constructor(val size: Int, private val dark: BooleanArray) {
    fun dark(x: Int, y: Int): Boolean = dark[y * size + x]

    companion object {
        /** The empty border a scanner needs around the squares, in squares. */
        const val BORDER = 4

        fun of(text: String): QrSquares {
            val m = Encoder.encode(text, ErrorCorrectionLevel.M).matrix
            return QrSquares(m.width, BooleanArray(m.width * m.height) { m.get(it % m.width, it / m.width).toInt() == 1 })
        }
    }
}

/** The QR code of [text] on a white card, dark on light because not every scanner reads the reverse (UX 28.2). */
@Composable
fun QrCard(text: String, description: String, modifier: Modifier = Modifier) {
    val squares = remember(text) { QrSquares.of(text) }
    Canvas(
        modifier.widthIn(max = 280.dp).fillMaxWidth().aspectRatio(1f).clip(RoundedCornerShape(28.dp)).background(Color.White)
            .semantics {
                contentDescription = description
                role = Role.Image
            },
    ) {
        // Whole pixels, so that no hairline shows between two squares.
        val unit = floor(size.width / (squares.size + 2 * QrSquares.BORDER))
        val start = floor((size.width - unit * squares.size) / 2)
        for (y in 0 until squares.size) for (x in 0 until squares.size) {
            if (squares.dark(x, y)) drawRect(Fit.Ground, Offset(start + x * unit, start + y * unit), Size(unit, unit))
        }
    }
}
