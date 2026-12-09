package dev.fitnessapp.data.challenge

import androidx.room.withTransaction
import dev.fitnessapp.algo.EngineVersion
import dev.fitnessapp.algo.challenge.cds.CompiledDefinition
import dev.fitnessapp.algo.challenge.cds.SemverRange
import dev.fitnessapp.algo.challenge.eca.AuditRow
import dev.fitnessapp.algo.challenge.eca.ChallengeNotification
import dev.fitnessapp.algo.challenge.eca.Outcome
import dev.fitnessapp.algo.challenge.eca.RuleEngine
import dev.fitnessapp.algo.challenge.enrollment.ChallengeEvent
import dev.fitnessapp.algo.challenge.enrollment.EnrollmentFold
import dev.fitnessapp.algo.challenge.enrollment.EnrollmentState
import dev.fitnessapp.algo.challenge.enrollment.EventCodec
import dev.fitnessapp.algo.challenge.enrollment.EventPayload
import dev.fitnessapp.algo.challenge.enrollment.EventTypes
import dev.fitnessapp.algo.challenge.enrollment.ImportBlock
import dev.fitnessapp.algo.challenge.enrollment.PastTest
import dev.fitnessapp.algo.challenge.enrollment.PauseTools
import dev.fitnessapp.algo.challenge.enrollment.StateJson
import dev.fitnessapp.algo.challenge.fitexpr.EngineFacts
import dev.fitnessapp.algo.challenge.fitexpr.Value
import dev.fitnessapp.algo.challenge.fitexpr.ValueJson
import dev.fitnessapp.algo.challenge.materialize.MigrationPreview
import dev.fitnessapp.algo.common.Ids
import dev.fitnessapp.algo.core.det.JsonNumbers
import dev.fitnessapp.algo.core.params.ParamView
import dev.fitnessapp.algo.core.registry.SemVer
import dev.fitnessapp.data.db.FitnessDatabase
import dev.fitnessapp.data.db.JsonText
import dev.fitnessapp.data.db.entity.ChallengeEnrollmentEntity
import dev.fitnessapp.data.db.entity.ChallengeEventEntity
import dev.fitnessapp.data.db.entity.ChallengeRuleEventEntity
import dev.fitnessapp.data.outbox.OutboxWriter
import dev.fitnessapp.data.repo.WriteContext
import dev.fitnessapp.data.sync.SyncScheduler
import dev.fitnessapp.data.telemetry.EventDraft
import dev.fitnessapp.data.telemetry.TelemetryWriter
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import java.time.Instant
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import java.util.SortedMap
import java.util.UUID

/** An input event the app writes (CHALLENGE_ENGINE 4.2); facts default to the provider's current snapshot. */
data class ChallengeEventDraft(
    val type: String,
    val payload: EventPayload,
    val occurredAt: Instant,
    val localDate: LocalDate,
    val sourceSessionId: String? = null,
    val sourceWellnessLogId: String? = null,
    val supersedesEventId: String? = null,
    val facts: EngineFacts? = null,
)

/** The folded enrollment as the app sees it: the cached row, its definition and the state. */
class FoldedEnrollment(
    val enrollment: ChallengeEnrollmentEntity,
    val def: CompiledDefinition,
    val state: EnrollmentState,
    internal val lastKey: Pair<Long, String>?,
    internal val eventCount: Int,
) {
    companion object {
        /** A dry-run state on top of [f] (a projection, never stored). */
        fun projected(f: FoldedEnrollment, state: EnrollmentState): FoldedEnrollment = FoldedEnrollment(f.enrollment, f.def, state, f.lastKey, f.eventCount)
    }
}

/** What one write did: the new state, the notifications to show (5.7) and engine warnings. */
class ChallengeOutcome(val folded: FoldedEnrollment, val notifications: List<ChallengeNotification>, val warnings: List<String>)

/** The tick catch-up of 4.6 across open enrollments. */
class CatchUpResult(val absencePromptDue: List<String>, val notifications: List<ChallengeNotification>, val ticks: Int)

/** What [ChallengeRepository.autoUpdate] did for one enrollment (CHALLENGE_ENGINE 4.12, D145). */
sealed interface AutoUpdateResult {
    val enrollmentId: String
    val slug: String
    val title: String
    val fromVersion: String
    val toVersion: String

    /** The enrollment moved to [toVersion]; [notify] when it is `active` (a paused one updates silently). */
    data class Applied(
        override val enrollmentId: String,
        override val slug: String,
        override val title: String,
        override val fromVersion: String,
        override val toVersion: String,
        val notify: Boolean,
        val note: String?,
        val newProposals: List<String>,
        val outcome: ChallengeOutcome,
    ) : AutoUpdateResult

