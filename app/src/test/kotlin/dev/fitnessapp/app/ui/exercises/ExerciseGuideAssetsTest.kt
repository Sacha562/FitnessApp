package dev.fitnessapp.app.ui.exercises

import dev.fitnessapp.data.repo.CatalogRepository
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.shouldBe
import java.io.File
import org.junit.Test

/** D175: every catalog exercise has an animation and a text, and nothing is left over. */
class ExerciseGuideAssetsTest {
    private val dir = File("src/main/assets/${ExerciseGuides.DIR}")
    private val slugs = CatalogRepository.bundled().doc.exercises.map { it.slug }.toSortedSet()
    private val guides = ExerciseGuides.parse(File(dir, "guide.json").readText())

    @Test
    fun everyExerciseHasATextAndNoTextIsLeftOver() {
        guides.keys.toSortedSet() shouldBe slugs
    }

    @Test
    fun everyExerciseHasAClipAndNoFileIsLeftOver() {
        dir.list().orEmpty().toSortedSet() shouldBe (slugs.map { "$it.mp4" } + "guide.json").toSortedSet()
    }

    @Test
    fun textsAreShortFinishedSentences() {
        guides.flatMap { (slug, g) -> listOf(g.setup, g.move, g.watch).map { slug to it } }
            .filter { (_, t) -> t.length !in 20..160 || !t.endsWith(".") || t != t.trim() || "  " in t }.shouldBeEmpty()
    }

    /** What the phone's player needs: H.264 High 4:2:0 at most level 3.1, no sound track, and small enough for 163 of them. */
    @Test
    fun clipsAreSmallSilentH264() {
        dir.listFiles { f -> f.extension == "mp4" }.orEmpty().filterNot { f ->
            val b = f.readBytes()
            val avc = b.indexOf("avcC")
            f.length() in 5_000L..260_000L && b.indexOf("moov") > 0 && b.indexOf("soun") < 0 &&
                avc > 0 && b[avc + 5].toInt() == 100 && b[avc + 7].toInt() <= 31
        }.map { it.name }.shouldBeEmpty()
    }

    private fun ByteArray.indexOf(tag: String): Int {
        val t = tag.toByteArray(Charsets.US_ASCII)
        return (0..size - t.size).firstOrNull { i -> t.indices.all { this[i + it] == t[it] } } ?: -1
    }
}
