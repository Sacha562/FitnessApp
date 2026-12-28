package dev.fitnessapp.app.ui.onboarding

import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import androidx.lifecycle.viewmodel.compose.rememberViewModelStoreOwner
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import dev.fitnessapp.app.AppContainer
import dev.fitnessapp.app.ui.common.ChoiceChips
import dev.fitnessapp.app.ui.common.FitTextField
import dev.fitnessapp.app.ui.common.MoreSection
import dev.fitnessapp.app.ui.common.PrimaryButton
import dev.fitnessapp.app.ui.common.ProgressBar
import dev.fitnessapp.app.ui.common.Tile
import dev.fitnessapp.app.ui.common.TileLabel
import dev.fitnessapp.app.ui.common.TonalButton
import dev.fitnessapp.app.ui.theme.Fit
import dev.fitnessapp.app.ui.equipment.BeltSwitch
import dev.fitnessapp.app.ui.equipment.EquipmentContent
import dev.fitnessapp.app.ui.equipment.EquipmentViewModel
import dev.fitnessapp.app.ui.reliability.ReliabilityContent
import dev.fitnessapp.data.repo.ServerLimits
import kotlinx.coroutines.launch

/** The M1a onboarding steps (UX 8.1); set/rep, goals, calendars and the challenge offer follow later milestones. */
private enum class Step(val title: String) { ABOUT("About"), PROFILE("Profile"), RELIABILITY("Reliability"), EQUIPMENT("Your gym"), DONE("Done") }

/**
 * Resumable: the step index is saved after each completed step (UX 8.1). The steps' view models (the gym checklist)
 * live in a store of their own that is cleared when onboarding leaves the screen, not in the Activity's: an
 * Activity-scoped one loaded the previous account's gym after a sign-out and a new account (D155). Like the entries of
 * the main navigation, the store survives a configuration change.
 */
@Composable
fun OnboardingScreen(c: AppContainer, onDone: () -> Unit) {
    CompositionLocalProvider(LocalViewModelStoreOwner provides rememberViewModelStoreOwner()) { OnboardingSteps(c, onDone) }
}

@Composable
private fun OnboardingSteps(c: AppContainer, onDone: () -> Unit) {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("onboarding", Context.MODE_PRIVATE) }
    var stepIndex by rememberSaveable { mutableIntStateOf(prefs.getInt("step", 0).coerceIn(0, Step.entries.size - 1)) }
    val step = Step.entries[stepIndex]
    val scope = rememberCoroutineScope()
    fun next() {
        stepIndex = (stepIndex + 1).coerceAtMost(Step.entries.size - 1)
        prefs.edit().putInt("step", stepIndex).apply()
    }

    Surface(Modifier.fillMaxSize(), color = Fit.Ground) {
        Column(Modifier.safeDrawingPadding().fillMaxSize()) {
            Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
                Text("Step ${stepIndex + 1} of ${Step.entries.size} · ${step.title}", style = MaterialTheme.typography.labelMedium, color = Fit.Muted)
                ProgressBar((stepIndex + 1f) / Step.entries.size, Modifier.padding(top = 8.dp))
            }
            when (step) {
                Step.ABOUT -> AboutStep { scope.launch { c.profiles.acceptDisclaimer(); next() } }
                Step.PROFILE -> ProfileStep(c) { next() }
                Step.RELIABILITY -> Scrolling(
                    primary = "Continue", onPrimary = {
                        scope.launch { c.profiles.stepCompleted("permissions", emptyList()) }
                        next()
                    },
                ) {
                    Text("Make the rest timer reliable", style = MaterialTheme.typography.headlineMedium)
                    Text("Optional, but the timer is only as reliable as these settings.", style = MaterialTheme.typography.bodyMedium, color = Fit.Muted)
                    ReliabilityContent(c)
                }
                Step.EQUIPMENT -> EquipmentStep(c, prefs) { next() }
                Step.DONE -> Scrolling(primary = "Open Today", onPrimary = {
                    scope.launch {
                        c.profiles.completeOnboarding()
                        prefs.edit().putInt("step", 0).apply()
                        onDone()
                    }
                }) {
                    Text("You're set.", style = MaterialTheme.typography.headlineLarge)
                    Tile(spacing = 8.dp) {
                        Text("Start a session on Today; the app fills in what you did last time.", style = MaterialTheme.typography.bodyLarge)
                    }
                }
            }
        }
    }
}