    /** Waits for the next trigger: `session_in_progress` or `absence_prompt`. */
    data class Deferred(
        override val enrollmentId: String,
        override val slug: String,
        override val title: String,
        override val fromVersion: String,
        override val toVersion: String,
        val reason: String,
    ) : AutoUpdateResult

    /** A version this engine cannot apply: `var_map` (the manual Update path stays) or `engine_range`. */
    data class NeedsApp(
        override val enrollmentId: String,
        override val slug: String,
        override val title: String,
        override val fromVersion: String,
        override val toVersion: String,
        val reason: String,
    ) : AutoUpdateResult

    /** The preview or the write failed (for example a preview gone stale); retried at the next trigger. */
    data class Failed(
        override val enrollmentId: String,
        override val slug: String,
        override val title: String,
        override val fromVersion: String,
        override val toVersion: String,
        val errorClass: String,
    ) : AutoUpdateResult
}

/**
 * Challenge storage on the phone (CHALLENGE_ENGINE 4, DATA_MODEL 9.4, 9.7, 11): appends input events to
 * `challenge_events`, folds them with `:algo` into the cached `challenge_enrollments` row, writes the rule audit
 * (`challenge_rule_events`) and queues everything for sync. An event that sorts before the last folded one, an
 * amendment or a retraction, and events pulled from another device trigger a full refold with
 * `fold_generation + 1` (4.11); a refold re-sends no notification whose dedupe key was already sent.
 */
