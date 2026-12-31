package dev.fitnessapp.app.together

import android.Manifest
import android.app.Application
import android.provider.CalendarContract
import androidx.test.core.app.ApplicationProvider
import com.russhwolf.settings.SettingsInitializer
import dev.fitnessapp.algo.planning.together.TogetherJson
import dev.fitnessapp.algo.planning.weekplan.PlanItem
import dev.fitnessapp.app.AppContainer
import dev.fitnessapp.app.calendar.FakeCalendar
import dev.fitnessapp.app.calendar.FakeEvent
import dev.fitnessapp.app.planning.PlanningFacts
import dev.fitnessapp.app.planning.TrainingWindows
import dev.fitnessapp.app.planning.WeekPlans
import dev.fitnessapp.app.platform.AppClock
import dev.fitnessapp.app.push.FakeGoogle
import dev.fitnessapp.app.push.FakePushServer
import dev.fitnessapp.app.push.Push
import dev.fitnessapp.app.ui.equipment.BasicFitSetup
import dev.fitnessapp.data.db.local.FriendEntity
import dev.fitnessapp.data.repo.Setting
import dev.fitnessapp.data.together.CodeUseRow
import dev.fitnessapp.data.together.FakeVisitServer
import dev.fitnessapp.data.together.FriendCodeRow
import dev.fitnessapp.data.together.FriendRow
import dev.fitnessapp.data.together.FriendsRemote
import dev.fitnessapp.data.together.OwnPart
import dev.fitnessapp.data.together.StepKind
import dev.fitnessapp.data.together.TogetherException
import dev.fitnessapp.data.together.TogetherFailure
import dev.fitnessapp.data.together.Visit
import dev.fitnessapp.data.together.VisitStep
import dev.fitnessapp.data.together.VisitTime
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.junit.rules.ExternalResource
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime

/**
 * A phone for tests of visits with friends: a real container with a server and a calendar in memory, and a friend, Sanne, whose
 * phone the test plays by hand. It is Tuesday 1 December 2026, 10:00, until the test sets [now].
 */
class TogetherPhone : ExternalResource() {
    lateinit var c: AppContainer
        private set
    lateinit var calendar: FakeCalendar
        private set
    lateinit var mine: FakeVisitServer.Phone
        private set
    lateinit var sanne: FakeVisitServer.Phone
        private set

    /** Google and the server as far as push messages go, and how often the app put off a look until there is a connection. */
    val google = FakeGoogle()
    val pushes = FakePushServer()
    var later = 0
    var signedIn = true

    /** The user's friends as the server has them. */
    val people = People()
    var now = ms("2026-12-01T10:00")
    val server = FakeVisitServer { now }
    private val appClock = AppClock.nowMs

