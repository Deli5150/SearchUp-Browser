package app.mobilebrowser.web

import android.accessibilityservice.AccessibilityService
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.content.res.Resources
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.view.Gravity
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.LinearLayout
import android.widget.TextView
import androidx.compose.runtime.*
import app.mobilebrowser.App
import app.mobilebrowser.MainActivity
import app.mobilebrowser.core.*
import kotlinx.coroutines.*
import java.util.Locale

/**
 * Copies the bookmarks in Chrome by going through its own screens, as Chrome on a phone has no other way to hand them over. It only
 * ever runs when someone has just asked for it, and takes its own permission away again when it is done.
 *
 * Everything is found by the names Chrome's own code gives the parts of its screens, as the words on them differ by language.
 */
class Copier : AccessibilityService() {
    companion object {
        const val CHROME = "com.android.chrome"
        /** When the copy was asked for. The permission may still have to be given, which is not to start anything days later. */
        private var asked = 0L
        private var live: Copier? = null
        fun allowed(c: Context) = Settings.Secure.getString(c.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES).orEmpty().split(':').any { ComponentName.unflattenFromString(it) == ComponentName(c, Copier::class.java) }
        fun installed(c: Context) = runCatching { c.packageManager.getApplicationInfo(CHROME, 0).enabled }.getOrDefault(false)
        /** Starts right away, or else as soon as the permission is there. */
        fun ask() { asked = System.currentTimeMillis(); live?.start() }
        fun forget() { asked = 0 }
        /** What stood in the way the last time, to be handed on by whoever wants to. It has no names or addresses of bookmarks in it. */
        var report by mutableStateOf<String?>(null); private set
    }

    /** Something wasn't where it should be. It is tried again from there. */
    private class Lost(val at: String) : Exception(at)
    /** Chrome's bookmarks can't be got to any more. */
    private class Gone : Exception()
    /** A folder on the way to where it is reading: which row, and what it says. */
    private class Step(val row: Int, val name: String)

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val b get() = (application as App).browser
    private var job: Job? = null
    private var pill: LinearLayout? = null; private var words: TextView? = null
    private var edit = emptySet<String>(); private var later = emptySet<String>()
    private var count = 0; private var total = 0; private var left = 0; private var missed = 0
    /** How many in a row couldn't be read. After a few there is no point in going on. */
    private var stuck = 0; private var paged = false
    private val notes = ArrayList<String>()

    override fun onServiceConnected() { live = this; if (System.currentTimeMillis() - asked < 10 * 60_000) start() }
    override fun onAccessibilityEvent(e: AccessibilityEvent?) { }
    override fun onInterrupt() { }
    override fun onUnbind(i: Intent?): Boolean { live = null; scope.cancel(); hide(); return false }

    private fun start() {
        asked = 0
        if (job?.isActive == true) return
        count = 0; total = 0; left = 0; missed = 0; stuck = 0; paged = false; notes.clear()
        job = scope.launch {
            val got = ArrayList<Node>(); var lost: String? = null
            try {
                show()
                withContext(Dispatchers.Default) { edit = chromeWords("Edit") - chromeWords("Delete"); later = chromeWords("Reading list") }
                for (again in 2 downTo 0) try { open(); top(); break } catch (e: Lost) { note(e.at); if (again == 0) throw Gone() }
                total = counts(); read(got, emptyList(), null)
                val short = total - count - missed; if (short > 0) { missed += short; note("$short fewer than Chrome counts in all") }
            } catch (_: Gone) { lost = "gone" }
            catch (e: CancellationException) { if (!scope.isActive) throw e; lost = "stopped" }
            withContext(NonCancellable) { hide(); done(got, lost) }
        }
    }

