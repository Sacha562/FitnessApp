package dev.fitnessapp.app.push

import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
import dev.fitnessapp.app.FitnessApplication
import kotlinx.coroutines.runBlocking

/**
 * Where Google's messages and its answers to a registration arrive (D173), also while the app is closed. Google calls it on a
 * thread of its own and lets the process go when it returns, so it waits for [Push].
 */
class PushService : FirebaseMessagingService() {
    private val push get() = (application as FitnessApplication).container.push

    override fun onCreate() {
        super.onCreate()
        // A message can be what starts the app.
        FirebaseGateway.start(this)
    }

    override fun onRegistered(installationId: String) = runBlocking { push.registered(installationId) }

    override fun onMessageReceived(message: RemoteMessage) = runBlocking { push.received(message.data["kind"], message.data["visit"]) }

    /** Google had messages for this phone and gave up on them. */
    override fun onDeletedMessages() = runBlocking { push.received(null, null) }
}
