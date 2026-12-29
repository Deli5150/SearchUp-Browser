package app.mobilebrowser.ui

import androidx.compose.foundation.selection.toggleable
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.activity.compose.BackHandler
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.*
import androidx.compose.foundation.text.*
import androidx.compose.material.icons.Icons as I
import androidx.compose.material.icons.automirrored.outlined.*
import androidx.compose.material.icons.automirrored.rounded.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.focus.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.*
import androidx.compose.ui.layout.*
import androidx.compose.ui.platform.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.*
import androidx.compose.ui.unit.*
import androidx.compose.ui.viewinterop.AndroidView
import app.mobilebrowser.core.*
import app.mobilebrowser.web.*
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.abs

private sealed interface Hit
private data class Word(val q: String) : Hit
private data class Place(val url: String, val title: String, val why: String, val visit: Boolean = false) : Hit

private fun field(t: String) = androidx.compose.ui.text.input.TextFieldValue(t, androidx.compose.ui.text.TextRange(t.length))

@OptIn(ExperimentalLayoutApi::class)
/** The sheet that rises from the search button. [rise] runs from 0, below the screen, to 1. */
@Composable
fun SearchPanel(b: Browser, s: Ui.Search, live: Boolean, overPage: Boolean, box: SearchBox, rise: () -> Float) {
    // Going in or out of private keeps what was typed just as it was. An address that was there from the start is selected, to type over.
    val typedBefore = remember { arrayOfNulls<Pair<androidx.compose.ui.text.input.TextFieldValue, SiteSearch?>>(1) }
    val before = remember(s) { typedBefore[0].also { typedBefore[0] = null } }
    var text by remember(s) { mutableStateOf(before?.first ?: androidx.compose.ui.text.input.TextFieldValue(s.text, androidx.compose.ui.text.TextRange(0, s.text.length))) }
    var site by remember(s) { mutableStateOf(before?.second) }
    var words by remember(s) { mutableStateOf(emptyList<String>()) }
    var editing by remember { mutableStateOf<Pin?>(null) }
    var pulled by box::pulled
    val focus = remember { FocusRequester() }; val keys = LocalSoftwareKeyboardController.current
    val c = MaterialTheme.colorScheme; val dark = LocalInk.current.dark
    val q = text.text
    val asking = q.isNotBlank(); LaunchedEffect(s, asking) { if (asking && live) b.readySearch(s.private) }
    // Back to where it was opened from: the tabs stay the tabs.
    fun leave() { keys?.hide(); b.ui = if (overPage && b.current != null && b.page != null) Ui.Page else Ui.Tabs }
    BackHandler(live) { if (site != null) site = null else leave() }
    LaunchedEffect(live) { if (live) { pulled = 0f; runCatching { focus.requestFocus() }; keys?.show(); kotlinx.coroutines.delay(700); b.warm() } else keys?.hide() }

    // Leaving the app takes the keyboard away as well. That isn't someone closing the search, which is still there, as it was, on return.
    val view = LocalView.current; val here = LocalWindowInfo.current.isWindowFocused; var gone by remember { mutableStateOf(false) }; var came by remember { mutableStateOf(false) }
    val typing = WindowInsets.isImeVisible; val shown by rememberUpdatedState(typing)
    LaunchedEffect(here, live) {
        if (!live) { gone = false; came = false } else if (!here) gone = true
        else if (gone) { gone = false; came = true; if (editing == null) { runCatching { focus.requestFocus() }; keys?.show()
            // Asked too early, before the window is ready for it, the keyboard doesn't come.
            for (wait in listOf(200L, 300L)) { kotlinx.coroutines.delay(wait); if (!shown) keys?.show() } } }
    }

    val density = LocalDensity.current; val tall = LocalConfiguration.current.screenHeightDp
    val aim = WindowInsets.imeAnimationTarget.getBottom(density); val bar = WindowInsets.navigationBars.getBottom(density)
    var foot by remember(tall) { mutableIntStateOf(b.saved.keyboards[tall] ?: with(density) { (tall * 0.34f).dp.roundToPx() }) }; var alone by remember { mutableStateOf(false) }
    // On its way out the panel leaves in one piece, so only while it is up does it follow the keyboard.
    if (live) SideEffect { if (aim > bar) { alone = false; if (foot != aim) foot = aim } else if (alone && foot != 0) foot = 0 }
    LaunchedEffect(live, aim, here) {
        if (live && aim <= bar) { kotlinx.coroutines.delay(900); if (view.hasWindowFocus()) alone = true }
        else if (live) { kotlinx.coroutines.delay(500); if (b.saved.keyboards[tall] != aim) b.update { it.copy(keyboards = it.keyboards + (tall to aim)) } }
    }
    val under = animateIntAsState(maxOf(foot, bar), glide(420f), label = "under")

    // Putting the keyboard away puts the whole panel away.
    var typed by remember { mutableStateOf(false) }
    LaunchedEffect(typing, live, here) {
        if (!live || !here) typed = false
        // Just after coming back the keyboard may still be reported from before, then go and come again. Only a lasting one counts.
        else if (typing) { if (came) kotlinx.coroutines.delay(700); typed = true }
        // The keyboard can go a moment before the app does.
        else if (typed && editing == null) { kotlinx.coroutines.delay(50); if (view.hasWindowFocus()) leave() }
    }

    // A private search asks the engine chosen for private tabs, and says nothing about the phone.
    LaunchedEffect(q, site, s.private) {
        val e = engines.firstOrNull { it.id == b.engine(s.private) }
        if (q.isBlank() || site != null || !b.prefs.suggestions || s.private && !b.prefs.privateSuggestions || e?.suggest == null || asAddress(q) != null) { words = emptyList(); return@LaunchedEffect }
        kotlinx.coroutines.delay(130)
        words = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            runCatching { JSONArray(fetch(fill(e.suggest, q), 200_000, s.private)).getJSONArray(1).let { a -> (0 until a.length()).map { a.getString(it) } } }.getOrDefault(emptyList())
        }.filter { it != q }.take(7)
    }
    val places = remember(q, b.saved, s.private, site) {
        if (site != null) emptyList() else if (q.isBlank()) {
            if (s.private || !b.prefs.recents || b.prefs.lockHistory) emptyList()
            else b.saved.history.distinctBy { hostOf(it.url) to it.title }.distinctBy { it.url }.take(20).map { Place(it.url, it.title, it.url.substringAfter("://").removePrefix("www.").trimEnd('/'), true) }
        } else {
            val k = q.trim().lowercase()
            fun ok(u: String, t: String) = hostOf(u)?.split('.')?.any { it.startsWith(k) } == true || t.lowercase().contains(k) || (k.length > 3 && k in u.lowercase())
            val open = b.all.filter { it.private == s.private && it.id !in b.locked && it.url.isNotEmpty() && ok(it.url, it.title) }.map { Place(it.url, it.title, "Open tab") }
            val marks = b.saved.spaces.filter { !it.locked }.flatMap { it.items.flat() }.filter { ok(it.url!!, it.title) }.map { Place(it.url!!, it.title, "Bookmark") }
            val seen = if (b.prefs.lockHistory) emptyList() else b.saved.history.asSequence().filter { ok(it.url, it.title) }.take(60).sortedByDescending { it.count }.map { Place(it.url, it.title, hostOf(it.url) ?: "", true) }.toList()
            (open + marks + seen).distinctBy { it.url }.take(3)
        }
    }
    // An address typed in full is a place to go, and says so. What is known of it already, such as its name, comes along.
    val typedSite = remember(q, site) { if (site == null) asAddress(q) else null }
    val known = typedSite?.let { t -> places.firstOrNull { shortAddress(it.url) == shortAddress(t) } }
    // Its logo is asked for once the typing rests, so the addresses passed on the way to it are left alone. Never in private.
    LaunchedEffect(typedSite, s.private) { if (typedSite != null && !s.private && b.prefs.suggestions) { kotlinx.coroutines.delay(600); b.launch { Icons.fetch(b.app, typedSite) } } }
    // Opening a page changes the lists this panel shows. It is on its way out by then and should leave as it was.
    val kept = remember { arrayOf(places) }; if (live) kept[0] = places
    var settled by remember { mutableStateOf(false) }; LaunchedEffect(live) { if (live) kotlinx.coroutines.delay(450); settled = live }
    fun submit(v: String = q) {
        if (v.isBlank()) return
        val st = site
        if (st != null) b.go(fill(st.url, v), s.private, s.newTab) else b.go(v, s.private, s.newTab)
    }
    fun visit(h: Hit) = when (h) {
        is Word -> submit(h.q)
        is Place -> b.all.firstOrNull { it.url == h.url && it.private == s.private && it.id !in b.locked }?.let { b.select(it.id) } ?: b.go(h.url, s.private, s.newTab)
    }

    // The logo is fetched as soon as a name is recognised, to be there when the bubble is. In private only for shortcuts, which are on show anyway.
    LaunchedEffect(q, site) {
        val t = q.trim().lowercase(); val listed = b.prefs.shortcuts
        val f = site ?: findSiteSearch(q, listed, b.prefs.shortcutKeys) ?: listed.entries.firstOrNull { t.length > 1 && it.key.lowercase().startsWith(t) }?.let { SiteSearch(it.key, it.value) }
        if (f != null && (!s.private || f.url in listed.values)) b.launch { Icons.fetch(b.app, f.url) }
    }

    // In the middle of the page it was opened over, rather than of the screen.
    val beside = if (overPage && tabsBeside(b)) SIDE else 0.dp
    val height = (LocalConfiguration.current.screenHeightDp * 0.335f).dp.coerceAtLeast(150.dp)
    Box(Modifier.fillMaxSize().drawBehind { if (!dark) drawRect(Color.Black.copy(alpha = 0.22f * rise().coerceIn(0f, 1f))) }.then(if (live) Modifier.pointerInput(Unit) { detectTapGestures { leave() } } else Modifier)) {
        val shape = RoundedCornerShape(topStart = 30.dp, topEnd = 30.dp)
        Column(Modifier.align(Alignment.BottomCenter).padding(start = beside).panel(680.dp).onSizeChanged { box.height = it.height }.graphicsLayer { translationY = size.height * (1f - rise()) + pulled }.shadow(24.dp, shape).glass(shape, if (dark) Color(0xD6222224) else Color(0xD9EDEFF7), 24.dp).pointerInput(Unit) { detectTapGestures { } }) {
            val grab = Modifier.draggable(rememberDraggableState { pulled = (pulled + it).coerceAtLeast(0f) }, Orientation.Vertical, onDragStopped = { v ->
                if (pulled > 70.dp.value * 3 || v > 900f) leave() else animate(pulled, 0f, animationSpec = glide()) { x, _ -> pulled = x }
            })
            Row(grab.fillMaxWidth().padding(start = 11.dp, end = 11.dp, top = 11.dp, bottom = 5.dp).heightIn(min = 48.dp).clip(RoundedCornerShape(24.dp)).background(if (dark) Color(0x24FFFFFF) else Color(0xB3FFFFFF)).border(0.75.dp, Brush.verticalGradient(LocalInk.current.rim), RoundedCornerShape(24.dp)).padding(start = if (site != null) 5.dp else 18.dp, end = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                val f = site
                if (f != null) {
                    val host = logoHost(f.url); val logo = host?.let { Icons.get(b.app, it) }
                    val paint = logo?.let(Icons::tile) ?: brandColor(host) ?: logo?.let(Icons::color) ?: 0xFF1C1C1E.toInt(); val fill by animateColorAsState(Color(paint), tween(220), label = "site")
                    val on = if (whiteOn(fill.toArgb())) Color.White else Color.Black
                    // A dark one would be lost on a dark panel without an edge.
                    Row(Modifier.padding(end = 10.dp).clip(CircleShape).background(fill).border(0.75.dp, if (dark) Color(0x40FFFFFF) else Color(0x14000000), CircleShape).clickable { site = null }.padding(start = 5.dp, end = 12.dp, top = 5.dp, bottom = 5.dp), verticalAlignment = Alignment.CenterVertically) {
                        if (logo == null) SiteIcon(host, 26.dp) else Image(remember(logo, paint) { Icons.bare(logo, paint).asImageBitmap() }, null, Modifier.padding(start = 3.dp).size(24.dp).clip(RoundedCornerShape(6.dp)))
                        Text(f.name, Modifier.padding(start = 7.dp), color = on, style = MaterialTheme.typography.labelLarge)
                    }
                }
                BasicTextField(text, { raw ->
                    // The field wraps onto several lines, so a hardware Enter arrives as a newline. Treat that as "go". It takes the place of whatever is selected.
                    if (raw.text == q.replaceRange(text.selection.min, text.selection.max, "\n")) { submit(); return@BasicTextField }
                    val v = if ('\n' in raw.text) raw.copy(text = raw.text.replace('\n', ' ')) else raw
                    val trig = if (site == null && v.text.length > q.length) siteSearchTrigger(v.text, b.prefs.shortcuts, b.prefs.shortcutKeys) else null
                    if (trig != null) { site = trig; text = field("") } else text = v
                }, Modifier.weight(1f).padding(vertical = 12.dp).focusRequester(focus), maxLines = 4,
                    keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, imeAction = ImeAction.Go), keyboardActions = KeyboardActions(onGo = { submit() }),
                    textStyle = MaterialTheme.typography.bodyLarge.copy(color = c.onSurface), cursorBrush = SolidColor(c.primary),
                    decorationBox = { inner -> Box(contentAlignment = Alignment.CenterStart) { if (q.isEmpty()) Text(if (f != null) "Search ${f.name}" else "Search or enter address", style = MaterialTheme.typography.bodyLarge, color = c.onSurfaceVariant, maxLines = 1); inner() } })
                if (q.isNotEmpty()) Tap(I.Rounded.Cancel, "Clear", Modifier.size(40.dp), tint = c.onSurfaceVariant) { text = field("") }
                // Open eyes, normal. Closed eyes, private. They stay in view while typing so it's never in doubt.
                Box(Modifier.clip(CircleShape).toggleable(s.private, role = Role.Switch) { if (it && !b.multiProfile) b.say("Private tabs need a newer Android System WebView") else { typedBefore[0] = text to site; b.ui = s.copy(private = it, text = q) } }.semantics { contentDescription = "Private" }.padding(horizontal = 7.dp, vertical = 9.dp)) { Eyes(s.private, c.onSurface) }
            }
            AnimatedContent(when { s.private && q.isEmpty() -> 0; q.isEmpty() && site == null -> 1; else -> 2 }, Modifier.fillMaxWidth().height(height - 64.dp), transitionSpec = { fadeIn(tween(160)) togetherWith fadeOut(tween(120)) }, label = "results") { kind ->
                if (kind == 0) Column(Modifier.fillMaxSize().padding(horizontal = 46.dp), Arrangement.Center, Alignment.CenterHorizontally) {
                    Eyes(true, c.onSurfaceVariant, 54.dp)
                    Text("You’re browsing privately", Modifier.padding(top = 12.dp, bottom = 5.dp), style = MaterialTheme.typography.titleMedium)
                    Text("Pages here stay out of your history. Their cookies and data go when the last private tab closes.", style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant, textAlign = TextAlign.Center)
                } else Column(Modifier.fillMaxSize().fade(top = 8.dp).verticalScroll(rememberScrollState()).padding(top = 5.dp)) {
                    if (kind == 1) for (row in b.saved.pins.chunked(4)) Row(Modifier.fillMaxWidth().padding(horizontal = 11.dp).padding(bottom = 8.dp), Arrangement.spacedBy(8.dp)) {
                        for (pin in row) Box(Modifier.weight(1f).height(46.dp).clip(RoundedCornerShape(15.dp)).background(if (dark) Color(0x14FFFFFF) else Color(0x12000000)).combinedClickable(onLongClick = { editing = pin }) { b.go(pin.url, s.private, s.newTab) }.semantics { contentDescription = pin.title }, Alignment.Center) { SiteIcon(hostOf(pin.url), 26.dp, pin.icon) }
                    }
                    if (typedSite != null) {
                        val name = known?.title?.takeIf { it.isNotBlank() && shortAddress(it) != shortAddress(typedSite) }
                        Line(shortAddress(typedSite), if (name != null) "Open website · $name" else "Open website", lead = { SiteIcon(hostOf(typedSite), 22.dp) }, trail = { Icon(I.AutoMirrored.Rounded.ArrowForward, null, Modifier.padding(horizontal = 8.dp).size(20.dp), tint = c.onSurfaceVariant) }) { submit() }
                        // Some things only look like an address, such as node.js.
                        engines.firstOrNull { it.id == b.engine(s.private) }?.let { e -> Line("Search for “${q.trim()}”", e.name, lead = { Icon(I.Rounded.Search, null, Modifier.size(20.dp), tint = c.onSurfaceVariant) }) { b.go(b.searchUrl(q.trim(), s.private), s.private, s.newTab) } }
                    }
                    if (site == null && q.isNotBlank()) {
                        // Private searches are never offered to an AI.
                        if (!s.private) askServices.firstOrNull { it.first == b.prefs.ask }?.let { (n, u) -> Line(q, hostOf(u), lead = { Icon(I.Rounded.AutoAwesome, null, Modifier.size(19.dp)) }, trail = { Text("Ask $n", Modifier.clip(CircleShape).background(if (dark) Color(0x1FFFFFFF) else Color(0x12000000)).padding(horizontal = 9.dp, vertical = 4.dp), style = MaterialTheme.typography.labelMedium, color = c.onSurfaceVariant) }) { b.go(fill(u, q), s.private, s.newTab) } }
                        findSiteSearch(q, b.prefs.shortcuts, b.prefs.shortcutKeys)?.let { f -> Line("Search ${f.name}", "Or tap space twice", lead = { SiteIcon(logoHost(f.url), 22.dp) }) { site = f; text = field("") } }
                    }
                    @Composable fun Fill(t: String, label: String) = Tap(I.AutoMirrored.Rounded.CallMade, label, Modifier.size(36.dp).rotate(-90f), tint = c.onSurfaceVariant) { text = field(t) }
                    // The rows below the fold come once the panel is up.
                    for (h in if (settled) kept[0] else kept[0].take(6)) if (typedSite == null || h.why == "Open tab" || shortAddress(h.url) != shortAddress(typedSite)) key(h.url) {
                        // The list folds visits with one title into one row, so removing the row removes them all.
                        val drop = if (h.visit) ({ b.removeVisits { v -> v.url == h.url || q.isBlank() && v.title == h.title && hostOf(v.url) == hostOf(h.url) } }) else null
                        SwipeRow(b.pinned(h.url), { b.pin(h.url, h.title) }, drop) { m -> Line(h.title.ifBlank { h.url }, h.why, m, lead = { SiteIcon(hostOf(h.url), 22.dp) }, trail = { Fill(h.url, "Edit this address") }) { visit(h) } }
                    }
                    if (site != null && q.isNotBlank()) Line(q, lead = { Icon(I.Rounded.Search, null, Modifier.size(20.dp), tint = c.onSurfaceVariant) }) { submit() }
                    for (w in words) Line(w, lead = { Icon(I.Rounded.Search, null, Modifier.size(20.dp), tint = c.onSurfaceVariant) }, trail = { Fill("$w ", "Put “$w” in the field") }) { visit(Word(w)) }
                }
            }
            // Room for the keyboard, there from the first frame. Growing it along with the keyboard would resize the whole panel on
            // every frame, on top of the panel's own rise, and the two never quite agree.
            Spacer(Modifier.layout { m, c -> val h = under.value.coerceAtLeast(0); val p = m.measure(androidx.compose.ui.unit.Constraints.fixed(c.maxWidth, h)); layout(c.maxWidth, h) { p.place(0, 0) } })
        }
    }
    editing?.let { PinSheet(b, it) { editing = null } }
}
