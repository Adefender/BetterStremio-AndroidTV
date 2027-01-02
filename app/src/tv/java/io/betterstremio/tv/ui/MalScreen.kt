package io.betterstremio.tv.ui

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Shader
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListPrefetchStrategy
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.layout.LazyLayoutCacheWindow
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.request.crossfade
import coil3.request.transformations
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Border
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import io.betterstremio.tv.core.MalLink
import io.betterstremio.tv.core.MalListEntry
import io.betterstremio.tv.core.MalPage
import io.betterstremio.tv.core.MalPages
import io.betterstremio.tv.core.MalProgress
import io.betterstremio.tv.core.MalStatus
import io.betterstremio.tv.core.People
import io.betterstremio.tv.core.Person
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** What the MAL button on a title's page opens; [count] is null for an anime that isn't on the list. */
data class MalTarget(val malId: Int, val count: String?)

/** The MAL entry of a film, or of the season on screen; of the part that [episode] is in when MAL splits the season. */
@Composable
fun rememberMalTarget(id: String, isSeries: Boolean, season: Int?, episode: Int?): MalTarget? {
    val source by MalProgress.source.collectAsState()
    val list by MalProgress.list.collectAsState()
    val inSeason = remember(list, id, season) { list.ofSeason(id, season) }
    val exact = remember(list, id, season, episode) { if (episode != null) list.ofEpisode(id, season, episode) else inSeason }
    // Stays while the next episode is looked up, so the button doesn't blink.
    var found by remember(id, season) { mutableStateOf(MalPages.cachedId(id, season.takeIf { isSeries }, episode)) }
    LaunchedEffect(source, exact, id, season, episode) {
        val from = source ?: return@LaunchedEffect
        if (exact != null || isSeries && season == null) return@LaunchedEffect
        // Moving through the episodes quickly asks only once.
        delay(400)
        found = MalPages.find(from, id, season.takeIf { isSeries }, episode)
    }
    if (source == null) return null
    val unlisted = found?.takeIf { exact == null && it != inSeason?.malId }
    return if (unlisted != null) MalTarget(unlisted, null) else (exact ?: inSeason)?.let { MalTarget(it.malId, it.label) } ?: found?.let { MalTarget(it, null) }
}

@Composable
fun MalButton(target: MalTarget, onClick: () -> Unit, modifier: Modifier = Modifier) {
    // Loads the page while the button has the focus, so it opens at once.
    var focused by remember { mutableStateOf(false) }
    LaunchedEffect(focused, target.malId) {
        val source = MalProgress.source.value
        if (focused && source != null && MalPages.cached(target.malId) == null) {
            launch { MalPages.load(source, target.malId) }
            if (MalPages.cachedPeople(target.malId) == null) MalPages.loadPeople(target.malId)
        }
    }
    Surface(
        onClick = onClick,
        modifier = modifier.onFocusChanged { focused = it.isFocused }.height(44.dp),
        shape = ClickableSurfaceDefaults.shape(CircleShape),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.07f),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = Color(0x33FFFFFF),
            contentColor = Palette.text,
            focusedContainerColor = Color.White,
            focusedContentColor = Color.Black,
        ),
    ) {
        Row(Modifier.height(44.dp).padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("MAL", style = Type.label.copy(color = Color.Unspecified, fontSize = 14.sp))
            if (target.count != null) Text(target.count, style = Type.label.copy(color = Color.Unspecified), modifier = Modifier.padding(start = 8.dp))
        }
    }
}

private val Panel = Color(0x17FFFFFF)
private val Star = Color(0xFFFFC107)
private val PanelShape = RoundedCornerShape(10.dp)
private val START = 32.dp
private val END = 45.dp

/** Sections scroll themselves to the top when they get the focus. */
private object NoScroll : BringIntoViewSpec {
    override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float) = 0f
}

private class Section(val key: String, val content: @Composable () -> Unit)

private sealed interface MalDialog {
    data object Edit : MalDialog
    data class Qr(val title: String, val url: String, val text: String) : MalDialog
    data class Video(val trailer: Trailer) : MalDialog
    data class Reading(val title: String, val text: String) : MalDialog
}

