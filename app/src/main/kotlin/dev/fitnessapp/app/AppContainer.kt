package dev.fitnessapp.app

import android.content.Context
import androidx.room.withTransaction
import androidx.work.WorkManager
import dev.fitnessapp.algo.core.clock.Clock
import dev.fitnessapp.app.platform.GuardedClock
import dev.fitnessapp.algo.core.params.ParamView
import dev.fitnessapp.algo.selection.catalog.Catalog
import dev.fitnessapp.algo.selection.catalog.Taxonomy
import dev.fitnessapp.data.account.AccountAdoption
import dev.fitnessapp.data.account.AccountStore
import dev.fitnessapp.data.account.SyncGate
import dev.fitnessapp.app.notify.NotificationPresenter
import dev.fitnessapp.app.platform.DeviceState
import dev.fitnessapp.app.platform.Haptics
import dev.fitnessapp.app.timer.AlarmGateway
import dev.fitnessapp.app.session.SessionService
import dev.fitnessapp.app.timer.RestTimerController
import dev.fitnessapp.app.timer.SelfTestStore
import dev.fitnessapp.app.uidet.ReasonVocabulary
import dev.fitnessapp.data.challenge.ChallengeFactsProvider
import dev.fitnessapp.data.challenge.ChallengeLibrary
import dev.fitnessapp.data.challenge.ChallengeRepository
import dev.fitnessapp.data.challenge.ChallengeSessionRepository
import dev.fitnessapp.data.db.FitnessDatabase
import dev.fitnessapp.data.device.DeviceIdentity
import dev.fitnessapp.data.ids.UuidV7Generator
import dev.fitnessapp.data.outbox.OutboxWriter
import dev.fitnessapp.data.remote.AccessCheck
import dev.fitnessapp.data.remote.SupabaseFactory
import dev.fitnessapp.data.repo.BodyweightRepository
import dev.fitnessapp.data.repo.CatalogRepository
import dev.fitnessapp.data.repo.EquipmentRepository
import dev.fitnessapp.data.repo.HistoryRepository
import dev.fitnessapp.data.repo.PreferenceRepository
import dev.fitnessapp.data.export.ExportRepository
import dev.fitnessapp.data.repo.ProfileRepository
import dev.fitnessapp.data.repo.SessionRepository
import dev.fitnessapp.data.repo.SyncRepository
import dev.fitnessapp.data.repo.WriteContext
import dev.fitnessapp.data.sync.PostgrestSyncRemote
import dev.fitnessapp.data.sync.SyncEngine
import dev.fitnessapp.data.sync.SyncScheduler
import dev.fitnessapp.data.sync.syncTables
import dev.fitnessapp.data.telemetry.EventDraft
import dev.fitnessapp.data.telemetry.EventRegistry
import dev.fitnessapp.data.telemetry.TelemetryWriter
import io.github.jan.supabase.SupabaseClient
import io.github.jan.supabase.auth.auth
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.serialization.json.JsonPrimitive
import java.time.ZoneId

/** Manual dependency injection (ANDROID.md 7.2). One instance per process, owned by the Application. */
class AppContainer(private val context: Context, wallClock: () -> Long = { System.currentTimeMillis() }) {
    val appContext: Context get() = context
    val platformConfig = PlatformConfig.DEFAULT
    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    val device: DeviceState = DeviceState(context)

    /**
     * The app's clock (D108): the device wall clock, anchored to elapsed-realtime while a session is in progress so a
     * manual date change cannot move the session's timestamps. [startClockGuard] keeps [GuardedClock.guarding] in step.
     */
    val guardedClock: GuardedClock = GuardedClock(
        wallClock, { device.elapsedRealtime() }, { device.bootCount() },
        GuardedClock.PrefsStore(context.getSharedPreferences("session_clock", Context.MODE_PRIVATE)),
        platformConfig.clockJumpToleranceS * 1000L,
    )
    val clock: Clock = guardedClock.also { g -> dev.fitnessapp.app.platform.AppClock.nowMs = g::nowMs }

    val supabase: SupabaseClient by lazy {
        SupabaseFactory.create(context, BuildConfig.SUPABASE_URL, BuildConfig.SUPABASE_PUBLISHABLE_KEY)
    }
    val accessCheck: AccessCheck by lazy { AccessCheck(supabase) }

