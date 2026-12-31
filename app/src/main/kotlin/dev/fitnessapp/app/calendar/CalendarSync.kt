package dev.fitnessapp.app.calendar

import android.Manifest
import android.content.pm.PackageManager
import android.database.ContentObserver
import android.os.Handler
import android.os.Looper
import android.provider.CalendarContract
import android.util.Log
import androidx.core.content.ContextCompat
import dev.fitnessapp.algo.challenge.calendar.CalendarLink
import dev.fitnessapp.algo.challenge.calendar.EnrollmentViews
import dev.fitnessapp.algo.challenge.calendar.SlotMatcher
import dev.fitnessapp.algo.challenge.calendar.WriteOp
import dev.fitnessapp.algo.challenge.calendar.WritePlan
import dev.fitnessapp.algo.challenge.calendar.WritePlanInput
import dev.fitnessapp.algo.challenge.calendar.WritePlanner
import dev.fitnessapp.algo.challenge.calendar.WritePrompt
import dev.fitnessapp.algo.challenge.enrollment.EnrollmentState
import dev.fitnessapp.algo.challenge.materialize.MaterializeInput
import dev.fitnessapp.algo.challenge.materialize.Materializer
import dev.fitnessapp.algo.challenge.plan.WeekPlanner
import dev.fitnessapp.algo.core.calendar.Anchor
import dev.fitnessapp.algo.core.calendar.AnchorKind
import dev.fitnessapp.algo.core.calendar.CalendarClassification
import dev.fitnessapp.algo.core.calendar.CalendarClassifier
import dev.fitnessapp.algo.core.calendar.CalendarInstance
import dev.fitnessapp.algo.core.calendar.CalendarKeys
import dev.fitnessapp.algo.core.calendar.ClassifyContext
import dev.fitnessapp.algo.core.calendar.Marker
import dev.fitnessapp.algo.core.calendar.OpeningHours
import dev.fitnessapp.algo.core.calendar.SlotKey
import dev.fitnessapp.algo.core.clock.Week
import dev.fitnessapp.algo.planning.weekplan.PlanIt
import dev.fitnessapp.algo.planning.weekplan.PlanItem
import dev.fitnessapp.app.AppContainer
import dev.fitnessapp.app.BuildConfig
import dev.fitnessapp.app.together.PlannedVisit
import dev.fitnessapp.app.together.VisitAnchors
import dev.fitnessapp.app.together.VisitView
import dev.fitnessapp.app.ui.challenges.ChallengeLines
import dev.fitnessapp.app.ui.challenges.ChallengeWeek
import dev.fitnessapp.data.calendar.CalendarRepository
import dev.fitnessapp.data.challenge.FoldedEnrollment
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime

/** A prompt with the enrollment it belongs to. */
data class CalendarPrompt(val enrollmentId: String, val prompt: WritePrompt)

/** What the calendar screens show (UX 15.6, 16.11, the dashboard's This week row; D39). */
data class CalendarSnapshot(
    /** `ok`, `permission_denied`, `calendar_unavailable` or `off` (reading switched off in the profile). */
    val status: String = "off",
    val canWrite: Boolean = false,
    val calendars: List<ProviderCalendar> = emptyList(),
    val primary: ProviderCalendar? = null,
    /** More than one candidate and none chosen: the user must pick (16.3). */
    val needsPick: Boolean = false,
    val testCalendar: ProviderCalendar? = null,
    val readIds: List<Long> = emptyList(),
    val target: WriteTarget? = null,
    /** Why the plan is shown but not executed: `no_permission`, `no_target`, `off`, `sandbox`, or null. */
    val writeOff: String? = null,
    /** What the week is planned around: the calendar's events with the agreed [visits] in their place (D172). */
    val anchors: List<Anchor> = emptyList(),
    /** The calendar's own events as they were classified. */
    val events: List<Anchor> = emptyList(),
    /** The same without the app's events of the [visits], next to which another gym event of that day counts as a duplicate. */
    val otherEvents: List<Anchor> = emptyList(),
    /** The agreed visits with friends, also when there is no calendar. */
    val visits: List<PlannedVisit> = emptyList(),
    val instances: Map<String, CalendarInstance> = emptyMap(),
    val prompts: List<CalendarPrompt> = emptyList(),
    /** Ops computed but not executed (writes off or refused). */
    val pending: List<WriteOp> = emptyList(),
    val links: List<CalendarLink> = emptyList(),
    val refreshedAt: Instant? = null,
    val error: String? = null,
)

/**
 * `CalendarSyncController` (ANDROID 16): reads the selected calendars, classifies the window with `calendar.classify`,
 * stores the result, builds each enrollment's write plan with `challenge.calendar` and lets [CalendarWriteExecutor] apply
 * it. Runs at app start, on a debounced provider change, in the daily maintenance and after challenge changes. Writes go
 * to the device-only test calendar until the user allows real writes (D39, ANDROID 16.10); the sandbox build never
 * writes to a real calendar (F27).
 */
class CalendarSync(private val c: AppContainer) {
    private val gateway = CalendarProviderGateway(c.appContext)
    private val executor = CalendarWriteExecutor(gateway) { BuildConfig.USER_CALENDAR_WRITES_ENABLED && c.settings.calendarRealWrites }
    val repo: CalendarRepository by lazy { CalendarRepository(c.db, c.outbox, c.telemetry, c.writeContext, c.syncScheduler) }
    private val mutex = Mutex()
    private val _snapshot = MutableStateFlow(CalendarSnapshot())
    val snapshot: StateFlow<CalendarSnapshot> = _snapshot
    private var observer: ContentObserver? = null
    private var pendingRefresh: Job? = null

    /** What the calendar itself says; [snapshot] is this with [visits] in it. */
    private var plain = CalendarSnapshot()
    private var visits: List<PlannedVisit> = emptyList()

    /** What each unedited "Plan it" event should show, by marker line (D82 (4)); filled by [offerGeneral]. */
    @Volatile private var generalDesired: Map<String, PlanIt.Desired> = emptyMap()

