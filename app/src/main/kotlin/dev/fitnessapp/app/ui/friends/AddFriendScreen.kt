package dev.fitnessapp.app.ui.friends

import android.content.Context
import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Backspace
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import dev.fitnessapp.app.AppContainer
import dev.fitnessapp.app.ui.common.Banner
import dev.fitnessapp.app.ui.common.BannerKind
import dev.fitnessapp.app.ui.common.DockedBar
import dev.fitnessapp.app.ui.common.FitScaffold
import dev.fitnessapp.app.ui.common.FitTextField
import dev.fitnessapp.app.ui.common.LinkButton
import dev.fitnessapp.app.ui.common.LoadingDumbbell
import dev.fitnessapp.app.ui.common.PrimaryButton
import dev.fitnessapp.app.ui.common.TonalButton
import dev.fitnessapp.app.ui.theme.Fit
import dev.fitnessapp.data.together.FriendCode
import dev.fitnessapp.data.together.FriendName
import dev.fitnessapp.data.together.FriendsRepository
import dev.fitnessapp.data.together.OpenCode
import kotlinx.coroutines.launch

/** What the page can ask for; the view model's functions, or nothing in a picture. */
data class AddFriendActions(
    val onBack: () -> Unit = {},
    val onSaveName: (String) -> Unit = {},
    val onChangeName: () -> Unit = {},
    val onShare: (OpenCode) -> Unit = {},
    val onScan: () -> Unit = {},
    val onType: () -> Unit = {},
    val onKey: (Char) -> Unit = {},
    val onErase: () -> Unit = {},
    val onPaste: () -> Unit = {},
    val onRetry: () -> Unit = {},
    val onDone: () -> Unit = {},
)

/** Friends → Add a friend (UX 28.2); [onClose] leaves the page. */
@Composable
fun AddFriendRoute(c: AppContainer, onClose: () -> Unit, friends: FriendsRepository = c.friends, newScanner: (Context) -> CodeScanner = ::GoogleCodeScanner) {
    val vm: AddFriendViewModel = viewModel(
        factory = viewModelFactory { initializer { AddFriendViewModel(friends, c.profiles, { c.ids.next() }, c.platformConfig.togetherCodePollS * 1000L, c.push::codeMade) } },
    )
    val ui by vm.ui.collectAsState()
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val scope = rememberCoroutineScope()
    val scanner = remember(context) { newScanner(context) }
    val zone = remember { c.writeContext.zone() }
    val back = { if (!vm.back()) onClose() }
    BackHandler(onBack = back)
    LaunchedEffect(scanner) { scanner.prepare() }
    // While the code is on the screen, or on its way: after a failure "Try again" clears the error and starts it again.
    val watching = ui.step == AddStep.CODE && ui.codeError == null
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(watching) { if (watching) lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) { vm.watchCode() } }
    AddFriendScreen(
        ui,
        validity = ui.code?.let { FriendTexts.validity(it.expiresAtMs, c.clock.now().toEpochMilli(), zone) }.orEmpty(),
        AddFriendActions(
            onBack = back, onSaveName = vm::saveName, onChangeName = vm::changeName,
            onShare = { code ->
                val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, FriendTexts.share(code, zone))
                context.startActivity(Intent.createChooser(send, null))
            },
            onScan = { scope.launch { vm.scanned(scanner.scan()) } },
            onType = vm::startTyping, onKey = vm::type, onErase = vm::erase,
            onPaste = { vm.paste(clipboard.getText()?.text.orEmpty()) },
            onRetry = vm::retry, onDone = onClose,
        ),
    )
}

@Composable
fun AddFriendScreen(ui: AddFriendUi, validity: String, on: AddFriendActions) {
    var name by rememberSaveable(ui.step == AddStep.NAME) { mutableStateOf(ui.name) }
    FitScaffold(
        if (ui.step == AddStep.TYPE) "Your friend's code" else "Add a friend", on.onBack,
        bottomBar = {
            DockedBar {
                when (ui.step) {
                    AddStep.LOADING -> {}
                    AddStep.NAME -> PrimaryButton("Continue", { on.onSaveName(name) }, Modifier.fillMaxWidth())
                    AddStep.CODE -> Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        TonalButton("Scan a code", on.onScan, Modifier.weight(1f))
                        TonalButton("Type a code", on.onType, Modifier.weight(1f))
                    }
                    AddStep.TYPE -> CodeKeyboard(on.onKey, on.onErase, enabled = !ui.busy)
                    AddStep.DONE -> PrimaryButton("Done", on.onDone, Modifier.fillMaxWidth())
                }
            }
        },
    ) { pad ->
        Column(
            Modifier.padding(pad).fillMaxSize().verticalScroll(rememberScrollState()).padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp), horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            when (ui.step) {
                AddStep.LOADING -> {}
                AddStep.NAME -> NamePage(name, { name = it }, ui.message, { on.onSaveName(name) })
                AddStep.CODE -> CodePage(ui, validity, on)
                AddStep.TYPE -> TypePage(ui, on)
                AddStep.DONE -> DonePage(ui.added.orEmpty())
            }
        }
    }
}

@Composable
private fun ColumnScope.NamePage(name: String, onName: (String) -> Unit, error: String?, onSave: () -> Unit) {
    Text("What should your friend see as your name?", style = MaterialTheme.typography.titleLarge, modifier = Modifier.align(Alignment.Start))
    FitTextField(
        name, { if (it.codePointCount(0, it.length) <= FriendName.MAX) onName(it) }, Modifier.fillMaxWidth(), label = "Your name", singleLine = true,
        isError = error != null, supportingText = { Text(error ?: "Your first name is enough.") },
        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words, imeAction = ImeAction.Done),
        keyboardActions = KeyboardActions(onDone = { onSave() }),
    )
}

