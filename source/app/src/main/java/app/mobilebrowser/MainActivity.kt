package app.mobilebrowser

import android.app.*
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.*
import android.hardware.biometrics.*
import android.net.Uri
import android.os.Bundle
import android.os.CancellationSignal
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.widget.RemoteViews
import androidx.activity.*
import androidx.activity.compose.setContent
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.*
import app.mobilebrowser.ui.Root
import app.mobilebrowser.web.*

class App : Application() {
    val browser by lazy { Browser(this) }
}

/** A window with pages in it. [site] is the installed site it belongs to, or null for the browser itself. */
abstract class PageWindow : ComponentActivity() {
    protected val b get() = (application as App).browser
    protected abstract val site: String?
    private var files: ValueCallback<Array<Uri>>? = null
    private var asked: ((Boolean) -> Unit)? = null
    private val pickFiles = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        val many = r.data?.clipData?.let { c -> Array(c.itemCount) { c.getItemAt(it).uri } }
        // Only content the picker handed over: a file:// address could point into this app's own storage.
        files?.onReceiveValue((many ?: WebChromeClient.FileChooserParams.parseResult(r.resultCode, r.data))?.filter { it.scheme == "content" }?.toTypedArray()); files = null
    }
    private val permissions = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { r -> asked?.invoke(r.values.any { it }); asked = null }

    /** The phone's status bar, or what stands in for it while the phone is on its side. */
    protected var bars: app.mobilebrowser.ui.Bars? = null
    override fun onConfigurationChanged(c: android.content.res.Configuration) { super.onConfigurationChanged(c); bars?.turned() }
    override fun onMultiWindowModeChanged(on: Boolean, c: android.content.res.Configuration) { super.onMultiWindowModeChanged(on, c); bars?.turned() }

    /** Makes this the window pages, questions and pickers belong to. */
    protected open fun attach() {
        b.activity = this; b.front = site
        b.pages.values.filter { it.app?.id == site }.forEach { (it.view.context as? MutableContextWrapper)?.baseContext = this }
        b.chooseFiles = { i, cb -> files?.onReceiveValue(null); files = cb; runCatching { pickFiles.launch(i) }.onFailure { files = null; cb.onReceiveValue(null) } }
        b.needPermissions = { p, done -> asked = done; permissions.launch(p.toTypedArray()) }
    }

    // A controller that browses is dealt with before anything on screen hears of it.
    override fun dispatchKeyEvent(e: android.view.KeyEvent): Boolean { b.pads.heard(e); return b.pointer.key(e) || super.dispatchKeyEvent(e) }
    override fun dispatchGenericMotionEvent(e: android.view.MotionEvent): Boolean { b.pads.heard(e); return b.pointer.motion(e) || super.dispatchGenericMotionEvent(e) }
    override fun dispatchTouchEvent(e: android.view.MotionEvent): Boolean { if (!b.pointer.mine) b.pointer.hide(); return super.dispatchTouchEvent(e) }
    override fun onWindowFocusChanged(has: Boolean) { super.onWindowFocusChanged(has); b.pointer.windows() }
    override fun onPause() { b.pointer.stop(); super.onPause() }

    override fun onStart() { super.onStart(); attach() }
    // Side by side on a split screen, the one being used counts.
    override fun onTopResumedActivityChanged(top: Boolean) { super.onTopResumedActivityChanged(top); if (top) attach() }

    override fun onDestroy() {
        b.leave(this)
        if (b.activity === this) { b.activity = null; b.chooseFiles = null; b.needPermissions = null }
        b.pages.values.forEach { p -> (p.view.context as? MutableContextWrapper)?.let { if (it.baseContext === this) it.baseContext = application } }
        super.onDestroy()
    }
}

class MainActivity : PageWindow() {
    companion object { /** Opened to show a page that was picked already. */ const val PAGE = "page" }