    /** The same for the events of visits with friends; filled by [offerVisits]. */
    @Volatile private var visitDesired: Map<String, PlanIt.Desired> = emptyMap()

    /** A null keeps that half as it is; as default values they would be read before the lock is taken. */
    @Synchronized
    private fun publish(plain: CalendarSnapshot? = null, visits: List<PlannedVisit>? = null) {
        val calendar = plain ?: this.plain
        val agreed = visits ?: this.visits
        this.plain = calendar
        this.visits = agreed
        _snapshot.value = calendar.copy(anchors = VisitAnchors.merge(calendar.otherEvents, agreed, ChallengeWeek.ZONE), visits = agreed)
    }

    /** The agreed visits, which every planner reads from now on. Through `VisitSync.show`, which reads them in order. */
    @Synchronized
    fun setVisits(agreed: List<PlannedVisit>) {
        if (agreed == visits) return
        val over = visits.any { v -> agreed.none { it.id == v.id } }
        publish(visits = agreed)
        // The event of a visit that is over is an event like any other again.
        if (over) requestRefresh("visit", 0)
    }

    /** The agreed visits, or as [view] changes them. */
    fun visits(view: VisitView?): List<PlannedVisit> = snapshot.value.visits.let { all ->
        if (view == null) all else all.filter { it.id != view.id } + listOfNotNull(view.visit)
    }

    /** What the week is planned around, or as [view] changes it. */
    fun anchors(view: VisitView?): List<Anchor> =
        if (view == null) snapshot.value.anchors else VisitAnchors.merge(snapshot.value.otherEvents, visits(view), ChallengeWeek.ZONE)

    fun canRead(): Boolean = granted(Manifest.permission.READ_CALENDAR)
    fun canWrite(): Boolean = granted(Manifest.permission.WRITE_CALENDAR)
    private fun granted(p: String) = ContextCompat.checkSelfPermission(c.appContext, p) == PackageManager.PERMISSION_GRANTED

