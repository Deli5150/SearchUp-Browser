package app.mobilebrowser.web

import android.os.*
import androidx.compose.runtime.*
import app.mobilebrowser.core.*
import org.json.JSONArray
import org.json.JSONObject
import java.io.*
import java.net.*
import java.security.SecureRandom
import java.util.concurrent.*

/**
 * The line to the browser on a computer, over the network both are on. No server in between.
 *
 * The extension calls the phone, since an extension can't be called. It asks for news and the phone holds on to the question until
 * there is some, so pages arrive at once in both directions. The phone listens only while the app is on screen, and only once
 * someone has paired a computer or asked for the extension.
 */
class Desk(private val b: Browser) {
    private val main = Handler(Looper.getMainLooper())
    private var server: ServerSocket? = null
    private var pool: ExecutorService? = null
    /** New every time the app starts, and part of every message, so old ones can't be played back. */
    private val boot = newId()
    private val last = ConcurrentHashMap<String, Long>()
    private val turns = ConcurrentHashMap<String, Int>()
    private val bell = Object()
    private var rung = 0

    /** Computers whose browser is on the line right now. */
    var here by mutableStateOf(emptySet<String>()); private set
    /** This phone's address on the home network, or null without one. */
    var address by mutableStateOf<String?>(null); private set
    /** What the extension has to be told to pair, while the pairing page is open. */
    var code by mutableStateOf<String?>(null); private set
    @Volatile private var proof: ByteArray? = null
    @Volatile private var tries = 0

    val phone: String get() = runCatching { android.provider.Settings.Global.getString(b.app.contentResolver, android.provider.Settings.Global.DEVICE_NAME) }.getOrNull()?.takeIf { it.isNotBlank() } ?: Build.MODEL

    // ---- coming and going ----

    private var shown = false
    fun appear() { shown = true; tend() }
    fun vanish() { shown = false; tend() }
    /** Keeps the phone reachable for a day, for someone fetching the extension from it. */
    fun wake() { b.update { it.copy(deskUntil = System.currentTimeMillis() + 86_400_000L) }; tend() }

    private fun tend() {
        val on = shown && (b.saved.computers.isNotEmpty() || b.saved.deskUntil > System.currentTimeMillis())
        address = if (on) lan() else null
        if (on == (server != null)) return
        if (!on) { val s = server; server = null; pool?.shutdownNow(); pool = null; here = emptySet(); ring(); Thread { runCatching { s?.close() } }.start(); return }
        val s = runCatching { ServerSocket().apply { reuseAddress = true; bind(InetSocketAddress(Wire.PORT)) } }.getOrNull() ?: return
        val p = ThreadPoolExecutor(0, 24, 20, TimeUnit.SECONDS, SynchronousQueue()); server = s; pool = p
        Thread {
            while (!s.isClosed) {
                val c = runCatching { s.accept() }.getOrNull() ?: continue
                runCatching { p.execute { runCatching { c.use(::serve) } } }.onFailure { runCatching { c.close() } }
            }
        }.apply { isDaemon = true; name = "desk" }.start()
    }

    private fun lan(): String? = runCatching {
        NetworkInterface.getNetworkInterfaces().toList().filter { it.isUp && !it.isLoopback }
            .sortedBy { n -> listOf("wlan", "eth", "ap", "swlan").indexOfFirst { n.name.startsWith(it) }.let { if (it < 0) 9 else it } }
            .flatMap { it.inetAddresses.toList() }.firstOrNull { it is Inet4Address && it.isSiteLocalAddress }?.hostAddress
    }.getOrNull()

    /** Something is waiting to be sent. */
    fun ring() { synchronized(bell) { rung++; bell.notifyAll() } }

    // ---- pairing ----

    fun invite() {
        address = lan(); proof = null; tries = 0
        val c = address?.split('.')?.map { it.toInt() }?.let { Wire.code(it) }; code = c
        if (c != null) Thread { val k = Wire.stretch(c); main.post { if (code == c) proof = k } }.start()
    }
    fun uninvite() { code = null; proof = null }

