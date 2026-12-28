package io.betterstremio.tv.core

import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File

/** Two-way sync against a stand-in for Stremio's API. */
class AccountSyncTest {
    private val writes = mutableListOf<String>()
    private var failWrites = false

    // The account
    private var addons = JSONArray(File("src/testTv/resources/addons.json").readText())
    private var user = user(feature = true, board = """[3,[-1,"Mine"],2]""")
    private var item: JSONObject? = settingsItem("""{"version":1,"order":["builtin:downloads","builtin:continue-watching"],"builtins":{"continue-watching":{"hidden":true}},"catalogs":{},"layouts":{"other":{"view":"grid","future":7}},"spotlightSource":"continue-watching","calendarRows":[],"newField":{"a":1}}""")

    private val m1 = "Board|https://aa.test/manifest.json|movie|m1"
    private val opt = "Board|https://aa.test/manifest.json|movie|genreopt"
    private val s1 = "Board|https://aa.test/manifest.json|series|s1"
    private val y = "Board|https://metaonly.test/manifest.json|movie|y"
    private val b1 = "Board|https://bb.test/manifest.json|movie|b1"

    private fun user(feature: Boolean, board: String?, expires: String? = "0001-01-01T00:00:00Z") = JSONObject()
        .put("_id", "u1")
        .put("premium_expire", expires ?: JSONObject.NULL)
        .put("features", JSONObject().put("catalogWeights", feature).put("downloads", false).put("profiles", 3).put("streamPresets", true))
        .put("premiumPrefs", if (board == null) JSONObject() else JSONObject().put("catalogWeights", JSONObject().put("board", JSONArray(board)).put("search", JSONArray("""[[1,"Look"]]""")).put("streams", JSONArray("[1]"))))

    private fun settingsItem(layout: String, mtime: String = "2026-12-01T00:00:00.000Z") = JSONObject()
        .put("_id", "betterstremio:settings").put("_mtime", mtime)
        .put("name", JSONObject().put("version", 1).put("data", JSONObject().put("betterstremio.homeLayout", layout).put("betterstremio.librarySort", "name")).toString())

    @Before fun start() {
        AccountSync.send = { method, sentBody ->
            val body = JSONObject(sentBody.toString())
            val result: Any = when (method) {
                "getUser" -> user
                "addonCollectionGet" -> JSONObject().put("addons", addons)
                "datastoreGet" -> JSONArray().apply { item?.let { put(it) } }
                "datastorePut" -> { writes += method; if (!failWrites) item = body.getJSONArray("changes").getJSONObject(0); JSONObject().put("success", true) }
                "premiumPrefs/saveCatalogWeights" -> { writes += method; if (!failWrites) user.put("premiumPrefs", JSONObject().put("catalogWeights", body.getJSONObject("catalogWeights"))); JSONObject().put("success", true) }
                else -> error(method)
            }
            val answer = if (failWrites && method in writes) JSONObject().put("error", JSONObject().put("message", "no")) else JSONObject().put("result", result)
            answer.toString()
        }
        AccountSync.clear()
    }

    @After fun stop() { AccountSync.clear() }

    private fun sync() = runBlocking { AccountSync.refresh("KEY") }
    private fun board() = user.getJSONObject("premiumPrefs").getJSONObject("catalogWeights")
    private fun data() = JSONObject(item!!.getString("name")).getJSONObject("data")
    private fun layout() = JSONObject(data().getString("betterstremio.homeLayout"))
    private fun order() = AccountSync.prefs.value.boardOrder!!.map { it.key }

    @Test fun readsTheAccountWithoutWriting() {
        sync()
        assertEquals(listOf(s1, m1, opt, y, b1), order())
        assertEquals(BoardEntry(m1, true, "Mine"), AccountSync.prefs.value.boardOrder!![1])
        assertEquals("name", AccountSync.prefs.value.betterStremio["betterstremio.librarySort"])
        assertEquals(emptyList<String>(), writes)
    }

