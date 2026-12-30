package app.mobilebrowser.web

import android.app.ActivityManager
import android.app.ApplicationExitInfo
import android.app.ApplicationExitInfo.*
import android.content.Context
import android.net.Uri
import android.os.Build
import androidx.compose.runtime.*
import androidx.webkit.WebViewCompat
import app.mobilebrowser.core.crashPlace
import org.json.JSONObject
import java.io.File

/** [host] ended the last run, and is at [level] now. [part]: just one of its shaders was to blame. */
class Blame(val host: String, val level: Int, val part: Boolean)

/**
 * Sites whose 3D graphics are too much for this phone.
 *
 * Android's web view draws 3D inside the app, so when a game runs the graphics chip into the ground it takes the whole app with it, and
 * nothing in the app gets to see that coming. So it notes which site is on screen, and the next time it starts asks Android how the last
 * run ended. A site that ended it opens with lighter 3D from then on, and without any if that wasn't enough. See gentle.js.
 * All of this is about the phone rather than the person, so it stays on the phone.
 */
class Fragile(private val app: Context, started: () -> Unit) {
    private val trial = Trial(app, started)
    private val kept = app.getSharedPreferences("fragile", Context.MODE_PRIVATE)
    private var levels by mutableStateOf(kept.all.filterKeys { it.startsWith(SITE) }.mapNotNull { (k, v) -> (v as? Int)?.let { k.removePrefix(SITE) to it } }.toMap())
    /** How many times one of its shaders got a site to close the app. */
    private fun count(host: String, n: Int) = kept.edit().run { if (n == 0) remove(COUNT + host) else putInt(COUNT + host, n) }.apply()
    /** 3D has ended the app on this phone before, so every site leaves out the costliest part of it. */
    @Volatile private var weak = kept.getBoolean("weak", false)
    /** What was on screen when the last run ended. Read before this run writes its own. */
    /** What the page was having translated for the graphics chip when the last run ended. Written straight to a file, as nothing gets to finish after that. */
    private val note = File(app.noBackupFilesDir, "3d-note"); private val chip = File(app.noBackupFilesDir, "3d-chip"); private val last = runCatching { note.readText().also { note.delete() } }.getOrDefault("")
    private val before = kept.getString("front", null); private val left = kept.getLong("left", 0)
    /** How the last run that went wrong ended, to pass on to whoever can fix it. */
    var report by mutableStateOf(kept.getString("report", null)); private set

    /** 0 as the site made it, 1 lighter, 2 none. */
    fun level(host: String?) = levels[host] ?: 0
    fun set(host: String, level: Int) { levels = if (level == 0) levels - host else levels + (host to level); kept.edit().run { if (level == 0) remove(SITE + host) else putInt(SITE + host, level) }.apply() }
    fun forget(host: String) { set(host, 0); count(host, 0) }
    /** The page's process gave up while the app itself held. */
    fun strain(host: String) { if (level(host) == 0) set(host, 1) }
    /** What gentle.js needn't look into any more, and a number that changes along with it. */
    fun proven() = trial.proven()
    val provenChanges get() = trial.changes
    /** The shader now being made ready, or drawn with for the first time. Hearing anything more means that went well. */
    @Volatile private var doing: Pair<String, Boolean>? = null
    /** What gentle.js should do on which site, "*" being any other, or null for nothing anywhere. It picks for itself, as a page can't be told in time. */
    fun table(): String? = levels.toSortedMap().let { l -> if (l.isEmpty() && !weak) null else JSONObject().apply { put("*", if (weak) 0.5 else 0); l.forEach { (h, n) -> put(h, n) } }.toString() }

    /** A page in gentle mode says what it is about to do, or asks how to. Returns the answer, or null if [url] was no such thing. */
    fun hears(url: Uri, host: String?): String? {
        if (url.path != "/searchup-3d-note") return null
        // It is long, and Uri would go through it several times over.
        val t = Uri.decode(url.toString().substringAfter('?', "")); val what = t.substringBefore(' '); val rest = t.substringAfter(' ', "")
        val mine = host != null && host == front
        if (mine) { doing?.let { (id, draw) -> trial.fine(id, draw) }; doing = if (what == "draw" || what == "link") rest.substringBefore(' ').takeIf { it.matches(ID) }?.let { it to (what == "draw") } else null }
        return runCatching { when (what) {
            "ask" -> trial.knows(rest)?.toString() ?: "?"
            "try" -> { val (id, n) = rest.split(' ', limit = 3); val both = rest.substring(id.length + n.length + 2); trial.start(id, both.take(n.toInt()), both.drop(n.toInt()), host != null); "" }
            "wait" -> trial.wait(rest).toString()
            else -> { if (mine) when (what) { "gpu" -> chip.writeText(rest.take(200)); "" -> note.delete(); else -> note.writeText(t.take(300)) }; "" }
        } }.getOrDefault("")
    }

