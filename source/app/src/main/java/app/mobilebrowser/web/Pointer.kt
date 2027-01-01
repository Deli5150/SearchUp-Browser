package app.mobilebrowser.web

import android.content.Context
import android.graphics.*
import android.graphics.drawable.Drawable
import android.media.AudioManager
import android.os.*
import android.view.*
import android.view.inspector.WindowInspector
import androidx.activity.*
import app.mobilebrowser.core.*
import java.util.WeakHashMap
import kotlin.math.*

/**
 * Browsing with a game controller: one stick moves a pointer, the other scrolls, and the buttons do what the settings say. While it is on,
 * pages don't hear the controller. Clicks are sent as touches, which every site and all of the app understand, to whichever of the app's windows is in front.
 */
class Pointer(private val b: Browser) {
    private val main = Handler(Looper.getMainLooper())
    private val dp = b.app.resources.displayMetrics.density
    val on get() = b.prefs.padBrowse && b.pads.name != null && b.floating == null

    private var x = -1f; private var y = -1f
    private val left = FloatArray(2); private val right = FloatArray(2)
    /** What is held down, and by which of the ways a controller can report it: many send a trigger both as a key and as an axis. */
    private val held = HashMap<String, MutableSet<Int>>()
    /** Buttons that were pressed as this, for when a choice or the mode changes before they are let go. */
    private val doing = HashMap<String, String>()

    // What comes in.

    private fun button(code: Int) = when (code) {
        KeyEvent.KEYCODE_BUTTON_A -> "a"; KeyEvent.KEYCODE_BUTTON_B -> "b"; KeyEvent.KEYCODE_BUTTON_X -> "x"; KeyEvent.KEYCODE_BUTTON_Y -> "y"
        KeyEvent.KEYCODE_BUTTON_L1 -> "l1"; KeyEvent.KEYCODE_BUTTON_R1 -> "r1"; KeyEvent.KEYCODE_BUTTON_L2 -> "l2"; KeyEvent.KEYCODE_BUTTON_R2 -> "r2"
        KeyEvent.KEYCODE_BUTTON_THUMBL -> "l3"; KeyEvent.KEYCODE_BUTTON_THUMBR -> "r3"; KeyEvent.KEYCODE_BUTTON_START -> "start"; KeyEvent.KEYCODE_BUTTON_SELECT -> "select"
        KeyEvent.KEYCODE_DPAD_UP -> "up"; KeyEvent.KEYCODE_DPAD_DOWN -> "down"; KeyEvent.KEYCODE_DPAD_LEFT -> "left"; KeyEvent.KEYCODE_DPAD_RIGHT -> "right"
        else -> null
    }

    /** Start and Select, whichever of them are down, in either mode. */
    private val both = HashSet<String>(); private var swapped = false
    private val swap = Runnable { swapped = true; doing.keys.removeAll(COMBO); val to = !b.prefs.padBrowse; b.padMode(to); if (!b.prefs.padTag) b.say(if (to) "Controller: Browse" else "Controller: Gamepad") }
    private fun combo(id: String, e: KeyEvent) {
        if (id !in COMBO || e.repeatCount > 0) return
        if (e.action == KeyEvent.ACTION_DOWN) { if (both.isEmpty()) swapped = false; both += id; if (both.size == 2 && b.prefs.padCombo && b.floating == null) main.postDelayed(swap, 800) }
        else { both -= id; main.removeCallbacks(swap) }
    }
    /** What a page last heard of the sticks. Once the controller browses it hears no more, so it is told that they were let go. */
    private var told: MotionEvent? = null
    fun letGo() {
        val e = told ?: return; told = null
        val p = MotionEvent.PointerProperties().also { e.getPointerProperties(0, it) }; val now = SystemClock.uptimeMillis()
        val n = MotionEvent.obtain(now, now, MotionEvent.ACTION_MOVE, 1, arrayOf(p), arrayOf(MotionEvent.PointerCoords()), 0, 0, 1f, 1f, e.deviceId, 0, e.source, 0)
        b.activity?.window?.superDispatchGenericMotionEvent(n); n.recycle(); e.recycle()
    }

    /** When a button was last used. Android makes a step back of a B that no page wanted, and doesn't say where it came from. */
    private var pressed = 0L
    /** Whether a step back right now is the controller's, and not a swipe. */
    val stepping get() = SystemClock.uptimeMillis() - pressed < 600

