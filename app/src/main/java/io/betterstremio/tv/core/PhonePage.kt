package io.betterstremio.tv.core

import android.util.Log
import java.io.BufferedInputStream
import java.net.Inet4Address
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.net.URLDecoder
import java.net.URLEncoder
import java.security.SecureRandom
import kotlin.concurrent.thread

/**
 * A small web page for a phone on the same network, to paste an add-on's link instead of typing it with the
 * remote. It only runs while its QR code is on screen, and only answers under a random path from that code.
 */
class PhonePage(private val addons: () -> List<Item>, private val install: (String) -> Result<String>, private val uninstall: (String) -> String?) {
    /** [configure] is the add-on's own page, if it has one. */
    data class Item(val name: String, val url: String, val configure: String?, val removable: Boolean)

    private val secret = ByteArray(12).also { SecureRandom().nextBytes(it) }.joinToString("") { "%02x".format(it) }
    private val socket = ServerSocket(0)

    /** The page's address, or null without a network. */
    val address: String? = localAddress()?.let { "http://$it:${socket.localPort}/$secret" }

    init {
        thread(name = "phone-page", isDaemon = true) {
            while (!socket.isClosed) {
                val client = runCatching { socket.accept() }.getOrNull() ?: continue
                // A thread each: browsers open connections ahead that stay silent.
                thread(isDaemon = true) { runCatching { client.use(::answer) }.onFailure { Log.d("PhonePage", "Request failed", it) } }
            }
        }
    }

    fun close() = socket.close()

    private fun answer(client: Socket) {
        client.soTimeout = 10_000
        val input = BufferedInputStream(client.getInputStream())
        val request = readLine(input).split(' ')
        if (request.size < 2) return
        var length = 0
        while (true) {
            val header = readLine(input)
            if (header.isEmpty()) break
            if (header.startsWith("Content-Length:", ignoreCase = true)) length = header.substringAfter(':').trim().toIntOrNull() ?: 0
        }
        if (length !in 0..MAX_BODY) return
        val body = ByteArray(length)
        var read = 0
        while (read < length) read += input.read(body, read, length - read).also { if (it < 0) return }
        val (status, location, page) = respond(request[0], request[1], String(body))
        val bytes = page.toByteArray()
        client.getOutputStream().run {
            write(
                ("HTTP/1.1 $status\r\nContent-Type: text/html; charset=utf-8\r\nContent-Length: ${bytes.size}\r\n" +
                    (if (location != null) "Location: $location\r\n" else "") +
                    "Cache-Control: no-store\r\nReferrer-Policy: no-referrer\r\nConnection: close\r\n\r\n").toByteArray(),
            )
            write(bytes)
            flush()
        }
    }

    private fun readLine(input: BufferedInputStream): String {
        val line = StringBuilder()
        while (true) {
            val c = input.read()
            if (c < 0 || c == '\n'.code) break
            if (line.length > 8192) error("Line too long")
            if (c != '\r'.code) line.append(c.toChar())
        }
        return line.toString()
    }

    /** Status, where to go next, page. */
    internal fun respond(method: String, target: String, body: String): Triple<String, String?, String> {
        val path = target.substringBefore('?')
        if (path != "/$secret" && !path.startsWith("/$secret/")) return Triple("404 Not Found", null, "Not found")
        if (method != "POST") return Triple("200 OK", null, page(form(target.substringAfter('?', ""))["message"]))
        val url = form(body)["url"].orEmpty()
        val message = when (path.substringAfterLast('/')) {
            "install" -> install(url).fold({ "$it is installed." }, { it.message ?: "It couldn't be installed." })
            "uninstall" -> uninstall(url)?.let { "$it is uninstalled." } ?: "It isn't installed."
            else -> return Triple("404 Not Found", null, "Not found")
        }
        return Triple("303 See Other", "/$secret?message=${URLEncoder.encode(message, "UTF-8")}", "")
    }

    private fun form(text: String): Map<String, String> = text.split('&').filter { '=' in it }.associate {
        it.substringBefore('=') to runCatching { URLDecoder.decode(it.substringAfter('='), "UTF-8") }.getOrDefault("")
    }

    private fun page(message: String?) = buildString {
        append(
            """<!doctype html><html lang="en"><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1"><title>Lumière add-ons</title>
<style>*{box-sizing:border-box}body{font:16px system-ui,sans-serif;background:#0f0d18;color:#eee;margin:0 auto;padding:20px;max-width:560px}
h1{font-size:22px}h2{font-size:17px;margin-top:28px}p{color:#aaa}input{width:100%;padding:13px;border-radius:10px;border:1px solid #444;background:#1b1826;color:#eee;font-size:16px}
button,a.b{display:inline-block;padding:10px 14px;border:0;border-radius:10px;background:#2c2740;color:#eee;font-size:15px;text-decoration:none}
form.add button{width:100%;margin-top:10px;padding:13px;background:#7b5bf5}.m{background:#2c2740;padding:12px;border-radius:10px;color:#eee}
li{display:flex;gap:8px;align-items:center;padding:10px 0;border-bottom:1px solid #2a2638}ul{padding:0}li span{flex:1;overflow-wrap:anywhere}li form{margin:0}</style>
<h1>Lumière add-ons</h1>""",
        )
        if (!message.isNullOrBlank()) append("""<p class="m">${escape(message)}</p>""")
        append("""<form class="add" method="post" action="/$secret/install"><input name="url" required autocomplete="off" autocapitalize="off" spellcheck="false" placeholder="Paste an add-on link"><button>Install on the TV</button></form>
<p>On an add-on's page, copy the link of its Install button (it ends in manifest.json).</p><h2>Installed</h2><ul>""")
        addons().forEach { addon ->
            append("<li><span>${escape(addon.name)}</span>")
            if (addon.configure != null) append("""<a class="b" target="_blank" rel="noreferrer" href="${escape(addon.configure)}">Configure</a>""")
            if (addon.removable) {
                append("""<form method="post" action="/$secret/uninstall" onsubmit="return confirm('Uninstall it on every device?')"><input type="hidden" name="url" value="${escape(addon.url)}"><button>Uninstall</button></form>""")
            }
            append("</li>")
        }
        append("</ul></html>")
    }

    private fun escape(text: String) = text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;").replace("'", "&#39;")

    private companion object {
        const val MAX_BODY = 16_384

        fun localAddress(): String? = runCatching {
            NetworkInterface.getNetworkInterfaces().toList().filter { it.isUp && !it.isLoopback }
                // Cable or Wi-Fi before VPNs and the like.
                .sortedBy { network -> listOf("eth", "wlan").indexOfFirst { network.name.startsWith(it) }.let { if (it < 0) 9 else it } }
                .flatMap { it.inetAddresses.toList() }.filterIsInstance<Inet4Address>().firstOrNull { it.isSiteLocalAddress }?.hostAddress
        }.getOrNull()
    }
}
