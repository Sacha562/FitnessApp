package dev.fitnessapp.app.together

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import dev.fitnessapp.app.AppContainer
import dev.fitnessapp.app.platform.AppClock
import io.kotest.matchers.shouldBe
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Friends and visits are read by Today, the planner and the calendar of every phone, also of one without an account (D152). That
 * must not need the server: the client is made by the first request. Nor does turning push messages on or off (D173).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class NoServerTest {
    @Test
    fun `reading friends and visits makes no server client`(): Unit = runBlocking {
        val appClock = AppClock.nowMs
        val c = AppContainer(ApplicationProvider.getApplicationContext())
        c.account.startLocal()
        try {
            c.friends.observe().first() shouldBe emptyList()
            c.visits.observe().first() shouldBe emptyList()
            c.visitSync.agreed() shouldBe emptyList()
            c.visitSync.request(0)
            c.push.settle()
            c.push.lookUnasked()
            c.push.received(null, null)
            c.push.leave()
            c.calendar.refresh("test")
            client(c).isInitialized() shouldBe false
        } finally {
            c.appScope.cancel()
            c.db.close()
            AppClock.nowMs = appClock
        }
    }

    private fun client(c: AppContainer): Lazy<*> =
        AppContainer::class.java.getDeclaredField("supabase\$delegate").apply { isAccessible = true }.get(c) as Lazy<*>
}
