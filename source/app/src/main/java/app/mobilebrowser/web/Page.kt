package app.mobilebrowser.web

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.view.MotionEvent
import android.webkit.*
import androidx.compose.runtime.*
import kotlinx.coroutines.suspendCancellableCoroutine
import org.json.JSONObject
import org.json.JSONTokener
import kotlin.coroutines.resume
import kotlin.math.abs

data class Media(val playing: Boolean, val rate: Float, val video: Boolean)
data class LogLine(val level: String, val text: String, val where: String)
data class Failure(val url: String, val title: String, val detail: String, val insecure: String? = null, val blockedHost: String? = null)

/** The live half of a tab: its web view plus whatever the interface shows about it. */
class Page(val tabId: String, val private: Boolean, val view: TouchWebView, val app: SiteApp? = null) {
    /** Only being peeked at. Nobody asked for more, so it asks for nothing itself and leaves no trace in the history. */
    val glance = tabId.startsWith(PEEK)
    companion object { const val PEEK = "peek:" }

    var url by mutableStateOf("")
    var title by mutableStateOf("")
    var progress by mutableIntStateOf(100)
    /** False until the page has something to show. Until then the app's own backdrop covers the empty web view. */
    var ready by mutableStateOf(false)
    var canBack by mutableStateOf(false)
    var canForward by mutableStateOf(false)
    var icon by mutableStateOf<Bitmap?>(null)
    var bar by mutableIntStateOf(0)
    /** The page keeps a bar of its own along the bottom. */
    var foot by mutableStateOf(false)
    /** A game: most of the page is one canvas, which keeps moving by itself. The app then keeps out of its way. */
    var game by mutableStateOf(false)
    private var steady = 0; private var drawnThen = 0; private var lookedAt = 0L
    /** [canvas]: one fills most of the page now. */
    fun play(canvas: Boolean) {
        val t = android.os.SystemClock.uptimeMillis(); val past = t - lookedAt
        if (!canvas) { game = false; steady = 0 }
        if (past < 1500) return
        // A map moves as well, but only when touched.
        if (canvas && !game) { steady = if (past < 12_000 && (view.drawn - drawnThen) * 1000L / past >= 8 && view.touchedAt < lookedAt) steady + 1 else 0; if (steady >= 2) game = true }
        drawnThen = view.drawn; lookedAt = t
    }
    /** How many looks in a row found that bar gone. Some hide for a moment, and the page shouldn't jump for that. */
    var footless = 0
    /** Colour of the page where the floating buttons sit. */
    var under by mutableIntStateOf(android.graphics.Color.WHITE)
    /** True when the tab shows a bare file, such as a picture, instead of a web page. */
    var file by mutableStateOf(false)
    var media by mutableStateOf<Media?>(null)
    /** How many looks in a row found nothing to play. Between two songs there is a moment without either. */
    var silent = 0
    /** What shows the article while Reader lies over the page. */
    var reader: android.webkit.WebView? = null
    var article by mutableStateOf(false)
    var dirty by mutableStateOf(false)
    var failure by mutableStateOf<Failure?>(null)
    /** The language the page says it is in. */
    var lang by mutableStateOf("")
    /** Language the page is being shown in, or null for the original. */
    var translated by mutableStateOf<String?>(null)
    var translation: kotlinx.coroutines.Job? = null
    var blocked by mutableIntStateOf(0)
    var collapsed by mutableStateOf(false)
    /** How far the page is pulled down to load it again; 1 is far enough. */
    val pull = mutableFloatStateOf(0f)
    /** A pull has just set this page loading again. */
    var refreshing by mutableStateOf(false)
    val log = mutableStateListOf<LogLine>()

    // Read from the network thread, so these are plain volatiles rather than Compose state.
    @Volatile var host: String? = null
    @Volatile var blocking = true
    @Volatile var unblockedOnce = false
    /** Host of the page now loading, known a moment before the main thread hears of it. */
    @Volatile var docHost: String? = null
    /** Host of the page that opened this one as a pop-up, until it has shown something. */
    @Volatile var opener: String? = null
    var shield = emptyList<androidx.webkit.ScriptHandler>(); @Volatile var shieldFor = ""; @Volatile var rearm: Pair<Runnable, String?>? = null
    /** True when the blocking rules changed while this page was out of sight. */
    var stale = false
    /** Addresses of frames and pictures that were stopped, so the gaps they leave can be closed. */
    val stopped: MutableSet<String> = java.util.Collections.synchronizedSet(LinkedHashSet())
    var used = System.currentTimeMillis()
    /** Closed or unloaded: its web view must not be touched any more. */
    var gone = false

    suspend fun run(script: String, vararg args: Any?): String? {
        val call = args.joinToString(",") { if (it is String) JSONObject.quote(it) else it.toString() }
        return suspendCancellableCoroutine { k ->
            view.evaluateJavascript("($script)($call)") { r ->
                if (k.isActive) k.resume(runCatching { JSONTokener(r).nextValue() as? String }.getOrNull())
            }
        }
    }
}

