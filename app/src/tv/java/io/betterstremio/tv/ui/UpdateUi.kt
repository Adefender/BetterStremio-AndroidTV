package io.betterstremio.tv.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import androidx.tv.material3.Text
import io.betterstremio.tv.BuildConfig
import io.betterstremio.tv.core.Updater
import kotlinx.coroutines.delay

/** Offers a new version when the app starts. "Later" keeps quiet until the next one. */
@Composable
fun UpdatePrompt() {
    val context = LocalContext.current
    LaunchedEffect(Unit) {
        while (true) {
            Updater.checkInBackground(context)
            delay(10 * 60_000L)
        }
    }
    val state by Updater.state.collectAsState()
    var closed by remember { mutableStateOf(false) }
    val note = when (val current = state) {
        is Updater.State.Downloading -> "Downloading ${current.release.version}: ${(current.progress * 100).toInt()}%"
        is Updater.State.Installing -> "Installing ${current.release.version}…"
        is Updater.State.Failed -> current.message
        else -> null
    }
    if (note != null) {
        Box(Modifier.fillMaxSize().padding(20.dp).zIndex(1f), contentAlignment = Alignment.TopEnd) {
            Text(note, style = Type.label, modifier = Modifier.background(Palette.surfaceHigh, RoundedCornerShape(10.dp)).padding(horizontal = 14.dp, vertical = 8.dp))
        }
    }
    val release = (state as? Updater.State.Available)?.release ?: return
    if (closed || remember(release) { Updater.isPostponed(context, release) }) return
    UpdateDialog(release, onDismiss = {
        Updater.postpone(context, release)
        closed = true
    })
}

@Composable
private fun UpdateDialog(release: Updater.Release, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val focus = remember { FocusRequester() }
    var needsPermission by remember { mutableStateOf(false) }
    DialogCard("Version ${release.version} is available", onDismiss) {
        Text(
            if (needsPermission) "Allow Lumière to install apps on the next screen, then come back and choose Update again."
            else release.notes.ifEmpty { "You have ${BuildConfig.VERSION_NAME}." },
            style = Type.body,
            maxLines = 10,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(Modifier.height(16.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            ChipButton("Update", modifier = Modifier.focusRequester(focus), onClick = {
                if (Updater.canInstall(context)) {
                    Updater.install(context, release)
                } else {
                    needsPermission = true
                    Updater.openInstallPermission(context)
                }
            })
            ChipButton("Later", onClick = onDismiss)
        }
    }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
}

/** The version line in Settings, with the update controls. */
@Composable
fun updateStatus(state: Updater.State): String = "Version ${BuildConfig.VERSION_NAME}. " + when (state) {
    Updater.State.Idle -> ""
    Updater.State.Checking -> "Checking…"
    Updater.State.UpToDate -> "This is the latest version."
    is Updater.State.Available -> "Version ${state.release.version} is available."
    is Updater.State.Downloading -> "Downloading ${state.release.version}: ${(state.progress * 100).toInt()}%"
    is Updater.State.Installing -> "Installing ${state.release.version}…"
    is Updater.State.Failed -> state.message
}

@Composable
fun UpdateButton(state: Updater.State) {
    val context = LocalContext.current
    var dialog by remember { mutableStateOf<Updater.Release?>(null) }
    val release = (state as? Updater.State.Available)?.release ?: (state as? Updater.State.Failed)?.release
    ChipButton(if (release != null) "Update" else "Check for updates", onClick = { if (release != null) dialog = release else Updater.check(context) })
    dialog?.takeIf { release != null }?.let { UpdateDialog(it, onDismiss = { dialog = null }) }
}