    /** True when the key was the controller's and has been dealt with. */
    fun key(e: KeyEvent): Boolean {
        val id = button(e.keyCode) ?: return false
        if (!b.pads.has(e.deviceId)) return false
        pressed = SystemClock.uptimeMillis(); combo(id, e)
        // Whoever heard it go down hears it come up, or a game would think it is still held.
        if (e.action == KeyEvent.ACTION_UP) { val mine = held[id]?.contains(KEY) == true; set(id, KEY, false); return mine }
        if (!on) return false
        if (e.repeatCount == 0) set(id, KEY, true)
        return true
    }

    fun motion(e: MotionEvent): Boolean {
        if (!e.isFromSource(InputDevice.SOURCE_JOYSTICK) || !b.pads.has(e.deviceId)) return false
        if (!on) { told?.recycle(); told = MotionEvent.obtain(e); return false }
        val d = e.device
        // The right stick is Z and RZ to Android. Some controllers keep those for the triggers and have it on RX and RY.
        val odd = d?.getMotionRange(MotionEvent.AXIS_RZ, InputDevice.SOURCE_JOYSTICK) == null || d.getMotionRange(MotionEvent.AXIS_Z, InputDevice.SOURCE_JOYSTICK) == null
        fun read(to: FloatArray, ax: Int, ay: Int) { val (u, v) = stick(e.getAxisValue(ax), e.getAxisValue(ay)); to[0] = u; to[1] = v }
        read(left, MotionEvent.AXIS_X, MotionEvent.AXIS_Y)
        if (odd) read(right, MotionEvent.AXIS_RX, MotionEvent.AXIS_RY) else read(right, MotionEvent.AXIS_Z, MotionEvent.AXIS_RZ)
        fun trigger(id: String, one: Int, two: Int) { val v = maxOf(e.getAxisValue(one), e.getAxisValue(two)); if (v > 0.5f) set(id, AXIS, true) else if (v < 0.3f) set(id, AXIS, false) }
        trigger("l2", MotionEvent.AXIS_LTRIGGER, MotionEvent.AXIS_BRAKE); trigger("r2", MotionEvent.AXIS_RTRIGGER, MotionEvent.AXIS_GAS)
        val hx = e.getAxisValue(MotionEvent.AXIS_HAT_X); val hy = e.getAxisValue(MotionEvent.AXIS_HAT_Y)
        set("left", AXIS, hx < -0.5f); set("right", AXIS, hx > 0.5f); set("up", AXIS, hy < -0.5f); set("down", AXIS, hy > 0.5f)
        if (moving()) run()
        return true
    }

    private fun set(id: String, way: Int, down: Boolean) {
        val s = held.getOrPut(id) { HashSet() }; val was = s.isNotEmpty()
        if (down) s += way else s -= way
        if (!was && s.isNotEmpty()) { val a = b.prefs.padDoes(id); doing[id] = a; if (!late(id, a)) press(a) } else if (was && s.isEmpty()) doing.remove(id)?.let { a -> if (!late(id, a)) release(a) else if (!swapped) press(a) }
    }

    /** Start and Select wait until they are let go, as they may be on their way to being held together. */
    private fun late(id: String, a: String) = id in COMBO && b.prefs.padCombo && a != "click" && a != "menu"

    /** Lets go of everything: the app went away, or the page gets the controller. */
    fun stop() {
        left.fill(0f); right.fill(0f); held.clear(); doing.clear(); both.clear(); main.removeCallbacks(long); main.removeCallbacks(swap)
        if (root != null) touch(MotionEvent.ACTION_CANCEL)
        clicks = 0; hide()
    }

    // What the buttons do.

    private var clicks = 0
    private fun press(a: String) {
        when (a) {
            "click" -> { show(); if (++clicks == 1 && root == null) touch(MotionEvent.ACTION_DOWN) }
            // A right click is a finger held still, so it brings up the same menus and sites hear of it as they do on any phone.
            "menu" -> { show(); if (root == null) { touch(MotionEvent.ACTION_DOWN); main.postDelayed(long, ViewConfiguration.getLongPressTimeout() + 300L) } }
            // After this key is through, as some of these take the window away that it came in by.
            else -> main.post { act(a) }
        }
    }
    private val long = Runnable { if (root != null) touch(MotionEvent.ACTION_UP) }
    private fun release(a: String) { if (a == "click" && clicks > 0 && --clicks == 0 && root != null) { main.removeCallbacks(long); touch(MotionEvent.ACTION_UP) } }

