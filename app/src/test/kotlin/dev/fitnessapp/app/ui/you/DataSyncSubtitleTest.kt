package dev.fitnessapp.app.ui.you

import dev.fitnessapp.data.sync.PendingStatus
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

/** UX 15.1: the Data and sync row's line; a phone without sync never claims "Everything uploaded" (D152, D153). */
class DataSyncSubtitleTest {
    @Test
    fun `a phone that does not sync is on this phone only, whatever the outbox says`() {
        dataSyncSubtitle(syncing = false, dead = 0, pending = PendingStatus.None) shouldBe "On this phone only"
        dataSyncSubtitle(syncing = false, dead = 3, pending = PendingStatus.None) shouldBe "On this phone only"
    }

    @Test
    fun `a syncing phone keeps the upload lines`() {
        dataSyncSubtitle(syncing = true, dead = 0, pending = PendingStatus.None) shouldBe "Everything uploaded"
        dataSyncSubtitle(syncing = true, dead = 2, pending = PendingStatus.None) shouldBe "2 changes could not be uploaded"
    }
}
