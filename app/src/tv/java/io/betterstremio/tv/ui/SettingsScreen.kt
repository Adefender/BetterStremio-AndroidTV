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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Text
import com.stremio.core.Field
import com.stremio.core.models.Ctx
import com.stremio.core.models.StreamingServer
import io.betterstremio.tv.ServerFile
import io.betterstremio.tv.WebUiActivity
import io.betterstremio.tv.core.Actions
import io.betterstremio.tv.core.SkipOrder
import io.betterstremio.tv.core.SkipSettings
import io.betterstremio.tv.core.AccountSync
import io.betterstremio.tv.core.StremioCore
import io.betterstremio.tv.core.Updater
import io.betterstremio.tv.core.rememberCoreState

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
    val synced by AccountSync.prefs.collectAsState()
    var skip by remember(synced.betterStremio[SkipSettings.STORAGE_KEY]) { mutableStateOf(SkipSettings.load(context)) }
    var skipMenu by remember { mutableStateOf<String?>(null) }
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
                val off = skip.order == SkipOrder.OFF
                SettingRow("Skip intros and endings", skip.order.label + if (off) "" else if (skip.automatic) " · skips by itself" else " · with a button") {
                    ChipButton("Sources", onClick = { skipMenu = "sources" })
                    if (!off) {
                        Spacer(Modifier.width(10.dp))
                        ChipButton("How", onClick = { skipMenu = "how" })
                    }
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
    fun saveSkip(next: SkipSettings) {
        skip = next
        next.save(context)
        skipMenu = null
    }
    when (skipMenu) {
        "sources" -> OptionsDialog(
            "Times from introdb.app and aniskip.com. The second is asked when the first has none.",
            SkipOrder.entries.map { it.name to it.label },
            skip.order.name,
            onPick = { saveSkip(skip.copy(order = SkipOrder.valueOf(it))) },
            onDismiss = { skipMenu = null },
        )
        "how" -> OptionsDialog(
            "Intros and recaps",
            listOf("false" to "Show a button", "true" to "Skip by itself"),
            skip.automatic.toString(),
            onPick = { saveSkip(skip.copy(automatic = it.toBoolean())) },
            onDismiss = { skipMenu = null },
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
