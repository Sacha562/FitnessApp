package dev.fitnessapp.app

import android.app.Application
import android.content.Context
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ProcessLifecycleOwner
import androidx.work.Configuration
import androidx.work.ListenableWorker
import androidx.work.WorkerFactory
import androidx.work.WorkerParameters
import android.os.Build
import dev.fitnessapp.app.maintenance.MaintenanceWorker
import dev.fitnessapp.app.notify.Channels
import dev.fitnessapp.app.push.PushWorker
import dev.fitnessapp.app.update.UpdateWorker
import kotlinx.serialization.json.JsonPrimitive
import dev.fitnessapp.app.ui.equipment.EquipmentUpgrade
import dev.fitnessapp.data.db.local.CrashLogEntity
import dev.fitnessapp.data.sync.SyncWorker
import android.util.Log
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import java.security.MessageDigest

class FitnessApplication : Application(), Configuration.Provider {
    lateinit var container: AppContainer
        private set

    @Volatile
    private var foreground = false

    @Volatile
    private var startedAt = 0L

    override fun onCreate() {
        super.onCreate()
        startedAt = System.currentTimeMillis()
        container = AppContainer(this)
        startup()
    }

    /** `app_state` of `rest_alarm_fired` (ANDROID.md 12.7). */
    fun appState(): String = when {
        foreground -> "foreground_ui"
        System.currentTimeMillis() - startedAt < 2_000 -> "cold_start"
        else -> "fgs_background"
    }

    /** ANDROID.md 7.7, each step guarded; a failed step is recorded as `app_startup_failed { step, error_class }`. */
    private fun startup() {
        installCrashHandler()
        val failed = java.util.Collections.synchronizedList(mutableListOf<Pair<String, Throwable>>())
        fun step(name: String, block: () -> Unit) = runCatching(block).onFailure { failed += name to it }
        // D155: an erase that the app did not finish (it died mid-way, or the erase threw) finishes before
        // anything else of this process can write. It blocks only when one is recorded. If it fails again it stays
        // recorded: the phone has no account, and the welcome screen's choices finish it first.
        if (container.account.wipePending()) {
            step("account_wipe") { runBlocking { container.localWiper.wipe() } }
        }
        // D153: a move into an account that the app did not finish, or the sweep after a finished one, runs before
        // any other write of this process (receivers, workers and the steps below all start after onCreate). It
        // blocks only when one is recorded: a crash mid-move, or the first start after a move.
        if (container.account.pendingAdoption() != null || container.account.sweepFrom() != null) {
            step("account_move") { runBlocking { container.accountMover.resumePending() } }
        }
        // D152: sync work enqueued earlier must not run for a local-only, moved or signed-out phone.
        step("sync_gate") { if (!container.syncActive()) container.syncScheduler.cancelAll() }
        step("channels") { Channels.create(this) }
        step("clock_guard") { container.startClockGuard() } // D108
        step("periodic_sync") { container.syncScheduler.ensurePeriodic() }
        step("maintenance") { MaintenanceWorker.ensureScheduled(this) }
        step("export_reminder_retired") { container.notifications.cancelRetiredExportReminder() }
        // D98 (2): the daily background update check, release build only.
        step("update_check") { if (container.updates.automatic) UpdateWorker.ensureScheduled(this) }
        container.appScope.launch {
            suspend fun stepS(name: String, block: suspend () -> Unit) = runCatching { block() }.onFailure { failed += name to it }
            // M3.6: custom exercises join the catalog before anything resolves an exercise id.
            stepS("custom_exercises") { container.customExercises.attach(container.appScope) }
            // D93: TIME-1's estimates use the user's calibrated rest ratio and changeover from the first plan on.
            stepS("time_calibration") { container.recalibrateTime() }
            stepS("rest_timer_recovery") { container.restTimer.reconcile() }
            stepS("crash_report") { reportCrashes() }
            stepS("equipment_upgrade") { EquipmentUpgrade.addMissingTypes(container.equipment) }
            stepS("idle_watch") { container.idle.start(container.appScope) }
            stepS("platform_snapshots") { platformSnapshots() }
            // CHALLENGE_ENGINE 4.6: ticks are synthesized at app start; an absence prompt waits for the user (Challenges tab).
            stepS("challenge_catchup") {
                container.challenges.ensureBundled()
                if (container.writeContext.userId() != null) container.challenges.catchUp()
            }
            // D145: newer definition versions apply themselves; one deferred by a session goes in when it ends.
            stepS("challenge_auto_update") {
                container.challengeAutoUpdater.watchSessionEnd(container.appScope)
                container.challengeAutoUpdater.run("app_start")
            }
            // ANDROID.md 17: any challenge state change (a new event moves the enrollment row) recomputes the horizon.
            // ALGORITHMS A12 L8 (M3.2): every change of a finished session, its sets or the challenge events replays the
            // estimation layer; it holds a challenge session back until its completion event (CHALLENGE_ENGINE 3.9).
            stepS("estimation") {
                container.appScope.launch {
                    @OptIn(FlowPreview::class)
                    container.db.modelStates().observeFactsKey().distinctUntilChanged().debounce(ESTIMATION_DEBOUNCE_MS).collect {
                        // run() returns at once when nobody is signed in.
                        runCatching { container.estimation.run() }.onFailure { Log.w("Estimation", "L8 run failed", it) }
                        // D93: a finished (or edited) session moves TIME-1's calibration.
                        runCatching { container.recalibrateTime() }.onFailure { Log.w("TimeCalibration", "calibration failed", it) }
                        // D171: what was trained changes what the plan of a visit needs.
                        container.visitSync.request()
                    }
                }
            }
            // D174: the friend of a visit sees that the user's session is over, however it ended.
            stepS("visits") {
                container.appScope.launch {
                    container.sessionRepository.observeActive().map { it?.id }.distinctUntilChanged().drop(1).collect { container.visitSync.request(0) }
                }
            }
            // D173: the first friend turns push messages on, and without friends there are none.
            stepS("push") {
                container.appScope.launch {
                    container.friends.observe().map { it.isNotEmpty() }.distinctUntilChanged().drop(1).collect { runCatching { container.push.settle() } }
                }
            }
            stepS("reminders") {
                container.appScope.launch {
                    container.challenges.observeOpen().map { l -> l.map { Triple(it.id, it.last_folded_event_id, it.status) } }.distinctUntilChanged()
                        .collect {
                            container.reminders.recompute()
                            // ANDROID 16.4: challenge state changes re-plan and re-write the calendar.
                            container.calendar.requestRefresh("challenge_change")
                        }
                }
            }
            for ((name, e) in failed.toList()) {
                android.util.Log.w("FitnessApp", "startup step $name failed", e) // the event carries the class only
                runCatching { container.fgsEvent("app_startup_failed", mapOf("step" to name, "error_class" to (e::class.simpleName ?: "unknown"))) }
            }
        }
        var coldStart = true
        ProcessLifecycleOwner.get().lifecycle.addObserver(object : DefaultLifecycleObserver {
            override fun onStart(owner: LifecycleOwner) {
                foreground = true
                container.calendar.requestRefresh("app_start", 0)
                container.visitSync.request()
                container.appScope.launch { runCatching { container.push.settle() } }
                container.syncScheduler.request(trigger = "app_start", immediate = true)
                runCatching { container.updates.checkIfDue() }
                val cold = coldStart
                coldStart = false
                container.appScope.launch { runCatching { container.fgsEvent("app_opened", mapOf("cold_start" to cold)) } }
            }

            override fun onStop(owner: LifecycleOwner) {
                foreground = false
            }
        })
    }