    @Test fun savesEditsAndKeepsEverythingElse() {
        sync()
        HomeEdits.move(listOf(b1, s1, m1, opt, y), b1)
        HomeEdits.setHidden(m1, false)
        HomeEdits.setTitle(s1, " Shows ")
        HomeEdits.setTitle(m1, null)
        HomeEdits.setLayout(b1, RowLayout(RowView.GRID, RowSize.LARGE, RowShape.LANDSCAPE, 3))
        HomeEdits.setInCalendar(s1, true)
        sync()
        assertEquals("""[5,[3,"Shows"],1,2,4]""", board().getJSONArray("board").toString())
        assertEquals("""[[1,"Look"]]""", board().getJSONArray("search").toString())
        assertEquals("[1]", board().getJSONArray("streams").toString())
        val layout = layout()
        assertEquals("""{"a":1}""", layout.getJSONObject("newField").toString())
        assertEquals(7, layout.getJSONObject("layouts").getJSONObject("other").getInt("future"))
        val card = layout.getJSONObject("layouts").getJSONObject(b1)
        assertEquals(listOf<Any>("grid", "large", "landscape", 3), listOf("view", "size", "shape", "lines").map { card.get(it) })
        assertEquals("continue-watching", layout.getString("spotlightSource"))
        assertEquals(JSONArray(listOf(s1)).toString(), layout.getJSONArray("calendarRows").toString())
        assertEquals("name", data().getString("betterstremio.librarySort"))
        assertEquals("other", item!!.getString("type"))
        assertTrue(item!!.getBoolean("removed"))
        assertTrue(item!!.getString("_mtime") > "2026-12-01")
        writes.clear()
        sync()
        assertEquals("nothing left to send", emptyList<String>(), writes)
        // For the check with the web app's core.
        File("build/synced-user.json").writeText(user.toString())
    }

    @Test fun keepsChangesFromElsewhere() {
        sync()
        AccountSync.editSetting("betterstremio.librarySort") { "added" }
        HomeEdits.setTitle(b1, "Films")
        // Meanwhile on the computer: another layout, and an add-on installed before the others.
        item = settingsItem("""{"version":1,"order":["x"]}""", "2090-01-01T00:00:00.000Z")
        addons = JSONArray().apply {
            put(JSONObject("""{"transportUrl":"https://new.test/manifest.json","manifest":{"id":"new","resources":["catalog"],"catalogs":[{"type":"movie","id":"n","name":"N"}]}}"""))
            for (i in 0 until addons.length()) put(addons.get(i))
        }
        user = user(true, """[4,[-2,"Mine"],3,5,6,1]""")
        sync()
        assertEquals("added", data().getString("betterstremio.librarySort"))
        assertEquals("""["x"]""", layout().getJSONArray("order").toString())
        assertTrue("newer than the copy it replaces", item!!.getString("_mtime") > "2090-01-01T00:00:00.000Z")
        // Numbers follow the new add-on list.
        assertEquals("""[4,[-2,"Mine"],3,5,[6,"Films"],1]""", board().getJSONArray("board").toString())
    }

    @Test fun takesNewerCopies() {
        sync()
        item = settingsItem("""{"version":1,"order":["y"]}""", "2026-12-02T00:00:00.000Z")
        user = user(true, """[1,2,3,4,5]""")
        sync()
        assertEquals(listOf(m1, opt, s1, y, b1), order())
        assertTrue(AccountSync.prefs.value.betterStremio.getValue("betterstremio.homeLayout").contains("\"y\""))
        assertEquals(emptyList<String>(), writes)
    }

    @Test fun retriesAfterAFailure() {
        sync()
        failWrites = true
        HomeEdits.setHidden(b1, true)
        AccountSync.editSetting("betterstremio.calendarTab") { "week" }
        sync()
        assertTrue(AccountSync.saveFailed.value)
        assertTrue("still shown here", AccountSync.prefs.value.boardOrder!!.last().hidden)
        assertEquals("week", AccountSync.prefs.value.betterStremio["betterstremio.calendarTab"])
        failWrites = false
        sync()
        assertFalse(AccountSync.saveFailed.value)
        assertEquals("""[3,[-1,"Mine"],2,4,-5]""", board().getJSONArray("board").toString())
        assertEquals("week", data().getString("betterstremio.calendarTab"))
    }

    @Test fun withoutTheFeatureTheLayoutHoldsEverything() {
        user = user(feature = false, board = "[3,1]")
        sync()
        assertNull(AccountSync.prefs.value.boardOrder)
        val key = "catalog:org.bb:movie:b1"
        HomeEdits.setHidden(key, true)
        HomeEdits.setTitle(key, "B")
        HomeEdits.move(listOf(key, "catalog:org.aa:movie:m1"), key)
        sync()
        assertEquals("B", layout().getJSONObject("catalogs").getJSONObject(key).getString("title"))
        assertTrue(layout().getJSONObject("catalogs").getJSONObject(key).getBoolean("hidden"))
        assertEquals(key, layout().getJSONArray("order").getString(2))
        assertFalse("premiumPrefs/saveCatalogWeights" in writes)
    }

