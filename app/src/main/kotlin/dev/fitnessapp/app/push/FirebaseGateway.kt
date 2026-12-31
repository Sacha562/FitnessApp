package dev.fitnessapp.app.push

import android.content.Context
import com.google.android.gms.tasks.Task
import com.google.firebase.FirebaseApp
import com.google.firebase.FirebaseOptions
import com.google.firebase.installations.FirebaseInstallations
import com.google.firebase.messaging.FirebaseMessaging
import dev.fitnessapp.app.BuildConfig
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.suspendCancellableCoroutine

/** Google's side of push messages; behind an interface for tests. Both requests throw when they do not work. */
interface PushGateway {
    /** False in a build without the values of a Firebase project (ANDROID 5.3): such an app does without push messages. */
    val available: Boolean

    /** Asks for messages to this phone. What Google knows it as comes to [PushService.onRegistered], also when that is as before. */
    suspend fun register()

    /** Google has no messages for this phone any more, and forgets what it knew it as. */
    suspend fun unregister()
}

/**
 * Firebase Cloud Messaging (D173). Google's library does nothing until [start], which only [Push] and a message that has come lead
 * to: the manifest takes out what would start it together with the app.
 */
class FirebaseGateway(private val context: Context) : PushGateway {
    override val available: Boolean get() = Companion.available

    override suspend fun register() {
        if (start(context)) FirebaseMessaging.getInstance().register().done()
    }

    override suspend fun unregister() {
        if (!start(context)) return
        FirebaseMessaging.getInstance().unregister().done()
        // Google would keep the id itself for 270 days. The next registration gets a new one.
        FirebaseInstallations.getInstance().delete().done()
    }

    private suspend fun Task<*>.done(): Unit = suspendCancellableCoroutine { cont ->
        // On the thread that has the answer: the main thread may be the one that waits.
        addOnCompleteListener(Runnable::run) { t -> if (t.isSuccessful) cont.resume(Unit) else cont.resumeWithException(t.exception ?: IllegalStateException("cancelled")) }
    }

    companion object {
        private val available: Boolean
            get() = BuildConfig.FIREBASE_PROJECT_ID.isNotEmpty() && BuildConfig.FIREBASE_APP_ID.isNotEmpty() && BuildConfig.FIREBASE_API_KEY.isNotEmpty()

        /** Starts Google's library with the values of this build; false when it has none. */
        @Synchronized
        fun start(context: Context): Boolean {
            if (!available) return false
            if (FirebaseApp.getApps(context).isEmpty()) {
                FirebaseApp.initializeApp(
                    context,
                    FirebaseOptions.Builder().setProjectId(BuildConfig.FIREBASE_PROJECT_ID).setApplicationId(BuildConfig.FIREBASE_APP_ID).setApiKey(BuildConfig.FIREBASE_API_KEY).build(),
                )
            }
            return true
        }
    }
}
