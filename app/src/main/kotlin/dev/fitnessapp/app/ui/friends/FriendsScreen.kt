package dev.fitnessapp.app.ui.friends

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import dev.fitnessapp.app.AppContainer
import dev.fitnessapp.app.planning.PlanningFacts
import dev.fitnessapp.app.ui.common.Banner
import dev.fitnessapp.app.ui.common.BannerKind
import dev.fitnessapp.app.ui.common.DockedBar
import dev.fitnessapp.app.ui.common.FitScaffold
import dev.fitnessapp.app.ui.common.PrimaryButton
import dev.fitnessapp.app.ui.common.Tile
import dev.fitnessapp.app.ui.common.TileDivider
import dev.fitnessapp.app.ui.common.TileLabel
import dev.fitnessapp.app.ui.common.TonalButton
import dev.fitnessapp.app.ui.theme.Fit
import dev.fitnessapp.app.uidet.UiVisit
import dev.fitnessapp.data.db.local.FriendEntity

/** Whether this phone can have friends: they need an account that is signed in on this build's server (D152, D153, D155). */
enum class FriendAccess { OK, NO_ACCOUNT, SIGNED_OUT, OFF }

/** Settings → Friends (UX 28.2). */
@Composable
fun FriendsRoute(
    c: AppContainer, access: FriendAccess, onBack: () -> Unit, onAdd: () -> Unit, onSetUpAccount: () -> Unit, onSignIn: () -> Unit,
    onInvite: () -> Unit = {}, onOpenVisit: (String) -> Unit = {},
) {
    val vm: FriendsViewModel = viewModel(
        factory = viewModelFactory { initializer { FriendsViewModel(c.friends, c.visits.observe(), c.visitSync::unfriend) { v, name -> UiVisit.row(v, name, c.clock.now(), PlanningFacts.ZONE) } } },
    )
    val ui by vm.ui.collectAsState()
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        if (access != FriendAccess.OK) return@LifecycleEventEffect
        vm.refresh()
        c.visitSync.request(0)
    }
    FriendsScreen(ui, access, onBack, onAdd, vm::remove, onSetUpAccount, onSignIn, onInvite, onOpenVisit)
}