/**
 * Android may end the process that draws pages at any time, mostly to free memory. It then ends the whole app too, unless every
 * single web view, also one that shows nothing yet, answers that it copes. So no web view may ever be without one of these.
 */
open class SafeClient(private val gone: (WebView) -> Unit = {}) : WebViewClient() {
    override fun onRenderProcessGone(v: WebView, d: RenderProcessGoneDetail): Boolean { gone(v); return true }
}

/** Adds the whole-page gestures: pinch in to fold the page away, pull down from the top to refresh, and an optional sideways swipe for history. */
@SuppressLint("ViewConstructor")
class TouchWebView(ctx: Context) : WebView(ctx) {
    init { webViewClient = SafeClient() }
    /** How far the fingers have closed, 1 down to 0. The flag is true once they lift. */
    var onPinch: (Float, Boolean) -> Unit = { _, _ -> }
    var onSwipe: (Int) -> Unit = {}
    var onScroll: (Int, Boolean) -> Unit = { _, _ -> }
    /** How many pictures it has shown, and when it was last touched. */
    var drawn = 0; private set
    var touchedAt = 0L; private set
    override fun onDraw(c: android.graphics.Canvas) { drawn++; super.onDraw(c) }
    var swipe = false
    /** How far the page is pulled down, 1 being far enough. The flag is true once the finger lifts. */
    var onPull: (Float, Boolean) -> Unit = { _, _ -> }
    var pullable = false
    /** Null when this touch can't become a pull; false while it still might; true once it is one. */
    private var pulling: Boolean? = null
    private var pullFrom = 0f; private var pullAt = 0L; private var pulled = 0f
    /** The lowest the finger has been in this pull, which is where the page thinks it still is; and how far off the page is about that once the pull is over. */
    private var lowest = 0f; private var shift = 0f
    var fingerX = 0f; private set
    var fingerY = 0f; private set
    /** Where the page stood when a finger last touched it; null when nothing has touched it since the buttons were asked back. */
    var heldAt: Int? = null
    private var pinchable = false
    private var folding = false; private var taken = false
    private var apart = 0f; private var start = 0f
    private var x0 = 0f; private var y0 = 0f
    private var sideways = false; private var multi = false
    /** The two fingers down now are zooming, and when the last such pair let go. */
    private var zooming = false; private var zoomedAt = 0L

    private fun span(e: MotionEvent) = kotlin.math.hypot(e.getX(0) - e.getX(1), e.getY(0) - e.getY(1))