    private fun site() = b.front?.let { id -> b.pages.values.lastOrNull { it.app?.id == id }?.app }
    private fun act(a: String) {
        val s = site(); val page = if (s != null) s.top else b.page.takeIf { b.ui is Ui.Page }
        val sound = b.mediaPage()?.takeIf { it.media?.playing == true } ?: page ?: b.mediaPage()
        val audio by lazy { b.app.getSystemService(AudioManager::class.java) }
        fun volume(way: Int) = audio.adjustStreamVolume(AudioManager.STREAM_MUSIC, way, AudioManager.FLAG_SHOW_UI)
        when (a) {
            "back" -> back()
            "forward" -> if (page?.canForward == true) page.view.goForward()
            "reload" -> page?.let { b.reload(of = it) }
            "play" -> sound?.let { b.media(it, "toggle") }
            "rewind" -> sound?.let { b.media(it, "skip", -10) }
            "skip" -> sound?.let { b.media(it, "skip", 10) }
            "full" -> if (b.fullscreenIn(b.front) != null) b.leaveFullscreen() else page?.let { b.fullVideo(it) }
            "mute" -> volume(AudioManager.ADJUST_TOGGLE_MUTE)
            "louder" -> volume(AudioManager.ADJUST_RAISE)
            "quieter" -> volume(AudioManager.ADJUST_LOWER)
            "mode" -> b.padMode(false)
            // The rest is the browser's own, which an installed site has around it no more than its welcome has.
            else -> if (s == null && !b.saved.greet) aroundPages(a)
        }
    }
    private fun aroundPages(a: String) {
        val ui = b.ui
        if (a == "search" && ui is Ui.Search && front() === home()) return back()
        if (a == "bookmarks" && b.shelf == Shelf.Bookmarks) { b.shelf = null; return }
        if (b.fullscreenIn(null) != null) b.leaveFullscreen()
        // A menu or a sheet that is open would be left standing over what comes.
        if (front() !== home()) { back(); b.shelf = null }
        when (a) {
            "search" -> { b.shelf = null; if (ui is Ui.Page) b.search() else b.startSearch(b.inPrivate) }
            "bookmarks" -> { if (ui is Ui.Search) back(); b.shelf = Shelf.Bookmarks }
            "tabs" -> { b.shelf = null; if (ui is Ui.Tabs) b.current?.let { b.select(it.id) } else if (ui is Ui.Page) b.showTabs() else b.home() }
            "prev", "next" -> if (ui is Ui.Page && b.shelf == null) b.beside(if (a == "next") 1 else -1)
        }
    }

    private fun back() {
        pressed = SystemClock.uptimeMillis()
        val r = front() ?: return
        if (r.rootWindowInsets?.isVisible(WindowInsets.Type.ime()) == true) { r.windowInsetsController?.hide(WindowInsets.Type.ime()); return }
        // Menus are windows inside a window, and only know the key.
        val menu = (r.layoutParams as? WindowManager.LayoutParams)?.type in WindowManager.LayoutParams.FIRST_SUB_WINDOW..WindowManager.LayoutParams.LAST_SUB_WINDOW
        val way = if (menu) null else if (r === home()) (b.activity as? ComponentActivity)?.onBackPressedDispatcher else r.findViewTreeOnBackPressedDispatcherOwner()?.onBackPressedDispatcher
        if (way != null) way.onBackPressed()
        else for (k in intArrayOf(KeyEvent.ACTION_DOWN, KeyEvent.ACTION_UP)) r.dispatchKeyEvent(KeyEvent(k, if (menu) KeyEvent.KEYCODE_BACK else KeyEvent.KEYCODE_ESCAPE))
    }

    // Windows. Sheets, questions and menus each are one of their own, with the keyboard's and the controller's focus.

