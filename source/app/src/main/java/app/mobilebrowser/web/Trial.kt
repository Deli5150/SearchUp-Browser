package app.mobilebrowser.web

import android.annotation.SuppressLint
import android.app.*
import android.content.*
import android.os.*
import android.webkit.*
import androidx.webkit.WebViewCompat
import org.json.JSONObject
import java.util.concurrent.*

/**
 * Finds out which way of writing a shader this phone's graphics driver survives, by trying them in a process of its own ([TrialService]).
 * When the driver falls over there, nobody notices. What works is remembered until the app, the web engine or the system changes.
 */
class Trial(private val app: Context, private val started: () -> Unit) {
    private val kept = app.getSharedPreferences("trial", Context.MODE_PRIVATE)
    private val found = ConcurrentHashMap<String, Int>()
    private val going = ConcurrentHashMap<String, Future<Int>>()
    private val line = Executors.newSingleThreadScheduledExecutor { Thread(it, "trial") }
    private var link: ServiceConnection? = null; private var there: IBinder? = null; private var pid = 0; private var works = false; private var end: ScheduledFuture<*>? = null
    @Volatile private var told = false
    /** Those that have since been made ready here in the app, and whether a page has drawn with them too. Then they needn't be watched any more. */
    private val sure = ConcurrentHashMap<String, Boolean>()
    /** One of those brought the app down after all, so from now on all are watched. */
    @Volatile private var wary = false

    init {
        val about = runCatching { "${WebViewCompat.getCurrentWebViewPackage(app)?.versionName} ${Build.FINGERPRINT}" }.getOrDefault("")
        // A new version of the app only matters when it writes shaders in other ways. Until 0.12.2 every one did.
        val now = "$WAYS $about"; val was = kept.getString("for", null)
        if (was == "43 $about") kept.edit().putString("for", now).apply() else if (was != now) kept.edit().clear().putString("for", now).apply()
        kept.all.forEach { (k, v) -> if (v is Int) found[k] = v else if (k.startsWith(SURE) && v is Boolean) sure[k.removePrefix(SURE)] = v }
        wary = kept.getBoolean("wary", false)
    }

    /** 0 for as it was written, up to [LAST] for nothing at all. Null when it has not been tried. */
    fun knows(id: String): Int? = found[id]
    /** It brought the app down after all. Whatever was thought to work doesn't. [tried]: it should have been tried, but that didn't come to anything. */
    fun wrong(id: String, tried: Boolean) { sure.remove(id); kept.edit().remove(SURE + id).apply(); val n = found[id]; keep(id, if (n != null) minOf(LAST, n + 1) else if (tried) FLAT else return) }
    /** It was made ready, or [drawn] with as well, and all was well. */
    fun fine(id: String, drawn: Boolean) { val was = sure[id]; if (wary || was == true || was == drawn || was == null && sure.size >= 3000) return; sure[id] = drawn; kept.edit().putBoolean(SURE + id, drawn).apply(); changes++ }
    /** For gentle.js: each with the way of writing it that works. */
    fun proven() = sure.entries.joinToString(",") { "${it.key}:${found[it.key] ?: 0}${if (it.value) "" else "?"}" }
    @Volatile var changes = 0; private set
    /** The app came down and nothing was being watched. True when that may have been one of the proven ones. */
    fun doubt(): Boolean { if (sure.isEmpty()) return false; kept.edit().run { sure.keys.forEach { remove(SURE + it) }; putBoolean("wary", true) }.apply(); sure.clear(); changes++; wary = true; return true }
    private fun keep(id: String, n: Int) { found[id] = n; kept.edit().putInt(id, n).apply() }
    /** Those that had to be written another way, for the crash report. */
    fun summary(): String = found.values.filter { it > 0 }.groupingBy { it }.eachCount().toSortedMap().entries.joinToString(", ") { "${it.value} as v${it.key}" }.ifEmpty { "none" } + " of ${found.size}"

    fun start(id: String, v: String, f: String, keep: Boolean) {
        if (found.containsKey(id)) return
        going.computeIfAbsent(id) { line.submit(Callable { runCatching { find(v, f) }.getOrNull()?.also { if (keep) keep(id, it) else found[id] = it } ?: if (works) FLAT else 0 }) }
        if (!told) { told = true; started() }
    }
    fun wait(id: String): Int = found[id] ?: runCatching { going[id]?.get(100, TimeUnit.SECONDS) }.getOrNull() ?: 0

    /** Null when there was no way to find out. */
    private fun find(v: String, f: String): Int? {
        end?.cancel(false); var n = 0; var again = 0
        try {
            while (n < LAST) when (ask(v, f, n)) {
                GOOD -> return n
                BAD -> { if (n == 0) return 0; n++ }
                DIED -> { drop(); n++ }
                else -> { drop(); if (++again > 3) return null }
            }
            return LAST
        } finally { end = line.schedule({ drop() }, 20, TimeUnit.SECONDS) }
    }

