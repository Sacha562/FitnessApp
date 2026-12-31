package dev.fitnessapp.app.push

import android.Manifest
import android.app.Application
import android.app.Notification
import android.app.NotificationManager
import android.content.pm.PackageManager
import android.os.Looper
import android.service.notification.StatusBarNotification
import androidx.test.core.app.ApplicationProvider
import dev.fitnessapp.app.notify.Channels
import dev.fitnessapp.app.together.LiveFriend
import dev.fitnessapp.app.together.OwnNow
import dev.fitnessapp.app.together.TogetherPhone
import dev.fitnessapp.app.together.TogetherPhone.Companion.SANNE
import dev.fitnessapp.app.together.VisitStart
import dev.fitnessapp.app.ui.AppViewModel
import dev.fitnessapp.app.ui.live.ExerciseItem
import dev.fitnessapp.data.together.ChangeKind
import dev.fitnessapp.data.together.FakeVisitServer
import dev.fitnessapp.data.together.FriendRow
import dev.fitnessapp.data.together.GymChange
import dev.fitnessapp.data.together.GymState
import dev.fitnessapp.data.together.Progress
import dev.fitnessapp.data.together.StepKind
import dev.fitnessapp.data.together.TogetherException
import dev.fitnessapp.data.together.TogetherFailure
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldContain
import io.kotest.matchers.collections.shouldNotContain
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.shouldBe
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** Push messages (D173): which phones get them, when the friend's phone is told, and what one turns into. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class PushTest {
    @get:Rule
    val phone = TogetherPhone()
    private val c get() = phone.c
    private val push get() = c.push
    private val google get() = phone.google
    private val pushes get() = phone.pushes
    private val app: Application = ApplicationProvider.getApplicationContext()

    @Before
    fun allow() = shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)

    private fun shown(): List<StatusBarNotification> = app.getSystemService(NotificationManager::class.java).activeNotifications.toList()

    /** Title and text of the notifications there are. */
    private fun notes(): List<Pair<String, String>> = shown().map { it.notification.extras.run { getString(Notification.EXTRA_TITLE)!! to getCharSequence(Notification.EXTRA_TEXT).toString() } }

    private fun route(n: StatusBarNotification): String? = shadowOf(n.notification.contentIntent).savedIntent.getStringExtra("route")

    /** The user takes it away without a look. */
    private fun swipe() = shown().forEach { app.getSystemService(NotificationManager::class.java).cancel(it.tag, it.id) }

    private suspend fun posted(): Int = c.db.events().ofTypes(listOf("notification_posted")).size

    private suspend fun until(what: String, condition: suspend () -> Boolean) = try {
        withTimeout(10_000) { while (!condition()) delay(20) }
    } catch (e: Exception) {
        throw AssertionError("waited for: $what", e)
    }

    /** A message about [visit], as Google delivers it. */
    private suspend fun message(visit: String, kind: String = "visit") = push.received(kind, visit)

    private suspend fun alone() {
        c.db.friends().delete(SANNE)
        phone.people.rows = emptyList()
    }

    // ---- Where messages go ----

    @Test
    fun `a phone gets messages while somebody could have news for its user`(): Unit = runBlocking {
        alone()
        push.settle()
        google.calls.shouldBeEmpty()
        pushes.calls.shouldBeEmpty()

        // Somebody can use this code for a day, also while the app is closed.
        push.codeMade(phone.now + 24 * HOUR)
        until("the phone is registered") { pushes.phones.toList() == listOf("phone-1") }
        phone.now += 23 * HOUR
        push.settle()
        pushes.phones shouldBe listOf("phone-1")

        // Nobody did.
        phone.now += 2 * HOUR
        push.settle()
        pushes.phones.shouldBeEmpty()
        google.calls.last() shouldBe "unregister"
        c.settings.pushPhone.shouldBeNull()
        val calls = google.calls.size to pushes.calls.size
        push.settle()
        (google.calls.size to pushes.calls.size) shouldBe calls

        // Somebody has, just before that, and this phone did not hear of it.
        phone.people.rows = listOf(FriendRow(SANNE, "Sanne", phone.now))
        push.settle()
        pushes.phones shouldBe listOf("phone-1")
        // Who has friends on the phone need not be looked up.
        val reads = phone.people.reads
        push.settle()
        phone.people.reads shouldBe reads
    }

    @Test
    fun `the server hears of a phone when something is new, and once a week`(): Unit = runBlocking {
        fun saved() = pushes.calls.count { it == "register" }
        push.settle()
        push.settle()
        saved() shouldBe 1
        phone.now += 7 * 24 * HOUR - 1
        push.settle()
        saved() shouldBe 1
        phone.now += 1
        push.settle()
        saved() shouldBe 2
        // Google calls the phone something else.
        google.phone = "phone-2"
        push.settle()
        saved() shouldBe 3
        c.settings.pushPhone!!.id shouldBe "phone-2"
        // It was for another account before.
        c.settings.pushPhone = c.settings.pushPhone!!.copy(userId = SANNE)
        push.settle()
        saved() shouldBe 4
        c.settings.pushPhone!!.userId shouldBe c.writeContext.userId()
    }

    @Test
    fun `what did not work is done the next time`(): Unit = runBlocking {
        google.fails = true
        push.settle()
        pushes.calls.shouldBeEmpty()
        google.fails = false
        pushes.failure = TogetherFailure.Offline
        push.settle()
        c.settings.pushPhone.shouldBeNull()
        pushes.failure = null
        push.settle()
        pushes.phones shouldBe listOf("phone-1")

        // Whether there is still a friend cannot be found out: then it stays.
        alone()
        phone.people.failure = TogetherFailure.Offline
        push.settle()
        pushes.phones shouldBe listOf("phone-1")
        phone.people.failure = null
        pushes.failure = TogetherFailure.Offline
        push.settle()
        c.settings.pushPhone!!.id shouldBe "phone-1"
        pushes.failure = null
        push.settle()
        pushes.phones.shouldBeEmpty()
    }

    @Test
    fun `nothing is asked without a sign-in or without Google`(): Unit = runBlocking {
        phone.signedIn = false
        push.settle()
        push.registered("phone-1") // an answer that comes after the sign-out
        google.available = false
        phone.signedIn = true
        push.settle()
        google.calls.shouldBeEmpty()
        pushes.calls.shouldBeEmpty()
    }

    @Test
    fun `an account that signs in is looked at once`(): Unit = runBlocking {
        push.settleOnce()
        push.settleOnce()
        google.calls shouldBe listOf("register")
        push.leave()
        push.settleOnce()
        google.calls shouldBe listOf("register", "unregister", "register")
    }

    @Test
    fun `the account leaves the phone and takes its messages along`(): Unit = runBlocking {
        // Nothing to take back: no server is asked.
        push.leave()
        google.calls.shouldBeEmpty()
        pushes.calls.shouldBeEmpty()

        push.settle()
        val visit = phone.friendInvites()
        message(visit)
        notes().size shouldBe 1
        push.leave()
        notes().shouldBeEmpty()
        pushes.phones.shouldBeEmpty()
        google.calls.last() shouldBe "unregister"
        c.settings.pushPhone.shouldBeNull()

        // A sign-out does not wait for a server that does not answer.
        push.settle()
        pushes.hangs = true
        withTimeout(2 * c.platformConfig.togetherSignOutWaitMs) { push.leave() }
        c.settings.pushPhone.shouldBeNull()
    }

    @Test
    fun `signing out takes the phone back`(): Unit = runBlocking {
        c.profiles.completeOnboarding()
        c.account.remember(c.account.userId()!!, null, c.serverUrl)
        push.settle()
        pushes.phones shouldBe listOf("phone-1")
        AppViewModel(c).signOut()
        until("the phone is taken back") {
            shadowOf(Looper.getMainLooper()).idle()
            google.calls.last() == "unregister"
        }
        pushes.phones.shouldBeEmpty()
        c.account.signedOut() shouldBe true
    }

    @Test
    fun `an erase takes the phone back and leaves no news behind`(): Unit = runBlocking {
        push.settle()
        message(phone.friendInvites())
        notes().size shouldBe 1
        c.localWiper.wipe()
        pushes.phones.shouldBeEmpty()
        google.calls.last() shouldBe "unregister"
        notes().shouldBeEmpty()
        c.settings.pushPhone.shouldBeNull()
        c.visits.all().shouldBeEmpty()
    }

    // ---- News for the friend ----

    @Test
    fun `the friend's phone hears of a step once the server has what it needs`(): Unit = runBlocking {
        val told = pushes.told
        val mine = phone.invite(phone.time("2026-12-03T18:00"))
        told.shouldBeEmpty()
        c.visitSync.refresh()
        until("the invite is told") { told.toList() == listOf(mine) }
        // Once, and not about what the friend does.
        phone.friend(StepKind.PROPOSE, mine, terms = 2, time = phone.time("2026-12-03T19:00"))
        c.visitSync.refresh()
        c.visitSync.poll()

        // The answer got lost on its way, but the server has the step.
        phone.mine.answersLost = true
        shouldThrow<TogetherException> { phone.step(StepKind.ACCEPT, mine, terms = 2) }
        shouldThrow<TogetherException> { c.visitSync.refresh() }
        delay(100)
        told.size shouldBe 1
        phone.mine.answersLost = false
        // What the plan needs of the user does not arrive: the friend's phone could not say what they will do.
        phone.mine.fails["input"] = TogetherFailure.Offline
        shouldThrow<TogetherException> { c.visitSync.refresh() }
        delay(100)
        told.size shouldBe 1
        phone.mine.fails.clear()
        val before = phone.mine.calls.size
        var then = emptyList<String>()
        pushes.onTell = { then = phone.mine.calls.drop(before) }
        c.visitSync.refresh()
        until("the yes is told") { told.toList() == listOf(mine, mine) }
        then shouldContain "input"

        // A step that the server refused is no news.
        val yours = phone.friendInvites("2026-12-05T10:00")
        shouldThrow<TogetherException> { phone.step(StepKind.ACCEPT, yours, terms = 7) }
        c.visitSync.refresh()
        phone.step(StepKind.CLOSE, yours)
        c.visitSync.refresh()
        until("the no is told") { told.toList() == listOf(mine, mine, yours) }
    }

    @Test
    fun `a message that cannot be sent holds nothing up`(): Unit = runBlocking {
        pushes.failure = TogetherFailure.Other("http_503")
        val visit = phone.invite(phone.time("2026-12-03T18:00"))
        c.visitSync.refresh()
        until("it was tried") { "tell" in pushes.calls }
        pushes.failure = null
        c.visitSync.refresh()
        delay(100)
        pushes.calls.count { it == "tell" } shouldBe 1
        phone.visit(visit).own.told.shouldBeNull()
    }

    // ---- News for the user ----

    @Test
    fun `a friend's news shows once and opens the visit`(): Unit = runBlocking {
        val visit = phone.friendInvites()
        message(visit)
        notes() shouldBe listOf("Sanne wants to train together" to "Thursday at 18:00 for 75 min")
        shown().single().let {
            it.tag shouldBe visit
            it.notification.channelId shouldBe Channels.FRIENDS
            it.notification.timeoutAfter shouldBe phone.ms("2026-12-03T18:30") - phone.now
            route(it) shouldBe "fitapp://visit/$visit"
        }
        c.db.events().ofTypes(listOf("notification_posted")).single().payload.let {
            it.contains("N-INVITE") shouldBe true
            it.contains(visit) shouldBe false
        }

        // Google may deliver a message twice, and the user may have put the notification away.
        message(visit)
        posted() shouldBe 1
        swipe()
        message(visit)
        notes().shouldBeEmpty()

        // The next step is news again, in place of the first.
        phone.friend(StepKind.CLOSE, visit)
        message(visit)
        notes() shouldBe listOf("Sanne can't make it" to "Thursday at 18:00")
        posted() shouldBe 2
        // The user takes the day for something else: they have seen it.
        phone.now = phone.ms("2026-12-03T18:01")
        push.look()
        notes().shouldBeEmpty()
    }

    @Test
    fun `a yes names the session that the user will do`(): Unit = runBlocking {
        val visit = phone.invite(phone.time("2026-12-03T18:00"))
        c.visitSync.refresh()
        phone.friend(StepKind.ACCEPT, visit, terms = 1)
        phone.friendSendsTheSame(visit)
        message(visit)
        notes() shouldBe listOf("Sanne said yes" to "Thursday at 18:00 for 75 min · Upper body")
    }

    @Test
    fun `an answer takes the notification away, and so does a friend who takes it back`(): Unit = runBlocking {
        val visit = phone.friendInvites()
        message(visit)
        phone.step(StepKind.ACCEPT, visit, terms = 1)
        push.look()
        notes().shouldBeEmpty()

        phone.friend(StepKind.PROPOSE, visit, terms = 2, time = phone.time("2026-12-04T18:00"))
        message(visit)
        notes().single().first shouldBe "Sanne suggests Friday"
        phone.friend(StepKind.KEEP, visit, terms = 2)
        message(visit)
        notes().shouldBeEmpty()

        phone.friend(StepKind.PROPOSE, visit, terms = 3, time = phone.time("2026-12-05T18:00"))
        message(visit)
        notes().size shouldBe 1
        // The friend ends the friendship: the visit is gone.
        phone.server.part(c.writeContext.userId()!!, SANNE)
        push.look()
        notes().shouldBeEmpty()
    }

    @Test
    fun `the visit on the screen needs no notification`(): Unit = runBlocking {
        val visit = phone.friendInvites()
        message(visit)
        val page = launch(start = CoroutineStart.UNDISPATCHED) { push.reading(visit) }
        until("the page has taken it away") { notes().isEmpty() }
        phone.friend(StepKind.PROPOSE, visit, terms = 2, time = phone.time("2026-12-04T18:00"))
        val other = phone.friendInvites("2026-12-05T10:00")
        message(visit)
        // The other one shows as always.
        shown().map { it.tag } shouldBe listOf(other)
        until("the page knows the step") { phone.visit(visit).let { it.own.told == it.last!!.id } }
        page.cancel()
        page.join()

        swipe()
        message(visit)
        notes().shouldBeEmpty()
        phone.friend(StepKind.CLOSE, visit)
        message(visit)
        shown().map { it.tag } shouldBe listOf(visit)
    }

    @Test
    fun `what a page has shown is no news afterwards`(): Unit = runBlocking {
        val visit = phone.friendInvites()
        c.visitSync.refresh()
        val page = launch(start = CoroutineStart.UNDISPATCHED) { push.reading(visit) }
        until("the page has told it") { phone.visit(visit).own.told != null }
        page.cancel()
        page.join()
        message(visit)
        notes().shouldBeEmpty()
        posted() shouldBe 0
    }

    @Test
    fun `without a connection the news comes later`(): Unit = runBlocking {
        val visit = phone.friendInvites()
        phone.mine.failure = TogetherFailure.Offline
        message(visit)
        notes().shouldBeEmpty()
        phone.later shouldBe 1
        push.look() shouldBe false
        phone.mine.failure = null
        push.look() shouldBe true
        notes().size shouldBe 1
        phone.later shouldBe 1

        // A server that refuses will do so the next time as well.
        phone.mine.failure = TogetherFailure.OldServer
        message(visit)
        phone.later shouldBe 1
    }

    @Test
    fun `a phone without messages hears of it by a look of its own`(): Unit = runBlocking {
        phone.friendInvites()
        push.lookUnasked()
        notes().size shouldBe 1

        // Somebody without friends has nothing to look for.
        alone()
        val calls = phone.mine.calls.size
        push.lookUnasked()
        phone.mine.calls.size shouldBe calls
    }

    @Test
    fun `news that could not be shown is still news`(): Unit = runBlocking {
        shadowOf(app).denyPermissions(Manifest.permission.POST_NOTIFICATIONS)
        val visit = phone.friendInvites()
        message(visit)
        notes().shouldBeEmpty()
        posted() shouldBe 0
        phone.visit(visit).own.told.shouldBeNull()
        shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        push.look()
        notes().size shouldBe 1
    }

    @Test
    fun `a message for an account that has left shows nothing`(): Unit = runBlocking {
        val visit = phone.friendInvites()
        phone.signedIn = false
        val calls = phone.mine.calls.size
        message(visit)
        message(visit, "gym")
        push.look()
        phone.mine.calls.size shouldBe calls
        notes().shouldBeEmpty()
        phone.later shouldBe 0
    }

    @Test
    fun `a message that says nothing makes the app look`(): Unit = runBlocking {
        phone.friendInvites()
        push.received(null, null)
        notes().size shouldBe 1
    }

    // ---- In the gym ----

    /** Both train by the same plan. Gives the visit, the session and the exercises that are still to come. */
    private suspend fun training(): Triple<String, String, List<String>> {
        val visit = phone.agreed(phone.time("2026-12-01T12:00"))
        phone.now = phone.ms("2026-12-01T12:00")
        val session = VisitStart.session(c, phone.visit(visit))
        // The first progress of either of the two starts the visit.
        phone.sanne.sendProgress(visit, Progress(GymState.SET, "bench_press_barbell", 1, 3))
        val rows = c.sessionRepository.exercises(session).sortedBy { it.position }
        return Triple(visit, session, rows.map { c.catalog.byId(it.exercise_id)!!.slug })
    }

    private suspend fun skips(visit: String, vararg slugs: String) =
        phone.sanne.sendChanges(visit, slugs.map { GymChange(FakeVisitServer.uuid(), ChangeKind.SKIP, it) })

    @Test
    fun `what the friend changes is a notification while the live session is not on the screen`(): Unit = runBlocking {
        val (visit, session, slugs) = training()
        skips(visit, slugs[1])
        // The app was closed: there is no live screen at all.
        message(visit, "gym")
        notes().single().let { (title, text) ->
            title shouldBe "Sanne skips an exercise"
            text.endsWith("Skip it too?") shouldBe true
        }
        shown().single().let {
            it.id shouldBe Channels.ID_GYM
            it.notification.timeoutAfter shouldBe 10 * 60_000L
            route(it) shouldBe "fitapp://session/current"
        }
        // The same question is not asked twice, also after it was put away.
        swipe()
        message(visit, "gym")
        notes().shouldBeEmpty()
        posted() shouldBe 1

        // With a live session behind a screen that is off.
        LiveFriend(c, session).use { friend ->
            push.live = friend
            val items = c.sessionRepository.exercises(session).map { ExerciseItem(it, c.catalog.byId(it.exercise_id)!!, emptyList()) }
            friend.mine(OwnNow.of(c.catalog, c.sessionRepository.session(session), items.map { it.se }, items, items.first(), warmup = false, rest = null))
            skips(visit, slugs[2])
            message(visit, "gym")
            notes().single().first shouldBe "Sanne skips 2 exercises"

            // The screen goes on: the question shows there.
            val screen = launch { friend.watch() }
            until("the screen has taken it away") { notes().isEmpty() }
            skips(visit, slugs[0])
            message(visit, "gym")
            notes().shouldBeEmpty()
            screen.cancel()
            screen.join()
        }
        push.live.shouldBeNull()
    }

    @Test
    fun `an answered question takes its notification along`(): Unit = runBlocking {
        val (visit, session, slugs) = training()
        skips(visit, slugs[1])
        message(visit, "gym")
        notes().size shouldBe 1
        // The user skips it as well, without a look at the notification.
        c.sessionRepository.skip(c.sessionRepository.exercises(session).single { c.catalog.byId(it.exercise_id)!!.slug == slugs[1] }.id)
        message(visit, "gym")
        notes().shouldBeEmpty()
    }

    @Test
    fun `a change in the gym matters only to somebody who trains there now`(): Unit = runBlocking {
        val (visit, session, slugs) = training()
        skips(visit, slugs[1])
        message(FakeVisitServer.uuid(), "gym") // of a visit this phone does not have
        push.received("gym", null)
        notes().shouldBeEmpty()
        c.sessionRepository.finish(session, "user")
        message(visit, "gym")
        notes().shouldBeEmpty()
        posted() shouldBe 0
    }

    // ---- The library ----

    @Test
    fun `Google's library does nothing by itself`() {
        val info = app.packageManager.getPackageInfo(app.packageName, PackageManager.GET_PROVIDERS or PackageManager.GET_SERVICES or PackageManager.GET_META_DATA)
        info.providers!!.map { it.name } shouldNotContain "com.google.firebase.provider.FirebaseInitProvider"
        info.services!!.single { it.name == PushService::class.java.name }.exported shouldBe false
        info.applicationInfo!!.metaData.run {
            getBoolean("firebase_messaging_auto_init_enabled", true) shouldBe false
            getBoolean("firebase_messaging_installation_id_enabled") shouldBe true
        }
    }

    private companion object {
        const val HOUR = 3_600_000L
    }
}
