package dev.fitnessapp.app.ui.friends

import android.app.Application
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isEnabled
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.printToString
import androidx.test.core.app.ApplicationProvider
import com.russhwolf.settings.SettingsInitializer
import dev.fitnessapp.app.AppContainer
import dev.fitnessapp.app.platform.AppClock
import dev.fitnessapp.app.ui.theme.Fit
import dev.fitnessapp.app.ui.theme.FitnessTheme
import dev.fitnessapp.data.together.CodeUseRow
import dev.fitnessapp.data.together.FriendCodeRow
import dev.fitnessapp.data.together.FriendRow
import dev.fitnessapp.data.together.FriendsRemote
import dev.fitnessapp.data.together.FriendsRepository
import dev.fitnessapp.data.together.TogetherException
import dev.fitnessapp.data.together.TogetherFailure
import io.kotest.matchers.shouldBe
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.runBlocking
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.ExternalResource
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** "Add a friend" as somebody uses it (UX 28.2, D170), on a real container with a made-up server and scanner. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w393dp-h852dp-hdpi", application = Application::class)
class AddFriendRouteTest {
    @get:Rule(order = 0)
    val closing = object : ExternalResource() {
        override fun after() {
            c.db.close()
            AppClock.nowMs = appClock
        }
    }

    @get:Rule(order = 1)
    val compose = createComposeRule()

    private lateinit var c: AppContainer
    private val appClock = AppClock.nowMs
    private val now = 1_798_650_000_000L
    private val server = Server()
    private var scan: ScanResult = ScanResult.Cancelled
    private var closed = false

    private inner class Server : FriendsRemote {
        var friends = listOf<FriendRow>()
        var open: FriendCodeRow? = null
        var use: () -> CodeUseRow = { CodeUseRow("wrong") }
        var failure: TogetherFailure? = null

        /** When set, the own code is on its way until this is completed. */
        var slow: CompletableDeferred<Unit>? = null
        val codesMade = mutableListOf<String>()
        val used = mutableListOf<Triple<String, String, String>>()

        private fun <T> answer(value: () -> T): T = failure?.let { throw TogetherException(it) } ?: value()

        override fun userId(): String? = c.writeContext.userId()
        override suspend fun friends(): List<FriendRow> = answer { friends }
        override suspend fun remove(friendId: String) = Unit
        override suspend fun openCode(): FriendCodeRow? {
            slow?.await()
            return answer { open }
        }
        override suspend fun makeCode(name: String): FriendCodeRow = answer {
            codesMade += name
            FriendCodeRow("K7QM2XR" + "DEFGH"[codesMade.lastIndex], name, now + 86_400_000L).also { open = it }
        }
        override suspend fun useCode(id: String, name: String, code: String): CodeUseRow {
            used += Triple(id, name, code)
            return answer { use() }
        }
    }