    val deviceIdentity: DeviceIdentity = DeviceIdentity(context)
    val account: AccountStore = AccountStore(context, BuildConfig.LEGACY_SUPABASE_URL)

    /** The server this build talks to (D151). */
    val serverUrl: String get() = BuildConfig.SUPABASE_URL

    /** The sync predicates (D152, D155; ANDROID 9.9). */
    val syncGate: SyncGate = SyncGate(BuildConfig.SYNC_ENABLED, account, serverUrl)

    /**
     * D152/D155: rows are queued for upload for an account on this build's server (not local-only, not moved), also
     * while it is signed out, so the changes upload once the same account signs in again. The outbox writer uses it.
     */
    fun queuesUploads(): Boolean = syncGate.queuesUploads()

    /** D152/D155: sync runs only for an account on this build's server that is signed in. */
    fun syncActive(): Boolean = syncGate.syncActive()
    val ids = UuidV7Generator({ clock.now().toEpochMilli() })
    private val zone: () -> ZoneId = { ZoneId.of("Europe/Amsterdam") }

    val db: FitnessDatabase by lazy { FitnessDatabase.open(context, clock.now().toEpochMilli()) }
    val outbox: OutboxWriter by lazy { OutboxWriter(db) { queuesUploads() } }
    val writeContext: WriteContext by lazy {
        WriteContext(deviceIdentity, BuildConfig.VERSION_NAME.take(40), clock, zone, ids) {
            // D152/D153: a local-only or moved phone writes as its own id; the auth client may hold a stale session.
            // D155: so does a signed-out account, whose auth client may hold another account's session while the
            // erase warning is open.
            if (account.syncsWith(serverUrl) && !account.signedOut()) supabase.auth.currentUserOrNull()?.id ?: account.userId() else account.userId()
        }
    }
    val telemetry: TelemetryWriter by lazy { TelemetryWriter(db, outbox, writeContext, EventRegistry.bundled()) }

    /** The bundled params (A8.4); server params and user overrides arrive with later milestones. */
    val defaultParams: ParamView by lazy {
        ParamView.fromParamsFile(resource("/fitness/params/default-params-$PARAMS_VERSION.json"))
    }

    @Volatile private var calibratedParams: ParamView? = null

    /**
     * The effective params: [defaultParams] with the user's TIME-1 calibration (D93) once [recalibrateTime] has run.
     * Read it per use (it changes after a finished session); `params_hash` records which values a snapshot used.
     */
    val params: ParamView get() = calibratedParams ?: defaultParams

    /** TIME-1's calibration inputs (D93). */
    val timeCalibration: dev.fitnessapp.data.engine.TimeCalibrationFacts by lazy { dev.fitnessapp.data.engine.TimeCalibrationFacts(db, catalog) }

    /** Rebuilds the TIME-1 calibration from the finished sessions (D93); returns the fit for logging. */
    suspend fun recalibrateTime(): dev.fitnessapp.algo.selection.time.TimeCalibrationResult {
        val fit = timeCalibration.fit(defaultParams)
        calibratedParams = dev.fitnessapp.algo.selection.time.TimeCalibration.apply(defaultParams, fit)
        return fit
    }
    val reasons: ReasonVocabulary by lazy { ReasonVocabulary.parse(resource("/fitness/reference/reason_codes.json")) }

    val syncScheduler: SyncScheduler by lazy {
        SyncScheduler({ WorkManager.getInstance(context) }, platformConfig.sync) { syncActive() }
    }
    val syncEngine: SyncEngine by lazy {
        SyncEngine(
            db, PostgrestSyncRemote(supabase), syncTables(db), outbox, telemetry, { deviceIdentity.deviceId() },
            platformConfig.sync, { clock.now().toEpochMilli() }, platformConfig.hash, active = { syncActive() },
            afterPull = { pulled ->
                // Events or a newer fold from another device: refold the open enrollments (CHALLENGE_ENGINE 4.11).
                if (pulled.keys.any { it.startsWith("challenge_") }) {
                    challenges.reconcile()
                    // D145: a newer definition version (or events that unblock one) applies itself, off the sync run.
                    appScope.launch { runCatching { challengeAutoUpdater.run("sync") } }
                }
                // What another phone of this account did can change what a visit's plan needs (D171).
                visitSync.request()
                // D173: the first pull of an account that has signed in; its friends are not known here before that.
                appScope.launch { runCatching { push.settleOnce() } }
            },
            // D153: rows a late writer wrote with the id of a finished move upload under the new id.
            beforePush = { accountAdoption.sweep(account) },
        )
    }

