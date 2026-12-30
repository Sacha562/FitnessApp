package dev.fitnessapp.data.together

/** What somebody is doing in their session (D174). */
enum class GymState(val code: String) {
    WARMUP("warmup"), SET("set"), REST("rest"), DONE("done");

    companion object {
        fun of(code: String): GymState? = entries.firstOrNull { it.code == code }
    }
}

/**
 * Where somebody is in their session, all that the other one sees of it (D170, D174): the exercise and which set, never a load,
 * a repetition or how it went. [exercise] is null for one that only its owner's phone knows.
 */
data class Progress(val state: GymState, val exercise: String? = null, val set: Int? = null, val sets: Int? = null)

enum class ChangeKind(val code: String) { SWAP("swap"), SKIP("skip") }

/** An exercise that somebody replaced by [to] or left out during the visit. The reason stays on their phone. */
data class GymChange(val id: String, val kind: ChangeKind, val from: String, val to: String? = null) {
    companion object {
        /** What stands in [to] for an exercise that only its owner's phone knows. */
        const val OWN = "own_exercise"
    }
}

/**
 * A visit while the two train, as the server has it: where the friend is ([progress], since [sinceMs]; null before they start) and
 * what they changed, in order.
 */
data class FriendNow(
    val progress: Progress?,
    val sinceMs: Long?,
    val changes: List<GymChange>,
    /** The ids of those that this user has not answered yet. */
    val open: Set<String>,
    /** The ids of this user's own changes that have arrived. */
    val arrived: Set<String>,
    /** The visit has ended. */
    val over: Boolean,
) {
    val asks: List<GymChange> get() = changes.filter { it.id in open }
}
