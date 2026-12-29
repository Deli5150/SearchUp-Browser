package app.mobilebrowser.web

import android.content.*
import android.content.pm.*
import android.graphics.*
import android.graphics.drawable.Icon
import android.net.Uri
import androidx.compose.runtime.*
import app.mobilebrowser.SiteActivity
import app.mobilebrowser.core.*
import kotlinx.coroutines.*
import org.json.JSONObject
import java.io.File

/** An installed website that is running, in a window of its own. Pages it opened lie on top of its own page. */
class SiteApp(val id: String, val site: Site) {
    val stack = mutableStateListOf<Page>()
    val top: Page? get() = stack.lastOrNull()
    /** Whether its window is on screen. */
    var shown by mutableStateOf(false)
    var menu by mutableStateOf(false)
}

/** What can be installed, and how it would look. */
class Offer(val site: Site, val art: Bitmap?, val maskable: Boolean, val known: Boolean)

/** Puts websites on the home screen. The home screen is the only list of them there is: take the icon off and the app is gone. */
class Installer(private val app: Context) {
    private val shortcuts = app.getSystemService(ShortcutManager::class.java)
    private val shelf = File(app.filesDir, "apps")

    val possible get() = shortcuts.isRequestPinShortcutSupported
    private fun pinned() = runCatching { shortcuts.getShortcuts(ShortcutManager.FLAG_MATCH_PINNED) }.getOrDefault(emptyList()).filter { it.id.startsWith(MARK) }

    /** The way into the app [url] belongs to, if it was installed. */
    fun find(url: String): Intent? = pinned().mapNotNull { it.intent }.filter { siteOf(it)?.holds(url) == true }.maxByOrNull { siteOf(it)!!.scope.length }

    suspend fun look(p: Page, script: String): Offer {
        val page = p.url; val host = hostOf(page).orEmpty()
        val o = runCatching { JSONObject(p.run(script)!!) }.getOrDefault(JSONObject())
        fun part(n: String) = if (o.isNull(n)) null else o.optString(n).ifBlank { null }
        // Sites are only asked for things the way the page itself was reached, never less safely.
        fun fair(u: String) = u.startsWith("https://") || page.startsWith("http://") && u.startsWith("http://") && hostOf(u) == host
        val at = part("manifest")?.takeIf(::fair)
        val m = at?.let { withContext(Dispatchers.IO) { runCatching { Icons.text(it) }.getOrNull() } }?.let { readManifest(it, at, page) }
        val name = m?.site?.name?.ifEmpty { null } ?: shortName(part("name"), p.title, host)
        var art: Bitmap? = null; var maskable = false
        withContext(Dispatchers.IO) {
            for (a in m?.art.orEmpty().filter { fair(it.url) }.take(4)) { art = Icons.picture(a.url)?.takeIf { it.width >= 48 }; if (art != null) { maskable = a.maskable; break } }
            if (art == null) art = iconAddresses(page, part("icons").orEmpty()).filter(::fair).firstNotNullOfOrNull { Icons.picture(it) }
        }
        return Offer(m?.site?.copy(name = name) ?: Site(name, page), art ?: Icons.get(app, host), maskable, m != null)
    }

    /** Asks the home screen for a place. Android shows its own question; [done] follows if the answer is yes. */
    fun install(s: Site, icon: Bitmap, done: () -> Unit): Boolean = runCatching {
        val kept = pinned().map { it.id.removePrefix(MARK) }.toSet() + s.id
        shelf.mkdirs(); shelf.listFiles()?.forEach { if (it.name.removeSuffix(".png") !in kept) it.delete() }
        File(shelf, "${s.id}.png").outputStream().use { rounded(icon).compress(Bitmap.CompressFormat.PNG, 100, it) }
        val i = ShortcutInfo.Builder(app, MARK + s.id).setShortLabel(s.name).setLongLabel(s.name).setIcon(Icon.createWithAdaptiveBitmap(icon)).setIntent(intent(s)).build()
        val action = "app.mobilebrowser.INSTALLED"
        val heard = object : BroadcastReceiver() { override fun onReceive(c: Context, i: Intent) { app.unregisterReceiver(this); done() } }
        androidx.core.content.ContextCompat.registerReceiver(app, heard, IntentFilter(action), androidx.core.content.ContextCompat.RECEIVER_NOT_EXPORTED)
        shortcuts.requestPinShortcut(i, android.app.PendingIntent.getBroadcast(app, 0, Intent(action).setPackage(app.packageName), android.app.PendingIntent.FLAG_IMMUTABLE or android.app.PendingIntent.FLAG_UPDATE_CURRENT).intentSender)
    }.getOrDefault(false)

