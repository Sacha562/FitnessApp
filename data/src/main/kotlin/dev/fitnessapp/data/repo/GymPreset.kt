package dev.fitnessapp.data.repo

import dev.fitnessapp.algo.core.load.LoadScheme
import dev.fitnessapp.data.db.JsonText
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * A bundled gym preset (D154, DATA_MODEL 9.3.2-9.3.3): versioned data with a gym and one row per station, written
 * exactly as the file lists them (label, availability, calibration source and load scheme). Portable items (the dip
 * belt, chalk) are never part of a preset: they belong to the person, not to the gym.
 */
data class GymPreset(
    /** The preset's key, for example `basic-fit` (`gym_preset_applied.preset`). */
    val preset: String,
    val version: String,
    val gym: GymDraft,
    val equipment: List<EquipmentDraft>,
) {
    companion object {
        /** D154: the owner's Basic-Fit gym as of 2026-12-16 (37 stations, no club name, no opening hours). */
        const val BASIC_FIT = "/fitness/presets/gym-basic-fit-1.0.0.json"

        /** E34. */
        private val SOURCES = setOf("default", "user_estimate", "measured")
        private val VERSION = Regex("""\d+\.\d+\.\d+""")
        private const val MAX_TEXT = 80

        /** Reads a bundled preset from the classloader, like the other bundled reference JSON. */
        fun load(path: String, types: List<EquipmentType>): GymPreset =
            parse(requireNotNull(GymPreset::class.java.getResource(path)) { "missing $path" }.readText(Charsets.UTF_8), types)

        /**
         * Parses and validates a preset against `equipment_types` [types]: every row names a known, non-portable type
         * once, its label is 1-80 characters, its calibration source is one of E34 and its load scheme parses as a
         * [LoadScheme]. Anything else throws [IllegalArgumentException], so a broken file fails the tests, not a phone.
         */
        fun parse(text: String, types: List<EquipmentType>): GymPreset {
            val root = Json.parseToJsonElement(text).jsonObject
            val preset = root.string("preset")
            val version = root.string("version")
            require(VERSION.matches(version)) { "preset version $version is not MAJOR.MINOR.PATCH" }
            val g = root.getValue("gym").jsonObject
            val name = g.string("name")
            require(name.length in 1..MAX_TEXT) { "gym name must be 1-$MAX_TEXT characters" }
            val keywords = g["location_keywords"]?.jsonArray?.map { it.jsonPrimitive.content }.orEmpty()
            val hours = g["opening_hours"] ?: JsonObject(emptyMap())
            require(hours is JsonObject) { "opening_hours must be an object" }
            val byKey = types.associateBy { it.key }
            val seen = sortedSetOf<String>()
            val rows = root.getValue("equipment").jsonArray.map { e ->
                val o = e.jsonObject
                val key = o.string("equipment_type")
                val type = requireNotNull(byKey[key]) { "unknown equipment type $key" }
                require(!type.portable) { "$key is portable and not part of a gym preset" }
                require(seen.add(key)) { "$key listed twice" }
                val label = o.string("label")
                require(label.length in 1..MAX_TEXT) { "$key: label must be 1-$MAX_TEXT characters" }
                val source = o.string("calibration_source")
                require(source in SOURCES) { "$key: calibration_source $source" }
                val available = requireNotNull((o["available"] as? JsonPrimitive)?.booleanOrNull) { "$key: available missing" }
                val scheme = o.getValue("load_scheme").jsonObject
                try {
                    LoadScheme.parse(scheme)
                } catch (x: IllegalArgumentException) {
                    throw IllegalArgumentException("$key: invalid load_scheme (${x.message})", x)
                }
                EquipmentDraft(equipmentType = key, label = label, available = available, loadScheme = scheme, calibrationSource = source)
            }
            require(rows.isNotEmpty()) { "a preset needs at least one station" }
            return GymPreset(preset, version, GymDraft(name, keywords, JsonText.canonical(hours)), rows)
        }

        private fun JsonObject.string(key: String): String =
            (this[key] as? JsonPrimitive)?.takeIf { it.isString }?.content ?: throw IllegalArgumentException("$key missing")
    }
}