    private fun pair(q: JSONObject): JSONObject? {
        val k = proof ?: return null
        val name = q.getString("name").filter { !it.isISOControl() }.take(40); val pub = q.getString("pub")
        if (!Wire.same(Wire.mac(k, "browser", pub, name), Wire.unb64(q.getString("mac")))) {
            // Five wrong guesses and the code is spent.
            synchronized(this) { if (++tries >= 5) { proof = null; main.post { invite() } } }
            return null
        }
        val own = Wire.keys(); val key = Wire.agree(own.private, Wire.unb64(pub), k); val mine = Wire.b64(own.public.encoded)
        proof = null
        val c = Computer(name.ifBlank { "Browser" }, Wire.b64(key))
        main.post { b.update { it.copy(computers = it.computers + c) }; code = null; b.say("Connected to ${c.name}") }
        return JSONObject().put("id", c.id).put("pub", mine).put("mac", Wire.b64(Wire.mac(k, "phone", pub, mine, c.id)))
    }

    fun forget(id: String) { b.update { s -> s.copy(computers = s.computers.filter { it.id != id }, outbox = s.outbox.map { if (it.to == id) it.copy(to = null) else it }) }; here = here - id; ring() }

    // ---- talking ----

    private fun <T> onMain(f: () -> T): T { val t = FutureTask(f); main.post(t); return t.get(8, TimeUnit.SECONDS) }

    private fun sync(q: JSONObject): JSONObject? {
        val id = q.getString("id"); val c = onMain { b.saved.computers.firstOrNull { it.id == id } } ?: return null
        val key = Wire.unb64(c.key); val m = JSONObject(Wire.open(key, q.getString("box"), "up") ?: return null)
        val n = m.getLong("n")
        fun answer(j: JSONObject) = JSONObject().put("box", Wire.seal(key, j.toString(), "down|$n"))
        // The extension doesn't know this run of the app yet. It asks again, and nothing it said counts until then.
        if (m.optString("boot") != boot) return answer(JSONObject().put("boot", boot).put("again", true))
        synchronized(last) { if (n <= (last[id] ?: 0)) return null; last[id] = n }
        val turn = turns.merge(id, 1, Int::plus)!!; ring()
        val got = m.optJSONArray("got").strings(); val tabs = m.optJSONArray("tabs") ?: JSONArray(); val took = JSONArray()
        var heard: Int
        onMain {
            here = here + id; b.sent(got)
            val news = (0 until minOf(tabs.length(), 50)).map { tabs.getJSONObject(it) }.filter { t -> took.put(t.getString("id")); t.getString("url").let { it.length < 8000 && Regex("^https?://", RegexOption.IGNORE_CASE).containsMatchIn(it) } }
            if (news.isNotEmpty()) b.receive(c, news.map { Sent(it.getString("url"), it.optString("title").take(200), 0, it.getString("id")) })
        }
        // Holds the line until there is something to say, but no longer than the extension will wait.
        val end = SystemClock.elapsedRealtime() + if (m.optBoolean("wait") && took.length() == 0) 20_000 else 0
        var pages: List<Sent>
        while (true) {
            heard = synchronized(bell) { rung }
            pages = if (turns[id] == turn && server != null) onMain { b.waitingFor(id) } else emptyList()
            if (server != null && onMain { b.saved.computers.none { it.id == id } }) return null
            val left = end - SystemClock.elapsedRealtime()
            if (pages.isNotEmpty() || left <= 0 || turns[id] != turn || server == null) break
            synchronized(bell) { if (rung == heard) bell.wait(left) }
        }
        // Gone if it doesn't ask again shortly.
        main.postDelayed({ if (turns[id] == turn) here = here - id }, 6_000)
        return answer(JSONObject().put("boot", boot).put("phone", phone).put("took", took).put("pages", JSONArray(pages.map { JSONObject().put("id", it.id).put("url", it.url).put("title", it.title) })))
    }