@Composable
fun MalScreen(screen: Screen.MalPage) {
    val source by MalProgress.source.collectAsState()
    var page by remember { mutableStateOf(MalPages.cached(screen.malId)) }
    var people by remember { mutableStateOf(MalPages.cachedPeople(screen.malId)) }
    var error by remember { mutableStateOf<String?>(null) }
    var attempt by remember { mutableIntStateOf(0) }

    LaunchedEffect(source, attempt) {
        // At the start of the app the add-on may not be known yet.
        val from = source ?: return@LaunchedEffect
        error = null
        // Also when it is cached, as the list entry may have changed.
        MalPages.load(from, screen.malId).onSuccess { page = it }.onFailure { if (page == null) error = it.message }
    }
    LaunchedEffect(attempt) { if (people == null) people = MalPages.loadPeople(screen.malId) }

    Box(Modifier.fillMaxSize()) {
        MalArt(screen.background)
        val current = page
        if (current != null) {
            Page(current, people, screen.background, onEntry = { page = page?.copy(entry = it) })
        } else {
            // Stays until the button takes the focus: a button focused as it appears isn't drawn as focused.
            FocusHolder()
            if (error != null) Failed(error.orEmpty()) { attempt++ } else CenteredMessage("Loading from MyAnimeList…")
        }
    }
}

@Composable
private fun Failed(message: String, onRetry: () -> Unit) {
    val focus = remember { FocusMemory(null) }
    Column(Modifier.fillMaxSize(), Arrangement.Center, Alignment.CenterHorizontally) {
        Text("The MyAnimeList page couldn't be loaded", style = Type.rowTitle)
        Text(message, style = Type.body.copy(color = Palette.textDim), modifier = Modifier.padding(top = 6.dp, bottom = 18.dp))
        ChipButton("Try again", onRetry, Modifier.focusMemory(focus, "retry", true))
    }
    var shown by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        delay(100)
        shown = true
    }
    focus.Restore(ready = shown)
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun Page(page: MalPage, people: People?, background: String?, onEntry: (MalListEntry) -> Unit) {
    val nav = navigator()
    val scope = rememberCoroutineScope()
    val memory = rememberFocusMemory()
    // Prepares the next sections while the screen stands still, and keeps the last ones.
    val list = rememberLazyListState(remember { LazyLayoutCacheWindow(1f, 1f) })
    var dialog by remember { mutableStateOf<MalDialog?>(null) }

    fun open(link: MalLink, backdrop: String?) = nav.push(Screen.MalPage(link.malId, backdrop ?: link.picture))

    val sections = buildList {
        add(Section("head") {
            Head(
                page, memory,
                onEdit = { dialog = MalDialog.Edit },
                onTrailer = { dialog = MalDialog.Video(Trailer(page.videos.map { it.url })) },
                onPhone = { dialog = MalDialog.Qr("Open on your phone", page.url, "Scan this with your phone to open the page on MyAnimeList.") },
                onButtons = {
                    // With the whole synopsis open, the buttons may be below the screen.
                    scope.launch {
                        val layout = list.layoutInfo
                        val head = layout.visibleItemsInfo.firstOrNull { it.index == 0 } ?: return@launch
                        list.animateScrollToItem(0, (head.size + layout.afterContentPadding - layout.viewportEndOffset).coerceAtLeast(0))
                    }
                },
                onSynopsis = { scope.launch { list.animateScrollToItem(0) } },
            )
        })
        if (people != null && people.characters.isNotEmpty()) add(Section("characters") {
            CardRow("Characters and voice actors", "from AniList", people.characters, memory, "character", { 86.dp }, onClick = {}) {
                Portrait(it.character, null)
                if (it.actor != null) {
                    Spacer(Modifier.height(4.dp))
                    Portrait(it.actor, null)
                }
            }
        })
        if (page.videos.isNotEmpty()) add(Section("videos") {
            CardRow("Videos", null, page.videos, memory, "video", { 190.dp }, onClick = { dialog = MalDialog.Video(Trailer(it.url)) }) {
                Captioned(it.thumbnail, 16f / 9f, it.title, null)
            }
        })
        add(Section("information") { InformationAndMembers(page, memory) })
        if (page.related.isNotEmpty()) add(Section("related") {
            CardRow("Related anime", null, page.related, memory, "related", { 104.dp }, onClick = { open(it, background) }) { Captioned(it.picture, 0.7f, it.title, it.note) }
        })
        if (people != null && people.staff.isNotEmpty()) add(Section("staff") {
            CardRow("Staff", "from AniList", people.staff, memory, "staff", { 86.dp }, onClick = {}) { Portrait(it.person, it.role) }
        })
        if (page.openings.isNotEmpty() || page.endings.isNotEmpty()) add(Section("themes") {
            Row(Modifier.padding(start = START, end = END), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                Themes("Opening theme", page.openings, memory, "openings") { dialog = MalDialog.Reading("Opening theme", it) }
                Themes("Ending theme", page.endings, memory, "endings") { dialog = MalDialog.Reading("Ending theme", it) }
            }
        })
        add(Section("discussions") {
            Discussions(page, memory) { title, url -> dialog = MalDialog.Qr(title, url, "Scan this with your phone to read it on MyAnimeList.") }
        })
        if (page.recommendations.isNotEmpty()) add(Section("recommendations") {
            CardRow("Recommendations", null, page.recommendations, memory, "recommendation", { 104.dp }, onClick = { open(it, null) }) { Captioned(it.picture, 0.7f, it.title, it.note) }
        })
    }

    Row(Modifier.fillMaxSize()) {
        Side(page, memory)
        CompositionLocalProvider(LocalBringIntoViewSpec provides NoScroll) {
            LazyColumn(Modifier.weight(1f), list, contentPadding = PaddingValues(top = 32.dp, bottom = 36.dp), verticalArrangement = Arrangement.spacedBy(26.dp)) {
                itemsIndexed(sections, key = { _, section -> section.key }) { index, section ->
                    Box(Modifier.fillMaxWidth().onFocusChanged { if (it.hasFocus && index > 0) scope.launch { list.animateScrollToItem(index) } }) { section.content() }
                }
            }
        }
    }
    memory.Restore(ready = true) { list.scrollToItem(0) }

    when (val open = dialog) {
        MalDialog.Edit -> EditDialog(page, onSaved = { onEntry(it); dialog = null }, onDismiss = { dialog = null })
        is MalDialog.Qr -> QrDialog(open.title, open.url, open.text) { dialog = null }
        is MalDialog.Video -> TrailerPlayer(open.trailer) { dialog = null }
        is MalDialog.Reading -> ReadingDialog(open.title, open.text) { dialog = null }
        null -> {}
    }
}