    /** D153: moves rows from one user id to another (the move into an account and its sweeps). */
    val accountAdoption: AccountAdoption by lazy { AccountAdoption(db) { clock.now().toEpochMilli() } }

    val catalog: CatalogRepository by lazy { CatalogRepository.bundled() }

    val taxonomy: Taxonomy by lazy { Taxonomy.parse(resource("/fitness/reference/muscle_groups.json"), resource("/fitness/reference/muscle_regions.json")) }
    @Volatile private var catalogModelCache: Pair<Int, Catalog>? = null

    /**
     * CAT-1 read model over the bundled catalog, the custom exercises and the taxonomy; rebuilt when the custom rows
     * change. SUB-1's vector weight is the params value.
     */
    val catalogModel: Catalog
        get() {
            val v = catalog.customVersion
            catalogModelCache?.takeIf { it.first == v }?.let { return it.second }
            return Catalog(catalog.merged, taxonomy, regionWeight = params.fork().double("substitute.region_weight")).also { catalogModelCache = v to it }
        }
    /** Custom exercises (M3.6): storage, sync and the merge into [catalog]. */
    val customExercises: dev.fitnessapp.data.repo.CustomExerciseRepository by lazy {
        dev.fitnessapp.data.repo.CustomExerciseRepository(db, outbox, telemetry, writeContext, syncScheduler, catalog)
    }
    val profiles: ProfileRepository by lazy { ProfileRepository(db, outbox, telemetry, writeContext, syncScheduler) }
    /** The per-group muscle goals and the bundled goal presets (D6, M4.2). */
    val goals: dev.fitnessapp.data.repo.GoalRepository by lazy { dev.fitnessapp.data.repo.GoalRepository(db, outbox, telemetry, writeContext, syncScheduler, profiles) }
    val goalPresets: dev.fitnessapp.algo.targets.GoalPresets by lazy { dev.fitnessapp.algo.targets.GoalPresets.parse(resource("/fitness/presets/goal-presets-1.0.0.json")) }
    /** The F15 feedback prompts' answers and events (M4.2). */
    val prompts: dev.fitnessapp.data.repo.PromptRepository by lazy { dev.fitnessapp.data.repo.PromptRepository(db, outbox, telemetry, writeContext, syncScheduler) }
    val equipment: EquipmentRepository by lazy { EquipmentRepository(db, outbox, telemetry, writeContext, syncScheduler) }
    val bodyweight: BodyweightRepository by lazy { BodyweightRepository(db, outbox, writeContext, syncScheduler) }
    val sessionRepository: SessionRepository by lazy {
        SessionRepository(db, outbox, telemetry, writeContext, syncScheduler, catalog, equipment, bodyweight, profiles)
    }
    val sync: SyncRepository by lazy { SyncRepository(db, outbox, syncEngine, syncScheduler, writeContext) }
    val preferences: PreferenceRepository by lazy { PreferenceRepository(db, outbox, telemetry, writeContext, syncScheduler) }
    val repPreferences: dev.fitnessapp.data.repo.RepPreferenceRepository by lazy {
        dev.fitnessapp.data.repo.RepPreferenceRepository(db, outbox, telemetry, writeContext, syncScheduler)
    }
    /** Challenge definitions (bundled and pulled), validated against the bundled catalog and reference data. */
    val challengeLibrary: ChallengeLibrary by lazy { ChallengeLibrary(params, CHANGEOVER_MIN) { resource("/fitness/$it") } }
    val challengeFacts: ChallengeFactsProvider by lazy { ChallengeFactsProvider(db, equipment, { catalog.doc }, params, clock::now) }
    val challenges: ChallengeRepository by lazy {
        ChallengeRepository(db, outbox, telemetry, writeContext, syncScheduler, params, challengeLibrary, challengeFacts)
    }
    /** D145: newer challenge definition versions apply themselves (CHALLENGE_ENGINE 4.12). */
    val challengeAutoUpdater: dev.fitnessapp.app.ui.challenges.ChallengeAutoUpdater by lazy { dev.fitnessapp.app.ui.challenges.ChallengeAutoUpdater(this, context) }
    /** Home-habit reminders (ANDROID.md 17). */
    val reminders: dev.fitnessapp.app.reminders.ReminderScheduler by lazy { dev.fitnessapp.app.reminders.ReminderScheduler(this, context) }
    val challengeSessions: ChallengeSessionRepository by lazy {
        ChallengeSessionRepository(
            db, outbox, telemetry, writeContext, syncScheduler, catalog, equipment, bodyweight, profiles, challenges, challengeFacts, { params }, CHANGEOVER_MIN,
            { catalogModel },
        )
    }
    /** The `session.plan` snapshots of built general blocks (D62). */
    val sessionPlans: dev.fitnessapp.data.engine.SessionPlanRecorder by lazy {
        dev.fitnessapp.data.engine.SessionPlanRecorder(db, outbox, writeContext, syncScheduler, catalog, { params }, PARAMS_VERSION)
    }
    /** The planner's `weekplan.plan` and `today.options` snapshots (M4.5, D70). */
    val planSnapshots: dev.fitnessapp.data.engine.PlanSnapshotRecorder by lazy {
        dev.fitnessapp.data.engine.PlanSnapshotRecorder(db, outbox, writeContext, syncScheduler, catalog, { params }, PARAMS_VERSION)
    }
    /** The test-day wizard's storage (UX 14.9). */
    val testDays: dev.fitnessapp.data.challenge.TestDayRepository by lazy {
        dev.fitnessapp.data.challenge.TestDayRepository(
            db, outbox, writeContext, syncScheduler, catalog, challenges, challengeSessions, sessionRepository, challengeFacts, params, CHANGEOVER_MIN,
        )
    }
    /** The L8 estimation layer (ALGORITHMS.md A12, M3.2): estimator caches and snapshots, replayed from the facts. */
    val estimation: dev.fitnessapp.data.engine.EstimationRunner by lazy {
        dev.fitnessapp.data.engine.EstimationRunner(db, outbox, writeContext, syncScheduler, catalog, { catalogModel }, params, PARAMS_VERSION)
    }
    /** L6 prescriptions for the exercises the user picks (D49, M3.4): targets, probe follow-up, warm-up sets. */
    val prescriptions: dev.fitnessapp.data.engine.PrescriptionRunner by lazy {
        dev.fitnessapp.data.engine.PrescriptionRunner(db, outbox, writeContext, syncScheduler, catalog, { catalogModel }, equipment, params, PARAMS_VERSION, repPreferences)
    }
    /** D107: the "plan fewer warm-ups?" offer of the Session Summary. */
    val warmupHabits: dev.fitnessapp.data.engine.WarmupHabits by lazy { dev.fitnessapp.data.engine.WarmupHabits(db, prescriptions) }
    /** WE-1 for a live session (M3.5): evidence and safety warnings, stored as `warnings.evaluation`. */
    val warnings: dev.fitnessapp.data.engine.WarningRunner by lazy {
        dev.fitnessapp.data.engine.WarningRunner(db, outbox, writeContext, syncScheduler, catalog, prescriptions, params, PARAMS_VERSION)
    }
    /** PREF-1's rows and events and the available stations, for ELIG-1 and SUB-1 (M3.6). */
    val selection: dev.fitnessapp.data.engine.SelectionFacts by lazy { dev.fitnessapp.data.engine.SelectionFacts(db, { catalog }, params) }
    /** The engine-logged estimates for display (the exercise detail's e1RM history). */
    val estimates: dev.fitnessapp.data.engine.EstimateRepository by lazy { dev.fitnessapp.data.engine.EstimateRepository(db) }
    val progress: dev.fitnessapp.data.engine.ProgressRepository by lazy { dev.fitnessapp.data.engine.ProgressRepository(db) }
    val history: HistoryRepository by lazy { HistoryRepository(db, outbox, telemetry, writeContext, syncScheduler, sessionRepository) }
    val exports: ExportRepository by lazy {
        ExportRepository(db, outbox, telemetry, writeContext, syncScheduler, syncTables(db), { catalog.version }, { listOf(PARAMS_VERSION) })
    }
    /** Friends (D170): the list, the own code and a friend's code. */
    val friends: dev.fitnessapp.data.together.FriendsRepository by lazy {
        dev.fitnessapp.data.together.FriendsRepository(db, friendsRemote(), telemetry, writeContext, syncScheduler)
    }
    /** The server's side of the friends; a test sets its own before anything uses [friends]. */
    @androidx.annotation.VisibleForTesting
    internal var friendsRemote: () -> dev.fitnessapp.data.together.FriendsRemote = { dev.fitnessapp.data.together.PostgrestFriendsRemote { supabase } }
    /** The server's side of the visits; a test sets its own before anything uses [visits]. */
    @androidx.annotation.VisibleForTesting
    internal var visitsRemote: () -> dev.fitnessapp.data.together.VisitsRemote = { dev.fitnessapp.data.together.PostgrestVisitsRemote { supabase } }
    /** Visits with friends (D171): the steps to agree on one, and the phone's copy. */
    val visits: dev.fitnessapp.data.together.VisitsRepository by lazy {
        dev.fitnessapp.data.together.VisitsRepository(db, visitsRemote(), telemetry, writeContext, syncScheduler)
    }
    /** What follows from the visits: the joint plan, the week and the calendar (D171, D172). */
    val visitSync: dev.fitnessapp.app.together.VisitSync by lazy { dev.fitnessapp.app.together.VisitSync(this) }
    /** Push messages about the visits (D173): where they go, and what they show. */
    val push: dev.fitnessapp.app.push.Push by lazy { newPush() }
    /** Google and the server behind [push]; a test sets its own before anything uses it. */
    @androidx.annotation.VisibleForTesting
    internal var newPush: () -> dev.fitnessapp.app.push.Push = {
        dev.fitnessapp.app.push.Push(this, dev.fitnessapp.app.push.FirebaseGateway(context), dev.fitnessapp.data.together.SupabasePushRemote { supabase })
    }
    val settings: LocalSettings by lazy { LocalSettings(context) }