@Composable
private fun CodePage(ui: AddFriendUi, validity: String, on: AddFriendActions) {
    Message(ui.message, ui.retry, on.onRetry)
    val code = ui.code
    if (code == null) {
        if (ui.codeError != null) Message(ui.codeError, retry = true, on.onRetry)
        else LoadingDumbbell(listOf("Getting your code…"), Modifier.padding(vertical = 96.dp))
        return
    }
    QrCard(FriendCode.toQr(code.code), "QR code of your friend code")
    BasicText(
        FriendCode.grouped(code.code), maxLines = 1,
        // Read as eight characters, not as two words.
        modifier = Modifier.semantics { contentDescription = "Your code: " + code.code.toList().joinToString(" ") },
        style = MaterialTheme.typography.displaySmall.copy(color = Fit.Ink, letterSpacing = 3.sp, textAlign = TextAlign.Center),
        autoSize = TextAutoSize.StepBased(minFontSize = 20.sp, maxFontSize = 30.sp, stepSize = 1.sp),
    )
    Text("Let your friend scan this or type the code. $validity", style = MaterialTheme.typography.bodyMedium, color = Fit.Muted, textAlign = TextAlign.Center)
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center) {
        Text("Your friend sees you as ${ui.name}.", style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center, modifier = Modifier.weight(1f, fill = false))
        LinkButton("Change", on.onChangeName)
    }
    TonalButton("Share", { on.onShare(code) }, icon = Icons.Rounded.Share)
}

@Composable
private fun TypePage(ui: AddFriendUi, on: AddFriendActions) {
    CodeBoxes(ui.typed, ui.busy)
    Text(
        if (ui.busy) "Checking the code…" else "It is on their screen, under Settings, Friends, Add a friend.",
        style = MaterialTheme.typography.bodyMedium, color = Fit.Muted, textAlign = TextAlign.Center, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
    )
    Message(ui.message, ui.retry, on.onRetry)
    LinkButton("Paste", on.onPaste, enabled = !ui.busy)
}

@Composable
private fun DonePage(name: String) {
    Column(
        Modifier.fillMaxWidth().padding(top = 96.dp).semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite },
        verticalArrangement = Arrangement.spacedBy(12.dp), horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        if (name.isNotEmpty()) FriendInitial(name, size = 96.dp, style = MaterialTheme.typography.displaySmall)
        Text(FriendTexts.added(name), style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center)
        Text("You can plan a gym visit together.", style = MaterialTheme.typography.bodyLarge, color = Fit.Muted, textAlign = TextAlign.Center)
    }
}

@Composable
private fun Message(text: String?, retry: Boolean, onRetry: () -> Unit) {
    if (text != null) Banner(text, BannerKind.ADVISORY, Modifier.semantics { liveRegion = LiveRegionMode.Polite }, action = if (retry) "Try again" else null, onAction = onRetry)
}

/** The eight characters of a code; the next one to type has the accent outline. */
@Composable
private fun CodeBoxes(typed: String, busy: Boolean) {
    val spoken = if (typed.isEmpty()) "Friend code, empty" else "Friend code, ${typed.length} of ${FriendCode.LENGTH}: " + typed.toList().joinToString(" ")
    Row(
        Modifier.fillMaxWidth().widthIn(max = 380.dp).padding(vertical = 12.dp).clearAndSetSemantics { contentDescription = spoken },
        horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically,
    ) {
        repeat(FriendCode.LENGTH) { i ->
            if (i == FriendCode.LENGTH / 2) Text("–", style = MaterialTheme.typography.titleLarge, color = Fit.Muted)
            val current = i == typed.length && !busy
            Box(
                Modifier.weight(1f).height(52.dp).clip(BOX).background(Fit.Raised).then(if (current) Modifier.border(2.dp, Fit.Accent, BOX) else Modifier),
                contentAlignment = Alignment.Center,
            ) {
                BasicText(
                    typed.getOrNull(i)?.toString().orEmpty(), maxLines = 1,
                    style = MaterialTheme.typography.titleLarge.copy(color = if (busy) Fit.Muted else Fit.Ink, textAlign = TextAlign.Center),
                    autoSize = TextAutoSize.StepBased(minFontSize = 14.sp, maxFontSize = 24.sp, stepSize = 1.sp),
                )
            }
        }
    }
}

private val BOX = RoundedCornerShape(12.dp)

/** The rows of [CodeKeyboard]: every character a code can have, where a normal keyboard has it. */
internal val CODE_KEYS = listOf("23456789", "QWERTYUP", "ASDFGHJK", "ZXCVBNM")

/** A keyboard with only the characters of a friend code, so that a look-alike cannot be typed (D170). */
@Composable
private fun CodeKeyboard(onKey: (Char) -> Unit, onErase: () -> Unit, enabled: Boolean) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        CODE_KEYS.forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                row.forEach { ch ->
                    Key(enabled, { onKey(ch) }) {
                        BasicText(
                            ch.toString(), maxLines = 1, style = MaterialTheme.typography.titleLarge.copy(color = if (enabled) Fit.Ink else Fit.Muted),
                            autoSize = TextAutoSize.StepBased(minFontSize = 14.sp, maxFontSize = 22.sp, stepSize = 1.sp),
                        )
                    }
                }
                if (row.length < CODE_KEYS.first().length) Key(enabled, onErase) { Icon(Icons.AutoMirrored.Rounded.Backspace, "Delete", tint = Fit.Muted) }
            }
        }
    }
}

@Composable
private fun RowScope.Key(enabled: Boolean, onClick: () -> Unit, content: @Composable () -> Unit) {
    Box(
        Modifier.weight(1f).height(52.dp).clip(BOX).background(Fit.Raised).clickable(enabled = enabled, role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { content() }
}