    private fun JSONArray?.strings() = if (this == null) emptyList() else (0 until length()).map { getString(it) }

    // ---- just enough of a web server ----

    private fun serve(s: Socket) {
        if (!(s.inetAddress.isSiteLocalAddress || s.inetAddress.isLoopbackAddress)) return
        s.soTimeout = 8_000; val from = BufferedInputStream(s.getInputStream())
        fun line(): String { val o = StringBuilder(); while (true) { val c = from.read(); if (c < 0 || c == 10) break; if (o.length > 4000) throw IOException("too long"); if (c != 13) o.append(c.toChar()) }; return o.toString() }
        val (verb, path) = line().split(' ').let { it[0] to it.getOrElse(1) { "" }.substringBefore('?') }
        val head = HashMap<String, String>()
        while (true) { val l = line(); if (l.isEmpty()) break; if (head.size > 60) return; head[l.substringBefore(':').trim().lowercase()] = l.substringAfter(':').trim() }
        fun reply(code: Int, type: String, body: ByteArray, extra: String = "") = s.getOutputStream().run {
            write("HTTP/1.1 $code X\r\nContent-Type: $type\r\nContent-Length: ${body.size}\r\nConnection: close\r\nCache-Control: no-store\r\nX-Content-Type-Options: nosniff\r\n$extra\r\n".toByteArray()); write(body); flush()
        }
        // Firefox can't ask for this one port, only for every website, so the phone lets its extensions in instead. Websites stay out.
        val open = head["origin"].orEmpty().takeIf { Regex("moz-extension://[0-9a-f-]{36}").matches(it) }?.let { "Access-Control-Allow-Origin: $it\r\n" }.orEmpty()
        fun say(code: Int, j: JSONObject) = reply(code, "application/json", j.toString().toByteArray(), open)
        // Only by number: a name here means some website has been pointed at the phone.
        if (!Regex("""[\d.]+(:\d+)?""").matches(head["host"].orEmpty())) return reply(403, "text/plain", ByteArray(0))
        when {
            verb == "GET" && path == "/" -> reply(200, "text/html; charset=utf-8", b.app.assets.open("get.html").use { it.readBytes() }, "Content-Security-Policy: default-src 'none'; style-src 'unsafe-inline'; img-src data:\r\n")
            verb == "GET" && path == "/$FILE" -> reply(200, "application/zip", b.app.assets.open(FILE).use { it.readBytes() }, "Content-Disposition: attachment; filename=\"$FILE\"\r\n")
            // Lets the extension find the phone again after its address has changed. The names mean nothing to anyone else.
            verb == "GET" && path == "/hello" -> say(200, JSONObject().put("ids", JSONArray(onMain { b.saved.computers.map { it.id } })))
            verb == "POST" && (path == "/pair" || path == "/sync") -> {
                val size = head["content-length"]?.toIntOrNull() ?: 0; if (size !in 1..600_000) return reply(400, "text/plain", ByteArray(0))
                val body = ByteArray(size); DataInputStream(from).readFully(body); val q = JSONObject(String(body))
                val r = runCatching { if (path == "/pair") pair(q) else sync(q) }.getOrNull()
                if (r != null) say(200, r) else say(403, JSONObject().put("no", if (path == "/sync" && onMain { b.saved.computers.none { it.id == q.optString("id") } }) "unknown" else "refused"))
            }
            else -> reply(404, "text/plain", ByteArray(0))
        }
    }

    companion object {
        const val FILE = "SearchUP-extension.zip"
        const val CHROME = "https://chromewebstore.google.com/detail/foebeedeghaofacmfkpbcohjpcodmgce"
        const val FIREFOX = "https://addons.mozilla.org/firefox/addon/searchup/"
    }
}
