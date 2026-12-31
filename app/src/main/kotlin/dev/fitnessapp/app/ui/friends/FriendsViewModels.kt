package dev.fitnessapp.app.ui.friends

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.fitnessapp.data.db.local.FriendEntity
import dev.fitnessapp.data.repo.ProfileRepository
import dev.fitnessapp.data.together.CodeResult
import dev.fitnessapp.data.together.CodeVia
import dev.fitnessapp.data.together.FriendCode
import dev.fitnessapp.data.together.FriendName
import dev.fitnessapp.data.together.FriendsRepository
import dev.fitnessapp.data.together.OpenCode
import dev.fitnessapp.data.together.ShownCode
import dev.fitnessapp.data.together.TogetherException
import dev.fitnessapp.data.together.TogetherFailure
import dev.fitnessapp.data.together.Visit
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** A visit or invite in the list: "Thursday at 18:00", "Waiting for Sanne". */
data class VisitLine(val id: String, val friend: String, val title: String, val status: String)

/** The friends page: [friends] is null until the phone's own copy is read, [message] says why the server did not answer. */
data class FriendsUi(val friends: List<FriendEntity>? = null, val message: String? = null, val visits: List<VisitLine> = emptyList())

/** Settings → Friends (UX 28.2): the friends, and what the user has planned with them ([line] is null for a visit that is over). */
class FriendsViewModel(
    private val friends: FriendsRepository, visits: Flow<List<Visit>>, private val unfriend: suspend (String) -> Unit, line: (Visit, String) -> Pair<String, String>?,
) : ViewModel() {
    private val message = MutableStateFlow<String?>(null)
    val ui: StateFlow<FriendsUi> = combine(friends.observe(), message, visits) { people, m, all ->
        val names = people.associate { it.friend_id to it.name }
        FriendsUi(people, m, all.mapNotNull { v -> names[v.friendId]?.let { n -> line(v, n)?.let { (title, status) -> VisitLine(v.id, n, title, status) } } })
    }.stateIn(viewModelScope, SharingStarted.Eagerly, FriendsUi())

    /** Every time the page shows. Without a connection the phone's own copy is good enough and nothing is said. */
    fun refresh() = ask(quietOffline = true) { friends.refresh() }

    fun remove(friendId: String) = ask { unfriend(friendId) }

    private fun ask(quietOffline: Boolean = false, block: suspend () -> Unit) {
        viewModelScope.launch {
            message.value = try {
                block()
                null
            } catch (e: TogetherException) {
                if (quietOffline && e.failure == TogetherFailure.Offline) null else FriendTexts.failure(e.failure)
            }
        }
    }
}

enum class AddStep { LOADING, NAME, CODE, TYPE, DONE }

data class AddFriendUi(
    val step: AddStep = AddStep.LOADING,
    /** What the friend will see; empty until it is known. */
    val name: String = "",
    val code: OpenCode? = null,
    val typed: String = "",
    val busy: Boolean = false,
    val message: String? = null,
    /** [message] is about something that can work the next time without a change. */
    val retry: Boolean = false,
    /** Why there is no [code] to show, until the user tries again. It stands apart from [message], which is about what they did. */
    val codeError: String? = null,
    /** The new friend's name. */
    val added: String? = null,
)

