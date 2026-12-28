package io.betterstremio.tv.core

import android.content.Context
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import kotlin.math.abs

/** A catalog shown on Home, as the account's add-on collection lists it. */
data class BoardCatalog(val transportUrl: String, val addonId: String, val type: String, val id: String, val name: String) {
    /** Key of this catalog in Stremio's synced content settings. */
    val contentKey get() = "Board|$transportUrl|$type|$id"
    val fallbackKey get() = "catalog:$addonId:$type:$id"
}

/** One Board catalog in Stremio's synced Home order. */
data class BoardEntry(val key: String, val hidden: Boolean, val title: String?)

data class AccountPrefs(
    /** BetterStremio's synced settings (`betterstremio.*` keys), as stored by the web app. */
    val betterStremio: Map<String, String> = emptyMap(),
    /** Board catalogs in the order Stremio numbers them for its synced order. */
    val boardCatalogs: List<BoardCatalog> = emptyList(),
    /**
     * Every Board catalog in Stremio's synced order, with visibility and titles. Null when the account doesn't
     * have that feature; Home then keeps them in its own layout, as the web app does.
     */
    val boardOrder: List<BoardEntry>? = null,
)

/**
 * Syncs what the web app syncs and stremio-core-kotlin does not know about: BetterStremio's own settings
 * (a hidden library item, see src/common/settingsSync.ts) and Stremio's catalog order (`premiumPrefs.catalogWeights`).
 *
 * Changes show at once, are kept on the device until the account has them, and are put on top of the
 * account's newest copy, so other settings changed elsewhere in the meantime are kept.
 */
object AccountSync {
    private const val TAG = "AccountSync"
    private const val SETTINGS_ITEM_ID = "betterstremio:settings"
    private const val PUSH_DELAY = 1500L
    private const val API = "https://api.strem.io/api/"

    /** Replaced in tests. */
    internal var send: (method: String, body: JSONObject) -> String = ::post

    private val _prefs = MutableStateFlow(AccountPrefs())
    val prefs: StateFlow<AccountPrefs> = _prefs

    private val _saveFailed = MutableStateFlow(false)
    /** Whether changes made here are still waiting because the last attempt to save them failed. */
    val saveFailed: StateFlow<Boolean> = _saveFailed

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val network = Mutex()
    private val lock = Any()
    private var pushJob: Job? = null
    private var session: String? = null
    private var cacheFile: File? = null

    // Changed here and not saved to the account yet.
    private val dirtyKeys = mutableSetOf<String>()
    private var dirtyBoard = false

    fun loadCache(context: Context) {
        val file = File(context.filesDir, "account-prefs.json").also { cacheFile = it }
        if (!file.exists()) return
        runCatching { synchronized(lock) { decode(JSONObject(file.readText())) } }
            .onFailure { Log.w(TAG, "Ignoring cached prefs", it) }
    }

    fun clear() = synchronized(lock) {
        pushJob?.cancel()
        session = null
        dirtyKeys.clear()
        dirtyBoard = false
        _saveFailed.value = false
        _prefs.value = AccountPrefs()
        cacheFile?.delete()
        Unit
    }

    /** Changes one of BetterStremio's synced settings; [change] gets the current value. */
    fun editSetting(key: String, change: (String?) -> String) = synchronized(lock) {
        val current = _prefs.value
        val next = change(current.betterStremio[key])
        if (next == current.betterStremio[key]) return
        _prefs.value = current.copy(betterStremio = current.betterStremio + (key to next))
        dirtyKeys += key
        changed()
    }

    /** Changes Stremio's synced catalog order; does nothing when the account has none. */
    fun editBoard(change: (List<BoardEntry>) -> List<BoardEntry>) = synchronized(lock) {
        val current = _prefs.value
        val order = current.boardOrder ?: return
        val next = change(order)
        if (next == order) return
        _prefs.value = current.copy(boardOrder = next)
        dirtyBoard = true
        changed()
    }

    private fun changed() {
        save()
        pushJob?.cancel()
        val authKey = session ?: return
        pushJob = scope.launch {
            delay(PUSH_DELAY)
            // A newer change must not stop a request halfway.
            withContext(NonCancellable) { refresh(authKey) }
        }
    }

