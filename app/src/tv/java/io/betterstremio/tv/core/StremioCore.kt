package io.betterstremio.tv.core

import android.content.Context
import android.util.Log
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import com.stremio.core.Core
import com.stremio.core.Field
import com.stremio.core.Storage
import com.stremio.core.models.Ctx
import com.stremio.core.runtime.msg.Action
import com.stremio.core.runtime.msg.Event
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext
import pbandk.Message
import pbandk.decodeFromByteArray
import java.io.File
import java.net.URLEncoder
import java.util.concurrent.ConcurrentHashMap

/**
 * Stremio's own core (Rust, through stremio-core-kotlin): account, add-ons, library,
 * catalogs, streams and player state. The UI reads a model's state when the core says
 * it changed, and sends actions.
 */
object StremioCore {
    private const val TAG = "StremioCore"

    private val versions = ConcurrentHashMap<Field, MutableStateFlow<Int>>()
    private val _events = MutableSharedFlow<Event>(extraBufferCapacity = 64)
    val events: SharedFlow<Event> = _events

    private val _libraryStamp = MutableStateFlow(0)

    /** Changes whenever the core writes the library to storage. */
    val libraryStamp: StateFlow<Int> = _libraryStamp

    private val _ready = MutableStateFlow(false)
    val ready: StateFlow<Boolean> = _ready

    @Volatile
    private var started = false

    /** Loads the core and its stored state. Blocks while reading storage: call off the main thread. */
    @Synchronized
    fun initialize(context: Context) {
        if (started) return
        started = true
        val error = Core.initialize(FileStorage(File(context.filesDir, "core-storage")))
        if (error != null) Log.e(TAG, "Core initialized with an error: $error")
        Core.addEventListener { event ->
            event.newState?.fields?.forEach { field -> bump(field) }
            event.coreEvent?.let { coreEvent ->
                if (coreEvent.libraryItemsPushedToStorage != null) _libraryStamp.value = _libraryStamp.value + 1
                _events.tryEmit(coreEvent)
            }
        }
        _ready.value = true
        _libraryStamp.value = _libraryStamp.value + 1
    }

    private fun bump(field: Field) {
        val flow = versions.getOrPut(field) { MutableStateFlow(0) }
        flow.value = flow.value + 1
    }

    fun version(field: Field): StateFlow<Int> = versions.getOrPut(field) { MutableStateFlow(0) }

    fun dispatch(action: Action, field: Field? = null) {
        if (!started) return
        Core.dispatch(action, field)
    }

    /** The model's current state, decoded with its protobuf companion, e.g. `get(Field.CTX, Ctx)`. */
    fun <T : Message> get(field: Field, companion: Message.Companion<T>): T =
        companion.decodeFromByteArray(Core.getStateNative(field))

    fun ctx(): Ctx = get(Field.CTX, Ctx)

    /** The account's auth key, or null when nobody is logged in. */
    fun authKey(): String? = ctx().profile.auth?.key?.takeIf { it.isNotEmpty() }
}

/** State of one core model, read again whenever the core reports a change. */
@Composable
fun <T : Message> rememberCoreState(field: Field, keep: Boolean = false, read: (Field) -> T): State<T?> {
    val version by StremioCore.version(field).collectAsState()
    val ready by StremioCore.ready.collectAsState()
    @Suppress("UNCHECKED_CAST")
    return produceState(initialValue = if (keep) lastStates[field] as T? else null, version, ready) {
        if (!ready) return@produceState
        value = withContext(Dispatchers.Default) { read(field) }
        if (keep) lastStates[field] = value as Any
    }
}

/** The last value of the states read with keep, so a page is complete at once when Back returns to it. */
private val lastStates = java.util.concurrent.ConcurrentHashMap<Field, Any>()

/** The core's key-value storage, as one file per key. */
private class FileStorage(private val dir: File) : Storage {
    init {
        dir.mkdirs()
    }

    private fun fileFor(key: String) = File(dir, URLEncoder.encode(key, "UTF-8"))

    override fun get(key: String): Storage.Result<String?> = try {
        val file = fileFor(key)
        Storage.Result.Ok(if (file.exists()) file.readText() else null)
    } catch (e: Exception) {
        Storage.Result.Err(e.message ?: "read failed")
    }

    override fun set(key: String, value: String?): Storage.Result<Unit> = try {
        val file = fileFor(key)
        if (value == null) {
            file.delete()
        } else {
            val tmp = File(dir, file.name + ".tmp")
            tmp.writeText(value)
            if (!tmp.renameTo(file)) {
                file.delete()
                tmp.renameTo(file)
            }
        }
        Storage.Result.Ok(Unit)
    } catch (e: Exception) {
        Storage.Result.Err(e.message ?: "write failed")
    }
}
