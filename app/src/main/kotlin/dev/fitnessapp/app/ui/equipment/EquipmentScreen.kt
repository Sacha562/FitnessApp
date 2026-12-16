package dev.fitnessapp.app.ui.equipment

import android.content.Context
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.fitnessapp.app.AppContainer
import dev.fitnessapp.app.format.Numbers
import dev.fitnessapp.app.ui.common.ChoiceChips
import dev.fitnessapp.app.ui.common.FitTextField
import dev.fitnessapp.app.ui.common.LinkButton
import dev.fitnessapp.app.ui.common.MoreSection
import dev.fitnessapp.app.ui.common.Tile
import dev.fitnessapp.app.ui.common.TileLabel
import dev.fitnessapp.app.ui.theme.Fit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

class EquipmentViewModel(private val c: AppContainer) : ViewModel() {
    private val _state = MutableStateFlow<Checklist?>(null)
    val state: StateFlow<Checklist?> = _state
    val types get() = c.equipment.types

    /** D154: what the Basic-Fit preset sets up, for its card and confirmation. */
    val basicFitSummary: List<String> by lazy { BasicFitSetup.summary(c.equipment.basicFit) }

    private var applying = false

    init {
        viewModelScope.launch { load() }
    }

    private suspend fun load() {
        _state.value = Checklist.fromRows(types, c.equipment.defaultGym(), c.equipment.equipment())
    }

    fun edit(change: (Checklist) -> Checklist) = _state.update { it?.let(change) }

    /**
     * D154 "Use Basic-Fit setup": applies the bundled preset (confirmed), makes its gym the profile's default like
     * [save] does, and reloads the checklist from the stored rows. [ownBelt] is "I bring my own dip belt".
     */
    fun useBasicFit(ownBelt: Boolean, done: () -> Unit) {
        if (applying) return
        applying = true
        viewModelScope.launch {
            try {
                BasicFitSetup.apply(c.equipment, ownBelt)
                c.equipment.defaultGym()?.let { c.profiles.setDefaultGym(it.id) }
                load()
                done()
            } finally {
                applying = false
            }
        }
    }

    /** "Confirm equipment" (confirmed) or "Later" (defaults kept, unconfirmed), UX 8.7. */
    fun save(confirmed: Boolean, done: () -> Unit) {
        val c0 = _state.value ?: return
        viewModelScope.launch {
            c.equipment.saveChecklist(c0.gym(), c0.drafts(types), confirmed)
            c.equipment.defaultGym()?.let { c.profiles.setDefaultGym(it.id) }
            done()
        }
    }
}

/**
 * UX 8.7 checklist content in Bento tiles (D31); the caller adds the Confirm / Later buttons. Everything with a default
 * sits behind a [MoreSection] (D35). [offerBasicFit] shows "Use the Basic-Fit setup" (D154, UX 15.5); onboarding,
 * which asked first, leaves it out.
 */
@Composable
fun EquipmentContent(state: Checklist, vm: EquipmentViewModel, offerBasicFit: Boolean = true) {
    val labels = vm.types.associate { it.key to it.labelEn }
    val context = LocalContext.current
    var confirmBasicFit by rememberSaveable { mutableStateOf(false) }
    var applied by rememberSaveable { mutableStateOf(false) }
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Tile(spacing = 6.dp) {
            TileLabel("Your gym")
            BufferedField("Gym name", state.gymName, { it }, { it }) { v -> vm.edit { it.copy(gymName = v) } }
            if (offerBasicFit) {
                if (applied) Hint("The Basic-Fit setup is in place.")
                LinkButton("Use the Basic-Fit setup", { confirmBasicFit = true })
            }
        }

        Tile(spacing = 0.dp) {
            TileLabel("Customize", Modifier.padding(bottom = 4.dp))
            MoreSection("Stations") {
                Column {
                    Hint("Untick what your gym doesn't have.")
                    state.stations.forEach { (key, on) ->
                        CheckRow(labels[key] ?: key, on) { v -> vm.edit { it.copy(stations = (it.stations + (key to v)).toSortedMap()) } }
                    }
                }
            }

            MoreSection("Plates and barbell") {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    NumberListField("Plate sizes (kg)", state.plates.sortedDescending()) { v -> vm.edit { it.copy(plates = v.sortedDescending()) } }
                    Hint("Add 1.25 if your gym has it.")
                    NumberField("Barbell (kg)", state.barKg) { v -> vm.edit { it.copy(barKg = v) } }
                    NumberField("45° leg press sled (kg), optional", state.sledKg, allowEmpty = true) { v -> vm.edit { it.copy(sledKg = v.takeIf { x -> x > 0 }) } }
                    Hint("The sled's own weight. The leg press shows only the plates; the sled is added in the background.")
                    NumberField("Standing calf machine start (kg), optional", state.calfStandingBaseKg, allowEmpty = true) { v -> vm.edit { it.copy(calfStandingBaseKg = v.takeIf { x -> x > 0 }) } }
                    NumberField("Seated calf machine start (kg), optional", state.calfSeatedBaseKg, allowEmpty = true) { v -> vm.edit { it.copy(calfSeatedBaseKg = v.takeIf { x -> x > 0 }) } }
                    Hint("The resistance with no plates on. Calf machines show only the plates; this is added in the background.")
                }
            }

            MoreSection("Dumbbells") {
                NumberListField("Dumbbells per hand (kg)", state.dumbbells) { v -> vm.edit { it.copy(dumbbells = v) } }
            }

            MoreSection("Machine stacks") {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    ChoiceChips(listOf("lb", "kg"), state.stackUnit, { it }) { u ->
                        vm.edit { if (it.stackUnit == u) it else it.copy(stackUnit = u, stackStep = Checklist.defaultStackStep(u)) }
                    }
                    key(state.stackUnit) {
                        NumberField("Step (${state.stackUnit})", state.stackStep) { v -> if (v > 0) vm.edit { it.copy(stackStep = v) } }
                    }
                    if (state.stackUnit == "lb") Hint("${Numbers.num(state.stackStep)} lb ≈ ${Numbers.oneDecimal(state.stackStep * Checklist.LB_KG)} kg; the set card shows both.")
                }
            }

            MoreSection("Assisted pull-up machine") {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    NumberField("Highest pin (lb), optional", state.assistedMaxPinLb, allowEmpty = true) { v -> vm.edit { it.copy(assistedMaxPinLb = v.takeIf { x -> x > 0 }) } }
                    NumberField("Help at pin 0 (kg)", state.assistedOffsetKg) { v -> vm.edit { it.copy(assistedOffsetKg = v) } }
                }
            }

            MoreSection("Dip belt and chalk") {
                Column {
                    CheckRow("Own dip belt", state.ownDipBelt) { v -> vm.edit { it.copy(ownDipBelt = v) } }
                    if (state.ownDipBelt) {
                        NumberField("Belt maximum (kg)", state.beltMaxKg) { v -> vm.edit { it.copy(beltMaxKg = v) } }
                        NumberField("Items on the belt at most", state.beltMaxItems.toDouble()) { v -> vm.edit { it.copy(beltMaxItems = v.toInt().coerceIn(1, 8)) } }
                    }
                    CheckRow("Own chalk", state.chalk) { v -> vm.edit { it.copy(chalk = v) } }
                }
            }
        }
    }

    if (confirmBasicFit) {
        BasicFitDialog(initialBelt = state.ownDipBelt, onDismiss = { confirmBasicFit = false }) { ownBelt ->
            confirmBasicFit = false
            vm.useBasicFit(ownBelt) {
                // Every row is confirmed now, so Today's "Equipment not confirmed yet" goes away (UX 8.7).
                context.getSharedPreferences("onboarding", Context.MODE_PRIVATE).edit().putBoolean("equipment_later", false).apply()
                applied = true
            }
        }
    }
}

