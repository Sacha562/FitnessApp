package dev.fitnessapp.app.account

import android.app.AlarmManager
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import dev.fitnessapp.app.AppContainer
import dev.fitnessapp.app.notify.Channels
import dev.fitnessapp.app.notify.NotificationEventReceiver
import dev.fitnessapp.app.reminders.ReminderReceiver
import dev.fitnessapp.app.reminders.ReminderScheduler
import dev.fitnessapp.app.session.SessionService
import dev.fitnessapp.app.timer.AlarmGateway
import dev.fitnessapp.data.account.AccountMode
import dev.fitnessapp.data.account.AccountStore
import dev.fitnessapp.data.db.FitnessDatabase
import dev.fitnessapp.data.device.DeviceIdentity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File

/**
 * D155: erases the phone's fitness data (every Room table and the per-account preferences; device preferences stay,
 * and the phone gets a new device id), and stops what would write again (rest timer, reminders, alarms). Sign-out keeps
 * the data; the erase runs when another account signs in on a signed-out phone, on "Erase this phone's data", and on
 * the rejection screen's "Sign out" and "Use without an account" (UX 8.3). [clearLeftovers] erases what is left on a
 * phone without an account before it gets one.
 *
 * **Crash-safe.** [wipe] first forgets the account and records the erase in one commit
 * ([AccountStore.beginWipe]); from then on no writer has a user id, so nothing can add a row for the old account while
 * the tables empty, and the phone has no account until the erase ends ([AccountStore.endWipe]). Every step can run
 * again, so an erase the app did not finish (process death, a throw) is run again in full: `FitnessApplication` does
 * it at the next start before anything else writes, and [clearLeftovers] does it before the phone gets an account.
 * The order: the account is forgotten; the sync work, the session service, the rest timer's alarms, the reminder and
 * idle alarms and the app's notifications (except N-UPDATE, which is about the app) stop; the per-account preference
 * files and the account keys of `local_settings` are cleared; the device id is rotated
 * ([DeviceIdentity.rotate]: the pull skips rows with the phone's own device id, so with the old id a later sign-in
 * would get back nothing this phone wrote; the LWW clock's high-water mark stays); every Room table is cleared; the
 * database backups of earlier migrations (copies of the old account's rows) are deleted; what the app keeps in memory of the
 * tables (the TIME-1 calibration, the agreed visits with friends) is read again; the erase is no longer recorded.
 *
 * The preference files (DATA_MODEL 11.10), decided one by one; `PreferenceFilesTest` fails when a new one appears:
 * - `account` (AccountStore): who the rows belong to; forgotten, with the erase marker until the erase ends.
 * - `challenge_auto_update` (ChallengeAutoUpdater): "needs a newer app" marks per enrollment; cleared.
 * - `challenge_setup` (SetupViewModel): unfinished challenge setup drafts; cleared.
 * - `idle_watch` (IdleWatcher): the live session's idle prompt state; cleared.
 * - `live_focus` (LiveFocusStore): the live session's current exercise; cleared.
 * - `onboarding` (OnboardingScreen, Today, You): onboarding step and "equipment later"; cleared.
 * - `session_notification` (NotificationPresenter): the live session's notification texts; cleared.
 * - `local_settings` (LocalSettings): per key, [dev.fitnessapp.app.LocalSettings.forgetAccount]: the calendar choices
 *   and consent, habit reminders, mesocycles, week plan state and telemetry marks are cleared; the update check and
 *   the Plan grid's zoom stay.
 * - `device_identity` (DeviceIdentity): the phone's device id and LWW clock; kept, but the device id is rotated (the
 *   old one is kept among the former ids) and the clock's high-water mark stays.
 * - `reliability` (ReliabilityContent): the OEM battery checks of this phone; kept.
 * - `session_clock` (GuardedClock): the wall/elapsed clock anchor of this phone; kept.
 * - `timer_selftest` (SelfTestStore): this phone's rest-alarm self-test result; kept.
 * - The `session` DataStore (KeystoreSessionManager) holds the auth session; the auth sign-out empties it.
 */
class LocalDataWiper internal constructor(private val d: Deps) {
    constructor(c: AppContainer) : this(ContainerDeps(c))

    /** What the erase needs from the app; [ContainerDeps] in the app, fakes in tests. */
    internal interface Deps {
        val context: Context
        val account: AccountStore
        val device: DeviceIdentity
        val db: FitnessDatabase

        /** Cancels the sync work, stops the session service, cancels the alarms and removes the notifications; never throws. */
        suspend fun stopAccountWork()

        /** `LocalSettings.forgetAccount()`. */
        fun forgetSettings()

        /** Reads again what the app keeps in memory of the tables; never throws. */
        suspend fun reread()
    }

    private val mutex = Mutex()

    /**
     * The erase (D155). Off the main thread and not cancellable; may throw (the database or the storage
     * failed), and then stays recorded: running it again finishes it.
     */
    suspend fun wipe(): Unit = withContext(NonCancellable + Dispatchers.IO) {
        mutex.withLock { wipeLocked() }
    }

    /**
     * Before a phone without an account gets one ("Use without an account", a sign-in or a sign-up, D155): an erase
     * that did not finish is finished, and rows left on the phone are erased as by [wipe]. Such rows come from a
     * writer that read the old user id before the erase and committed after it (an estimation run, a calendar
     * refresh), or from a sign-out before D155, which kept the rows. Returns true when something was erased; does
     * nothing on a phone that has an account.
     */
    suspend fun clearLeftovers(): Boolean = withContext(NonCancellable + Dispatchers.IO) {
        mutex.withLock {
            when {
                d.account.wipePending() -> {
                    wipeLocked()
                    true
                }
                d.account.mode() != AccountMode.NONE || !hasLeftovers() -> false
                else -> {
                    d.stopAccountWork()
                    clearData()
                    d.reread()
                    true
                }
            }
        }
    }

