package dev.fitnessapp.app.ui.you

import dev.fitnessapp.data.sync.PendingStatus
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

/**
 * UX 15.1: the Data and sync row's line; a phone without sync never claims "Everything uploaded" (D152, D153). D155:
 * the signed-out texts and the erase warning.
 */
class DataSyncSubtitleTest {
    @Test
    fun `a phone that does not sync is on this phone only, whatever the outbox says`() {
        dataSyncSubtitle(syncing = false, dead = 0, pending = PendingStatus.None) shouldBe "On this phone only"
        dataSyncSubtitle(syncing = false, dead = 3, pending = PendingStatus.None) shouldBe "On this phone only"
    }

    @Test
    fun `a signed-out account says so, whatever the outbox says`() {
        dataSyncSubtitle(syncing = false, dead = 0, pending = PendingStatus.None, signedOut = true) shouldBe "Not syncing: signed out"
        dataSyncSubtitle(syncing = false, dead = 2, pending = PendingStatus.None, signedOut = true) shouldBe "Not syncing: signed out"
    }

    @Test
    fun `the signed-out sync line counts what waits for upload`() {
        signedOutLine(0) shouldBe "Your data stays on this phone. New changes upload when you sign in again."
        signedOutLine(1) shouldBe "1 change waits on this phone and uploads when you sign in again."
        signedOutLine(12) shouldBe "12 changes wait on this phone and upload when you sign in again."
    }

    @Test
    fun `the erase warning names the account, the new account and what would be lost`() {
        eraseWarning("you@example.com", "new@other.org", 0) shouldBe
            "This phone holds the data of y***@e***.com. Signing in as n***@o***.org erases it from this phone; " +
            "y***@e***.com keeps its copy on the server."
        eraseWarning("you@example.com", null, 1) shouldBe
            "This phone holds the data of y***@e***.com. Erasing removes it from this phone; y***@e***.com keeps its copy " +
            "on the server. 1 change was never uploaded and will be lost."
        eraseWarning(null, null, 7) shouldBe
            "This phone holds the data of another account. Erasing removes it from this phone; another account keeps its " +
            "copy on the server. 7 changes were never uploaded and will be lost."
    }

    @Test
    fun `the sign-out confirmation no longer promises an erase`() {
        (SIGN_OUT_CONFIRM.contains("removed")) shouldBe false
        (SIGN_OUT_CONFIRM.contains("stays on this phone")) shouldBe true
    }

    @Test
    fun `a syncing phone keeps the upload lines`() {
        dataSyncSubtitle(syncing = true, dead = 0, pending = PendingStatus.None) shouldBe "Everything uploaded"
        dataSyncSubtitle(syncing = true, dead = 2, pending = PendingStatus.None) shouldBe "2 changes could not be uploaded"
    }
}
