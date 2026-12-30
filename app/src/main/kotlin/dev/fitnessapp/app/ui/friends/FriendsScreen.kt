package dev.fitnessapp.app.ui.friends

import androidx.compose.foundation.background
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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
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
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import dev.fitnessapp.app.AppContainer
import dev.fitnessapp.app.ui.common.Banner
import dev.fitnessapp.app.ui.common.BannerKind
import dev.fitnessapp.app.ui.common.DockedBar
import dev.fitnessapp.app.ui.common.FitScaffold
import dev.fitnessapp.app.ui.common.PrimaryButton
import dev.fitnessapp.app.ui.common.Tile
import dev.fitnessapp.app.ui.common.TileDivider
import dev.fitnessapp.app.ui.theme.Fit
import dev.fitnessapp.data.db.local.FriendEntity

/** Whether this phone can have friends: they need an account that is signed in on this build's server (D152, D153, D155). */
enum class FriendAccess { OK, NO_ACCOUNT, SIGNED_OUT, OFF }

/** Settings → Friends (UX 28.2). */
@Composable
fun FriendsRoute(c: AppContainer, access: FriendAccess, onBack: () -> Unit, onAdd: () -> Unit, onSetUpAccount: () -> Unit, onSignIn: () -> Unit) {
    val vm: FriendsViewModel = viewModel(factory = viewModelFactory { initializer { FriendsViewModel(c.friends) } })
    val ui by vm.ui.collectAsState()
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { if (access == FriendAccess.OK) vm.refresh() }
    FriendsScreen(ui, access, onBack, onAdd, vm::remove, onSetUpAccount, onSignIn)
}

@Composable
fun FriendsScreen(
    ui: FriendsUi, access: FriendAccess, onBack: () -> Unit, onAdd: () -> Unit, onRemove: (String) -> Unit, onSetUpAccount: () -> Unit, onSignIn: () -> Unit,
) {
    var removing by remember { mutableStateOf<FriendEntity?>(null) }
    FitScaffold(
        "Friends", onBack,
        bottomBar = {
            DockedBar {
                when (access) {
                    FriendAccess.OK -> PrimaryButton("Add a friend", onAdd, Modifier.fillMaxWidth())
                    FriendAccess.NO_ACCOUNT -> PrimaryButton("Create account or sign in", onSetUpAccount, Modifier.fillMaxWidth())
                    FriendAccess.SIGNED_OUT -> PrimaryButton("Sign in", onSignIn, Modifier.fillMaxWidth())
                    FriendAccess.OFF -> {}
                }
            }
        },
    ) { pad ->
        Column(
            Modifier.padding(pad).fillMaxSize().verticalScroll(rememberScrollState()).padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            when (access) {
                FriendAccess.NO_ACCOUNT -> Text("Friends need an account, because your phones have to find each other.", style = MaterialTheme.typography.bodyLarge)
                FriendAccess.SIGNED_OUT -> Text("Sign in to see your friends and to train with them.", style = MaterialTheme.typography.bodyLarge)
                FriendAccess.OFF -> Text("This build does not use the server, so it has no friends.", style = MaterialTheme.typography.bodyLarge)
                FriendAccess.OK -> {
                    ui.message?.let { Banner(it, BannerKind.ADVISORY) }
                    val friends = ui.friends ?: return@Column
                    if (friends.isEmpty()) {
                        Text("Plan gym visits together.", style = MaterialTheme.typography.titleLarge)
                        Text(
                            "Your friend needs this app too. You add each other with a code, once.",
                            style = MaterialTheme.typography.bodyLarge, color = Fit.Muted,
                        )
                    } else {
                        Tile(spacing = 0.dp, padding = PaddingValues(6.dp)) {
                            friends.forEachIndexed { i, f ->
                                if (i > 0) TileDivider(Modifier.padding(horizontal = 10.dp))
                                FriendRow(f.name) { removing = f }
                            }
                        }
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

/** A friend as a circle with their first letter, in the friend's colour (UX 28.1). */
@Composable
fun FriendInitial(name: String, size: Dp = 40.dp, style: TextStyle = MaterialTheme.typography.titleMedium) {
    Box(Modifier.size(size).clip(CircleShape).background(Fit.FriendContainer).clearAndSetSemantics {}, contentAlignment = Alignment.Center) {
        // The first character as people see it, also when it is an emoji of two code units.
        Text(name.take(Character.charCount(name.codePointAt(0))).uppercase(), style = style, color = Fit.Friend, maxLines = 1)
    }
}
