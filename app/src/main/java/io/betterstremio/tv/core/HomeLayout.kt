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

object HomeRows {
    fun build(
        layout: HomeLayoutState,
        prefs: AccountPrefs,
        coreCatalogs: List<CoreBoardCatalog>,
        hasContinueWatching: Boolean,
        continueWatchingTitle: String,
    ): List<HomeRowSpec> {
        // Stremio's synced order: weight ids number the account's Board catalogs from 1.
        val weights = prefs.boardWeights?.takeIf { prefs.boardCatalogs.isNotEmpty() }
        val weightByKey = HashMap<String, Pair<Int, CatalogWeight>>()
        weights?.forEachIndexed { position, weight ->
            val catalog = prefs.boardCatalogs.getOrNull(kotlin.math.abs(weight.id) - 1) ?: return@forEachIndexed
            weightByKey[catalog.contentKey] = position to weight
        }
        val synced = weightByKey.isNotEmpty()

        data class Row(val key: String, val spec: HomeRowSpec?, val hidden: Boolean, val position: Int)

        val catalogRows = coreCatalogs.map { catalog ->
            val contentKey = "Board|${catalog.transportUrl}|${catalog.type}|${catalog.id}"
            val fallbackKey = "catalog:${catalog.addonId}:${catalog.type}:${catalog.id}"
            val weight = weightByKey[contentKey]
            val key = if (weight != null) contentKey else fallbackKey
            val local = if (weight == null) layout.catalogs[key] else null
            val hidden = weight?.second?.id?.let { it < 0 } ?: (local?.hidden == true)
            val title = weight?.second?.title ?: local?.title ?: defaultTitle(catalog.name, catalog.type)
            Row(
                key = key,
                spec = HomeRowSpec.Catalog(
                    key = key,
                    title = title,
                    layout = layout.layouts[key] ?: layout.layouts[fallbackKey] ?: RowLayout(),
                    boardIndex = catalog.index,
                    inCalendar = key in layout.calendarRows || fallbackKey in layout.calendarRows,
                ),
                hidden = hidden,
                position = weight?.first ?: (Int.MAX_VALUE / 2 + catalog.index),
            )
        }.let { rows -> if (synced) rows.sortedBy { it.position } else rows }

        val builtinRows = buildList {
            val config = layout.builtins["continue-watching"]
            if (hasContinueWatching) {
                add(
                    Row(
                        key = HomeLayoutState.CONTINUE_WATCHING_KEY,
                        spec = HomeRowSpec.ContinueWatching(
                            key = HomeLayoutState.CONTINUE_WATCHING_KEY,
                            title = config?.title ?: continueWatchingTitle,
                            layout = layout.layoutFor(HomeLayoutState.CONTINUE_WATCHING_KEY),
                        ),
                        // On the web a hidden row can still show in Spotlight, which the TV doesn't have.
                        hidden = config?.hidden == true && !layout.spotlightContinueWatching,
                        position = 0,
                    ),
                )
            }
        }

        val defaultOrder = placeBuiltins(catalogRows.map { it.key }, builtinRows.map { it.key }, layout.order)
        val order = (if (synced) defaultOrder else applySavedOrder(defaultOrder, layout.order))
            .let { keys ->
                // Standing in for Spotlight, it goes where Spotlight is: on top.
                val key = HomeLayoutState.CONTINUE_WATCHING_KEY
                if (layout.spotlightContinueWatching && layout.builtins["continue-watching"]?.hidden == true && key in keys) listOf(key) + (keys - key) else keys
            }
        val byKey = (catalogRows + builtinRows).associateBy { it.key }
        return order.mapNotNull { byKey[it] }.filter { !it.hidden }.mapNotNull { it.spec }
    }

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
