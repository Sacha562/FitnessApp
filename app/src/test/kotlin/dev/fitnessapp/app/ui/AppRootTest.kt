package dev.fitnessapp.app.ui

import android.app.Application
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isEnabled
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.printToString
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import dev.fitnessapp.app.nav.Routes
import dev.fitnessapp.app.together.TogetherPhone
import dev.fitnessapp.app.ui.theme.FitnessTheme
import dev.fitnessapp.data.account.AccountMode
import dev.fitnessapp.data.repo.BuiltItem
import dev.fitnessapp.data.together.FakeVisitServer
import io.kotest.matchers.shouldBe
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Which page lies on top when a notification opens the app while a session is running (UX 3.4), on a real container. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w393dp-h852dp-hdpi", application = Application::class)
class AppRootTest {
    @get:Rule(order = 0)
    val phone = TogetherPhone()

    @get:Rule(order = 1)
    val compose = createComposeRule()
    private val c get() = phone.c
    private val route = MutableStateFlow<Routes.Target?>(null)
    private val session = hasContentDescription("Minimise") and hasClickAction()
    private val visit = hasText("Train together")

    private lateinit var running: String

    @Before
    fun setUp(): Unit = runBlocking {
        running = c.sessionRepository.startBuilt(c.params, listOf(BuiltItem(c.catalog.bySlug("leg_press_45")!!, 3)), listOf("legs"), 60, "default").first
    }

    private fun isShown(what: SemanticsMatcher) = compose.onAllNodes(what).fetchSemanticsNodes().isNotEmpty()

    private fun await(what: SemanticsMatcher) = try {
        compose.waitUntil(30_000) {
            compose.waitForIdle()
            // The route is taken when it has been handled.
            route.value == null && isShown(what)
        }
        compose.waitForIdle()
        isShown(what) shouldBe true
    } catch (e: Throwable) {
        throw AssertionError("waited for ${what.description}; on screen:\n" + compose.onAllNodes(isRoot()).printToString(maxDepth = 30), e)
    }

    private fun press(what: SemanticsMatcher) {
        val button = what and isEnabled()
        await(button)
        compose.onNode(button).performSemanticsAction(SemanticsActions.OnClick)
    }

    private fun open() = compose.setContent {
        val vm: AppViewModel = viewModel(factory = viewModelFactory { initializer { AppViewModel(c) } })
        FitnessTheme { MainNav(c, vm, route, overlay = false, mode = AccountMode.LOCAL, moved = false, signedOut = false) }
    }

    private fun news() = Routes.parse("fitapp://visit/${FakeVisitServer.uuid()}")
    private val back = hasContentDescription("Back") and hasClickAction()

    @Test
    fun `the news of a visit opens its page and not the session that was put aside`() {
        open()
        press(session)
        await(hasText("Today") and hasClickAction())
        isShown(session) shouldBe false

        route.value = news()
        await(visit)
        isShown(session) shouldBe false
    }

    @Test
    fun `after a restart the open session lies under the page of the news`() {
        route.value = news()
        open()
        await(visit)
        isShown(session) shouldBe false
        press(back)
        await(session)
    }

    @Test
    fun `an invite starts from the choices of today`() {
        runBlocking { c.sessionRepository.abandon(running) }
        open()
        press(hasText("Change") and hasClickAction())
        press(hasText("With a friend") and hasClickAction())
        await(visit)
        // The phone of this test has no account.
        await(hasText("Friends need an account", substring = true))
    }

    @Test
    fun `a page that lies below comes up and is not opened twice`() {
        open()
        await(session)
        route.value = news()
        await(visit)
        // The rest of the session is over, and its notification opens it.
        route.value = Routes.Target.CurrentSession
        press(session)
        await(visit)
        press(back)
        await(hasText("Today") and hasClickAction())
        isShown(session) shouldBe false
    }
}
