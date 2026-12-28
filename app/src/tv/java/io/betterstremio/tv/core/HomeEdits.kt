package io.betterstremio.tv.core

import org.json.JSONArray
import org.json.JSONObject

/**
 * Changes to Home, stored the way the web app's useHomeRows.ts stores them. Order, visibility and titles of
 * add-on rows go to Stremio's synced catalog order when the account has it, everything else to BetterStremio's layout.
 */
object HomeEdits {
    private fun isSynced(key: String) = AccountSync.prefs.value.boardOrder?.any { it.key == key } == true

    /** [rows] is the new order of every row, in which [moved] changed place. */
    fun move(rows: List<String>, moved: String) {
        edit { json -> json.put("order", JSONArray(mergeOrder(rows, json.optJSONArray("order").strings()))) }
        if (isSynced(moved)) AccountSync.editBoard { moveEntry(it, rows, moved) }
    }

    fun setHidden(key: String, hidden: Boolean) {
        val lost = HomeRows.coreLosesKey(key)
        if (!isSynced(key) || lost) edit { json -> json.config(key).put("hidden", hidden) }
        // Hidden in the account, the web app couldn't show such a row again.
        if (isSynced(key)) AccountSync.editBoard { order -> order.map { if (it.key == key) it.copy(hidden = hidden && !lost) else it } }
    }

    /** Null goes back to the row's own title. */
    fun setTitle(key: String, title: String?) {
        val value = title?.trim()?.takeIf { it.isNotEmpty() }
        if (!isSynced(key) || HomeRows.coreLosesKey(key)) edit { json -> json.config(key).put("title", value ?: JSONObject.NULL) }
        if (isSynced(key)) AccountSync.editBoard { order -> order.map { if (it.key == key) it.copy(title = value) else it } }
    }

    fun setLayout(key: String, layout: RowLayout) = edit { json ->
        json.child("layouts").child(key)
            .put("view", layout.view.name.lowercase())
            .put("size", layout.size.name.lowercase())
            .put("shape", layout.shape.name.lowercase())
            .put("lines", layout.lines)
    }

    fun setInCalendar(key: String, inCalendar: Boolean) = edit { json ->
        val others = json.optJSONArray("calendarRows").strings().filter { it != key }
        json.put("calendarRows", JSONArray(if (inCalendar) others + key else others))
    }

    fun setSpotlightContinueWatching() = edit { json -> json.put("spotlightSource", "continue-watching") }

    /** Like Reset on the web: the synced order, titles and visibility of add-on rows stay. */
    fun reset() = AccountSync.editSetting(HomeLayoutState.STORAGE_KEY) { defaults().toString() }

    private fun edit(change: (JSONObject) -> Unit) = AccountSync.editSetting(HomeLayoutState.STORAGE_KEY) { raw -> applyEdit(raw, change) }

    /** Works on the stored JSON itself, so fields this app doesn't know stay. */
    internal fun applyEdit(raw: String?, change: (JSONObject) -> Unit): String {
        val json = raw?.let { runCatching { JSONObject(it) }.getOrNull() }?.takeIf { it.optInt("version") == 1 } ?: defaults()
        change(json)
        return json.toString()
    }

    private fun defaults() = JSONObject()
        .put("version", 1)
        .put("order", JSONArray(HomeLayoutState().order))
        .put("builtins", JSONObject())
        .put("catalogs", JSONObject())
        .put("layouts", JSONObject())
        .put("spotlightSource", "catalogs")
        .put("calendarRows", JSONArray())

    private fun JSONObject.child(name: String) = optJSONObject(name) ?: JSONObject().also { put(name, it) }

    private fun JSONObject.config(key: String) =
        if (key.startsWith(BUILTIN)) child("builtins").child(key.removePrefix(BUILTIN)) else child("catalogs").child(key)

    private fun JSONArray?.strings() = if (this == null) emptyList() else (0 until length()).mapNotNull { opt(it) as? String }

    /** [rows], with the saved rows this TV doesn't show (Downloads, say) kept after the row they followed. */
    internal fun mergeOrder(rows: List<String>, saved: List<String>): List<String> {
        val result = rows.toMutableList()
        saved.forEachIndexed { index, key ->
            if (key in result) return@forEachIndexed
            val before = saved.take(index).lastOrNull { it in result }
            result.add(if (before == null) 0 else result.indexOf(before) + 1, key)
        }
        return result
    }

    /** Moves [moved] in the full catalog order next to the neighbour it has in [rows]. */
    internal fun moveEntry(order: List<BoardEntry>, rows: List<String>, moved: String): List<BoardEntry> {
        val entry = order.firstOrNull { it.key == moved } ?: return order
        val rest = order.filter { it !== entry }
        val keys = rest.map { it.key }.toSet()
        val index = rows.indexOf(moved)
        val after = rows.drop(index + 1).firstOrNull { it in keys }
        val before = rows.take(index).lastOrNull { it in keys }
        val at = when {
            after != null -> rest.indexOfFirst { it.key == after }
            before != null -> rest.indexOfFirst { it.key == before } + 1
            else -> 0
        }
        return rest.take(at) + entry + rest.drop(at)
    }

    private const val BUILTIN = "builtin:"
}