/** Where the "Your gym" step is (D154): the choice first, then the Basic-Fit card or the checklist. */
private enum class GymPath { CHOICE, BASIC_FIT, OTHER }

/**
 * UX 8.7 "Your gym" (D154): a choice between "I train at Basic-Fit" (the bundled preset, with the one question "I bring
 * my own dip belt") and "Another gym" (the checklist with Confirm equipment / Later). Back returns to the choice. The
 * step stays resumable: it is only marked done by one of the buttons, and the choice shows again after a restart.
 */
@Composable
private fun EquipmentStep(c: AppContainer, prefs: android.content.SharedPreferences, onDone: () -> Unit) {
    val vm: EquipmentViewModel = viewModel(factory = viewModelFactory { initializer { EquipmentViewModel(c) } })
    val state by vm.state.collectAsState()
    var path by rememberSaveable { mutableStateOf(GymPath.CHOICE) }
    var ownBelt by rememberSaveable { mutableStateOf(false) }
    BackHandler(enabled = path != GymPath.CHOICE) { path = GymPath.CHOICE }
    when (path) {
        GymPath.CHOICE -> Scrolling(primary = null) {
            Text("Where do you train?", style = MaterialTheme.typography.headlineLarge)
            Tile(spacing = 6.dp, onClick = { path = GymPath.BASIC_FIT }) {
                Text("I train at Basic-Fit", style = MaterialTheme.typography.titleMedium)
                Text(
                    "The Basic-Fit machines, weights and dumbbells are set up for you; you can change anything later.",
                    style = MaterialTheme.typography.bodyMedium, color = Fit.Muted,
                )
            }
            Tile(spacing = 6.dp, onClick = { path = GymPath.OTHER }) {
                Text("Another gym", style = MaterialTheme.typography.titleMedium)
                Text("Tick what your gym has and set its weights.", style = MaterialTheme.typography.bodyMedium, color = Fit.Muted)
            }
        }
        GymPath.BASIC_FIT -> Scrolling(
            primary = "Use Basic-Fit setup", onPrimary = {
                vm.useBasicFit(ownBelt) {
                    prefs.edit().putBoolean("equipment_later", false).apply()
                    onDone()
                }
            },
            secondary = "Back", onSecondary = { path = GymPath.CHOICE },
        ) {
            Text("Basic-Fit", style = MaterialTheme.typography.headlineLarge)
            Tile(spacing = 6.dp) {
                TileLabel("Set up for you")
                vm.basicFitSummary.forEach { Text(it, style = MaterialTheme.typography.bodyLarge) }
                Text("You can change anything later in Settings, Equipment.", style = MaterialTheme.typography.bodySmall, color = Fit.Muted)
            }
            Tile(spacing = 0.dp) {
                BeltSwitch(ownBelt) { ownBelt = it }
                Text("For weighted pull-ups and dips.", style = MaterialTheme.typography.bodySmall, color = Fit.Muted)
            }
        }
        GymPath.OTHER -> Scrolling(
            primary = "Confirm equipment", onPrimary = {
                prefs.edit().putBoolean("equipment_later", false).apply()
                vm.save(confirmed = true) { onDone() }
            },
            secondary = "Later", onSecondary = {
                prefs.edit().putBoolean("equipment_later", true).apply()
                vm.save(confirmed = false) { onDone() }
            },
        ) {
            state?.let { EquipmentContent(it, vm, offerBasicFit = false) }
        }
    }
}

