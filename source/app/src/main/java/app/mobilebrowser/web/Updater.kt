package app.mobilebrowser.web

import android.app.Application
import android.app.PendingIntent
import android.content.*
import android.content.pm.PackageInstaller
import android.os.Build
import androidx.compose.runtime.*
import app.mobilebrowser.core.*
import kotlinx.coroutines.*
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

/**
 * Looks for a newer version of the app, fetches it when asked to, and hands it to Android to install. Android itself
 * refuses anything that isn't signed with the same key as the app already on the phone.
 */
class Updater(private val app: Application, private val scope: CoroutineScope, private val beta: () -> Boolean) {
    sealed interface Step {
        data object Idle : Step
        /** [part] is how much has arrived, 0 to 1. */
        data class Fetching(val part: Float) : Step
        data object Ready : Step
        data class Failed(val why: String) : Step
    }

    private val notes = app.getSharedPreferences("update", Context.MODE_PRIVATE)
    private val folder = File(app.cacheDir, "update")
    private val mine = app.packageManager.getPackageInfo(app.packageName, 0).longVersionCode

    /** The newer version, once one is known. */
    var release by mutableStateOf<Release?>(null); private set
    var step by mutableStateOf<Step>(Step.Idle); private set
    var checking by mutableStateOf(false); private set
    /** Explains Android's one-time permission and takes the user to it. */
    var askLeave: () -> Unit = {}
    /** An install is waiting for that permission. */
    private var held = false
    private var putOff by mutableLongStateOf(notes.getLong("later", 0))
    private var job: Job? = null; private var asking: Job? = null
    @Volatile private var line: HttpURLConnection? = null

    /** Whether to bring it up unasked. "Not now" keeps it quiet for a day. */
    val show get() = release != null && (step is Step.Fetching || System.currentTimeMillis() - putOff !in 0 until DAY)

    init {
        // Known from last time, so it is there at once and without a connection.
        release = notes.getString("found", null)?.let(::readRelease)?.takeIf { fits(it) && (!it.beta || beta()) }
        if (release == null) scope.launch(Dispatchers.IO) { folder.deleteRecursively() }
        else if (file(release!!).exists()) step = Step.Ready
    }

    private fun fits(r: Release) = r.code > mine && r.minSdk <= Build.VERSION.SDK_INT && pick(r) != null
    private fun pick(r: Release) = Build.SUPPORTED_ABIS.firstNotNullOfOrNull { r.files[it] }
    private fun file(r: Release) = File(folder, "${r.code}.apk")

    /** Asks at most every few hours unless [now]. Says whether the answer came through. */
    fun check(now: Boolean = false, done: (Boolean) -> Unit = {}) {
        val at = System.currentTimeMillis()
        if (checking || job?.isActive == true || !now && at - notes.getLong("checked", 0) in 0 until 6 * 3_600_000L) return
        checking = true
        asking = scope.launch {
            val early = beta()
            val (full, test) = withContext(Dispatchers.IO) {
                fun get(url: String) = runCatching { fetch(url, 100_000) }.getOrNull()?.takeIf { readRelease(it) != null }
                val t = async { if (early) get(BETA) else null }
                get(FEED) to t.await()
            }
            // Whoever tests gets the full release too, as soon as it overtakes the last beta.
            val text = listOfNotNull(full, test).maxByOrNull { readRelease(it)!!.code }; val r = text?.let(::readRelease)
            if (r != null) {
                if (full != null) notes.edit().putLong("checked", at).apply()
                notes.edit().putString("found", text).apply()
                if (r.code != release?.code) { release = r.takeIf(::fits); step = if (release?.let { file(it).exists() } == true) Step.Ready else Step.Idle }
                if (now) later(false)
            }
            checking = false; done(r != null)
        }
    }

    /** Betas were switched on or off: forgets a beta that no longer applies and looks again. */
    fun rejoin(done: (Boolean) -> Unit = {}) {
        asking?.cancel(); checking = false
        if (!beta() && release?.beta == true) { cancel(); held = false; job = null; release = null; step = Step.Idle; notes.edit().remove("found").apply() }
        check(true, done)
    }

    fun later(yes: Boolean = true) { putOff = if (yes) System.currentTimeMillis() else 0; notes.edit().putLong("later", putOff).apply() }