    @Test fun aRunningSubscriptionAlsoCounts() {
        user = user(feature = false, board = "[3,1]", expires = "2099-01-01T00:00:00Z")
        sync()
        assertEquals(listOf(s1, m1, opt, y, b1), order())
    }

    @Test fun leavesAnOrderItCannotReadAlone() {
        sync()
        user = user(true, "[1,2,99]")
        HomeEdits.setHidden(b1, true)
        sync()
        assertTrue(AccountSync.saveFailed.value)
        assertEquals("[1,2,99]", board().getJSONArray("board").toString())
    }

    @Test fun leavesANewerSettingsFormatAlone() {
        item!!.put("name", """{"version":2,"data":{}}""")
        AccountSync.editSetting("betterstremio.librarySort") { "added" }
        sync()
        assertTrue(AccountSync.saveFailed.value)
        assertEquals("""{"version":2,"data":{}}""", item!!.getString("name"))
    }

    @Test fun rowsFollowTheLayout() {
        sync()
        val core = AccountSync.prefs.value.boardCatalogs.mapIndexed { i, c -> CoreBoardCatalog(i, c.transportUrl, c.addonId, c.type, c.id, c.name) }
        val layout = HomeLayoutState.parse(AccountSync.prefs.value.betterStremio[HomeLayoutState.STORAGE_KEY])
        val rows = HomeRows.all(layout, AccountSync.prefs.value, core, true, "Continue Watching")
        assertEquals(listOf(HomeLayoutState.CONTINUE_WATCHING_KEY, s1, m1, opt, y, b1), rows.map { it.key })
        assertEquals(listOf(true, false, true, false, false, false), rows.map { it.hidden })
        // Continue Watching between two add-on rows stays there.
        val moved = listOf(s1, m1, HomeLayoutState.CONTINUE_WATCHING_KEY, opt, y, b1)
        HomeEdits.move(moved, HomeLayoutState.CONTINUE_WATCHING_KEY)
        val after = HomeLayoutState.parse(AccountSync.prefs.value.betterStremio[HomeLayoutState.STORAGE_KEY])
        assertEquals(moved, HomeRows.all(after, AccountSync.prefs.value, core, true, "Continue Watching").map { it.key })
    }

    /** stremio-core can't keep the settings of catalogs with "|" in their address, so the layout has them. */
    @Test fun rowsTheCoreLosesLiveInTheLayout() {
        val tio = "Board|https://tio.test/sort=size|torbox=K/manifest.json|other|tb"
        addons = JSONArray("""[
            {"transportUrl":"https://aa.test/manifest.json","manifest":{"id":"aa","resources":["catalog"],"catalogs":[{"type":"movie","id":"m1","name":"M"},{"type":"series","id":"s1","name":"S"}]}},
            {"transportUrl":"https://tio.test/sort=size|torbox=K/manifest.json","manifest":{"id":"tio","resources":["catalog"],"catalogs":[{"type":"other","id":"tb","name":"TorBox"}]}}]""")
        user = user(true, "[1,2,-3]")
        sync()
        val core = AccountSync.prefs.value.boardCatalogs.mapIndexed { i, c -> CoreBoardCatalog(i, c.transportUrl, c.addonId, c.type, c.id, c.name) }
        fun rows() = HomeRows.all(HomeLayoutState.parse(AccountSync.prefs.value.betterStremio[HomeLayoutState.STORAGE_KEY]), AccountSync.prefs.value, core, false, "").filter { it.boardIndex != null }
        fun row() = rows().first { it.key == tio }
        assertTrue("hidden in the account", row().hidden)
        HomeEdits.setHidden(tio, false)
        assertFalse(row().hidden)
        HomeEdits.setHidden(tio, true)
        HomeEdits.setTitle(tio, "Mine")
        HomeEdits.move(listOf(tio, m1, s1), tio)
        sync()
        assertTrue(row().hidden)
        assertEquals("Mine", row().title)
        assertEquals(tio, rows().first().key)
        assertTrue(layout().getJSONObject("catalogs").getJSONObject(tio).getBoolean("hidden"))
        assertEquals("the web could not show it again otherwise", """[[3,"Mine"],1,2]""", board().getJSONArray("board").toString())
        // Moved on the web, which leaves the account's order as it was.
        item = settingsItem("""{"version":1,"order":["$m1","$tio","$s1"],"catalogs":{"$tio":{"hidden":false}}}""", "2090-01-01T00:00:00.000Z")
        sync()
        assertEquals(listOf(m1, tio, s1), rows().map { it.key })
        assertFalse(row().hidden)
    }
}