    private fun done(got: List<Node>, lost: String?) {
        val all = got.filter { it.url != null || it.children.isNotEmpty() }
        val short = lost != null || missed > 0
        val why = when { lost == "stopped" -> "Stopped early"; !short -> null; missed > 0 && lost == null -> "$missed couldn't be read"; else -> "Something in Chrome got in the way" }
        report = if (!short || lost == "stopped") null else buildString {
            fun version(p: String) = runCatching { packageManager.getPackageInfo(p, 0).versionName }.getOrNull()
            appendLine("SearchUP ${version(packageName)}, Chrome ${version(CHROME)}, Android ${Build.VERSION.RELEASE}, ${Build.MANUFACTURER} ${Build.MODEL}, ${Locale.getDefault().toLanguageTag()}")
            appendLine("Copied $count of $total, missed $missed, left out $left, ${if (lost == null) "went through" else "ended early"}"); notes.forEach(::appendLine)
        }.trim()
        startActivity(Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT))
        app.mobilebrowser.ui.adopt(b, Found(all, left, true), null, why, report)
        disableSelf()
    }

    // ---- what is on screen ----

    private val root get() = rootInActiveWindow?.takeIf { it.packageName == CHROME }
    private fun find(id: String, under: AccessibilityNodeInfo? = root) = under?.findAccessibilityNodeInfosByViewId("$CHROME:id/$id")?.firstOrNull()
    private val list get() = find("selectable_list_recycler_view")
    private fun AccessibilityNodeInfo.kids() = (0 until childCount).mapNotNull { getChild(it) }
    private fun AccessibilityNodeInfo.tap() = performAction(AccessibilityNodeInfo.ACTION_CLICK)
    private fun AccessibilityNodeInfo.field(): String? { if (isEditable) return if (isShowingHintText) "" else text?.toString().orEmpty(); return kids().firstNotNullOfOrNull { it.field() } }
    private val bar get() = find("action_bar")?.kids()
    private val title get() = bar?.firstOrNull { it.className == "android.widget.TextView" }?.text?.toString()
    /** The arrow to the folder above. Everything else up there has a name, and isn't to be touched. */
    private val arrow get() = bar?.firstOrNull { it.className == "android.widget.ImageButton" && it.viewIdResourceName == null }

    private suspend fun <T : Any> until(ms: Long = 6000, f: () -> T?): T? = withTimeoutOrNull(ms) { var r = f(); while (r == null) { delay(35); r = f() }; r }

    /** Notes what went wrong, and the names Chrome's code has for what is on screen, never the words on it. */
    private fun note(what: String) {
        if (notes.size >= 30) return
        val r = rootInActiveWindow; val ids = LinkedHashSet<String>()
        fun walk(n: AccessibilityNodeInfo, deep: Int) { n.viewIdResourceName?.let { ids += it.substringAfter(":id/") }; if (deep < 30 && ids.size < 45) n.kids().forEach { walk(it, deep + 1) } }
        if (r?.packageName == CHROME) walk(r, 0)
        notes += "- $what [" + (if (r == null) "nothing" else if (r.packageName != CHROME) r.packageName else ids.joinToString(" ")) + "]"
    }

    // ---- going about in Chrome ----

    private fun launch() { packageManager.getLaunchIntentForPackage(CHROME)?.let { startActivity(it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } ?: throw Gone() }

    /** Gets to the bookmarks from wherever Chrome is. It may come up with them still open, with its tabs, or with something of its own to say first. */
    private suspend fun open() {
        launch(); var ways = 0
        for (n in 0..11) {
            until(if (n == 0) 7000 else 2500) { list ?: find("app_menu_list") ?: find("menu_button") }
            if (list != null) { delay(350); if (list != null) return }
            val m = find("app_menu_list"); val button = find("menu_button")
            if (m != null) {
                var item = find("all_bookmarks_menu_id"); var k = 0
                while (item == null && k++ < 8 && m.performAction(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD)) { delay(250); item = find("all_bookmarks_menu_id") }
                if (item?.tap() == true && until { list } != null) { delay(400); return }
                note("bookmarks not in the menu")
            } else if (button != null && ways < 3) { ways++; button.tap(); if (until(2500) { find("app_menu_list") } != null) continue; note("menu didn't open") }
            else note("in the way")
            // Going back closes whatever it is without agreeing to anything.
            when (n % 4) { 0, 1 -> if (rootInActiveWindow != null) performGlobalAction(GLOBAL_ACTION_BACK); 2 -> ways = 0
                // It leaves a tab behind, so once is all.
                else -> if (!paged) { paged = true; startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://www.google.com/")).setPackage(CHROME).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } }
            delay(700); if (root == null) { launch(); delay(700) }
        }
        throw Lost("bookmarks didn't open")
    }

    /** Back to the folder it was reading, after something got in between. */
    private suspend fun recover(path: List<Step>) {
        for (n in 0..2) try {
            // Most of what comes up is gone with one step back.
            if (root == null || list == null) { if (root != null) performGlobalAction(GLOBAL_ACTION_BACK); delay(600) }
            open(); top(); var above: String? = null
            for (s in path) above = enter(s, above, 0)
            return
        } catch (e: Lost) { note("finding the way: ${e.at}") }
        throw Gone()
    }

    private suspend fun top() { var n = 0; while (n++ < 40) { (until(700) { arrow } ?: return).tap(); delay(450); until { list } ?: throw Lost("no list") } }

    private fun rows(): Map<Int, AccessibilityNodeInfo> = list?.kids().orEmpty().mapNotNull { k -> k.collectionItemInfo?.rowIndex?.let { it to k } }.toMap()
    /** A bookmark has its site below its name. What is read out for a folder can't be relied on, as a row used again for a bookmark may still have it. */
    private fun folder(row: AccessibilityNodeInfo, maybe: Boolean = false) = find("description", row)?.text.isNullOrBlank() && (maybe || !row.contentDescription.isNullOrEmpty() || find("child_count_text", row) != null)
    /** The compact view has the number behind the name. */
    private fun count(row: AccessibilityNodeInfo) = find("child_count_text", row)?.text?.toString()?.toIntOrNull() ?: Regex("\\((\\d+)\\)$").find(find("title", row)?.text ?: "")?.groupValues?.get(1)?.toIntOrNull()
    private fun name(row: AccessibilityNodeInfo) = find("title", row)?.text?.toString()
    private fun reading(row: AccessibilityNodeInfo) = name(row)?.replace(Regex(" \\(\\d+\\)$"), "") in later
    private fun counts() = rows().values.filter { folder(it) && !reading(it) }.sumOf { count(it) ?: 0 }

    /** The row at [i], scrolled to if need be. Null past the end, and for what isn't there any more. */
    private suspend fun seek(i: Int): AccessibilityNodeInfo? {
        for (n in 0..400) {
            val r = rows().ifEmpty { until(1500) { rows().takeIf { it.isNotEmpty() } } ?: return null }
            r[i]?.let { return it }
            val way = if (i > r.keys.max()) AccessibilityNodeInfo.ACTION_SCROLL_FORWARD else if (i < r.keys.min()) AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD else return null
            if (list?.performAction(way) != true) return null
            until(900) { rows().takeIf { it.keys != r.keys } }; delay(60)
        }
        return null
    }

    /** Opens a folder, and answers with its name as it is at the top. */
    private suspend fun enter(s: Step, above: String?, many: Int): String {
        // Chrome may have put something above the rows, or taken it away, since they were counted.
        val at = intArrayOf(0, 1, -1, 2, -2).firstOrNull { d -> s.row + d >= 0 && seek(s.row + d)?.let { name(it) == s.name && folder(it, true) } == true } ?: throw Lost("folder not there")
        (seek(s.row + at) ?: throw Lost("folder not there")).tap(); delay(250)
        val real = until { title?.takeIf { (it != above || s.name.startsWith(it)) && arrow != null } } ?: throw Lost("folder didn't open")
        if (real == above) delay(700)
        if (many > 0) until(3000) { list?.collectionInfo?.rowCount?.takeIf { it >= many } }
        delay(200); return real
    }

    /** Reads the folder on screen into [out], which fills up as it goes, so that what there is survives being stopped. */
    private suspend fun read(out: MutableList<Node>, path: List<Step>, above: String?) {
        var i = 0; var tries = 0
        while (true) {
            try {
                val size = until { list?.collectionInfo?.rowCount } ?: throw Lost("no list"); if (i >= size) return
                row(i, out, path, above, tries == 2); i++; tries = 0
            } catch (e: Lost) { note(e.at); if (++tries == 3) { missed++; i++; tries = 0; if (++stuck == 4) throw Gone() }; recover(path) }
        }
    }

    private suspend fun row(i: Int, out: MutableList<Node>, path: List<Step>, above: String?, last: Boolean) {
        // Chrome counts a row or two that it doesn't show. Should one that matters be skipped here, the folder's own count tells.
        val row = seek(i) ?: run { delay(250); seek(i) } ?: if (list == null) throw Lost("no row") else return; val name = name(row) ?: return; val more = find("more", row)
        if (!row.isClickable && more == null || path.isEmpty() && reading(row)) return
        val dir = folder(row)
        // Chrome's own folders can't be edited. Should the row itself not tell, what there is to edit does.
        if (!dir && more != null) {
            val (said, url) = edited(name, more, !find("description", row)?.text.isNullOrBlank(), last)
            if (url != null) { count++; stuck = 0; if (url.startsWith("http://") || url.startsWith("https://")) out += Node(said, url) else left++; tell(); return }
        }
        val many = if (dir) count(row) else null; val step = Step(i, name); val real = enter(step, above, many ?: 0)
        val inside = ArrayList<Node>(); val at = out.size; val before = count; val skipped = missed; out += Node(real)
        try { read(inside, path + step, real) } finally { out[at] = Node(real, children = inside.toList()) }
        // Everything Chrome counts in there was either read or noted as missing, or else there is more missing.
        if (many != null) { val short = many - (count - before) - (missed - skipped); if (short > 0) { missed += short; note("$short fewer than Chrome counts") } }
        // It has been read, so finding the way back is no reason to read it again.
        try {
            (arrow ?: throw Lost("no way back")).tap(); delay(250)
            until { list?.takeIf { if (above == null) arrow == null else title == above } } ?: throw Lost("didn't go back"); if (real == above) delay(700); delay(150)
        } catch (e: Lost) { note(e.at); recover(path) }
    }

    /** What is in the boxes of Chrome's page for editing: the name, and the address, which folders have none of. */
    private fun boxes(): Pair<String, String?>? {
        find("title_text")?.field()?.let { return it to find("url_text")?.field() }
        if (list != null) return null
        val all = ArrayList<String>(); fun walk(n: AccessibilityNodeInfo) { if (n.isEditable) n.field()?.let { all += it } else n.kids().forEach(::walk) }; root?.let(::walk)
        return if (all.size == 2 && Regex("^[a-zA-Z][a-zA-Z0-9+.-]*:.+").matches(all[1])) all[0] to all[1] else null
    }
    private fun same(a: String, b: String) = a.replace(blank, " ").trim() == b.replace(blank, " ").trim()

    /** The name and address of the bookmark behind [more], from the page Chrome has for editing it. Nothing there is changed. No address means it's a folder. */
    private suspend fun edited(name: String, more: AccessibilityNodeInfo, site: Boolean, last: Boolean): Pair<String, String?> {
        more.tap(); val m = until(3000) { find("menu_list") } ?: throw Lost("row's menu didn't open")
        // Deleting is in the same menu: only what surely says Edit is tapped.
        (m.kids().firstOrNull { find("menu_item_text", it)?.text?.toString()?.trim() in edit } ?: throw Lost("no Edit in the menu")).tap()
        val end = System.currentTimeMillis() + 5000; var got: Pair<String, String?>? = null; var since = 0L
        while (System.currentTimeMillis() < end) {
            val g = boxes(); if (g != null && since == 0L) since = System.currentTimeMillis(); if (g != null) got = g
            if (g != null && same(g.first, name) && (!g.second.isNullOrEmpty() || !site && System.currentTimeMillis() - since > 1200)) break
            delay(35)
        }
        if (got == null) throw Lost("edit page not readable")
        // With the keyboard up, the first step back only closes that.
        for (n in 0..2) { performGlobalAction(GLOBAL_ACTION_BACK); if (until(2500) { list } != null) break; if (boxes() == null) break }
        until(3000) { list } ?: throw Lost("edit page didn't close")
        if (!same(got.first, name) && !last) throw Lost("edit page has another name")
        if (site && got.second.isNullOrEmpty()) throw Lost("no address on the edit page")
        return (if (same(got.first, name)) name else got.first) to got.second?.takeIf { it.isNotEmpty() }
    }

    /** All that Chrome has for an English text, in every language, as it may be set to another than the phone. Its own names for them aren't in the finished app. */
    private fun chromeWords(english: String): Set<String> {
        val out = hashSetOf(english)
        runCatching {
            val c = createPackageContext(CHROME, 0); fun of(l: Locale) = c.createConfigurationContext(Configuration(c.resources.configuration).apply { setLocale(l) }).resources
            val r = of(Locale.US); val type = (1..40).first { t -> runCatching { r.getResourceTypeName(0x7f000000 or (t shl 16)) }.getOrNull() == "string" }; val ids = ArrayList<Int>(); var gaps = 0
            for (n in 0..0xffff) { val id = 0x7f000000 or (type shl 16) or n; try { if (r.getString(id) == english) ids += id; gaps = 0 } catch (_: Resources.NotFoundException) { if (++gaps > 500) break } }
            for (l in r.assets.locales.orEmpty().toSet() + Locale.getDefault().toLanguageTag()) { val t = of(Locale.forLanguageTag(l)); for (id in ids) out += t.getString(id) }
        }
        return out
    }

    // ---- what it says meanwhile ----

    private fun tell() { words?.text = if (count == 0) "Copying your bookmarks\u2026" else if (total >= count) "Copied $count of $total" else "Copied $count" }

    private fun show() {
        val d = resources.displayMetrics.density; fun px(v: Int) = (v * d).toInt()
        val say = TextView(this).apply { setTextColor(Color.WHITE); textSize = 15f; text = "Copying your bookmarks\u2026" }
        val stop = TextView(this).apply { setTextColor(0xFF8AB4FF.toInt()); textSize = 15f; text = "Stop"; setPadding(px(22), px(14), px(20), px(14)); setOnClickListener { job?.cancel() } }
        val v = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL; setPadding(px(22), 0, 0, 0); background = GradientDrawable().apply { cornerRadius = 28 * d; setColor(0xF01C1C1E.toInt()) }; addView(say); addView(stop) }
        val at = WindowManager.LayoutParams(WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY, WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON, PixelFormat.TRANSLUCENT)
        at.gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL; at.y = px(40)
        runCatching { getSystemService(WindowManager::class.java).addView(v, at) }.onSuccess { pill = v; words = say }
    }
    private fun hide() { pill?.let { runCatching { getSystemService(WindowManager::class.java).removeView(it) } }; pill = null; words = null }
}

private val blank = Regex("\\s+")
