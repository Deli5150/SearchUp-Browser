package app.mobilebrowser.web

import android.app.ActivityManager
import android.app.ApplicationExitInfo
import android.app.ApplicationExitInfo.*
import android.content.Context
import android.os.Build
import androidx.compose.runtime.*
import androidx.webkit.WebViewCompat

/**
 * Sites whose 3D graphics are too much for this phone.
 *
 * Android's web view draws 3D inside the app, so when a game runs the graphics chip into the ground it takes the whole app with it, and
 * nothing in the app gets to see that coming. So it notes which site is on screen, and the next time it starts asks Android how the last
 * run ended. A site that ended it opens with lighter 3D from then on, and without any if that wasn't enough. See gentle.js.
 * All of this is about the phone rather than the person, so it stays on the phone.
 */
class Fragile(private val app: Context) {
    private val kept = app.getSharedPreferences("fragile", Context.MODE_PRIVATE)
    private var levels by mutableStateOf(kept.all.filterKeys { it.startsWith(SITE) }.mapNotNull { (k, v) -> (v as? Int)?.let { k.removePrefix(SITE) to it } }.toMap())
    /** 3D has ended the app on this phone before, so every site leaves out the costliest part of it. */
    @Volatile private var weak = kept.getBoolean("weak", false)
    /** What was on screen when the last run ended. Read before this run writes its own. */
    private val before = kept.getString("front", null); private val left = kept.getLong("left", 0)
    /** How the last run that went wrong ended, to pass on to whoever can fix it. */
    var report by mutableStateOf(kept.getString("report", null)); private set

    /** 0 as the site made it, 1 lighter, 2 none. */
    fun level(host: String?) = levels[host] ?: 0
    fun set(host: String, level: Int) { levels = if (level == 0) levels - host else levels + (host to level); kept.edit().run { if (level == 0) remove(SITE + host) else putInt(SITE + host, level) }.apply() }
    /** The page's process gave up while the app itself held. */
    fun strain(host: String) { if (level(host) == 0) set(host, 1) }
    /** What gentle.js should do for [host], or null for nothing. */
    fun script(host: String?): String? = when (level(host)) { 1 -> "1"; 2 -> "2"; else -> if (weak) "0.5" else null }

    private var front: String? = null
    /** [host] is on screen now. Null when no page is, or one that must leave no trace. */
    fun show(host: String?) { if (host == front) return; front = host; kept.edit().run { if (host != null) putString("front", host).remove("left") else putLong("left", System.currentTimeMillis()) }.apply() }

    /** Looks up how the last run ended. Returns the site that ended it and its new level. [seen] says what was on screen at a time, from before this was kept. */
    fun look(seen: (Long) -> String?): Pair<String, Int>? {
        val first = !kept.contains("until"); val until = kept.getLong("until", System.currentTimeMillis() - 3 * 86_400_000L)
        val all = runCatching { app.getSystemService(ActivityManager::class.java).getHistoricalProcessExitReasons(app.packageName, 0, 16) }.getOrNull().orEmpty().filter { it.processName == app.packageName }
        kept.edit().putLong("until", maxOf(until, all.maxOfOrNull { it.timestamp } ?: 0)).apply()
        val bad = all.filter { it.timestamp > until }
        bad.firstOrNull { it.reason in listOf(REASON_CRASH, REASON_CRASH_NATIVE, REASON_ANR) || it.ended() }?.let { e -> report = describe(e, if (first) seen(e.timestamp) else before).also { kept.edit().putString("report", it).apply() } }
        val e = bad.firstOrNull { it.ended() } ?: return null
        // A page that was left a while before had nothing to do with it.
        val host = (if (first) seen(e.timestamp) else before?.takeIf { left == 0L || e.timestamp - left < 3000 }) ?: return null
        if (e.reason == REASON_CRASH_NATIVE) { weak = true; kept.edit().putBoolean("weak", true).apply() }
        return (host to minOf(2, level(host) + 1)).also { set(it.first, it.second) }
    }

    /** Brought down from below while someone was looking at it, rather than by a mistake of its own or put away by Android. */
    private fun ApplicationExitInfo.ended() = reason == REASON_CRASH_NATIVE || (reason == REASON_LOW_MEMORY || reason == REASON_SIGNALED && status in listOf(6, 7, 11)) && importance <= ActivityManager.RunningAppProcessInfo.IMPORTANCE_VISIBLE

    /** Names of libraries only: the rest of such a file is a piece of memory, which may hold anything. */
    private fun describe(e: ApplicationExitInfo, host: String?): String {
        val text = runCatching { e.traceInputStream?.use { i -> val b = ByteArray(400_000); String(b, 0, i.readNBytes(b, 0, b.size), Charsets.ISO_8859_1) } }.getOrNull().orEmpty()
        val libs = Regex("""[\w.+-]+\.(so|apk)\b""").findAll(text).map { it.value }.distinct().take(14).joinToString(", ")
        val v = runCatching { app.packageManager.getPackageInfo(app.packageName, 0).versionName }.getOrNull(); val w = runCatching { WebViewCompat.getCurrentWebViewPackage(app)?.versionName }.getOrNull()
        return listOfNotNull("SearchUP $v, Android ${Build.VERSION.RELEASE}, WebView $w", "${Build.MANUFACTURER} ${Build.MODEL} (${Build.HARDWARE})", "When: ${java.time.Instant.ofEpochMilli(e.timestamp)}", "Ended by: ${mapOf(REASON_CRASH to "app error", REASON_CRASH_NATIVE to "native crash", REASON_ANR to "not responding", REASON_LOW_MEMORY to "low memory", REASON_SIGNALED to "signal")[e.reason]} ${e.status}, ${e.description.orEmpty().take(300)}",
            "Memory: ${e.pss / 1024} MB", host?.let { "Site: $it" }, libs.ifEmpty { null }?.let { "In: $it" }).joinToString("\n")
    }

    private companion object { const val SITE = "site:" }
}