/** Friends → Add a friend (UX 28.2): the name, the own code while it waits to be used, and a friend's code. */
class AddFriendViewModel(
    private val friends: FriendsRepository,
    private val profiles: ProfileRepository,
    private val newId: () -> String,
    private val pollMs: Long,
    /** Somebody can use the code that shows until this time, also when the page is closed by then. */
    private val onCode: (untilMs: Long) -> Unit,
) : ViewModel() {
    private val state = MutableStateFlow(AddFriendUi())
    val ui: StateFlow<AddFriendUi> = state

    /** The friends from before the code was shown: one who is not among them has used it. */
    private var known: Set<String>? = null

    /** The code that got no answer and the id it was sent with; sending both again cannot count as a second try. */
    private var unanswered: Pair<String, String>? = null

    init {
        viewModelScope.launch {
            val name = profiles.get()?.display_name?.let(FriendName::clean)
            state.update { if (name == null) it.copy(step = AddStep.NAME) else it.copy(step = AddStep.CODE, name = name) }
        }
    }

    // ------------------------------------------------------------------------------------------ the name

    fun changeName() = state.update { it.copy(step = AddStep.NAME, message = null, retry = false) }

    fun saveName(text: String) {
        val name = FriendName.clean(text)
        if (name == null) {
            state.update { it.copy(message = FriendTexts.NO_NAME) }
            return
        }
        viewModelScope.launch {
            if (name != state.value.name) profiles.setDisplayName(name)
            // The code carries the name, so a new name needs a new code.
            state.update { it.copy(step = AddStep.CODE, name = name, code = it.code?.takeIf { c -> c.name == name }, message = null, retry = false, codeError = null) }
        }
    }

    // ------------------------------------------------------------------------------------------ the own code

    /** Gets the own code and waits until somebody has used it. The page runs this while the code is on the screen. */
    suspend fun watchCode() {
        while (true) {
            val code = state.value.code
            try {
                if (code == null) {
                    if (known == null) known = friends.refresh().map { it.friend_id }.toSet()
                    val new = friends.code(state.value.name)
                    onCode(new.expiresAtMs)
                    state.update { it.copy(code = new) }
                } else {
                    when (val now = friends.check(code, known.orEmpty())) {
                        ShownCode.Open -> {}
                        is ShownCode.Used -> return added(now.friend)
                        ShownCode.Gone -> {
                            state.update { it.copy(code = null) }
                            continue
                        }
                    }
                }
            } catch (e: TogetherException) {
                // A code on the screen stays good while this phone has no connection; the friend's phone needs one.
                if (code == null) return state.update { it.copy(codeError = FriendTexts.failure(e.failure)) }
            }
            delay(pollMs)
        }
    }

    // ------------------------------------------------------------------------------------------ a friend's code

    fun startTyping() = state.update { it.copy(step = AddStep.TYPE, typed = "", message = null, retry = false) }

    fun type(char: Char) {
        val s = state.value
        if (s.busy || char !in FriendCode.ALPHABET) return
        // After a refused code the next character starts a new one.
        val typed = (if (s.typed.length == FriendCode.LENGTH) "" else s.typed) + char
        state.update { it.copy(typed = typed, message = null, retry = false) }
        if (typed.length == FriendCode.LENGTH) enter(typed, CodeVia.TYPED)
    }

    fun erase() {
        if (!state.value.busy) state.update { it.copy(typed = it.typed.dropLast(1), message = null, retry = false) }
    }

    fun paste(text: String) {
        val code = FriendCode.find(text)
        if (code == null) {
            state.update { it.copy(message = FriendTexts.NOTHING_TO_PASTE, retry = false) }
            return
        }
        state.update { it.copy(typed = code) }
        enter(code, CodeVia.TYPED)
    }

    fun scanned(result: ScanResult) {
        when (result) {
            ScanResult.Cancelled -> {}
            ScanResult.NotReady -> state.update { it.copy(message = FriendTexts.NO_SCANNER, retry = false) }
            is ScanResult.Read -> when (val code = FriendCode.fromQr(result.text)) {
                null -> state.update { it.copy(message = FriendTexts.NOT_OURS, retry = false) }
                else -> {
                    // Shown in the boxes of the typing page, where a refused code can be corrected.
                    state.update { it.copy(step = AddStep.TYPE, typed = code) }
                    enter(code, CodeVia.SCAN)
                }
            }
        }
    }

    /** "Try again" after a request that got no answer. */
    fun retry() {
        val s = state.value
        state.update { it.copy(message = null, retry = false, codeError = null) }
        if (s.step == AddStep.TYPE && s.typed.length == FriendCode.LENGTH) enter(s.typed, CodeVia.TYPED)
    }

    private fun enter(code: String, via: CodeVia) {
        if (state.value.busy) return
        state.update { it.copy(busy = true, message = null, retry = false) }
        viewModelScope.launch {
            val id = unanswered?.takeIf { it.first == code }?.second ?: newId()
            unanswered = code to id
            try {
                val result = friends.enter(id, state.value.name, code, via)
                unanswered = null
                when (result) {
                    is CodeResult.Added -> added(result.friend)
                    CodeResult.Own -> state.update { it.copy(busy = false, message = FriendTexts.OWN) }
                    CodeResult.Wrong -> state.update { it.copy(busy = false, message = FriendTexts.WRONG) }
                }
            } catch (e: TogetherException) {
                if (e.failure is TogetherFailure.Refused) unanswered = null
                failed(e.failure)
            }
        }
    }

    // ------------------------------------------------------------------------------------------

    /** Back inside the page; false when there is nothing to go back to and the page closes. */
    fun back(): Boolean {
        val s = state.value
        if (s.step != AddStep.TYPE && !(s.step == AddStep.NAME && s.name.isNotEmpty())) return false
        state.update { it.copy(step = AddStep.CODE, message = null, retry = false, codeError = null) }
        return true
    }

    private fun added(friend: FriendEntity) = state.update { it.copy(step = AddStep.DONE, added = friend.name, busy = false, message = null, retry = false) }

    private fun failed(f: TogetherFailure) =
        state.update { it.copy(busy = false, message = FriendTexts.failure(f), retry = f !is TogetherFailure.Refused && f != TogetherFailure.SignedOut) }
}