    /** Follows two closing fingers. True once the gesture is the fold's, so the page under it holds still. */
    @Suppress("DEPRECATION")
    private fun pinch(e: MotionEvent): Boolean {
        if (zooming && (e.actionMasked == MotionEvent.ACTION_POINTER_UP || e.actionMasked == MotionEvent.ACTION_CANCEL)) { zooming = false; zoomedAt = e.eventTime }
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> { zooming = false; folding = false; taken = false; pinchable = false }
            MotionEvent.ACTION_POINTER_DOWN -> if (e.pointerCount == 2) {
                // While there is any zoom to undo, closing fingers undo it. That often takes one pinch too many, which isn't meant for the fold either.
                zooming = canZoomOut(); pinchable = !zooming && e.eventTime - zoomedAt > 1000; apart = span(e)
            } else if (!folding) pinchable = false
            MotionEvent.ACTION_MOVE -> if (e.pointerCount >= 2 && pinchable) {
                val now = span(e)
                if (!folding && now > apart * 1.06f) { pinchable = false; zooming = true }
                else if (!folding && now < apart * 0.93f && apart - now > 14 * resources.displayMetrics.density) {
                    folding = true; taken = true; start = now
                    MotionEvent.obtain(e).let { it.action = MotionEvent.ACTION_CANCEL; super.onTouchEvent(it); it.recycle() }
                }
                if (folding) onPinch(now / start, false)
            }
            // One finger always leaves a moment before the other; the first to go ends it.
            MotionEvent.ACTION_POINTER_UP -> if (folding && e.pointerCount == 2) { folding = false; pinchable = false; onPinch(span(e) / start, true) } else if (!folding) pinchable = false
            MotionEvent.ACTION_UP -> if (folding) { folding = false; onPinch(1f, true) }
            MotionEvent.ACTION_CANCEL -> if (folding) { folding = false; onPinch(1f, true) }
        }
        return taken
    }

    /** The keyboard has been on a field of this page. */
    var edited = false
    override fun onCreateInputConnection(out: android.view.inputmethod.EditorInfo): android.view.inputmethod.InputConnection? = super.onCreateInputConnection(out).also { if (it != null) edited = true }

    /**
     * Pulling down to refresh. It takes a touch that starts with the page already at its top, goes straight down, and that nothing
     * in the page wants: see [onOverScrolled]. It also takes a good part of the screen and a moment, so a flick to the top is no pull.
     */
    private fun pull(e: MotionEvent) {
        fingerX = e.x; fingerY = e.y
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                endPull(false); shift = 0f; pulling = if (pullable && scrollY == 0) false else null
                // A site that says it handles this itself, or wants none of it, is left alone.
                if (pulling != null) evaluateJavascript("[document.documentElement,document.body].every(e=>!e||getComputedStyle(e).overscrollBehaviorY=='auto')") { if (it == "false") endPull(false) }
            }
            MotionEvent.ACTION_POINTER_DOWN, MotionEvent.ACTION_CANCEL -> endPull(false)
            MotionEvent.ACTION_MOVE -> follow()
            MotionEvent.ACTION_UP -> endPull(pulled >= 1f)
        }
    }

    private val again = Runnable { follow() }
    private fun follow() {
        if (pulling != true) return
        val d = resources.displayMetrics.density
        // Only going back up past where it began gives the pull up. The page can then be scrolled from there.
        if (fingerY < pullFrom - 16 * d) return endPull(false)
        removeCallbacks(again)
        val need = minOf(230 * d, height * 0.45f).coerceAtLeast(1f)
        val far = ((fingerY - pullFrom) / need).coerceIn(0f, 1.6f); val left = 350 - (android.os.SystemClock.uptimeMillis() - pullAt)
        // Until the moment has passed it stops just short of being enough. A finger that then holds still sends nothing, so look again.
        val now = if (left > 0) minOf(far, 0.97f) else far
        if (left > 0 && far >= 1f) postDelayed(again, left)
        if (now >= 1f && pulled < 1f) performHapticFeedback(android.view.HapticFeedbackConstants.CONTEXT_CLICK)
        pulled = now; onPull(now, false)
    }

    private fun endPull(go: Boolean) { removeCallbacks(again); val was = pulling == true; pulling = null; if (was) { shift = lowest - fingerY; onPull(if (go) 1f else 0f, true) }; pulled = 0f }

    /** Called with what is left of a scroll once the page, and every list or map in it, has taken its share. */
    override fun onOverScrolled(x: Int, y: Int, endX: Boolean, endY: Boolean) {
        super.onOverScrolled(x, y, endX, endY)
        if (pulling != false || !endY || y > 0 || scrollY > 0) return
        val down = fingerY - y0
        if (down > 0 && down > 1.7f * abs(fingerX - x0)) { pulling = true; pullFrom = fingerY; lowest = fingerY; pullAt = android.os.SystemClock.uptimeMillis() }
        else if (abs(fingerX - x0) > 24 * resources.displayMetrics.density) pulling = null
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        touchedAt = e.eventTime
        if (e.actionMasked == MotionEvent.ACTION_DOWN) { x0 = e.x; y0 = e.y }
        pull(e)
        if (pinch(e)) return true
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                heldAt = null; multi = false; sideways = false
                // Leave carousels, maps and sliders alone: only swipe when nothing under the finger scrolls sideways.
                if (swipe && width > 0) evaluateJavascript(
                    "(function(x,y){for(let e=document.elementFromPoint(x*innerWidth,y*innerHeight);e;e=e.parentElement){const s=getComputedStyle(e);" +
                        "if((e.scrollWidth>e.clientWidth+4&&/auto|scroll/.test(s.overflowX))||/CANVAS|INPUT|VIDEO/.test(e.tagName)||/none|pan-y/.test(s.touchAction))return false}" +
                        "return document.documentElement.scrollWidth<=innerWidth+4})(${x0 / width},${y0 / height})"
                ) { sideways = it == "true" }
            }
            // A tap isn't a scroll, and neither is a page that jumps because of one.
            MotionEvent.ACTION_MOVE -> if (heldAt == null && abs(e.y - y0) > 24 * resources.displayMetrics.density / 2.6f) heldAt = scrollY
            MotionEvent.ACTION_POINTER_DOWN -> multi = true
            MotionEvent.ACTION_UP -> {
                val dx = e.x - x0
                if (swipe && sideways && !multi && abs(dx) > width * 0.28f && abs(dx) > 3 * abs(e.y - y0)) onSwipe(if (dx > 0) -1 else 1)
            }
        }
        // No finger is ever quite still. The page isn't told when one in a pull goes back up a little, or it would scroll.
        val held = pulling == true && e.actionMasked == MotionEvent.ACTION_MOVE
        if (held) { if (e.y <= lowest) return true; lowest = e.y } else if (shift == 0f) return super.onTouchEvent(e)
        val told = MotionEvent.obtainNoHistory(e); if (!held) told.offsetLocation(0f, shift)
        return super.onTouchEvent(told).also { told.recycle() }
    }

    override fun onScrollChanged(l: Int, t: Int, oldl: Int, oldt: Int) {
        super.onScrollChanged(l, t, oldl, oldt)
        @Suppress("DEPRECATION")
        val end = contentHeight * scale - height - t < 24
        onScroll(t - oldt, end)
    }
}
