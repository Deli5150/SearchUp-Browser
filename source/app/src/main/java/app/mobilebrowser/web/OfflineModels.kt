package app.mobilebrowser.web

import android.app.ActivityManager
import android.app.Application
import android.app.DownloadManager
import android.content.*
import android.os.*
import android.util.Log
import androidx.compose.runtime.*
import androidx.core.net.toUri
import app.mobilebrowser.core.*
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.File
import java.security.MessageDigest

/** Models the user chose to keep on the phone: fetching them, checking them, and asking them things. */
class OfflineModels(private val app: Application, private val scope: CoroutineScope, private val say: (String) -> Unit, private val arrived: (OfflineModel) -> Unit) {
    sealed interface State {
        data object None : State
        /** [part] is 0 to 1; [held] is why it isn't moving, if it isn't. */
        data class Fetching(val part: Float, val held: String?) : State
        data object Checking : State
        data object Ready : State
    }

    private val notes = app.getSharedPreferences("models", Context.MODE_PRIVATE)
    private val dm = app.getSystemService(DownloadManager::class.java)
    private val folder: File? get() = app.getExternalFilesDir("models")
    private fun file(m: OfflineModel) = File(folder, m.file)
    private val states = mutableStateMapOf<String, State>()
    private val watching = HashMap<String, Job>()
    private val memory = ActivityManager.MemoryInfo().also { app.getSystemService(ActivityManager::class.java).getMemoryInfo(it) }.totalMem

    /** The engine is built for 64-bit phones only. */
    val possible = Process.is64Bit() && Build.SUPPORTED_64_BIT_ABIS.isNotEmpty()
    fun fits(m: OfflineModel) = possible && memory >= m.memory
    fun state(m: OfflineModel) = states[m.id] ?: State.None

    init {
        scope.launch {
            val here = withContext(Dispatchers.IO) { offlineModels.filter { file(it).length() == it.bytes } }
            for (m in offlineModels) if (m in here) states[m.id] = State.Ready else if (notes.contains(m.id)) watch(m)
        }
    }

    suspend fun room(m: OfflineModel) = withContext(Dispatchers.IO) { (folder?.usableSpace ?: 0) > m.bytes + 600_000_000 }