    private fun ask(v: String, f: String, n: Int): Int {
        val b = there?.takeIf { it.isBinderAlive } ?: reach() ?: return LOST
        val q = Parcel.obtain(); val a = Parcel.obtain()
        try {
            q.writeByteArray(v.toByteArray()); q.writeByteArray(f.toByteArray()); q.writeInt(n)
            b.transact(1, q, a, 0); val r = a.readInt(); if (r == GOOD || r == BAD) works = true
            // Stuck for good is no better than dead.
            if (r == STUCK) { Process.killProcess(pid); return DIED }
            return r
        } catch (e: RemoteException) { return if (diedOfItself()) DIED else LOST } finally { q.recycle(); a.recycle() }
    }

    /** Android may also have put it away for want of memory, which says nothing about the shader. */
    private fun diedOfItself(): Boolean {
        val e = (1..10).firstNotNullOfOrNull { Thread.sleep(60); runCatching { app.getSystemService(ActivityManager::class.java).getHistoricalProcessExitReasons(app.packageName, pid, 1) }.getOrNull()?.firstOrNull() } ?: return true
        return e.reason != ApplicationExitInfo.REASON_LOW_MEMORY && !(e.reason == ApplicationExitInfo.REASON_SIGNALED && e.status == 9)
    }

    private fun reach(): IBinder? {
        drop(); val got = ArrayBlockingQueue<IBinder>(1)
        val c = object : ServiceConnection { override fun onServiceConnected(n: ComponentName, b: IBinder) { got.offer(b) }; override fun onServiceDisconnected(n: ComponentName) {} }
        link = c; if (!app.bindService(Intent(app, TrialService::class.java), Context.BIND_AUTO_CREATE, { it.run() }, c)) return null
        val b = got.poll(12, TimeUnit.SECONDS) ?: return null; val q = Parcel.obtain(); val a = Parcel.obtain()
        try { b.transact(2, q, a, 0); pid = a.readInt() } catch (e: RemoteException) { return null } finally { q.recycle(); a.recycle() }
        there = b; return b
    }
    private fun drop() { link?.let { runCatching { app.unbindService(it) } }; link = null; there = null }

    companion object {
        /** Goes up when shaders.js changes what it makes. */
        private const val WAYS = "ways1"; private const val SURE = "+"
        const val LAST = 10; const val FLAT = 9; const val GOOD = 1; const val BAD = 2; const val STUCK = 3; const val LOST = 4; const val DIED = 5
    }
}

/** The process of its own: an empty page that never loads anything, for the graphics driver to fall over in. */
class TrialService : Service() {
    private val main = Handler(Looper.getMainLooper()); private var page: WebView? = null; private val ready = CountDownLatch(1)

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate() {
        super.onCreate(); runCatching { WebView.setDataDirectorySuffix("trial") }
        page = runCatching { WebView(this) }.getOrNull()?.apply {
            settings.javaScriptEnabled = true; settings.blockNetworkLoads = true
            webViewClient = object : WebViewClient() {
                override fun onPageFinished(v: WebView, u: String) { ready.countDown() }
                override fun onRenderProcessGone(v: WebView, d: RenderProcessGoneDetail): Boolean { Process.killProcess(Process.myPid()); return true }
            }
            val lib = listOf("shaders", "trial").joinToString("\n") { n -> assets.open("js/$n.js").bufferedReader().readText() }
            loadDataWithBaseURL("https://trial.invalid/", "<!doctype html><script>$lib</script>", "text/html", "utf-8", null)
        }
    }
    private val door = object : Binder() {
        override fun onTransact(code: Int, q: Parcel, a: Parcel?, flags: Int): Boolean {
            if (code == 2) { a?.writeInt(Process.myPid()); return true }
            if (code != 1) return super.onTransact(code, q, a, flags)
            val v = String(q.createByteArray()!!); val f = String(q.createByteArray()!!); val n = q.readInt(); val r = ArrayBlockingQueue<String>(1)
            val p = page?.takeIf { ready.await(10, TimeUnit.SECONDS) }
            if (p != null) main.post { p.evaluateJavascript("trial(${JSONObject.quote(v)}, ${JSONObject.quote(f)}, $n)") { r.offer(it ?: "") } }
            val s = if (p == null) null else r.poll(25, TimeUnit.SECONDS) ?: "stuck"
            a?.writeInt(when (s) { "1" -> Trial.GOOD; "2" -> Trial.BAD; "stuck" -> Trial.STUCK; else -> Trial.LOST }); return true
        }
    }
    override fun onBind(i: Intent): IBinder = door
    // Nothing in here is worth keeping, and it takes a lot of memory.
    override fun onUnbind(i: Intent): Boolean { main.post { Process.killProcess(Process.myPid()) }; return false }
}