    override val site = null
    /** The app was away, and hasn't been back on screen since. */
    private var away = false
    private var fromGoogle: ((Intent?) -> Unit)? = null
    private val google = registerForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { r -> fromGoogle?.invoke(r.data.takeIf { r.resultCode == RESULT_OK }); fromGoogle = null }

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        // Going back never leaves the app. Added first, this only gets what nothing on screen had a use for.
        onBackPressedDispatcher.addCallback(this) { }
        enableEdgeToEdge(); bars = app.mobilebrowser.ui.Bars(this) { true }
        attach(); b.renew()
        WebView.setWebContentsDebuggingEnabled(b.prefs.devTools)
        if (state == null) { away = true; if (!intent.getBooleanExtra(PAGE, false)) b.home(); handle(intent) } else b.loadShots()
        setContent {
            LaunchedEffect(b.prefs.appearance) {
                getSystemService(UiModeManager::class.java).setApplicationNightMode(when (b.prefs.appearance) { 1 -> UiModeManager.MODE_NIGHT_NO; 2 -> UiModeManager.MODE_NIGHT_YES; else -> UiModeManager.MODE_NIGHT_AUTO })
            }
            val secret = b.inPrivate || (b.ui as? Ui.Search)?.private == true || b.privateTabs.isNotEmpty() && b.ui == Ui.Tabs
            // Keeps private pages out of the recent apps picture and out of screenshots.
            LaunchedEffect(secret) { if (secret) window.addFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE) else window.clearFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE) }
            CompositionLocalProvider(app.mobilebrowser.ui.LocalBars provides bars) { Root(b, ::unlock) }
        }
    }

    override fun attach() {
        super.attach()
        b.sync.askGoogle = { i, done -> fromGoogle?.invoke(null); fromGoogle = done; runCatching { google.launch(IntentSenderRequest.Builder(i.intentSender).build()) }.onFailure { fromGoogle = null; done(null) } }
    }

    override fun onStart() { super.onStart(); b.tidy(); b.desk.appear(); b.sync.appear(); if (b.prefs.updates) b.updates.check() }

    // By now a link or a shortcut that opened the app has had its say.
    override fun onResume() { super.onResume(); b.updates.resume(); b.findKin(); if (away) { away = false; b.opened() } }

    override fun onPause() { if (b.floating == null) b.snapshot(); super.onPause() }

    private val floatButton = object : android.content.BroadcastReceiver() { override fun onReceive(c: Context, i: Intent) { b.floatToggle() } }

    override fun onPictureInPictureModeChanged(on: Boolean, c: android.content.res.Configuration) {
        super.onPictureInPictureModeChanged(on, c)
        if (on) androidx.core.content.ContextCompat.registerReceiver(this, floatButton, android.content.IntentFilter(app.mobilebrowser.web.Browser.FLOAT), androidx.core.content.ContextCompat.RECEIVER_NOT_EXPORTED)
        else {
            runCatching { unregisterReceiver(floatButton) }
            b.land()
        }
    }

    override fun onStop() {
        super.onStop()
        b.flush()
        if (!isChangingConfigurations && !isInPictureInPictureMode) b.lock()
        if (!isChangingConfigurations) { away = true; b.desk.vanish() }
    }

    override fun onDestroy() {
        fromGoogle?.let { it(null); fromGoogle = null }; b.sync.askGoogle = null
        super.onDestroy()
    }

    override fun onTrimMemory(level: Int) { super.onTrimMemory(level); if (level >= ComponentCallbacks2.TRIM_MEMORY_BACKGROUND) b.lowMemory() }
    override fun onNewIntent(i: Intent) { super.onNewIntent(i); setIntent(i); attach(); handle(i) }

    private fun handle(i: Intent) {
        val private = b.prefs.alwaysPrivate
        val u = i.data
        // Whatever is about to open would otherwise do so unseen, behind the video.
        if ((u != null || i.action == Intent.ACTION_SEND || i.action == Intent.ACTION_WEB_SEARCH) && b.fullscreenIn(null) != null) b.leaveFullscreen()
        when {
            i.action == Intent.ACTION_SEND -> i.getStringExtra(Intent.EXTRA_TEXT)?.let { t -> b.go(Regex("""https?://\S+""").find(t)?.value ?: t, private, true) }
            i.action == Intent.ACTION_WEB_SEARCH -> i.getStringExtra(SearchManager.QUERY)?.let { b.go(it, private, true) }
            u?.scheme == "http" || u?.scheme == "https" -> b.open(u.toString(), private)
            u?.scheme == "mbrowser" -> when (u.host) {
                "new" -> b.startSearch(private)
                "private" -> b.startSearch(true)
                "open" -> u.getQueryParameter("url")?.let { app.mobilebrowser.core.asAddress(it) }?.let { b.open(it, private) }
                "search" -> u.getQueryParameter("q")?.takeIf { it.isNotBlank() }?.let { b.open(b.searchUrl(it, private), private) }
            }
        }
    }

    private fun unlock(why: String, ok: () -> Unit) {
        if (!getSystemService(KeyguardManager::class.java).isDeviceSecure) { b.say("Set a screen lock on this phone to use locks here"); ok(); return }
        BiometricPrompt.Builder(this).setTitle(why)
            .setAllowedAuthenticators(BiometricManager.Authenticators.BIOMETRIC_WEAK or BiometricManager.Authenticators.DEVICE_CREDENTIAL).build()
            .authenticate(CancellationSignal(), mainExecutor, object : BiometricPrompt.AuthenticationCallback() { override fun onAuthenticationSucceeded(r: BiometricPrompt.AuthenticationResult) = ok() })
    }
}

class SearchWidget : AppWidgetProvider() {
    override fun onUpdate(c: Context, m: AppWidgetManager, ids: IntArray) {
        val go = PendingIntent.getActivity(c, 0, Intent(Intent.ACTION_VIEW, Uri.parse("mbrowser://new"), c, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        for (id in ids) m.updateAppWidget(id, RemoteViews(c.packageName, R.layout.widget_search).apply { setOnClickPendingIntent(R.id.root, go) })
    }
}
