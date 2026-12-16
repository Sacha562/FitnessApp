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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import java.io.File

/**
 * D155: erases the phone's fitness data after a sign-out (every Room table and the per-account preferences; device
 * preferences such as the device id stay), and stops what would write again (rest timer, reminders, alarms).
 *
 * The account is forgotten first ([dev.fitnessapp.data.account.AccountStore.forget]): from then on no writer has a
 * user id, so nothing can add a row for the old account while the tables empty. The caller's own `forget()` after
 * the auth sign-out is then a no-op. Then the session service, the rest timer's alarms, the reminder and idle alarms,
 * the sync work and the app's notifications (except N-UPDATE, which is about the app) stop; every Room table is
 * cleared; the per-account preference files are cleared; the database backups of earlier migrations (copies of the
 * old account's rows) are deleted; the TIME-1 calibration cached in memory is rebuilt from the now empty history.
 *
 * The preference files (DATA_MODEL 11.10), decided one by one; `PreferenceFilesTest` fails when a new one appears:
 * - `account` (AccountStore): who the rows belong to; forgotten.
 * - `challenge_auto_update` (ChallengeAutoUpdater): "needs a newer app" marks per enrollment; cleared.
 * - `challenge_setup` (SetupViewModel): unfinished challenge setup drafts; cleared.
 * - `idle_watch` (IdleWatcher): the live session's idle prompt state; cleared.
 * - `live_focus` (LiveFocusStore): the live session's current exercise; cleared.
 * - `onboarding` (OnboardingScreen, Today, You): onboarding step and "equipment later"; cleared.
 * - `session_notification` (NotificationPresenter): the live session's notification texts; cleared.
 * - `local_settings` (LocalSettings): per key, [dev.fitnessapp.app.LocalSettings.forgetAccount]: the calendar choices
 *   and consent, habit reminders, mesocycles, week plan state and telemetry marks are cleared; the update check and
 *   the Plan grid's zoom stay.
 * - `device_identity` (DeviceIdentity): the phone's device id and LWW clock; kept.
 * - `reliability` (ReliabilityContent): the OEM battery checks of this phone; kept.
 * - `session_clock` (GuardedClock): the wall/elapsed clock anchor of this phone; kept.
 * - `timer_selftest` (SelfTestStore): this phone's rest-alarm self-test result; kept.
 * - The `session` DataStore (KeystoreSessionManager) holds the auth session; the auth sign-out empties it.
 */
class LocalDataWiper(private val c: AppContainer) {
    suspend fun wipe(): Unit = withContext(NonCancellable + Dispatchers.IO) {
        val ctx = c.appContext
        c.account.forget()
        runCatching { c.syncScheduler.cancelAll() }
        runCatching { SessionService.stop(ctx) }
        runCatching { AlarmGateway(ctx).cancel("") } // the rest end and overtime alarms (extras do not identify them)
        runCatching { cancelScheduledAlarms(ctx) }
        runCatching { cancelNotifications(ctx) }
        // Off the main thread and outside a transaction (Room runs VACUUM after the deletes).
        c.db.clearAllTables()
        for (name in ACCOUNT_PREFS) ctx.getSharedPreferences(name, Context.MODE_PRIVATE).edit().clear().commit()
        c.settings.forgetAccount()
        File(ctx.filesDir, "db-backups").deleteRecursively()
        runCatching { c.recalibrateTime() }
    }

    /** The reminder and idle alarms of `scheduled_alarm` (the rows go with the tables; the alarms would fire anyway). */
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

    companion object {
        /** Preference files that belong to the account and are cleared (D155). */
        val ACCOUNT_PREFS: List<String> = listOf("challenge_auto_update", "challenge_setup", "idle_watch", "live_focus", "onboarding", "session_notification")

        /** Preference files that describe the phone and stay (D155). */
        val DEVICE_PREFS: List<String> = listOf("device_identity", "reliability", "session_clock", "timer_selftest")

        /** Handled apart: `account` is forgotten, `local_settings` is cleared key by key. */
        val SPECIAL_PREFS: List<String> = listOf("account", "local_settings")
    }
}
