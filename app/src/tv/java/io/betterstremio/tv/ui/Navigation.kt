package io.betterstremio.tv.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.staticCompositionLocalOf
import com.stremio.core.types.addon.ResourcePath
import com.stremio.core.types.addon.ResourceRequest
import com.stremio.core.types.resource.Stream

enum class Tab { SEARCH, HOME, DISCOVER, LIBRARY, CALENDAR, ADDONS, SETTINGS }

sealed interface Screen {
    data class Main(val tab: Tab = Tab.HOME) : Screen
    data class Details(
        val type: String,
        val id: String,
        val videoId: String? = null,
        /** Set when moving on to the next episode: open its streams and play the matching one. */
        val continueFrom: ContinueFrom? = null,
        /** Open the streams of [videoId] instead of the episode list. */
        val openStreams: Boolean = false,
        /** Tells apart two visits right after each other, from the TV's home screen. */
        val visit: Long = 0,
    ) : Screen

    /** An anime's MyAnimeList page. */
    data class MalPage(val malId: Int, val background: String? = null) : Screen

    data object SubtitleStyle : Screen
    data object CustomizeHome : Screen

    /** The add-on and binge group of the stream that was playing. */
    data class ContinueFrom(val addon: String?, val bingeGroup: String?)

    data class Play(
        val stream: Stream,
        val streamRequest: ResourceRequest?,
        val metaRequest: ResourceRequest?,
        val subtitlesPath: ResourcePath?,
        val title: String,
        /** Where to continue from, in ms (from the library), or 0. */
        val startAt: Long = 0,
        /** Shown while the stream loads. */
        val name: String = title,
        val logo: String? = null,
        val background: String? = null,
    ) : Screen
}

class Navigator {
    val stack = mutableStateListOf<Screen>(Screen.Main())
    val current: Screen get() = stack.last()

    fun push(screen: Screen) {
        stack.add(screen)
    }

    /** Replaces the top screen (e.g. the player going to the next episode). */
    fun replace(screen: Screen) {
        stack[stack.lastIndex] = screen
    }

    fun pop(): Boolean {
        if (stack.size <= 1) return false
        stack.removeAt(stack.lastIndex)
        return true
    }

    fun openTab(tab: Tab) {
        stack.clear()
        stack.add(Screen.Main(tab))
    }
}

val LocalNavigator = staticCompositionLocalOf<Navigator> { error("No navigator") }

@Composable
fun navigator(): Navigator = LocalNavigator.current