    /**
     * Whether a table holds a row of an account: a row with a user id in a table that has the column, any row in the
     * other tables (the outbox, the dead letters, the cursors, the rest timer, the alarms, the live challenge session,
     * the calendar links). Not counted: the bundled challenge definitions (no user id), the crash log (about the
     * app) and the calendar instance cache (the phone's own calendar, read without an account too).
     */
    internal fun hasLeftovers(): Boolean {
        val sdb = d.db.openHelper.writableDatabase
        val tables = ArrayList<String>()
        sdb.query("SELECT name FROM sqlite_master WHERE type = 'table' ORDER BY name").use { c -> while (c.moveToNext()) tables += c.getString(0) }
        return tables.filter { it !in NOT_ACCOUNT_TABLES && !it.startsWith("sqlite_") && !it.startsWith("room_") }.any { t ->
            val hasUser = sdb.query("PRAGMA table_info(`$t`)").use { c ->
                val col = c.getColumnIndexOrThrow("name")
                var found = false
                while (c.moveToNext()) if (c.getString(col) == "user_id") found = true
                found
            }
            val where = if (hasUser) " WHERE user_id IS NOT NULL" else ""
            sdb.query("SELECT EXISTS(SELECT 1 FROM `$t`$where)").use { c -> c.moveToFirst() && c.getInt(0) == 1 }
        }
    }

    private suspend fun wipeLocked() {
        d.account.beginWipe()
        d.stopAccountWork()
        clearData()
        d.reread()
        d.account.endWipe()
    }

    /** The data part of the erase: preferences first, then the device id, the tables and the backups. */
    private fun clearData() {
        for (name in ACCOUNT_PREFS) d.context.getSharedPreferences(name, Context.MODE_PRIVATE).edit().clear().commit()
        d.forgetSettings()
        d.device.rotate()
        // Off the main thread and outside a transaction (Room runs VACUUM after the deletes).
        d.db.clearAllTables()
        File(d.context.filesDir, "db-backups").deleteRecursively()
    }

    private class ContainerDeps(private val c: AppContainer) : Deps {
        override val context: Context get() = c.appContext
        override val account: AccountStore get() = c.account
        override val device: DeviceIdentity get() = c.deviceIdentity
        override val db: FitnessDatabase get() = c.db

        override suspend fun stopAccountWork() {
            val ctx = c.appContext
            runCatching { c.push.leave() } // first, while the old account may still be signed in at the server
            runCatching { c.syncScheduler.cancelAll() }
            runCatching { SessionService.stop(ctx) }
            runCatching { AlarmGateway(ctx).cancel("") } // the rest end and overtime alarms (extras do not identify them)
            runCatching { cancelScheduledAlarms(ctx) }
            runCatching { cancelNotifications(ctx) }
        }

        override fun forgetSettings() = c.settings.forgetAccount()

        override suspend fun reread() {
            runCatching { c.visitSync.show() }
            runCatching { c.recalibrateTime() }
        }

        /** The reminder and idle alarms of `scheduled_alarm`, read before the table empties (the alarms would fire anyway). */
        private suspend fun cancelScheduledAlarms(ctx: Context) {
            val am = ctx.getSystemService(AlarmManager::class.java)
            fun cancel(rc: Int, intent: Intent) {
                PendingIntent.getBroadcast(ctx, rc, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_NO_CREATE)?.let {
                    am.cancel(it)
                    it.cancel()
                }
            }
            val reminder = listOf(ReminderReceiver.ACTION_FIRE, ReminderReceiver.ACTION_PRE, ReminderReceiver.ACTION_SNOOZE_FIRE, ReminderReceiver.ACTION_SNOOZE_PRE)
            for (row in c.db.alarms().all()) {
                for (rc in setOf(row.request_code, row.request_code - ReminderScheduler.SNOOZE_OFFSET)) {
                    for (action in reminder) cancel(rc, Intent(ctx, ReminderReceiver::class.java).setAction(action))
                }
            }
            cancel(Channels.RC_IDLE_ALARM, Intent(ctx, NotificationEventReceiver::class.java).setAction(NotificationEventReceiver.ACTION_IDLE_ALARM))
        }

        /** Every notification the app shows, except N-UPDATE (a newer app version concerns the phone, not the account). */
        private fun cancelNotifications(ctx: Context) {
            val nm = ctx.getSystemService(NotificationManager::class.java)
            for (n in nm.activeNotifications) if (n.id != Channels.ID_UPDATE) nm.cancel(n.tag, n.id)
            nm.cancel(Channels.ID_SESSION)
        }
    }

    companion object {
        /** Preference files that belong to the account and are cleared (D155). */
        val ACCOUNT_PREFS: List<String> = listOf("challenge_auto_update", "challenge_setup", "idle_watch", "live_focus", "onboarding", "session_notification")

        /**
         * Preference files that describe the phone and stay (D155). `device_identity` stays as a file, but the erase
         * gives the phone a new device id in it and keeps the LWW clock's high-water mark.
         */
        val DEVICE_PREFS: List<String> = listOf("device_identity", "reliability", "session_clock", "timer_selftest")

        /** Handled apart: `account` is forgotten (with the erase marker until the erase ends), `local_settings` is cleared key by key. */
        val SPECIAL_PREFS: List<String> = listOf("account", "local_settings")

        /** Tables whose rows do not belong to an account ([hasLeftovers]). */
        internal val NOT_ACCOUNT_TABLES: Set<String> = setOf("android_metadata", "calendar_instance", "crash_log")
    }
}
