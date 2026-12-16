package dev.fitnessapp.data.device

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import io.kotest.matchers.shouldBe
import io.kotest.matchers.shouldNotBe
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.Instant

/** DATA_MODEL 6.2 and D155: the device id, its rotation at the sign-out erase, and the LWW clock across it. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class DeviceIdentityTest {
    private lateinit var app: Context

    @Before
    fun setUp() {
        app = ApplicationProvider.getApplicationContext()
        app.getSharedPreferences("device_identity", Context.MODE_PRIVATE).edit().clear().commit()
    }

    @Test
    fun `the device id is stable until it is rotated`() {
        val device = DeviceIdentity(app)
        val id = device.deviceId()
        device.deviceId() shouldBe id
        DeviceIdentity(app).deviceId() shouldBe id
        device.formerIds() shouldBe emptyList()
    }

    @Test
    fun `rotation gives a new id and keeps the clock's high-water mark`() {
        val device = DeviceIdentity(app)
        val old = device.deviceId()
        // A clock that jumped ahead (a manual date change) left a high-water mark beyond the wall clock.
        val issued = device.nextClientTimestamp(Instant.ofEpochMilli(2_000_000_000_000L)).toEpochMilli()

        val new = device.rotate()

        new shouldNotBe old
        device.deviceId() shouldBe new
        DeviceIdentity(app).deviceId() shouldBe new
        device.lastIssuedMs() shouldBe issued
        // The new id's timestamps still follow everything the old id issued, so its writes win the LWW tuple.
        device.nextClientTimestamp(Instant.ofEpochMilli(1_800_000_000_000L)).toEpochMilli() shouldBe issued + 1
    }

    @Test
    fun `rows of a former id are still this phone's`() {
        val device = DeviceIdentity(app)
        val first = device.deviceId()
        val second = device.rotate()
        val third = device.rotate()
        device.formerIds() shouldBe listOf(first, second)
        device.isThisDevice(first) shouldBe true
        device.isThisDevice(second) shouldBe true
        device.isThisDevice(third) shouldBe true
        device.isThisDevice("22222222-2222-4222-8222-222222222222") shouldBe false
    }
}