@Composable
fun FriendsScreen(
    ui: FriendsUi, access: FriendAccess, onBack: () -> Unit, onAdd: () -> Unit, onRemove: (String) -> Unit, onSetUpAccount: () -> Unit, onSignIn: () -> Unit,
    onInvite: () -> Unit = {}, onOpenVisit: (String) -> Unit = {},
) {
    var removing by remember { mutableStateOf<FriendEntity?>(null) }
    FitScaffold(
        "Friends", onBack,
        bottomBar = {
            DockedBar {
                when {
                    access != FriendAccess.OK -> NoFriendsButton(access, onSetUpAccount, onSignIn)
                    ui.friends.isNullOrEmpty() -> PrimaryButton("Add a friend", onAdd, Modifier.fillMaxWidth())
                    else -> {
                        PrimaryButton("Plan a visit", onInvite, Modifier.fillMaxWidth())
                        TonalButton("Add a friend", onAdd, Modifier.fillMaxWidth())
                    }
                }
            }
        },
    ) { pad ->
        Column(
            Modifier.padding(pad).fillMaxSize().verticalScroll(rememberScrollState()).padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (access != FriendAccess.OK) {
                NoFriendsText(access)
                return@Column
            }
            ui.message?.let { Banner(it, BannerKind.ADVISORY) }
            val friends = ui.friends ?: return@Column
            if (friends.isEmpty()) {
                Text("Plan gym visits together.", style = MaterialTheme.typography.titleLarge)
                Text("Your friend needs this app too. You add each other with a code, once.", style = MaterialTheme.typography.bodyLarge, color = Fit.Muted)
            } else {
                if (ui.visits.isNotEmpty()) {
                    TileLabel("Visits")
                    Tile(spacing = 0.dp, padding = PaddingValues(6.dp)) {
                        ui.visits.forEachIndexed { i, v ->
                            if (i > 0) TileDivider(Modifier.padding(horizontal = 10.dp))
                            VisitRow(v) { onOpenVisit(v.id) }
                        }
                    }
                    TileLabel("Friends")
                }
                Tile(spacing = 0.dp, padding = PaddingValues(6.dp)) {
                    friends.forEachIndexed { i, f ->
                        if (i > 0) TileDivider(Modifier.padding(horizontal = 10.dp))
                        FriendRow(f.name) { removing = f }
                    }
                }
            }
        }
    }
    removing?.let { f ->
        AlertDialog(
            onDismissRequest = { removing = null },
            title = { Text(FriendTexts.removeTitle(f.name)) },
            text = { Text(FriendTexts.REMOVE_TEXT) },
            confirmButton = { TextButton(onClick = { removing = null; onRemove(f.friend_id) }) { Text("Remove", color = Fit.Safety) } },
            dismissButton = { TextButton(onClick = { removing = null }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun VisitRow(v: VisitLine, onOpen: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 64.dp).clip(RoundedCornerShape(18.dp)).clickable(role = Role.Button, onClick = onOpen).padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        FriendInitial(v.friend)
        Column(Modifier.weight(1f)) {
            Text(v.title, style = MaterialTheme.typography.titleMedium)
            Text(v.status, style = MaterialTheme.typography.bodyMedium, color = Fit.Muted)
        }
        Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = Fit.Muted)
    }
}

@Composable
private fun FriendRow(name: String, onRemove: () -> Unit) {
    var menu by remember { mutableStateOf(false) }
    Row(
        Modifier.fillMaxWidth().heightIn(min = 64.dp).padding(start = 10.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        FriendInitial(name)
        Text(name, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
        Box {
            IconButton(onClick = { menu = true }) { Icon(Icons.Rounded.MoreVert, "More about $name", tint = Fit.Muted) }
            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                DropdownMenuItem(text = { Text("Remove", color = Fit.Safety) }, onClick = { menu = false; onRemove() })
            }
        }
    }
}

/** What a page about friends says while this phone cannot have any (UX 28.2). */
@Composable
fun NoFriendsText(access: FriendAccess) = Text(
    when (access) {
        FriendAccess.NO_ACCOUNT -> "Friends need an account, because your phones have to find each other."
        FriendAccess.SIGNED_OUT -> "Sign in to see your friends and to train with them."
        else -> "This build does not use the server, so it has no friends."
    },
    style = MaterialTheme.typography.bodyLarge,
)

/** The way out of that, when there is one. */
@Composable
fun NoFriendsButton(access: FriendAccess, onSetUpAccount: () -> Unit, onSignIn: () -> Unit) {
    if (access == FriendAccess.NO_ACCOUNT) PrimaryButton("Create account or sign in", onSetUpAccount, Modifier.fillMaxWidth())
    if (access == FriendAccess.SIGNED_OUT) PrimaryButton("Sign in", onSignIn, Modifier.fillMaxWidth())
}

/** A friend as a circle with their first letter, in the friend's colour (UX 28.1); [solid] on a surface that has that colour itself. */
@Composable
fun FriendInitial(name: String, modifier: Modifier = Modifier, size: Dp = 40.dp, style: TextStyle = MaterialTheme.typography.titleMedium, solid: Boolean = false) {
    val d = LocalDensity.current
    // More a picture than a text: at a large text size the letter grows only as far as the circle goes.
    val scale = minOf(d.fontScale, maxOf(1f, size.value / style.lineHeight.value))
    Box(modifier.size(size).clip(CircleShape).background(if (solid) Fit.Friend else Fit.FriendContainer).clearAndSetSemantics {}, contentAlignment = Alignment.Center) {
        CompositionLocalProvider(LocalDensity provides Density(d.density, scale)) {
            // The first character as people see it, also when it is an emoji of two code units.
            Text(name.take(Character.charCount(name.codePointAt(0))).uppercase(), style = style, color = if (solid) Fit.OnFriend else Fit.Friend, maxLines = 1)
        }
    }
}
