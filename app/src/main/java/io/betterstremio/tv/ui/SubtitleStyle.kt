package io.betterstremio.tv.ui

import androidx.compose.foundation.layout.widthIn
import androidx.compose.ui.text.style.TextOverflow
import android.content.Context
import android.graphics.Typeface
import android.os.Handler
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.text.Cue
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ForwardingRenderer
import androidx.media3.exoplayer.Renderer
import androidx.media3.exoplayer.RenderersFactory
import androidx.media3.exoplayer.audio.AudioRendererEventListener
import androidx.media3.exoplayer.metadata.MetadataOutput
import androidx.media3.exoplayer.text.TextOutput
import androidx.media3.exoplayer.video.VideoRendererEventListener
import androidx.media3.ui.CaptionStyleCompat
import androidx.media3.ui.SubtitleView
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import io.betterstremio.tv.core.Actions
import io.betterstremio.tv.core.StremioCore
import io.github.peerless2012.ass.media.AssHandler
import io.github.peerless2012.ass.media.render.AssRenderer

// How subtitles look and when they show: the style, its panel, and the delay.

/**
 * Size, position, colours, opacity and boldness are Stremio settings, kept on this device like the other Stremio
 * apps. The font, edge and whether styled (ASS) subtitles keep their own look are kept on the TV.
 */
data class SubtitleStyle(
    val size: Int = 100,
    /** Distance from the bottom, in percent of the screen on top of a small margin. */
    val offset: Int = 0,
    val bold: Boolean = false,
    val textColor: String = "#FFFFFFFF",
    val backgroundColor: String = "#00000000",
    val outlineColor: String = "#000000FF",
    val opacity: Int = 100,
    val font: String = "sans-serif",
    val edge: String = "outline",
    val keepAssStyle: Boolean = true,
) {
    fun save(context: Context) {
        prefs(context).edit().putString("font", font).putString("edge", edge).putBoolean("keepAssStyle", keepAssStyle).apply()
        val settings = runCatching { StremioCore.ctx().profile.settings }.getOrNull() ?: return
        Actions.updateSettings(
            settings.copy(
                subtitlesSize = size,
                subtitlesOffset = offset,
                subtitlesBold = bold,
                subtitlesTextColor = textColor,
                subtitlesBackgroundColor = backgroundColor,
                subtitlesOutlineColor = outlineColor,
                subtitlesOpacity = opacity,
            ),
        )
    }

    companion object {
        private fun prefs(context: Context) = context.getSharedPreferences("subtitles", Context.MODE_PRIVATE)

        fun load(context: Context): SubtitleStyle {
            val prefs = prefs(context)
            val local = SubtitleStyle(
                font = prefs.getString("font", null) ?: "sans-serif",
                edge = prefs.getString("edge", null) ?: "outline",
                keepAssStyle = prefs.getBoolean("keepAssStyle", true),
            )
            val settings = runCatching { StremioCore.ctx().profile.settings }.getOrNull() ?: return local
            return local.copy(
                size = settings.subtitlesSize,
                offset = settings.subtitlesOffset,
                bold = settings.subtitlesBold,
                textColor = settings.subtitlesTextColor,
                backgroundColor = settings.subtitlesBackgroundColor,
                outlineColor = settings.subtitlesOutlineColor,
                opacity = settings.subtitlesOpacity,
            )
        }
    }
}

/** Stremio stores colours as #RRGGBB or #RRGGBBAA; Android wants AARRGGBB. */
private fun parseColor(value: String, default: Int): Int {
    val hex = value.removePrefix("#")
    return runCatching {
        when (hex.length) {
            8 -> (hex.substring(6) + hex.substring(0, 6)).toLong(16).toInt()
            6 -> "FF$hex".toLong(16).toInt()
            else -> default
        }
    }.getOrDefault(default)
}

