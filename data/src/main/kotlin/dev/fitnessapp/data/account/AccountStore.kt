package dev.fitnessapp.data.account

import android.content.Context
import java.util.UUID

/** Who the phone's rows belong to (D152): nobody yet, a local-only user, or an account on a server. */
enum class AccountMode { NONE, LOCAL, SERVER }

/** A move into an account that was recorded but not finished (D153): resumed at the next app start. */
data class PendingAdoption(val fromUserId: String, val toUserId: String, val email: String?, val serverUrl: String)

/**
 * The phone's account (DATA_MODEL 11.2, D152, D153). Writes stay possible offline after the access token
 * expired: the auth client reports no user while a refresh fails, but local rows still belong to this id.
 *
 * - `SERVER`: a signed-in account on [serverUrl]. Installs from before D152 stored no mode and no URL; they are
 *   `SERVER` accounts on [legacyServerUrl] (the shared project).
 * - `LOCAL`: "Use without an account": a random local id, no email, never synced.
 *
 * Uploads and sync run only while [syncsWith] the build's server URL (D152): a `SERVER` account whose server is
 * not the build's ("moved", D153) behaves like a local one until its data moves into an account on the new server.
 *
 * Sign-out (D155) keeps the account and its rows and only sets [signedOut]: the rows are still queued for upload, but
 * nothing syncs until the same account signs in again ([remember] clears the flag). Another account gets the phone only
 * after the erase, which forgets the account and sets a marker in one commit ([beginWipe]) and removes the marker when
 * the phone is empty ([endWipe]). While the marker is set the phone has no account, and neither [startLocal] nor
 * [remember] can give it one: the erase finishes first (at the next app start if the app died mid-way).
 */
class AccountStore(context: Context, private val legacyServerUrl: String) {
    private val prefs = context.applicationContext.getSharedPreferences("account", Context.MODE_PRIVATE)

    fun userId(): String? = prefs.getString(KEY_USER_ID, null)

    fun email(): String? = prefs.getString(KEY_EMAIL, null)

    fun mode(): AccountMode = when {
        userId() == null || wipePending() -> AccountMode.NONE
        prefs.getString(KEY_MODE, null) == MODE_LOCAL -> AccountMode.LOCAL
        else -> AccountMode.SERVER
    }

    /** The server a `SERVER` account belongs to; null for `NONE` and `LOCAL`. */
    fun serverUrl(): String? = if (mode() == AccountMode.SERVER) normalize(prefs.getString(KEY_SERVER_URL, null) ?: legacyServerUrl) else null

    fun isLocal(): Boolean = mode() == AccountMode.LOCAL

    /** A signed-in account whose server is not [currentUrl] (D153): its data must move to an account there. */
    fun serverMoved(currentUrl: String): Boolean = mode() == AccountMode.SERVER && serverUrl() != normalize(currentUrl)

    /**
     * The phone's rows must move into an account on [currentUrl] before they can sync (D153): a `LOCAL` phone, or a
     * `SERVER` account whose server moved. Not the same as "does not sync": a build without sync (the sandbox, F27)
     * has a normal account that needs no move.
     */
    fun needsMove(currentUrl: String): Boolean = mode() == AccountMode.LOCAL || serverMoved(currentUrl)

    /**
     * The phone's rows belong to an account on [currentUrl] (D152): a `SERVER` account there. Its rows are queued for
     * upload, also while it is [signedOut] (D155); they are pushed and pulled only while it is signed in.
     */
    fun syncsWith(currentUrl: String): Boolean = mode() == AccountMode.SERVER && serverUrl() == normalize(currentUrl)

    /**
     * D155: the `SERVER` account signed out. The phone keeps its rows and the account (user id, email, server), the app
     * works offline and nothing syncs until the same account signs in again ([remember] clears the flag). Another
     * account gets the phone only after the erase ([beginWipe]), which drops the flag with the account.
     */
    fun signedOut(): Boolean = mode() == AccountMode.SERVER && prefs.getBoolean(KEY_SIGNED_OUT, false)

    /** D155: sign-out keeps the account and its rows and stops sync; a no-op without a `SERVER` account. */
    @Synchronized
    fun markSignedOut() {
        if (mode() != AccountMode.SERVER) return
        prefs.edit().putBoolean(KEY_SIGNED_OUT, true).commit()
    }

    /**
     * A signed-in account on [serverUrl] (mode `SERVER`); the same account signing in again clears [signedOut] (D155).
     * Ignored for another user id while the phone's rows belong to an id that must move first (D153): a `LOCAL` phone,
     * or a `SERVER` account whose server moved. Switching then would leave every row with the old id; the move
     * ([beginAdoption] .. [completeAdoption]) does that switch. Also ignored for another user id on any `SERVER` phone,
     * signed in or out (D155): its rows belong to that account, and another account gets the phone only after the erase
     * (mode `NONE`).
     */
    @Synchronized
    fun remember(userId: String, email: String?, serverUrl: String) {
        if (wipePending()) return // D155: the erase finishes before the phone gets an account
        val url = normalize(serverUrl)
        val same = userId == userId()
        if (same && email == email() && mode() == AccountMode.SERVER && prefs.getString(KEY_SERVER_URL, null) == url && !signedOut()) return
        // Another account only on a phone without one (D153, D155): a LOCAL or moved phone moves its rows first, and a
        // SERVER phone (signed in or out) gets another account only after the erase.
        if (!same && mode() != AccountMode.NONE) return
        val edit = prefs.edit()
            .putString(KEY_USER_ID, userId).putString(KEY_EMAIL, email)
            .putString(KEY_MODE, MODE_SERVER).putString(KEY_SERVER_URL, url)
            .remove(KEY_SIGNED_OUT)
        // Another account: a sweep left by an earlier move (D153) belongs to the previous one.
        if (userId != userId()) edit.remove(KEY_SWEEP_FROM)
        edit.commit()
    }

