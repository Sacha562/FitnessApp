package dev.fitnessapp.data.device

import android.content.Context
import java.time.Instant
import java.util.UUID

/**
 * Per-install identity used by sync (DATA_MODEL 6.2): a random device id generated at install (the LWW
 * tie-break) and strictly increasing client timestamps per device: max(now_ms, last_issued_ms + 1).
 *
 * The sign-out erase (D155) gives the phone a new device id with [rotate]: the pull skips rows that carry the phone's
 * own device id, so with the old id a later sign-in would get back nothing this phone wrote. The clock's high-water
 * mark stays, so the new id's `client_updated_at` values still follow every value the phone issued before. Every
 * reader asks [deviceId] per use; nothing caches the id.
 */
class DeviceIdentity(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("device_identity", Context.MODE_PRIVATE)

    @Synchronized
    fun deviceId(): String =
        prefs.getString(KEY_DEVICE_ID, null) ?: UUID.randomUUID().toString().also {
            prefs.edit().putString(KEY_DEVICE_ID, it).commit()
        }

    /**
     * D155: a new random device id; returns it. The last issued `client_updated_at` stays, and the old id is kept
     * among the [formerIds], so rows this phone wrote before stay recognisable as its own ([isThisDevice]).
     */
    @Synchronized
    fun rotate(): String {
        val old = prefs.getString(KEY_DEVICE_ID, null)
        val next = UUID.randomUUID().toString()
        val former = formerIds() + listOfNotNull(old)
        prefs.edit().putString(KEY_DEVICE_ID, next).putString(KEY_FORMER_IDS, former.joinToString(",")).commit()
        return next
    }

    /** The device ids this phone had before a [rotate], oldest first. */
    @Synchronized
    fun formerIds(): List<String> = prefs.getString(KEY_FORMER_IDS, null)?.split(',')?.filter { it.isNotEmpty() }.orEmpty()

    /** Whether [id] is this phone's device id, now or before a [rotate] (e.g. `calendar_events.source_device_id`). */
    @Synchronized
    fun isThisDevice(id: String): Boolean = id == deviceId() || id in formerIds()

    @Synchronized
    fun nextClientTimestamp(now: Instant): Instant {
        val last = prefs.getLong(KEY_LAST_MS, 0L)
        val issued = maxOf(now.toEpochMilli(), last + 1)
        prefs.edit().putLong(KEY_LAST_MS, issued).commit()
        return Instant.ofEpochMilli(issued)
    }

    /** The last issued `client_updated_at` (the local-only `device` row of the full export, DATA_MODEL 15.5). */
    @Synchronized
    fun lastIssuedMs(): Long = prefs.getLong(KEY_LAST_MS, 0L)

    private companion object {
        const val KEY_DEVICE_ID = "device_id"
        const val KEY_FORMER_IDS = "former_device_ids"
        const val KEY_LAST_MS = "last_client_updated_ms"
    }
}