fun SubtitleView.apply(style: SubtitleStyle, controlsVisible: Boolean = false) {
    fun color(value: String, default: Int): Int {
        val color = parseColor(value, default)
        return (color and 0xFFFFFF) or (((color ushr 24) * style.opacity.coerceIn(0, 100) / 100) shl 24)
    }
    setApplyEmbeddedFontSizes(false)
    // Without their own look, ASS subtitles use this one entirely.
    setApplyEmbeddedStyles(style.keepAssStyle)
    setStyle(
        CaptionStyleCompat(
            color(style.textColor, android.graphics.Color.WHITE),
            color(style.backgroundColor, android.graphics.Color.TRANSPARENT),
            android.graphics.Color.TRANSPARENT,
            when (style.edge) {
                "shadow" -> CaptionStyleCompat.EDGE_TYPE_DROP_SHADOW
                "none" -> CaptionStyleCompat.EDGE_TYPE_NONE
                else -> CaptionStyleCompat.EDGE_TYPE_OUTLINE
            },
            color(style.outlineColor, android.graphics.Color.BLACK),
            Typeface.create(style.font, if (style.bold) Typeface.BOLD else Typeface.NORMAL),
        ),
    )
    setFractionalTextSize(SubtitleView.DEFAULT_TEXT_SIZE_FRACTION * style.size / 100f)
    // They move up while the controls are on screen.
    val padding = 0.06f + style.offset.coerceIn(0, 90) / 100f
    setBottomPaddingFraction(if (controlsVisible) maxOf(padding, 0.3f) else padding)
}

/** How much later subtitles show than their file says, in microseconds. Negative is earlier. */
class SubtitleDelay {
    @Volatile
    var us: Long = 0
}

/** The usual renderers plus libass's, with the subtitle ones running [delay] behind. */
class DelayedSubtitleRenderers(context: Context, private val ass: AssHandler, private val delay: SubtitleDelay) : RenderersFactory {
    private val default = DefaultRenderersFactory(context).setExtensionRendererMode(DefaultRenderersFactory.EXTENSION_RENDERER_MODE_ON)

    override fun createRenderers(
        eventHandler: Handler,
        videoRendererEventListener: VideoRendererEventListener,
        audioRendererEventListener: AudioRendererEventListener,
        textRendererOutput: TextOutput,
        metadataRendererOutput: MetadataOutput,
    ): Array<Renderer> {
        val renderers = default.createRenderers(eventHandler, videoRendererEventListener, audioRendererEventListener, textRendererOutput, metadataRendererOutput)
        return (renderers.map { if (it.trackType == androidx.media3.common.C.TRACK_TYPE_TEXT) Delayed(it) else it } + Delayed(AssRenderer(ass))).toTypedArray()
    }

    private inner class Delayed(renderer: Renderer) : ForwardingRenderer(renderer) {
        override fun render(positionUs: Long, elapsedRealtimeUs: Long) = super.render(positionUs - delay.us, elapsedRealtimeUs)
    }
}

private val SIZES = listOf(50, 60, 75, 85, 100, 115, 125, 150, 175, 200, 250)
private val FONTS = listOf(
    "sans-serif" to "Sans", "sans-serif-medium" to "Sans medium", "sans-serif-condensed" to "Condensed", "serif" to "Serif",
    "monospace" to "Monospace", "casual" to "Casual", "cursive" to "Cursive",
)
private val EDGES = listOf("outline" to "Outline", "shadow" to "Shadow", "none" to "None")
private val TEXT_COLORS = listOf(
    "#FFFFFFFF" to "White", "#FFFF00FF" to "Yellow", "#FFE8A3FF" to "Cream", "#D0D0D0FF" to "Light grey",
    "#8BE9FDFF" to "Cyan", "#7CFC9AFF" to "Green", "#FFB3D9FF" to "Pink", "#FFA040FF" to "Orange",
)
private val OUTLINE_COLORS = listOf("#000000FF" to "Black", "#404040FF" to "Dark grey", "#1A237EFF" to "Navy", "#5B1A7AFF" to "Purple", "#7A1A1AFF" to "Red", "#FFFFFFFF" to "White")
private val BACKGROUNDS = listOf("#00000000" to "None", "#00000040" to "Black 25%", "#00000080" to "Black 50%", "#000000BF" to "Black 75%", "#000000FF" to "Black", "#1C1A24CC" to "Dark purple")

