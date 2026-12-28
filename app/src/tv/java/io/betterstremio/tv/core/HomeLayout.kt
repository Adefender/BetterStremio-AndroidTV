package io.betterstremio.tv.core

import org.json.JSONObject

// BetterStremio's Home customization (`betterstremio.homeLayout`), as the web app saves
// and syncs it. Same rules as src/routes/Board/homeLayout/useHomeRows.ts.

enum class RowView { ROW, GRID, FEATURED }
enum class RowSize { SMALL, MEDIUM, LARGE }
enum class RowShape { AUTO, POSTER, LANDSCAPE, SQUARE }

data class RowLayout(
    val view: RowView = RowView.ROW,
    val size: RowSize = RowSize.MEDIUM,
    val shape: RowShape = RowShape.AUTO,
    val lines: Int = 2,
)

data class RowConfig(val hidden: Boolean = false, val title: String? = null)

data class HomeLayoutState(
    val order: List<String> = listOf(CONTINUE_WATCHING_KEY, "builtin:downloads", "builtin:live-tv"),
    val builtins: Map<String, RowConfig> = emptyMap(),
    val catalogs: Map<String, RowConfig> = emptyMap(),
    val layouts: Map<String, RowLayout> = emptyMap(),
    val calendarRows: List<String> = emptyList(),
    /** Whether Spotlight shows Continue Watching rather than add-on catalogs. */
    val spotlightContinueWatching: Boolean = false,
) {
    fun layoutFor(key: String) = layouts[key] ?: RowLayout()

    companion object {
        const val STORAGE_KEY = "betterstremio.homeLayout"
        const val CONTINUE_WATCHING_KEY = "builtin:continue-watching"

        fun parse(raw: String?): HomeLayoutState {
            if (raw.isNullOrBlank()) return HomeLayoutState()
            return runCatching {
                val json = JSONObject(raw)
                if (json.optInt("version") != 1) return HomeLayoutState()
                HomeLayoutState(
                    order = json.optJSONArray("order")?.let { a -> (0 until a.length()).mapNotNull { a.opt(it) as? String } }
                        ?: HomeLayoutState().order,
                    builtins = configs(json.optJSONObject("builtins")),
                    catalogs = configs(json.optJSONObject("catalogs")),
                    layouts = json.optJSONObject("layouts")?.let { layouts ->
                        layouts.keys().asSequence().associateWith { key -> layout(layouts.optJSONObject(key)) }
                    } ?: emptyMap(),
                    calendarRows = json.optJSONArray("calendarRows")?.let { a -> (0 until a.length()).mapNotNull { a.opt(it) as? String } }
                        ?: emptyList(),
                    spotlightContinueWatching = json.optString("spotlightSource") == "continue-watching",
                )
            }.getOrDefault(HomeLayoutState())
        }

        private fun configs(json: JSONObject?): Map<String, RowConfig> = json?.keys()?.asSequence()?.associateWith { key ->
            val entry = json.optJSONObject(key)
            RowConfig(
                hidden = entry?.optBoolean("hidden") == true,
                title = entry?.let { if (it.isNull("title")) null else it.optString("title").takeIf { t -> t.isNotBlank() } },
            )
        } ?: emptyMap()

        private fun layout(json: JSONObject?): RowLayout {
            if (json == null) return RowLayout()
            return RowLayout(
                view = when (json.optString("view")) { "grid" -> RowView.GRID; "featured" -> RowView.FEATURED; else -> RowView.ROW },
                size = when (json.optString("size")) { "small" -> RowSize.SMALL; "large" -> RowSize.LARGE; else -> RowSize.MEDIUM },
                shape = when (json.optString("shape")) {
                    "poster" -> RowShape.POSTER; "landscape" -> RowShape.LANDSCAPE; "square" -> RowShape.SQUARE; else -> RowShape.AUTO
                },
                lines = json.optInt("lines", 2).coerceIn(1, 6),
            )
        }
    }
}

/** A row on Home: the Continue Watching row, or one add-on catalog of the core's Board. */
sealed interface HomeRowSpec {
    val key: String
    val title: String
    val layout: RowLayout

    data class ContinueWatching(override val key: String, override val title: String, override val layout: RowLayout) : HomeRowSpec

    data class Catalog(
        override val key: String,
        override val title: String,
        override val layout: RowLayout,
        /** Index of this catalog in the core's Board model. */
        val boardIndex: Int,
        val inCalendar: Boolean,
    ) : HomeRowSpec
}

/** A catalog as the core's Board model lists it. */
data class CoreBoardCatalog(val index: Int, val transportUrl: String, val addonId: String, val type: String, val id: String, val name: String)

/** A row of Home with everything Customize shows about it, hidden rows included. */
data class HomeRowInfo(
    val key: String,
    val title: String,
    val defaultTitle: String,
    val hidden: Boolean,
    val layout: RowLayout,
    /** Index in the core's Board model; null for Continue Watching. */
    val boardIndex: Int?,
    val inCalendar: Boolean,
) {
    val spec: HomeRowSpec
        get() = if (boardIndex == null) HomeRowSpec.ContinueWatching(key, title, layout) else HomeRowSpec.Catalog(key, title, layout, boardIndex, inCalendar)
}