    private fun home(): View? = b.activity?.window?.decorView
    private fun roots() = WindowInspector.getGlobalWindowViews().filter { it.isAttachedToWindow && it.windowVisibility == View.VISIBLE }
    /** A small menu on screen, which takes clicks without ever having the focus. One beside it closes it. */
    var menu: View? = null
    private fun target(): View? = menu?.takeIf { it.isAttachedToWindow } ?: front()
    private fun front(): View? = roots().lastOrNull { it.hasWindowFocus() } ?: home()

    private val known = WeakHashMap<View, Boolean>()
    private val look = Runnable {
        val r = front(); if (r != null && r !== home() && r.hasWindowFocus() && known.put(r, true) == null) hook(r)
        if (shown) place()
    }
    /** A window has come or gone. It takes a moment to be ready. */
    fun windows() { if (b.pads.name != null) for (t in longArrayOf(0, 60, 180, 400)) main.postDelayed(look, t) }
    private fun windowIn(v: View): Window? = (v as? androidx.compose.ui.window.DialogWindowProvider)?.window ?: (v as? ViewGroup)?.let { g -> (0 until g.childCount).firstNotNullOfOrNull { windowIn(g.getChildAt(it)) } }
    /** The app's own sheets and questions are heard the way an activity is, whatever in them has the focus. */
    private inner class Ears(val to: Window.Callback) : Window.Callback by to {
        override fun dispatchKeyEvent(e: KeyEvent): Boolean { b.pads.heard(e); return key(e) || to.dispatchKeyEvent(e) }
        override fun dispatchGenericMotionEvent(e: MotionEvent): Boolean { b.pads.heard(e); return motion(e) || to.dispatchGenericMotionEvent(e) }
        override fun dispatchTouchEvent(e: MotionEvent): Boolean { if (!mine) hide(); return to.dispatchTouchEvent(e) }
        // These have a body of their own in Java, which would otherwise be used instead of what [to] does.
        override fun onProvideKeyboardShortcuts(l: MutableList<KeyboardShortcutGroup>?, m: Menu?, id: Int) = to.onProvideKeyboardShortcuts(l, m, id)
        override fun onPointerCaptureChanged(has: Boolean) = to.onPointerCaptureChanged(has)
    }
    /** Text menus, and the lists a web page brings up, only pass keys and sticks on to a view that has the focus, so there it is that view that listens. */
    private fun hook(r: View) {
        r.viewTreeObserver.addOnWindowFocusChangeListener { windows() }
        windowIn(r)?.let { w -> w.callback?.let { w.callback = Ears(it) }; return }
        fun bind() {
            // In one without a text field nothing has it, so the window itself takes it.
            val v = r.findFocus() ?: r.also { (it as? ViewGroup)?.descendantFocusability = ViewGroup.FOCUS_BEFORE_DESCENDANTS; it.isFocusableInTouchMode = true; it.requestFocus() }
            v.setOnKeyListener { _, _, e -> b.pads.heard(e); key(e) }; v.setOnGenericMotionListener { _, e -> b.pads.heard(e); motion(e) }
        }
        bind()
        r.viewTreeObserver.addOnGlobalFocusChangeListener { _, new -> if (new != null) bind() }
    }

    // Moving and scrolling, once for every picture the screen shows.

    private var last = 0L; private var running = false
    private fun part(role: String, to: FloatArray) { to.fill(0f); if (b.prefs.padLeft == role) { to[0] += left[0]; to[1] += left[1] }; if (b.prefs.padRight == role) { to[0] += right[0]; to[1] += right[1] } }
    private fun moving() = left.any { it != 0f } || right.any { it != 0f }
    private fun run() { if (!running) { running = true; last = 0; Choreographer.getInstance().postFrameCallback(frame) } }
    private val push = FloatArray(2)
    private val frame = object : Choreographer.FrameCallback {
        override fun doFrame(now: Long) {
            if (!on || !moving()) { running = false; return }
            val t = if (last == 0L) 1f / 120 else ((now - last) / 1e9f).coerceIn(0f, 0.05f); last = now
            part("mouse", push)
            if (push[0] != 0f || push[1] != 0f) { show(); val k = pointerSpeed(b.prefs.padPointer) * dp * t; x += push[0] * k; y += push[1] * k; clamp(); place(); if (root != null) { if (clicks > 0) touch(MotionEvent.ACTION_MOVE) } else hover(MotionEvent.ACTION_HOVER_MOVE) }
            part("scroll", push)
            // Straight up or down, unless it is clearly meant sideways.
            if (abs(push[1]) >= abs(push[0]) * 0.6f) push[0] = 0f else push[1] = 0f
            if (push[0] != 0f || push[1] != 0f) scroll(push[0], push[1], scrollSpeed(b.prefs.padScroll) * dp * t)
            Choreographer.getInstance().postFrameCallback(this)
        }
    }
    private fun clamp() { val h = home() ?: return; x = x.coerceIn(0f, h.width - 1f); y = y.coerceIn(0f, h.height - 1f) }

