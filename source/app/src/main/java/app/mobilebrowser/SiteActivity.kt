package app.mobilebrowser

import android.app.ActivityManager
import android.content.pm.ActivityInfo
import android.os.Bundle
import android.webkit.WebView
import androidx.activity.*
import androidx.activity.compose.setContent
import androidx.compose.runtime.CompositionLocalProvider
import app.mobilebrowser.ui.*
import app.mobilebrowser.web.*

/** An installed website: its own window, its own name and icon among the recent apps, and no browser around it. */
class SiteActivity : PageWindow() {
    private var app: SiteApp? = null
    override val site get() = app?.id

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        val s = Installer.siteOf(intent); val id = intent.data?.host
        if (s == null || id == null) { finish(); return }
        enableEdgeToEdge()
        window.isNavigationBarContrastEnforced = false
        val a = b.run(id, s, state?.getString("at")); app = a
        attach()
        WebView.setWebContentsDebuggingEnabled(b.prefs.devTools)
        val badge = b.installer.badge(id)
        @Suppress("DEPRECATION") setTaskDescription(ActivityManager.TaskDescription(s.name, badge, getColor(R.color.window) or (0xFF shl 24)))
        if (s.turn == "landscape") requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE else if (s.turn == "portrait") requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
        // One that asked for the whole screen has no bar at all.
        val top = Bars(this) { !s.full }; bars = top
        setContent { CompositionLocalProvider(LocalBars provides top) { SiteScreen(b, a, badge) } }
    }

    override fun attach() { if (app != null) super.attach() }
    override fun onStart() { super.onStart(); app?.shown = true; app?.top?.let { if (it.stale) b.reload(of = it) } }
    override fun onStop() { super.onStop(); app?.shown = false; b.flush() }

    override fun onSaveInstanceState(out: Bundle) { super.onSaveInstanceState(out); app?.let { a -> a.stack.firstOrNull()?.url?.takeIf { a.site.holds(it) }?.let { out.putString("at", it) } } }

    override fun onDestroy() { super.onDestroy(); if (!isChangingConfigurations) app?.let { b.quit(it) } }
}
