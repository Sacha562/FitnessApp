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
 */
class AccountStore(context: Context, private val legacyServerUrl: String) {
    private val prefs = context.applicationContext.getSharedPreferences("account", Context.MODE_PRIVATE)

    fun userId(): String? = prefs.getString(KEY_USER_ID, null)

    fun email(): String? = prefs.getString(KEY_EMAIL, null)

    fun mode(): AccountMode = when {
        userId() == null -> AccountMode.NONE
        prefs.getString(KEY_MODE, null) == MODE_LOCAL -> AccountMode.LOCAL
        else -> AccountMode.SERVER
    }

    /** The server a `SERVER` account belongs to; null for `NONE` and `LOCAL`. */
    fun serverUrl(): String? = if (mode() == AccountMode.SERVER) normalize(prefs.getString(KEY_SERVER_URL, null) ?: legacyServerUrl) else null

    fun isLocal(): Boolean = mode() == AccountMode.LOCAL

    /** A signed-in account whose server is not [currentUrl] (D153): its data must move to an account there. */
    fun serverMoved(currentUrl: String): Boolean = mode() == AccountMode.SERVER && serverUrl() != normalize(currentUrl)

    /** Rows may be queued, pushed and pulled (D152): a `SERVER` account on [currentUrl]. */
    fun syncsWith(currentUrl: String): Boolean = mode() == AccountMode.SERVER && serverUrl() == normalize(currentUrl)

    /** A signed-in account on [serverUrl] (mode `SERVER`). */
    @Synchronized
    fun remember(userId: String, email: String?, serverUrl: String) {
        val url = normalize(serverUrl)
        if (userId == userId() && email == email() && mode() == AccountMode.SERVER && prefs.getString(KEY_SERVER_URL, null) == url) return
        prefs.edit()
            .putString(KEY_USER_ID, userId).putString(KEY_EMAIL, email)
            .putString(KEY_MODE, MODE_SERVER).putString(KEY_SERVER_URL, url)
            .commit()
    }

    /** "Use without an account" (D152): a new random local user id; returns it. */
    @Synchronized
    fun startLocal(): String {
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

    /** The rows have moved (D153): the phone now belongs to the new account on its server. */
    @Synchronized
    fun completeAdoption() {
        val p = pendingAdoption() ?: return
        prefs.edit()
            .putString(KEY_USER_ID, p.toUserId).putString(KEY_EMAIL, p.email)
            .putString(KEY_MODE, MODE_SERVER).putString(KEY_SERVER_URL, p.serverUrl)
            .remove(KEY_ADOPT_FROM).remove(KEY_ADOPT_TO).remove(KEY_ADOPT_EMAIL).remove(KEY_ADOPT_URL)
            .commit()
    }

    /** Drops a recorded move that never touched a row (the account was refused before the transaction). */
    @Synchronized
    fun cancelAdoption() {
        prefs.edit().remove(KEY_ADOPT_FROM).remove(KEY_ADOPT_TO).remove(KEY_ADOPT_EMAIL).remove(KEY_ADOPT_URL).commit()
    }

    @Synchronized
    fun forget() {
        prefs.edit().clear().commit()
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
        const val MODE_LOCAL = "local"
        const val MODE_SERVER = "server"

        fun normalize(url: String): String = url.trim().trimEnd('/').lowercase()
    }
}
