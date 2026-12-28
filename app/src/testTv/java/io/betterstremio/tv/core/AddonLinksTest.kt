package io.betterstremio.tv.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.URLEncoder

class AddonLinksTest {
    @Test
    fun `links that lead to a manifest`() {
        assertEquals("https://a.app/7/manifest.json", manifestUrl(" stremio://a.app/7/manifest.json\n"))
        assertEquals("https://a.app/manifest.json", manifestUrl("a.app/"))
        assertEquals("https://a.app/x=1|y/manifest.json", manifestUrl("https://a.app/x=1|y/configure"))
        assertEquals("http://192.168.0.5:7000/manifest.json?k=1", manifestUrl("http://192.168.0.5:7000/manifest.json?k=1"))
    }

    @Test
    fun `not links`() {
        assertNull(manifestUrl(""))
        assertNull(manifestUrl("two words"))
        assertNull(manifestUrl("ftp://a.app/manifest.json"))
    }

    @Test
    fun `configuration page`() = assertEquals("https://a.app/7/configure", configureUrl("https://a.app/7/manifest.json"))

    @Test
    fun `phone page`() {
        val installed = mutableListOf<String>()
        val page = PhonePage(
            addons = { listOf(PhonePage.Item("<b>MAL</b>", "https://a.app/manifest.json", "https://a.app/configure", true), PhonePage.Item("Cinemeta", "https://c/manifest.json", null, false)) },
            install = { installed += it; Result.success("New") },
            uninstall = { url -> "MAL".takeIf { url == "https://a.app/manifest.json" } },
        )
        try {
            // Without the secret from the QR code there is nothing.
            assertEquals("404 Not Found", page.respond("GET", "/", "").first)
            assertEquals("404 Not Found", page.respond("POST", "/install", "url=x").first)
            val field = PhonePage::class.java.getDeclaredField("secret").apply { isAccessible = true }
            val secret = field.get(page) as String
            val html = page.respond("GET", "/$secret", "").third
            assertTrue("&lt;b&gt;MAL" in html && "<b>MAL" !in html)
            assertEquals(1, Regex("/uninstall\"").findAll(html).count())
            val link = "https://n.app/a?b=c&d/manifest.json"
            val done = page.respond("POST", "/$secret/install", "url=" + URLEncoder.encode(link, "UTF-8"))
            assertEquals("303 See Other", done.first)
            assertEquals(listOf(link), installed)
            assertTrue("New is installed." in page.respond("GET", done.second!!, "").third)
            assertTrue("MAL" in page.respond("POST", "/$secret/uninstall", "url=" + URLEncoder.encode("https://a.app/manifest.json", "UTF-8")).second!!)
            assertFalse(page.respond("GET", "/${secret}x", "").first.startsWith("200"))
        } finally {
            page.close()
        }
    }
}