/** The picture and the user's own entry, which stay while the rest scrolls. */
@Composable
private fun Side(page: MalPage, memory: FocusMemory) {
    var index by rememberSaveable { mutableIntStateOf(0) }
    val pictures = page.pictures
    Column(Modifier.padding(start = 45.dp, top = 32.dp).width(200.dp)) {
        MalCard(onClick = { if (pictures.isNotEmpty()) index = (index + 1) % pictures.size }, modifier = Modifier.focusMemory(memory, "picture", false), scale = 1.02f) {
            PosterImage(pictures.getOrNull(index), Modifier.fillMaxWidth().aspectRatio(0.7f))
        }
        if (pictures.size > 1) {
            Row(Modifier.fillMaxWidth().padding(top = 7.dp), Arrangement.spacedBy(4.dp, Alignment.CenterHorizontally)) {
                // More would not fit under the picture.
                repeat(minOf(pictures.size, 15)) {
                    val current = it == minOf(index, 14)
                    Box(Modifier.size(if (current) 11.dp else 4.dp, 4.dp).background(if (current) Palette.accent else Color(0x55FFFFFF), CircleShape))
                }
            }
        }
        val entry = page.entry
        Column(Modifier.padding(top = 10.dp).fillMaxWidth().background(Panel, PanelShape).padding(horizontal = 9.dp, vertical = 10.dp)) {
            if (entry == null) {
                Text("Not on your list", style = Type.label.copy(color = Palette.textDim))
            } else {
                Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
                    Text(entry.status.label, style = Type.label)
                    Text("${entry.watched}/${page.episodes ?: "?"}", style = Type.meta.copy(color = Palette.text))
                }
                if (page.episodes != null) {
                    Box(Modifier.padding(vertical = 7.dp).fillMaxWidth().height(3.dp).clip(CircleShape).background(Color(0x33FFFFFF))) {
                        Box(Modifier.fillMaxWidth((entry.watched.toFloat() / page.episodes).coerceIn(0f, 1f)).height(3.dp).background(Palette.accent))
                    }
                } else {
                    Spacer(Modifier.height(6.dp))
                }
                Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
                    Text("Your score", style = Type.meta)
                    if (entry.score > 0) Row {
                        Text("★ ", style = Type.label.copy(color = Star))
                        Text("${entry.score}", style = Type.label)
                    } else {
                        Text("None", style = Type.meta)
                    }
                }
            }
        }
    }
}