/** A scrolling step with its buttons at the bottom; without [primary] (a choice of tiles) there are none. */
@Composable
private fun Scrolling(
    primary: String?,
    onPrimary: () -> Unit = {},
    secondary: String? = null,
    onSecondary: () -> Unit = {},
    enabled: Boolean = true,
    content: @Composable () -> Unit,
) {
    Column(Modifier.fillMaxSize()) {
        Column(
            Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) { content() }
        if (primary != null) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                if (secondary != null) TonalButton(secondary, onSecondary, height = 58.dp)
                PrimaryButton(primary, onPrimary, Modifier.weight(1f), enabled = enabled)
            }
        }
    }
}

/** UX 8.4, shortened by D35: one line and the disclaimer checkbox (the checkbox carries the disclaimer once). */
@Composable
private fun AboutStep(onContinue: () -> Unit) {
    var checked by rememberSaveable { mutableStateOf(false) }
    Scrolling(primary = "Continue", onPrimary = onContinue, enabled = checked) {
        Text("About this app", style = MaterialTheme.typography.headlineLarge)
        Tile(spacing = 10.dp) {
            Text("Plans your week and suggests weights from what you log. Tap Why on any suggestion; you can always change it.", style = MaterialTheme.typography.bodyLarge)
        }
        Row(Modifier.fillMaxWidth().clickable { checked = !checked }, verticalAlignment = Alignment.CenterVertically) {
            Checkbox(checked = checked, onCheckedChange = { checked = it })
            Text("I understand this app does not give medical advice. If something hurts, I stop.", style = MaterialTheme.typography.bodyLarge)
        }
    }
}

/** UX 8.5: bodyweight (recommended), training experience, optional age and name. No sex field (D3). */
@Composable
private fun ProfileStep(c: AppContainer, onContinue: () -> Unit) {
    val scope = rememberCoroutineScope()
    var bw by rememberSaveable { mutableStateOf("") }
    var age by rememberSaveable { mutableStateOf<String?>(null) }
    var birthYear by rememberSaveable { mutableStateOf("") }
    var name by rememberSaveable { mutableStateOf("") }
    val experience = listOf("novice" to "Under 1 year", "intermediate" to "1-3 years", "advanced" to "More than 3 years")
    Scrolling(primary = "Continue", onPrimary = {
        scope.launch {
            val kg = bw.replace(',', '.').toDoubleOrNull()?.takeIf { it in ServerLimits.BODYWEIGHT_KG }
            if (kg != null) c.bodyweight.logWeighIn(kg)
            c.profiles.saveBasics(name.ifBlank { null }, age, birthYear.toIntOrNull()?.takeIf { it in 1900..2100 }, null)
            onContinue()
        }
    }, secondary = "Skip", onSecondary = {
        scope.launch { c.profiles.stepCompleted("profile", emptyList()) }
        onContinue()
    }) {
        Text("A few facts", style = MaterialTheme.typography.headlineLarge)
        FitTextField(
            value = bw, onValueChange = { bw = it }, label = "Bodyweight (kg)", singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), modifier = Modifier.fillMaxWidth(),
            supportingText = { Text("Used for pull-ups, dips and assisted machines.") },
        )
        Text("Training experience", style = MaterialTheme.typography.titleMedium)
        ChoiceChips(experience.map { it.first }, age, { code -> experience.first { it.first == code }.second }) { age = it }
        MoreSection("Birth year and name (optional)") {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                FitTextField(
                    value = birthYear, onValueChange = { birthYear = it.filter(Char::isDigit).take(4) }, label = "Birth year", singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.fillMaxWidth(),
                    supportingText = { Text("Only used if you are 60 or older.") },
                )
                FitTextField(value = name, onValueChange = { name = it.take(60) }, label = "Display name", singleLine = true, modifier = Modifier.fillMaxWidth())
            }
        }
    }
}
