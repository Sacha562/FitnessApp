package dev.fitnessapp.app.nav

/** Navigation3 keys (ANDROID.md 7.4); the back stack is app-owned state. */
sealed interface AppKey {
    data object Main : AppKey
    data class LiveSession(val sessionId: String) : AppKey
    data class Summary(val sessionId: String) : AppKey
    data object DataSync : AppKey
    data object Equipment : AppKey
    data object Reliability : AppKey

    /** You → Calendars (UX 15.6, D39). */
    data object Calendars : AppKey

    /** You → Preferences (UX 15.4, M3.5). */
    data object Preferences : AppKey

    /** You → Prompts (UX 15.8, M4.2). */
    data object Prompts : AppKey

    /** You → Progress (UX 15.2, M4.7). */
    data object Progress : AppKey
    data object History : AppKey

    /** Settings → Friends (UX 28.2, D170). */
    data object Friends : AppKey

    /** Friends → Add a friend: the own code, or typing or scanning theirs (UX 28.2). */
    data object AddFriend : AppKey

    /** A gym visit with a friend (UX 28.3): [visitId], or a new invite when it is null, for [date] when it was opened from a day. */
    data class Visit(val visitId: String? = null, val date: String? = null) : AppKey
    data class SessionDetail(val sessionId: String) : AppKey
    data class ExerciseDetail(val exerciseId: String, val from: String) : AppKey

    /** Create a custom exercise (UX 13.5, M3.6); [name] prefills step 4 from an empty search. */
    data class CustomExercise(val name: String) : AppKey

    /** Settings → Challenges: the challenges library (UX 14.1, D114). */
    data object Challenges : AppKey

    /** The active challenge dashboard (UX 14.2). */
    data class ChallengeDashboard(val enrollmentId: String) : AppKey

    /** The challenge setup wizard for one definition (UX 14.8). */
    data class ChallengeSetup(val definitionId: String) : AppKey

    /** The test-day wizard (UX 14.9): its overview before Start ([sessionId] null), then the test session. */
    data class TestDay(val enrollmentId: String, val sessionId: String?) : AppKey

    /** Sign in again after the session expired (D94): the sign-in form over the app, the remembered account only. */
    data object SignIn : AppKey

    companion object {
        /** Saved-state form of a key, so the back stack survives recreation and process death. */
        fun encode(k: AppKey): String = when (k) {
            Main -> "main"
            is LiveSession -> "live:" + k.sessionId
            is Summary -> "summary:" + k.sessionId
            DataSync -> "data_sync"
            Equipment -> "equipment"
            Reliability -> "reliability"
            Calendars -> "calendars"
            Preferences -> "preferences"
            Prompts -> "prompts"
            Progress -> "progress"
            History -> "history"
            Friends -> "friends"
            AddFriend -> "add_friend"
            is Visit -> "visit:" + (k.visitId ?: "") + ":" + (k.date ?: "")
            is SessionDetail -> "session_detail:" + k.sessionId
            is ExerciseDetail -> "exercise:" + k.from + ":" + k.exerciseId
            is CustomExercise -> "custom_exercise:" + k.name
            Challenges -> "challenges"
            is ChallengeDashboard -> "challenge:" + k.enrollmentId
            is ChallengeSetup -> "challenge_setup:" + k.definitionId
            is TestDay -> "test_day:" + k.enrollmentId + ":" + (k.sessionId ?: "")
            SignIn -> "sign_in"
        }

        fun decode(s: String): AppKey? = when {
            s == "main" -> Main
            s.startsWith("live:") -> LiveSession(s.removePrefix("live:"))
            s.startsWith("summary:") -> Summary(s.removePrefix("summary:"))
            s == "data_sync" -> DataSync
            s == "equipment" -> Equipment
            s == "reliability" -> Reliability
            s == "calendars" -> Calendars
            s == "preferences" -> Preferences
            s == "prompts" -> Prompts
            s == "progress" -> Progress
            s == "history" -> History
            s == "friends" -> Friends
            s == "add_friend" -> AddFriend
            s.startsWith("visit:") -> s.removePrefix("visit:").split(':', limit = 2).takeIf { it.size == 2 }?.let { Visit(it[0].ifEmpty { null }, it[1].ifEmpty { null }) }
            s.startsWith("session_detail:") -> SessionDetail(s.removePrefix("session_detail:"))
            s.startsWith("custom_exercise:") -> CustomExercise(s.removePrefix("custom_exercise:"))
            s.startsWith("exercise:") -> s.removePrefix("exercise:").split(':', limit = 2).takeIf { it.size == 2 }?.let { ExerciseDetail(it[1], it[0]) }
            s == "data_sync_export" -> DataSync // a back stack saved before D128 removed the export reminder
            s == "sign_in" -> SignIn
            s == "challenges" -> Challenges
            s.startsWith("challenge:") -> ChallengeDashboard(s.removePrefix("challenge:"))
            s.startsWith("challenge_setup:") -> ChallengeSetup(s.removePrefix("challenge_setup:"))
            s.startsWith("test_day:") -> s.removePrefix("test_day:").split(':', limit = 2).takeIf { it.size == 2 }?.let { TestDay(it[0], it[1].ifEmpty { null }) }
            else -> null
        }
    }
}

/** Top-level tabs (UX 3.1, D114). */
enum class Tab { TODAY, GOALS, PLAN, EXERCISES, SETTINGS }

/** Internal route names of notification taps (ANDROID.md 7.4, C54): never deep links. */
object Routes {
    sealed interface Target {
        data object CurrentSession : Target
        data object Today : Target
        data object DataSync : Target

        /** N-UPDATE (D98): check for the release and open the update prompt. */
        data object Update : Target

        /** N-HABIT Start (ANDROID.md 17): the habit's home mini-session. */
        data class Habit(val habitId: String) : Target

        /** N-PROGRAM-UPDATE (D145) and the other challenge notifications: the Challenges dashboard. */
        data class Challenge(val enrollmentId: String) : Target

        /** The news of a visit with a friend (D173): its page. */
        data class Visit(val visitId: String) : Target
    }

    private val HABIT_ID = Regex("^[a-z][a-z0-9_]{0,63}$")
    private val UUID = Regex("^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$")

    fun parse(route: String?): Target = when (route) {
        "fitapp://session/current", "fitapp://session/current/rest" -> Target.CurrentSession
        // An N-EXPORT reminder still on screen from before D128 opens Data and sync without starting an export.
        "fitapp://you/data", "fitapp://you/data/export" -> Target.DataSync
        "fitapp://update" -> Target.Update
        else -> route?.removePrefix("fitapp://habit/")?.takeIf { it != route && HABIT_ID.matches(it) }?.let(Target::Habit)
            ?: route?.removePrefix("fitapp://challenge/")?.takeIf { it != route && UUID.matches(it) }?.let(Target::Challenge)
            ?: route?.removePrefix("fitapp://visit/")?.takeIf { it != route && UUID.matches(it) }?.let(Target::Visit)
            ?: Target.Today
    }
}