    /** Android fetches it, so it carries on while the app is closed and picks up where it was after a lost connection. */
    fun fetch(m: OfflineModel, anyNetwork: Boolean) {
        if (state(m) != State.None) return
        states[m.id] = State.Fetching(0f, null)
        scope.launch {
            val id = withContext(Dispatchers.IO) { runCatching {
                File(folder, "${m.file}.part").delete()
                dm.enqueue(DownloadManager.Request(m.url.toUri()).setTitle("${m.name} for SearchUP").setMimeType("application/octet-stream").setAllowedOverMetered(anyNetwork).setAllowedOverRoaming(false)
                    .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE).setDestinationInExternalFilesDir(app, "models", "${m.file}.part"))
            }.getOrNull() }
            if (id == null) { states.remove(m.id); say("Couldn't start the download"); return@launch }
            notes.edit().putLong(m.id, id).apply(); watch(m)
        }
    }

    private fun watch(m: OfflineModel) {
        val id = notes.getLong(m.id, -1)
        if (states[m.id] == null) states[m.id] = State.Fetching(0f, null)
        watching[m.id] = scope.launch {
            while (true) {
                val (status, got, why) = withContext(Dispatchers.IO) { runCatching { dm.query(DownloadManager.Query().setFilterById(id))?.use { c ->
                    if (!c.moveToFirst()) null else Triple(c.getInt(c.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS)), c.getLong(c.getColumnIndexOrThrow(DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR)), c.getInt(c.getColumnIndexOrThrow(DownloadManager.COLUMN_REASON)))
                } }.getOrNull() } ?: Triple(-1, 0L, 0)
                when (status) {
                    DownloadManager.STATUS_SUCCESSFUL -> {
                        states[m.id] = State.Checking
                        val good = withContext(Dispatchers.IO) { val part = File(folder, "${m.file}.part"); part.length() == m.bytes && sha(part) == m.sha && part.renameTo(file(m)) }
                        withContext(Dispatchers.IO) { dm.remove(id) }; notes.edit().remove(m.id).apply()
                        if (good) { states[m.id] = State.Ready; arrived(m); say("${m.name} is ready") } else { states.remove(m.id); say("${m.name} didn't arrive in one piece. Try again") }
                        return@launch
                    }
                    DownloadManager.STATUS_FAILED, -1 -> {
                        withContext(Dispatchers.IO) { dm.remove(id) }; notes.edit().remove(m.id).apply(); states.remove(m.id)
                        // -1: it was cancelled from Android's own notification.
                        if (status != -1) say(if (why == DownloadManager.ERROR_INSUFFICIENT_SPACE) "There's no room left for ${m.name}" else "Couldn't download ${m.name}")
                        return@launch
                    }
                    else -> states[m.id] = State.Fetching((got.toFloat() / m.bytes).coerceIn(0f, 1f), if (status != DownloadManager.STATUS_PAUSED) null else if (why == DownloadManager.PAUSED_QUEUED_FOR_WIFI) "Waiting for Wi-Fi" else "Waiting for a connection")
                }
                delay(700)
            }
        }
    }

    private suspend fun sha(f: File): String {
        val d = MessageDigest.getInstance("SHA-256"); val b = ByteArray(1 shl 20)
        f.inputStream().use { s -> while (true) { val n = s.read(b); if (n < 0) break; d.update(b, 0, n); currentCoroutineContext().ensureActive() } }
        return d.digest().joinToString("") { "%02x".format(it) }
    }

    /** Stops fetching it, or deletes it. */
    fun remove(m: OfflineModel) {
        watching.remove(m.id)?.cancel(); states.remove(m.id); val id = notes.getLong(m.id, -1); notes.edit().remove(m.id).remove("slow ${m.id}").apply()
        leave()
        scope.launch(Dispatchers.IO) { if (id >= 0) dm.remove(id); File(folder, "${m.file}.part").delete(); file(m).delete(); if (folder?.list().isNullOrEmpty()) File(app.cacheDir, "model").deleteRecursively() }
    }

    // ---- asking ----

    private val turn = Mutex()
    private var line: ServiceConnection? = null; private var door: CompletableDeferred<Messenger>? = null
    private var count = 0; private var mail: Channel<Message>? = null; private var idle: Job? = null
    private val ears = Messenger(Handler(Looper.getMainLooper()) { m -> mail?.trySend(Message.obtain(m)); true })
    private class Lost : Exception("The model's process ended")

    private suspend fun connect(): Messenger {
        door?.let { return it.await() }
        val d = CompletableDeferred<Messenger>(); door = d
        val c = object : ServiceConnection {
            override fun onServiceConnected(n: ComponentName?, b: IBinder?) { d.complete(Messenger(b)) }
            override fun onServiceDisconnected(n: ComponentName?) { if (line === this) leave() }
            override fun onBindingDied(n: ComponentName?) { if (line === this) leave() }
        }
        line = c
        if (!app.bindService(Intent(app, ModelService::class.java), c, Context.BIND_AUTO_CREATE)) { leave(); throw Lost() }
        return d.await()
    }

    /** Lets the model's process go, and its memory with it. */
    private fun leave() {
        idle?.cancel(); val c = line; line = null; door?.completeExceptionally(Lost()); door = null; mail?.close(Lost())
        if (c != null) runCatching { app.unbindService(c) }
    }

    /** One conversation. The model stays loaded for a little while after it, in case there is another question. */
    suspend fun <T> talk(m: OfflineModel, system: String, block: suspend Talk.() -> T): T = turn.withLock {
        idle?.cancel()
        try { Talk(m, system).block() } finally { idle = scope.launch { delay(45_000); leave() } }
    }

    inner class Talk(private val m: OfflineModel, private val system: String) {
        private var fresh = true
        /** Forgets what was said, and starts with an empty page. */
        fun anew() { fresh = true }

        suspend fun ask(prompt: String, most: Int, sofar: (String) -> Unit = {}): String {
            // The graphics chip is several times faster, where it works. Whether it does on this phone is remembered.
            val slow = "slow ${m.id}"
            if (!notes.getBoolean(slow, false)) {
                val out = runCatching { once(prompt, most, true, sofar) }.onFailure { if (it is CancellationException) throw it; Log.w("SearchUP", "The model doesn't run on the graphics chip: $it") }.getOrNull()
                if (out != null && !garbled(out)) return out
                notes.edit().putBoolean(slow, true).apply()
                if (!fresh) throw Lost()
            }
            return once(prompt, most, false, sofar)
        }

        private suspend fun once(prompt: String, most: Int, gpu: Boolean, sofar: (String) -> Unit): String {
            val to = connect(); val id = ++count; val box = Channel<Message>(Channel.UNLIMITED); mail = box; val out = StringBuilder(); var over = false
            try {
                to.send(Message.obtain(null, ModelService.SAY, id, 0).apply { replyTo = ears; data = Bundle().apply { putString("path", file(m).path); putString("system", system); putString("prompt", prompt); putInt("most", most); putBoolean("fresh", fresh); putBoolean("gpu", gpu) } })
                for (a in box) {
                    if (a.arg1 != id) continue
                    val text = a.data.getString("text").orEmpty()
                    when (a.what) {
                        ModelService.TEXT -> { out.append(text); if (gpu && garbled(out.toString())) return out.toString(); sofar(out.toString()) }
                        ModelService.DONE -> { over = true; break }
                        ModelService.FAIL -> { over = true; throw IllegalStateException(text) }
                    }
                }
                fresh = false
                return out.toString().trim()
            } finally { if (!over) runCatching { to.send(Message.obtain(null, ModelService.STOP, id, 0)) }; if (mail === box) mail = null }
        }
    }
}
