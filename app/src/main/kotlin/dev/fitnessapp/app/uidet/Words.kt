package dev.fitnessapp.app.uidet

import java.time.LocalTime
import java.util.Locale

/** Small parts of the app's sentences. */
object Words {
    /** "legs", "legs and push", "legs, push and core". */
    fun list(items: List<String>): String = if (items.size < 2) items.firstOrNull().orEmpty() else items.dropLast(1).joinToString(", ") + " and " + items.last()

    fun clock(t: LocalTime): String = "%02d:%02d".format(Locale.ROOT, t.hour, t.minute)

    fun sets(n: Int): String = if (n == 1) "1 set" else "$n sets"

    /** The name of an exercise or a machine inside a sentence: "bench press", "Bulgarian split squat", "triceps pushdown (rope)". */
    fun inline(name: String): String {
        val first = name.substringBefore(' ')
        val proper = first in PROPER || first.drop(1).any(Char::isUpperCase) || first.getOrNull(1) == '-'
        val low = if (proper) name else name.replaceFirstChar(Char::lowercase)
        val comma = low.indexOf(", ")
        // A comma would read as the end of the name.
        return if (comma < 0 || low.indexOf('(') in 0 until comma) low else low.substring(0, comma) + " (" + low.substring(comma + 2) + ")"
    }

    /** [inline] at the start of a sentence: "Bench press", "Triceps pushdown (rope)". */
    fun start(name: String): String = inline(name).replaceFirstChar(Char::uppercase)

    /** [inline] for what somebody does or swaps to: "bench press", but "the chest press machine". */
    fun the(name: String): String = inline(name).let { if (it.substringAfterLast(' ') in THINGS) "the $it" else it }

    private val THINGS = setOf("machine", "bike")

    /** Words at the start of an exercise name that are names themselves. */
    private val PROPER = setOf("Bayesian", "Bulgarian", "Pallof", "Romanian", "Russian", "Smith")
}