    private fun event(r: View, action: Int, mouse: Boolean, more: MotionEvent.PointerCoords.() -> Unit = {}): MotionEvent {
        val now = SystemClock.uptimeMillis(); if (action == MotionEvent.ACTION_DOWN) began = now
        val p = MotionEvent.PointerProperties().apply { id = 0; toolType = if (mouse) MotionEvent.TOOL_TYPE_MOUSE else MotionEvent.TOOL_TYPE_FINGER }
        val at = IntArray(2); r.getLocationOnScreen(at)
        val c = MotionEvent.PointerCoords().apply { x = this@Pointer.x; y = this@Pointer.y; pressure = if (mouse) 0f else 1f; size = 1f; more() }
        return MotionEvent.obtain(if (mouse) now else began, now, action, 1, arrayOf(p), arrayOf(c), 0, 0, 1f, 1f, 0, 0, if (mouse) InputDevice.SOURCE_MOUSE else InputDevice.SOURCE_TOUCHSCREEN, 0).apply { offsetLocation(-at[0].toFloat(), -at[1].toFloat()) }
    }
    private var began = 0L
    /** The window a click began in, which is told how it ends. */
    private var root: View? = null
    /** A touch of the pointer's, and none of a finger's. */
    var mine = false; private set
    private fun touch(action: Int) {
        val r = root ?: target() ?: return
        if (action == MotionEvent.ACTION_DOWN) { hover(MotionEvent.ACTION_HOVER_EXIT); root = r } else if (action != MotionEvent.ACTION_MOVE) root = null
        val e = event(r, action, false); mine = true
        try { if (r.isAttachedToWindow) r.dispatchTouchEvent(e) } finally { mine = false; e.recycle() }
        if (action != MotionEvent.ACTION_MOVE) place()
    }
    private fun hover(action: Int) { val r = target() ?: return; val e = event(r, action, true); r.dispatchGenericMotionEvent(e); e.recycle() }
    private fun scroll(dx: Float, dy: Float, far: Float) {
        val r = target() ?: return; if (x < 0) middle(); wheeled = SystemClock.uptimeMillis()
        // Counts as a finger's scroll, which folds the buttons away.
        if (r === home()) (site()?.top ?: b.page)?.view?.let { if (it.heldAt == null) it.heldAt = it.scrollY }
        val v = ViewConfiguration.get(r.context)
        fun send(middle: Boolean): Boolean {
            val e = event(r, MotionEvent.ACTION_SCROLL, true) {
                setAxisValue(MotionEvent.AXIS_VSCROLL, -dy * far / v.scaledVerticalScrollFactor); setAxisValue(MotionEvent.AXIS_HSCROLL, dx * far / v.scaledHorizontalScrollFactor)
                if (middle) { val at = IntArray(2); r.getLocationOnScreen(at); x = at[0] + r.width / 2f; y = at[1] + r.height / 2f }
            }
            return r.dispatchGenericMotionEvent(e).also { e.recycle() }
        }
        // Over a button there is nothing to scroll. The stick is still meant for the list or the page around it.
        if (!send(false)) send(true)
    }

    // The bubble. It is drawn on top of every window there is, so it seems to float above them all.

    private var shown = false; private val bubbles = WeakHashMap<View, Bubble>()
    private val rest = Runnable { if (root == null) hide() else show() }
    private fun middle() { val h = home() ?: return; x = h.width / 2f; y = h.height / 2f }
    private fun show() { b.pads.busy(); if (x < 0) middle(); clamp(); if (!shown) { shown = true; place() }; main.removeCallbacks(rest); main.postDelayed(rest, 5000) }
    fun hide() { if (shown && root == null) hover(MotionEvent.ACTION_HOVER_EXIT); shown = false; main.removeCallbacks(rest); for ((r, d) in bubbles) r.overlay.remove(d); bubbles.clear() }
    private fun place() {
        if (!shown) return
        for (r in roots()) {
            val d = bubbles.getOrPut(r) { Bubble(dp).also { r.overlay.add(it) } }
            val at = IntArray(2); r.getLocationOnScreen(at); d.put(x - at[0], y - at[1], root != null)
        }
    }

