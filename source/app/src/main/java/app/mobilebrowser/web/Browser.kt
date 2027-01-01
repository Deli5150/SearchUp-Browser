package app.mobilebrowser.web

import android.os.Looper
import android.os.Handler
import android.annotation.SuppressLint
import android.app.Application
import android.app.DownloadManager
import android.content.*
import android.graphics.Bitmap
import android.graphics.Color
import android.net.Uri
import android.net.http.SslError
import android.os.Environment
import android.os.Message
import android.view.View
import android.webkit.*
import androidx.compose.runtime.*
import androidx.core.net.toUri
import androidx.webkit.*
import app.mobilebrowser.MainActivity
import app.mobilebrowser.core.*
import kotlinx.coroutines.*
import kotlinx.serialization.json.Json
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.io.File

sealed interface Ui {
    data object Page : Ui
    data class Search(val private: Boolean, val text: String = "", val newTab: Boolean = true) : Ui
    /** Also the home screen: with no tabs open it is empty sky and a search button. */
    data object Tabs : Ui
}

class Turn(val shot: Bitmap, val by: Int)

/** Sheets that can open over anything. */
enum class Shelf { Settings, Bookmarks, Archive, Downloads }

/** [top] is for good news about a bookmark, which comes down from above instead of up from below. */
data class Notice(val text: String, val action: String? = null, val top: Boolean = false, val run: () -> Unit = {})
/** What a finger was held on, in [page]. A [video] without an address is one that has no file of its own. */
class Held(val page: Page, val link: String?, val image: String?, val video: String? = null) {
    /** The picture, fetched as soon as the menu opens: every row in it needs it. */
    var got: Deferred<Grab?>? = null
}
/** The words in a picture. [text] is null while they are being read. */
data class Words(val text: String?)
/** A server wants a name and password before it shows anything, as routers and home servers do. */
class Login(val tabId: String, val host: String, val port: Int, val safe: Boolean, val again: Boolean, val handler: HttpAuthHandler)

data class Ask(val title: String, val body: String, val yes: String, val no: () -> Unit = {}, val run: () -> Unit)

private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

