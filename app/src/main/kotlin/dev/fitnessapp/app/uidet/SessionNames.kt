package dev.fitnessapp.app.uidet

import dev.fitnessapp.algo.planning.allocator.SessionType
import dev.fitnessapp.app.together.PlannedVisit

/** The app's one set of names for general sessions (UX 9.5, D166): Today, the custom session, the plan and the add-on use it. */
object SessionNames {
    /** The parts of a custom session in the order of the sheet and of a title. */
    val PARTS: List<String> = listOf("LEGS", "PUSH", "PULL", "CORE")

    fun type(t: SessionType): String = mix(t.families.toSet())

    fun type(code: String?): String? = code?.let { runCatching { SessionType.of(it) }.getOrNull() }?.let(::type)

    /** "Legs + push", "Upper body + core", "Full body": the title of a mix of families; empty for none. */
    fun mix(families: Set<String>): String {
        val main = families - "CORE"
        val name = when (main) {
            emptySet<String>() -> return if ("CORE" in families) "Core" else ""
            setOf("LEGS", "PUSH", "PULL") -> "Full body"
            setOf("PUSH", "PULL") -> "Upper body"
            else -> PARTS.filter { it in main }.joinToString(" + ") { part(it) }.lowercase().replaceFirstChar(Char::uppercase)
        }
        return if ("CORE" in families) "$name + core" else name
    }

    fun part(family: String): String = family.lowercase().replaceFirstChar(Char::uppercase)

    /** A logged session's name: "Session A", "Test day" ([testSlot]), "Legs + push", "Gym session" for an empty one. */
    fun logged(slot: String?, families: List<String>, testSlot: String = "TEST"): String = when {
        slot == testSlot -> "Test day"
        slot != null -> "Session $slot"
        else -> families.map { it.uppercase() }.toSet().let { if ("FULL" in it) "Full body" else mix(it) }.ifEmpty { "Gym session" }
    }

    /** The engine's label of 7.5 ("Legs + push + rear delts"), with the short name when it lists two or three whole families. */
    fun label(engine: String): String = when (engine) {
        "Legs + push + pull" -> "Full body"
        "Push + pull" -> "Upper body"
        else -> engine
    }

    /** The user's own session of a visit with a friend: "Legs + push", "Session A", or "Gym" until there is a plan. */
    fun ofVisit(v: PlannedVisit): String = v.slot?.let { logged(it, emptyList()) } ?: v.type?.let(::type) ?: "Gym"

    /** "Legs + push with Sanne". */
    fun visit(v: PlannedVisit): String = "${ofVisit(v)} with ${v.friend}"

    /** "legs + push" inside a sentence or after "Start". */
    fun inline(title: String): String = title.replaceFirstChar(Char::lowercase)
}
