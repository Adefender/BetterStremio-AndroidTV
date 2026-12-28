package io.betterstremio.tv

import android.os.Handler
import android.os.Looper
import android.util.Log
import android.webkit.JavascriptInterface
import android.webkit.WebView
import org.json.JSONArray
import org.json.JSONObject

/**
 * Implements the shell IPC that stremio-web's useShell() expects from stremio-shell-ng
 * (Qt WebChannel-style messages over window.chrome.webview). The page side lives in
 * nodejs-project/android-shell.js.
 *
 * Message types: 1 = SIGNAL (shell -> page), 3 = INIT, 6 = INVOKE_METHOD (page -> shell).
 */
class ShellBridge(
    private val webView: WebView,
    private val handlerDelegate: Delegate,
) {
    interface Delegate {
        fun onShellMethod(method: String, args: JSONArray): Boolean
    }

    private val main = Handler(Looper.getMainLooper())

    @JavascriptInterface
    fun postMessage(message: String) {
        // Called on a WebView binder thread; everything else runs on main.
        main.post { handle(message) }
    }

    private fun handle(message: String) {
        val event = try {
            JSONObject(message)
        } catch (e: Exception) {
            Log.w(TAG, "Bad shell message: $message")
            return
        }
        when (event.optInt("type")) {
            TYPE_INIT -> sendInit()
            TYPE_INVOKE_METHOD -> {
                val args = event.optJSONArray("args") ?: return
                val method = args.optString(0)
                if (!handlerDelegate.onShellMethod(method, args)) {
                    Log.d(TAG, "Unhandled shell method $method")
                }
            }
        }
    }

    private fun sendInit() {
        val properties = JSONArray()
        fun property(name: String, value: String) {
            // useShell() reads [_, name, _, value].
            properties.put(JSONArray().put(0).put(name).put(0).put(value))
        }
        property("shellVersion", "${BuildConfig.VERSION_NAME}-${BuildConfig.FLAVOR}")
        property("streamingServerUrl", STREAMING_SERVER_URL)
        property("gpuVideoProcessing", "false")
        property("nativeAssSubtitles", "false")
        property("cacheDirectoryPicker", "false")
        property("nativeInterfaceScale", "false")
        property("audioPassthrough", "false")
        property("pictureInPicture", "false")
        // Settings > Help then has a button that sends check-for-updates.
        property("appUpdates", "true")
        // The page then lists the library's shows with followed-shows, and has a switch that sends episode-alerts.
        property("episodeAlerts", (BuildConfig.FLAVOR == "phone").toString())
        send(
            JSONObject()
                .put("id", 0)
                .put("type", TYPE_INIT)
                .put("data", JSONObject().put("transport", JSONObject().put("properties", properties)))
        )
    }

    /** Emits a shell signal: useShell() forwards it as events.emit(name, data). */
    fun signal(name: String, data: Any?) {
        send(
            JSONObject()
                .put("id", 0)
                .put("type", TYPE_SIGNAL)
                .put("args", JSONArray().put(name).put(data ?: JSONObject.NULL))
        )
    }

    private fun send(message: JSONObject) {
        val js = "window.__androidShellDispatch && window.__androidShellDispatch(" +
            JSONObject.quote(message.toString()) + ")"
        if (Looper.myLooper() == Looper.getMainLooper()) {
            webView.evaluateJavascript(js, null)
        } else {
            main.post { webView.evaluateJavascript(js, null) }
        }
    }

    companion object {
        private const val TAG = "ShellBridge"
        const val TYPE_SIGNAL = 1
        const val TYPE_INIT = 3
        const val TYPE_INVOKE_METHOD = 6
        const val STREAMING_SERVER_URL = "http://127.0.0.1:11470/"
    }
}