    /** D153: moves this phone's rows into the signed-in account on this build's server. */
    val accountMover: dev.fitnessapp.app.account.AccountMover by lazy { dev.fitnessapp.app.account.AccountMover(this) }

    /** D155: erases the phone's fitness data (another account signs in, "Erase this phone's data"), and what is left before it gets an account. */
    val localWiper: dev.fitnessapp.app.account.LocalDataWiper by lazy { dev.fitnessapp.app.account.LocalDataWiper(this) }
    /** The calendar (ANDROID 16): reading, classification and the write-back to the test calendar (D39). */
    val calendar: dev.fitnessapp.app.calendar.CalendarSync by lazy { dev.fitnessapp.app.calendar.CalendarSync(this) }
    val idle: dev.fitnessapp.app.session.IdleWatcher by lazy { dev.fitnessapp.app.session.IdleWatcher(this) }

    /** D112: the live session's current exercise, kept across minimise and process death. */
    val liveFocus: dev.fitnessapp.app.ui.live.LiveFocusStore by lazy { dev.fitnessapp.app.ui.live.LiveFocusStore(context) }
    val notifications: NotificationPresenter by lazy { NotificationPresenter(context, guardedClock::nowMs, guardedClock::toDeviceMs) }
    /** The in-app update check (D98). */
    val updates: dev.fitnessapp.app.update.UpdateManager by lazy { dev.fitnessapp.app.update.UpdateManager(context, settings, appScope) }
    val haptics: Haptics by lazy { Haptics(context) }
    val selfTests: SelfTestStore by lazy { SelfTestStore(context) }
    val restTimer: RestTimerController by lazy {
        RestTimerController(
            db, AlarmGateway(context, guardedClock::toDeviceMs), notifications, haptics, device, telemetry, profiles, ids,
            { clock.now().toEpochMilli() }, platformConfig, syncScheduler, selfTests,
            { done -> dev.fitnessapp.app.timer.IntervalLog.log(db, sessionRepository, done) },
        ) {
            if (sessionRepository.observeActiveOnce() == null) {
                SessionService.stop(context)
                notifications.cancelSession()
            }
        }
    }

