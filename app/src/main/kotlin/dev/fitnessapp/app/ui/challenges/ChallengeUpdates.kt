package dev.fitnessapp.app.ui.challenges

import android.content.Context
import dev.fitnessapp.algo.challenge.cds.CompiledDefinition
import dev.fitnessapp.algo.challenge.materialize.MigrationPreview
import dev.fitnessapp.algo.challenge.materialize.MigrationPreviews
import dev.fitnessapp.app.AppContainer
import dev.fitnessapp.data.challenge.AutoUpdateResult
import dev.fitnessapp.data.challenge.FoldedEnrollment
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.LocalDate

/** The definition-update preview of CHALLENGE_ENGINE 4.12 step 2, shared by the Update dialog and the automatic update (D145). */
object ChallengeUpdates {
    /** This and next ISO week's planned, not yet done sessions, materialized under [f]'s version and [to]. */
    suspend fun preview(c: AppContainer, f: FoldedEnrollment, to: CompiledDefinition): MigrationPreview {
        val facts = c.challengeFacts.facts(f.def, f.state)
        val sessions = (0..1).flatMap { w ->
            ChallengeWeek.plan(c, f, facts, weekOffset = w).second.sessions.filter { it.source != "done" }.map { it.slot to it.date }
        }
        val today = LocalDate.now(ChallengeWeek.ZONE)
        return MigrationPreviews.preview(f.def, to, c.params, f.state, facts, c.catalog.doc, sessions, today, AppContainer.CHANGEOVER_MIN)
    }
}

/**
 * D145: applies newer challenge definition versions by themselves (CHALLENGE_ENGINE 4.12) at app start, after a sync
 * pull that brought challenge rows, and when a workout session ends (an update waits while one is in progress), and
 * tells the user with `N-PROGRAM-UPDATE` (UX 18): after an update of an `active` enrollment, and once per version
 * that needs a newer app.
 */
class ChallengeAutoUpdater(private val c: AppContainer, context: Context) {
    private val mutex = Mutex()
    private val prefs = context.getSharedPreferences("challenge_auto_update", Context.MODE_PRIVATE)

    suspend fun run(trigger: String): List<AutoUpdateResult> = mutex.withLock {
        if (c.writeContext.userId() == null) return@withLock emptyList()
        val inSession = c.sessionRepository.observeActiveOnce() != null
        val results = c.challenges.autoUpdate(inSession) { f, to -> ChallengeUpdates.preview(c, f, to) }
        for (r in results) {
            when (r) {
                is AutoUpdateResult.Applied -> if (r.notify) {
                    c.notifications.postProgramUpdate(r.enrollmentId, ChallengeUpdateTexts.applied(r))
                }
                is AutoUpdateResult.NeedsApp -> {
                    val key = "needs_app|${r.enrollmentId}|${r.toVersion}"
                    if (!prefs.getBoolean(key, false) && c.notifications.postProgramUpdate(r.enrollmentId, ChallengeUpdateTexts.needsApp(r))) {
                        prefs.edit().putBoolean(key, true).apply()
                    }
                }
                is AutoUpdateResult.Deferred, is AutoUpdateResult.Failed -> {}
            }
        }
        if (results.isNotEmpty()) android.util.Log.i("ChallengeAutoUpdate", "$trigger: " + results.joinToString { "${it::class.simpleName} ${it.fromVersion}->${it.toVersion}" })
        results
    }

    /** Runs again when a workout session ends: an update deferred by it goes in then. */
    fun watchSessionEnd(scope: CoroutineScope) {
        scope.launch {
            var wasActive = false
            c.sessionRepository.observeActive().map { it != null }.distinctUntilChanged().collect { active ->
                if (wasActive && !active) runCatching { run("session_end") }
                wasActive = active
            }
        }
    }
}

/** The `N-PROGRAM-UPDATE` wording (UX 18, D145). */
object ChallengeUpdateTexts {
    data class Text(val title: String, val body: String)

    fun applied(r: AutoUpdateResult.Applied): Text {
        val proposals = when (val n = r.newProposals.size) {
            0 -> null
            1 -> "1 new proposal waiting for your decision."
            else -> "$n new proposals waiting for your decision."
        }
        return Text("${r.title} updated to version ${r.toVersion}", listOfNotNull(r.note, proposals).joinToString("\n").ifBlank { "Open the challenge to see what changed." })
    }

    fun needsApp(r: AutoUpdateResult.NeedsApp): Text =
        Text("${r.title} ${r.toVersion} needs a newer app version", "Install the latest FitnessApp to get it.")
}
