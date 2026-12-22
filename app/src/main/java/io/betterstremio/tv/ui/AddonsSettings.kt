package io.betterstremio.tv.ui

import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Text
import com.stremio.core.Field
import com.stremio.core.models.AddonsWithFilters
import com.stremio.core.models.Ctx
import com.stremio.core.models.StreamingServer
import com.stremio.core.runtime.msg.Action
import com.stremio.core.runtime.msg.ActionCtx
import com.stremio.core.runtime.msg.ActionLoad
import com.stremio.core.types.addon.AddonDescriptor
import com.stremio.core.types.addon.ResourcePath
import com.stremio.core.types.addon.ResourceRequest
import io.betterstremio.tv.BuildConfig
import io.betterstremio.tv.ServerFile
import io.betterstremio.tv.WebUiActivity
import io.betterstremio.tv.core.Actions
import io.betterstremio.tv.core.StremioCore
import io.betterstremio.tv.core.Updater
import io.betterstremio.tv.core.rememberCoreState

@Composable
fun AddonsScreen() {
    val addons by rememberCoreState(Field.ADDONS) { StremioCore.get(it, AddonsWithFilters) }
    var confirm by remember { mutableStateOf<AddonDescriptor?>(null) }
    LaunchedEffect(Unit) {
        // An empty base selects the installed add-ons; an empty type means every type.
        StremioCore.dispatch(
            Action(
                type = Action.Type.Load(
                    ActionLoad(
                        args = ActionLoad.Args.AddonsWithFilters(
                            AddonsWithFilters.Selected(
                                request = ResourceRequest(base = "", path = ResourcePath(resource = "addon_catalog", type = "", id = "", extra = emptyList())),
                            ),
                        ),
                    ),
                ),
            ),
            Field.ADDONS,
        )
    }
    val installed = addons?.catalog?.ready?.items.orEmpty()

    Column(Modifier.fillMaxSize().padding(start = 48.dp, top = 24.dp, end = 48.dp)) {
        PageTitle("Addons")
        Spacer(Modifier.height(6.dp))
        Text(
            "Installed add-ons sync with your account. To install new ones, use Stremio on your phone or computer, or the web UI from Settings.",
            style = Type.meta,
        )
        Spacer(Modifier.height(16.dp))
        if (installed.isEmpty()) {
            CenteredMessage(if (addons?.catalog?.ready == null) "Loading…" else "No add-ons installed.")
            return@Column
        }
        LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp), contentPadding = PaddingValues(bottom = 40.dp)) {
            items(installed, key = { it.transportUrl }) { addon ->
                Row(
                    Modifier
                        .fillMaxWidth()
                        .background(Palette.surface, RoundedCornerShape(12.dp))
                        .padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    PosterImage(addon.manifest.logo, Modifier.size(48.dp).clip(RoundedCornerShape(8.dp)), ContentScale.Fit, placeholder = Palette.surfaceHigh)
                    Spacer(Modifier.width(14.dp))
                    Column(Modifier.weight(1f)) {
                        Text("${addon.manifest.name}  ${addon.manifest.version}", style = Type.label)
                        Text(addon.manifest.description.orEmpty(), style = Type.small, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                    if (addon.flags?.protected != true) {
                        ChipButton("Uninstall", onClick = { confirm = addon })
                    }
                }
            }
        }
    }

    confirm?.let { addon ->
        DialogCard("Uninstall ${addon.manifest.name}?", onDismiss = { confirm = null }) {
            Text("It is removed from your account on every device.", style = Type.body.copy(color = Palette.textDim))
            Spacer(Modifier.height(16.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                ChipButton("Uninstall", onClick = {
                    StremioCore.dispatch(Action(type = Action.Type.Ctx(ActionCtx(args = ActionCtx.Args.UninstallAddon(addon)))))
                    confirm = null
                })
                ChipButton("Cancel", onClick = { confirm = null })
            }
        }
    }
}

private val LANGUAGES = listOf(
    "eng" to "English", "hun" to "Hungarian", "ger" to "German", "fre" to "French", "spa" to "Spanish", "ita" to "Italian",
    "por" to "Portuguese", "pol" to "Polish", "rus" to "Russian", "jpn" to "Japanese", "kor" to "Korean", "chi" to "Chinese",
    "dut" to "Dutch", "cze" to "Czech", "slo" to "Slovak", "rum" to "Romanian", "tur" to "Turkish", "ara" to "Arabic",
)

private fun languageChoices(first: String?, second: String?): String {
    val names = listOf(first, second).filterNot { it.isNullOrBlank() }.distinct().map { code -> LANGUAGES.firstOrNull { it.first == code }?.second ?: code.orEmpty() }
    return if (names.isEmpty()) "None" else names.joinToString(", then ")
}

@Composable
fun SettingsScreen() {
    val context = LocalContext.current
    val ctx by rememberCoreState(Field.CTX) { StremioCore.get(it, Ctx) }
    val server by rememberCoreState(Field.STREAMING_SERVER) { StremioCore.get(it, StreamingServer) }
    var menu by remember { mutableStateOf<String?>(null) }
    var confirmLogout by remember { mutableStateOf(false) }
    val settings = ctx?.profile?.settings

    Column(Modifier.fillMaxSize().padding(start = 48.dp, top = 24.dp, end = 48.dp)) {
        PageTitle("Settings")
        Spacer(Modifier.height(16.dp))
        LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp), contentPadding = PaddingValues(bottom = 40.dp)) {
            item {
                val email = ctx?.profile?.auth?.user?.email
                SettingRow("Account", email ?: "Not logged in") {
                    if (email != null) {
                        ChipButton("Log out", onClick = { confirmLogout = true })
                    } else {
                        ChipButton("Log in", onClick = {
                            context.getSharedPreferences("app", android.content.Context.MODE_PRIVATE).edit().putBoolean("guest", false).apply()
                            (context as? android.app.Activity)?.recreate()
                        })
                    }
                }
            }
            item {
                val nav = navigator()
                SettingRow("Home", "Order, names, layout and cards of the rows, and Spotlight") {
                    ChipButton("Customize", onClick = { nav.push(Screen.CustomizeHome) })
                }
            }
            item {
                SettingRow("Subtitles language", languageChoices(settings?.subtitlesLanguage, settings?.secondarySubtitlesLanguage)) {
                    ChipButton("First choice", onClick = { menu = "subtitles" })
                    Spacer(Modifier.width(10.dp))
                    ChipButton("Second choice", onClick = { menu = "subtitles2" })
                }
            }
            item {
                val nav = navigator()
                SettingRow("Subtitle style", "Size, position, font, colours, outline and background") {
                    ChipButton("Change", onClick = { nav.push(Screen.SubtitleStyle) })
                }
            }
            item {
                SettingRow("Audio language", languageChoices(settings?.audioLanguage, settings?.secondaryAudioLanguage)) {
                    ChipButton("First choice", onClick = { menu = "audio" })
                    Spacer(Modifier.width(10.dp))
                    ChipButton("Second choice", onClick = { menu = "audio2" })
                }
            }
            item {
                val ready = server?.settings?.ready
                val fileStatus by ServerFile.status.collectAsState()
                SettingRow(
                    "Streaming server",
                    if (ready != null) "Running, version ${ready.serverVersion}" else fileStatus ?: server?.settings?.error?.message ?: "Starting…",
                ) { ChipButton("Reload", onClick = { Actions.reloadStreamingServer() }) }
            }
            item {
                SettingRow("Web UI", "The full BetterStremio web app, for anything not here yet (log in there separately).") {
                    ChipButton("Open", onClick = { context.startActivity(Intent(context, WebUiActivity::class.java)) })
                }
            }
            item {
                val update by Updater.state.collectAsState()
                SettingRow("Lumière", updateStatus(update)) { UpdateButton(update) }
            }
        }
    }

    val picked = menu
    if (picked != null && settings != null) {
        val second = picked.endsWith("2")
        val subtitles = picked.startsWith("subtitles")
        OptionsDialog(
            (if (subtitles) "Subtitles language" else "Audio language") + if (second) ", when the first isn't available" else "",
            listOf("" to "None") + LANGUAGES,
            when {
                subtitles && second -> settings.secondarySubtitlesLanguage
                subtitles -> settings.subtitlesLanguage
                second -> settings.secondaryAudioLanguage
                else -> settings.audioLanguage
            } ?: "",
            onPick = { choice ->
                val code = choice.ifEmpty { null }
                Actions.updateSettings(
                    when {
                        subtitles && second -> settings.copy(secondarySubtitlesLanguage = code)
                        subtitles -> settings.copy(subtitlesLanguage = code)
                        second -> settings.copy(secondaryAudioLanguage = code)
                        else -> settings.copy(audioLanguage = code)
                    },
                )
                menu = null
            },
            onDismiss = { menu = null },
        )
    }
    if (confirmLogout) {
        DialogCard("Log out?", onDismiss = { confirmLogout = false }) {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                ChipButton("Log out", onClick = { confirmLogout = false; Actions.logout() })
                ChipButton("Cancel", onClick = { confirmLogout = false })
            }
        }
    }
}

@Composable
private fun SettingRow(title: String, value: String, action: @Composable () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .background(Palette.surface, RoundedCornerShape(12.dp))
            .padding(horizontal = 18.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = Type.label)
            if (value.isNotEmpty()) Text(value, style = Type.small)
        }
        action()
    }
}
