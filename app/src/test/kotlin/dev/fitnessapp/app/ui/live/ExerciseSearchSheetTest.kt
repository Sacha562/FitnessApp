package dev.fitnessapp.app.ui.live

import android.view.WindowInsets
import androidx.activity.ComponentActivity
import androidx.activity.ComponentDialog
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import com.github.takahirom.roborazzi.ExperimentalRoborazziApi
import com.github.takahirom.roborazzi.captureScreenRoboImage
import dev.fitnessapp.app.ui.theme.FitnessTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowDialog

/** The exercise search sheet with the keyboard open, and the back gesture (UX 16.6, D163). */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-xxhdpi")
class ExerciseSearchSheetTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val all = (1..40).map { ExerciseRow("ex_$it", "Exercise $it", "barbell") }
    private var open by mutableStateOf(true)
    private var query by mutableStateOf("")
    private var dismissals = 0

    private fun show() {
        compose.setContent {
            FitnessTheme {
                if (open) ExerciseSearchSheet(
                    "Add exercise", "Search", query, { query = it }, all.filter { query in it.name },
                    onDismiss = { dismissals++; open = false }, onPick = {},
                )
            }
        }
        compose.waitForIdle()
    }

    private val dialog get() = ShadowDialog.getLatestDialog() as ComponentDialog
    private fun px(dp: Int) = (dp * compose.density.density).toInt()

    /** The keyboard as the system reports it to the sheet's window: [KEYBOARD_DP] from the bottom edge. */
    private fun openKeyboard() {
        compose.runOnUiThread {
            val insets = WindowInsets.Builder()
                .setInsets(WindowInsets.Type.statusBars(), android.graphics.Insets.of(0, px(32), 0, 0))
                .setInsets(WindowInsets.Type.navigationBars(), android.graphics.Insets.of(0, 0, 0, px(24)))
                .setInsets(WindowInsets.Type.ime(), android.graphics.Insets.of(0, 0, 0, px(KEYBOARD_DP)))
                .setVisible(WindowInsets.Type.ime(), true)
                .build()
            dialog.window!!.decorView.dispatchApplyWindowInsets(insets)
        }
        compose.waitForIdle()
    }

    private fun back() {
        compose.runOnUiThread { dialog.onBackPressedDispatcher.onBackPressed() }
        compose.waitForIdle()
    }

    /** Rows fully between the sheet's top and the keyboard. */
    private fun visibleRows(): List<Int> {
        val edge = px(891 - KEYBOARD_DP)
        return (1..40).filter { n ->
            compose.onAllNodes(hasText("Exercise $n")).fetchSemanticsNodes()
                .any { it.positionInWindow.y + it.size.height <= edge && it.boundsInWindow.height > 0f }
        }
    }

    @OptIn(ExperimentalRoborazziApi::class)
    @Test
    fun resultsStayVisibleAboveTheKeyboard() {
        show()
        openKeyboard()
        captureScreenRoboImage("src/test/screenshots/exercise_search_keyboard.png")
        compose.onNode(hasSetTextAction()).assertIsDisplayed()
        val rows = visibleRows()
        assertTrue("rows above the keyboard: $rows", rows.size >= 5)
    }

    @Test
    fun theListScrollsToItsLastRowWhileTheKeyboardIsOpen() {
        show()
        openKeyboard()
        val field = compose.onNode(hasSetTextAction()).fetchSemanticsNode().positionInWindow.y
        val list = compose.onNode(hasScrollToIndexAction())
        list.performTouchInput { swipeUp(durationMillis = 200) }
        compose.waitForIdle()
        assertTrue("scrolled: ${visibleRows()}", 1 !in visibleRows())
        assertEquals("the field stays in place", field, compose.onNode(hasSetTextAction()).fetchSemanticsNode().positionInWindow.y, 1f)
        repeat(12) { list.performTouchInput { swipeUp(durationMillis = 200) }; compose.waitForIdle() }
        assertTrue("last row above the keyboard: ${visibleRows()}", 40 in visibleRows())
    }

    @Test
    fun theFieldStaysInPlaceWhenFewResultsMatch() {
        show()
        openKeyboard()
        val field = compose.onNode(hasSetTextAction()).fetchSemanticsNode().positionInWindow.y
        query = "Exercise 40"
        compose.waitForIdle()
        assertEquals(field, compose.onNode(hasSetTextAction()).fetchSemanticsNode().positionInWindow.y, 1f)
    }

    @Test
    fun oneBackClosesTheSheet() {
        show()
        // The user drags the sheet up to its full height, as when browsing the results.
        compose.onNodeWithText("Add exercise").performTouchInput { swipeUp(startY = centerY, endY = centerY - 1500f, durationMillis = 200) }
        compose.waitForIdle()
        back()
        assertEquals(1, dismissals)
    }

    private companion object {
        const val KEYBOARD_DP = 320
    }
}