private fun sameColor(a: String, b: String) = parseColor(a, 1).let { x -> parseColor(b, 2).let { y -> x == y || (x ushr 24 == 0 && y ushr 24 == 0) } }

/**
 * The style settings at the right of the screen. Left and Right change the focused one.
 * [delayMs] is null outside the player.
 */
@Composable
fun SubtitleStylePanel(style: SubtitleStyle, onStyle: (SubtitleStyle) -> Unit, delayMs: Long? = null, onDelay: (Long) -> Unit = {}, styledTrack: Boolean = false) {
    val first = remember { FocusRequester() }
    fun colors(options: List<Pair<String, String>>, current: String, step: Int): String {
        val index = options.indexOfFirst { sameColor(it.first, current) }
        return options[(index + step + options.size) % options.size].first
    }
    fun nameOf(options: List<Pair<String, String>>, current: String) = options.firstOrNull { sameColor(it.first, current) }?.second ?: "Custom"
    fun cycle(options: List<Pair<String, String>>, current: String, step: Int): String {
        val index = options.indexOfFirst { it.first == current }.coerceAtLeast(0)
        return options[(index + step + options.size) % options.size].first
    }
    // A styled track with its own look only takes the size and delay.
    val own = !(styledTrack && style.keepAssStyle)

    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.CenterEnd) {
        Column(Modifier.fillMaxHeight().width(340.dp).background(Color(0xF0141219)).padding(horizontal = 20.dp, vertical = 22.dp)) {
            Text("Subtitle style", style = Type.rowTitle, modifier = Modifier.padding(start = 6.dp))
            Spacer(Modifier.height(4.dp))
            Text("Left and Right change a setting", style = Type.small, modifier = Modifier.padding(start = 6.dp))
            Spacer(Modifier.height(10.dp))
            LazyColumn(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                if (delayMs != null) {
                    item {
                        val text = when {
                            delayMs == 0L -> "None"
                            delayMs > 0 -> "%.1f s later".format(java.util.Locale.ENGLISH, delayMs / 1000f)
                            else -> "%.1f s earlier".format(java.util.Locale.ENGLISH, -delayMs / 1000f)
                        }
                        Stepper("Delay", text, onReset = { onDelay(0) }, modifier = Modifier.focusRequester(first)) { onDelay((delayMs + it * 100).coerceIn(-60_000, 60_000)) }
                    }
                }
                item {
                    Stepper("Size", "${style.size}%", onReset = { onStyle(style.copy(size = 100)) }, modifier = if (delayMs == null) Modifier.focusRequester(first) else Modifier) { step ->
                        val next = if (step > 0) SIZES.firstOrNull { it > style.size } else SIZES.lastOrNull { it < style.size }
                        if (next != null) onStyle(style.copy(size = next))
                    }
                }
                item {
                    Stepper("Styled subtitles (ASS)", if (style.keepAssStyle) "Original look" else "My style") { onStyle(style.copy(keepAssStyle = !style.keepAssStyle)) }
                }
                if (own) {
                    item {
                        Stepper("Position", if (style.offset == 0) "Bottom" else "Up ${style.offset}%", onReset = { onStyle(style.copy(offset = 0)) }) {
                            onStyle(style.copy(offset = (style.offset + it * 2).coerceIn(0, 90)))
                        }
                    }
                    item { Stepper("Font", FONTS.firstOrNull { it.first == style.font }?.second ?: "Sans") { onStyle(style.copy(font = cycle(FONTS, style.font, it))) } }
                    item { Stepper("Bold", if (style.bold) "On" else "Off") { onStyle(style.copy(bold = !style.bold)) } }
                    item {
                        Stepper("Text colour", nameOf(TEXT_COLORS, style.textColor), swatch = style.textColor) { onStyle(style.copy(textColor = colors(TEXT_COLORS, style.textColor, it))) }
                    }
                    item { Stepper("Edge", EDGES.firstOrNull { it.first == style.edge }?.second ?: "Outline") { onStyle(style.copy(edge = cycle(EDGES, style.edge, it))) } }
                    item {
                        Stepper("Edge colour", nameOf(OUTLINE_COLORS, style.outlineColor), swatch = style.outlineColor) {
                            onStyle(style.copy(outlineColor = colors(OUTLINE_COLORS, style.outlineColor, it)))
                        }
                    }
                    item {
                        Stepper("Background", nameOf(BACKGROUNDS, style.backgroundColor)) { onStyle(style.copy(backgroundColor = colors(BACKGROUNDS, style.backgroundColor, it))) }
                    }
                    item { Stepper("Opacity", "${style.opacity}%", onReset = { onStyle(style.copy(opacity = 100)) }) { onStyle(style.copy(opacity = (style.opacity + it * 10).coerceIn(10, 100))) } }
                    item {
                        Stepper("Reset to default", "Press OK", onReset = { onStyle(SubtitleStyle(keepAssStyle = style.keepAssStyle)) }) {}
                    }
                }
            }
        }
    }
    LaunchedEffect(Unit) { runCatching { first.requestFocus() } }
}

