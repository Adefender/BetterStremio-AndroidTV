package io.betterstremio.tv

import androidx.lifecycle.Lifecycle
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.delay
import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import com.stremio.core.Field
import com.stremio.core.models.Ctx
import io.betterstremio.tv.core.AccountSync
import io.betterstremio.tv.core.Actions
import io.betterstremio.tv.core.MalProgress
import io.betterstremio.tv.core.OpenRequest
import io.betterstremio.tv.core.StremioCore
import io.betterstremio.tv.core.WatchNext
import io.betterstremio.tv.core.rememberCoreState
import io.betterstremio.tv.ui.BetterStremioTheme
import io.betterstremio.tv.ui.StartingLogo
import io.betterstremio.tv.ui.DetailsScreen
import io.betterstremio.tv.ui.LocalNavigator
import io.betterstremio.tv.ui.LoginScreen
import io.betterstremio.tv.ui.MainScreen
import io.betterstremio.tv.ui.Navigator
import io.betterstremio.tv.ui.Palette
import io.betterstremio.tv.ui.PlayerScreen
import io.betterstremio.tv.ui.RailScaffold
import io.betterstremio.tv.ui.Screen
import io.betterstremio.tv.ui.Tab
import io.betterstremio.tv.ui.UpdatePrompt
import kotlin.concurrent.thread

