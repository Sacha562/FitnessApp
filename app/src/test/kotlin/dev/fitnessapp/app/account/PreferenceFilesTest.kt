package dev.fitnessapp.app.account

import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.shouldBe
import org.junit.Test
import java.io.File

/**
 * D155: every SharedPreferences file of the app is decided for the sign-out erase (DATA_MODEL 11.10): cleared with
 * the account, kept as a property of the phone (`device_identity` stays, though the erase rotates the device id in it
 * and keeps the LWW clock), or handled apart. A new file fails here until it is added to one list.
 */
class PreferenceFilesTest {
    private val roots = listOf("src/main/kotlin", "src/debug/kotlin", "../data/src/main/kotlin").map(::File)
    private val name = Regex("""getSharedPreferences\(\s*"([^"]+)"""")

    private fun namesInSources(): Set<String> = roots.filter { it.isDirectory }.flatMap { root ->
        root.walkTopDown().filter { it.isFile && it.extension == "kt" }.flatMap { f -> name.findAll(f.readText()).map { it.groupValues[1] } }.toList()
    }.toSortedSet()

    @Test
    fun `every preference file is decided for the sign-out erase`() {
        val found = namesInSources()
        (found.size > 5) shouldBe true // the scan sees the sources
        val decided = LocalDataWiper.ACCOUNT_PREFS + LocalDataWiper.DEVICE_PREFS + LocalDataWiper.SPECIAL_PREFS
        (found - decided.toSet()).shouldBeEmpty()
    }

    @Test
    fun `no file is both cleared and kept`() {
        (LocalDataWiper.ACCOUNT_PREFS.toSet() intersect (LocalDataWiper.DEVICE_PREFS + LocalDataWiper.SPECIAL_PREFS).toSet()).shouldBeEmpty()
        (LocalDataWiper.DEVICE_PREFS.toSet() intersect LocalDataWiper.SPECIAL_PREFS.toSet()).shouldBeEmpty()
    }
}
