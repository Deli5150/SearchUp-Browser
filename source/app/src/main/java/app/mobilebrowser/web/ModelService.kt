package app.mobilebrowser.web

import android.app.Service
import android.content.Intent
import android.os.*
import com.google.ai.edge.litertlm.*
import java.io.File
import java.util.concurrent.Executors

/**
 * Runs a downloaded model in a process of its own. A model takes a gigabyte or more: here Android can take that back, and
 * a graphics driver can fail, without the browser going down as well. The process ends as soon as nobody is connected.
 */
class ModelService : Service() {
    private val worker = Executors.newSingleThreadExecutor()
    private var engine: Engine? = null; private var loaded = ""
    @Volatile private var chat: Conversation? = null
    @Volatile private var stopped = 0

    private val hands = Handler(Looper.getMainLooper()) { m ->
        when (m.what) {
            SAY -> { val d = m.data; val to = m.replyTo; val id = m.arg1; worker.execute { say(id, d, to) } }
            STOP -> { stopped = m.arg1; runCatching { chat?.cancelProcess() } }
        }
        true
    }

    override fun onBind(i: Intent?): IBinder = Messenger(hands).binder
    override fun onDestroy() { super.onDestroy(); Process.killProcess(Process.myPid()) }

    private fun say(id: Int, d: Bundle, to: Messenger) {
        fun tell(what: Int, text: String? = null) { runCatching { to.send(android.os.Message.obtain(null, what, id, 0).apply { data = Bundle().apply { putString("text", text) } }) } }
        if (stopped >= id) return tell(DONE)
        try {
            val path = d.getString("path")!!; val gpu = d.getBoolean("gpu"); val key = "$path $gpu"
            if (loaded != key) {
                chat?.close(); chat = null; engine?.close(); engine = null; loaded = ""
                Engine.setNativeMinLogSeverity(LogSeverity.ERROR)
                val notes = File(cacheDir, "model").apply { if ((listFiles()?.sumOf { it.length() } ?: 0) > 600_000_000) deleteRecursively(); mkdirs() }
                engine = Engine(EngineConfig(path, if (gpu) Backend.GPU() else Backend.CPU(), maxNumTokens = 4096, cacheDir = notes.path)).also { it.initialize() }
                loaded = key
            }
            tell(READY)
            if (d.getBoolean("fresh") || chat == null) {
                chat?.close(); chat = null
                chat = engine!!.createConversation(ConversationConfig(systemInstruction = Contents.of(d.getString("system")!!), samplerConfig = SamplerConfig(topK = 1, topP = 1.0, temperature = 0.0), thinkingConfig = ThinkingConfig(false)))
            }
            val over = java.util.concurrent.CountDownLatch(1); var failed: Throwable? = null
            chat!!.sendMessageStream(d.getString("prompt")!!, object : MessageCallback {
                override fun onMessage(message: com.google.ai.edge.litertlm.Message) { if (message.finishReason == null) tell(TEXT, message.toString()) }
                override fun onDone() = over.countDown()
                override fun onError(throwable: Throwable) { failed = throwable; over.countDown() }
            }, maxOutputToken = d.getInt("most"), thinkingConfig = ThinkingConfig(false))
            if (stopped >= id) chat?.cancelProcess()
            over.await()
            if (failed != null && stopped < id) tell(FAIL, failed.toString()) else tell(DONE)
        } catch (t: Throwable) { tell(FAIL, t.toString()) }
    }

    companion object { const val SAY = 1; const val STOP = 2; const val READY = 3; const val TEXT = 4; const val DONE = 5; const val FAIL = 6 }
}