    private fun save() {
        runCatching { cacheFile?.writeText(encode().toString()) }.onFailure { Log.w(TAG, "Prefs not cached", it) }
    }

    /** Sends what changed here, then takes the account's copy. */
    suspend fun refresh(authKey: String) = withContext(Dispatchers.IO) {
        network.withLock {
            synchronized(lock) { session = authKey }
            val settings = runCatching { syncSettings(authKey) }.onFailure { Log.w(TAG, "BetterStremio settings not synced", it) }
            val board = runCatching { syncBoard(authKey) }.onFailure { Log.w(TAG, "Catalog order not synced", it) }
            synchronized(lock) {
                // Logged out in the meantime.
                if (session != authKey) return@withLock
                _saveFailed.value = (settings.isFailure && dirtyKeys.isNotEmpty()) || (board.isFailure && dirtyBoard)
                save()
            }
        }
    }

    private fun syncSettings(authKey: String) {
        val sent = synchronized(lock) { dirtyKeys.associateWith { _prefs.value.betterStremio[it] } }
        val remote = fetchSettings(authKey)
        var data = remote?.data.orEmpty()
        if (sent.any { (key, value) -> value != null && data[key] != value }) {
            data = data + sent.mapNotNull { (key, value) -> value?.let { key to it } }
            // Newer than the copy it replaces, even if this TV's clock is behind.
            putSettings(authKey, data, maxOf(System.currentTimeMillis(), (remote?.mtime ?: 0) + 1))
        }
        synchronized(lock) {
            if (session != authKey) return
            val local = _prefs.value.betterStremio
            // Keys changed again while this ran stay waiting.
            dirtyKeys.removeAll { key -> key in sent && local[key] == sent[key] }
            _prefs.update { it.copy(betterStremio = data + local.filterKeys { key -> key in dirtyKeys }) }
        }
    }

    private fun syncBoard(authKey: String) {
        val sent = synchronized(lock) { if (dirtyBoard) _prefs.value.boardOrder else null }
        val catalogs = fetchBoardCatalogs(authKey)
        val user = call("getUser", JSONObject().put("authKey", authKey)) as? JSONObject ?: error("getUser: no user")
        // The same test as stremio-core: the account's feature list, or a running subscription.
        val organizes = user.optJSONObject("features")?.optBoolean("catalogWeights") == true ||
            runCatching { Instant.parse(user.optString("premium_expire")) }.getOrNull()?.isAfter(Instant.now()) == true
        val weights = user.optJSONObject("premiumPrefs")?.optJSONObject("catalogWeights")
        val board = weights?.optJSONArray("board") ?: JSONArray()
        var order = if (organizes) BoardOrder.read(board, catalogs) else null
        if (sent != null && order != null) {
            val next = BoardOrder.write(sent, catalogs)
            if (next.toString() != board.toString()) {
                check(BoardOrder.matches(board, catalogs)) { "The account's catalog order doesn't fit its add-ons; not overwriting it" }
                val body = JSONObject()
                    .put("board", next)
                    .put("search", weights?.optJSONArray("search") ?: JSONArray())
                    .put("streams", weights?.optJSONArray("streams") ?: JSONArray())
                call("premiumPrefs/saveCatalogWeights", JSONObject().put("type", "SaveCatalogWeights").put("authKey", authKey).put("catalogWeights", body))
            }
            order = BoardOrder.read(next, catalogs)
        }
        synchronized(lock) {
            if (session != authKey) return
            val local = _prefs.value.boardOrder
            if (dirtyBoard && (order == null || local === sent)) dirtyBoard = false
            _prefs.update { it.copy(boardCatalogs = catalogs, boardOrder = if (dirtyBoard) local else order) }
        }
    }

    private fun call(method: String, body: JSONObject): Any? {
        val json = JSONObject(send(method, body))
        if (!json.isNull("error")) throw IllegalStateException("$method: ${json.opt("error")}")
        return json.opt("result")
    }

    private fun post(method: String, body: JSONObject): String {
        val conn = URL(API + method).openConnection() as HttpURLConnection
        try {
            conn.requestMethod = "POST"
            conn.connectTimeout = 10_000
            conn.readTimeout = 20_000
            conn.doOutput = true
            conn.setRequestProperty("Content-Type", "application/json")
            conn.outputStream.use { it.write(body.toString().toByteArray()) }
            return conn.inputStream.bufferedReader().use { it.readText() }
        } finally {
            conn.disconnect()
        }
    }

