package app.mobilebrowser.web

import android.accounts.Account
import android.app.Application
import android.app.PendingIntent
import android.content.*
import androidx.compose.runtime.*
import app.mobilebrowser.BuildConfig
import app.mobilebrowser.core.*
import com.google.android.gms.auth.api.identity.*
import com.google.android.gms.common.api.*
import com.google.android.gms.tasks.Task
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.JsonObject
import java.io.IOException
import kotlin.coroutines.*

/**
 * Keeps settings, bookmarks, pins and per-site choices the same on every phone signed in to one Google account, through a single
 * file in the app's own corner of that account's Drive. Nothing of it runs, and Google isn't contacted, until it is turned on.
 */
class Sync(private val app: Application, private val scope: CoroutineScope, private val here: () -> Shared, private val adopt: (Shared) -> Unit) {
    private val notes = app.getSharedPreferences("sync", Context.MODE_PRIVATE)
    private val google by lazy { Identity.getAuthorizationClient(app) }
    private val scopes = listOf(Scope("https://www.googleapis.com/auth/drive.appdata"))
    /** Shows Google's own screen for choosing an account, and answers with what it returned. */
    var askGoogle: ((PendingIntent, (Intent?) -> Unit) -> Unit)? = null

    var on by mutableStateOf(notes.getBoolean("on", false)); private set
    var email by mutableStateOf(notes.getString("email", null)); private set
    var last by mutableLongStateOf(notes.getLong("last", 0)); private set
    var busy by mutableStateOf(false); private set
    var trouble by mutableStateOf<String?>(null); private set
    /** Google wants to be asked again, which only a tap can do. */
    var lapsed by mutableStateOf(false); private set

    private val one = Mutex()
    private var job: Job? = null
    private var tried = 0L

    private class Lapsed : Exception()

    /** Turned on by hand, or signed in again. */
    fun connect() { if (!busy) scope.launch { work { val t = token(true); if (t != null) { exchange(t); on = true; notes.edit().putBoolean("on", true).apply() } } } }

    fun now() { if (on && lapsed) connect() else if (on && !busy) { job?.cancel(); scope.launch { work { exchange(token(false)!!) } } } }

    /** The app came to the front. */
    fun appear() { if (on && !lapsed && !busy && System.currentTimeMillis() - tried !in 0 until 60_000) now() }

    /** Something shared changed; a few changes in a row go together. */
    fun changed() { if (!on || lapsed) return; job?.cancel(); job = scope.launch { delay(3000); while (busy) delay(200); scope.launch { work { exchange(token(false)!!) } } } }

    /** This phone stops; the copy stays for the others. */
    fun leave() { job?.cancel(); on = false; lapsed = false; trouble = null; email = null; last = 0; notes.edit().clear().apply() }

    fun erase(done: () -> Unit) { if (!busy) { job?.cancel(); scope.launch { work { val t = token(false)!!; again(t) { it.delete() }; leave(); done() } } } }

    private suspend fun work(f: suspend () -> Unit) = one.withLock {
        busy = true; trouble = null; tried = System.currentTimeMillis()
        try { f(); lapsed = false } catch (e: CancellationException) { throw e } catch (e: Exception) { if (e is Lapsed || e is Refused && e.code == 401) lapsed = true; trouble = why(e) } finally { busy = false }
    }

    private fun why(e: Exception) = when {
        e is Lapsed || e is Refused && e.code == 401 -> "Google needs you to sign in again"
        e is ApiException && e.statusCode == CommonStatusCodes.NETWORK_ERROR -> "No connection"
        e is ApiException && e.statusCode == CommonStatusCodes.CANCELED -> null
        // The app has to be registered with Google first; see the README.
        e is ApiException && (e.statusCode == CommonStatusCodes.DEVELOPER_ERROR || "registered" in e.message.orEmpty().lowercase() || "UNREGISTERED" in e.message.orEmpty()) -> "SearchUP isn't registered with Google yet"
        e is ApiException && e.statusCode == CommonStatusCodes.API_NOT_CONNECTED -> "This phone has no Google Play services"
        e is ApiException -> "Google couldn't sign you in (${e.statusCode})"
        e is Refused && e.code == 403 && "storageQuota" in e.body -> "Your Google storage is full"
        e is Refused && e.code == 403 && ("accessNotConfigured" in e.body || "SERVICE_DISABLED" in e.body) -> "Google Drive isn't switched on for SearchUP yet"
        e is Refused -> "Google didn't accept it (${e.code})"
        e is IOException -> "No connection"
        else -> "The saved copy couldn't be read"
    }

    /** A pass for the file, good for about an hour. Only [ask] may bring up a screen; null when that was closed. */
    private suspend fun token(ask: Boolean): String? {
        if (BuildConfig.SYNC_TEST.isNotEmpty()) return "test"
        val r = google.authorize(AuthorizationRequest.builder().setRequestedScopes(scopes).apply { val e = email; if (e != null) setAccount(Account(e, "com.google")) else if (ask) setPrompt(AuthorizationRequest.Prompt.SELECT_ACCOUNT) }.build()).get()
        if (!r.hasResolution()) return r.accessToken ?: throw Lapsed()
        val show = askGoogle; if (!ask || show == null) throw Lapsed()
        val back = suspendCancellableCoroutine<Intent?> { c -> show(r.pendingIntent!!) { if (c.isActive) c.resume(it) } } ?: return null
        val got = google.getAuthorizationResultFromIntent(back)
        // Google lets people sign in but leave the box for the file unticked.
        return got.accessToken?.takeIf { scopes[0].scopeUri in got.grantedScopes } ?: throw Lapsed()
    }

    /** Google Play may hand out a pass that has run out; that one is dropped and a new one asked for, once. */
    private suspend fun <T> again(token: String, f: (Drive) -> T): T {
        val root = BuildConfig.SYNC_TEST.ifEmpty { "https://www.googleapis.com" }
        return try { withContext(Dispatchers.IO) { f(Drive(root, token)) } } catch (e: Refused) {
            if (e.code != 401 || BuildConfig.SYNC_TEST.isNotEmpty()) throw e
            google.clearToken(ClearTokenRequest.builder().setToken(token).build()).get()
            val t = token(false)!!; withContext(Dispatchers.IO) { f(Drive(root, t)) }
        }
    }

    private suspend fun exchange(token: String) {
        val mine = here(); val base = notes.getString("base", null)?.let(::readShared)
        val (merged, who) = again(token) { d ->
            val id = d.find(); val theirs = id?.let(d::read)?.let { parseShared(it) ?: throw IllegalStateException() }
            val m = if (theirs == null) mine.write() else merge(base, mine, theirs)
            // Checked before it is sent, so a mistake here can't spread to the other phones.
            readShared(m, mine.prefs)
            if (m != theirs) d.write(id, m.toString())
            m to (email ?: d.email())
        }
        val agreed = readShared(merged, mine.prefs)
        // Whatever was changed on this phone in the meantime stays, and goes along next time.
        val now = here(); val next = if (now == mine) agreed else readShared(merge(mine, now, JsonObject(agreed.write())), now.prefs)
        if (next != now) adopt(next)
        email = who; last = System.currentTimeMillis()
        notes.edit().putString("base", agreed.write().toString()).putString("email", who).putLong("last", last).apply()
        if (next != agreed) changed()
    }

    private suspend fun <T> Task<T>.get(): T = suspendCancellableCoroutine { c -> addOnCompleteListener { t -> if (c.isActive) { val e = t.exception; if (e != null) c.resumeWithException(e) else c.resume(t.result) } } }
}
