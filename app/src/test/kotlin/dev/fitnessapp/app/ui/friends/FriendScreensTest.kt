package dev.fitnessapp.app.ui.friends

import android.app.Application
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.Density
import com.github.takahirom.roborazzi.captureRoboImage
import com.google.zxing.BinaryBitmap
import com.google.zxing.RGBLuminanceSource
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeReader
import dev.fitnessapp.app.ui.theme.Fit
import dev.fitnessapp.app.ui.theme.FitnessTheme
import dev.fitnessapp.data.db.local.FriendEntity
import dev.fitnessapp.data.together.FriendCode
import dev.fitnessapp.data.together.OpenCode
import io.kotest.matchers.shouldBe
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The friends pages in every state (UX 28.2, D170), the fullest ones at large text. Made-up names and codes. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w393dp-h852dp-hdpi", application = Application::class)
class FriendScreensTest {
    @get:Rule
    val compose = createComposeRule()

    private fun shot(name: String, scale: Float = 1f, content: @Composable () -> Unit) {
        compose.mainClock.autoAdvance = false
        compose.setContent {
            val d = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(d.density, scale)) {
                FitnessTheme { Surface(Modifier.fillMaxSize(), color = Fit.Ground) { content() } }
            }
        }
        compose.mainClock.advanceTimeBy(600)
        compose.onRoot().captureRoboImage("src/test/screenshots/friends_$name.png")
    }

    // ------------------------------------------------------------------------------------------ the list

    private val sanne = FriendEntity("22222222-2222-4222-8222-222222222222", "Sanne", 0)
    private val tim = FriendEntity("33333333-3333-4333-8333-333333333333", "Tim van den Berg", 0)

    private fun list(name: String, ui: FriendsUi, access: FriendAccess = FriendAccess.OK, scale: Float = 1f, onRemove: (String) -> Unit = {}) =
        shot(name, scale) { FriendsScreen(ui, access, {}, {}, onRemove, {}, {}) }

    @Test fun friends() = list("list", FriendsUi(listOf(sanne, tim)))
    @Test fun friendsLarge() = list("list_large", FriendsUi(listOf(sanne, tim), "No connection. Check your internet and try again."), scale = 1.3f)
    private val visits = listOf(
        VisitLine("v1", "Sanne", "Thursday at 18:00", "With Sanne, 75 min"), VisitLine("v2", "Tim van den Berg", "Thursday 10 December at 19:45", "Tim van den Berg waits for your answer"),
    )
    @Test fun visits() = list("visits", FriendsUi(listOf(sanne, tim), visits = visits))
    @Test fun visitsLarge() = list("visits_large", FriendsUi(listOf(sanne, tim), visits = visits), scale = 1.3f)
    @Test fun noFriends() = list("empty", FriendsUi(emptyList()))
    @Test fun noAccount() = list("no_account", FriendsUi(emptyList()), FriendAccess.NO_ACCOUNT)
    @Test fun signedOut() = list("signed_out", FriendsUi(listOf(sanne)), FriendAccess.SIGNED_OUT)

    @Test
    fun removingAsksOnce() {
        val removed = mutableListOf<String>()
        compose.setContent { FitnessTheme { FriendsScreen(FriendsUi(listOf(sanne, tim)), FriendAccess.OK, {}, {}, { removed += it }, {}, {}) } }
        compose.onNodeWithContentDescription("More about Sanne").performClick()
        compose.onNodeWithText("Remove").performClick()
        compose.onNodeWithText("Remove Sanne?").assertIsDisplayed()
        compose.onNodeWithText("Cancel").performClick()
        removed shouldBe emptyList()
        compose.onNodeWithContentDescription("More about Sanne").performClick()
        compose.onNodeWithText("Remove").performClick()
        compose.onNodeWithText("Remove").performClick()
        removed shouldBe listOf(sanne.friend_id)
    }

    // ------------------------------------------------------------------------------------------ adding one

    private val code = AddFriendUi(AddStep.CODE, "Robin", OpenCode("K7QM2XRD", "Robin", 0))
    private val until = "It works once, until tomorrow 20:10."

    private fun add(name: String, ui: AddFriendUi, scale: Float = 1f) = shot("add_$name", scale) { AddFriendScreen(ui, until, AddFriendActions()) }

    @Test fun name() = add("name", AddFriendUi(AddStep.NAME))
    @Test fun nameMissing() = add("name_missing", AddFriendUi(AddStep.NAME, message = FriendTexts.NO_NAME))
    @Test fun codeLoading() = add("code_loading", AddFriendUi(AddStep.CODE, "Robin"))
    @Test fun codeOffline() = add("code_offline", AddFriendUi(AddStep.CODE, "Robin", message = "No connection. Check your internet and try again.", retry = true))
    @Test fun codeShown() = add("code", code)
    @Test fun codeLarge() = add("code_large", code, 1.3f)
    @Test fun codeLargest() = add("code_largest", code, 2f)
    @Test fun codeWithNoScanner() = add("code_no_scanner", code.copy(message = FriendTexts.NO_SCANNER))
    @Test fun typing() = add("type", code.copy(step = AddStep.TYPE, typed = "M3V"))
    @Test fun typingWrong() = add("type_wrong", code.copy(step = AddStep.TYPE, typed = "M3VT8HNE", message = FriendTexts.WRONG))
    @Test fun typingWrongLarge() = add("type_wrong_large", code.copy(step = AddStep.TYPE, typed = "M3VT8HNE", message = FriendTexts.WRONG), 1.3f)
    @Test fun typingLargest() = add("type_largest", code.copy(step = AddStep.TYPE, typed = "M3V"), 2f)
    @Test fun checking() = add("type_checking", code.copy(step = AddStep.TYPE, typed = "M3VT8HNE", busy = true))
    @Test fun added() = add("done", AddFriendUi(AddStep.DONE, "Robin", added = "Sanne"))

    /** What another phone reads from the picture on the screen. */
    @Test
    fun theDrawnQrCodeCanBeRead() {
        compose.setContent { FitnessTheme { AddFriendScreen(code, until, AddFriendActions()) } }
        val picture = compose.onNodeWithContentDescription("QR code of your friend code").captureToImage().asAndroidBitmap()
        val pixels = IntArray(picture.width * picture.height).also { picture.getPixels(it, 0, picture.width, 0, 0, picture.width, picture.height) }
        val read = QRCodeReader().decode(BinaryBitmap(HybridBinarizer(RGBLuminanceSource(picture.width, picture.height, pixels))))
        FriendCode.fromQr(read.text) shouldBe "K7QM2XRD"
    }
}