    @Volatile private var front: String? = null
    /** [host] is on screen now. Null when no page is, or one that must leave no trace. */
    fun show(host: String?) { if (host == front) return; front = host; kept.edit().run { if (host != null) putString("front", host).remove("left") else putLong("left", System.currentTimeMillis()) }.apply() }

    /** Looks up how the last run ended. Returns the site that ended it and its new level. [seen] says what was on screen at a time, from before this was kept. */
    fun look(seen: (Long) -> String?): Blame? {
        // Until 0.12.2 the second crash turned 3D off, without having tried this.
        if (!kept.getBoolean("careful", false)) { kept.edit().putBoolean("careful", true).apply(); levels.filterValues { it == 2 }.keys.forEach { set(it, 1) } }
        val first = !kept.contains("until"); val until = kept.getLong("until", System.currentTimeMillis() - 3 * 86_400_000L)
        val all = runCatching { app.getSystemService(ActivityManager::class.java).getHistoricalProcessExitReasons(app.packageName, 0, 16) }.getOrNull().orEmpty().filter { it.processName == app.packageName }
        kept.edit().putLong("until", maxOf(until, all.maxOfOrNull { it.timestamp } ?: 0)).apply()
        val bad = all.filter { it.timestamp > until }
        bad.firstOrNull { it.reason in listOf(REASON_CRASH, REASON_CRASH_NATIVE, REASON_ANR) || it.ended() }?.let { e -> report = describe(e, if (first) seen(e.timestamp) else before).also { kept.edit().putString("report", it).apply() } }
        val e = bad.firstOrNull { it.ended() } ?: return null
        // A page that was left a while before had nothing to do with it.
        val host = (if (first) seen(e.timestamp) else before?.takeIf { left == 0L || e.timestamp - left < 3000 }) ?: return null
        if (e.reason == REASON_CRASH_NATIVE) { weak = true; kept.edit().putBoolean("weak", true).apply() }
        // Knowing which shader it was, only that one has to change. A site that goes on like this is a lost cause.
        val id = last.split(' ').getOrNull(1)?.takeIf { e.reason == REASON_CRASH_NATIVE && it.matches(ID) }
        val n = kept.getInt(COUNT + host, 0) + 1; if (id != null) { trial.wrong(id, level(host) > 0); count(host, n) }
        val l = if (id != null && n <= 8 || id == null && e.reason == REASON_CRASH_NATIVE && trial.doubt()) maxOf(1, level(host)) else minOf(2, level(host) + 1)
        set(host, l); return Blame(host, l, id != null)
    }

    /** Brought down from below while someone was looking at it, rather than by a mistake of its own or put away by Android. */
    private fun ApplicationExitInfo.ended() = reason == REASON_CRASH_NATIVE || (reason == REASON_LOW_MEMORY || reason == REASON_SIGNALED && status in listOf(6, 7, 11)) && importance <= ActivityManager.RunningAppProcessInfo.IMPORTANCE_VISIBLE

    /** Only where in the code it was: the rest of such a file is pieces of memory, which may hold anything. */
    private fun describe(e: ApplicationExitInfo, host: String?): String {
        val at = if (e.reason == REASON_CRASH_NATIVE) runCatching { e.traceInputStream?.use { crashPlace(it.readNBytes(24_000_000)) } }.getOrNull() else null
        val gpu = runCatching { chip.readText() }.getOrNull()
        val v = runCatching { app.packageManager.getPackageInfo(app.packageName, 0).versionName }.getOrNull(); val w = runCatching { WebViewCompat.getCurrentWebViewPackage(app)?.versionName }.getOrNull()
        return listOfNotNull("SearchUP $v, Android ${Build.VERSION.RELEASE}, WebView $w", "${Build.MANUFACTURER} ${Build.MODEL} (${Build.HARDWARE})", "When: ${java.time.Instant.ofEpochMilli(e.timestamp)}", "Ended by: ${mapOf(REASON_CRASH to "app error", REASON_CRASH_NATIVE to "native crash", REASON_ANR to "not responding", REASON_LOW_MEMORY to "low memory", REASON_SIGNALED to "signal")[e.reason]} ${e.status}, ${e.description.orEmpty().take(300)}",
            "Memory: ${e.pss / 1024} MB", host?.let { "Site: $it, 3D level ${level(it)}${if (weak) ", careful" else ""}, rewritten ${trial.summary()}" }, gpu?.let { "Graphics: $it" }, last.ifEmpty { null }?.let { "Doing: $it" }, at).joinToString("\n")
    }

    private companion object { const val SITE = "site:"; const val COUNT = "count:"; val ID = Regex("[a-z0-9]{4,20}") }
}