    @Before
    fun setUp() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        SettingsInitializer().create(app)
        c = AppContainer(app) { now }
        c.account.startLocal()
    }

    private fun open(name: String?) {
        if (name != null) runBlocking { c.profiles.setDisplayName(name) }
        val friends = FriendsRepository(c.db, server, c.telemetry, c.writeContext, c.syncScheduler)
        val scanner = object : CodeScanner {
            override fun prepare() = Unit
            override suspend fun scan(): ScanResult = scan
        }
        compose.setContent {
            FitnessTheme { Surface(Modifier.fillMaxSize(), color = Fit.Ground) { AddFriendRoute(c, { closed = true }, friends) { scanner } } }
        }
    }

    private fun shows(text: String) = compose.onAllNodesWithText(text, substring = true).fetchSemanticsNodes().isNotEmpty()

    private fun await(what: String, condition: () -> Boolean) = try {
        compose.waitUntil(10_000) { condition() }
    } catch (e: Throwable) {
        throw AssertionError("waited for $what; on screen:\n" + compose.onAllNodes(isRoot()).printToString(maxDepth = 40), e)
    }

    private fun awaitText(text: String) = await("\"$text\"") { shows(text) }

    private fun press(text: String) {
        val button = hasText(text) and hasClickAction() and isEnabled()
        await(button.description) { compose.onAllNodes(button).fetchSemanticsNodes().isNotEmpty() }
        compose.onNode(button).performSemanticsAction(SemanticsActions.OnClick)
    }

    private fun type(code: String) = code.forEach { press(it.toString()) }
    private fun boxes(spoken: String) = await(spoken) { compose.onAllNodesWithContentDescription(spoken).fetchSemanticsNodes().isNotEmpty() }
    private fun events(): List<String> = runBlocking { c.db.events().ofTypes(listOf("friend_added", "friend_code_refused")) }.map { it.event_type + it.payload }

    @Test
    fun `without a name it asks for one, and the name goes to the friend`() {
        open(null)
        awaitText("What should your friend see as your name?")
        press("Continue")
        awaitText("Enter a name.")
        compose.onNodeWithText("Your name").performTextInput(" Robin ")
        press("Continue")
        awaitText("K7QM 2XRD")
        awaitText("Your friend sees you as Robin.")
        server.codesMade shouldBe listOf("Robin")
        runBlocking { c.profiles.get()!!.display_name } shouldBe "Robin"
        // The name is nowhere in the events.
        runBlocking { c.db.events().ofTypes(listOf("settings_changed", "friend_added")) }.none { "Robin" in it.payload } shouldBe true
    }

    @Test
    fun `another name makes another code`() {
        open("Robin")
        awaitText("K7QM 2XRD")
        press("Change")
        awaitText("What should your friend see as your name?")
        press("Continue") // unchanged: the same code
        awaitText("K7QM 2XRD")
        server.codesMade shouldBe listOf("Robin")
        press("Change")
        awaitText("What should your friend see as your name?")
        compose.onNodeWithText("Your name").performTextInput("S")
        press("Continue")
        awaitText("K7QM 2XRE")
        server.codesMade.size shouldBe 2
    }

    @Test
    fun `the page notices that the code was used`() {
        server.friends = listOf(FriendRow("33333333-3333-4333-8333-333333333333", "Tim", 1))
        open("Robin")
        awaitText("K7QM 2XRD")
        server.open = null
        server.friends += FriendRow(SANNE, "Sanne", 2)
        awaitText("Sanne is now your friend")
        events() shouldBe listOf("""friend_added{"via":"shown"}""")
        press("Done")
        closed shouldBe true
    }

    @Test
    fun `a used code without a new friend makes place for a new one`() {
        open("Robin")
        awaitText("K7QM 2XRD")
        server.open = null
        awaitText("K7QM 2XRE")
    }

    @Test
    fun `typing sends the code at the eighth character and starts over after a wrong one`() {
        open("Robin")
        awaitText("Type a code")
        press("Type a code")
        type("M3VT")
        compose.onNodeWithContentDescription("Delete").performSemanticsAction(SemanticsActions.OnClick)
        boxes("Friend code, 3 of 8: M 3 V")
        type("T8HNE")
        awaitText(FriendTexts.WRONG)
        server.used.map { it.third } shouldBe listOf("M3VT8HNE")
        type("K")
        boxes("Friend code, 1 of 8: K")
        shows(FriendTexts.WRONG) shouldBe false
        server.use = { CodeUseRow("friend", SANNE) }
        server.friends = listOf(FriendRow(SANNE, "Sanne", 2))
        type("7QM2XRD")
        awaitText("Sanne is now your friend")
        server.used.map { it.second to it.third } shouldBe listOf("Robin" to "M3VT8HNE", "Robin" to "K7QM2XRD")
        (server.used[0].first != server.used[1].first) shouldBe true
        events() shouldBe listOf("""friend_code_refused{"reason":"wrong","via":"typed"}""", """friend_added{"via":"typed"}""")
    }

    @Test
    fun `trying again after a lost connection sends the same attempt`() {
        open("Robin")
        awaitText("Type a code")
        press("Type a code")
        server.failure = TogetherFailure.Offline
        type("K7QM2XRD")
        awaitText("No connection.")
        server.failure = null
        server.use = { CodeUseRow("friend", SANNE) }
        server.friends = listOf(FriendRow(SANNE, "Sanne", 2))
        press("Try again")
        awaitText("Sanne is now your friend")
        server.used.size shouldBe 2
        server.used.map { it.first }.toSet().size shouldBe 1
    }

    @Test
    fun `scanning takes a friend's code and nothing else`() {
        open("Robin")
        awaitText("Scan a code")
        press("Scan a code") // closed again
        scan = ScanResult.NotReady
        press("Scan a code")
        awaitText(FriendTexts.NO_SCANNER)
        scan = ScanResult.Read("https://example.org/M3VT8HNE")
        press("Scan a code")
        awaitText(FriendTexts.NOT_OURS)
        server.used shouldBe emptyList()
        server.use = { CodeUseRow("friend", SANNE) }
        server.friends = listOf(FriendRow(SANNE, "Sanne", 2))
        scan = ScanResult.Read("FITNESSAPP:M3VT8HNE")
        press("Scan a code")
        awaitText("Sanne is now your friend")
        events() shouldBe listOf("""friend_added{"via":"scan"}""")
    }

    @Test
    fun `a scanner that is not ready does not stop the own code`() {
        val coming = CompletableDeferred<Unit>().also { server.slow = it }
        open("Robin")
        awaitText("Getting your code")
        scan = ScanResult.NotReady
        press("Scan a code")
        awaitText(FriendTexts.NO_SCANNER)
        shows("Getting your code") shouldBe true
        coming.complete(Unit)
        awaitText("K7QM 2XRD")
    }

    @Test
    fun `without a connection it says so and gets the code later`() {
        server.failure = TogetherFailure.Offline
        open("Robin")
        awaitText("No connection.")
        server.failure = null
        press("Try again")
        awaitText("K7QM 2XRD")
        shows("No connection.") shouldBe false
        // A code that is on the screen stays there without a connection.
        server.failure = TogetherFailure.Offline
        compose.mainClock.advanceTimeBy(10_000)
        shows("K7QM 2XRD") shouldBe true
        shows("No connection.") shouldBe false
    }

    private companion object {
        const val SANNE = "22222222-2222-4222-8222-222222222222"
    }
}