/** The native TV app: Stremio's core with a Compose for TV interface. */
class MainActivity : ComponentActivity() {
    private var lastBackAt = 0L
    /** From a card on the TV's home screen, until it is opened. */
    private var openRequest by mutableStateOf<OpenRequest?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) openRequest = WatchNext.read(intent)
        setContent {
            BetterStremioTheme {
                val navigator = remember { Navigator() }
                CompositionLocalProvider(LocalNavigator provides navigator) {
                    Box(
                        Modifier
                            .fillMaxSize()
                            .background(Palette.background),
                    ) { App(navigator) }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        WatchNext.read(intent)?.let { openRequest = it }
    }

    override fun onStart() {
        super.onStart()
        // The other app's server may have stopped while this app was in the background.
        thread(name = "server-check") {
            if (!StremioCore.ready.value) return@thread
            (application as BetterStremioApp).ensureStreamingServer()
            Actions.reloadStreamingServer()
        }
    }

    @Composable
    private fun App(navigator: Navigator) {
        val ready by StremioCore.ready.collectAsState()
        val ctx by rememberCoreState(Field.CTX) { StremioCore.get(it, Ctx) }
        if (!ready || ctx == null) {
            StartingLogo()
            return
        }
        val authKey = ctx?.profile?.auth?.key?.takeIf { it.isNotEmpty() }
        val prefs = remember { getSharedPreferences("app", MODE_PRIVATE) }
        var guest by remember { mutableStateOf(prefs.getBoolean("guest", false)) }
        if (authKey == null && !guest) {
            LaunchedEffect(Unit) { AccountSync.clear() }
            LoginScreen(onGuest = {
                prefs.edit().putBoolean("guest", true).apply()
                guest = true
            })
            return
        }
        LaunchedEffect(authKey) {
            if (authKey == null) return@LaunchedEffect
            prefs.edit().putBoolean("guest", false).apply()
            // Again whenever the app comes back to the screen, and every few minutes, like the web app.
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                Actions.pullAddons()
                Actions.syncLibrary()
                Actions.pullNotifications()
                while (true) {
                    AccountSync.refresh(authKey)
                    delay(5 * 60_000)
                }
            }
        }

        // At start, when the app comes back to the screen, and after the player, as the add-on marks an episode while it plays.
        val malSource by produceState<String?>(null, ctx) {
            value = MalProgress.installedSource(applicationContext)
            // The core may store a change just after it reports it.
            delay(2_000)
            value = MalProgress.installedSource(applicationContext)
        }
        val playing = navigator.current is Screen.Play
        LaunchedEffect(malSource, playing) {
            if (!playing) repeatOnLifecycle(Lifecycle.State.STARTED) { MalProgress.load(malSource) }
        }

        LaunchedEffect(openRequest) {
            val request = openRequest ?: return@LaunchedEffect
            openRequest = null
            navigator.openTab(Tab.HOME)
            navigator.push(Screen.Details(request.type, request.id, request.videoId, openStreams = request.videoId != null, visit = System.nanoTime()))
        }

        val context = LocalContext.current
        BackHandler {
            if (navigator.pop()) return@BackHandler
            val current = navigator.current
            if (current is Screen.Main && current.tab != Tab.HOME) {
                navigator.openTab(Tab.HOME)
                return@BackHandler
            }
            val now = System.currentTimeMillis()
            if (now - lastBackAt < 2000) {
                moveTaskToBack(true)
            } else {
                lastBackAt = now
                Toast.makeText(context, R.string.press_back_again, Toast.LENGTH_SHORT).show()
            }
        }

        // Development builds only: adb shell am start -n …/.MainActivity --es play <url>
        if (BuildConfig.DEV_HOOKS) {
            // --es addon <base url>: adds an add-on with streams and subtitles. --es open <type>/<id>/<video id>: its streams.
            LaunchedEffect(Unit) {
                intent.getStringExtra("addon")?.let { base ->
                    val resources = listOf("meta", "stream", "subtitles").map { com.stremio.core.types.addon.ManifestResource(name = it, types = listOf("series"), idPrefixes = listOf("tt", "test")) }
                    val manifest = com.stremio.core.types.addon.Manifest(
                        id = "test.addon", version = "1.0.0", name = "Test", types = listOf("series"), resources = resources,
                        behaviorHints = com.stremio.core.types.addon.ManifestBehaviorHints(adult = false, p2p = false, configurable = false, configurationRequired = false),
                    )
                    val addon = com.stremio.core.types.addon.AddonDescriptor(
                        manifest = manifest, transportUrl = "$base/manifest.json",
                        flags = com.stremio.core.types.addon.DescriptorFlags(official = false, protected = false),
                        installed = false, installable = true, upgradeable = false, uninstallable = true,
                    )
                    io.betterstremio.tv.core.StremioCore.dispatch(
                        com.stremio.core.runtime.msg.Action(
                            type = com.stremio.core.runtime.msg.Action.Type.Ctx(
                                com.stremio.core.runtime.msg.ActionCtx(args = com.stremio.core.runtime.msg.ActionCtx.Args.InstallAddon(addon)),
                            ),
                        ),
                    )
                }
                val (type, id, videoId) = intent.getStringExtra("open")?.split("/") ?: return@LaunchedEffect
                navigator.push(Screen.Details(type, id, videoId, openStreams = true))
            }
            LaunchedEffect(Unit) {
                val url = intent.getStringExtra("play") ?: return@LaunchedEffect
                val stream = com.stremio.core.types.resource.Stream(
                    source = com.stremio.core.types.resource.Stream.Source.Url(com.stremio.core.types.resource.Stream.Url(url)),
                    behaviorHints = com.stremio.core.types.resource.StreamBehaviorHints(notWebReady = false),
                    deepLinks = com.stremio.core.types.resource.StreamDeepLinks("", com.stremio.core.types.resource.StreamDeepLinks.ExternalPlayerLink()),
                )
                navigator.push(Screen.Play(stream, null, null, null, "Test"))
            }
        }

        // Each screen keeps its scroll position and focus while other screens are on top of it.
        val stateHolder = rememberSaveableStateHolder()
        val screen = navigator.current
        fun keyOf(index: Int, screen: Screen) = when (screen) {
            is Screen.Main -> "main:${screen.tab}"
            else -> "$index:$screen"
        }
        val key = keyOf(navigator.stack.lastIndex, screen)
        // A closed page starts afresh when it is opened again; only the tabs are remembered.
        val visited = remember { mutableSetOf<String>() }
        LaunchedEffect(key) {
            val open = navigator.stack.mapIndexed(::keyOf).toSet()
            visited.filter { it !in open && !it.startsWith("main:") }.forEach {
                stateHolder.removeState(it)
                visited.remove(it)
            }
            visited += key
        }
        if (screen is Screen.Main) UpdatePrompt()
        stateHolder.SaveableStateProvider(key) {
            when (screen) {
                is Screen.Main -> MainScreen(screen.tab)
                is Screen.Details -> RailScaffold(null) { DetailsScreen(screen) }
                is Screen.Play -> PlayerScreen(screen)
                is Screen.MalPage -> io.betterstremio.tv.ui.MalScreen(screen)
                Screen.SubtitleStyle -> io.betterstremio.tv.ui.SubtitleStyleScreen()
                Screen.CustomizeHome -> io.betterstremio.tv.ui.CustomizeHomeScreen()
            }
        }
    }
}
