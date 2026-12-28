package dev.fitnessapp.data.repo

import dev.fitnessapp.data.db.Scaled
import dev.fitnessapp.data.db.entity.SetLogEntity

/**
 * The ranges the server accepts for typed and measured values (CHECK constraints of `fitness.set_logs` and the
 * bodyweight columns, DATA_MODEL 9.6.4; D165). They are part of the schema, not tunable numbers: a migration that changes
 * a check changes its value here. `SyncEndToEndTest` uploads a set at every limit.
 */
object ServerLimits {
    const val REPS_MAX = 100
    const val DURATION_S_MAX = 3_600.0
    const val ECC_S_MAX = 60.0

    /** The largest value of `numeric(6,1)`, 27.8 hours: a workout left open gives a rest of hours (migration 099). */
    const val REST_BEFORE_S_MAX = 99_999.9
    const val REST_ADJUST_S_MAX = 900
    val BODYWEIGHT_KG = 20.0..300.0
}

/**
 * This set with its typed and measured values inside the server's ranges (D165). The server refuses a row with a value
 * outside them, and every retry sends the same row, so an out-of-range value must never be stored.
 */
internal fun SetLogEntity.withinServerLimits(): SetLogEntity = copy(
    reps = reps?.coerceIn(0, ServerLimits.REPS_MAX),
    duration_s = duration_s?.coerceIn(0, Scaled.fromDouble(ServerLimits.DURATION_S_MAX, 1)),
    ecc_s_actual = ecc_s_actual?.coerceIn(0, Scaled.fromDouble(ServerLimits.ECC_S_MAX, 1)),
    rest_before_s = rest_before_s?.coerceIn(0, Scaled.fromDouble(ServerLimits.REST_BEFORE_S_MAX, 1)),
    rest_adjust_s = rest_adjust_s?.coerceIn(-ServerLimits.REST_ADJUST_S_MAX, ServerLimits.REST_ADJUST_S_MAX),
    started_at = started_at?.coerceAtMost(completed_at),
)