/** Single owner of all browser state. Lives as long as the process; everything here runs on the main thread unless noted. */
class Browser(val app: Application) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val file = File(app.filesDir, "state.json")
    private val thumbs = File(app.cacheDir, "thumbs").apply { mkdirs() }
    val blocker = Blocker(app)
    val translator = Translator(app)
    val models = OfflineModels(app, scope, { say(it) }) { m -> setPrefs { it.copy(model = m.id) } }
    val summarizer: Summarizer = Summarizer(app, models, OwnModel(app)) { saved.prefs.model }
    val desk = Desk(this)
    val pads = Pads(app) { prefs.padBrowse }
    val pointer by lazy { Pointer(this) }
    /** A menu lies over the page, and the controller's tag would lie over the menu. */
    var menu by mutableStateOf(false)
    /** Hands the controller to the browser, or to the page. */
    /** Nothing is left to go back to. A swipe then leaves the app; B on a controller never does, as it is easily pressed once too often. */
    fun exit() { if (!pointer.stepping) activity?.moveTaskToBack(true) }
    fun padMode(browse: Boolean) { pointer.stop(); setPrefs { it.copy(padBrowse = browse) }; if (browse) pointer.letGo(); if (!browse && ui is Ui.Page && shelf == null) page?.view?.requestFocus() }
    val fragile = Fragile(app) { scope.launch { say("Fitting this site's 3D to your phone. The first time takes longer.") } }
    val installer = Installer(app)
    private val grabber = Grabber(app) { js("take") }

    var saved by mutableStateOf(read()); private set
    val updates = Updater(app, scope) { saved.prefs.beta }
    val sync = Sync(app, scope, { saved.shared }, ::adopt)
    /** Private tabs are appended in memory only and never reach [saved]. */
    val privateTabs = mutableStateListOf<Tab>()
    var currentId by mutableStateOf(saved.current)
    var ui by mutableStateOf<Ui>(Ui.Tabs)
    /** The app opened on the tabs, and no page has been shown since. */
    var landed = true; private set
    var shelf by mutableStateOf<Shelf?>(null)
    /** The space the bookmarks were last left in, until the app is closed. */
    var space: String? = null
    var summary by mutableStateOf<Summary?>(null)
    /** 0 to 1 while files download, 2 for a moment once they are done, null otherwise. */
    var loading by mutableStateOf<Float?>(null)
    var notice by mutableStateOf<Notice?>(null)
    /** The window in front: null for the browser itself, or the id of an installed site. */
    var front by mutableStateOf<String?>(null)
    val sites = mutableStateMapOf<String, SiteApp>()
    // Each of these belongs to the window it came up in, and stays there when another comes to the front.
    private var holding by mutableStateOf<Pair<String?, Held>?>(null)
    private var asking by mutableStateOf<Pair<String?, Ask>?>(null)
    private var filling by mutableStateOf<Pair<String?, View>?>(null)
    var held: Held? get() = holding?.second; set(v) { holding = v?.let { front to it }; if (v?.image != null) v.got = scope.async { grabber.picture(v.page, v.image, uaOf(v.page), cookiesOf(v.page.private)) } }
    private var reading by mutableStateOf<Pair<String?, Words>?>(null)
    /** The words found in a picture, while they are on show. */
    var words: Words? get() = reading?.second; set(v) { reading = v?.let { front to it } }
    fun wordsIn(window: String?) = reading?.takeIf { it.first == window }?.second
    var ask: Ask? get() = asking?.second; set(v) { asking = v?.let { front to it } }
    val fullscreen: View? get() = filling?.second
    private var entering by mutableStateOf<Pair<String?, Login>?>(null)
    fun loginIn(window: String?) = entering?.takeIf { it.first == window }?.second
    /** Without a [name] the page shows whatever the server has for those who don't sign in. */
    fun answer(l: Login, name: String? = null, password: String = "") {
        if (entering?.second !== l) return
        entering = null; if (name == null) l.handler.cancel() else l.handler.proceed(name, password)
    }
    fun heldIn(window: String?) = holding?.takeIf { it.first == window }?.second
    fun askIn(window: String?) = asking?.takeIf { it.first == window }?.second
    fun fullscreenIn(window: String?) = filling?.takeIf { it.first == window }?.second
    /** Private tabs that were open when the app was last left. They stay hidden until unlocked; ones opened since don't. */
    /** The page being left, while it moves out of the way. */
    var turn by mutableStateOf<Turn?>(null)
    var locked by mutableStateOf(emptySet<String>())
    val lockedOut get() = currentId in locked
    val pages = mutableStateMapOf<String, Page>()
    val shots = mutableStateMapOf<String, Bitmap>()
    private var fullscreenDone: WebChromeClient.CustomViewCallback? = null

    /** Set while an activity is on screen. */
    var activity: android.app.Activity? = null
    var chooseFiles: ((Intent, ValueCallback<Array<Uri>>) -> Unit)? = null
    var needPermissions: ((List<String>, (Boolean) -> Unit) -> Unit)? = null

    val prefs get() = saved.prefs
    val tabs: List<Tab> get() = saved.tabs
    private var stamped = 0L
    /** The time, nudged on so that tabs opened together still have an order. */
    private fun stamp() = maxOf(now(), stamped + 1).also { stamped = it }
    val all: List<Tab> get() = saved.tabs + privateTabs
    val current: Tab? get() = all.firstOrNull { it.id == currentId }
    val page: Page? get() = pages[currentId]
    val inPrivate get() = current?.private == true
    /** The page being looked at, in whichever window is in front. */
    private val seen: Page? get() = if (front != null) sites[front]?.top else page
    private fun onScreen(p: Page) = p.app?.let { it.shown && it.top === p } ?: (p.tabId == currentId)
    val multiProfile = WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE)

    init {
        updates.askLeave = {
            ask = Ask("Allow updates?", "Android needs your permission once before SearchUP can install its own updates. On the next screen turn on \u201cAllow from this source\u201d, then come back.", "Continue", { updates.letGo() }) {
                runCatching { activity?.startActivity(Intent(android.provider.Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${app.packageName}"))) }.onFailure { updates.letGo() }
            }
        }
        if (multiProfile) runCatching { ProfileStore.getInstance().deleteProfile(PRIVATE) }
        val tabs = saved.tabs
        fragile.look { at -> tabs.filter { it.seen <= at }.maxByOrNull { it.seen }?.let { hostOf(it.url) } }?.let { x ->
            when { x.level == 2 -> say("3D is off for ${x.host}, as it kept closing SearchUP", "Turn On") { fragile.forget(x.host) }; x.part -> say("A 3D effect on ${x.host} closed SearchUP, so it will be shown another way"); else -> say("${x.host} closed SearchUP, so its 3D is lighter now") }
        }
        scope.launch(Dispatchers.IO) {
            blocker.load(prefs)
            if (blocker.refresh(prefs)) blocker.load(prefs)
            // No connection the first time the app opens must not mean no lists until the next time.
            while (blocker.missing(prefs)) { delay(30_000); if (blocker.refresh(prefs)) blocker.load(prefs) }
        }
        // Some sites fetch through a background worker, which the page's own checks never see.
        val worker = object : ServiceWorkerClient() { override fun shouldInterceptRequest(r: WebResourceRequest): WebResourceResponse? { val from = hostOf(r.requestHeaders["Referer"] ?: r.requestHeaders["Origin"]); fragile.hears(r.url, from)?.let { return heard(it) }; return if (shields(from)) stop(r, from, null) else null } }
        ServiceWorkerController.getInstance().setServiceWorkerClient(worker)
        if (multiProfile) runCatching { ProfileStore.getInstance().getOrCreateProfile(PRIVATE).serviceWorkerController.setServiceWorkerClient(worker) }
        // A game needs every moment it can get, and says little about itself anyway.
        scope.launch { var n = 0; while (true) { delay(2000); if (activity != null && (seen?.game != true || ++n % 4 == 0)) probe() } }
        tidy()
        if (current == null || prefs.alwaysPrivate) currentId = null
    }

    private fun heard(answer: String) = WebResourceResponse("text/plain", "utf-8", 200, "OK", mapOf("Cache-Control" to "no-store"), java.io.ByteArrayInputStream(answer.toByteArray()))

    // ---- storage ----

    private fun read(): Saved = if (!file.exists()) Saved(greet = true, prefs = Prefs().given()) else runCatching { json.decodeFromString<Saved>(file.readText()) }.getOrElse {
        // Keep an unreadable file for recovery instead of overwriting it.
        if (file.exists()) file.renameTo(File(app.filesDir, "state-unreadable.json"))
        Saved()
    }.let { it.copy(prefs = it.prefs.given(), tabs = it.tabs.numbered()).renewed() }

    private var saving: Job? = null
    fun update(f: (Saved) -> Saved) {
        val was = saved.shared
        saved = f(saved)
        if (saved.shared != was) sync.changed()
        saving?.cancel()
        saving = scope.launch { delay(400); flush() }
    }

    private val writeLock = Any()
    fun flush() {
        val s = saved.copy(current = currentId?.takeIf { id -> saved.tabs.any { it.id == id } })
        scope.launch(Dispatchers.IO) {
            val text = json.encodeToString(Saved.serializer(), s)
            synchronized(writeLock) { val t = File(app.filesDir, "state.tmp"); t.writeText(text); t.renameTo(file) }
        }
    }

    /** Settings and bookmarks from another phone. */
    private fun adopt(s: Shared) {
        val rules = saved.rules != s.rules
        val spaces = s.spaces ?: saved.spaces
        if (s.pins != saved.pins || spaces != saved.spaces || rules) update { it.copy(pins = s.pins, rules = s.rules, spaces = spaces) }
        if (s.prefs != prefs) setPrefs { s.prefs }
        if (rules) pages.values.forEach { configure(it) }
        if (prefs.devTools) WebView.setWebContentsDebuggingEnabled(true)
    }

    /** The app was closed and is opened anew: on the tabs, so that no page loads until it is asked for. */
    fun home() { if (fullscreenIn(null) != null) leaveFullscreen(); summary = null; shelf = null; diving = null; rising = false; landed = true; front(); loadShots(); ui = Ui.Tabs }

    /** The app was opened again. With no tabs, and nothing else on screen or under way, that leads to the search box. */
    fun opened() { if (prefs.searchAtStart && all.isEmpty() && ui == Ui.Tabs && !saved.greet && shelf == null && ask == null && updates.step == Updater.Step.Idle) ui = Ui.Search(prefs.alwaysPrivate) }

    /** The apps with a smart button that are on this phone and know what to do with what they'd be given, with their icons. */
    var kin by mutableStateOf<Map<String, Bitmap>>(emptyMap()); private set

    /** Looked up each time the app comes to the front, as one may have been installed or updated in between. */
    fun findKin() = scope.launch {
        kin = withContext(Dispatchers.IO) {
            val pm = app.packageManager
            mapOf("apollo" to openPost("https://www.reddit.com/comments/a"), "gitstore" to followRepo("a/b"), "notes" to Intent(NOTES_SAVE).setPackage(NOTES)).mapNotNull { (id, i) -> runCatching {
                if (pm.resolveActivity(i, 0) == null) return@mapNotNull null
                // The icon on the home screen: some let you choose another one.
                val home = pm.getLaunchIntentForPackage(i.`package`!!)?.component
                val d = if (home != null) pm.getActivityIcon(home) else pm.getApplicationIcon(i.`package`!!)
                id to with(androidx.core.graphics.drawable.DrawableCompat.wrap(d)) { Bitmap.createBitmap(96, 96, Bitmap.Config.ARGB_8888).also { b -> setBounds(0, 0, 96, 96); draw(android.graphics.Canvas(b)) } }
            }.getOrNull() }.toMap()
        }
    }

    private fun openPost(url: String) = Intent(Intent.ACTION_VIEW, url.toUri()).addCategory(Intent.CATEGORY_BROWSABLE).setPackage(APOLLO).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    fun toApollo(url: String) { runCatching { activity!!.startActivity(openPost(url)) }.onFailure { say("Couldn't open Apollo Delta") } }

    private fun followRepo(repo: String) = Intent(GITSTORE_FOLLOW, "https://github.com/$repo".toUri()).setPackage(GITSTORE).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)

    /** Opens GitStore on the repository, which it follows from then on. */
    fun toGitStore(repo: String) { runCatching { activity!!.startActivity(followRepo(repo)) }.onFailure { say("Couldn't open GitStore") } }

    /** Opens Delta Notes on a new note with the summary in it. */
    fun toNotes(s: Summary) {
        // A second tap before the other app is up would make a second note.
        val now = android.os.SystemClock.elapsedRealtime(); if (now - s.savedAt < 2000) return; s.savedAt = now
        val i = Intent(NOTES_SAVE).setPackage(NOTES).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK).putExtra("title", s.title).putExtra("url", cleanLink(s.url)).putExtra("text", summaryText(s.parts + s.talk.filter { it.done && it.found }.map { Part(it.text, it.answer) }))
        runCatching { activity!!.startActivity(i) }.onFailure { say("Couldn't open Delta Notes") }
    }

    /** The search box was asked for from outside the app, so whatever lies over it makes way. */
    fun startSearch(private: Boolean) { if (fullscreenIn(null) != null) leaveFullscreen(); summary = null; shelf = null; ui = Ui.Search(private) }

    /** The welcome is over: on to the search box, or to the page if a link started the app. */
    fun greeted() { update { it.copy(greet = false, welcomed = true) }; if (ui == Ui.Tabs && prefs.searchAtStart) ui = Ui.Search(prefs.alwaysPrivate) }

    fun setPrefs(f: (Prefs) -> Prefs) {
        val before = prefs
        update { it.copy(prefs = f(it.prefs)) }
        if (before.lists != prefs.lists || before.myFilters != prefs.myFilters) reloadFilters(false) { refreshPages() }
        else if (before.sites.blocking != prefs.sites.blocking) refreshPages()
        if (before.sites != prefs.sites || before.swipeNav != prefs.swipeNav || before.pullRefresh != prefs.pullRefresh) pages.values.forEach { configure(it) }
    }

    fun reloadFilters(force: Boolean, done: () -> Unit = {}) = scope.launch {
        withContext(Dispatchers.IO) { blocker.load(prefs); if (blocker.refresh(prefs, force)) blocker.load(prefs) }
        done()
    }

    /** Blocking changed: load the page in view again, and the others when they are next looked at. */
    private fun refreshPages() { for (p in pages.values) { if (onScreen(p) && !p.dirty) reload(of = p) else p.stale = true } }

    /** The switch for all blocking. Sites that were set by hand follow it too, or "off" would not mean off. */
    fun setBlocking(on: Boolean) {
        update { s -> s.copy(rules = s.rules.mapValues { it.value.copy(blocking = null) }.filterValues { it != SiteRule() }) }
        setPrefs { it.copy(sites = it.sites.copy(blocking = on)) }
    }

    fun setRule(host: String, f: (SiteRule) -> SiteRule) {
        update { s ->
            val r = f(s.rules[host] ?: SiteRule())
            s.copy(rules = if (r == SiteRule()) s.rules - host else s.rules + (host to r))
        }
        pages.values.filter { it.host == host }.forEach { configure(it); scope.launch { restyle(it) } }
    }

    private fun setTab(id: String, f: (Tab) -> Tab) {
        val i = privateTabs.indexOfFirst { it.id == id }
        if (i >= 0) privateTabs[i] = f(privateTabs[i])
        else if (saved.tabs.any { it.id == id }) update { s -> s.copy(tabs = s.tabs.map { if (it.id == id) f(it) else it }) }
    }

    // ---- tabs ----

    fun open(url: String, private: Boolean = front == null && inPrivate, background: Boolean = false, parent: String? = null): Tab? {
        if (private && !multiProfile) { say("This phone's WebView is too old for private tabs. Update Android System WebView."); return null }
        val t = Tab(url = prepare(url), private = private, parent = parent, made = stamp())
        val list = if (private) privateTabs else saved.tabs
        // The tab opened last is at the front, which is the end of the list. One opened in the background waits right behind it.
        val at = if (background && list.isNotEmpty() && list.last().id == currentId) list.size - 1 else list.size
        if (private) privateTabs.add(at, t) else update { it.copy(tabs = it.tabs.toMutableList().apply { add(at, t) }) }
        if (background) { behind(t); say("Opened in the background", "Go") { select(t.id) } } else select(t.id)
        return t
    }

    /** Loads a tab nobody looks at yet. All pages share one process, so there is a limit to how many are kept here as well. */
    private fun behind(t: Tab) { ensure(t).used = System.currentTimeMillis(); Handler(Looper.getMainLooper()).post { trim() } }

    /** Pages sent from private tabs are kept in memory only, and go when private browsing ends. */
    private val privateOutbox = mutableStateListOf<Sent>()
    fun outbox(private: Boolean): List<Sent> = if (private) privateOutbox.toList() else saved.outbox
    /** Puts the page in line for the browser on the computer. */
    fun sendToBrowser(p: Page, to: String?) {
        val s = Sent(cleanLink(p.url), p.title, now(), to = to); if (outbox(p.private).any { it.url == s.url && it.to == to }) return
        if (p.private) privateOutbox.add(0, s) else update { it.copy(outbox = (listOf(s) + it.outbox).take(100)) }
        desk.ring()
    }
    fun unsend(id: String) { privateOutbox.removeAll { it.id == id }; update { s -> s.copy(outbox = s.outbox.filter { it.id != id }) } }
    /** What [computer] should have, oldest first. Anything addressed to nobody in particular becomes its own. */
    fun waitingFor(computer: String): List<Sent> {
        if (saved.outbox.any { it.to == null }) update { s -> s.copy(outbox = s.outbox.map { if (it.to == null) it.copy(to = computer) else it }) }
        privateOutbox.replaceAll { if (it.to == null) it.copy(to = computer) else it }
        return (saved.outbox + privateOutbox).filter { it.to == computer }.asReversed()
    }
    /** The page that reached a computer last. */
    var handed by mutableStateOf<String?>(null)
    /** The computer has them. */
    fun sent(ids: List<String>) {
        val gone = (saved.outbox + privateOutbox).filter { it.id in ids }; if (gone.isEmpty()) return
        privateOutbox.removeAll { it.id in ids }; update { s -> s.copy(outbox = s.outbox.filter { it.id !in ids }) }
        handed = gone.last().url
        say(if (gone.size == 1) "Sent to your computer" else "Sent ${gone.size} pages to your computer")
    }
    private val received = ArrayDeque<String>()
    /**
     * Pages from a computer open behind the one on screen. The same one never opens twice, however often it is offered.
     * Only the newest loads right away. The others do when they are looked at: a whole window full at once can use up the phone's memory.
     */
    fun receive(from: Computer, pages: List<Sent>) {
        val news = pages.filter { it.id !in received }; if (news.isEmpty()) return
        val tabs = news.map { Tab(url = prepare(it.url), title = it.title, made = stamp()) }
        // In the order they came, at the front, but behind a tab in use that is there already.
        update { s -> val at = if (s.tabs.isNotEmpty() && s.tabs.last().id == currentId) s.tabs.size - 1 else s.tabs.size; s.copy(tabs = s.tabs.take(at) + tabs + s.tabs.drop(at)) }
        behind(tabs.last())
        launch { for (u in tabs.dropLast(1).map { it.url }.distinctBy { hostOf(it) }) Icons.fetch(app, u) }
        // Only now, so that a page that failed to open is taken when the computer offers it again.
        received += news.map { it.id }; while (received.size > 300) received.removeFirst()
        val t = tabs.last()
        say(if (tabs.size == 1) "From ${from.name}: ${news.last().title.ifBlank { hostOf(t.url) ?: "a page" }.take(40)}" else "${tabs.size} tabs from ${from.name}", "Open") { select(t.id) }
    }

    /** What the search field does with a finished entry. */
    fun go(input: String, private: Boolean, newTab: Boolean) {
        val url = asAddress(input) ?: searchUrl(input, private)
        val c = current
        if (!newTab && c != null && c.private == private && !lockedOut) { load(c, url); shelf = null; landed = false; ui = Ui.Page } else open(url, private)
    }

    fun engine(private: Boolean) = prefs.privateEngine.takeIf { private && it.isNotEmpty() } ?: prefs.engine

    fun searchUrl(q: String, private: Boolean): String {
        val id = engine(private)
        if (id == "custom" && "%s" in prefs.customEngine) return fill(prefs.customEngine, q)
        return fill((engines.firstOrNull { it.id == id } ?: engines[0]).search, q)
    }

    fun load(t: Tab, url: String) {
        val u = prepare(url)
        setTab(t.id) { it.copy(url = u) }
        val p = pages[t.id]
        if (p == null) ensure(t.copy(url = u)) else { p.failure = null; if (guard(p, u)) p.view.loadUrl(u) }
    }

    private fun prepare(url: String) = url.let { if (prefs.httpsOnly) toHttps(it) else it }.let { if (prefs.cleanLinks) cleanLink(it) else it }

    fun lock() { if (prefs.lockPrivate) { locked = privateTabs.map { it.id }.toSet(); if (lockedOut) { summary = null; shelf = null; fullscreenIn(null)?.let { leaveFullscreen() }; ui = Ui.Tabs } } }

    /** [by] is the way the pages should move: -1 to the tab before, 1 to the one after, 0 to fade. */
    fun select(id: String, by: Int = 0) {
        if (front != null) toBrowser()
        if (id in locked) { ui = Ui.Tabs; return }
        if (id != currentId && ui == Ui.Page) snapshot { show(id, by) } else show(id, by)
    }

    /** From an installed site back to the browser itself. */
    private fun toBrowser() { runCatching { activity?.startActivity(Intent(app, MainActivity::class.java).putExtra(MainActivity.PAGE, true)) } }

    private fun show(id: String, by: Int) {
        if (all.none { it.id == id }) return
        turn = if (id != currentId && ui != Ui.Tabs) shots[currentId]?.let { Turn(it, by) } else null
        currentId = id; shelf = null; summary = null; landed = false
        if (by == 0) front()
        setTab(id) { it.copy(seen = System.currentTimeMillis()) }
        ensure(all.first { it.id == id }).used = System.currentTimeMillis()
        if (page?.stale == true) reload()
        ui = Ui.Page
        trim()
    }

    fun search(text: String = "", newTab: Boolean = true) { snapshot(); ui = Ui.Search(inPrivate, text, newTab) }

    /**
     * Moves the tab on screen to the front. Swiping from tab to tab leaves the order alone until something else happens, or the
     * way back would be a different one than the way there.
     */
    private fun front() {
        val id = currentId ?: return
        if (privateTabs.any { it.id == id }) { if (privateTabs.last().id != id) privateTabs.add(privateTabs.removeAt(privateTabs.indexOfFirst { it.id == id })) }
        else if (saved.tabs.lastOrNull()?.id != id) saved.tabs.firstOrNull { it.id == id }?.let { t -> update { s -> s.copy(tabs = s.tabs - t + t) } }
    }

    /** Puts the tabs of the grid and the list in this order, first to last. */
    fun arrange(ids: List<String>) {
        if (privateTabs.any { it.id in ids }) privateTabs.toList().arranged(ids).forEachIndexed { i, t -> if (privateTabs[i] !== t) privateTabs[i] = t }
        else update { it.copy(tabs = it.tabs.arranged(ids)) }
    }

    /** The tab next to this one, and nothing beyond the last. */
    fun beside(by: Int) { val l = (if (inPrivate) privateTabs.filter { it.id !in locked } else saved.tabs).laid(prefs.tabStyle); l.getOrNull(l.indexOfFirst { it.id == currentId } + by)?.let { select(it.id, by) } }

    fun step(by: Int) {
        val list = (if (inPrivate) privateTabs.filter { it.id !in locked } else saved.tabs).laid(prefs.tabStyle)
        val i = list.indexOfFirst { it.id == currentId }
        val n = list.getOrNull(i + by)
        if (n != null) select(n.id, by) else if (by > 0) shelf = Shelf.Bookmarks
    }

    fun close(id: String, quiet: Boolean = false) {
        pages[id]?.let { p -> if (p.app != null) { pop(p); return } }
        val t = all.firstOrNull { it.id == id } ?: return
        val list = if (t.private) privateTabs.toList() else saved.tabs
        val i = list.indexOf(t)
        val next = t.parent?.takeIf { p -> all.any { it.id == p } } ?: (list.getOrNull(i + 1) ?: list.getOrNull(i - 1))?.id
        val leaving = t.private && privateTabs.size == 1
        val shot = shots[id]; val reading = currentId == id && ui != Ui.Tabs; val was = currentId; val note = Closed(t.url, t.title, now(), false)
        drop(id)
        if (t.private) privateTabs.remove(t)
        else update { s -> s.copy(tabs = s.tabs - t, closed = if (t.url.isEmpty()) s.closed else (listOf(note) + s.closed).take(500)) }
        if (leaving) leavePrivate(next)
        else if (currentId == id) {
            currentId = next
            if (next == null) { ui = Ui.Tabs } else if (ui != Ui.Tabs) select(next)
        }
        if (t.private && privateTabs.isEmpty()) wipePrivate()
        if (!quiet && !t.private) say("Closed ${t.label.take(28)}", "Undo") {
            if (saved.tabs.none { it.id == id }) {
                update { s -> s.copy(tabs = s.tabs.toMutableList().apply { add(i.coerceAtMost(size), t) }, closed = s.closed.filter { it.id != note.id }) }
                shot?.let { keep(id, it) }
                // It comes back as it was: on screen if it was being read, otherwise in its place among the tabs.
                if (reading) select(id) else if (was == id && ui == Ui.Tabs) currentId = id
            }
        }
    }

    /** The last private tab is gone: back to the ordinary tabs, at [near] or else the one last looked at. */
    private fun leavePrivate(near: String? = null) {
        if (current != null && !inPrivate) return
        currentId = saved.tabs.firstOrNull { it.id == near }?.id ?: saved.tabs.maxByOrNull { it.seen }?.id; summary = null; ui = Ui.Tabs
    }

    fun closeAll(private: Boolean) {
        val before = saved.tabs; val was = currentId; val looks = before.mapNotNull { t -> shots[t.id]?.let { t.id to it } }; val from = now()
        (if (private) privateTabs.toList() else before).forEach { drop(it.id) }
        if (private) { privateTabs.clear(); wipePrivate(); leavePrivate() }
        else update { s -> s.copy(tabs = emptyList(), closed = (before.filter { it.url.isNotEmpty() }.map { Closed(it.url, it.title, now(), false) } + s.closed).take(500)) }
        if (current == null) currentId = null
        if (!private) say("Closed ${before.size} tabs", "Undo") {
            val back = before.filter { t -> saved.tabs.none { it.id == t.id } }
            update { s -> s.copy(tabs = back + s.tabs, closed = s.closed.filterNot { c -> c.at >= from && !c.auto && back.any { it.url == c.url } }) }
            for ((id, shot) in looks) keep(id, shot)
            if (current == null) currentId = was
        }
    }

    /** Files away the picture of a tab. */
    private fun keep(id: String, shot: Bitmap) {
        shots[id] = shot
        scope.launch(Dispatchers.IO) { runCatching { File(thumbs, "$id.jpg").outputStream().use { shot.compress(Bitmap.CompressFormat.JPEG, 80, it) } } }
    }

    private fun drop(id: String) {
        shots.remove(id); File(thumbs, "$id.jpg").delete()
        pages.remove(id)?.let(::destroy)
    }

    private fun destroy(p: Page) {
        entering?.second?.takeIf { it.tabId == p.tabId }?.let { answer(it) }
        p.gone = true; p.translation?.cancel()
        if (p.private) p.view.clearCache(true)
        (p.view.parent as? android.view.ViewGroup)?.removeView(p.view)
        p.view.stopLoading(); p.view.destroy()
    }

    private fun wipePrivate() {
        scope.launch(Dispatchers.IO) { grabber.clean(true) }
        privateOutbox.clear()
        if (!multiProfile) return
        val p = ProfileStore.getInstance().getProfile(PRIVATE) ?: return
        p.cookieManager.removeAllCookies(null); p.webStorage.deleteAllData(); p.geolocationPermissions.clearAll()
    }

    /** Tabs nobody has looked at for a while move to the archive. Half-filled forms stay. */
    fun tidy() {
        val hours = prefs.archiveHours
        if (hours > 0) {
            val cut = now() - hours * 3_600_000L
            val old = saved.tabs.filter { it.seen < cut && !it.dirty && it.id != currentId && pages[it.id]?.media?.playing != true }
            if (old.isNotEmpty()) {
                old.forEach { drop(it.id) }
                update { s -> s.copy(tabs = s.tabs - old.toSet(), closed = (old.filter { it.url.isNotEmpty() }.map { Closed(it.url, it.title, now(), true) } + s.closed).take(500)) }
            }
        }
        if (prefs.historyDays > 0) update { s -> s.copy(history = s.history.filter { it.at > now() - prefs.historyDays * Blocker.DAY }) }
    }

    /** Keeps memory in check: beyond eight live pages the oldest idle ones are unloaded and reload when revisited. */
    private fun trim(keep: Int = 8) {
        val idle = pages.values.filter { it.app == null && it.tabId != currentId && !(it === lastMedia && it.media != null) && it.media?.playing != true && !it.dirty && !it.private }.sortedBy { it.used }
        idle.take((pages.size - keep).coerceAtLeast(0)).forEach { pages.remove(it.tabId); destroy(it) }
    }
    fun lowMemory() = trim(2)

    /** Copies the page off the screen on the graphics chip, which is quick enough to do as an animation starts. Then runs [then]. */
    fun snapshot(then: () -> Unit = {}) {
        val p = page; val v = p?.view; val w = activity?.window
        if (p == null || v == null || w == null || front != null || ui != Ui.Page || summary != null || !p.ready || p.failure != null || !v.isAttachedToWindow || v.width == 0 || v.height == 0) return then()
        var waiting = true
        fun go() { if (waiting) { waiting = false; then() } }
        val at = IntArray(2).also { v.getLocationInWindow(it) }
        val b = Bitmap.createBitmap((v.width * 0.6f).toInt().coerceAtLeast(1), (v.height * 0.6f).toInt().coerceAtLeast(1), Bitmap.Config.ARGB_8888)
        // The tall bar reaches into the part of a page its card shows. What lies under it is drawn anew by the page itself.
        val under = if (prefs.barStyle == 1 && !p.collapsed) runCatching {
            val f = p.reader ?: v; val high = (160 * f.resources.displayMetrics.density).toInt().coerceAtMost(f.height)
            Bitmap.createBitmap(b.width, (high * 0.6f).toInt(), Bitmap.Config.ARGB_8888).also { val c = android.graphics.Canvas(it); c.scale(0.6f, 0.6f); c.translate(-f.scrollX.toFloat(), -(f.scrollY + f.height - high).toFloat()); f.draw(c) }
        }.getOrNull() else null
        val main = android.os.Handler(android.os.Looper.getMainLooper())
        runCatching {
            android.view.PixelCopy.request(w, android.graphics.Rect(at[0], at[1], at[0] + v.width, at[1] + v.height), b, { r ->
                if (r == android.view.PixelCopy.SUCCESS && all.any { it.id == p.tabId }) {
                    if (under != null) android.graphics.Canvas(b).drawBitmap(under, 0f, (b.height - under.height).toFloat(), null)
                    shots[p.tabId] = b
                    if (!p.private) scope.launch(Dispatchers.IO) { runCatching { File(thumbs, "${p.tabId}.jpg").outputStream().use { b.compress(Bitmap.CompressFormat.JPEG, 80, it) } } }
                }
                go()
            }, main)
            main.postDelayed(::go, 90)
        }.onFailure { go() }
    }

    fun loadShots() = scope.launch {
        for (t in saved.tabs) if (t.id !in shots) {
            val b = withContext(Dispatchers.IO) { File(thumbs, "${t.id}.jpg").takeIf { it.exists() }?.let { android.graphics.BitmapFactory.decodeFile(it.path, android.graphics.BitmapFactory.Options().apply { inPreferredConfig = Bitmap.Config.RGB_565 }) } }
            if (b != null) shots[t.id] = b
        }
    }

    // ---- history and pins ----

    fun removeVisits(which: (Visit) -> Boolean) {
        val gone = saved.history.filter(which)
        update { s -> s.copy(history = s.history.filterNot(which)) }
        say("Removed from history", "Undo") { update { s -> s.copy(history = (s.history + gone).distinctBy { it.url }.sortedByDescending { it.at }) } }
    }
    fun pinned(url: String) = saved.pins.any { it.url == url }
    fun pin(url: String, title: String) {
        val had = pinned(url)
        update { s -> s.copy(pins = if (had) s.pins.filter { it.url != url } else s.pins + Pin(url, title)) }
        say(if (had) "Unpinned" else "Pinned")
    }

    // ---- web views ----

    /**
     * Making a web view takes long enough to drop frames, so one is made ahead, while nothing is moving. It has to be made for the
     * window it will be shown in: passwords filled in by the phone go to the window a view was made for, and are lost if that is none.
     */
    private var spare: TouchWebView? = null
    /** Someone is typing a search: the way to the search engine is opened while they do. */
    @OptIn(androidx.webkit.Profile.ExperimentalPreconnect::class)
    fun readySearch(private: Boolean) {
        if (!prefs.suggestions || private && !multiProfile || !WebViewFeature.isFeatureSupported(WebViewFeature.PRECONNECT)) return
        runCatching { ProfileStore.getInstance().getOrCreateProfile(if (private) PRIVATE else androidx.webkit.Profile.DEFAULT_PROFILE_NAME).preconnect(Uri.parse(searchUrl("a", private)).let { "${it.scheme}://${it.authority}" }) }
    }
    fun warm() {
        if (spare == null) android.os.Looper.myQueue().addIdleHandler { if (activity != null) spared(); false }
    }
    private fun spared() = spare ?: TouchWebView(MutableContextWrapper(activity ?: app)).also { v -> spare = v; v.webViewClient = SafeClient { unspare(v) } }
    /** Its process is gone, and nothing can be shown in it any more. */
    private fun unspare(v: TouchWebView? = spare) { if (v == null) return; if (spare === v) spare = null; v.post { v.destroy() } }
    private val View.window get() = (context as MutableContextWrapper).baseContext
    /** [a] is closing for good. */
    fun leave(a: android.app.Activity) { if (spare?.window === a) unspare() }
    /** A new window can't have passwords filled in on pages made for the one before it. They load again, unless that would lose something. */
    fun renew() = pages.values.filter { it.app == null && !it.private && !it.dirty && it.media?.playing != true }.forEach { pages.remove(it.tabId); destroy(it) }
    /** When the pages of tabs last lost their process. */
    private val lost = mutableMapOf<String, Long>()

    fun ensure(t: Tab): Page = pages.getOrPut(t.id) { make(t.id, t.private, t.url, t.title) }

    private fun make(id: String, private: Boolean, url: String, title: String = "", site: SiteApp? = null): Page {
        if (spare != null && spare?.window !== activity) unspare()
        val v = spare?.also { spare = null } ?: TouchWebView(MutableContextWrapper(activity ?: app))
        if (private) WebViewCompat.setProfile(v, PRIVATE)
        return Page(id, private, v, site).also { p ->
            p.url = url; p.title = title; p.host = hostOf(url)
            setup(p)
            if (site != null) standalone(p, site.site)
            if (url.isNotEmpty() && guard(p, url)) v.loadUrl(url)
        }
    }

    // ---- installed sites ----

    /** Starts the site [id], or finds it running. [at] is where it was when Android last put it away. */
    fun run(id: String, site: Site, at: String?): SiteApp = sites.getOrPut(id) {
        SiteApp(id, site).also { s -> val p = make("site-$id", false, prepare(at?.takeIf { site.holds(it) } ?: site.start), site.name, s); pages[p.tabId] = p; s.stack += p }
    }

    fun quit(s: SiteApp) {
        s.stack.toList().forEach { pages.remove(it.tabId); destroy(it) }; s.stack.clear(); sites.remove(s.id)
        if (holding?.first == s.id) holding = null; if (asking?.first == s.id) ask?.let { asking = null; it.no() }; if (filling?.first == s.id) { filling = null; fullscreenDone = null }
        if (front == s.id) front = null
    }

    /** Takes away a page that lies on top. The site's own page always stays. */
    private fun pop(p: Page) { val s = p.app ?: return; if (s.stack.size > 1 && s.stack.remove(p)) { pages.remove(p.tabId); destroy(p) } }

    /** One step back in an installed site. False when there is nothing to go back to. */
    fun back(s: SiteApp): Boolean {
        val p = s.top ?: return false
        if (p.view.canGoBack()) { p.failure = null; p.view.copyBackForwardList().let { l -> l.getItemAtIndex(l.currentIndex - 1)?.url?.let { arm(p, it) } }; p.view.goBack(); return true }
        if (s.stack.size > 1) { pop(p); return true }
        return false
    }

    /** From someone else's site back to the installed one: to where it was left, or else to its start. */
    fun home(s: SiteApp) {
        val p = s.top ?: return
        if (s.stack.size > 1) return pop(p)
        p.failure = null
        val l = p.view.copyBackForwardList(); val i = (l.currentIndex - 1 downTo 0).firstOrNull { l.getItemAtIndex(it).url.let { u -> u.startsWith("http") && s.site.holds(u) } }
        if (i != null) { arm(p, l.getItemAtIndex(i).url); p.view.goBackOrForward(i - l.currentIndex) } else if (guard(p, s.site.start)) p.view.loadUrl(prepare(s.site.start))
    }

    /** Sites look for this to know they needn't suggest installing themselves again. */
    private fun standalone(p: Page, s: Site) {
        if (!WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) return
        val u = Uri.parse(s.start); val mode = if (s.full) "fullscreen" else "standalone"
        runCatching { WebViewCompat.addDocumentStartJavaScript(p.view, "(()=>{const m=window.matchMedia;window.matchMedia=function(q){return m.call(window,String(q).replace(/\\(\\s*display-mode\\s*:\\s*([a-z-]+)\\s*\\)/g,(_,d)=>d==='$mode'?'(min-width:0px)':'(max-width:0px)'))}})()", setOf("${u.scheme}://${u.authority}")) }
    }

    private val mobileUa by lazy { WebSettings.getDefaultUserAgent(app).replace("; wv", "").replace(Regex("""Version/\S+ """), "") }
    private val desktopUa by lazy { mobileUa.replace(Regex("""\(Linux[^)]*\)"""), "(X11; Linux x86_64)").replace(" Mobile ", " ") }

    @SuppressLint("SetJavaScriptEnabled")
    private fun setup(p: Page) = with(p.view) {
        settings.apply {
            domStorageEnabled = true
            setSupportMultipleWindows(true)
            javaScriptCanOpenWindowsAutomatically = false
            builtInZoomControls = true; displayZoomControls = false
            loadWithOverviewMode = true; useWideViewPort = true
            mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
            allowFileAccess = false; allowContentAccess = false
            mediaPlaybackRequiresUserGesture = true
            safeBrowsingEnabled = true
            // Going back shows the page as it was, without loading it again.
            if (WebViewFeature.isFeatureSupported(WebViewFeature.BACK_FORWARD_CACHE)) WebSettingsCompat.setBackForwardCacheEnabled(this, true)
        }
        val cookies = if (p.private) WebViewCompat.getProfile(this).cookieManager else CookieManager.getInstance()
        cookies.setAcceptThirdPartyCookies(this, false)
        if (WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) WebViewCompat.addDocumentStartJavaScript(
            this, "try{Object.defineProperty(Navigator.prototype,'globalPrivacyControl',{get:()=>true,configurable:true})}catch(e){}", setOf("*"))
        if (WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) WebViewCompat.addDocumentStartJavaScript(this, js("blobs"), setOf("*"))
        if (WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) WebViewCompat.addDocumentStartJavaScript(this, js("still"), setOf("*"))
        importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_YES
        setBackgroundColor(Color.WHITE)
        configure(p)
        webViewClient = Client(p); webChromeClient = Chrome(p)
        setDownloadListener { url, ua, disposition, mime, _ -> offerDownload(p, url, ua, disposition, mime) }
        setOnLongClickListener {
            val h = hitTestResult
            when (h.type) {
                WebView.HitTestResult.SRC_ANCHOR_TYPE -> { lookUnder(p, h.extra); true }
                WebView.HitTestResult.IMAGE_TYPE -> { held = Held(p, null, h.extra); true }
                WebView.HitTestResult.SRC_IMAGE_ANCHOR_TYPE -> {
                    val image = h.extra
                    requestFocusNodeHref(android.os.Handler(android.os.Looper.getMainLooper()) { m -> held = Held(p, m.data.getString("url"), image); true }.obtainMessage())
                    true
                }
                WebView.HitTestResult.UNKNOWN_TYPE -> { lookUnder(p); false }
                else -> false
            }
        }
        onPinch = { k, done ->
            if (p.app != null) { if (done && k < 0.85f) p.app.menu = true }
            else if (!prefs.summarize) { if (done && k < 0.8f) showTabs() }
            else if (summary?.leaving == true) {}
            else if (!done) { if (summary == null) fold(p); summary?.pull = 1.25f * (1f - kotlin.math.exp(-1.5f * (1f - k).coerceAtLeast(0f))) }
            else if (k < 0.85f) summarize() else summary?.let { it.leaving = true }
        }
        onSwipe = { d -> if (d < 0) { if (p.app != null) back(p.app) else back() } else if (canGoForward()) goForward() }
        onPull = { k, done ->
            if (!done) p.pull.floatValue = k
            else if (k < 1f) p.pull.floatValue = 0f
            else {
                val go = { p.refreshing = true; p.pull.floatValue = 0f; reload(of = p) }
                // Pages fill in fields of their own as well, so it only asks when someone has had the keyboard on one.
                if (!edited) go() else launch { probe(); if (!p.dirty) go() else { p.pull.floatValue = 0f; ask = Ask("Refresh this page?", "What you typed on it will be lost.", "Refresh") { go() } } }
            }
        }
        onScroll = { dy, end ->
            scrolled = android.os.SystemClock.uptimeMillis()
            if (looking?.isActive != true) looking = launch { while (android.os.SystemClock.uptimeMillis() - scrolled < 250) delay(250); probe() }
            val hide = saved.rule(p.host).hideBar == true
            val from = heldAt
            if (prefs.collapseBar && prefs.collapseStay && !hide) {
                // Only a finger folds the buttons away, so a page that moves by itself can't undo a tap on the bubble.
                if (loading == null && from != null && kotlin.math.abs(scrollY - from) > 24) p.collapsed = true
            } else if (loading == null && (prefs.collapseBar || hide)) {
                if (end || dy > 6) p.collapsed = true else if (dy < (if (hide) -45 else -12)) p.collapsed = false
            }
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    fun configure(p: Page) {
        val r = saved.rule(p.host)
        p.blocking = r.blocking != false && !p.unblockedOnce
        arm(p, p.url)
        p.view.swipe = prefs.swipeNav; p.view.pullable = prefs.pullRefresh
        p.view.settings.apply {
            if (javaScriptEnabled != (r.js != false)) javaScriptEnabled = r.js != false
            val ua = if (r.desktop == true) desktopUa else mobileUa
            if (userAgentString != ua) {
                userAgentString = ua
                if (WebViewFeature.isFeatureSupported(WebViewFeature.USER_AGENT_METADATA)) {
                    val m = WebSettingsCompat.getUserAgentMetadata(this)
                    WebSettingsCompat.setUserAgentMetadata(this, UserAgentMetadata.Builder(m)
                        .setBrandVersionList(m.brandVersionList.filter { it.brand != "Android WebView" })
                        .setMobile(r.desktop != true && " Mobile " in mobileUa).setPlatform(if (r.desktop == true) "Linux" else "Android").build())
                }
            }
            if (WebViewFeature.isFeatureSupported(WebViewFeature.ALGORITHMIC_DARKENING)) WebSettingsCompat.setAlgorithmicDarkeningAllowed(this, r.dark == true)
        }
    }

    /** Sites that lock their pages unless Ad-Shield may run, until the app closes. */
    private val eased: MutableSet<String> = java.util.concurrent.ConcurrentHashMap.newKeySet()

    private fun shields(host: String?) = saved.rule(host).blocking != false

    /** Readies the page's own share of the blocking before [url] loads, so ads are hidden from the first frame. */
    private fun arm(p: Page, url: String) {
        if (!WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) return
        val host = runCatching { Uri.parse(url).host?.lowercase() }.getOrNull()
        val key = if (host == null || blocker.version == 0 || !shields(hostOf(url)) || p.unblockedOnce) "" else "$host ${blocker.version} ${blocker.filters.mode(url)} ${baseDomain(host) in eased}"
        val gentle = fragile.table(); val full = if (gentle == null) key else "$key|$gentle|${fragile.provenChanges}"
        if (full == p.shieldFor) return
        val shield = synchronized(scripts) { js("shield") }
        val own = if (key.isEmpty()) null else blocker.script(url, host!!, shield, baseDomain(host) in eased)
        val made = buildList {
            if (gentle != null) add(synchronized(scripts) { js("gentle").replace("// SHADERS", js("shaders")) }.replace("LEVELS", gentle).replace("'SURE'", "'${fragile.proven()}'") to "*")
            if (own == null) return@buildList
            add(own to "*")
            // Players inside other pages show the same ads as the site they come from.
            for (h in players) if (h != host) add(blocker.script("https://$h/embed/x", h, shield) to "https://$h")
        }
        val put = Runnable {
            p.shield.forEach { it.remove() }; p.shieldFor = full;
            p.shield = made.map { (code, where) -> WebViewCompat.addDocumentStartJavaScript(p.view, code, setOf(where)) }
        }
        p.rearm = put to own
        if (Looper.myLooper() == Looper.getMainLooper()) return put.run()
        // The page's answer is held back for the moment this takes.
        val done = java.util.concurrent.CountDownLatch(1)
        Handler(Looper.getMainLooper()).post { if (pages[p.tabId] === p) runCatching { put.run() }; done.countDown() }
        done.await(2, java.util.concurrent.TimeUnit.SECONDS)
    }

    /** Network thread. An answer for a request that must not go out, or null to let it through. */
    private fun stop(r: WebResourceRequest, from: String?, p: Page?): WebResourceResponse? =
        // Whatever goes wrong in here would close the whole app. An ad that gets through is the smaller harm.
        runCatching { judge(r, from, p) }.getOrNull()

    /** [from] is unknown for some requests of a site's service worker. */
    private fun judge(r: WebResourceRequest, from: String?, p: Page?): WebResourceResponse? {
        val u = r.url.toString(); if (!u.startsWith("http")) return null
        val accept = r.requestHeaders.entries.firstOrNull { it.key.equals("Accept", true) }?.value.orEmpty(); val path = r.url.path.orEmpty().lowercase()
        val kind = when {
            accept.startsWith("text/css") || path.endsWith(".css") -> Kind.STYLE
            accept.startsWith("image/") -> Kind.IMAGE
            accept.startsWith("text/html") -> Kind.FRAME
            path.endsWith(".js") || path.endsWith(".mjs") -> Kind.SCRIPT
            path.substringAfterLast('.') in setOf("woff", "woff2", "ttf", "otf") -> Kind.FONT
            path.substringAfterLast('.') in setOf("mp4", "webm", "m3u8", "mpd", "ts", "m4s", "mp3") -> Kind.MEDIA or Kind.FETCH
            r.method != "GET" -> Kind.FETCH or Kind.OTHER
            else -> Kind.SCRIPT or Kind.FETCH or Kind.MEDIA or Kind.OTHER
        }
        val to = baseDomain(r.url.host.orEmpty()); val site = from?.let(::baseDomain)
        if (to == "error-report.com" && path == "/modal" && p != null && site != null && eased.add(site)) {
            // The site has put up a wall that demands its ads. Start again without touching the service behind it: a page with a few ads beats none.
            scope.launch { if (pages[p.tabId] === p) reload(true, p) }
            return WebResourceResponse("text/html", "utf-8", ByteArrayInputStream(ByteArray(0)))
        }
        if (site != null && site in eased && (to in adShield || to == "error-report.com")) return null
        if (!blocker.settled().blocks(u, from, kind)) return null
        if (p != null) { scope.launch { p.blocked++ }; if (kind == Kind.IMAGE || kind == Kind.FRAME) { if (p.stopped.size < 400) p.stopped += u } }
        val stub = when { "/sdkloader/ima3" in path -> "ima"; path.endsWith("/tag/js/gpt.js") -> "gpt"; path.endsWith(".js") && to in adShield && "/session/" !in path -> "adshield"; else -> null }
        if (stub != null) return WebResourceResponse("text/javascript", "utf-8", ByteArrayInputStream(synchronized(scripts) { js(stub) }.toByteArray()))
        if (kind == Kind.FRAME) return WebResourceResponse("text/html", "utf-8", ByteArrayInputStream(ByteArray(0)))
        // No body at all counts as a failed request, which is what pages expect of something blocked.
        return WebResourceResponse(null, null, null)
    }

    /**
     * Does [act] to a page once the web view is done with what it is telling the app. While it asks about an address, a new tab may
     * be only half made: sending it elsewhere, stopping it or closing it at that moment ends the whole app. View.post won't do, as
     * that waits until the page is on screen.
     */
    private fun after(p: Page, act: () -> Unit) { Handler(Looper.getMainLooper()).post { if (!p.gone) act() } }

    private var keeping: Job? = null
    /** Writes sign-ins to storage soon after a page changes. Left alone that takes up to half a minute, and is lost if the app ends before then. */
    private fun keepCookies(p: Page) {
        if (p.private || keeping?.isActive == true) return
        keeping = scope.launch { delay(1500); withContext(Dispatchers.IO) { CookieManager.getInstance().flush() } }
    }

    private fun adPopup(p: Page, url: String): Boolean {
        val from = p.opener ?: return false
        if (!shields(from) || !url.startsWith("http") || !blocker.filters.blocks(url, from, Kind.POPUP)) return false
        p.opener = null
        after(p) { p.view.stopLoading(); close(p.tabId, true); say("Blocked a pop-up ad") }
        return true
    }

    private val scripts = java.util.concurrent.ConcurrentHashMap<String, String>()
    fun js(name: String) = scripts.getOrPut(name) { app.assets.open("js/$name.js").bufferedReader().readText().lines().dropWhile { it.startsWith("//") }.joinToString("\n") }

    /** Pushes the user's own choices for a site into the page: zoom, colour, custom CSS and zapped elements. */
    suspend fun restyle(p: Page) {
        val r = saved.rule(p.host)
        val css = buildString {
            if ((r.zoom ?: 100) != 100) append("html{zoom:${(r.zoom ?: 100) / 100f}}")
            r.tint?.let {
                val c = "#%06X".format(it and 0xFFFFFF)
                append("html::after{content:'';position:fixed;inset:0;background:$c;opacity:.38;mix-blend-mode:multiply;pointer-events:none;z-index:2147483647}")
            }
            r.hidden.forEach { append("$it{display:none!important}") }
            append(r.css)
        }
        p.run(js("style"), "site", css)
    }

    private suspend fun cosmetics(p: Page) {
        if (!p.blocking) return
        if (prefs.cookies) p.run(js("consent"))
        val on = p.run(js("collapse"), synchronized(p.stopped) { JSONArray(p.stopped.toList()) }.toString())
        // Reached by a road that gave no warning, such as a redirect or the back button.
        val host = runCatching { Uri.parse(p.view.url).host?.lowercase() }.getOrNull()
        if (on == "" && host != null && blocker.version > 0 && !blocker.filters.spares(p.url)) {
            val script = withContext(Dispatchers.Default) { blocker.script(p.url, host, js("shield"), baseDomain(host) in eased) }
            p.view.evaluateJavascript(script, null)
        }
    }

    /** Pages often bring in a bar of their own while they scroll, so there is a look as soon as that is over. */
    private var looking: Job? = null; private var scrolled = 0L
    private suspend fun probe() {
        for (p in pages.values.toList()) {
            val here = onScreen(p)
            if (!here && p.media == null) continue
            if (p.failure != null || p.url.isEmpty()) continue
            if (p.blocking && here && p.ready && !p.game) p.run(js("collapse"), synchronized(p.stopped) { JSONArray(p.stopped.toList()) }.toString())
            val o = runCatching { JSONObject(p.run(js("probe")) ?: return@runCatching null) }.getOrNull() ?: continue
            p.play(here && o.optBoolean("canvas"))
            // What was playing when its tab was left keeps its player, also once it has stopped; only the cross takes it away.
            if (!here && p.media?.playing == true) lastMedia = p
            val media = o.optJSONObject("media")?.let { Media(it.optBoolean("playing"), it.optDouble("rate", 1.0).toFloat(), it.optBoolean("video")) }
            if (media != null) { p.media = media; p.silent = 0 } else if (p.media != null && (here && mini != p.tabId || ++p.silent >= 6)) p.media = null
            p.article = o.optBoolean("article")
            p.lang = langCode(o.optString("lang"))
            // What fills the screen right now says nothing about the page behind it.
            if (filling == null) { p.bar = cssColor(o.optString("bg")); p.under = cssColor(o.optString("under")) }; p.file = o.optBoolean("file")
            if (o.optBoolean("foot")) { p.foot = true; p.footless = 0 } else if (p.foot && ++p.footless >= 2) p.foot = false
            val dirty = o.optBoolean("dirty")
            if (dirty != p.dirty) { p.dirty = dirty; setTab(p.tabId) { it.copy(dirty = dirty) } }
        }
    }

    fun mediaPage(): Page? = if (floating != null) null else pages.values.firstOrNull { it.app == null && it.media?.playing == true } ?: lastMedia?.takeIf { pages[it.tabId] === it && it.media != null }
    private var lastMedia: Page? = null
    /** The tab whose player was asked for with the button, so it shows under its own page as well. */
    var mini by mutableStateOf<String?>(null)
    /** Whose player belongs under the page [here]. */
    fun player(here: String?): Page? = if (floating != null) null else mini?.let { pages[it] }?.takeIf { m -> m.media != null && (m.media?.playing == true || mediaPage()?.takeIf { it.tabId != here }?.media?.playing != true) } ?: if (prefs.miniPlayer) mediaPage()?.takeIf { it.tabId != here } else null
    /** Puts the player away. Under its own page the sound goes on, as that page has controls too. */
    fun closePlayer(m: Page) { mini = null; if (m.tabId != currentId) { media(m, "pause"); m.media = null } }
    /** A video can only fill something while its page is the one on screen. */
    fun fromPlayer(m: Page, act: (Page) -> Unit) { if (m.tabId == currentId) act(m) else { select(m.tabId); scope.launch { delay(600); if (currentId == m.tabId) act(m) } } }
    fun media(p: Page, op: String, arg: Number? = null) { lastMedia = p; scope.launch { p.run(js("media"), op, arg); delay(150); probe() } }

    /** False when the page must not open; the page then shows why. */
    private fun guard(p: Page, url: String): Boolean {
        if (adPopup(p, url)) return false
        val h = hostOf(url) ?: return true
        arm(p, url)
        val base = generateSequence(h) { it.substringAfter('.', "").ifEmpty { null } }
        if (base.any { it in prefs.blockedSites }) {
            p.url = url; p.failure = Failure(url, "You blocked this site", "$h is on your blocked sites list.", blockedHost = h); return false
        }
        return true
    }

    fun back() {
        val p = page ?: return
        when {
            p.failure != null && !p.view.canGoBack() -> close(p.tabId, true)
            p.view.canGoBack() -> { p.failure = null; p.view.copyBackForwardList().let { l -> l.getItemAtIndex(l.currentIndex - 1)?.url?.let { arm(p, it) } }; p.view.goBack() }
            current?.parent?.let { id -> all.any { it.id == id } } == true -> close(p.tabId, true)
        }
    }
    fun canBack() = page?.canBack == true || current?.parent?.let { id -> all.any { it.id == id } } == true

    fun reload(blocking: Boolean = true, of: Page? = page) {
        val p = of ?: return
        val f = p.failure
        p.unblockedOnce = !blocking; p.failure = null; p.stale = false; configure(p)
        // A page can be stopped halfway, or never have got anywhere; both still have to start again.
        p.view.stopLoading(); p.progress = 5
        val u = f?.url ?: p.url
        if (f != null || p.view.url == null || p.view.url == "about:blank") { if (guard(p, u)) p.view.loadUrl(u) } else p.view.reload()
    }

    /** The tabs are about to come up from the page on screen, which shrinks into its card. */
    var rising = false
    /** The tab whose card is growing back into its page. */
    var diving: String? = null
    fun showTabs() {
        diving = null; front()
        if (prefs.tabStyle == 3 && ui == Ui.Page && page?.ready == true) snapshot { if (ui == Ui.Page) { rising = true; tidy(); loadShots(); ui = Ui.Tabs } }
        else { snapshot(); tidy(); loadShots(); ui = Ui.Tabs }
    }

    fun forget(host: String) {
        fragile.forget(host)
        val base = baseDomain(host)
        WebStorage.getInstance().run { listOf("https://$host", "https://www.$host", "https://m.$host", "https://$base").forEach { deleteOrigin(it) } }
        val cm = CookieManager.getInstance()
        for (u in setOf(host, "www.$host", base)) cm.getCookie("https://$u")?.split(';')?.forEach { c ->
            val n = c.substringBefore('=').trim()
            for (d in listOf("", "; Domain=$u", "; Domain=.$base")) for (s in listOf("", "; Secure")) cm.setCookie("https://$u", "$n=; Max-Age=0; Path=/$d$s")
        }
        cm.flush()
        val ids = saved.tabs.filter { hostOf(it.url) == host }.map { it.id }
        update { s -> s.copy(rules = s.rules - host, history = s.history.filter { hostOf(it.url) != host }, closed = s.closed.filter { hostOf(it.url) != host }) }
        pages.values.filter { it.tabId in ids || it.app != null && it.host == host }.forEach { it.view.reload() }
        say("Forgot $host")
    }

    fun clearData(history: Boolean, cookies: Boolean, cache: Boolean) {
        if (history) update { it.copy(history = emptyList(), closed = emptyList()) }
        if (cookies) { CookieManager.getInstance().removeAllCookies(null); WebStorage.getInstance().deleteAllData() }
        if (cache) (pages.values.firstOrNull { !it.private }?.view ?: spared()).clearCache(true)
        say("Cleared")
    }

    fun say(text: String, action: String? = null, run: () -> Unit = {}) { notice = Notice(text, action, run = run) }
    private fun now() = System.currentTimeMillis()

    fun launch(block: suspend CoroutineScope.() -> Unit) = scope.launch(block = block)

    fun copy(label: String, text: String) {
        app.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText(label, text))
    }

    // ---- summary ----

    /** Takes a picture of the page and holds it, ready to shrink. */
    private fun fold(p: Page) {
        if (p.view.width == 0 || p.failure != null || !p.ready) return
        summary = Summary(p.tabId, p.title.ifBlank { p.host ?: "This page" }, p.host ?: "", p.url)
    }

    fun summarize() {
        val p = page ?: return
        if (summary?.tabId != p.tabId) fold(p)
        val s = summary ?: return
        s.open = true
        s.job = scope.launch {
            val found = p.run(js("extract"))
            val text = withContext(Dispatchers.Default) { runCatching { JSONObject(found!!).optString("text") }.getOrDefault("") }.ifBlank { p.run("function(){return document.body.innerText}").orEmpty() }
            s.text = text
            if (withContext(Dispatchers.Default) { text.split(Regex("\\s+")).size } < 40) { s.status = "There isn't enough text on this page to summarize."; return@launch }
            val writer = withContext(Dispatchers.Default) { summarizer.writer(p.private) }
            if (writer != null) {
                s.writer = writer; s.status = "Summarizing…"
                val lang = translator.detect(text.take(1000), p.lang)
                val ok = runCatching { summarizer.stream(writer, p.title, text, lang) { s.parts = summaryParts(it) } }.onFailure { if (it is CancellationException) throw it; if (it is Trouble) say(it.why) }.isSuccess
                if (ok && s.parts.isNotEmpty()) { s.status = null; return@launch }
                s.writer = null
            }
            s.parts = withContext(Dispatchers.Default) { keyPoints(text) }.mapIndexed { i, t -> Part(null, t, lead = i == 0) }
            s.status = if (s.parts.isEmpty()) "There isn't enough text on this page to summarize." else null
        }
    }

    /** Folds the page up and goes straight to the question field. */
    fun askPage() { summarize(); summary?.asking = true }

    /** Answers from the page alone: written by the model where the phone has one, and quoted from the page elsewhere. */
    fun ask(s: Summary, question: String) {
        val text = question.trim().take(300); if (text.isEmpty()) return
        val q = Question(text); s.talk += q
        val last = s.answering
        s.answering = scope.launch(s.work) {
            // The model does one thing at a time.
            last?.join(); s.job?.join()
            val before = s.talk.takeWhile { it !== q }.lastOrNull { it.done && it.found && it.byModel }
            if (s.text.isBlank()) { q.answer = "There's no text on this page to answer from."; q.done = true; return@launch }
            val writer = withContext(Dispatchers.Default) { summarizer.writer(page?.takeIf { it.tabId == s.tabId }?.private != false) }
            if (writer != null) {
                q.writer = writer
                val from = withContext(Dispatchers.Default) { passagesFor(if (before == null) text else "$text ${before.text}", s.text, if (writer.own != null) 30_000 else 8000) }
                val ok = runCatching { summarizer.answer(writer, s.title, from, text, before) { q.answer = it.replace("**", "") } }.onFailure { if (it is CancellationException) throw it; if (it is Trouble) say(it.why) }.isSuccess
                if (ok && q.answer.isNotBlank()) { q.answer = q.answer.trim(); q.found = true; q.done = true; return@launch }
                q.writer = null
            }
            val quotes = withContext(Dispatchers.Default) { quotesFor(text, s.text) }
            q.found = quotes.isNotEmpty(); q.answer = if (q.found) quotes.joinToString("\n\n") else "Nothing on this page seems to be about that. Try other words."; q.done = true
        }
    }

    // ---- translation ----

    fun translateTarget() = prefs.translateTo.ifEmpty { langCode(java.util.Locale.getDefault().toLanguageTag()) }.let { if (translator.supported(it)) it else "en" }
    fun offersTranslation(p: Page) = "translate" in prefs.smart && p.translated == null && translator.supported(p.lang) && p.lang != translateTarget()

    fun showOriginal(p: Page) { p.translation?.cancel(); p.translated = null; scope.launch { p.run(js("translate"), "restore", null) } }

    fun translate(p: Page, to: String = translateTarget()) {
        p.translation?.cancel()
        p.translation = scope.launch {
            try {
                p.run(js("translate"), "restore", null); p.translated = null
                val from = translator.detect(p.run(js("translate"), "sample", null).orEmpty().ifBlank { " " }, p.lang)
                if (from == null) { say("Can't tell what language this page is in"); return@launch }
                if (from == to) { say("This page is already in ${translator.nameOf(to)}"); return@launch }
                val need = translator.missing(from, to)
                if (need.isNotEmpty()) {
                    val names = need.joinToString(" and ") { translator.nameOf(it) }
                    val ok = CompletableDeferred<Boolean>()
                    ask = Ask("Download $names?", "Translating needs about 30 MB per language, once. Google supplies the files; the translating happens on your phone.", "Download", no = { ok.complete(false) }) { ok.complete(true) }
                    if (!ok.await()) return@launch
                    say("Downloading $names…")
                    need.forEach { translator.download(it) }
                }
                p.translated = to
                // Follows the reader down the page, and picks up text that arrives later.
                while (true) {
                    val batch = JSONArray(p.run(js("translate"), "take", null) ?: "[]")
                    if (batch.length() == 0) { delay(600); continue }
                    val out = JSONArray()
                    for (i in 0 until batch.length()) {
                        val g = batch.getJSONArray(i)
                        val parts = (0 until g.length()).map { g.getJSONArray(it).getString(0) }
                        val alone = parts.mapIndexed { k, t -> if (parts.size > 1 && g.getJSONArray(k).getBoolean(1) && t.isNotBlank()) translator.translate(from, to, t.trim()) else null }
                        out.put(JSONArray().put(i).put(JSONArray(spread(translator.translate(from, to, parts.joinToString("").trim()), parts, alone))))
                    }
                    p.run(js("translate"), "put", out)
                }
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) { p.translated = null; p.run(js("translate"), "restore", null); say("Translation didn't work. Check your connection and free space.") }
        }
    }

    // ---- downloads ----

    private fun uaOf(p: Page?) = p?.view?.settings?.userAgentString ?: mobileUa
    private fun jar(private: Boolean): CookieManager = if (private && multiProfile) ProfileStore.getInstance().getOrCreateProfile(PRIVATE).cookieManager else CookieManager.getInstance()
    private fun cookiesOf(private: Boolean): (String) -> String? {
        val c = jar(private)
        return { u -> c.getCookie(u) }
    }

    private fun offerDownload(p: Page, url: String, ua: String, disposition: String?, mime: String?) {
        if (saved.rule(p.host).downloads == false) { say("Downloads are off for ${p.host}"); return }
        if (p.glance) { p.failure = Failure(url, "This link is a file", "Choose Download Linked File to save it."); return }
        // A tab that only ever led to this file has nothing to show, so it goes once the question is answered.
        val empty = p.view.copyBackForwardList().size == 0
        val done = { if (empty) close(p.tabId, true) }
        // What a page made is only within its own reach, not within that of the empty tab it opened for it.
        val maker = if (empty) all.firstOrNull { it.id == p.tabId }?.parent?.let { pages[it] } ?: p else p
        val web = url.startsWith("http"); val id = if (web || url.startsWith("data:")) null else grabber.hold(maker, url)
        scope.launch {
            val hint = dispositionName(disposition) ?: withTimeoutOrNull(700) { grabber.nameOf(maker, url) }
            val kind = mime?.ifBlank { null } ?: if (url.startsWith("data:")) url.substring(5).substringBefore(',').substringBefore(';') else null
            val guess = URLUtil.guessFileName(if (web) url else "https://a/download", if (web) disposition else null, kind)
            val name = safeName(when { hint == null -> guess; '.' in hint || kind == null -> hint; else -> hint + "." + guess.substringAfterLast('.', "bin") })
            ask = Ask("Download this file?", "$name\nfrom ${hostOf(if (web) url else maker.url) ?: "this page"}", "Download", no = { if (id != null) grabber.drop(maker, id); done() }) {
                if (web) download(url, name, mime, ua, p.private, maker.url, p) else saveOwn(maker, url, name, kind.orEmpty(), id)
                // Its file has to be out of the page before the page may go.
                if (!empty || maker !== p) done()
            }
        }
    }

    /** [name] and [mime] are looked up first when they aren't known. */
    fun download(url: String, name: String? = null, mime: String? = null, ua: String = uaOf(seen), private: Boolean = front == null && inPrivate, from: String? = seen?.url, page: Page? = seen) {
        if (!url.startsWith("http")) { if (page != null) saveOwn(page, url, name ?: "download", mime.orEmpty()) else say("That file is gone. Try again from its page"); return }
        if (isPieced(url)) { say(PIECED); return }
        if (name == null) { say("Starting the download"); scope.launch {
            val a = grabber.about(url, ua, from, cookiesOf(private))?.takeIf { it.code in 200..299 }; val n = dispositionName(a?.disposition) ?: URLUtil.guessFileName(url, a?.disposition, a?.mime)
            download(url, safeName(n), a?.mime, ua, private, from, page)
        }; return }
        runCatching {
            val r = DownloadManager.Request(url.toUri()).setTitle(name).setMimeType(mime?.ifBlank { null })
                .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                .setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, safeName(name))
                .addRequestHeader("User-Agent", ua)
            cookiesOf(private)(url)?.let { r.addRequestHeader("Cookie", it) }
            refererFor(from, url)?.let { r.addRequestHeader("Referer", it) }
            val id = app.getSystemService(DownloadManager::class.java).enqueue(r)
            list(Download(id, name, url, now()), private); if (page != null) askers[id] = java.lang.ref.WeakReference(page)
            say("Downloading $name"); follow(id)
        }.onFailure { say("Couldn't start that download") }
    }

    private fun list(d: Download, private: Boolean) {
        if (private) privateDownloads.add(0, d) else update { it.copy(downloads = (listOf(d) + it.downloads).take(200)) }
        pages.values.forEach { it.collapsed = false; it.view.heldAt = null }
    }

    /** The pages downloads were started from, which get a second try at one that the phone's download service couldn't have. */
    private val askers = HashMap<Long, java.lang.ref.WeakReference<Page>>()
    /** Files the app is fetching itself: how far along each is, in hundredths, or -1 when it failed. */
    val fetching = mutableStateMapOf<Long, Int>()
    private val fetchers = HashMap<Long, Job>()
    fun stopFetching(id: Long) { fetchers.remove(id)?.cancel(); fetching.remove(id); dropDownloads { it.id == id } }

    /** Saves something only the page can reach. [id] is set when the page has been asked to keep it already. */
    private fun saveOwn(p: Page, url: String, name: String, mime: String, held: String? = null) {
        val n = minOf(-now(), (fetching.keys.minOrNull() ?: 0L) - 1); fetching[n] = 0; list(Download(n, name, url.take(300), now(), ""), p.private)
        say("Downloading $name"); follow(null)
        fetchers[n] = scope.launch {
            val to = if (url.startsWith("data:")) withContext(Dispatchers.Default) { dataUrl(url) }?.let { (m, b) -> val f = File.createTempFile("data", null, app.cacheDir); withContext(Dispatchers.IO) { f.writeBytes(b) }; grabber.keep(f, name, m).also { f.delete() } }
                else grabber.fromPage(p, url, held ?: grabber.hold(p, url), name) { at -> if (n in fetching) fetching[n] = (at * 100).toInt() }?.let { g -> grabber.keep(g.file, name, mime.ifEmpty { g.mime }).also { g.file.delete() } }
            fetchers.remove(n); if (to == null) fetching[n] = -1 else kept(n, to)
            if (to == null) say(if (url.startsWith("blob:") && mime.isEmpty()) PIECED else "The site wouldn't hand over that file")
        }
    }

    private fun kept(id: Long, to: Uri) {
        val i = privateDownloads.indexOfFirst { it.id == id }
        if (i >= 0) privateDownloads[i] = privateDownloads[i].copy(own = to.toString()) else update { s -> s.copy(downloads = s.downloads.map { if (it.id == id) it.copy(own = to.toString()) else it }) }
        fetching.remove(id)
    }

    // ---- held pictures and videos ----

    /** Something may lie over a picture or a video that only the page itself can see through. [link] is what was held, if that much is known. */
    private fun lookUnder(p: Page, link: String? = null) = scope.launch {
        val o = withTimeoutOrNull(400) { runCatching { p.run(js("hold"), p.view.fingerX / p.view.width, p.view.fingerY / p.view.height)?.let(::JSONObject) }.getOrNull() }
        val image = o?.optString("image")?.ifBlank { null }; val video = if (o?.has("video") == true) o.optString("video") else null
        if (image == null && video == null && link == null || held != null || !onScreen(p)) return@launch
        if (link == null) p.view.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS)
        held = Held(p, link ?: if (o == null || o.isNull("link")) null else o.optString("link").ifBlank { null }, image, video)
    }

    /** Runs [then] with the picture, or says why not. */
    private fun withPicture(h: Held, then: suspend (Grab) -> Unit) = scope.launch {
        if (h.got?.isCompleted != true) say("Getting the picture")
        val g = h.got?.await(); if (g == null) say("The site wouldn't hand over that picture") else then(g)
    }

    fun preview(h: Held): suspend () -> Bitmap? = { h.got?.await()?.let { grabber.decode(it.file, 1200) } }

    fun sharePicture(h: Held) = withPicture(h) { g ->
        val u = grabber.link(g)
        runCatching { activity!!.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType(g.mime).putExtra(Intent.EXTRA_STREAM, u).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION).apply { clipData = ClipData.newUri(app.contentResolver, g.name, u) }, null)) }.onFailure { say("Couldn't share that picture") }
    }

    fun savePicture(h: Held) = withPicture(h) { g ->
        val to = grabber.keep(g.file, g.name, g.mime); if (to == null) { say("There's no room to save that picture"); return@withPicture }
        list(Download(minOf(-now(), (saved.downloads.minOfOrNull { it.id } ?: 0L) - 1), g.name, h.image!!.take(300), now(), to.toString()), h.page.private)
        if (loading == null) loading = DONE
        say("Saved to Downloads", "Show") { openFolder() }
    }

    fun copyPicture(h: Held) = withPicture(h) { g ->
        runCatching { app.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newUri(app.contentResolver, "Image", grabber.link(g))); say("Image copied") }.onFailure { say("Couldn't copy that picture") }
    }

    /** Reads the words in the picture, on the phone. */
    fun readPicture(h: Held) = scope.launch {
        val mine = Words(null); words = mine
        val b = h.got?.await()?.let { grabber.decode(it.file, 3000) }
        val t = if (b == null) null else runCatching { translator.start(); readWords(app, b) }.getOrNull()
        // Closed again in the meantime.
        if (words !== mine) return@launch
        if (t == null) { words = null; say(if (b == null) "The site wouldn't hand over that picture" else "Couldn't read that picture") } else words = Words(t)
    }

    fun lookUpPicture(h: Held) = withPicture(h) { g ->
        say("Looking it up with Google Lens")
        val at = grabber.lens(g, uaOf(h.page), jar(h.page.private)) ?: h.image?.takeIf { it.startsWith("http") && !h.page.private }?.let { "https://lens.google.com/uploadbyurl?url=" + Uri.encode(it) }
        if (at == null) say("Couldn't reach Google Lens") else { notice = null; open(at, h.page.private, parent = h.page.tabId.takeIf { h.page.app == null }) }
    }

    /** A picture without an address of its own is opened written out in full, kept small as open tabs are remembered. */
    fun openPicture(h: Held) {
        fun show(u: String) { open(u, h.page.private, parent = h.page.tabId.takeIf { h.page.app == null }) }
        val u = h.image ?: return
        if (u.startsWith("http") || u.startsWith("data:") && u.length < 200_000) return show(u)
        withPicture(h) { g ->
            val b = grabber.decode(g.file, 1200); if (b == null) { say("Couldn't open that picture"); return@withPicture }
            show(withContext(Dispatchers.Default) { val o = java.io.ByteArrayOutputStream(); b.compress(if (b.hasAlpha() && b.width * b.height < 300_000) Bitmap.CompressFormat.PNG else Bitmap.CompressFormat.JPEG, 80, o); "data:image/${if (o.toByteArray()[0] == 0x89.toByte()) "png" else "jpeg"};base64," + java.util.Base64.getEncoder().encodeToString(o.toByteArray()) })
        }
    }

    fun saveVideo(h: Held) = scope.launch {
        val u = h.video.orEmpty(); val p = h.page
        if (u.startsWith("http")) { download(u, page = p, private = p.private, from = p.url); return@launch }
        // Some players only learn where the video is once it starts.
        if (u.isEmpty()) { say("Start the video first, then try again"); return@launch }
        val id = grabber.hold(p, u)
        // Only a video that is a whole file has one to give. Most big sites hand theirs to the player bit by bit.
        if (grabber.has(p, id)) saveOwn(p, u, "video.mp4", "video/mp4", id) else { grabber.drop(p, id); say(PIECED) }
    }

    /** Files saved from private tabs are only listed until the app closes. */
    val privateDownloads = mutableStateListOf<Download>()
    val downloads: List<Download> get() = privateDownloads + saved.downloads
    fun dropDownloads(which: (Download) -> Boolean) { privateDownloads.removeAll(which); update { s -> s.copy(downloads = s.downloads.filterNot(which)) } }

    /** Downloads the button is still waiting to tell about. */
    private val following = LinkedHashSet<Long>()
    private var follower: Job? = null
    private fun follow(id: Long?) {
        if (id != null) following += id
        loading = 0f
        if (follower?.isActive == true) return
        follower = scope.launch {
            val dm = app.getSystemService(DownloadManager::class.java); var lost = false; val done = HashSet<Long>()
            while (true) {
                var total = 0L; var got = 0L; var running = false; val failed = LinkedHashMap<Long, Int>(); val seen = HashSet<Long>()
                val ids = (following - done).toLongArray()
                if (ids.isNotEmpty()) withContext(Dispatchers.IO) { dm.query(DownloadManager.Query().setFilterById(*ids))?.use { c -> while (c.moveToNext()) {
                    val n = c.getLong(c.getColumnIndexOrThrow(DownloadManager.COLUMN_ID)); seen += n
                    when (c.getInt(c.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS))) {
                        DownloadManager.STATUS_SUCCESSFUL -> done += n
                        DownloadManager.STATUS_FAILED -> failed[n] = c.getInt(c.getColumnIndexOrThrow(DownloadManager.COLUMN_REASON))
                        else -> { running = true; total += c.getLong(c.getColumnIndexOrThrow(DownloadManager.COLUMN_TOTAL_SIZE_BYTES)).coerceAtLeast(0); got += c.getLong(c.getColumnIndexOrThrow(DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR)) }
                    }
                } } }
                for (n in ids) if (n !in seen) done += n // Cancelled, or taken out of the list.
                for ((n, why) in failed) {
                    done += n; val d = downloads.firstOrNull { it.id == n }; val p = askers.remove(n)?.get()?.takeIf { it.view.isAttachedToWindow || pages[it.tabId] === it }
                    if (d == null) continue
                    if (p != null && why != DownloadManager.ERROR_INSUFFICIENT_SPACE) {
                        // The page may be let in where the download service wasn't.
                        val private = d in privateDownloads; val file = grabber.fromPage(p, d.url, name = d.name)
                        val to = file?.let { g -> grabber.keep(g.file, d.name, g.mime).also { g.file.delete() } }
                        if (to != null) { dm.remove(n); dropDownloads { it.id == n }; list(Download(-now(), d.name, d.url, now(), to.toString()), private); continue }
                    }
                    lost = true
                    say(when (why) { DownloadManager.ERROR_INSUFFICIENT_SPACE -> "There's no room left for ${d.name}"; 401, 403 -> "The site won't give out ${d.name} (error $why)"; 404, 410 -> "${d.name} isn't there any more"; in 400..599 -> "The site couldn't send ${d.name} (error $why)"; else -> "${d.name} didn't download" })
                }
                val own = fetching.values.filter { it >= 0 }
                if (!running && own.isEmpty()) { loading = if (lost || fetching.any { it.value < 0 }) FAILED else DONE; break }
                loading = if (total > 0) (got.toFloat() / total).coerceIn(0f, 0.99f) else own.maxOrNull()?.let { (it / 100f).coerceIn(0f, 0.99f) } ?: 0f
                delay(500)
            }
            following.clear()
        }
    }
    /** The downloads window was closed: its button has done its job, unless something is still on the way. */
    fun seenDownloads() { if ((loading ?: 0f) >= DONE || loading == FAILED) { loading = null; following.clear() } }

    /** Opens the phone's file app where downloads are kept. */
    fun openFolder() {
        val uri = android.provider.DocumentsContract.buildDocumentUri("com.android.externalstorage.documents", "primary:" + Environment.DIRECTORY_DOWNLOADS)
        val folder = Intent(Intent.ACTION_VIEW).setDataAndType(uri, android.provider.DocumentsContract.Document.MIME_TYPE_DIR).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        runCatching { activity!!.startActivity(folder) }.recoverCatching { activity!!.startActivity(Intent(DownloadManager.ACTION_VIEW_DOWNLOADS)) }.onFailure { say("Look in your phone's Downloads folder") }
    }

    /** Puts the browser extension among the phone's downloads. */
    suspend fun saveExtension(): Boolean = withContext(Dispatchers.IO) {
        runCatching {
            val r = app.contentResolver; val at = android.provider.MediaStore.Downloads.EXTERNAL_CONTENT_URI
            val to = r.insert(at, android.content.ContentValues().apply { put(android.provider.MediaStore.Downloads.DISPLAY_NAME, Desk.FILE); put(android.provider.MediaStore.Downloads.MIME_TYPE, "application/zip") })!!
            app.assets.open(Desk.FILE).use { i -> r.openOutputStream(to)!!.use { i.copyTo(it) } }
        }.isSuccess
    }

    // ---- backup ----

    fun backUp(to: Uri) = scope.launch {
        // Open tabs, history and downloads stay behind: a backup is what someone set up, not where they have been.
        val s = saved.copy(tabs = emptyList(), current = null, closed = emptyList(), history = emptyList(), downloads = emptyList(), outbox = emptyList(), computers = emptyList(), deskUntil = 0)
        val ok = withContext(Dispatchers.IO) { runCatching { app.contentResolver.openOutputStream(to, "wt")!!.use { it.write(json.encodeToString(Saved.serializer(), s).toByteArray()) } }.isSuccess }
        say(if (ok) "Backup saved" else "Couldn't save the backup")
    }

    fun restore(from: Uri) = scope.launch {
        val s = withContext(Dispatchers.IO) { runCatching { json.decodeFromString<Saved>(app.contentResolver.openInputStream(from)!!.use { it.readBytes().decodeToString() }) }.getOrNull() }
        if (s == null) { say("That isn't a SearchUP backup"); return@launch }
        ask = Ask("Restore this backup?", "Bookmarks (${s.spaces.sumOf { it.items.flat().size }}), pins (${s.pins.size}) and settings from the file replace the ones here. Open tabs and history stay.", "Restore") {
            update { it.copy(prefs = s.prefs.given(), pins = s.pins, spaces = s.spaces, rules = s.rules) }
            reloadFilters(false); pages.values.forEach { configure(it) }; say("Restored")
        }
    }

    // ---- web callbacks ----

    private fun external(p: Page, uri: Uri, gesture: Boolean) {
        val i = runCatching { if (uri.scheme == "intent") Intent.parseUri(uri.toString(), Intent.URI_INTENT_SCHEME) else Intent(Intent.ACTION_VIEW, uri) }.getOrNull() ?: return
        // A page may only reach what any app could reach: browsable activities, never a named component.
        i.addCategory(Intent.CATEGORY_BROWSABLE); i.component = null; i.selector = null
        i.flags = Intent.FLAG_ACTIVITY_NEW_TASK
        val fallback = i.getStringExtra("browser_fallback_url")?.takeIf { it.startsWith("http") }
        i.replaceExtras(null as android.os.Bundle?)
        if (!prefs.openApps || !gesture) { if (fallback != null) after(p) { if (guard(p, fallback)) p.view.loadUrl(prepare(fallback)) } else if (p.glance && !p.ready) p.failure = Failure(uri.toString(), "This link opens an app", "Open it in a new tab to go there."); return }
        ask = Ask("Open another app?", "${p.host ?: p.opener ?: "This page"} wants to open a link outside SearchUP.", "Open", no = { fallback?.let { p.view.loadUrl(prepare(it)) } }) {
            runCatching { app.startActivity(i) }.onFailure { if (fallback != null) p.view.loadUrl(prepare(fallback)) else say("No app on this phone opens that link") }
        }
    }

    private inner class Client(val p: Page) : SafeClient() {
        private var allowedCert: String? = null
        /** Where the page is headed, redirects included. Set from the network's threads as well. */
        @Volatile private var going: String? = null

        override fun shouldOverrideUrlLoading(v: WebView, r: WebResourceRequest): Boolean {
            val u = r.url.toString()
            if (r.url.scheme !in setOf("http", "https", "about", "data", "blob")) { if (r.isForMainFrame || r.hasGesture()) external(p, r.url, r.hasGesture() || r.isRedirect && !p.glance); return true }
            if (!r.isForMainFrame) return false
            going = u
            if (!guard(p, u)) return true
            val clean = prepare(u)
            if (clean != u && r.method == "GET") { after(p) { v.loadUrl(clean) }; return true }
            return false
        }

        override fun onPageStarted(v: WebView, url: String, icon: Bitmap?) { p.view.edited = false;
            // Its settings go by its address, so that comes first.
            val h = hostOf(url); p.url = url
            if (h != p.host) { p.host = h; p.unblockedOnce = false; p.icon = null; configure(p) }
            p.blocked = 0; p.article = false; p.lang = ""; p.translation?.cancel(); p.translated = null; p.collapsed = false; p.view.heldAt = null; p.docHost = hostOf(url); if (adPopup(p, url)) return; p.log.clear()
            if (p.failure?.url != url) p.failure = null
            // A tapped link has its place made before the app hears of it, and what is readied after that never gets there. So once more, for a
            // reload and the site's next pages. The first one looks after itself: gentle.js knows every site's level, and the ads are seen to here.
            p.rearm?.let { (put, own) -> p.rearm = null; own?.let { v.evaluateJavascript(it, null) }; val key = p.shieldFor; v.postDelayed({ if (!p.gone && p.shieldFor == key) put.run() }, 400) }
            // Between two pages the web view shows its own colour. Keep that the colour of the page being left.
            if (p.ready && p.bar != 0) v.setBackgroundColor(p.bar)
        }

        override fun onPageCommitVisible(v: WebView, url: String) {
            p.opener = null
            // What hides ads is in place before a page draws. Only a site's own look is worth holding a drawn page back for.
            val r = saved.rule(p.host); val own = (r.zoom ?: 100) != 100 || r.tint != null || r.hidden.isNotEmpty() || r.css.isNotBlank()
            scope.launch {
                val dress = scope.launch { restyle(p); cosmetics(p); probe() }
                withTimeoutOrNull(if (own) 500 else 80) { dress.join() }
                reveal(p)
            }
        }

        /** Uncovers the page once what it has drawn is really on screen. */
        private suspend fun reveal(p: Page) {
            if (pages[p.tabId] !== p) return
            withTimeoutOrNull(150) { suspendCancellableCoroutine { k -> p.view.postVisualStateCallback(0, object : WebView.VisualStateCallback() { override fun onComplete(id: Long) { if (k.isActive) k.resumeWith(Result.success(Unit)) } }) } }
            if (pages[p.tabId] !== p) return
            p.view.setBackgroundColor(Color.WHITE); p.ready = true
        }

        override fun onPageFinished(v: WebView, url: String) {
            keepCookies(p)
            scope.launch {
                restyle(p); cosmetics(p); probe(); reveal(p)
                // Consent boxes usually arrive late.
                for (wait in listOf(900L, 2500L)) { delay(wait); if (p.url == url && pages[p.tabId] === p) cosmetics(p) }
            }
        }

        override fun doUpdateVisitedHistory(v: WebView, url: String, reload: Boolean) {
            p.url = url; p.host = hostOf(url); p.canBack = v.canGoBack(); p.canForward = v.canGoForward(); keepCookies(p)
            setTab(p.tabId) { it.copy(url = url) }
            if (!p.private && !p.glance && !reload && prefs.historyDays >= 0 && url.startsWith("http")) update { s ->
                val old = s.history.firstOrNull { it.url == url }
                s.copy(history = (listOf(Visit(url, old?.title ?: "", now(), (old?.count ?: 0) + 1)) + s.history.filter { it.url != url }).take(5000))
            }
        }

        // Network thread.
        override fun shouldInterceptRequest(v: WebView, r: WebResourceRequest): WebResourceResponse? {
            if (r.isForMainFrame) going = r.url.toString()
            if (r.isForMainFrame) { p.docHost = hostOf(r.url.toString()); p.stopped.clear(); blocker.settled(); runCatching { arm(p, r.url.toString()) }; return null }
            val from = p.docHost ?: p.host
            fragile.hears(r.url, from.takeIf { !p.private })?.let { return heard(it) }
            return if (p.unblockedOnce || !shields(from)) null else stop(r, from, p)
        }

        override fun onReceivedError(v: WebView, r: WebResourceRequest, e: WebResourceError) {
            if (!r.isForMainFrame) return
            val u = r.url.toString()
            val text = when (e.errorCode) {
                ERROR_HOST_LOOKUP -> "Can't find ${r.url.host}" to "Check the spelling, or your connection."
                ERROR_CONNECT, ERROR_TIMEOUT -> "${r.url.host} isn't answering" to "The site may be down, or your connection may be slow."
                else -> "This page didn't load" to e.description.toString()
            }
            val plain = if (u.startsWith("https://")) "http://" + u.substring(8) else null
            p.failure = Failure(u, text.first, text.second, insecure = plain.takeIf { e.errorCode != ERROR_HOST_LOOKUP })
        }

        override fun onReceivedSslError(v: WebView, h: SslErrorHandler, e: SslError) {
            val host = hostOf(e.url)
            // Self-signed certificates can be accepted for devices at home, never for the open web.
            if (host != null && host == allowedCert) { h.proceed(); return }
            h.cancel()
            if (hostOf(v.url ?: p.url) != host && host != p.host) return
            p.failure = Failure(e.url, "This connection isn't secure", "$host sent a certificate that can't be verified. Someone could be reading or changing what you see.")
            if (host != null && isLocal(host) && !p.glance) ask = Ask("Open your own server?", "$host is on your network and uses a certificate that can't be verified.", "Open it") { allowedCert = host; p.failure = null; v.loadUrl(e.url) }
        }

        /** When each server was last given a password: being asked again right after means it was wrong. */
        private val tried = HashMap<String, Long>()
        override fun onReceivedHttpAuthRequest(v: WebView, h: HttpAuthHandler, host: String, realm: String?) {
            // Only the page itself may ask, on the screen. A picture or a frame from elsewhere could pass itself off as the page.
            val at = runCatching { listOf(going, v.url, p.url).firstNotNullOfOrNull { u -> u?.let(Uri::parse)?.takeIf { it.host == host } } }.getOrNull()
            if (at == null || !onScreen(p) || entering != null) { h.cancel(); return }
            val now = android.os.SystemClock.elapsedRealtime(); val again = now - (tried[host] ?: -60_000L) < 30_000
            tried[host] = now
            entering = front to Login(p.tabId, host, at.port, at.scheme == "https", again, h)
        }
        override fun onRenderProcessGone(v: WebView, d: RenderProcessGoneDetail): Boolean {
            unspare(); pages.remove(p.tabId); destroy(p)
            if (p.app != null) { val i = p.app.stack.indexOf(p); if (i >= 0) { val n = make(p.tabId, false, p.url, p.title, p.app); pages[n.tabId] = n; p.app.stack[i] = n } }
            else if (p.tabId == currentId) {
                // A page that does it again right away would only keep doing it.
                val t = all.firstOrNull { it.id == p.tabId } ?: return true
                // Behind other apps it is Android tidying up, which says nothing about the page.
                if (activity?.isShowing() != true) { ensure(t); return true }
                if (!p.private) hostOf(p.url)?.let(fragile::strain)
                val again = now() - (lost.put(p.tabId, now()) ?: 0) < 20_000
                if (!again) { ensure(t); say("The page ran out of memory and was reloaded") }
                else ensure(t.copy(url = "")).let { n -> n.url = p.url; n.host = p.host; n.failure = Failure(p.url, "This page keeps running out of memory", "It may be too heavy for this phone right now. Closing other apps can help.") }
            }
            return true
        }
    }

    private val noPoster by lazy { Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888) }

    private inner class Chrome(val p: Page) : WebChromeClient() {
        /** Android's own stand-in is a grey picture of a play button, laid over the video. An empty one lets the first frame through; see still.js. */
        override fun getDefaultVideoPoster(): Bitmap = noPoster
        override fun onProgressChanged(v: WebView, n: Int) { p.progress = n; p.canBack = v.canGoBack(); p.canForward = v.canGoForward() }
        override fun onReceivedTitle(v: WebView, t: String?) {
            p.title = t.orEmpty()
            setTab(p.tabId) { it.copy(title = p.title) }
            if (!p.private) update { s -> s.copy(history = s.history.map { if (it.url == p.url) it.copy(title = p.title) else it }) }
        }
        override fun onReceivedIcon(v: WebView, b: Bitmap?) { p.icon = b; if (b != null && !p.private) p.host?.let { Icons.put(app, it, b) } }
        override fun onConsoleMessage(m: ConsoleMessage): Boolean {
            if (prefs.devTools) { if (p.log.size > 400) p.log.removeAt(0); p.log += LogLine(m.messageLevel().name.lowercase(), m.message(), "${m.sourceId().substringAfterLast('/')}:${m.lineNumber()}") }
            return true
        }
        override fun onCreateWindow(v: WebView, dialog: Boolean, gesture: Boolean, msg: Message): Boolean {
            // The opener needs a live window even for blocked pop-ups' URLs, so catch the address in a throwaway view.
            if (!gesture) { if (!p.glance) say("Held back a pop-up from ${p.host}"); return false }
            if (p.private && !multiProfile) return false
            if (p.app != null) {
                val n = make("${p.tabId}/${java.util.UUID.randomUUID()}", false, "", site = p.app); n.opener = p.docHost ?: p.host; pages[n.tabId] = n; p.app.stack += n
                (msg.obj as WebView.WebViewTransport).webView = n.view; msg.sendToTarget(); return true
            }
            val t = Tab(private = p.private, parent = p.tabId, made = stamp())
            if (t.private) privateTabs.add(privateTabs.indexOfFirst { it.id == p.tabId } + 1, t)
            else update { s -> s.copy(tabs = s.tabs.toMutableList().apply { add(indexOfFirst { it.id == p.tabId } + 1, t) }) }
            val n = ensure(t); n.opener = p.docHost ?: p.host
            (msg.obj as WebView.WebViewTransport).webView = n.view
            msg.sendToTarget()
            select(t.id)
            return true
        }
        override fun onCloseWindow(v: WebView) { if (p.app != null || current?.parent != null) after(p) { close(p.tabId, true) } }
        override fun onShowCustomView(v: View, c: CustomViewCallback) { if (filling != null) leaveFullscreen(); filling = front to v; fullscreenDone = c }
        override fun onHideCustomView() { filling = null; fullscreenDone = null }
        override fun onShowFileChooser(v: WebView, cb: ValueCallback<Array<Uri>>, params: FileChooserParams): Boolean {
            val f = chooseFiles ?: return false
            f(params.createIntent().apply { if (params.mode == FileChooserParams.MODE_OPEN_MULTIPLE) putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true) }, cb); return true
        }
        override fun onPermissionRequest(r: PermissionRequest) {
            val need = r.resources.mapNotNull { when (it) {
                PermissionRequest.RESOURCE_VIDEO_CAPTURE -> android.Manifest.permission.CAMERA to "camera"
                PermissionRequest.RESOURCE_AUDIO_CAPTURE -> android.Manifest.permission.RECORD_AUDIO to "microphone"
                else -> null } }
            // Protected playback needs no phone permission; anything unknown is refused.
            if (need.isEmpty()) { if (r.resources.all { it == PermissionRequest.RESOURCE_PROTECTED_MEDIA_ID }) r.grant(r.resources) else r.deny(); return }
            if (p.glance) { r.deny(); return }
            val grant = r.resources.filter { it == PermissionRequest.RESOURCE_VIDEO_CAPTURE || it == PermissionRequest.RESOURCE_AUDIO_CAPTURE }.toTypedArray()
            ask = Ask("Allow ${need.joinToString(" and ") { it.second }}?", "${r.origin.host} wants to use it while this page is open.", "Allow", no = { r.deny() }) {
                needPermissions?.invoke(need.map { it.first }) { ok -> if (ok) r.grant(grant) else r.deny() } ?: r.deny()
            }
        }
        override fun onGeolocationPermissionsShowPrompt(origin: String, cb: GeolocationPermissions.Callback) {
            if (p.glance) { cb.invoke(origin, false, false); return }
            ask = Ask("Share your location?", "${hostOf(origin)} wants to know where you are.", "Share", no = { cb.invoke(origin, false, false) }) {
                needPermissions?.invoke(listOf(android.Manifest.permission.ACCESS_COARSE_LOCATION, android.Manifest.permission.ACCESS_FINE_LOCATION)) { cb.invoke(origin, it, false) } ?: cb.invoke(origin, false, false)
            }
        }
    }

    /** Fills the screen with the page's video. Pages may only do that in answer to a touch, so one is passed to it. */
    fun fullVideo(p: Page) = scope.launch {
        val at = runCatching { JSONArray(p.run(js("media"), "full", null)!!) }.getOrNull() ?: return@launch
        val x = at.optDouble(0).toFloat() * p.view.width; val y = at.optDouble(1).toFloat() * p.view.height
        delay(150) // The page's touch listeners take a frame or two to come into force.
        val t = android.os.SystemClock.uptimeMillis()
        fun send(action: Int, time: Long) { val e = android.view.MotionEvent.obtain(t, time, action, x, y, 0); e.source = android.view.InputDevice.SOURCE_TOUCHSCREEN; p.view.dispatchTouchEvent(e); e.recycle() }
        send(android.view.MotionEvent.ACTION_DOWN, t); delay(40); send(android.view.MotionEvent.ACTION_UP, t + 40)
    }

    /** The page whose video fills the picture-in-picture window. While set, the app shows that page and nothing else. */
    var floating by mutableStateOf<Page?>(null)

    /**
     * Shrinks the page's video into a floating window. The page itself is asked to show only the video, edge to edge: its own
     * full-screen mode gets cancelled when the window shrinks, which left the page and its controls in the small window.
     */
    fun floatVideo(p: Page) = scope.launch {
        val a = activity ?: return@launch
        val size = runCatching { JSONArray(p.run(js("float"), true)!!) }.getOrNull()
        if (size == null) { say("There's no video here to float"); return@launch }
        floating = p; notice = null
        delay(120) // Two or three frames, for the app's own buttons to leave.
        val w = size.optInt(0).coerceAtLeast(1); val h = size.optInt(1).coerceAtLeast(1); val shape = (w.toFloat() / h).coerceIn(0.42f, 2.38f)
        val ok = runCatching { a.enterPictureInPictureMode(floatParams(true).setAspectRatio(android.util.Rational((shape * 1000).toInt(), 1000)).build()) }.getOrDefault(false)
        if (!ok) { land(); say("Picture in Picture is turned off for SearchUP") }
    }

    private fun floatParams(playing: Boolean) = android.app.PictureInPictureParams.Builder().setActions(listOf(android.app.RemoteAction(
        android.graphics.drawable.Icon.createWithResource(app, if (playing) android.R.drawable.ic_media_pause else android.R.drawable.ic_media_play), if (playing) "Pause" else "Play", if (playing) "Pause" else "Play",
        android.app.PendingIntent.getBroadcast(app, 0, Intent(FLOAT).setPackage(app.packageName), android.app.PendingIntent.FLAG_IMMUTABLE))))

    /** The play and pause button in the small window. */
    fun floatToggle() = scope.launch {
        val p = floating ?: return@launch
        val playing = p.run("function(){return window.__mb_float ? window.__mb_float.toggle() : ''}") == "playing"
        runCatching { activity?.setPictureInPictureParams(floatParams(playing).build()) }
    }

    /** Back from picture in picture, either opened up again or closed with its cross. */
    fun land() {
        val p = floating ?: return
        floating = null
        scope.launch {
            val playing = p.run("function(){return window.__mb_float && window.__mb_float.playing() ? '1' : ''}") == "1"
            p.run(js("float"), false)
            // Only now is it certain which of the two it was. Some players stop of their own accord when they grow back.
            for (wait in listOf(350L, 500L)) {
                delay(wait)
                if (activity?.isShowing() != true) { p.run(js("media"), "hush", null); break }
                if (playing) p.run(js("media"), "play", null)
            }
            probe()
        }
    }
    private fun android.app.Activity.isShowing() = (this as? androidx.lifecycle.LifecycleOwner)?.lifecycle?.currentState?.isAtLeast(androidx.lifecycle.Lifecycle.State.STARTED) == true

    fun leaveFullscreen() { val done = fullscreenDone; fullscreenDone = null; filling = null; done?.onCustomViewHidden() }

    companion object {
        const val PRIVATE = "private"
        val adShield = setOf("html-load.com", "html-load.cc", "content-loader.com", "css-load.com", "img-load.com", "tracksunrise.com")
        val players = listOf("www.youtube.com", "www.youtube-nocookie.com")
        private const val APOLLO = "app.apollodelta.reddit"
        private const val GITSTORE = "com.deltaapps.gitstore"; private const val GITSTORE_FOLLOW = "com.deltaapps.gitstore.action.FOLLOW"
        private const val NOTES = "app.notes.android"
        private const val NOTES_SAVE = "app.notes.android.SAVE_PAGE"
        const val FLOAT = "app.mobilebrowser.FLOAT"
        const val DONE = 2f; const val FAILED = -1f
        const val PIECED = "This video is streamed in small pieces, so there's no file to save"
        fun cssColor(s: String): Int {
            val n = Regex("""[\d.]+""").findAll(s).map { it.value.toFloat().toInt().coerceIn(0, 255) }.toList()
            return if (s.startsWith("rgb") && n.size >= 3) Color.rgb(n[0], n[1], n[2]) else Color.WHITE
        }
    }
}