    /** Fetches it if need be and installs it. */
    fun start() {
        val r = release ?: return
        if (job?.isActive == true) return
        later(false)
        if (file(r).exists()) { job = scope.launch { install(r) }; return }
        step = Step.Fetching(0f)
        val before = job
        job = scope.launch {
            before?.join() // One that was called off may still be clearing up.
            val problem = withContext(Dispatchers.IO) { runCatching { bring(r) }.exceptionOrNull() }
            if (problem is CancellationException) throw problem
            if (problem != null) step = Step.Failed(if (problem is Damaged) "The update arrived damaged" else "Couldn't download the update") else install(r)
        }
    }

    /** Back in the app: carries on if the permission was given meanwhile. */
    fun resume() { if (held && app.packageManager.canRequestPackageInstalls()) { held = false; start() } }
    fun letGo() { held = false }

    fun cancel() {
        job?.cancel()
        // Closing the connection is what gets a stuck read moving.
        line?.let { Thread { it.disconnect() }.start() }
        step = if (release?.let { file(it).exists() } == true) Step.Ready else Step.Idle
    }

    private class Damaged : Exception()

    private suspend fun bring(r: Release) = coroutineScope {
        val want = pick(r)!!; folder.deleteRecursively(); folder.mkdirs()
        val part = File(folder, "part")
        val c = URL(want.url).openConnection() as HttpURLConnection
        c.connectTimeout = 10_000; c.readTimeout = 20_000
        line = c
        try {
            if (c.responseCode != 200) error("HTTP ${c.responseCode}")
            val sum = MessageDigest.getInstance("SHA-256"); var got = 0L; var shown = 0
            c.inputStream.use { s -> part.outputStream().use { o ->
                val b = ByteArray(64 * 1024)
                while (true) {
                    val n = s.read(b); if (n < 0) break; ensureActive()
                    o.write(b, 0, n); sum.update(b, 0, n); got += n
                    if (got > want.size) throw Damaged()
                    val now = (got * 100 / want.size).toInt(); if (now != shown) { shown = now; withContext(Dispatchers.Main) { step = Step.Fetching(now / 100f) } }
                }
            } }
            if (got != want.size || sum.digest().joinToString("") { "%02x".format(it) } != want.sha256) throw Damaged()
            val inside = app.packageManager.getPackageArchiveInfo(part.path, 0)
            if (inside?.packageName != app.packageName || inside?.longVersionCode != r.code) throw Damaged()
            if (!part.renameTo(file(r))) error("Couldn't keep the file")
        } catch (e: Exception) { ensureActive(); throw e } finally { line = null; c.disconnect(); part.delete() }
    }

    private suspend fun install(r: Release) {
        step = Step.Ready
        if (!app.packageManager.canRequestPackageInstalls()) { held = true; askLeave(); return }
        val ok = withContext(Dispatchers.IO) { runCatching {
            val f = file(r); val pi = app.packageManager.packageInstaller
            pi.mySessions.forEach { runCatching { pi.abandonSession(it.sessionId) } }
            val p = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply { setAppPackageName(app.packageName); setSize(f.length()) }
            pi.openSession(pi.createSession(p)).use { s ->
                s.openWrite("app", 0, f.length()).use { o -> f.inputStream().use { it.copyTo(o) }; s.fsync(o) }
                s.commit(PendingIntent.getBroadcast(app, 0, Intent(app, InstallAnswer::class.java), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE).intentSender)
            }
        }.isSuccess }
        if (!ok) step = Step.Failed("Couldn't install the update")
    }

    /** What Android made of it. Success never gets here: the app is replaced first. */
    fun answered(status: Int) {
        when (status) {
            PackageInstaller.STATUS_SUCCESS, PackageInstaller.STATUS_FAILURE_ABORTED -> {}
            PackageInstaller.STATUS_FAILURE_STORAGE -> step = Step.Failed("Not enough space for the update")
            else -> { folder.deleteRecursively(); step = Step.Failed("Couldn't install the update") }
        }
    }

    companion object {
        const val FEED = "https://github.com/Deli5150/SearchUp-Browser/releases/latest/download/update.json"
        const val BETA = "https://raw.githubusercontent.com/Deli5150/SearchUp-Browser/main/beta.json"
        private const val DAY = 86_400_000L
    }
}

/** Android's side of an install: first it wants the user asked, then it says how that went. */
class InstallAnswer : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) {
        val b = (c.applicationContext as app.mobilebrowser.App).browser
        val status = i.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)
        if (status == PackageInstaller.STATUS_PENDING_USER_ACTION) androidx.core.content.IntentCompat.getParcelableExtra(i, Intent.EXTRA_INTENT, Intent::class.java)?.let { ask -> b.activity?.startActivity(ask) ?: b.updates.cancel() }
        else b.updates.answered(status)
    }
}