class ChallengeRepository(
    private val db: FitnessDatabase,
    private val outbox: OutboxWriter,
    private val telemetry: TelemetryWriter,
    private val ctx: WriteContext,
    private val scheduler: SyncScheduler,
    private val params: ParamView,
    val library: ChallengeLibrary,
    private val facts: ChallengeFactsProvider,
) {
    private val mutex = Mutex()
    private val cache = LinkedHashMap<String, FoldedEnrollment>()
    private val ecaVersion: String = RuleEngine.ref.version.toString()

    // ------------------------------------------------------------------------------------------ definitions

    /** Stores the bundled definitions locally unless the server copy (same id) is already there (11.10). */
    suspend fun ensureBundled() {
        for ((text, def) in library.bundled) {
            val id = ChallengeLibrary.idOf(def).toString()
            if (db.challengeDefinitions().get(id) == null) db.challengeDefinitions().upsert(library.row(text, def, "bundled"))
        }
    }

    suspend fun definition(definitionId: String): CompiledDefinition {
        val row = requireNotNull(db.challengeDefinitions().get(definitionId)) { "unknown definition $definitionId" }
        return library.compile(row)
    }

    suspend fun definitions(): List<Pair<String, CompiledDefinition>> =
        db.challengeDefinitions().all().filter { it.status == "published" }.mapNotNull { row ->
            runCatching { row.id to library.compile(row) }.getOrNull()
        }

    // ------------------------------------------------------------------------------------------ reads

    fun observeOpen(): Flow<List<ChallengeEnrollmentEntity>> = db.enrollments().observeOpen()
    fun observeAll(): Flow<List<ChallengeEnrollmentEntity>> = db.enrollments().observeAll()

    suspend fun open(): List<ChallengeEnrollmentEntity> = db.enrollments().open()

    /** The current fold of [enrollmentId], refolding from the stored events when the cache is stale. */
    suspend fun folded(enrollmentId: String): FoldedEnrollment = mutex.withLock { load(enrollmentId) }

    // ------------------------------------------------------------------------------------------ writes

    /**
     * Setup wizard Start (10.2): `enrollment.created` plus one `rules.approval_changed` per proposal with the same
     * `occurred_at` base and increasing times, folded at once; then today's ticks.
     */
    suspend fun create(
        definitionId: String,
        enrollmentParams: SortedMap<String, Value>,
        onboard: SortedMap<String, Value>,
        import: ImportBlock?,
        decisions: Map<String, String>,
    ): FoldedEnrollment = mutex.withLock {
        val uid = ctx.requireUser()
        val row = requireNotNull(db.challengeDefinitions().get(definitionId)) { "unknown definition $definitionId" }
        val def = library.compile(row)
        require(db.enrollments().open().none { it.definition_slug == def.slug }) { "an open ${def.slug} enrollment exists" }
        val missing = def.doc.proposals.map { it.id }.filter { it !in decisions }
        require(missing.isEmpty()) { "undecided proposals: $missing" }
        val enrollmentId = ctx.ids.next()
        val now = Instant.ofEpochMilli(ctx.nowMs())
        val today = now.atZone(ctx.zone()).toLocalDate()
        val f = facts.facts(def, null, setupParams = enrollmentParams)
        val created = ChallengeEvent(
            UUID.fromString(ctx.ids.next()), EventTypes.CREATED, now, today,
            EventPayload.Created(UUID.fromString(enrollmentId), enrollmentParams, onboard, import, def.version, def.jcsSha256), f,
        )
        val approvals = def.doc.proposals.mapIndexed { i, p ->
            ChallengeEvent(
                UUID.fromString(ctx.ids.next()), EventTypes.APPROVAL, now.plusMillis(1L + i), today,
                EventPayload.ApprovalChanged(p.id, decisions.getValue(p.id)), f,
            )
        }
        // The creation day's ticks (00:00.002 and later) sort before `enrollment.created`; synthesizing them now and
        // folding everything in (occurred_at, id) order keeps the stored order and the fold order the same (4.3).
        val ticks = EnrollmentFold.catchUp(def, params, EnrollmentFold.create(def, params, created).state, now, ctx.zone(), null).first
        val events = (listOf(created) + approvals + ticks).sortedWith(ChallengeEvent.ORDER)
        val fold = EnrollmentFold.fold(def, params, events)
        val base = ChallengeEnrollmentEntity(
            id = enrollmentId, user_id = uid, client_updated_at = ctx.nextClientMs(), device_id = ctx.device.deviceId(),
            app_version = ctx.appVersion, definition_id = row.id, definition_slug = def.slug, definition_version = def.version,
            definition_jcs_sha256 = def.jcsSha256, engine_version = EngineVersion.ENGINE_VERSION, started_on = today.toString(),
        )
        val revs = revsOf(fold.trail)
        db.withTransaction {
            val enr = enrollmentRow(base, fold.state, 0, events.last().id.toString())
            db.enrollments().upsert(enr)
            outbox.enqueue("challenge_enrollments", enr.id, now.toEpochMilli())
            for (e in events) insertEvent(eventRow(uid, enrollmentId, def, e, dedupeOf(e)), now.toEpochMilli())
            insertAudits(auditRows(uid, enrollmentId, def, fold.audits, revs, 0), now.toEpochMilli())
            cache[enrollmentId] = FoldedEnrollment(enr, def, fold.state, keyOf(events.last()), events.size)
        }
        scheduler.request()
        load(enrollmentId)
    }

    /**
     * Appends one input event. Ticks due before it are folded first (4.6), so an event of today never sorts before
     * today's `day.tick`. An event earlier than the last folded one, or one that supersedes another, refolds.
     */
    suspend fun record(enrollmentId: String, draft: ChallengeEventDraft): ChallengeOutcome = mutex.withLock {
        val now = Instant.ofEpochMilli(ctx.nowMs())
        var f = load(enrollmentId)
        catchUpLocked(f, minOf(now, draft.occurredAt), force = true)
        f = load(enrollmentId)
        val uid = ctx.requireUser()
        val e = ChallengeEvent(
            UUID.fromString(ctx.ids.next()), draft.type, draft.occurredAt.truncatedTo(ChronoUnit.MILLIS), draft.localDate, draft.payload,
            draft.facts ?: facts.facts(f.def, f.state), draft.supersedesEventId?.let(UUID::fromString),
        )
        val row = eventRow(uid, enrollmentId, f.def, e, null, draft.sourceSessionId, draft.sourceWellnessLogId)
        val late = f.lastKey != null && compareKeys(keyOf(e), f.lastKey) < 0
        if (e.supersedesEventId != null || late) {
            db.withTransaction { insertEvent(row, now.toEpochMilli()) }
            val before = f.state.notificationsSent
            val g = refoldLocked(f.enrollment)
            scheduler.request()
            val fresh = g.second.filter { (it.msgKey + "|" + it.scopeKey) !in before }
            return@withLock ChallengeOutcome(g.first, fresh, g.third)
        }
        val step = EnrollmentFold.apply(f.def, params, f.state, e)
        val next = db.withTransaction {
            insertEvent(row, now.toEpochMilli())
            insertAudits(
                auditRows(uid, enrollmentId, f.def, step.audits, mapOf(e.id to (f.state.stateRev to step.state.stateRev)), f.enrollment.fold_generation),
                now.toEpochMilli(),
            )
            val enr = enrollmentRow(f.enrollment, step.state, f.enrollment.fold_generation, e.id.toString())
            db.enrollments().upsert(enr)
            outbox.enqueue("challenge_enrollments", enr.id, now.toEpochMilli())
            FoldedEnrollment(enr, f.def, step.state, keyOf(e), f.eventCount + 1).also { cache[enrollmentId] = it }
        }
        scheduler.request()
        ChallengeOutcome(next, step.notifications, step.warnings)
    }

    /**
     * 4.6: synthesizes and folds the ticks due at [now] for every open enrollment. An enrollment whose last challenge
     * session is at least `absence_prompt_days` ago is left for the absence prompt unless [force].
     */
    suspend fun catchUp(now: Instant = Instant.ofEpochMilli(ctx.nowMs()), force: Boolean = false): CatchUpResult = mutex.withLock {
        if (ctx.userId() == null) return@withLock CatchUpResult(emptyList(), emptyList(), 0)
        val prompts = ArrayList<String>()
        val notes = ArrayList<ChallengeNotification>()
        var ticks = 0
        for (enr in db.enrollments().open()) {
            val f = load(enr.id)
            if (!force && PauseTools.absencePromptDue(f.state, now.atZone(ctx.zone()).toLocalDate(), params)) {
                prompts += enr.id
                continue
            }
            val (n, t) = catchUpLocked(f, now, force = true)
            notes += n
            ticks += t
        }
        if (ticks > 0) scheduler.request()
        CatchUpResult(prompts, notes, ticks)
    }

    // ------------------------------------------------------------------------------------------ definition update

    /**
     * 4.12 (D44): the newest published version of an open enrollment's definition that has a migration from the version
     * it runs ("Update available"), or null.
     */
    suspend fun updateFor(enrollmentId: String): CompiledDefinition? {
        val f = folded(enrollmentId)
        if (f.state.status != EnrollmentState.ACTIVE && f.state.status != EnrollmentState.PAUSED) return null
        return definitions().map { it.second }.filter { EnrollmentFold.migrationOf(f.def, it) != null }.maxByOrNull { SemVer.parse(it.version) }
    }

    /**
     * "Update" in the preview (4.12): writes `definition.migrated` to [to] with the preview's var values and hash; later
     * events fold under [to]. Refused when the enrollment changed after [preview] was made (its state hash differs).
     */
    suspend fun migrate(enrollmentId: String, to: CompiledDefinition, preview: MigrationPreview, source: String = SOURCE_USER): ChallengeOutcome = mutex.withLock {
        val now = Instant.ofEpochMilli(ctx.nowMs())
        val f = load(enrollmentId)
        check(StateJson.hash(f.state) == preview.stateHash && preview.fromVersion == f.def.version && preview.toVersion == to.version) {
            "the enrollment changed after the preview"
        }
        val uid = ctx.requireUser()
        val e = ChallengeEvent(
            UUID.fromString(ctx.ids.next()), EventTypes.MIGRATED, now, now.atZone(ctx.zone()).toLocalDate(),
            EventPayload.Migrated(f.def.version, to.version, to.jcsSha256, preview.varMap, preview.hash, source), facts.facts(f.def, f.state),
        )
        // Read back with the version it moves to (the row's definition_version).
        val row = eventRow(uid, enrollmentId, to, e, null)
        if (f.lastKey != null && compareKeys(keyOf(e), f.lastKey) < 0) {
            db.withTransaction { insertEvent(row, now.toEpochMilli()) }
            val g = refoldLocked(f.enrollment)
            scheduler.request()
            return@withLock ChallengeOutcome(g.first, g.second.filter { (it.msgKey + "|" + it.scopeKey) !in f.state.notificationsSent }, g.third)
        }
        val step = EnrollmentFold.migrate(f.def, to, params, f.state, e)
        val next = db.withTransaction {
            insertEvent(row, now.toEpochMilli())
            insertAudits(
                auditRows(uid, enrollmentId, to, step.audits, mapOf(e.id to (f.state.stateRev to step.state.stateRev)), f.enrollment.fold_generation),
                now.toEpochMilli(),
            )
            val enr = enrollmentRow(f.enrollment, step.state, f.enrollment.fold_generation, e.id.toString())
            db.enrollments().upsert(enr)
            outbox.enqueue("challenge_enrollments", enr.id, now.toEpochMilli())
            FoldedEnrollment(enr, to, step.state, keyOf(e), f.eventCount + 1).also { cache[enrollmentId] = it }
        }
        scheduler.request()
        ChallengeOutcome(next, step.notifications, step.warnings)
    }

    /**
     * D145 (CHALLENGE_ENGINE 4.12): moves every `active` or `paused` enrollment to the newest version [updateFor] offers,
     * without the user, repeating until none is left. The tick catch-up runs first; an enrollment waiting on the
     * absence prompt, or any enrollment while a workout session is in progress ([sessionInProgress]), is deferred to
     * the next trigger. A version whose migration has a non-empty `varMap`, or a newer published version whose engine
     * range excludes this engine, is reported [AutoUpdateResult.NeedsApp]. [preview] makes the same preview as the
     * Update dialog; the write is [migrate] with `source = "auto"`, so a preview that went stale is refused and retried.
     */
    suspend fun autoUpdate(
        sessionInProgress: Boolean,
        preview: suspend (FoldedEnrollment, CompiledDefinition) -> MigrationPreview,
    ): List<AutoUpdateResult> {
        if (ctx.userId() == null) return emptyList()
        val prompts = catchUp().absencePromptDue.toSet()
        val out = ArrayList<AutoUpdateResult>()
        for (enr in open()) {
            var steps = 0
            while (steps++ < MAX_AUTO_UPDATE_STEPS) {
                val f = folded(enr.id)
                if (f.state.status != EnrollmentState.ACTIVE && f.state.status != EnrollmentState.PAUSED) break
                val to = updateFor(enr.id)
                if (to == null) {
                    newerNeedingApp(f)?.let { out += it }
                    break
                }
                suspend fun <T : AutoUpdateResult> logged(r: T): T = r.also { autoUpdateEvent(it) }
                val title = to.doc.title["en"] ?: to.slug
                val varMap = (EnrollmentFold.migrationOf(f.def, to)?.get("varMap") as? JsonObject).orEmpty()
                if (varMap.isNotEmpty()) {
                    out += logged(AutoUpdateResult.NeedsApp(enr.id, to.slug, title, f.def.version, to.version, "var_map"))
                    break
                }
                val wait = when {
                    sessionInProgress -> "session_in_progress"
                    enr.id in prompts -> "absence_prompt"
                    else -> null
                }
                if (wait != null) {
                    out += logged(AutoUpdateResult.Deferred(enr.id, to.slug, title, f.def.version, to.version, wait))
                    break
                }
                val result = runCatching {
                    val p = preview(f, to)
                    val o = migrate(enr.id, to, p, SOURCE_AUTO)
                    val note = (to.doc.migrations[f.def.version] as? JsonObject)?.get("notes")?.let { (it as? JsonPrimitive)?.contentOrNull }
                    AutoUpdateResult.Applied(
                        enr.id, to.slug, title, f.def.version, to.version, o.folded.state.status == EnrollmentState.ACTIVE, note, p.newProposals, o,
                    )
                }.getOrElse { e -> AutoUpdateResult.Failed(enr.id, to.slug, title, f.def.version, to.version, e::class.simpleName ?: "unknown") }
                out += logged(result)
                if (result !is AutoUpdateResult.Applied) break
            }
        }
        return out
    }

    /** The newest published version of [f]'s slug, newer than the running one, that this engine cannot load (D145). */
    private suspend fun newerNeedingApp(f: FoldedEnrollment): AutoUpdateResult.NeedsApp? {
        val engine = SemVer.parse(EngineVersion.ENGINE_VERSION)
        val running = SemVer.parse(f.def.version)
        val row = db.challengeDefinitions().all()
            .filter { it.status == "published" && it.slug == f.def.slug && SemVer.parse(it.version) > running }
            .filter { r -> runCatching { SemverRange.parse(r.engine_range) }.getOrNull()?.contains(engine) != true }
            .maxByOrNull { SemVer.parse(it.version) } ?: return null
        return AutoUpdateResult.NeedsApp(f.enrollment.id, row.slug, row.title_en, f.def.version, row.version, "engine_range")
            .also { autoUpdateEvent(it) }
    }

    /** Versions already reported this process, so a deferral or a needed app is logged once, not at every sync. */
    private val reported = HashSet<String>()

    private suspend fun autoUpdateEvent(r: AutoUpdateResult) {
        val (outcome, reason) = when (r) {
            is AutoUpdateResult.Applied -> "applied" to null
            is AutoUpdateResult.Deferred -> "deferred" to r.reason
            is AutoUpdateResult.NeedsApp -> "needs_app" to r.reason
            is AutoUpdateResult.Failed -> "failed" to r.errorClass
        }
        if (r !is AutoUpdateResult.Applied && !reported.add("${r.enrollmentId}|${r.toVersion}|$outcome|$reason")) return
        runCatching {
            telemetry.write(
                EventDraft(
                    type = "challenge_definition_auto_update", entityType = "enrollment", entityId = r.enrollmentId,
                    payload = listOfNotNull(
                        "enrollment_id" to JsonPrimitive(r.enrollmentId), "from_version" to JsonPrimitive(r.fromVersion),
                        "to_version" to JsonPrimitive(r.toVersion), "outcome" to JsonPrimitive(outcome), reason?.let { "reason" to JsonPrimitive(it) },
                    ).toMap(),
                ),
            )
        }
    }

    /**
     * D48: corrects the imported earlier tests with a second `enrollment.created` that supersedes the original and differs
     * from it only in `import.pastTests`; the refold folds the creation with [pastTests].
     */
    suspend fun amendImportedTests(enrollmentId: String, pastTests: List<PastTest>): ChallengeOutcome {
        val original = mutex.withLock {
            val enr = requireNotNull(db.enrollments().get(enrollmentId)) { "unknown enrollment $enrollmentId" }
            val rows = db.challengeEvents().forEnrollment(enrollmentId)
            // The rows come in (occurred_at, id) order.
            val row = rows.firstOrNull { it.event_type == EventTypes.CREATED && it.supersedes_event_id == null }
            decode(versions(enr, rows).getValue(requireNotNull(row) { "no enrollment.created event" }.definition_version), row)
        }
        val p = original.payload as EventPayload.Created
        val imp = requireNotNull(p.import) { "the enrollment was not imported" }
        val now = Instant.ofEpochMilli(ctx.nowMs())
        val draft = ChallengeEventDraft(
            EventTypes.CREATED, p.copy(import = imp.copy(pastTests = pastTests)), now, now.atZone(ctx.zone()).toLocalDate(),
            supersedesEventId = original.id.toString(),
        )
        return record(enrollmentId, draft)
    }

    /** After a sync pull: refolds every enrollment whose stored events no longer match its cached fold (4.11). */
    suspend fun reconcile() = mutex.withLock {
        cache.clear()
        for (enr in db.enrollments().open()) load(enr.id)
    }

    // ------------------------------------------------------------------------------------------ fold plumbing

    private fun keyOf(e: ChallengeEvent): Pair<Long, String> = e.occurredAt.toEpochMilli() to e.id.toString()

    private fun compareKeys(a: Pair<Long, String>, b: Pair<Long, String>): Int =
        compareValuesBy(a, b, { it.first }, { it.second })

    /** The cached fold, or a fold of the stored events; a fold that differs from the stored row becomes a new generation. */
    private suspend fun load(enrollmentId: String): FoldedEnrollment {
        val enr = requireNotNull(db.enrollments().get(enrollmentId)) { "unknown enrollment $enrollmentId" }
        cache[enrollmentId]?.let { c -> if (c.enrollment.state_rev == enr.state_rev && c.enrollment.fold_generation == enr.fold_generation) return c }
        val rows = db.challengeEvents().forEnrollment(enrollmentId)
        val defs = versions(enr, rows)
        val events = rows.map { decode(defs.getValue(it.definition_version), it) }
        val fold = EnrollmentFold.fold(defs, params, events)
        val last = events.lastOrNull()
        val fresh = enr.state_hash == StateJson.hash(fold.state) && enr.last_folded_event_id == last?.id?.toString()
        if (!fresh) return refoldLocked(enr).first
        return FoldedEnrollment(enr, fold.def, fold.state, last?.let(::keyOf), events.size).also { cache[enrollmentId] = it }
    }

    /**
     * Every definition version the enrollment's events were written under (4.12: each row carries its version), by
     * version. A row is read with its own version, so a `definition.migrated` row is read with the version it moves to.
     */
    private suspend fun versions(enr: ChallengeEnrollmentEntity, rows: List<ChallengeEventEntity>): Map<String, CompiledDefinition> =
        (rows.map { it.definition_version } + enr.definition_version).distinct().associateWith { v ->
            definition(ChallengeLibrary.idOf(enr.definition_slug, v).toString())
        }

    /** Full refold with `fold_generation + 1`: new audit rows for the generation, the row updated (4.11). */
    private suspend fun refoldLocked(enr: ChallengeEnrollmentEntity): Triple<FoldedEnrollment, List<ChallengeNotification>, List<String>> {
        val uid = enr.user_id
        val rows = db.challengeEvents().forEnrollment(enr.id)
        val defs = versions(enr, rows)
        val events = rows.map { decode(defs.getValue(it.definition_version), it) }
        val fold = EnrollmentFold.fold(defs, params, events)
        // An audit row carries the version its event folded under.
        val versionOf = fold.trail.associate { (e, s) -> e.id to s.definitionVersion }
        val generation = enr.fold_generation + 1
        val now = ctx.nowMs()
        val revs = revsOf(fold.trail)
        val next = db.withTransaction {
            for ((v, audits) in fold.audits.groupBy { versionOf[it.eventId] ?: fold.def.version }) {
                insertAudits(auditRows(uid, enr.id, defs.getValue(v), audits, revs, generation), now)
            }
            val row = enrollmentRow(enr, fold.state, generation, events.lastOrNull()?.id?.toString())
            db.enrollments().upsert(row)
            outbox.enqueue("challenge_enrollments", row.id, now)
            FoldedEnrollment(row, fold.def, fold.state, events.lastOrNull()?.let(::keyOf), events.size).also { cache[enr.id] = it }
        }
        return Triple(next, fold.notifications, fold.warnings)
    }

    /** Synthesizes and folds the due ticks of one enrollment; returns their notifications and the number of day ticks. */
    private suspend fun catchUpLocked(f: FoldedEnrollment, now: Instant, force: Boolean): Pair<List<ChallengeNotification>, Int> {
        if (!force) return emptyList<ChallengeNotification>() to 0
        val (events, steps) = EnrollmentFold.catchUp(f.def, params, f.state, now, ctx.zone(), null)
        if (events.isEmpty()) return emptyList<ChallengeNotification>() to 0
        val uid = f.enrollment.user_id
        val nowMs = ctx.nowMs()
        var ignored = false
        val notes = steps.flatMap { it.notifications }
        db.withTransaction {
            var state = f.state
            for ((e, step) in events.zip(steps)) {
                if (!insertEvent(eventRow(uid, f.enrollment.id, f.def, e, dedupeOf(e)), nowMs)) ignored = true
                insertAudits(auditRows(uid, f.enrollment.id, f.def, step.audits, mapOf(e.id to (state.stateRev to step.state.stateRev)), f.enrollment.fold_generation), nowMs)
                state = step.state
            }
            val row = enrollmentRow(f.enrollment, state, f.enrollment.fold_generation, events.last().id.toString())
            db.enrollments().upsert(row)
            outbox.enqueue("challenge_enrollments", row.id, nowMs)
            cache[f.enrollment.id] = FoldedEnrollment(row, f.def, state, keyOf(events.last()), f.eventCount + events.size)
            val dayTicks = events.filter { it.type == EventTypes.DAY_TICK }
            if (dayTicks.size > 1) {
                telemetry.write(
                    EventDraft(
                        type = "tick_catchup", entityType = "enrollment", entityId = f.enrollment.id,
                        payload = mapOf(
                            "enrollment_id" to JsonPrimitive(f.enrollment.id),
                            "from_date" to JsonPrimitive(dayTicks.first().localDate.toString()),
                            "to_date" to JsonPrimitive(dayTicks.last().localDate.toString()),
                            "ticks" to JsonNumbers.int(dayTicks.size.toLong()),
                        ),
                    ),
                )
            }
        }
        // Another device synthesized some of these ticks first: fold the stored events instead.
        if (ignored) refoldLocked(db.enrollments().get(f.enrollment.id)!!)
        return notes to events.count { it.type == EventTypes.DAY_TICK }
    }

    private fun dedupeOf(e: ChallengeEvent): String? = when (val p = e.payload) {
        is EventPayload.DayTick -> "day.tick:${p.date}"
        is EventPayload.TestDue -> "test.due:${p.date}"
        is EventPayload.WeekBoundary -> "${e.type}:${p.isoWeek}"
        else -> null
    }

    private fun revsOf(trail: List<Pair<ChallengeEvent, EnrollmentState>>): Map<UUID, Pair<Int, Int>> {
        val out = LinkedHashMap<UUID, Pair<Int, Int>>()
        var before = 0
        for ((e, s) in trail) {
            out[e.id] = before to s.stateRev
            before = s.stateRev
        }
        return out
    }

    private fun decode(def: CompiledDefinition, r: ChallengeEventEntity): ChallengeEvent = EventCodec.decode(
        def, UUID.fromString(r.id), r.event_type, Instant.ofEpochMilli(r.occurred_at), LocalDate.parse(r.local_date),
        Json.parseToJsonElement(r.payload).jsonObject, r.supersedes_event_id?.let(UUID::fromString),
    )

    private fun eventRow(
        uid: String,
        enrollmentId: String,
        def: CompiledDefinition,
        e: ChallengeEvent,
        dedupe: String?,
        sourceSession: String? = null,
        sourceWellness: String? = null,
    ) = ChallengeEventEntity(
        id = e.id.toString(), user_id = uid, device_id = ctx.device.deviceId(), app_version = ctx.appVersion,
        enrollment_id = enrollmentId, event_type = e.type, occurred_at = e.occurredAt.toEpochMilli(), local_date = e.localDate.toString(),
        dedupe_key = dedupe, payload = JsonText.canonical(EventCodec.encode(def, e)), source_session_id = sourceSession,
        source_wellness_log_id = sourceWellness, supersedes_event_id = e.supersedesEventId?.toString(),
        definition_version = def.version, definition_jcs_sha256 = def.jcsSha256, engine_version = EngineVersion.ENGINE_VERSION,
    )

    /** False when the row was already there (same id or dedupe key). */
    private suspend fun insertEvent(row: ChallengeEventEntity, nowMs: Long): Boolean {
        val inserted = db.challengeEvents().insertIgnore(row) != -1L
        if (inserted) outbox.enqueue("challenge_events", row.id, nowMs)
        return inserted
    }

    private suspend fun insertAudits(rows: List<ChallengeRuleEventEntity>, nowMs: Long) {
        if (rows.isEmpty()) return
        val results = db.ruleEvents().insertIgnore(rows)
        rows.zip(results).filter { it.second != -1L }.forEach { outbox.enqueue("challenge_rule_events", it.first.id, nowMs) }
    }

    private fun auditRows(
        uid: String,
        enrollmentId: String,
        def: CompiledDefinition,
        audits: List<AuditRow>,
        revs: Map<UUID, Pair<Int, Int>>,
        generation: Int,
    ): List<ChallengeRuleEventEntity> = audits.map { a ->
        val (before, after) = revs[a.eventId] ?: (0 to 0)
        ChallengeRuleEventEntity(
            id = Ids.fitness("challenge_rule_events:${a.evaluationId}:${a.ruleId}:$generation").toString(),
            user_id = uid, device_id = ctx.device.deviceId(), app_version = ctx.appVersion, enrollment_id = enrollmentId,
            challenge_event_id = a.eventId.toString(), evaluation_id = a.evaluationId.toString(), fold_generation = generation,
            rule_id = a.ruleId, rule_tag = a.ruleTag, proposal_id = a.proposalId, rule_decision = a.ruleDecision, stage = a.stage,
            prio = a.prio, outcome = a.outcome.code, cond_value = a.condValue, eval_error = a.evalError?.take(MAX_EVAL_ERROR),
            bindings = JsonText.canonical(JsonObject(a.bindings.mapValues { JsonPrimitive(it.value) })),
            proposals = JsonText.canonical(
                JsonArray(
                    a.writes.map { w ->
                        JsonObject(
                            listOfNotNull(
                                "target" to JsonPrimitive(w.target), "old" to (w.old?.let(::JsonPrimitive) ?: JsonNull), "new" to JsonPrimitive(w.new),
                                "outcome" to JsonPrimitive(w.outcome.code), w.suppressedBy?.let { "suppressed_by" to JsonPrimitive(it) },
                                w.notes.takeIf { it.isNotEmpty() }?.let { n -> "notes" to JsonArray(n.map(::JsonPrimitive)) },
                            ).toMap(),
                        )
                    },
                ),
            ),
            applied = JsonText.canonical(
                JsonObject(
                    a.writes.filter { it.outcome == Outcome.APPLIED }.associate { w ->
                        w.target to JsonObject(mapOf("old" to (w.old?.let(::JsonPrimitive) ?: JsonNull), "new" to JsonPrimitive(w.new)))
                    },
                ),
            ),
            suppressed_by = a.suppressedBy, state_rev_before = before, state_rev_after = after, state_hash_before = a.stateHashBefore,
            state_hash_after = a.stateHashAfter, cascade_depth = a.cascadeDepth, derived_event_type = a.derivedEventType,
            definition_slug = def.slug, definition_version = def.version, definition_jcs_sha256 = def.jcsSha256,
            module_version = ecaVersion, engine_version = EngineVersion.ENGINE_VERSION,
        )
    }

    private fun enrollmentRow(base: ChallengeEnrollmentEntity, s: EnrollmentState, generation: Int, lastEventId: String?): ChallengeEnrollmentEntity {
        val now = ctx.nowMs()
        fun json(m: Map<String, JsonElement>) = JsonText.canonical(JsonObject(m))
        return base.copy(
            client_updated_at = ctx.nextClientMs(),
            // 4.12: after `definition.migrated` the row points at the version the state folds under.
            definition_id = ChallengeLibrary.idOf(base.definition_slug, s.definitionVersion).toString(),
            definition_version = s.definitionVersion, definition_jcs_sha256 = s.definitionSha,
            status = s.status, mode = s.mode, phase = s.phase, block_index = s.block.index, block_week = s.block.week, week_ordinal = s.weekOrdinal,
            params = json(s.params.mapValues { ValueJson.encode(it.value) }),
            rule_decisions = json(s.proposalDecisions.mapValues { JsonPrimitive(it.value.decision) }),
            state = JsonText.canonical(StateJson.encode(s)), state_rev = s.stateRev, state_hash = StateJson.hash(s),
            fold_generation = generation, last_folded_event_id = lastEventId, engine_version = EngineVersion.ENGINE_VERSION,
            paused_at = if (s.status == EnrollmentState.PAUSED) base.paused_at ?: now else null,
            completed_at = if (s.status == EnrollmentState.COMPLETED) base.completed_at ?: now else null,
            abandoned_at = if (s.status == EnrollmentState.ABANDONED) base.abandoned_at ?: now else null,
        )
    }

    companion object {
        /** DATA_MODEL 9.7.2: `eval_error` length <= 500. */
        private const val MAX_EVAL_ERROR = 500

        /** `definition.migrated.source` (D145). */
        const val SOURCE_AUTO = "auto"
        const val SOURCE_USER = "user"

        /** A chain of versions longer than this is finished at the next trigger. */
        private const val MAX_AUTO_UPDATE_STEPS = 20
    }
}