    companion object {
        private val COMBO = setOf("start", "select")
        private const val KEY = 0; private const val AXIS = 1
        /** When a stick last scrolled something. A sheet isn't pulled shut by that. */
        @Volatile var wheeled = 0L; private set
    }
}

/** The pointer: a small bubble of frosted glass, which gives a little when it is pressed. */
private class Bubble(private val dp: Float) : Drawable() {
    private val r = 17f * dp; private val room = ceil(r + 7 * dp).toInt()
    private var x = 0f; private var y = 0f; private var down = false
    private fun paint(f: Paint.() -> Unit) = Paint(Paint.ANTI_ALIAS_FLAG).apply(f)
    private val shade = paint { shader = RadialGradient(0f, 1.5f * dp, r + 5 * dp, intArrayOf(0, 0, 0x42000000, 0), floatArrayOf(0f, r / (r + 5 * dp) * 0.86f, r / (r + 5 * dp) * 0.97f, 1f), Shader.TileMode.CLAMP) }
    /** Milky, and thicker toward the edge like a real drop. */
    private val milk = paint { shader = RadialGradient(0f, -r * 0.15f, r * 1.12f, intArrayOf(0x66F6F9FF, 0x80EDF3FC.toInt(), 0xD9FFFFFF.toInt()), floatArrayOf(0f, 0.62f, 1f), Shader.TileMode.CLAMP) }
    private val gleam = paint { shader = LinearGradient(0f, -r, 0f, 0f, 0xCCFFFFFF.toInt(), 0x00FFFFFF, Shader.TileMode.CLAMP) }
    private val rim = paint { style = Paint.Style.STROKE; strokeWidth = 1.2f * dp; shader = LinearGradient(-r, -r, r, r, 0xFFFFFFFF.toInt(), 0x80FFFFFF.toInt(), Shader.TileMode.CLAMP) }
    private val edge = paint { style = Paint.Style.STROKE; strokeWidth = 0.6f * dp; color = 0x38000000 }
    private val dot = paint { color = 0x73202228 }
    /** The grain of the frost. */
    private val frost = paint { shader = BitmapShader(grain, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT) }

    fun put(x: Float, y: Float, down: Boolean) {
        this.x = x; this.y = y; this.down = down
        // Setting the bounds redraws where it was and where it is now.
        val b = Rect(floor(x).toInt() - room, floor(y).toInt() - room, ceil(x).toInt() + room, ceil(y).toInt() + room); invalidateSelf(); bounds = b; invalidateSelf()
    }
    override fun draw(c: Canvas) {
        val n = c.save(); c.translate(x, y); if (down) c.scale(0.8f, 0.8f)
        c.drawCircle(0f, 1.5f * dp, r + 5 * dp, shade); c.drawCircle(0f, 0f, r, milk); c.drawCircle(0f, 0f, r, frost)
        c.drawOval(-r * 0.62f, -r * 0.88f, r * 0.62f, -r * 0.18f, gleam)
        c.drawCircle(0f, 0f, r - 0.6f * dp, rim); c.drawCircle(0f, 0f, r, edge); c.drawCircle(0f, 0f, 1.7f * dp, dot)
        c.restoreToCount(n)
    }
    override fun setAlpha(a: Int) {}
    override fun setColorFilter(f: ColorFilter?) {}
    @Deprecated("Deprecated in Java") override fun getOpacity() = PixelFormat.TRANSLUCENT

    private companion object {
        val grain: Bitmap by lazy { val s = 64; val k = java.util.Random(7); Bitmap.createBitmap(IntArray(s * s) { val v = k.nextInt(22); if (k.nextBoolean()) Color.argb(v, 255, 255, 255) else Color.argb(v / 2, 40, 46, 60) }, s, s, Bitmap.Config.ARGB_8888) }
    }
}
