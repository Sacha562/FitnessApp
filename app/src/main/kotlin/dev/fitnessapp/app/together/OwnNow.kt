package dev.fitnessapp.app.together

import dev.fitnessapp.algo.common.Ids
import dev.fitnessapp.app.AppContainer
import dev.fitnessapp.app.timer.RestTimerReducer
import dev.fitnessapp.app.ui.live.ExerciseItem
import dev.fitnessapp.data.db.entity.SessionExerciseEntity
import dev.fitnessapp.data.db.entity.WorkoutSessionEntity
import dev.fitnessapp.data.db.local.RestTimerEntity
import dev.fitnessapp.data.repo.CatalogRepository
import dev.fitnessapp.data.together.ChangeKind
import dev.fitnessapp.data.together.GymChange
import dev.fitnessapp.data.together.GymState
import dev.fitnessapp.data.together.Progress

/** One of the user's exercises of today: [row] in their session, [planned] what stood there at first. */
data class OwnItem(
    val row: String,
    val slug: String,
    val planned: String,
    val name: String,
    val open: Boolean,
    /** Whether the user can still do something else instead: it is not begun, and not for a challenge. */
    val free: Boolean,
)

/** Something the user changed about an exercise [at] a time. */
data class OwnChange(val change: GymChange, val at: Long)

/** Where the user is in their own session, for the friend of the visit it belongs to (D174). */
data class OwnNow(
    val running: Boolean,
    /** What the friend may see of it. Null while a set is being saved and when nothing is left to do. */
    val progress: Progress?,
    /** The exercise that is about. The friend does not hear of one that only this phone knows. */
    val exercise: String?,
    val resting: Boolean,
    /** The row of the exercise on the card. */
    val current: String?,
    val items: List<OwnItem>,
    val changes: List<OwnChange>,
) {
    companion object {
        /** [rows] are all rows of the session, [items] those that count, and [card] the one on the card, which is for a [warmup] set or not. */
        fun of(
            catalog: CatalogRepository, session: WorkoutSessionEntity?, rows: List<SessionExerciseEntity>, items: List<ExerciseItem>,
            card: ExerciseItem?, warmup: Boolean, rest: RestTimerEntity?,
        ): OwnNow {
            val resting = rest?.takeIf { it.state == RestTimerReducer.RUNNING && it.purpose == REST }
            val rested = resting?.let { r -> items.firstOrNull { i -> i.sets.any { it.id == r.set_log_id } } }
            val item = rested ?: card
            val progress = item?.let {
                val warm = it.warmupItem || if (rested != null) it.working.isEmpty() else warmup
                val set = if (rested != null) maxOf(1, it.workingDone) else it.workingDone + 1
                val slug = shared(catalog, it.se)
                when {
                    warm -> Progress(GymState.WARMUP, slug)
                    else -> Progress(if (rested != null) GymState.REST else GymState.SET, slug, minOf(set, MOST), minOf(maxOf(set, it.planned), MOST))
                }
            }
            return OwnNow(
                running = session?.status == "in_progress", progress = progress, exercise = item?.ex?.slug, resting = resting != null, current = card?.se?.id,
                items = items.map { OwnItem(it.se.id, it.ex.slug, planned(catalog, rows, it.se) ?: it.ex.slug, it.ex.nameEn, it.open, it.open && it.se.challenge_item_key == null && it.workingDone == 0) },
                changes = changes(catalog, rows),
            )
        }

        /** The same from the phone's own rows, while no live session is open: it is not known then which exercise is on the card. */
        suspend fun read(c: AppContainer, sessionId: String): OwnNow {
            val rows = c.sessionRepository.exercises(sessionId)
            val sets = c.sessionRepository.sets(sessionId)
            val items = rows.filter { it.status != "removed" }.mapNotNull { r ->
                c.catalog.byId(r.exercise_id)?.let { ex -> ExerciseItem(r, ex, sets.filter { it.session_exercise_id == r.id }) }
            }
            return of(c.catalog, c.sessionRepository.session(sessionId), rows, items, card = null, warmup = false, rest = null)
        }

        /**
         * What the user changed, read from the rows of their session, so that nothing gets lost when the app is closed. The ids
         * follow from the rows too: the server knows a change that is sent again.
         */
        private fun changes(catalog: CatalogRepository, rows: List<SessionExerciseEntity>): List<OwnChange> {
            fun known(r: SessionExerciseEntity) = shared(catalog, r) ?: GymChange.OWN
            return rows.flatMap { r ->
                val before = r.substitutes_id?.let { id -> rows.firstOrNull { it.id == id } }
                listOfNotNull(
                    before?.completed_at?.let { OwnChange(GymChange(r.id, ChangeKind.SWAP, known(before), known(r)), it) },
                    r.completed_at?.takeIf { r.status == "skipped" }?.let { OwnChange(GymChange(skipId(r.id), ChangeKind.SKIP, known(r)), it) },
                )
            }.sortedWith(compareBy({ it.at }, { it.change.id }))
        }

        /** The id of the change that skipping the exercise in [row] is. A swap has the id of the row that came for it. */
        fun skipId(row: String): String = Ids.fitness("gym_skip:$row").toString()

        /** An exercise the user made themself carries the name they gave it, so the friend does not hear of it. */
        private fun shared(catalog: CatalogRepository, r: SessionExerciseEntity): String? = catalog.byId(r.exercise_id)?.takeIf { !catalog.isCustom(it) }?.slug

        private fun planned(catalog: CatalogRepository, rows: List<SessionExerciseEntity>, r: SessionExerciseEntity): String? {
            val first = generateSequence(r) { x -> x.substitutes_id?.let { id -> rows.firstOrNull { it.id == id } } }.last()
            return catalog.byId(first.exercise_id)?.slug
        }

        /** The timer purpose of a rest between two sets; the others are a change of sides and a timed warm-up. */
        private const val REST = "rest"

        /** The server takes set numbers up to this one. */
        private const val MOST = 60
    }
}