    /** "Use without an account" (D152): a new random local user id; returns it. Refused while an erase is pending (D155). */
    @Synchronized
    fun startLocal(): String {
        check(!wipePending()) { "erase pending" }
        val id = UUID.randomUUID().toString()
        prefs.edit().clear().putString(KEY_USER_ID, id).putString(KEY_MODE, MODE_LOCAL).commit()
        return id
    }

    /** Records a move into an account before any row changes (D153), so a crash mid-way resumes it. */
    @Synchronized
    fun beginAdoption(toUserId: String, email: String?, serverUrl: String) {
        val from = requireNotNull(userId()) { "no account to move" }
        prefs.edit()
            .putString(KEY_ADOPT_FROM, from).putString(KEY_ADOPT_TO, toUserId)
            .putString(KEY_ADOPT_EMAIL, email).putString(KEY_ADOPT_URL, normalize(serverUrl))
            .commit()
    }

    fun pendingAdoption(): PendingAdoption? {
        val from = prefs.getString(KEY_ADOPT_FROM, null) ?: return null
        val to = prefs.getString(KEY_ADOPT_TO, null) ?: return null
        val url = prefs.getString(KEY_ADOPT_URL, null) ?: return null
        return PendingAdoption(from, to, prefs.getString(KEY_ADOPT_EMAIL, null), url)
    }

    /**
     * The rows have moved (D153): the phone now belongs to the new account on its server. The old id is kept as
     * [sweepFrom] until the next app start has moved any row a writer still wrote with it.
     */
    @Synchronized
    fun completeAdoption() {
        val p = pendingAdoption() ?: return
        prefs.edit()
            .putString(KEY_USER_ID, p.toUserId).putString(KEY_EMAIL, p.email)
            .putString(KEY_MODE, MODE_SERVER).putString(KEY_SERVER_URL, p.serverUrl)
            .remove(KEY_ADOPT_FROM).remove(KEY_ADOPT_TO).remove(KEY_ADOPT_EMAIL).remove(KEY_ADOPT_URL)
            .remove(KEY_SIGNED_OUT) // the account the phone moved into is signed in
            .putString(KEY_SWEEP_FROM, p.fromUserId)
            .commit()
    }

    /**
     * The id a finished move (D153) left behind, while the phone belongs to the account it moved into. A writer that
     * read the old id just before the move completed can still commit a row with it afterwards; the next app start
     * moves such rows (before any other write, so none can follow) and then calls [clearSweep].
     */
    fun sweepFrom(): String? = prefs.getString(KEY_SWEEP_FROM, null)?.takeIf { mode() == AccountMode.SERVER }

    @Synchronized
    fun clearSweep() {
        prefs.edit().remove(KEY_SWEEP_FROM).commit()
    }

    /** Drops a recorded move that never touched a row (the account was refused before the transaction). */
    @Synchronized
    fun cancelAdoption() {
        prefs.edit().remove(KEY_ADOPT_FROM).remove(KEY_ADOPT_TO).remove(KEY_ADOPT_EMAIL).remove(KEY_ADOPT_URL).commit()
    }

    /** Forgets the account, a recorded move, a sweep and a sign-out (D155). An unfinished erase (D155) stays recorded. */
    @Synchronized
    fun forget() {
        val wiping = wipePending()
        prefs.edit().clear().apply { if (wiping) putBoolean(KEY_WIPE_PENDING, true) }.commit()
    }

    /**
     * D155: the erase begins. Forgets the account (with any recorded move, sweep or sign-out) and records the erase, in
     * one commit, so no moment exists where the account is gone but the erase is not recorded, or the reverse.
     */
    @Synchronized
    fun beginWipe() {
        prefs.edit().clear().putBoolean(KEY_WIPE_PENDING, true).commit()
    }

    /** An erase began and did not finish (D155); the next app start finishes it before anything else. */
    fun wipePending(): Boolean = prefs.getBoolean(KEY_WIPE_PENDING, false)

    /** D155: the phone is empty; the erase is no longer recorded. */
    @Synchronized
    fun endWipe() {
        prefs.edit().remove(KEY_WIPE_PENDING).commit()
    }

    private companion object {
        const val KEY_USER_ID = "user_id"
        const val KEY_EMAIL = "email"
        const val KEY_MODE = "mode"
        const val KEY_SERVER_URL = "server_url"
        const val KEY_ADOPT_FROM = "adopt_from"
        const val KEY_ADOPT_TO = "adopt_to"
        const val KEY_ADOPT_EMAIL = "adopt_email"
        const val KEY_ADOPT_URL = "adopt_url"
        const val KEY_SWEEP_FROM = "sweep_from"
        const val KEY_WIPE_PENDING = "wipe_pending"
        const val KEY_SIGNED_OUT = "signed_out"
        const val MODE_LOCAL = "local"
        const val MODE_SERVER = "server"

        fun normalize(url: String): String = url.trim().trimEnd('/').lowercase()
    }
}
