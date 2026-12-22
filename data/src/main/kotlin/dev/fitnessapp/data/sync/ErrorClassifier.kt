package dev.fitnessapp.data.sync

/** Error classes of ANDROID.md 9.5 / DATA_MODEL 11.8. [code] is the `sync_error.error_class` value. */
enum class SyncErrorClass(val code: String) {
    TRANSIENT("transient"),
    AUTH("auth"),
    SCHEMA_NOT_EXPOSED("schema_not_exposed"),
    SCHEMA_DRIFT("schema_drift"),
    ACCESS("access"),
    FK_ORDER("fk_order"),
    ROW_PERMANENT("row_permanent"),
    SERVER_READ_ONLY("server_read_only"),
    PAYLOAD_TOO_LARGE("payload_too_large"),
}

/** A failed request as seen by the classifier; [network] = no HTTP response at all. */
data class SyncFailure(val httpStatus: Int?, val code: String?, val network: Boolean = false, val message: String? = null)

object ErrorClassifier {
    /**
     * SQLSTATE classes that are about the rows of the request: 21 cardinality (`21000`, the same row twice in one
     * upsert), 22 data, 54 program limit (a value or statement that is too large), P0 raised by a function or trigger.
     * PostgREST sends 21, 54 and P0 as HTTP 500, but waiting never fixes them: bisection does. Read as an unreachable
     * server, one such row would end every run before the rows behind it.
     */
    private val ROW_SQLSTATE_CLASSES = setOf("21", "22", "54", "P0")

    fun classify(f: SyncFailure): SyncErrorClass {
        if (f.network || f.httpStatus == null) return SyncErrorClass.TRANSIENT
        val code = f.code.orEmpty()
        return when {
            code == "PGRST106" -> SyncErrorClass.SCHEMA_NOT_EXPOSED
            code in setOf("PGRST204", "42703", "PGRST205", "42P01") -> SyncErrorClass.SCHEMA_DRIFT
            code == "25006" -> SyncErrorClass.SERVER_READ_ONLY
            code == "57014" -> SyncErrorClass.TRANSIENT
            // Any 401 is the session (ANDROID 9.5): a 401 with `42501` is a request that went out as `anon`, without
            // the user's token; a user who is not allowed is authenticated and gets 403.
            code in setOf("PGRST301", "PGRST303") || f.httpStatus == 401 -> SyncErrorClass.AUTH
            code == "42501" -> SyncErrorClass.ACCESS
            code == "23503" -> SyncErrorClass.FK_ORDER
            code in setOf("23505", "23514", "23502") || code.take(2) in ROW_SQLSTATE_CLASSES -> SyncErrorClass.ROW_PERMANENT
            f.httpStatus == 413 -> SyncErrorClass.PAYLOAD_TOO_LARGE
            f.httpStatus == 408 || f.httpStatus == 429 || f.httpStatus >= 500 -> SyncErrorClass.TRANSIENT
            f.httpStatus == 403 -> SyncErrorClass.ACCESS
            f.httpStatus == 400 || f.httpStatus == 409 -> SyncErrorClass.ROW_PERMANENT
            else -> SyncErrorClass.TRANSIENT
        }
    }
}