    fun badge(id: String): Bitmap? = File(shelf, "$id.png").takeIf { it.exists() }?.let { BitmapFactory.decodeFile(it.path) }

    /** The address in it is what tells one app's window from another's. */
    private fun intent(s: Site) = Intent(Intent.ACTION_VIEW, Uri.parse("$SCHEME://${s.id}"), app, SiteActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        .putExtra("name", s.name).putExtra("start", s.start).putExtra("scope", s.scope).putExtra("background", s.background).putExtra("full", s.full).putExtra("turn", s.turn)

    companion object {
        private const val MARK = "site-"; private const val SCHEME = "mbapp"
        fun siteOf(i: Intent): Site? = i.getStringExtra("start")?.takeIf { hostOf(it) != null }?.let { Site(i.getStringExtra("name").orEmpty(), it, i.getStringExtra("scope") ?: "/", i.getIntExtra("background", 0), i.getBooleanExtra("full", false), i.getStringExtra("turn").orEmpty()) }

        private const val FULL = 432; private const val SEEN = 288
        /**
         * An icon the home screen can cut to its own shape. Only the middle two thirds are ever seen. Pictures made for this fill
         * them; others that are filled to the corners nearly do; the rest stand on white.
         */
        fun icon(art: Bitmap?, maskable: Boolean, name: String, hue: Int): Bitmap {
            val b = Bitmap.createBitmap(FULL, FULL, Bitmap.Config.ARGB_8888); val c = Canvas(b); val mid = FULL / 2f
            if (art == null) {
                c.drawColor(hue)
                val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = if (whiteOn(hue)) Color.WHITE else Color.BLACK; textSize = 150f; textAlign = Paint.Align.CENTER; typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD) }
                val s = name.trim().take(1).uppercase().ifEmpty { "·" }; c.drawText(s, mid, mid - (p.ascent() + p.descent()) / 2, p)
                return b
            }
            val w = art.width; val h = art.height; val corners = listOf(art.getPixel(0, 0), art.getPixel(w - 1, 0), art.getPixel(0, h - 1), art.getPixel(w - 1, h - 1))
            val solid = corners.all { Color.alpha(it) > 250 }; val edge = art.getPixel(w / 2, 0).takeIf { Color.alpha(it) > 250 } ?: Color.WHITE
            c.drawColor(if (maskable || solid) (if (solid) corners[0] else edge) else Color.WHITE)
            val alike = solid && corners.all { x -> listOf(16, 8, 0).all { kotlin.math.abs((x shr it and 255) - (corners[0] shr it and 255)) < 12 } }
            // Small ones stay small: blown up they would only be a blur.
            val side = when { maskable || solid && !alike -> SEEN.toFloat(); alike -> SEEN * 0.8f; else -> SEEN * 0.62f }.coerceAtMost(maxOf(w, h) * 3.2f)
            val k = side / maxOf(w, h)
            c.drawBitmap(art, null, RectF(mid - w * k / 2, mid - h * k / 2, mid + w * k / 2, mid + h * k / 2), Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG))
            return b
        }
        /** The part that is seen, as a round picture for the recent apps. */
        fun rounded(icon: Bitmap, side: Int = 192): Bitmap {
            val b = Bitmap.createBitmap(side, side, Bitmap.Config.ARGB_8888); val at = (FULL - SEEN) / 2
            val s = BitmapShader(icon, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply { setLocalMatrix(Matrix().apply { setTranslate(-at.toFloat(), -at.toFloat()); postScale(side / SEEN.toFloat(), side / SEEN.toFloat()) }) }
            Canvas(b).drawCircle(side / 2f, side / 2f, side / 2f, Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply { shader = s })
            return b
        }
    }
}