    /** Platform events without a domain write (`fgs_*`, permission and reliability events). */
    suspend fun fgsEvent(type: String, payload: Map<String, Any?>) {
        if (writeContext.userId() == null) return
        db.withTransaction {
            telemetry.write(
                EventDraft(
                    type = type, entityType = "none",
                    payload = payload.mapNotNull { (k, v) ->
                        when (v) {
                            null -> null
                            is Boolean -> k to JsonPrimitive(v)
                            is Number -> k to JsonPrimitive(v)
                            else -> k to JsonPrimitive(v.toString())
                        }
                    }.toMap(),
                ),
            )
        }
        syncScheduler.request()
    }

    /** A platform event whose payload holds JSON values (lists, objects), e.g. `platform_config_logged`. */
    suspend fun fgsEventJson(type: String, payload: Map<String, kotlinx.serialization.json.JsonElement>) {
        if (writeContext.userId() == null) return
        db.withTransaction { telemetry.write(EventDraft(type = type, entityType = "none", payload = payload)) }
        syncScheduler.request()
    }

    /** A screen event without a session (`progress_viewed`, `progress_axis_toggled`, `progress_point_opened`, UX 20.9). */
    suspend fun uiEvent(type: String, screen: String, payload: Map<String, kotlinx.serialization.json.JsonElement>) {
        if (writeContext.userId() == null) return
        db.withTransaction { telemetry.write(EventDraft(type = type, entityType = "none", screen = screen.take(40), payload = payload)) }
        syncScheduler.request()
    }