    private class RemoteSettings(val data: Map<String, String>, val mtime: Long)

    private fun fetchSettings(authKey: String): RemoteSettings? {
        val result = call(
            "datastoreGet",
            JSONObject()
                .put("authKey", authKey)
                .put("collection", "libraryItem")
                .put("ids", JSONArray().put(SETTINGS_ITEM_ID))
                .put("all", false),
        ) as? JSONArray ?: error("datastoreGet: no list")
        val item = (0 until result.length()).mapNotNull { result.optJSONObject(it) }.firstOrNull { it.optString("_id") == SETTINGS_ITEM_ID }
            ?: return null
        val parsed = JSONObject(item.optString("name", "{}"))
        // A newer app's format: leave it alone.
        check(parsed.optInt("version") == 1) { "Unknown settings version" }
        val data = parsed.getJSONObject("data")
        return RemoteSettings(
            data.keys().asSequence().associateWith { data.optString(it) },
            runCatching { Instant.parse(item.optString("_mtime")).toEpochMilli() }.getOrDefault(0),
        )
    }

    /** The same item the web app writes. */
    private fun putSettings(authKey: String, data: Map<String, String>, mtime: Long) {
        val time = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'").withZone(ZoneOffset.UTC).format(Instant.ofEpochMilli(mtime))
        val item = JSONObject()
            .put("_id", SETTINGS_ITEM_ID)
            .put("name", JSONObject().put("version", 1).put("data", JSONObject(data)).toString())
            .put("type", "other")
            .put("poster", JSONObject.NULL)
            .put("posterShape", "poster")
            .put("removed", true)
            .put("temp", false)
            .put("_ctime", time)
            .put("_mtime", time)
            .put(
                "state",
                JSONObject()
                    .put("lastWatched", JSONObject.NULL)
                    .put("timeWatched", 0).put("timeOffset", 0).put("overallTimeWatched", 0)
                    .put("timesWatched", 0).put("flaggedWatched", 0).put("duration", 0)
                    .put("video_id", JSONObject.NULL).put("watched", JSONObject.NULL)
                    .put("noNotif", true),
            )
            .put("behaviorHints", JSONObject())
        call("datastorePut", JSONObject().put("authKey", authKey).put("collection", "libraryItem").put("changes", JSONArray().put(item)))
    }

    private fun fetchBoardCatalogs(authKey: String): List<BoardCatalog> {
        val result = call("addonCollectionGet", JSONObject().put("authKey", authKey).put("update", true)) as? JSONObject
        val addons = result?.optJSONArray("addons") ?: error("addonCollectionGet: no add-ons")
        val catalogs = mutableListOf<BoardCatalog>()
        for (i in 0 until addons.length()) {
            val addon = addons.optJSONObject(i) ?: continue
            val manifest = addon.optJSONObject("manifest") ?: continue
            val transportUrl = addon.optString("transportUrl")
            val resources = manifest.optJSONArray("resources") ?: JSONArray()
            val hasCatalogOrMeta = (0 until resources.length()).any { index ->
                val name = resources.optJSONObject(index)?.optString("name") ?: resources.optString(index)
                name == "catalog" || name == "meta"
            }
            if (!hasCatalogOrMeta) continue
            val manifestCatalogs = manifest.optJSONArray("catalogs") ?: continue
            for (j in 0 until manifestCatalogs.length()) {
                val catalog = manifestCatalogs.optJSONObject(j) ?: continue
                if (!isBoardCatalog(catalog)) continue
                catalogs += BoardCatalog(
                    transportUrl = transportUrl,
                    addonId = manifest.optString("id"),
                    type = catalog.optString("type"),
                    id = catalog.optString("id"),
                    name = catalog.optString("name"),
                )
            }
        }
        return catalogs
    }