@Composable
private fun Head(page: MalPage, memory: FocusMemory, onEdit: () -> Unit, onTrailer: () -> Unit, onPhone: () -> Unit, onButtons: () -> Unit, onSynopsis: () -> Unit) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    val firstButton = remember { FocusRequester() }
    Column(Modifier.padding(start = START, end = END)) {
        Text(page.title, style = Type.heroTitle.copy(fontSize = 27.sp, lineHeight = 32.sp), maxLines = 2, overflow = TextOverflow.Ellipsis)
        if (page.english != null) Text(page.english, style = Type.body.copy(color = Palette.textDim, fontSize = 14.sp), maxLines = 1, overflow = TextOverflow.Ellipsis)
        Row(Modifier.padding(top = 6.dp), Arrangement.spacedBy(11.dp)) { page.facts.forEach { Text(it, style = Type.body) } }
        if (page.genres.isNotEmpty()) {
            Row(Modifier.padding(top = 8.dp), Arrangement.spacedBy(4.dp)) {
                page.genres.take(7).forEach { Text(it, style = Type.small.copy(color = Palette.text), maxLines = 1, modifier = Modifier.background(Color(0x24FFFFFF), CircleShape).padding(horizontal = 10.dp, vertical = 4.dp)) }
            }
        }
        Row(Modifier.padding(top = 11.dp).fillMaxWidth().background(Panel, PanelShape).padding(vertical = 10.dp)) {
            page.numbers.forEach { (label, value) ->
                Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(label, style = Type.small)
                    Row {
                        if (label == "Score" && value != "N/A") Text("★ ", style = Type.rowTitle.copy(color = Star, fontSize = 17.sp))
                        Text(value, style = Type.rowTitle.copy(fontSize = 17.sp), maxLines = 1)
                    }
                }
            }
        }
        if (page.synopsis != null) {
            Surface(
                onClick = { expanded = !expanded },
                // Its text lines up with the rest; only the focus reaches outside.
                modifier = Modifier.padding(top = 6.dp).onFocusChanged { if (it.isFocused) onSynopsis() }.focusProperties { down = firstButton }.focusMemory(memory, "synopsis", false),
                shape = ClickableSurfaceDefaults.shape(PanelShape),
                scale = ClickableSurfaceDefaults.scale(focusedScale = 1f),
                colors = ClickableSurfaceDefaults.colors(Color.Transparent, Palette.text, Color(0x2EFFFFFF), Palette.text),
            ) {
                Text(page.synopsis, style = Type.body, maxLines = if (expanded) Int.MAX_VALUE else 4, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(vertical = 5.dp).animateContentSize())
            }
        }
        Row(Modifier.padding(top = 8.dp).onFocusChanged { if (it.hasFocus) onButtons() }, Arrangement.spacedBy(8.dp)) {
            val listed = page.entry != null
            ChipButton(if (listed) "Edit my list" else "Add to my list", onEdit, Modifier.focusRequester(firstButton).focusMemory(memory, "edit", true), if (listed) Icons.Outlined.Edit else Icons.Filled.Add)
            if (page.videos.isNotEmpty()) ChipButton("Trailer", onTrailer, Modifier.focusMemory(memory, "trailer", false), Icons.Filled.PlayArrow)
            ChipButton("Open on phone (QR code)", onPhone, Modifier.focusMemory(memory, "phone", false))
        }
    }
}