/** D154 (UX 15.5): the confirmation before the Basic-Fit preset replaces the stations and loads. */
@Composable
private fun BasicFitDialog(initialBelt: Boolean, onDismiss: () -> Unit, onConfirm: (ownBelt: Boolean) -> Unit) {
    var ownBelt by rememberSaveable { mutableStateOf(initialBelt) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Use the Basic-Fit setup?") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    "This replaces your stations and loads with the Basic-Fit ones. Your gym name and hours stay, and so do your logged sets.",
                    style = MaterialTheme.typography.bodyMedium,
                )
                BeltSwitch(ownBelt) { ownBelt = it }
            }
        },
        confirmButton = { TextButton({ onConfirm(ownBelt) }) { Text("Use Basic-Fit setup") } },
        dismissButton = { TextButton(onDismiss) { Text("Cancel") } },
    )
}

/** D154: "I bring my own dip belt" (the belt is the person's, not the gym's). */
@Composable
fun BeltSwitch(on: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable { onChange(!on) },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text("I bring my own dip belt", style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
        Switch(checked = on, onCheckedChange = onChange)
    }
}

@Composable
private fun Hint(text: String) = Text(text, style = MaterialTheme.typography.bodySmall, color = Fit.Muted)

@Composable
private fun CheckRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable { onChange(!checked) },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
        Checkbox(checked = checked, onCheckedChange = onChange)
    }
}

/**
 * A text field that owns its text while focused: each edit that parses is pushed out, but the field is only
 * rewritten from [value] (normalised: sorted, coerced, trailing dot dropped) when it is not focused, so typing
 * "2." or "20, 1" is never reformatted under the cursor.
 */
@Composable
private fun <T> BufferedField(
    label: String,
    value: T,
    format: (T) -> String,
    parse: (String) -> T?,
    keyboardType: KeyboardType = KeyboardType.Text,
    onValue: (T) -> Unit,
) {
    var text by remember { mutableStateOf(format(value)) }
    var focused by remember { mutableStateOf(false) }
    LaunchedEffect(value, focused) { if (!focused) text = format(value) }
    FitTextField(
        value = text,
        onValueChange = { t ->
            text = t
            parse(t)?.let(onValue)
        },
        label = label, singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = keyboardType),
        modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp).onFocusChanged { focused = it.isFocused },
    )
}

@Composable
private fun NumberField(label: String, value: Double?, allowEmpty: Boolean = false, onValue: (Double) -> Unit) {
    BufferedField(
        label, value, { v -> v?.let(Numbers::num) ?: "" },
        { t -> if (allowEmpty && t.isBlank()) 0.0 else t.replace(',', '.').toDoubleOrNull()?.takeIf { it >= 0 } },
        KeyboardType.Decimal,
    ) { v -> v?.let(onValue) }
}

@Composable
private fun NumberListField(label: String, values: List<Double>, onValues: (List<Double>) -> Unit) {
    var editing by remember { mutableStateOf(false) }
    if (!editing) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(values.joinToString(", ") { Numbers.num(it) }, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
            LinkButton("Edit", { editing = true })
        }
        return
    }
    BufferedField(
        "$label, separated by commas", values, { v -> v.joinToString(", ") { Numbers.num(it) } },
        { t -> t.split(',', ' ', ';').mapNotNull { it.trim().toDoubleOrNull() }.filter { it > 0 }.distinct().sorted().takeIf { it.isNotEmpty() } },
    ) { v -> onValues(v) }
}