/** One setting: Left and Right step it; OK resets it when there is [onReset], else steps forward. */
@Composable
internal fun Stepper(label: String, value: String, modifier: Modifier = Modifier, onReset: (() -> Unit)? = null, swatch: String? = null, onStep: (Int) -> Unit) {
    var focused by remember { mutableStateOf(false) }
    Surface(
        onClick = { onReset?.invoke() ?: onStep(1) },
        modifier = modifier
            .fillMaxWidth()
            .height(38.dp)
            .onFocusChanged { focused = it.isFocused }
            .onPreviewKeyEvent { event ->
                val step = when (event.key) {
                    Key.DirectionLeft -> -1
                    Key.DirectionRight -> 1
                    else -> return@onPreviewKeyEvent false
                }
                if (event.type == KeyEventType.KeyDown) onStep(step)
                true
            },
        shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(8.dp)),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1f),
        colors = ClickableSurfaceDefaults.colors(containerColor = Color.Transparent, contentColor = Palette.text, focusedContainerColor = Color.White, focusedContentColor = Color.Black),
    ) {
        Row(Modifier.fillMaxSize().padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(label, style = Type.label.copy(color = Color.Unspecified), modifier = Modifier.weight(1f), maxLines = 1)
            if (swatch != null) {
                Box(Modifier.size(14.dp).background(Color(parseColor(swatch, 0)), CircleShape).border(1.dp, Color.Gray, CircleShape))
                Spacer(Modifier.width(7.dp))
            }
            Text(if (focused) "‹  $value  ›" else value, style = Type.meta.copy(color = if (focused) Color.Black else Palette.textDim), maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 170.dp))
        }
    }
}

/** A sample subtitle in [style], for when nobody is talking. */
@Composable
fun SubtitlePreview(style: SubtitleStyle, modifier: Modifier = Modifier) {
    AndroidView(
        factory = { SubtitleView(it).apply { setCues(listOf(Cue.Builder().setText("This is how subtitles look.\nEven on two lines.").build())) } },
        update = { it.apply(style) },
        modifier = modifier,
    )
}

/** Subtitle style from Settings, over a picture-like background. */
@Composable
fun SubtitleStyleScreen() {
    val context = LocalContext.current
    val nav = navigator()
    var style by remember { mutableStateOf(SubtitleStyle.load(context)) }
    BackHandler { nav.pop() }
    Box(Modifier.fillMaxSize().background(androidx.compose.ui.graphics.Brush.linearGradient(listOf(Color(0xFF3E5C76), Color(0xFFB08968), Color(0xFF2B2D42))))) {
        SubtitlePreview(style, Modifier.fillMaxHeight().fillMaxWidth(0.64f))
        SubtitleStylePanel(style, onStyle = { style = it; it.save(context) })
    }
}
