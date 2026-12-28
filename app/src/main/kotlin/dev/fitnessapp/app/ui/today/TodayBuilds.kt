package dev.fitnessapp.app.ui.today

import dev.fitnessapp.algo.pipeline.BuildResult
import dev.fitnessapp.algo.planning.allocator.SessionType
import dev.fitnessapp.algo.planning.today.TodayOptions
import dev.fitnessapp.algo.planning.weekplan.WeekPlan
import dev.fitnessapp.app.AppContainer
import dev.fitnessapp.app.planning.SessionBuild
import dev.fitnessapp.app.uidet.BuiltFacts
import dev.fitnessapp.app.uidet.UiTrim
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** A built session ready to start (D62): the build, the chip's minutes and where they came from; [pick] is the user's own mix. */
data class BuiltStart(val result: BuildResult, val budgetMin: Int, val budgetSource: String, val pick: Set<String> = emptySet())

/**
 * What the user chose instead of the day's own card (UX 9.5, D166): one of the planner's other session types, or an own
 * mix of the four families. [encode] keeps it across a rotation.
 */
sealed interface OwnPick {
    data class Type(val code: String) : OwnPick
    data class Mix(val families: Set<String>) : OwnPick

    fun encode(): String = when (this) {
        is Type -> "type:$code"
        is Mix -> "mix:" + families.sorted().joinToString(",")
    }

    companion object {
        fun decode(s: String?): OwnPick? = when {
            s == null -> null
            s.startsWith("type:") -> Type(s.removePrefix("type:"))
            else -> s.removePrefix("mix:").split(',').filter { it.isNotEmpty() }.toSet().takeIf { it.isNotEmpty() }?.let { Mix(it) }
        }
    }
}

/**
 * The sessions Today shows and starts, built from one set of facts per plan ([SessionBuild.Facts]), so the names on the
 * card are the exercises that start. Building the same choice again comes from the builder's cache.
 */
class TodayBuilds(private val c: AppContainer, private val today: TodayOptions?, private val weekPlan: WeekPlan?) {
    private val lock = Mutex()
    private var facts: SessionBuild.Facts? = null

    private suspend fun facts(): SessionBuild.Facts = lock.withLock { facts ?: SessionBuild.facts(c, weekPlan = weekPlan).also { facts = it } }

    suspend fun build(pick: OwnPick, minutes: Int, source: String): BuiltStart = withContext(Dispatchers.Default) {
        val f = facts()
        val req = when (pick) {
            is OwnPick.Type -> SessionType.of(pick.code).let { t -> SessionBuild.request(f, t, minutes.toDouble(), SessionBuild.laterOf(today, t)) }
            is OwnPick.Mix -> SessionBuild.pickRequest(c, f, pick.families, minutes.toDouble())
        }
        BuiltStart(SessionBuild.build(c, req), minutes, source, (pick as? OwnPick.Mix)?.families.orEmpty())
    }

    fun facts(b: BuiltStart): BuiltFacts? = b.result.exercises.takeIf { it.isNotEmpty() }
        ?.let { xs -> BuiltFacts(UiTrim.minutes(b.result.estMin), xs.map { c.catalog.bySlug(it.slug)?.nameEn ?: it.slug }) }
}