/** Site icons, kept on the phone: seen while browsing, or for a search shortcut or bookmark fetched from the site itself. No icon service is asked. */
object Icons {
    private val mem = mutableStateMapOf<String, Bitmap?>()
    private fun file(c: Context, host: String) = File(File(c.filesDir, "icons").apply { mkdirs() }, host.replace(Regex("[^\\w.-]"), "_") + ".png")
    fun put(c: Context, host: String, b: Bitmap) {
        if ((mem[host]?.width ?: 0) > b.width) return
        mem[host] = b
        runCatching { file(c, host).outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) } }
    }
    private val asked = mutableSetOf<String>()
    /** Gets the logo of the site behind [url] unless there is a sharp one already. Nothing but the plain request is sent: no cookies, no words. */
    suspend fun fetch(c: Context, url: String) {
        val key = logoHost(url) ?: return
        val real = runCatching { Uri.parse(url).host }.getOrNull()?.let { if (it.startsWith("m.")) "www." + it.drop(2) else it } ?: return
        if (!url.startsWith("https://") || !asked.add(key)) return
        val got = withContext(Dispatchers.IO) {
            if (file(c, key).takeIf { it.exists() }?.let { android.graphics.BitmapFactory.decodeFile(it.path) }?.let { it.width >= 48 } == true) return@withContext null
            val home = "https://$real/"
            val html = runCatching { bytes(home, 400_000, true).decodeToString() }.getOrDefault("")
            iconAddresses(home, html).firstNotNullOfOrNull { a -> runCatching { bytes(a, 500_000, false).let { android.graphics.BitmapFactory.decodeByteArray(it, 0, it.size) } }.getOrNull()?.takeIf { it.width in 16..1024 && it.height in 16..1024 } }
                ?.let { if (it.width > 192) Bitmap.createScaledBitmap(it, 192, 192 * it.height / it.width, true) else it }.also { if (it == null) asked.remove(key) }
        }
        if (got != null) put(c, key, got)
    }
    /** Off the main thread. */
    fun text(url: String) = bytes(url, 300_000, false).decodeToString()
    fun picture(url: String): Bitmap? = runCatching {
        val b = bytes(url, 3_000_000, false); val o = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
        android.graphics.BitmapFactory.decodeByteArray(b, 0, b.size, o); if (o.outWidth !in 16..4096 || o.outHeight !in 16..4096) return null
        o.inJustDecodeBounds = false; o.inSampleSize = Integer.highestOneBit((maxOf(o.outWidth, o.outHeight) / 512).coerceAtLeast(1)); android.graphics.BitmapFactory.decodeByteArray(b, 0, b.size, o)
    }.getOrNull()
    private fun bytes(url: String, limit: Int, part: Boolean): ByteArray {
        val c = java.net.URL(url).openConnection() as java.net.HttpURLConnection
        try {
            c.connectTimeout = 6000; c.readTimeout = 8000
            c.setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 10; K) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/140.0.0.0 Mobile Safari/537.36")
            if (c.responseCode != 200) error("HTTP ${c.responseCode}")
            val out = java.io.ByteArrayOutputStream(); val b = ByteArray(16384)
            c.inputStream.use { s -> while (true) { val n = s.read(b); if (n < 0) break; out.write(b, 0, n); if (out.size() > limit) { if (part) break; error("too large") } } }
            return out.toByteArray()
        } finally { c.disconnect() }
    }
    private val bares = mutableMapOf<Pair<Bitmap, Int>, Bitmap>()
    /** The logo by itself, cut out to its edges, for lying on [fill]. One that would be lost there gets a thin white line around it. */
    fun bare(b: Bitmap, fill: Int): Bitmap = bares.getOrPut(b to fill) {
        val n = 96; val s = Bitmap.createScaledBitmap(b, n, n, true); val px = IntArray(n * n).also { s.getPixels(it, 0, n, 0, 0, n, n) }.let { bareLogo(it, n) }
        val at = px.indices.filter { px[it] ushr 24 > 24 }; val whole = Bitmap.createBitmap(px, n, n, Bitmap.Config.ARGB_8888); if (at.isEmpty()) return@getOrPut whole
        val x0 = at.minOf { it % n }; val x1 = at.maxOf { it % n }; val y0 = at.first() / n; val y1 = at.last() / n
        val w = x1 - x0 + 1; val h = y1 - y0 + 1; val cut = Bitmap.createBitmap(whole, x0, y0, w, h); if (!melts(px, n, fill)) return@getOrPut cut
        val line = 5
        Bitmap.createBitmap(outlined(IntArray(w * h).also { cut.getPixels(it, 0, w, 0, 0, w, h) }, w, h, line), w + 2 * line + 2, h + 2 * line + 2, Bitmap.Config.ARGB_8888)
    }
    private val colors = mutableMapOf<Bitmap, Int?>(); private val tiles = mutableMapOf<Bitmap, Int?>()
    /** The color a logo fills its square with, if it does. */
    fun tile(b: Bitmap): Int? = tiles.getOrPut(b) { val s = Bitmap.createScaledBitmap(b, 48, 48, true); tileColor(IntArray(48 * 48).also { s.getPixels(it, 0, 48, 0, 0, 48, 48) }, 48) }
    fun color(b: Bitmap): Int? = colors.getOrPut(b) { val s = Bitmap.createScaledBitmap(b, 32, 32, true); IntArray(1024).also { s.getPixels(it, 0, 32, 0, 0, 32, 32) }.let(::mainColor) }
    fun get(c: Context, host: String): Bitmap? = mem[host] ?: run {
        if (host in mem) return null
        file(c, host).takeIf { it.exists() }?.let { android.graphics.BitmapFactory.decodeFile(it.path) }.also { b -> android.os.Handler(android.os.Looper.getMainLooper()).post { if (mem[host] == null) mem[host] = b } }
    }
}