    /** Registers the provider observer (debounced, ANDROID 16.4) while the process lives. */
    fun start() {
        if (observer != null || !canRead()) return
        val o = object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean) = requestRefresh("observer")
        }
        runCatching { c.appContext.contentResolver.registerContentObserver(CalendarContract.CONTENT_URI, true, o) }
            .onSuccess { observer = o }
    }

    fun requestRefresh(cause: String, delayMs: Long = DEBOUNCE_MS) {
        pendingRefresh?.cancel()
        // Only the wait is cancelled by a newer request; a refresh that started runs to the end (its writes and links
        // belong together), because it runs in its own job.
        pendingRefresh = c.appScope.launch {
            delay(delayMs)
            c.appScope.launch { refresh(cause) }
        }
    }

    /** One full refresh. Never throws; a provider failure becomes degraded mode (16.2). */
    suspend fun refresh(cause: String) = mutex.withLock {
        try {
            refreshLocked(cause)
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: SecurityException) {
            degraded("permission")
        } catch (e: Exception) {
            Log.w(TAG, "calendar refresh failed", e)
            degraded("provider_error", e.message)
        }
    }

    private suspend fun degraded(reason: String, message: String? = null) {
        publish(CalendarSnapshot(status = if (reason == "permission") CalendarClassification.PERMISSION_DENIED else CalendarClassification.UNAVAILABLE, error = message))
        if (c.settings.calendarUnavailableReason != reason) {
            c.settings.calendarUnavailableReason = reason
            // Logging must not turn degraded mode into a crash (no account yet, storage not ready).
            runCatching { repo.log("calendar_unavailable", mapOf("reason" to reason)) }
        }
    }

    private suspend fun refreshLocked(cause: String) {
        // The events of a visit are written from what was agreed, so the visits come first.
        val agreed = c.visitSync.show()
        val profile = c.profiles.get()
        if (profile?.calendar_read_enabled == false) {
            publish(CalendarSnapshot(status = "off"))
            return
        }
        if (!canRead()) return degraded("permission")
        start()
        c.settings.calendarUnavailableReason = null
        val now = c.clock.now()
        val zone = ChallengeWeek.ZONE
        val monday = Week.isoWeekStart(Week.localDate(now, zone))
        val from = Week.atLocal(monday.minusDays(WINDOW_BACK_DAYS), LocalTime.MIDNIGHT, zone)
        val to = Week.atLocal(monday.plusDays(WINDOW_AHEAD_DAYS), LocalTime.MIDNIGHT, zone)

        val calendars = gateway.calendars()
        val (primary, needsPick) = primaryOf(calendars)
        val test = calendars.firstOrNull { it.isTestCalendar }
        val extras = c.settings.calendarExtraIdentities
        val read = calendars.filter { cal ->
            cal == primary || cal == test || (cal.identity in extras && !TODOIST.containsMatchIn(cal.displayName))
        }
        val readIds = read.map { it.id }
        val writeToTest = !BuildConfig.USER_CALENDAR_WRITES_ENABLED || !c.settings.calendarRealWrites
        val targetCal = if (writeToTest) test else primary
        val target = targetCal?.let { WriteTarget(it.id, it.accessLevel, it.isTestCalendar, identityHash(it)) }
        val writeOff = when {
            !canWrite() -> "no_permission"
            profile?.calendar_write_enabled == false -> "off"
            target == null -> if (writeToTest) "sandbox" else "no_target"
            else -> null
        }

        val raw = gateway.instances(readIds, from.toEpochMilli(), to.toEpochMilli())
        val byId = calendars.associateBy { it.id }
        val instances = raw.map { r ->
            val cal = byId.getValue(r.calendarId)
            val eventKey = r.eventSyncId ?: r.eventId.toString()
            val calKey = cal.syncId ?: cal.id.toString()
            CalendarInstance(
                instanceKey = CalendarKeys.instanceKey(cal.accountType, cal.accountName, calKey, eventKey, r.begin),
                seriesKey = CalendarKeys.seriesKey(cal.accountType, cal.accountName, calKey, eventKey),
                eventId = r.eventId, calendarId = r.calendarId, calendarName = cal.displayName,
                calendarWritable = target != null && cal.id == target.calendarId,
                beginUtc = Instant.ofEpochMilli(r.begin), endUtc = Instant.ofEpochMilli(maxOf(r.end, r.begin)), allDay = r.allDay,
                title = r.title, description = r.description, location = r.location, status = CalendarProviderGateway.status(r.status),
                declined = r.selfAttendeeStatus == CalendarContract.Attendees.ATTENDEE_STATUS_DECLINED,
                availabilityFree = r.availability == CalendarContract.Events.AVAILABILITY_FREE,
            )
        }

        val gym = c.equipment.defaultGym()
        val hours = openingHours(gym?.opening_hours)
        val enrollments = c.challenges.open().mapNotNull { e -> runCatching { c.challenges.folded(e.id) }.getOrNull() }
        val active = enrollments.filter { it.state.status == EnrollmentState.ACTIVE }
        val views = active.map { f ->
            val facts = c.challengeFacts.facts(f.def, f.state)
            EnrollmentViews.of(f.enrollment.id, f.def, c.params, f.state, facts, listOf(monday.minusWeeks(1), monday, monday.plusWeeks(1)), hours)
        }
        val ctx = ClassifyContext(
            now = now, zone = zone, allowlist = readIds.toSet(),
            ignoreCalendarNamePatterns = profile?.calendar_ignore_name_patterns ?: listOf("(?i)todoist"),
            ignoreAllDay = profile?.calendar_ignore_all_day ?: true,
            // D154: only the gym's own keywords; a gym without keywords gives no location evidence.
            gymLocationKeywords = gym?.location_keywords.orEmpty(),
            enrollments = views, overrides = repo.overrides(c.settings.calendarSeriesOverrides),
            catalogNames = c.catalog.doc.exercises.flatMap { listOfNotNull(it.nameEn, it.nameNl) + it.aliases },
        )
        val cls = CalendarClassifier.classify(instances, ctx, c.params, SlotMatcher.matching(c.params, zone))
        val (anchors, planned) = plannedTypes(cls.anchors)
        val ofVisits = agreed.mapNotNull { v -> c.visitSync.uuid(v.id) }.toSet()
        val besides = instances.filterNot { Marker.ofDescription(it.description)?.uuid in ofVisits }
        val otherEvents = if (besides.size == instances.size) anchors
        else plannedTypes(CalendarClassifier.classify(besides, ctx, c.params, SlotMatcher.matching(c.params, zone)).anchors).first
        val identities = read.associate { it.id to identityHash(it) }
        repo.storeRefresh(instances, identities, anchors, from.toEpochMilli(), to.toEpochMilli(), planned)
        // C35: finished sessions of last week and this week link to the event on their day (within 3 h).
        val finished = (c.db.sessions().finishedInIsoWeek(Week.isoWeek(monday.minusWeeks(1))) + c.db.sessions().finishedInIsoWeek(Week.isoWeek(monday)))
            .filter { it.habit_id == null && it.started_at != null && it.deleted_at == null }
        for (s in finished) {
            val a = CalendarClassifier.linkSession(Instant.ofEpochMilli(s.started_at!!), s.challenge_slot, anchors, zone, c.params) ?: continue
            repo.linkSession(a.instanceKey, s.id)
        }
        // The planner of every screen reads these anchors from now on.
        publish(plain.copy(status = CalendarClassification.OK, events = anchors, otherEvents = otherEvents))

        // Write-back per enrollment that has events or links (an abandoned one still removes its future events).
        val links = repo.links()
        val ids = (enrollments.map { it.enrollment.id } + links.map { it.markerUuid }).distinct().sorted()
        val prompts = ArrayList<CalendarPrompt>()
        val pending = ArrayList<WriteOp>()
        var anyWritten = false
        val updatedKeys = sortedSetOf<String>()
        val eventCalendar = instances.associate { it.eventId to it.calendarId }
        for (id in ids) {
            val f = enrollments.firstOrNull { it.enrollment.id == id }
            val slug = f?.def?.slug ?: links.firstNotNullOfOrNull { l -> (SlotKey.parse(l.slotKey) as? SlotKey.Challenge)?.slug?.takeIf { l.markerUuid == id } } ?: continue
            val wb = f?.def?.doc?.calendar?.writeBack
            if (wb != null && wb.mode != "auto") continue
            val desired = if (f != null && f.state.status == EnrollmentState.ACTIVE) desiredOf(f, now, gym?.name) else emptyList()
            val horizon = (0 until (wb?.horizonIsoWeeks ?: HORIZON)).map { Week.isoWeek(monday.plusWeeks(it.toLong())) }
            val done = c.db.sessions().finishedInIsoWeek(Week.isoWeek(monday)).filter { it.enrollment_id == id && it.challenge_slot != null }
                .map { "${Week.isoWeek(LocalDate.parse(it.local_date))}/${it.challenge_slot}" }.toSet()
            val input = WritePlanInput(
                id, slug, f?.def?.doc?.structure?.block?.testSlot ?: "TEST", now, zone, from, to, horizon, desired, done,
                instances, anchors, links, wb?.humanLine?.get("en") ?: HUMAN_LINE,
            )
            val plan = WritePlanner.plan(input)
            prompts += plan.prompts.map { CalendarPrompt(id, it) }
            var applied = WritePlan(emptyList(), emptyList(), plan.linkChanges)
            var inserted: Map<String, Long> = emptyMap()
            if (writeOff == null && target != null && plan.ops.isNotEmpty()) {
                val r = executor.execute(plan.ops, target, eventCalendar, now, zone, gym?.name)
                logResult(r, plan, cause)
                pending += r.refused.map { it.first }
                if (r.failure != null) {
                    pending += plan.ops
                } else {
                    anyWritten = anyWritten || r.applied.isNotEmpty()
                    applied = WritePlan(r.applied, emptyList(), plan.linkChanges + r.markerMissing.mapNotNull { releasedLink(it, links) })
                    updatedKeys += r.applied.filterIsInstance<WriteOp.Update>().map { it.marker.slotKey }
                    inserted = r.insertedIds
                }
            } else {
                pending += plan.ops
            }
            if (applied.ops.isNotEmpty() || applied.linkChanges.isNotEmpty()) saveLinks(id, links, applied, inserted, target, instances, input.testSlot)
        }

        // D82 (4): "Plan it" events are reconciled on every refresh and follow the plan while the user has not edited them.
        val general = links.filter { it.kind == PlanIt.KIND }
        val gp = PlanIt.updates(PlanIt.UpdateInput(now, from, to, general, instances, generalDesired + visitDesired, HUMAN_LINE))
        var gApplied = WritePlan(emptyList(), emptyList(), gp.linkChanges)
        if (writeOff == null && target != null && gp.ops.isNotEmpty()) {
            val r = executor.execute(gp.ops, target, eventCalendar, now, zone, gym?.name)
            logResult(r, gp, cause, PlanIt.KIND)
            pending += r.refused.map { it.first }
            if (r.failure != null) {
                pending += gp.ops
            } else {
                anyWritten = anyWritten || r.applied.isNotEmpty()
                gApplied = WritePlan(r.applied, emptyList(), gp.linkChanges + r.markerMissing.mapNotNull { releasedLink(it, general) })
                updatedKeys += r.applied.filterIsInstance<WriteOp.Update>().map { it.marker.slotKey }
            }
        } else {
            pending += gp.ops
        }
        if (gApplied.ops.isNotEmpty() || gApplied.linkChanges.isNotEmpty()) {
            PlanIt.linksAfter(general, gApplied).groupBy { it.markerUuid }.forEach { (uuid, ls) -> repo.saveLinks(uuid, ls, target?.identity.orEmpty()) }
        }
        val finalLinks = repo.links()
        val byMarker = instances.mapNotNull { i -> Marker.ofDescription(i.description)?.let { it.render() to i.instanceKey } }.toMap()
        repo.applyLinkStates(finalLinks, byMarker, instances.associate { it.eventId to it.instanceKey }, updatedKeys)
        publish(
            CalendarSnapshot(
                status = CalendarClassification.OK, canWrite = canWrite(), calendars = calendars, primary = primary, needsPick = needsPick,
                testCalendar = test, readIds = readIds, target = target, writeOff = writeOff, events = anchors, otherEvents = otherEvents,
                instances = instances.associateBy { it.instanceKey }, prompts = prompts, pending = pending, links = finalLinks, refreshedAt = now,
            ),
        )
        // Our own inserts and updates come back through the observer; refresh once more so the new events are classified.
        if (anyWritten) requestRefresh("after_write", AFTER_WRITE_MS)
    }

    private suspend fun saveLinks(
        id: String,
        links: List<CalendarLink>,
        plan: WritePlan,
        inserted: Map<String, Long>,
        target: WriteTarget?,
        instances: List<CalendarInstance>,
        testSlot: String,
    ) {
        val next = WritePlanner.linksAfter(links, plan, id, testSlot, inserted)
        repo.saveLinks(id, next, target?.identity.orEmpty())
    }

    private fun releasedLink(op: WriteOp, links: List<CalendarLink>): dev.fitnessapp.algo.challenge.calendar.LinkChange? {
        val guard = when (op) {
            is WriteOp.Update -> op.guard
            is WriteOp.Delete -> op.guard
            is WriteOp.Insert -> return null
        }
        val l = links.firstOrNull { it.markerUuid == guard.uuid && it.slotKey == guard.slotKey } ?: return null
        return dev.fitnessapp.algo.challenge.calendar.LinkChange(l.copy(state = CalendarLink.RELEASED))
    }

    private suspend fun logResult(r: ExecResult, plan: WritePlan, cause: String, kind: String = "challenge") {
        for (op in r.applied) {
            repo.log(
                "calendar_event_written",
                mapOf(
                    "op" to opCode(op), "kind" to kind, "instance_key" to ((op as? WriteOp.Update)?.instanceKey ?: (op as? WriteOp.Delete)?.instanceKey),
                    "marker_key" to op.slotKey, "cause" to cause, "provider_rows" to 1,
                ),
            )
        }
        for (op in r.markerMissing) repo.log("calendar_write_failed", mapOf("op" to opCode(op), "error_class" to "marker_missing"))
        for ((op, code) in r.refused) repo.log("calendar_write_failed", mapOf("op" to opCode(op), "error_class" to code))
        if (r.failure != null) for (op in plan.ops) repo.log("calendar_write_failed", mapOf("op" to opCode(op), "error_class" to r.failure))
    }

    private fun opCode(op: WriteOp): String = when (op) {
        is WriteOp.Insert -> "insert"
        is WriteOp.Update -> "update"
        is WriteOp.Delete -> "delete"
    }

    /** The desired events of the current and next ISO week (9.4), next week from a dry-run catch-up to its Monday. */
    private suspend fun desiredOf(f: FoldedEnrollment, now: Instant, location: String?): List<dev.fitnessapp.algo.challenge.calendar.DesiredEvent> {
        val zone = ChallengeWeek.ZONE
        val out = ArrayList<dev.fitnessapp.algo.challenge.calendar.DesiredEvent>()
        val wb = f.def.doc.calendar.writeBack
        val locale = wb.titleLocaleDefault
        for (w in 0 until wb.horizonIsoWeeks) {
            val folded = ChallengeWeek.project(c, f, now, w)
            val facts = c.challengeFacts.facts(folded.def, folded.state)
            val (_, plan) = ChallengeWeek.plan(c, folded, facts, now, weekOffset = w)
            out += WritePlanner.desired(folded.def, plan, locale, folded.state.block.index, location) { p ->
                runCatching {
                    val sp = Materializer.materialize(
                        folded.def, c.params,
                        MaterializeInput(p.slot, p.date, folded.state, facts, c.catalog.doc, changeoverMin = AppContainer.CHANGEOVER_MIN),
                    )
                    (listOfNotNull(p.eventRef?.let { ref -> snapshot.value.visits.firstOrNull { it.key == ref } }?.let(::withFriend)) + ChallengeLines.descriptionLines(sp)).joinToString("\n")
                }.getOrDefault("")
            }
        }
        return out
    }

    /** 16.3: the stored identity, else the single Google primary candidate; several candidates need the user's pick. */
    private fun primaryOf(calendars: List<ProviderCalendar>): Pair<ProviderCalendar?, Boolean> {
        c.settings.calendarPrimaryIdentity?.let { id -> calendars.firstOrNull { it.identity == id }?.let { return it to false } }
        val candidates = calendars.filter {
            it.accountType == GOOGLE && (it.isPrimary == true || (it.isPrimary == null && it.ownerAccount == it.accountName)) &&
                it.accessLevel >= ACCESS_OWNER && it.syncEvents && !TODOIST.containsMatchIn(it.displayName)
        }.sortedWith(compareBy({ it.accountName }, { it.id }))
        return when (candidates.size) {
            1 -> candidates.single().also { c.settings.calendarPrimaryIdentity = it.identity } to false
            0 -> null to false
            else -> null to true
        }
    }

    fun identityHash(cal: ProviderCalendar): String = CalendarKeys.calendarIdentity(cal.accountName, cal.accountType, cal.ownerAccount)

    /**
     * D82 (4): the anchors with each "Plan it" event's planned session type (the type its `weekplan.plan` snapshot
     * recommended that day), and the instance key -> snapshot id of those events for their synced rows. The classifier
     * reads a type from the title, and a label such as "Legs + push + rear delts" (a full-body plan) would read as legs
     * and push, so the planned type wins.
     */
    private suspend fun plannedTypes(anchors: List<Anchor>): Pair<List<Anchor>, Map<String, String>> {
        val general = anchors.mapNotNull { a -> a.marker?.takeIf { it.parsedKey() is SlotKey.General }?.let { a to it } }
        if (general.isEmpty()) return anchors to emptyMap()
        val recs = c.db.recommendations().byIds(general.map { it.second.uuid }.distinct()).filter { it.kind == "weekplan.plan" }.associateBy { it.id }
        val types = HashMap<String, String>()
        val planned = sortedMapOf<String, String>()
        for ((a, m) in general) {
            val r = recs[m.uuid] ?: continue
            planned[a.instanceKey] = r.id
            val date = PlanIt.dateOf(m.slotKey)?.toString() ?: continue
            val day = runCatching {
                Json.parseToJsonElement(r.outputs).jsonObject["days"]?.jsonArray?.firstOrNull { it.jsonObject["date"]?.jsonPrimitive?.content == date }?.jsonObject
            }.getOrNull()
            day?.get("type")?.jsonPrimitive?.content?.takeIf { day["kind"]?.jsonPrimitive?.content == "recommended_general" }?.let { types[a.instanceKey] = it }
        }
        return anchors.map { a -> types[a.instanceKey]?.let { a.copy(gymType = it) } ?: a } to planned
    }

    // ------------------------------------------------------------------------------------------ user actions

    /** Creates the device-only test calendar (ANDROID 16.10, debug and sandbox builds). */
    suspend fun createTestCalendar() {
        if (!canWrite()) return
        mutex.withLock {
            if (gateway.calendars().none { it.isTestCalendar }) gateway.createTestCalendar(ChallengeWeek.ZONE.id)
        }
        refresh("test_calendar")
    }

    suspend fun selectPrimary(identity: String) {
        c.settings.calendarPrimaryIdentity = identity
        val s = _snapshot.value
        repo.log("calendar_selection_saved", mapOf("count_selected" to 1 + c.settings.calendarExtraIdentities.size, "primary_selected" to true))
        refresh("selection")
        if (s.needsPick) Unit
    }

    suspend fun toggleExtra(identity: String) {
        val cur = c.settings.calendarExtraIdentities
        c.settings.calendarExtraIdentities = if (identity in cur) cur - identity else cur + identity
        repo.log("calendar_selection_saved", mapOf("count_selected" to 1 + c.settings.calendarExtraIdentities.size, "primary_selected" to (c.settings.calendarPrimaryIdentity != null)))
        refresh("selection")
    }

    /** Adopt (9.5): appends the marker of the matched slot to an unmarked event in the write target. */
    suspend fun adopt(p: CalendarPrompt): String? {
        val a = p.prompt as? WritePrompt.Adopt ?: return "not_adoptable"
        val s = _snapshot.value
        val target = s.target ?: return "no_target"
        val inst = s.instances[a.instanceKey] ?: return "gone"
        val f = runCatching { c.challenges.folded(p.enrollmentId) }.getOrNull() ?: return "no_enrollment"
        val marker = Marker(p.enrollmentId, WritePlanner.slotKey(f.def.slug, a.slot, a.isoWeek))
        val rows = try {
            executor.adopt(inst.eventId, inst.calendarId, target, inst.description, marker)
        } catch (e: CalendarWriteExecutor.GuardException) {
            repo.log("calendar_write_failed", mapOf("op" to "update", "error_class" to e.code))
            return e.code
        } catch (e: Exception) {
            Log.w(TAG, "adopt failed", e)
            repo.log("calendar_write_failed", mapOf("op" to "update", "error_class" to "provider_error"))
            return "provider_error"
        }
        if (rows == 0) return "already_marked"
        val anchor = s.events.firstOrNull { it.instanceKey == a.instanceKey }
        val cached = c.db.calendarInstances().get(a.instanceKey)
        if (anchor != null && cached != null) repo.markAdopted(anchor, cached, a.slot)
        mutex.withLock {
            val links = repo.links()
            val desc = Marker.withMarker(inst.description, marker)
            val link = CalendarLink(
                p.enrollmentId, marker.slotKey, if (a.slot == TEST_SLOT) "test" else "challenge", inst.eventId, CalendarLink.ACTIVE,
                inst.title.orEmpty(), dev.fitnessapp.algo.core.det.Sha256Hex.ofUtf8(desc), inst.beginUtc, inst.endUtc,
            )
            repo.saveLinks(p.enrollmentId, links.filter { it.slotKey != marker.slotKey } + link, target.identity)
        }
        refresh("adopt")
        return null
    }

    /** "Rename to session B?" (C36) on a user-edited app event: the app writes the new title, description and marker once. */
    suspend fun rename(p: CalendarPrompt): String? {
        val r = p.prompt as? WritePrompt.Rename ?: return "not_renamable"
        val s = _snapshot.value
        val target = s.target ?: return "no_target"
        val inst = s.instances[r.instanceKey] ?: return "gone"
        val old = Marker.ofDescription(inst.description) ?: return "marker_missing"
        val marker = Marker(p.enrollmentId, r.toSlotKey)
        val op = WriteOp.Update(inst.eventId, inst.instanceKey, old, marker, null, null, r.title, Marker.withMarker(inst.description, marker), inst.beginUtc)
        val res = executor.userConfirmed(op, target, s.instances.values.associate { it.eventId to it.calendarId }, c.clock.now())
        repo.log("calendar_conflict_resolved", mapOf("instance_key" to r.instanceKey, "choice" to "rename"))
        if (res.applied.isEmpty()) return res.refused.firstOrNull()?.second ?: res.failure ?: "marker_missing"
        mutex.withLock {
            val links = repo.links()
            val l = links.firstOrNull { it.markerUuid == p.enrollmentId && it.slotKey == old.slotKey }
            if (l != null) {
                val next = l.copy(slotKey = marker.slotKey, state = CalendarLink.ACTIVE, lastTitle = r.title, lastDescSha256 = dev.fitnessapp.algo.core.det.Sha256Hex.ofUtf8(op.description!!), lastStart = inst.beginUtc, lastEnd = inst.endUtc)
                repo.saveLinks(p.enrollmentId, links.filter { it !== l } + next, target.identity)
            }
        }
        refresh("rename")
        return null
    }

    /** "Remove ... from your calendar?" on an app event the app may not delete on its own. */
    suspend fun remove(p: CalendarPrompt): String? {
        val r = p.prompt as? WritePrompt.Remove ?: return "not_removable"
        val s = _snapshot.value
        val target = s.target ?: return "no_target"
        val inst = s.instances[r.instanceKey] ?: return "gone"
        val marker = Marker.ofDescription(inst.description) ?: return "marker_missing"
        val res = executor.userConfirmed(WriteOp.Delete(inst.eventId, inst.instanceKey, marker, inst.beginUtc), target, s.instances.values.associate { it.eventId to it.calendarId }, c.clock.now())
        if (res.applied.isEmpty()) return res.refused.firstOrNull()?.second ?: res.failure ?: "marker_missing"
        repo.log("calendar_event_written", mapOf("op" to "delete", "kind" to "challenge", "instance_key" to r.instanceKey, "marker_key" to r.slotKey, "cause" to "user_remove", "provider_rows" to 1))
        mutex.withLock {
            val links = repo.links()
            repo.saveLinks(p.enrollmentId, links.map { if (it.markerUuid == p.enrollmentId && it.slotKey == r.slotKey) it.copy(state = CalendarLink.DELETED_BY_APP) else it }, target.identity)
        }
        refresh("remove")
        return null
    }

    /** "Add to calendar" after the user deleted a slot's event: the link no longer blocks the insert. */
    suspend fun addToCalendar(p: CalendarPrompt) {
        val a = p.prompt as? WritePrompt.AddToCalendar ?: return
        mutex.withLock {
            val links = repo.links()
            repo.saveLinks(p.enrollmentId, links.map { if (it.markerUuid == p.enrollmentId && it.slotKey == a.slotKey) it.copy(state = CalendarLink.DELETED_BY_APP) else it }, _snapshot.value.target?.identity.orEmpty())
        }
        refresh("add_to_calendar")
    }

    /** A correction from the event sheet (UX 16.11): [kind] null removes the override; [series] applies it to the whole series. */
    suspend fun correct(instanceKey: String, kind: String?, slot: String?, enrollmentId: String?, gymType: String?, series: Boolean) {
        val s = _snapshot.value
        val anchor = s.events.firstOrNull { it.instanceKey == instanceKey } ?: return
        val cached = c.db.calendarInstances().get(instanceKey) ?: return
        val cur = c.settings.calendarSeriesOverrides
        c.settings.calendarSeriesOverrides = if (series && kind != null) cur + anchor.seriesKey else cur - anchor.seriesKey
        val from = anchor.slot?.let { "${anchor.kind.code}:$it" } ?: anchor.gymType?.let { "${anchor.kind.code}:$it" } ?: anchor.kind.code
        repo.setOverride(anchor, cached, kind, slot, enrollmentId, gymType, if (series) "series" else "event", from)
        refresh("correction")
    }

    /**
     * "Plan it" (UX 10.4, D82) and a session placed in the Week grid (D84): writes the general [item] as a marked event
     * in the write target under [markerUuid] (the stored `weekplan.plan` snapshot of an accepted recommendation, or a new
     * device uuid), titled by its session type, with the exercise [lines] of its build. Returns null, or the code of the
     * guard or failure that stopped it.
     */
    suspend fun planIt(markerUuid: String, item: PlanItem, label: String, lines: List<String>, cause: String = "plan_it"): String? {
        val s = _snapshot.value
        s.writeOff?.let { return it }
        val target = s.target ?: return "no_target"
        val date = Week.localDate(item.start, ChallengeWeek.ZONE)
        val taken = s.links.any {
            it.kind == PlanIt.KIND && it.markerUuid == markerUuid && it.slotKey == PlanIt.slotKey(date) &&
                it.state != CalendarLink.DELETED_BY_APP && it.state != CalendarLink.USER_DELETED
        }
        if (taken) return "already_planned"
        val changeover = (c.profiles.get()?.changeover_min ?: AppContainer.CHANGEOVER_MIN).toDouble()
        val e = PlanIt.event(markerUuid, item.copy(label = label), ChallengeWeek.ZONE, lines, changeover, HUMAN_LINE)
        val gym = c.equipment.defaultGym()
        val r = mutex.withLock {
            val r = executor.execute(listOf(e.insert()), target, emptyMap(), c.clock.now(), ChallengeWeek.ZONE, gym?.name)
            if (r.applied.isNotEmpty()) {
                val links = repo.links().filter { it.markerUuid == e.marker.uuid && it.slotKey != e.marker.slotKey }
                repo.saveLinks(e.marker.uuid, links + PlanIt.link(e, r.insertedIds[e.marker.slotKey]), target.identity)
            }
            r
        }
        if (r.applied.isEmpty()) {
            val code = r.refused.firstOrNull()?.second ?: r.failure ?: "provider_error"
            repo.log("calendar_write_failed", mapOf("op" to "insert", "error_class" to code))
            return code
        }
        repo.log("calendar_event_written", mapOf("op" to "insert", "kind" to PlanIt.KIND, "marker_key" to e.marker.slotKey, "cause" to cause, "provider_rows" to 1))
        refresh(cause)
        return null
    }

    /**
     * A drag in the Week grid (D84): moves the app event carrying [marker] to [start]-[end]. A user action, so any future
     * time of the event's own week is allowed; the marker and target guards still apply. The link becomes `user_moved`
     * with the new times (the planner anchors on them and the app never moves the event back); a general event moved to
     * another day takes that day's marker. Returns null, or the code that stopped it.
     */
    suspend fun moveEvent(marker: Marker, start: Instant, end: Instant): String? {
        val s = _snapshot.value
        val target = s.target ?: return "no_target"
        val now = c.clock.now()
        val inst = s.instances.values.firstOrNull { Marker.ofDescription(it.description) == marker } ?: return "gone"
        if (!inst.beginUtc.isAfter(now) || !start.isAfter(now)) return "past"
        val general = marker.parsedKey() is SlotKey.General
        val next = if (general) Marker(marker.uuid, PlanIt.slotKey(Week.localDate(start, ChallengeWeek.ZONE))) else marker
        val description = if (next != marker) Marker.withMarker(inst.description, next) else null
        val op = WriteOp.Update(inst.eventId, inst.instanceKey, marker, next, start, end, null, description, inst.beginUtc)
        // One step for a refresh: between the event and its link it would take the new marker for one without a link, and the
        // user's own text for the app's.
        val stopped = mutex.withLock {
            val res = executor.userConfirmed(op, target, s.instances.values.associate { it.eventId to it.calendarId }, now)
            if (res.applied.isEmpty()) return@withLock res.refused.firstOrNull()?.second ?: res.failure ?: "marker_missing"
            val links = repo.links().filter { it.markerUuid == marker.uuid }
            val moved = links.map { l ->
                if (l.slotKey != marker.slotKey) l
                else l.copy(
                    slotKey = next.slotKey, eventId = inst.eventId,
                    state = if (l.state == CalendarLink.ACTIVE) CalendarLink.USER_MOVED else l.state,
                    lastStart = start, lastEnd = end,
                    lastDescSha256 = description?.let { dev.fitnessapp.algo.core.det.Sha256Hex.ofUtf8(it) } ?: l.lastDescSha256,
                )
            }
            repo.saveLinks(marker.uuid, moved, target.identity)
            null
        }
        if (stopped != null) {
            repo.log("calendar_write_failed", mapOf("op" to "update", "error_class" to stopped))
            return stopped
        }
        repo.log(
            "calendar_event_written",
            mapOf("op" to "update", "kind" to if (general) PlanIt.KIND else "challenge", "instance_key" to inst.instanceKey, "marker_key" to next.slotKey, "cause" to "user_move", "provider_rows" to 1),
        )
        refresh("user_move")
        return null
    }

    /**
     * Undo of "Plan it" and Remove app event (UX 10.4, 10.9): deletes the app's general event while it still carries its
     * marker and lies ahead; the link becomes `deleted_by_app`, so the day can be planned again.
     */
    suspend fun removeGeneral(marker: Marker, cause: String): String? {
        val s = _snapshot.value
        val target = s.target ?: return "no_target"
        val link = s.links.firstOrNull { it.markerUuid == marker.uuid && it.slotKey == marker.slotKey }
        val inst = s.instances.values.firstOrNull { Marker.ofDescription(it.description) == marker }
        val eventId = inst?.eventId ?: link?.eventId ?: return "gone"
        val start = inst?.beginUtc ?: link?.lastStart ?: return "gone"
        val calendars = s.instances.values.associate { it.eventId to it.calendarId } + (eventId to (inst?.calendarId ?: target.calendarId))
        val stopped = mutex.withLock {
            val res = executor.userConfirmed(WriteOp.Delete(eventId, inst?.instanceKey.orEmpty(), marker, start), target, calendars, c.clock.now())
            if (res.applied.isEmpty()) return@withLock res.refused.firstOrNull()?.second ?: res.failure ?: "marker_missing"
            val links = repo.links().filter { it.markerUuid == marker.uuid }
            repo.saveLinks(marker.uuid, links.map { if (it.slotKey == marker.slotKey) it.copy(state = CalendarLink.DELETED_BY_APP) else it }, target.identity)
            null
        }
        if (stopped != null) {
            repo.log("calendar_write_failed", mapOf("op" to "delete", "error_class" to stopped))
            return stopped
        }
        repo.log("calendar_event_written", mapOf("op" to "delete", "kind" to PlanIt.KIND, "instance_key" to inst?.instanceKey, "marker_key" to marker.slotKey, "cause" to cause, "provider_rows" to 1))
        refresh(cause)
        return null
    }

    /** The app's general event carrying [marker] as it is now (D92): what Undo of a change writes back. */
    class GeneralState(val marker: Marker, val title: String, val description: String, val end: Instant, val link: CalendarLink)

    fun generalState(marker: Marker): GeneralState? {
        val s = _snapshot.value
        val inst = s.instances.values.firstOrNull { Marker.ofDescription(it.description) == marker } ?: return null
        val link = s.links.firstOrNull { it.markerUuid == marker.uuid && it.slotKey == marker.slotKey } ?: return null
        return GeneralState(marker, inst.title.orEmpty(), inst.description.orEmpty(), inst.endUtc, link)
    }

    /**
     * D92: rewrites the app's general event carrying [from] in place as [to] (title, description with its marker, end;
     * the start stays), so the provider event and its reminders are kept. A user action: allowed on an event the user
     * edited too. [to]'s link is stored with the event id; when the marker uuid changes, the old marker's link becomes
     * `deleted_by_app` (not `released`: two links on one provider event would fight over its synced row). Returns null,
     * or the code that stopped it.
     */
    suspend fun rewriteGeneral(from: Marker, to: GeneralState, cause: String): String? {
        val s = _snapshot.value
        val target = s.target ?: return "no_target"
        val now = c.clock.now()
        val inst = s.instances.values.firstOrNull { Marker.ofDescription(it.description) == from } ?: return "gone"
        if (!inst.beginUtc.isAfter(now)) return "past"
        val op = WriteOp.Update(inst.eventId, inst.instanceKey, from, to.marker, null, to.end, to.title, to.description, inst.beginUtc)
        val stopped = mutex.withLock {
            val res = executor.userConfirmed(op, target, s.instances.values.associate { it.eventId to it.calendarId }, now)
            if (res.applied.isEmpty()) return@withLock res.refused.firstOrNull()?.second ?: res.failure ?: "marker_missing"
            if (from.uuid != to.marker.uuid) {
                val old = repo.links().filter { it.markerUuid == from.uuid }
                repo.saveLinks(from.uuid, old.map { if (it.slotKey == from.slotKey) it.copy(state = CalendarLink.DELETED_BY_APP) else it }, target.identity)
            }
            repo.saveLinks(to.marker.uuid, listOf(to.link.copy(eventId = inst.eventId)), target.identity)
            null
        }
        if (stopped != null) {
            repo.log("calendar_write_failed", mapOf("op" to "update", "error_class" to stopped))
            return stopped
        }
        repo.log(
            "calendar_event_written",
            mapOf("op" to "update", "kind" to PlanIt.KIND, "instance_key" to inst.instanceKey, "marker_key" to to.marker.slotKey, "cause" to cause, "provider_rows" to 1),
        )
        refresh(cause)
        return null
    }

    /**
     * What the plan wants the unedited "Plan it" events of [weeks] to show (D82 (4)), by marker line; entries of other
     * weeks are kept. A change asks for a refresh, which writes the updates under the edit policy.
     */
    fun offerGeneral(weeks: Set<String>, desired: Map<String, PlanIt.Desired>) {
        val kept = generalDesired.filterKeys { key -> Marker.parseLine(key)?.parsedKey().let { it is SlotKey.General && it.isoWeek !in weeks } }
        val next = kept + desired
        if (next == generalDesired) return
        generalDesired = next
        requestRefresh("plan_changed", 0)
    }

    /** What the unedited events of the visits with friends should show, by marker line; all of them each time (D172). */
    fun offerVisits(desired: Map<String, PlanIt.Desired>) {
        if (desired == visitDesired) return
        visitDesired = desired
        requestRefresh("plan_changed", 0)
    }

    /** Debug and checks: switches the write target to the user's calendar (D39, after T17 and the user's OK). */
    fun setRealWrites(on: Boolean) {
        c.settings.calendarRealWrites = on
        requestRefresh("real_writes", 0)
    }

    companion object {
        private const val TAG = "CalendarSync"
        /** ANDROID 16.4 `calendar.observerDebounceMs`. */
        const val DEBOUNCE_MS = 2000L
        private const val AFTER_WRITE_MS = 1500L
        /** The read window `[Monday - 7 days, Monday + 14 days)` (16.4). */
        private const val WINDOW_BACK_DAYS = 7L
        private const val WINDOW_AHEAD_DAYS = 14L
        private const val HORIZON = 2
        private const val SECONDS_PER_MIN = 60
        private const val ACCESS_OWNER = 700
        private const val GOOGLE = "com.google"
        private const val TEST_SLOT = "TEST"
        const val HUMAN_LINE ="Planned by FitnessApp. If you move this event, the app keeps your new time."

        /** The first line of the event of a visit with a friend. */
        fun withFriend(v: PlannedVisit): String = "With ${v.friend}"
        private val TODOIST = Regex("(?i)todoist")
        private val DAYS = listOf("mon", "tue", "wed", "thu", "fri", "sat", "sun")
        private const val MINUTES_PER_DAY = 24 * 60

        /**
         * `gyms.opening_hours` (`{day: [[from, to]]}`) as one window per ISO weekday for the slot matcher's opening-hour
         * evidence. A day without a window, `{}` (no hours known: the Basic-Fit preset and every new gym, D154) and
         * unreadable JSON mean no restriction, never closed: that day is open all day, as the week planner reads them.
         */
        internal fun openingHours(json: String?): List<OpeningHours> {
            val o = runCatching { Json.parseToJsonElement(json ?: "{}").jsonObject }.getOrNull()
            return DAYS.mapIndexed { i, d ->
                runCatching {
                    val first = o?.get(d)?.jsonArray?.firstOrNull()?.jsonArray ?: return@runCatching null
                    val open = LocalTime.parse(first[0].jsonPrimitive.content)
                    val close = LocalTime.parse(first[1].jsonPrimitive.content)
                    OpeningHours(i + 1, open.toSecondOfDay() / SECONDS_PER_MIN, close.toSecondOfDay() / SECONDS_PER_MIN)
                }.getOrNull() ?: OpeningHours(i + 1, 0, MINUTES_PER_DAY)
            }
        }
    }
}