    /** `screen_viewed` (UX 20.9) with the UX screen id in the `screen` envelope column. */
    suspend fun screenViewed(screen: String, payload: Map<String, Any?>) {
        if (writeContext.userId() == null) return
        db.withTransaction {
            telemetry.write(
                EventDraft(
                    type = "screen_viewed", entityType = "none", screen = screen.take(40),
                    payload = payload.mapNotNull { (k, v) -> (v as? Boolean)?.let { k to JsonPrimitive(it) } ?: (v as? Number)?.let { k to JsonPrimitive(it) } }.toMap(),
                ),
            )
        }
        syncScheduler.request()
    }

    /** A platform event that belongs to a session (idle prompt, restore). */
    /**
     * D108: the guard is on while a session is in progress; a detected jump is logged once on that session as
     * `clock_jump_detected`.
     */
    fun startClockGuard() {
        guardedClock.onJump = { wall, trusted ->
            appScope.launch {
                val s = sessionRepository.observeActiveOnce() ?: return@launch
                runCatching {
                    sessionEvent(s.id, "clock_jump_detected", mapOf("wall_ms" to wall, "trusted_ms" to trusted, "offset_ms" to (trusted - wall)))
                }
            }
        }
        appScope.launch {
            sessionRepository.observeActive().map { it != null }.distinctUntilChanged().collect { guardedClock.guarding = it }
        }
    }

    suspend fun sessionEvent(sessionId: String, type: String, payload: Map<String, Any?>, screen: String? = null) {
        if (writeContext.userId() == null) return
        db.withTransaction {
            telemetry.write(
                EventDraft(
                    type = type, sessionId = sessionId, entityType = "session", entityId = sessionId, screen = screen,
                    payload = payload.mapNotNull { (k, v) ->
                        when (v) {
                            null -> null
                            is Boolean -> k to JsonPrimitive(v)
                            is Number -> k to JsonPrimitive(v)
                            else -> k to JsonPrimitive(v.toString())
                        }
                    }.toMap(),
                ),
            )
        }
        syncScheduler.request()
    }

    suspend fun notificationAction(action: String) {
        val code = when (action) {
            dev.fitnessapp.app.timer.RestActionReceiver.MINUS_15 -> "minus_15"
            dev.fitnessapp.app.timer.RestActionReceiver.PLUS_15 -> "plus_15"
            dev.fitnessapp.app.timer.RestActionReceiver.SKIP -> "skip"
            else -> return
        }
        fgsEvent("notification_action", mapOf("notification_id" to "N-SESSION", "channel" to "session_ongoing", "action" to code))
    }

    private fun resource(path: String): String =
        requireNotNull(AppContainer::class.java.getResource(path)) { "missing $path" }.readText(Charsets.UTF_8)

    companion object {
        /** The bundled params version (ALGORITHMS A8.1); the export lists it in `params_versions`. */
        const val PARAMS_VERSION = "1.0.11"

        /** C49: the profile default changeover (minutes) that add-on capacity and validation V13 use. */
        const val CHANGEOVER_MIN = 5
    }
}
