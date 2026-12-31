package dev.fitnessapp.app

import dev.fitnessapp.algo.challenge.enrollment.ImportBlock
import dev.fitnessapp.algo.challenge.fitexpr.Value
import dev.fitnessapp.algo.challenge.fitexpr.Values
import dev.fitnessapp.algo.core.registry.SemVer
import java.util.TreeMap

/** From now on the challenge cannot be read, as when a definition is missing on this phone. */
fun AppContainer.breakChallenge() = db.openHelper.writableDatabase.execSQL("UPDATE challenge_enrollments SET state_rev = state_rev + 1, definition_version = '0.0.1'")

/** Takes on the bundled one-arm pull-up challenge, in the second week of a block: on 1 December 2026 session C is planned for the next day. */
suspend fun AppContainer.enrollInOap(block: ImportBlock = ImportBlock(blockWeek = 2, mode = "normal", weekOrdinal = 7)) {
    challenges.ensureBundled()
    val row = db.challengeDefinitions().all().filter { it.slug == "oap" }.maxBy { SemVer.parse(it.version) }
    val onboard = TreeMap<String, Value>(
        mapOf(
            "bw" to Values.mass("70.7"), "wpu3rmAdded" to Values.mass("32.5"), "bwMaxReps" to Values.int(18), "anchorLoad" to Values.mass("20"),
            "pinA" to Values.pin("40"), "pinC" to Values.pin("50"), "pinHold90" to Values.pin("35"),
        ),
    )
    challenges.create(
        row.id, sortedMapOf(), onboard, block,
        challenges.definition(row.id).doc.proposals.associate { it.id to "approved" },
    )
}
