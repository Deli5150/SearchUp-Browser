package app.mobilebrowser.ui

import android.app.Activity
import android.content.*
import android.content.res.Configuration
import android.os.BatteryManager
import android.view.View
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import androidx.core.graphics.Insets
import androidx.core.view.*
import java.util.Date

/**
 * On its side, a window shows only the time and the battery along the top, in place of the phone's status bar. Everything
 * else goes on as if that were still there: the same room is kept free for it.
 */
class Bars(private val a: Activity, private val spare: () -> Boolean) {
    /** The phone's own bar is away, and [Clock] stands in for it. */
    var own by mutableStateOf(false); private set
    var light by mutableStateOf(false); private set
    private val phone = WindowCompat.getInsetsController(a.window, a.window.decorView)
    private val bar = WindowInsetsCompat.Type.statusBars()

    init {
        val root = a.findViewById<View>(android.R.id.content)
        ViewCompat.setOnApplyWindowInsetsListener(root) { _, i -> full(i) }
        // While the keyboard moves, what is under here is told directly, past the listener above.
        ViewCompat.setWindowInsetsAnimationCallback(root, object : WindowInsetsAnimationCompat.Callback(DISPATCH_MODE_CONTINUE_ON_SUBTREE) {
            override fun onProgress(i: WindowInsetsCompat, running: List<WindowInsetsAnimationCompat>) = full(i)
        })
        turned()
    }

    private fun full(i: WindowInsetsCompat): WindowInsetsCompat {
        if (!own) return i
        val h = maxOf(i.getInsetsIgnoringVisibility(bar).top, (24 * a.resources.displayMetrics.density).toInt())
        return WindowInsetsCompat.Builder(i).setInsets(bar, Insets.of(0, h, 0, 0)).setVisible(bar, true).build()
    }

    /** The window has another shape. One that shares the screen with others leaves the phone's bar alone. */
    fun turned() {
        val on = a.resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE && !a.isInMultiWindowMode && spare()
        if (on != own) { own = on; settle(); a.window.decorView.requestApplyInsets() }
    }

    /** Puts the phone's bar the way it should be, also after something else had the whole screen. */
    fun settle() { if (own || whole) away(phone) else phone.show(bar) }
    /** A video has the whole screen, whichever way it is turned. */
    var whole = false

    /** [bright] is what lies under the bar. */
    fun over(bright: Boolean) { light = bright; phone.isAppearanceLightStatusBars = bright }

    fun away(c: WindowInsetsControllerCompat) { c.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE; c.hide(bar) }
}

/** What has its own window, such as a sheet or a menu, decides about the phone's bar while it is up. This keeps it as it was. */
@Composable
fun SameBars() {
    val bars = LocalBars.current ?: return; val v = LocalView.current
    @Suppress("DEPRECATION") if (bars.own) DisposableEffect(v) { val c = ViewCompat.getWindowInsetsController(v); c?.let(bars::away); onDispose { if (!bars.own) c?.show(WindowInsetsCompat.Type.statusBars()) } }
}

val LocalBars = staticCompositionLocalOf<Bars?> { null }