/** A card or panel with a white border when focused. */
@Composable
private fun MalCard(onClick: () -> Unit, modifier: Modifier = Modifier, scale: Float = 1f, color: Color = Color.Transparent, content: @Composable () -> Unit) {
    Surface(
        onClick = onClick,
        modifier = modifier,
        shape = ClickableSurfaceDefaults.shape(PanelShape),
        scale = ClickableSurfaceDefaults.scale(focusedScale = scale),
        border = ClickableSurfaceDefaults.border(focusedBorder = Border(androidx.compose.foundation.BorderStroke(2.dp, Palette.focusBorder), shape = PanelShape)),
        colors = ClickableSurfaceDefaults.colors(color, Palette.text, color, Palette.text),
    ) { content() }
}

@Composable
private fun SectionTitle(title: String, note: String? = null) {
    Row(Modifier.padding(bottom = 9.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(title, style = Type.rowTitle.copy(fontSize = 15.sp))
        if (note != null) Text(note, style = Type.small.copy(color = Palette.textFaint), modifier = Modifier.padding(start = 6.dp))
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun <T> CardRow(title: String, note: String?, items: List<T>, memory: FocusMemory, key: String, width: (T) -> Dp, onClick: (T) -> Unit, card: @Composable ColumnScope.(T) -> Unit) {
    val edge = with(LocalDensity.current) { START.toPx() }
    Column {
        Box(Modifier.padding(start = START)) { SectionTitle(title, note) }
        CompositionLocalProvider(LocalBringIntoViewSpec provides remember(edge) { StartAlignedBringIntoView(edge) }) {
            LazyRow(state = rememberLazyListState(prefetchStrategy = remember { LazyListPrefetchStrategy(8) }), contentPadding = PaddingValues(start = START, end = END), horizontalArrangement = Arrangement.spacedBy(11.dp)) {
                itemsIndexed(items) { index, item ->
                    MalCard(onClick = { onClick(item) }, modifier = Modifier.width(width(item)).focusMemory(memory, "$key:$index", false), scale = 1.05f) {
                        Column { card(item) }
                    }
                }
            }
        }
    }
}

/**
 * Crops a card's picture and draws its round corners, and the shade behind a name, into it once. Clipping and blending
 * them for dozens of cards on every frame is slow on the TV.
 */
private class CardArt(private val name: String, private val width: Int, private val height: Int, private val shade: Boolean) : coil3.transform.Transformation() {
    override val cacheKey = "card-$name-1"

    override suspend fun transform(input: Bitmap, size: coil3.size.Size): Bitmap {
        val output = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(output)
        val scale = maxOf(width.toFloat() / input.width, height.toFloat() / input.height)
        val picture = BitmapShader(input, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
        // Faces are in the upper part of a portrait.
        val top = if (shade) 0f else (height - input.height * scale) / 2
        picture.setLocalMatrix(Matrix().apply { setScale(scale, scale); postTranslate((width - input.width * scale) / 2, top) })
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        val corner = 20f
        fun draw(shader: Shader) = canvas.drawRoundRect(0f, 0f, width.toFloat(), height.toFloat(), corner, corner, paint.apply { this.shader = shader })
        draw(picture)
        if (shade) draw(LinearGradient(0f, height * 0.72f, 0f, height.toFloat(), 0, 0xE6000000.toInt(), Shader.TileMode.CLAMP))
        return output
    }
}

// Twice the size in dp: the TV's interface is 1920 pixels wide.
private val PersonArt = CardArt("person", 172, 228, shade = true)
private val VideoArt = CardArt("video", 380, 214, shade = false)
private val AnimeArt = CardArt("anime", 208, 297, shade = false)

@Composable
private fun CardPicture(url: String?, art: CardArt, modifier: Modifier) {
    val context = LocalContext.current
    var loaded by remember(url) { mutableStateOf(false) }
    AsyncImage(
        model = remember(url) { ImageRequest.Builder(context).data(url).transformations(art).crossfade(150).build() },
        contentDescription = null,
        onSuccess = { loaded = true },
        modifier = if (loaded) modifier else modifier.background(Palette.surface, PanelShape),
    )
}

/** The page's backdrop, darkened once instead of on every frame, and opaque so that nothing is blended below it. */
private object PageArt : coil3.transform.Transformation() {
    private const val WIDTH = 960
    private const val HEIGHT = 540
    override val cacheKey = "mal-page-1"

    override suspend fun transform(input: Bitmap, size: coil3.size.Size): Bitmap {
        val output = Bitmap.createBitmap(WIDTH, HEIGHT, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(output)
        val solid = Palette.background.toArgb()
        canvas.drawColor(solid)
        val scale = maxOf(WIDTH.toFloat() / input.width, HEIGHT.toFloat() / input.height)
        val paint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.DITHER_FLAG)
        // What is left of the picture under the darkness.
        paint.alpha = 46
        canvas.drawBitmap(input, Matrix().apply { setScale(scale, scale); postTranslate((WIDTH - input.width * scale) / 2, (HEIGHT - input.height * scale) * 0.3f) }, paint)
        paint.alpha = 255
        val clear = Palette.background.copy(alpha = 0f).toArgb()
        paint.shader = LinearGradient(0f, 0f, WIDTH * 0.7f, 0f, solid, clear, Shader.TileMode.CLAMP)
        canvas.drawRect(0f, 0f, WIDTH.toFloat(), HEIGHT.toFloat(), paint)
        paint.shader = LinearGradient(0f, HEIGHT * 0.5f, 0f, HEIGHT.toFloat(), clear, solid, Shader.TileMode.CLAMP)
        canvas.drawRect(0f, 0f, WIDTH.toFloat(), HEIGHT.toFloat(), paint)
        output.setHasAlpha(false)
        return output
    }
}

@Composable
private fun MalArt(url: String?) {
    val context = LocalContext.current
    AsyncImage(
        model = remember(url) { ImageRequest.Builder(context).data(url).transformations(PageArt).crossfade(200).build() },
        contentDescription = null,
        contentScale = ContentScale.FillBounds,
        modifier = Modifier.fillMaxSize(),
    )
}

/** Someone's picture with the name on it. */
@Composable
private fun Portrait(person: Person, role: String?) {
    Box(Modifier.fillMaxWidth().aspectRatio(0.755f)) {
        CardPicture(person.picture, PersonArt, Modifier.fillMaxSize())
        Column(Modifier.align(Alignment.BottomStart).fillMaxWidth().padding(start = 5.dp, end = 5.dp, top = 14.dp, bottom = 4.dp)) {
            Text(person.name, style = Type.small.copy(color = Color.White, fontSize = 10.sp, lineHeight = 12.sp), maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (role != null) Text(role, style = Type.small.copy(fontSize = 9.sp, lineHeight = 11.sp), maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** A picture with its title below. */
@Composable
private fun ColumnScope.Captioned(picture: String?, ratio: Float, title: String, note: String?) {
    CardPicture(picture, if (ratio > 1) VideoArt else AnimeArt, Modifier.fillMaxWidth().aspectRatio(ratio))
    Column(Modifier.padding(horizontal = 5.dp, vertical = 5.dp)) {
        if (note != null) Text(note, style = Type.small.copy(color = Palette.accentSoft, fontSize = 10.sp), maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(title, style = Type.small.copy(color = Palette.text, lineHeight = 14.sp), maxLines = 2, minLines = 2, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun InformationAndMembers(page: MalPage, memory: FocusMemory) {
    Row(Modifier.padding(start = START, end = END), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        if (page.information.isNotEmpty()) MalCard(onClick = {}, modifier = Modifier.weight(1f).focusMemory(memory, "information", false), color = Panel) {
            Column(Modifier.fillMaxWidth().padding(14.dp)) {
                SectionTitle("Information")
                page.information.forEach { (label, value) ->
                    Row(Modifier.padding(vertical = 3.dp)) {
                        Text(label, style = Type.meta, modifier = Modifier.width(62.dp))
                        Text(value, style = Type.meta.copy(color = Palette.text))
                    }
                }
            }
        }
        if (page.statistics.isNotEmpty()) MalCard(onClick = {}, modifier = Modifier.weight(1f).focusMemory(memory, "members", false), color = Panel) {
            val most = page.statistics.maxOf { it.second }.coerceAtLeast(1)
            Column(Modifier.fillMaxWidth().padding(14.dp)) {
                SectionTitle("On members' lists")
                page.statistics.forEach { (status, count) ->
                    Row(Modifier.padding(top = 3.dp).fillMaxWidth(), Arrangement.SpaceBetween) {
                        Text(status.label, style = Type.meta)
                        Text(MalPages.grouped(count), style = Type.meta.copy(color = Palette.text))
                    }
                    Box(Modifier.padding(top = 3.dp, bottom = 2.dp).fillMaxWidth().height(3.dp).clip(CircleShape).background(Color(0x22FFFFFF))) {
                        Box(Modifier.fillMaxWidth(count.toFloat() / most).height(3.dp).background(Palette.accent))
                    }
                }
            }
        }
    }
}

private const val THEMES_SHOWN = 4

@Composable
private fun androidx.compose.foundation.layout.RowScope.Themes(title: String, songs: List<String>, memory: FocusMemory, key: String, onOpen: (String) -> Unit) {
    if (songs.isEmpty()) return
    MalCard(onClick = { onOpen(songs.joinToString("\n\n")) }, modifier = Modifier.weight(1f).focusMemory(memory, key, false), color = Panel) {
        Column(Modifier.fillMaxWidth().padding(14.dp)) {
            SectionTitle(title)
            songs.take(THEMES_SHOWN).forEach { Text(it, style = Type.meta.copy(color = Palette.text, lineHeight = 16.sp), maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(vertical = 3.dp)) }
            if (songs.size > THEMES_SHOWN) Text("${songs.size - THEMES_SHOWN} more", style = Type.meta.copy(color = Palette.accentSoft), modifier = Modifier.padding(top = 3.dp))
        }
    }
}

@Composable
private fun Discussions(page: MalPage, memory: FocusMemory, onOpen: (title: String, url: String) -> Unit) {
    Column(Modifier.padding(start = START, end = END), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        SectionTitle("Discussions and reviews", "open on your phone")
        page.topics.forEachIndexed { index, topic ->
            MalCard(onClick = { onOpen(topic.title, topic.url) }, modifier = Modifier.fillMaxWidth().focusMemory(memory, "topic:$index", false), color = Panel) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 8.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                    Text(topic.title, style = Type.label, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                    Text(listOfNotNull("${MalPages.grouped(topic.posts)} posts", topic.lastPostAt?.let { "last on $it" }).joinToString(", "), style = Type.small)
                }
            }
        }
        Row(Modifier.padding(top = 2.dp), Arrangement.spacedBy(8.dp)) {
            // MAL accepts any name between the ID and the page.
            ChipButton("All discussions", { onOpen("Discussions", "${page.url}/_/forum") }, Modifier.focusMemory(memory, "forum", false))
            ChipButton("Reviews", { onOpen("Reviews", "${page.url}/_/reviews") }, Modifier.focusMemory(memory, "reviews", false))
        }
    }
}

/** Long text; Up and Down scroll it. */
@Composable
private fun ReadingDialog(title: String, text: String, onDismiss: () -> Unit) {
    val scroll = rememberScrollState()
    val scope = rememberCoroutineScope()
    val focus = remember { FocusRequester() }
    val step = with(LocalDensity.current) { 76.dp.toPx() }
    DialogCard(title, onDismiss) {
        Column(
            Modifier.onPreviewKeyEvent { event ->
                val direction = when (event.key) {
                    Key.DirectionDown -> 1
                    Key.DirectionUp -> -1
                    else -> return@onPreviewKeyEvent false
                }
                if (event.type == KeyEventType.KeyDown) scope.launch { scroll.scrollBy(direction * step) }
                true
            },
        ) {
            Text(text, style = Type.body, modifier = Modifier.heightIn(max = 300.dp).verticalScroll(scroll))
            Spacer(Modifier.height(16.dp))
            ChipButton("Close", onDismiss, Modifier.focusRequester(focus))
        }
    }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
}

private val SCORES = listOf("None", "1 Appalling", "2 Horrible", "3 Very bad", "4 Bad", "5 Average", "6 Fine", "7 Good", "8 Very good", "9 Great", "10 Masterpiece")

@Composable
private fun EditDialog(page: MalPage, onSaved: (MalListEntry) -> Unit, onDismiss: () -> Unit) {
    val before = page.entry
    var entry by remember { mutableStateOf(before ?: MalListEntry(MalStatus.PLAN_TO_WATCH, 0, 0)) }
    var saving by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val first = remember { FocusRequester() }
    val total = page.episodes

    fun save() {
        if (saving) return
        val source = MalProgress.source.value ?: return
        saving = true
        error = null
        scope.launch {
            MalPages.save(source, page.malId, before, entry)
                .onSuccess {
                    MalProgress.refresh()
                    onSaved(it)
                }
                .onFailure { error = it.message }
            saving = false
        }
    }

    DialogCard(if (before == null) "Add to my list" else "Edit my list", onDismiss = { if (!saving) onDismiss() }) {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            EditRow("Status", entry.status.label, if (before == null) Modifier.focusRequester(first) else Modifier) { by ->
                val all = MalStatus.entries
                entry = entry.withStatus(all[(entry.status.ordinal + by + all.size) % all.size], total)
            }
            EditRow("Episodes", "${entry.watched} / ${total ?: "?"}", if (before != null) Modifier.focusRequester(first) else Modifier) { by -> entry = entry.withWatched(entry.watched + by, total) }
            EditRow("Your score", SCORES[entry.score.coerceIn(0, 10)]) { by -> entry = entry.copy(score = (entry.score + by).coerceIn(0, 10)) }
            Text("Left and right change a value.", style = Type.small, modifier = Modifier.padding(top = 2.dp, bottom = 8.dp))
            if (error != null) Text("Not saved: $error", style = Type.body.copy(color = Color(0xFFFF8A80)), modifier = Modifier.padding(bottom = 8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                ChipButton("Cancel", { if (!saving) onDismiss() })
                ChipButton(if (saving) "Saving…" else "Save to MyAnimeList", ::save, selected = true)
            }
        }
        // The dialog's window puts the focus on the first row when it opens.
        val windowFocused = LocalWindowInfo.current.isWindowFocused
        LaunchedEffect(windowFocused) {
            if (!windowFocused) return@LaunchedEffect
            repeat(3) {
                runCatching { first.requestFocus() }
                delay(50)
            }
        }
    }
}

/** One value, changed with Left and Right (or OK for the next). */
@Composable
private fun EditRow(label: String, value: String, modifier: Modifier = Modifier, onChange: (by: Int) -> Unit) {
    Surface(
        onClick = { onChange(1) },
        modifier = modifier.fillMaxWidth().onPreviewKeyEvent { event ->
            val by = when (event.key) {
                Key.DirectionLeft -> -1
                Key.DirectionRight -> 1
                else -> return@onPreviewKeyEvent false
            }
            if (event.type == KeyEventType.KeyDown) onChange(by)
            true
        },
        shape = ClickableSurfaceDefaults.shape(PanelShape),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.02f),
        colors = ClickableSurfaceDefaults.colors(Palette.surfaceHigh, Palette.text, Color.White, Color.Black),
    ) {
        Row(Modifier.padding(horizontal = 14.dp, vertical = 11.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(label, style = Type.label.copy(color = Color.Unspecified), modifier = Modifier.weight(1f))
            Text("‹", style = Type.rowTitle.copy(color = Color.Unspecified))
            Text(value, style = Type.label.copy(color = Color.Unspecified, textAlign = TextAlign.Center), modifier = Modifier.width(130.dp))
            Text("›", style = Type.rowTitle.copy(color = Color.Unspecified))
        }
    }
}
