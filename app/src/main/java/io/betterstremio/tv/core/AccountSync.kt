package io.betterstremio.tv.core

import android.content.Context
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/** A catalog shown on Home, as the account's add-on collection lists it. */
data class BoardCatalog(val transportUrl: String, val addonId: String, val type: String, val id: String, val name: String) {
    /** Key of this catalog in Stremio's synced content settings. */
    val contentKey get() = "Board|$transportUrl|$type|$id"
    val fallbackKey get() = "catalog:$addonId:$type:$id"
}

/** Stremio's synced Home order: one weight per Board catalog; negative is hidden. */
data class CatalogWeight(val id: Int, val title: String?)

data class AccountPrefs(
    /** BetterStremio's synced settings (`betterstremio.*` keys), as stored by the web app. */
    val betterStremio: Map<String, String> = emptyMap(),
    /** Board catalogs in the order Stremio numbers them for weights. */
    val boardCatalogs: List<BoardCatalog> = emptyList(),
    /** Synced catalog order, visibility and titles; null when the account has none. */
    val boardWeights: List<CatalogWeight>? = null,
)

/**
 * Reads what the web app syncs to the account and stremio-core-kotlin does not know about:
 * BetterStremio's own settings (a hidden library item) and Stremio's synced catalog order
 * (`premiumPrefs.catalogWeights`). Cached on the device for a fast start.
 */
object AccountSync {
    private const val TAG = "AccountSync"
    private const val API = "https://api.strem.io/api/"
    private const val SETTINGS_ITEM_ID = "betterstremio:settings"

    private val _prefs = MutableStateFlow(AccountPrefs())
    val prefs: StateFlow<AccountPrefs> = _prefs

    private var cacheFile: File? = null

    fun loadCache(context: Context) {
        val file = File(context.filesDir, "account-prefs.json").also { cacheFile = it }
        if (!file.exists()) return
        runCatching { _prefs.value = decode(JSONObject(file.readText())) }
            .onFailure { Log.w(TAG, "Ignoring cached prefs", it) }
    }

    fun clear() {
        _prefs.value = AccountPrefs()
        cacheFile?.delete()
    }

    suspend fun refresh(authKey: String) = withContext(Dispatchers.IO) {
        val settings = runCatching { fetchBetterStremioSettings(authKey) }
            .onFailure { Log.w(TAG, "BetterStremio settings not loaded", it) }
            .getOrNull()
        val catalogs = runCatching { fetchBoardCatalogs(authKey) }
            .onFailure { Log.w(TAG, "Add-on collection not loaded", it) }
            .getOrNull()
        val weights = runCatching { fetchBoardWeights(authKey) }
            .onFailure { Log.w(TAG, "Catalog weights not loaded", it) }
        val current = _prefs.value
        val next = AccountPrefs(
            betterStremio = settings ?: current.betterStremio,
            boardCatalogs = catalogs ?: current.boardCatalogs,
            boardWeights = if (weights.isSuccess) weights.getOrNull() else current.boardWeights,
        )
        _prefs.value = next
        runCatching { cacheFile?.writeText(encode(next).toString()) }
    }

    private fun call(method: String, body: JSONObject): Any? {
        val conn = URL(API + method).openConnection() as HttpURLConnection
        try {
            conn.requestMethod = "POST"
            conn.connectTimeout = 10_000
            conn.readTimeout = 20_000
            conn.doOutput = true
            conn.setRequestProperty("Content-Type", "application/json")
            conn.outputStream.use { it.write(body.toString().toByteArray()) }
            val text = conn.inputStream.bufferedReader().use { it.readText() }
            val json = JSONObject(text)
            if (json.has("error")) throw IllegalStateException("$method: ${json.opt("error")}")
            return json.opt("result")
        } finally {
            conn.disconnect()
        }
    }

    private fun fetchBetterStremioSettings(authKey: String): Map<String, String>? {
        val result = call(
            "datastoreGet",
            JSONObject()
                .put("authKey", authKey)
                .put("collection", "libraryItem")
                .put("ids", JSONArray().put(SETTINGS_ITEM_ID))
                .put("all", false),
        ) as? JSONArray ?: return null
        for (i in 0 until result.length()) {
            val item = result.optJSONObject(i) ?: continue
            if (item.optString("_id") != SETTINGS_ITEM_ID) continue
            val parsed = JSONObject(item.optString("name", "{}"))
            if (parsed.optInt("version") != 1) return null
            val data = parsed.optJSONObject("data") ?: return null
            return data.keys().asSequence().associateWith { data.optString(it) }
        }
        return emptyMap()
    }

    private fun fetchBoardCatalogs(authKey: String): List<BoardCatalog>? {
        val result = call("addonCollectionGet", JSONObject().put("authKey", authKey).put("update", true)) as? JSONObject
            ?: return null
        val addons = result.optJSONArray("addons") ?: return null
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

    private fun fetchBoardWeights(authKey: String): List<CatalogWeight>? {
        val result = call("getUser", JSONObject().put("authKey", authKey)) as? JSONObject ?: return null
        val board = result.optJSONObject("premiumPrefs")?.optJSONObject("catalogWeights")?.optJSONArray("board")
            ?: return null
        if (board.length() == 0) return null
        return (0 until board.length()).mapNotNull { index ->
            when (val weight = board.opt(index)) {
                is Number -> CatalogWeight(weight.toInt(), null)
                is JSONArray -> CatalogWeight(weight.optInt(0), weight.optString(1).takeIf { it.isNotEmpty() })
                else -> null
            }
        }
    }

    private fun encode(prefs: AccountPrefs) = JSONObject()
        .put("betterStremio", JSONObject(prefs.betterStremio))
        .put("boardCatalogs", JSONArray(prefs.boardCatalogs.map {
            JSONObject().put("transportUrl", it.transportUrl).put("addonId", it.addonId).put("type", it.type).put("id", it.id).put("name", it.name)
        }))
        .put("boardWeights", prefs.boardWeights?.let { weights ->
            JSONArray(weights.map { w -> JSONArray().put(w.id).put(w.title ?: "") })
        } ?: JSONObject.NULL)

    private fun decode(json: JSONObject): AccountPrefs {
        val settings = json.optJSONObject("betterStremio")
        val catalogs = json.optJSONArray("boardCatalogs") ?: JSONArray()
        val weights = json.optJSONArray("boardWeights")
        return AccountPrefs(
            betterStremio = settings?.keys()?.asSequence()?.associateWith { settings.optString(it) } ?: emptyMap(),
            boardCatalogs = (0 until catalogs.length()).mapNotNull { i ->
                catalogs.optJSONObject(i)?.let {
                    BoardCatalog(it.optString("transportUrl"), it.optString("addonId"), it.optString("type"), it.optString("id"), it.optString("name"))
                }
            },
            boardWeights = weights?.let { array ->
                (0 until array.length()).mapNotNull { i ->
                    array.optJSONArray(i)?.let { CatalogWeight(it.optInt(0), it.optString(1).takeIf { t -> t.isNotEmpty() }) }
                }
            },
        )
    }
}
