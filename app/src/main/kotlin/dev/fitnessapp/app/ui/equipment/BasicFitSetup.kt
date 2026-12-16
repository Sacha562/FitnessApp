package dev.fitnessapp.app.ui.equipment

import dev.fitnessapp.app.format.Numbers
import dev.fitnessapp.data.repo.EquipmentRepository
import dev.fitnessapp.data.repo.GymPreset
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * D154: the one-tap Basic-Fit gym. [apply] writes the bundled preset through [EquipmentRepository.applyPreset], with
 * the dip belt and chalk rows built by the checklist from the preset ([Checklist.forPreset]), so a later save of the
 * unchanged checklist, and [EquipmentUpgrade] at the next start, change nothing. [summary] lists what the preset sets
 * up, read from the preset itself.
 */
object BasicFitSetup {
    /** Applies the Basic-Fit preset; [ownBelt] is "I bring my own dip belt". The caller sets the profile's default gym. */
    suspend fun apply(equipment: EquipmentRepository, ownBelt: Boolean) {
        val types = equipment.types
        val preset = equipment.basicFit
        val portable = types.filter { it.portable }.map { it.key }.toSet()
        val checklist = Checklist.forPreset(types, preset, equipment.defaultGym(), equipment.equipment(), ownBelt)
        equipment.applyPreset(preset, checklist.drafts(types).filter { it.equipmentType in portable })
    }

    /** The card's lines (UX 8.7): stations, stacks, plates, dumbbells and the assisted pull-up machine. */
    fun summary(preset: GymPreset): List<String> {
        val on = preset.equipment.filter { it.available }
        fun scheme(key: String) = on.firstOrNull { it.equipmentType == key }?.loadScheme
        val lines = mutableListOf("${on.size} stations, machines and free weights")
        // The landmine's kg plate grid (D66) is not a machine stack.
        val stackUnits = on.filter { it.equipmentType != "landmine" && it.loadScheme["type"]?.jsonPrimitive?.content == "stack" }
            .mapNotNull { it.loadScheme["unit"]?.jsonPrimitive?.content }
        stackUnits.groupingBy { it }.eachCount().entries.sortedWith(compareByDescending<Map.Entry<String, Int>> { it.value }.thenBy { it.key })
            .firstOrNull()?.let { lines += "Machine stacks in ${it.key}" }
        scheme("barbell")?.let { s ->
            val plates = s["plates"]?.jsonArray?.mapNotNull { it.jsonObject["kg"]?.jsonPrimitive?.doubleOrNull }.orEmpty().sortedDescending()
            val bar = s["bar_kg"]?.jsonPrimitive?.doubleOrNull
            if (plates.isNotEmpty()) lines += "Plates " + list(plates.map(Numbers::num)) + " kg" + (bar?.let { ", a ${Numbers.num(it)} kg bar" } ?: "")
        }
        scheme("dumbbells")?.let { s ->
            val values = s["values"]?.jsonArray?.mapNotNull { it.jsonPrimitive.doubleOrNull }.orEmpty()
            if (values.isNotEmpty()) lines += "Dumbbells ${Numbers.num(values.min())}-${Numbers.num(values.max())} kg"
        }
        if (scheme("assisted_pullup_machine") != null) lines += "Assisted pull-up machine"
        return lines
    }

    private fun list(items: List<String>): String = if (items.size < 2) items.joinToString() else items.dropLast(1).joinToString(", ") + " and " + items.last()
}