    override fun before() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        SettingsInitializer().create(app)
        shadowOf(app).grantPermissions(Manifest.permission.READ_CALENDAR, Manifest.permission.WRITE_CALENDAR)
        calendar = Robolectric.setupContentProvider(FakeCalendar::class.java, CalendarContract.AUTHORITY)
        c = AppContainer(app) { now }
        c.account.startLocal()
        val me = c.writeContext.userId()!!
        mine = server.phone(me)
        sanne = server.phone(SANNE)
        server.befriend(me, SANNE)
        c.visitsRemote = { mine }
        people.rows = listOf(FriendRow(SANNE, "Sanne", now))
        c.friendsRemote = { people }
        c.newPush = { Push(c, google, pushes, signedIn = { signedIn }, later = { later++ }) }
        google.registered = { c.push.registered(it) }
        runBlocking {
            c.db.friends().upsert(listOf(FriendEntity(SANNE, "Sanne", now)))
            BasicFitSetup.apply(c.equipment, ownBelt = true)
            c.goals.applyPreset(c.goalPresets, "balanced")
            c.bodyweight.logWeighIn(70.7)
            // Two training days keep the planner's search, and so the test, short.
            c.profiles.set(Setting.AVAILABILITY, TrainingWindows.json(mapOf("tue" to ("09:00" to "16:00"), "fri" to ("09:00" to "16:00"))))
            c.calendar.createTestCalendar()
        }
    }

    override fun after() {
        c.appScope.cancel()
        c.db.close()
        AppClock.nowMs = appClock
    }

    /** The user takes the calendar away. On a real phone that ends the app; here it goes on, so it has to look once more to know. */
    suspend fun noCalendar() {
        shadowOf(ApplicationProvider.getApplicationContext<Application>()).denyPermissions(Manifest.permission.READ_CALENDAR, Manifest.permission.WRITE_CALENDAR)
        c.calendar.refresh("test")
    }

    fun ms(local: String): Long = LocalDateTime.parse(local).atZone(PlanningFacts.ZONE).toInstant().toEpochMilli()

    fun instant(local: String): Instant = Instant.ofEpochMilli(ms(local))

    fun time(local: String, minutes: Int = 75) = VisitTime(local.substringBefore('T'), ms(local), minutes)

    suspend fun visit(id: String): Visit = c.visits.all().single { it.id == id }

    suspend fun day(date: String): List<PlanItem> = WeekPlans.thisWeek(c).plan.days.single { it.date == LocalDate.parse(date) }.items

    /** What the user does in the app. */
    suspend fun step(kind: StepKind, id: String, terms: Int? = null, time: VisitTime? = null, own: OwnPart? = null) =
        c.visitSync.step(VisitStep(FakeVisitServer.uuid(), id, kind, terms, time, SANNE.takeIf { kind == StepKind.INVITE }), own?.let { { _ -> it } })

    /** One more friend, Tim: Tim's phone. */
    suspend fun tim(): FakeVisitServer.Phone {
        server.befriend(c.writeContext.userId()!!, TIM)
        people.rows += FriendRow(TIM, "Tim", now)
        c.db.friends().upsert(listOf(FriendEntity(TIM, "Tim", now)))
        return server.phone(TIM)
    }

    suspend fun invite(time: VisitTime, own: OwnPart = OwnPart()): String = FakeVisitServer.uuid().also { step(StepKind.INVITE, it, time = time, own = own) }

    /** What Sanne does in theirs. */
    suspend fun friend(kind: StepKind, id: String, terms: Int? = null, time: VisitTime? = null, invites: String? = null) =
        sanne.step(VisitStep(FakeVisitServer.uuid(), id, kind, terms, time, invites))

    /** Sanne's phone sends for [terms] what this phone sent: two people with the same needs. */
    suspend fun friendSendsTheSame(id: String, terms: Int = 1) {
        val row = sanne.visits(0).single { it.id == id }.visit_inputs.single { it.terms == terms && it.user_id != SANNE }
        sanne.sendInput(id, terms, "test", TogetherJson.encode(TogetherJson.input(row.data).copy(stations = null)))
    }

    /** Sanne invites the user; this phone does not know of it yet. */
    suspend fun friendInvites(local: String = "2026-12-03T18:00"): String =
        FakeVisitServer.uuid().also { friend(StepKind.INVITE, it, time = time(local), invites = c.writeContext.userId()) }

    /** An agreed visit at [time] with a joint plan, and nothing left to write into the calendar. */
    suspend fun agreed(time: VisitTime, own: OwnPart = OwnPart()): String = invite(time, own).also { id ->
        c.visitSync.refresh()
        friend(StepKind.ACCEPT, id, terms = 1)
        friendSendsTheSame(id)
        c.visitSync.refresh()
        c.calendar.refresh("test")
    }

    inner class People : FriendsRemote {
        var rows = emptyList<FriendRow>()
        var failure: TogetherFailure? = null

        /** How often the list was read. */
        var reads = 0

        override fun userId(): String? = c.writeContext.userId()

        override suspend fun friends(): List<FriendRow> {
            reads++
            failure?.let { throw TogetherException(it) }
            return rows
        }

        override suspend fun remove(friendId: String) {
            failure?.let { throw TogetherException(it) }
            rows = rows.filter { it.friend_id != friendId }
            server.part(userId()!!, friendId)
        }

        override suspend fun openCode(): FriendCodeRow? = error("not in these tests")
        override suspend fun makeCode(name: String): FriendCodeRow = error("not in these tests")
        override suspend fun useCode(id: String, name: String, code: String): CodeUseRow = error("not in these tests")
    }

    /** The events whose text says that the user trains with Sanne. */
    fun visitEvents(): List<FakeEvent> = calendar.events().filter { it.description.orEmpty().startsWith("With Sanne") }

    companion object {
        const val SANNE = "00000000-0000-4000-8000-00000000000b"
        const val TIM = "00000000-0000-4000-8000-00000000000c"
    }
}

fun FakeEvent.isAt(v: VisitTime): Boolean = start == v.start && end == v.end