object HomeRows {
    /** Every row in order, as the web app's Customize mode lists them. */
    fun all(
        layout: HomeLayoutState,
        prefs: AccountPrefs,
        coreCatalogs: List<CoreBoardCatalog>,
        hasContinueWatching: Boolean,
        continueWatchingTitle: String,
    ): List<HomeRowInfo> {
        val synced = prefs.boardOrder?.withIndex()?.associateBy { it.value.key }.orEmpty()

        val catalogRows = coreCatalogs.map { catalog ->
            val entry = synced["Board|${catalog.transportUrl}|${catalog.type}|${catalog.id}"]
            val key = entry?.value?.key ?: "catalog:${catalog.addonId}:${catalog.type}:${catalog.id}"
            val local = if (entry == null || coreLosesKey(key)) layout.catalogs[key] else null
            val default = defaultTitle(catalog.name, catalog.type)
            HomeRowInfo(
                key = key,
                title = local?.title ?: entry?.value?.title ?: default,
                defaultTitle = default,
                hidden = local?.hidden == true || entry?.value?.hidden == true,
                layout = layout.layoutFor(key),
                boardIndex = catalog.index,
                inCalendar = key in layout.calendarRows,
            ) to (entry?.index ?: Int.MAX_VALUE)
        }.distinctBy { it.first.key }.sortedBy { it.second }.map { it.first }

        val config = layout.builtins["continue-watching"]
        val builtinRows = if (hasContinueWatching || config?.hidden == true) {
            listOf(
                HomeRowInfo(
                    key = HomeLayoutState.CONTINUE_WATCHING_KEY,
                    title = config?.title ?: continueWatchingTitle,
                    defaultTitle = continueWatchingTitle,
                    hidden = config?.hidden == true,
                    layout = layout.layoutFor(HomeLayoutState.CONTINUE_WATCHING_KEY),
                    boardIndex = null,
                    inCalendar = false,
                ),
            )
        } else {
            emptyList()
        }

        val placed = catalogRows.map { it.key }.filter { coreLosesKey(it) && it in layout.order }
        val defaultOrder = placeBuiltins(catalogRows.map { it.key } - placed.toSet(), builtinRows.map { it.key } + placed, layout.order)
        // Without Stremio's synced order, the saved one decides for catalogs too.
        val order = if (catalogRows.any { it.key !in synced }) applySavedOrder(defaultOrder, layout.order) else defaultOrder
        val byKey = (catalogRows + builtinRows).associateBy { it.key }
        return order.mapNotNull { byKey[it] }
    }

    /**
     * stremio-core joins the parts of a catalog's key with "|" and splits it there again, so on the web and phone it
     * can't find the settings of catalogs with "|" in their address, as Torrentio's have. Title, visibility and place of
     * those rows are in the home layout instead, in all apps.
     */
    fun coreLosesKey(key: String) = key.startsWith("Board|") && key.count { it == '|' } > 3

    fun defaultTitle(name: String, type: String): String {
        val typeLabel = when (type) {
            "movie" -> "Movie"
            "series" -> "Series"
            "channel" -> "Channel"
            "tv" -> "TV"
            else -> type.replaceFirstChar { it.uppercase() }
        }
        return if (name.isBlank()) typeLabel else "$name - $typeLabel"
    }

    /** A built-in row goes before the first catalog that followed it when the order was saved. */
    private fun placeBuiltins(catalogKeys: List<String>, builtinKeys: List<String>, savedOrder: List<String>): List<String> {
        val result = catalogKeys.toMutableList()
        val catalogKeySet = catalogKeys.toSet()
        val top = mutableListOf<String>()
        savedOrder.filter { it in builtinKeys }.forEach { key ->
            val position = savedOrder.indexOf(key)
            val anchor = savedOrder.drop(position + 1).firstOrNull { it in catalogKeySet }
            when {
                anchor != null -> result.add(result.indexOf(anchor), key)
                savedOrder.take(position).any { it in catalogKeySet } -> result.add(key)
                else -> top.add(key)
            }
        }
        val unsaved = builtinKeys.filter { it !in savedOrder }
        return top + unsaved + result
    }

    /** Orders rows by the saved order; unsaved rows stay right after the row they follow by default. */
    private fun applySavedOrder(defaultOrder: List<String>, savedOrder: List<String>): List<String> {
        val saved = savedOrder.withIndex().associate { it.value to it.index }
        val result = defaultOrder.filter { it in saved }.sortedBy { saved.getValue(it) }.toMutableList()
        defaultOrder.forEachIndexed { index, key ->
            if (key in saved) return@forEachIndexed
            val predecessor = defaultOrder.take(index).reversed().firstOrNull { it in result }
            result.add(if (predecessor == null) 0 else result.indexOf(predecessor) + 1, key)
        }
        return result
    }
}