    /** ANDROID.md 7.7 step 8: permission and alarm state at each cold start, the platform config when it changed. */
    private suspend fun platformSnapshots() {
        val d = container.device
        if (Build.VERSION.SDK_INT >= 33) container.fgsEvent("permission_state", mapOf("permission" to "post_notifications", "granted" to d.notificationsAllowed()))
        if (Build.VERSION.SDK_INT >= 29) container.fgsEvent("permission_state", mapOf("permission" to "activity_recognition", "granted" to d.activityRecognitionGranted()))
        container.fgsEvent("exact_alarm_status", mapOf("allowed" to d.canScheduleExactAlarms()))
        container.fgsEvent("battery_optimization_status", mapOf("ignoring" to d.ignoringBatteryOptimizations()))
        val cfg = container.platformConfig
        if (container.writeContext.userId() != null && container.settings.lastPlatformConfigHash != cfg.hash) {
            container.fgsEventJson("platform_config_logged", mapOf("platform_config_hash" to JsonPrimitive(cfg.hash), "values" to cfg.values()))
            container.settings.lastPlatformConfigHash = cfg.hash
        }
    }

    private fun installCrashHandler() {
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { t, e ->
            runCatching {
                val stack = e.stackTraceToString()
                val sha = MessageDigest.getInstance("SHA-256").digest(stack.toByteArray()).joinToString("") { "%02x".format(it) }
                runBlocking {
                    container.db.crashes().insert(
                        CrashLogEntity(
                            at_ms = System.currentTimeMillis(), exception_class = e::class.java.name.take(120), stack_sha256 = sha,
                            top_frame = e.stackTrace.firstOrNull()?.toString()?.take(200) ?: "", app_version = BuildConfig.VERSION_NAME,
                        ),
                    )
                }
            }
            previous?.uncaughtException(t, e)
        }
    }

    private suspend fun reportCrashes() {
        for (c in container.db.crashes().unreported()) {
            container.fgsEvent(
                "app_crash",
                mapOf(
                    "exception_class" to container.device.sanitize(c.exception_class), "stack_sha256" to c.stack_sha256,
                    "top_frame" to container.device.sanitize(c.top_frame), "crashed_at" to c.at_ms, "crash_app_version" to c.app_version,
                ),
            )
            container.db.crashes().markReported(c.id)
        }
    }

    override val workManagerConfiguration: Configuration
        get() = Configuration.Builder().setWorkerFactory(object : WorkerFactory() {
            override fun createWorker(appContext: Context, workerClassName: String, workerParameters: WorkerParameters): ListenableWorker? =
                when (workerClassName) {
                    // D173 (4): a phone that gets no push messages hears of a friend's news a few times a day.
                    SyncWorker::class.java.name -> SyncWorker(appContext, workerParameters, container.syncEngine) { container.push.lookUnasked() }
                    MaintenanceWorker::class.java.name -> MaintenanceWorker(appContext, workerParameters, container)
                    UpdateWorker::class.java.name -> UpdateWorker(appContext, workerParameters, container)
                    PushWorker::class.java.name -> PushWorker(appContext, workerParameters, container)
                    else -> null
                }
        }).build()
}

/** Quiet time before an L8 replay: the logging of one action writes several rows in quick succession. */
private const val ESTIMATION_DEBOUNCE_MS = 2_000L