/** The time on the left and the battery on the right, as long as [Bars.own]. */
@Composable
fun Clock(modifier: Modifier = Modifier) {
    val bars = LocalBars.current ?: return; if (!bars.own) return
    val app = LocalContext.current.applicationContext
    var time by remember { mutableStateOf(clock(app)) }; var level by remember { mutableIntStateOf(100) }; var fed by remember { mutableStateOf(false) }
    val exact = remember { runCatching { android.provider.Settings.System.getInt(app.contentResolver, "status_bar_show_battery_percent", 0) == 1 }.getOrDefault(false) }
    DisposableEffect(Unit) {
        val r = object : BroadcastReceiver() { override fun onReceive(c: Context, i: Intent) {
            if (i.action != Intent.ACTION_BATTERY_CHANGED) { time = clock(app); return }
            level = i.getIntExtra(BatteryManager.EXTRA_LEVEL, 100) * 100 / i.getIntExtra(BatteryManager.EXTRA_SCALE, 100).coerceAtLeast(1); fed = i.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) != 0
        } }
        time = clock(app)
        androidx.core.content.ContextCompat.registerReceiver(app, r, IntentFilter(Intent.ACTION_TIME_TICK).apply { addAction(Intent.ACTION_TIME_CHANGED); addAction(Intent.ACTION_TIMEZONE_CHANGED); addAction(Intent.ACTION_BATTERY_CHANGED) }, androidx.core.content.ContextCompat.RECEIVER_NOT_EXPORTED)
        onDispose { app.unregisterReceiver(r) }
    }
    // A camera in the side of the screen is mostly further down. Only one up in the corner is in the way.
    val v = LocalView.current; val d = LocalDensity.current; val high = WindowInsets.statusBars.getTop(d); val wide = LocalWindowInfo.current.containerSize.width
    val near = remember(high, wide) { val holes = v.rootWindowInsets?.displayCutout?.boundingRects.orEmpty().filter { it.top < high }
        with(d) { (holes.filter { it.right < wide / 3 }.maxOfOrNull { it.right } ?: 0).toDp() to (holes.filter { it.left > wide * 2 / 3 }.maxOfOrNull { wide - it.left } ?: 0).toDp() } }
    val ink = if (bars.light) Color(0xFF1B1B1F) else Color.White
    Row(modifier.fillMaxWidth().windowInsetsTopHeight(WindowInsets.statusBars).padding(start = 24.dp + near.first, end = 24.dp + near.second), Arrangement.SpaceBetween, Alignment.CenterVertically) {
        Text(time, color = ink, fontSize = 14.sp, lineHeight = 16.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
        Row(Modifier.clearAndSetSemantics { contentDescription = "Battery $level percent" + if (fed) ", charging" else "" }, Arrangement.spacedBy(5.dp), Alignment.CenterVertically) {
            if (exact) Text("$level%", color = ink, fontSize = 13.sp, lineHeight = 16.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
            Canvas(Modifier.size(27.dp, 13.dp)) {
                val d = 1.dp.toPx(); val w = 24 * d; val round = CornerRadius(4 * d); val fill = when { fed -> if (bars.light) Color(0xFF1FA84A) else Color(0xFF34C759); level <= 20 -> Color(0xFFFF453A); else -> ink }
                drawRoundRect(ink.copy(alpha = 0.45f), Offset(d / 2, d / 2), Size(w - d, size.height - d), round, Stroke(d))
                drawRoundRect(ink.copy(alpha = 0.45f), Offset(w + d, size.height / 2 - 2 * d), Size(1.6f * d, 4 * d), CornerRadius(d))
                drawRoundRect(fill, Offset(2 * d, 2 * d), Size(((w - 4 * d) * level / 100f).coerceAtLeast(2 * d), size.height - 4 * d), CornerRadius(2.4f * d))
                if (fed) { val x = w / 2; val y = size.height / 2; drawPath(Path().apply { moveTo(x + d, y - 4.4f * d); lineTo(x - 3 * d, y + 0.7f * d); lineTo(x - 0.2f * d, y + 0.7f * d); lineTo(x - d, y + 4.4f * d); lineTo(x + 3 * d, y - 0.7f * d); lineTo(x + 0.2f * d, y - 0.7f * d); close() }, if (bars.light && level < 50) ink else Color.White) }
            }
        }
    }
}

/** Written like the status bar does: by the phone's own choice of 12 or 24 hours, without AM or PM. */
private fun clock(c: Context): String {
    val l = c.resources.configuration.locales[0]; val day = android.text.format.DateFormat.is24HourFormat(c)
    val p = android.text.format.DateFormat.getBestDateTimePattern(l, if (day) "Hm" else "hm").replace(Regex("[abB\\u202F\\u00A0]"), "").trim()
    return java.text.SimpleDateFormat(p, l).format(Date())
}
