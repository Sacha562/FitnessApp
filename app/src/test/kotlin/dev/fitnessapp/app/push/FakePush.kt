package dev.fitnessapp.app.push

import dev.fitnessapp.data.together.PushRemote
import dev.fitnessapp.data.together.TogetherException
import dev.fitnessapp.data.together.TogetherFailure
import kotlinx.coroutines.awaitCancellation
import java.util.concurrent.CopyOnWriteArrayList

/** Google as far as this phone knows it: it calls the phone [phone] and says so to [registered], as the app's service does. */
class FakeGoogle : PushGateway {
    override var available = true
    var phone = "phone-1"
    var fails = false
    lateinit var registered: suspend (String) -> Unit
    val calls = CopyOnWriteArrayList<String>()

    override suspend fun register() {
        calls += "register"
        check(!fails) { "no Google here" }
        registered(phone)
    }

    override suspend fun unregister() {
        calls += "unregister"
        check(!fails) { "no Google here" }
    }
}

/** The server's side of push messages: the [phones] of the account, and the visits whose friend was [told]. */
class FakePushServer : PushRemote {
    val phones = CopyOnWriteArrayList<String>()
    val told = CopyOnWriteArrayList<String>()
    val calls = CopyOnWriteArrayList<String>()
    var failure: TogetherFailure? = null

    /** It takes a request and never answers. */
    var hangs = false
    var onTell: () -> Unit = {}

    private suspend fun answer(name: String) {
        calls += name
        if (hangs) awaitCancellation()
        failure?.let { throw TogetherException(it) }
    }

    override suspend fun register(installationId: String) {
        answer("register")
        if (installationId !in phones) phones += installationId
    }

    override suspend fun unregister(installationId: String) {
        answer("unregister")
        phones -= installationId
    }

    override suspend fun tell(visitId: String) {
        answer("tell")
        onTell()
        told += visitId
    }
}
