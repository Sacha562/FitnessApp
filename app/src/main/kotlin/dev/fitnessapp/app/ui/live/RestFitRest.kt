package dev.fitnessapp.app.ui.live

import dev.fitnessapp.app.timer.RestTimerReducer
import dev.fitnessapp.data.db.local.RestTimerEntity

/**
 * D140: the rest the next set's target is refitted for (B13.7). While the rest timer that followed the side's last
 * working set runs, the rest at which it ends (adjustments included), so the card shows the target for 0:00 during
 * the rest; after a skip, the rest taken at the skip; in overtime, or without such a timer, the rest so far.
 */
object RestFitRest {
    fun seconds(lastCompletedAt: Long, timer: RestTimerEntity?, nowMs: Long): Int {
        val t = timer?.takeIf { it.purpose != RestTimerReducer.INTERVAL && it.start_wall_ms >= lastCompletedAt }
        val at = when {
            t == null -> nowMs
            t.state == RestTimerReducer.RUNNING -> maxOf(t.end_wall_ms, nowMs)
            t.state == RestTimerReducer.ENDED && t.skip_at_ms != null -> t.skip_at_ms!!
            else -> nowMs
        }
        return ((at - lastCompletedAt) / 1000L).toInt().coerceAtLeast(0)
    }

    /** What makes a timer change the refit: its end, its state and its skip. */
    fun key(timer: RestTimerEntity?): Any? = timer?.let { listOf(it.id, it.end_wall_ms, it.state, it.skip_at_ms) }
}