    /** Same rule as stremio-core: no required extra, and not a last-videos/calendar catalog. */
    private fun isBoardCatalog(catalog: JSONObject): Boolean {
        val supported = mutableSetOf<String>()
        val required = mutableSetOf<String>()
        catalog.optJSONArray("extra")?.let { extra ->
            for (k in 0 until extra.length()) {
                val entry = extra.optJSONObject(k) ?: continue
                val name = entry.optString("name")
                supported += name
                if (entry.optBoolean("isRequired")) required += name
            }
        }
        catalog.optJSONArray("extraSupported")?.let { for (k in 0 until it.length()) supported += it.optString(k) }
        catalog.optJSONArray("extraRequired")?.let { for (k in 0 until it.length()) required += it.optString(k) }
        return required.isEmpty() && "lastVideosIds" !in supported && "calendarVideosIds" !in supported
    }

    private fun encode() = JSONObject()
        .put("betterStremio", JSONObject(_prefs.value.betterStremio))
        .put("boardCatalogs", JSONArray(_prefs.value.boardCatalogs.map {
            JSONObject().put("transportUrl", it.transportUrl).put("addonId", it.addonId).put("type", it.type).put("id", it.id).put("name", it.name)
        }))
        .put("boardOrder", _prefs.value.boardOrder?.let { order ->
            JSONArray(order.map { JSONObject().put("key", it.key).put("hidden", it.hidden).put("title", it.title ?: JSONObject.NULL) })
        } ?: JSONObject.NULL)
        .put("dirtyKeys", JSONArray(dirtyKeys.toList()))
        .put("dirtyBoard", dirtyBoard)

    private fun decode(json: JSONObject) {
        val settings = json.optJSONObject("betterStremio")
        val order = json.optJSONArray("boardOrder")
        _prefs.value = AccountPrefs(
            betterStremio = settings?.keys()?.asSequence()?.associateWith { settings.optString(it) } ?: emptyMap(),
            boardCatalogs = json.optJSONArray("boardCatalogs").objects().map {
                BoardCatalog(it.optString("transportUrl"), it.optString("addonId"), it.optString("type"), it.optString("id"), it.optString("name"))
            },
            boardOrder = order?.objects()?.map { BoardEntry(it.optString("key"), it.optBoolean("hidden"), if (it.isNull("title")) null else it.optString("title")) },
        )
        json.optJSONArray("dirtyKeys")?.let { keys -> for (i in 0 until keys.length()) dirtyKeys += keys.optString(i) }
        dirtyBoard = json.optBoolean("dirtyBoard")
    }

    private fun JSONArray?.objects() = if (this == null) emptyList() else (0 until length()).mapNotNull { optJSONObject(it) }
}

/**
 * Stremio's `catalogWeights.board`: catalogs numbered from 1 in the order the add-ons list them, sorted as shown;
 * a negative number is hidden, and `[number, title]` renames. Catalogs it leaves out come last.
 */
internal object BoardOrder {
    private fun number(weight: Any?) = when (weight) {
        is Number -> weight.toInt()
        is JSONArray -> weight.optInt(0)
        else -> 0
    }

    fun read(board: JSONArray, catalogs: List<BoardCatalog>): List<BoardEntry> {
        val left = catalogs.indices.toMutableSet()
        val listed = (0 until board.length()).mapNotNull { index ->
            val weight = board.opt(index)
            val number = number(weight)
            val catalog = abs(number) - 1
            if (!left.remove(catalog)) return@mapNotNull null
            BoardEntry(catalogs[catalog].contentKey, number < 0, (weight as? JSONArray)?.optString(1)?.takeIf { it.isNotEmpty() })
        }
        return listed + left.map { BoardEntry(catalogs[it].contentKey, false, null) }
    }

    fun write(order: List<BoardEntry>, catalogs: List<BoardCatalog>): JSONArray {
        val left = catalogs.indices.toMutableList()
        val result = JSONArray()
        order.forEach { entry ->
            val catalog = left.firstOrNull { catalogs[it].contentKey == entry.key } ?: return@forEach
            left.remove(catalog)
            val number = if (entry.hidden) -(catalog + 1) else catalog + 1
            result.put(if (entry.title == null) number else JSONArray().put(number).put(entry.title))
        }
        left.forEach { result.put(it + 1) }
        return result
    }

    /** Whether every number in [board] is one of [catalogs]. */
    fun matches(board: JSONArray, catalogs: List<BoardCatalog>) = (0 until board.length()).all { abs(number(board.opt(it))) in 1..catalogs.size }
}
