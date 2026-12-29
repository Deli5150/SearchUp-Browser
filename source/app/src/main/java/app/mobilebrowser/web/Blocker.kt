package app.mobilebrowser.web

import android.content.Context
import app.mobilebrowser.core.*
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/** Holds the active filters. Downloads happen at most once a day per list. */
class Blocker(private val app: Context) {
    @Volatile var filters = Filters(); private set
    /** Goes up whenever the rules change, so pages know theirs are out of date. */
    @Volatile var version = 0; private set
    @Volatile private var common = "\"\""
    private val first = java.util.concurrent.CountDownLatch(1)
    /** Holds a request back until the rules have been read, a second or so after the app starts. Never call it on the main thread. */
    fun settled(): Filters { first.await(6, java.util.concurrent.TimeUnit.SECONDS); return filters }
    private val dir = File(app.filesDir, "lists").apply { mkdirs() }

    fun load(p: Prefs) {
        val texts = ArrayList<() -> String>()
        if ("ads" in p.lists) texts += { asset("base.txt") }
        if ("cookies" in p.lists) texts += { asset("cookies.txt") }
        for (l in filterLists) if (l.id in p.lists) for (i in l.urls.indices) file(l.id, i).takeIf { it.exists() }?.let { x -> texts += { x.readText() } }
        texts += { HUMAN }
        texts += { p.myFilters }
        // The first page waits for this, so the lists are read side by side.
        val f = texts.parallelStream().map { Filters().add(it()) }.collect(java.util.stream.Collectors.toList()).reduce { a, b -> a.join(b) }
        common = JSONObject.quote(rules(f.common))
        filters = f; version++; first.countDown()
    }

    // One rule per selector, so a selector this engine doesn't know can't take the rest down with it.
    private fun rules(l: List<String>) = l.joinToString("") { "$it{display:none!important}" }

    /** The script that dresses the page at [url]: see shield.js. */
    fun script(url: String, host: String, shield: String, soft: Boolean = false): String {
        val d = filters.dress(url); fun q(s: String) = JSONObject.quote(s)
        val js = d.scripts.joinToString(",", "[", "]") { x -> (listOf(x.name) + x.args).joinToString(",", "[", "]", transform = ::q) }
        return "(" + shield + ")({soft:$soft,host:" + q(host) + ",css:" + (if (d.common) common else "\"\"") + "+" + q(rules(d.css)) + ",scripts:" + js + ",steps:" + d.steps.joinToString(",", "[", "]", transform = ::q) + "})"
    }

    fun missing(p: Prefs) = filterLists.any { l -> l.id in p.lists && l.urls.indices.any { !file(l.id, it).exists() } }

    /** Returns true when something new arrived. */
    fun refresh(p: Prefs, force: Boolean = false): Boolean {
        var changed = false
        for (l in filterLists.filter { it.id in p.lists }) for ((i, url) in l.urls.withIndex()) {
            val f = file(l.id, i)
            if (!force && f.exists() && System.currentTimeMillis() - f.lastModified() < DAY) continue
            runCatching {
                val body = fetch(url, 20_000_000)
                // A captive portal or error page must not replace a working list.
                if (body.length > 1000 && !body.trimStart().startsWith("<")) {
                    val tmp = File(dir, "${l.id}-$i.tmp"); tmp.writeText(body)
                    changed = tmp.renameTo(f) || changed
                }
            }
        }
        return changed
    }

    fun updated(): Long = dir.listFiles()?.filter { it.extension == "txt" }?.maxOfOrNull { it.lastModified() } ?: 0

    private fun file(id: String, i: Int) = File(dir, if (i == 0) "$id.txt" else "$id-$i.txt")
    private fun asset(n: String) = app.assets.open("lists/$n").bufferedReader().readText()
    companion object { const val DAY = 86_400_000L }
}

/** With [plain] the other side isn't told which phone this is. No cookies are ever sent. */
fun fetch(url: String, limit: Int, plain: Boolean = false): String {
    val c = URL(url).openConnection() as HttpURLConnection
    if (plain) c.setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 10; K) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/143.0.0.0 Mobile Safari/537.36")
    c.connectTimeout = 8000; c.readTimeout = 15000
    try {
        if (c.responseCode != 200) error("HTTP ${c.responseCode}")
        val out = java.io.ByteArrayOutputStream()
        c.inputStream.use { s ->
            val b = ByteArray(16384)
            while (true) { val n = s.read(b); if (n < 0) break; out.write(b, 0, n); if (out.size() > limit) error("too large") }
        }
        return out.toString("UTF-8")
    } finally { c.disconnect() }
}
