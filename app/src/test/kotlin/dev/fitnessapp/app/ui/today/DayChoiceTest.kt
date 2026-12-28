package dev.fitnessapp.app.ui.today

import android.app.Application
import androidx.compose.material3.Text
import androidx.compose.runtime.MutableState
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onChildren
import androidx.compose.ui.test.onFirst
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDate

/** The user's own choice on Today ends with its day (UX 9.5), also when Android closed the app in between. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class DayChoiceTest {
    @get:Rule
    val compose = createComposeRule()

    private val monday = LocalDate.of(2026, 12, 28)
    private var day = monday
    private lateinit var choice: MutableState<String?>

    private fun shows(text: String) = compose.onNode(isRoot()).onChildren().onFirst().assertTextEquals(text)

    @Test
    fun `a choice survives a restart on its day and is gone on the next`() {
        val screen = StateRestorationTester(compose)
        screen.setContent {
            choice = rememberForDay(day)
            Text(choice.value ?: "none")
        }
        shows("none")
        compose.runOnIdle { choice.value = "mix:PULL" }
        shows("mix:PULL")

        screen.emulateSavedInstanceStateRestore()
        shows("mix:PULL")

        day = monday.plusDays(1)
        screen.emulateSavedInstanceStateRestore()
        shows("none")
    }
}
