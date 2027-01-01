package app.mobilebrowser.ui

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
import androidx.compose.ui.graphics.layer.*
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.*
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.*
import androidx.compose.ui.unit.*
import androidx.compose.ui.viewinterop.AndroidView
import app.mobilebrowser.core.*
import app.mobilebrowser.web.*
import kotlinx.coroutines.launch
import org.json.JSONArray
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.mapLatest
import org.json.JSONObject
import kotlin.math.abs

/** Things layered over a page. Only one is open at a time. */
enum class Panel { None, Menu, Site, Tint, Reader, ReaderStyle, Find, Zap, Inspect, Console, Source, Downloads, Bookmark, Css, Translate, Send, Install }

/**
 * Follows [on], but lets go two frames late. Building the screen underneath takes a long frame; an animation that began
 * with it would have skipped its first steps by the time anything is drawn.
 */
@Composable
private fun lingering(on: Boolean): Boolean {
    var held by remember { mutableStateOf(on) }
    LaunchedEffect(on) { if (!on) repeat(2) { withFrameNanos { } }; held = on }
    return on || held
}

@Composable
fun Root(b: Browser, unlock: (String, () -> Unit) -> Unit) {
    val ui = b.ui
    val private = when (ui) { is Ui.Search -> ui.private; Ui.Page -> b.inPrivate; else -> false }
    // Without a page there is nothing to show but home.
    LaunchedEffect(ui, b.currentId) { if (ui is Ui.Page && b.lockedOut) b.ui = Ui.Tabs else if (ui is Ui.Page && b.page == null) { val t = b.current; if (t != null) b.ensure(t) else b.ui = Ui.Tabs } }
    Look(private) {
        val pageLayer = rememberGraphicsLayer(); val homeLayer = rememberGraphicsLayer()
        val searching = ui is Ui.Search
        // Search opens over whatever was on screen: the page, or home.
        var overPage by remember { mutableStateOf(b.page != null) }
        LaunchedEffect(ui) { if (!searching) overPage = ui is Ui.Page }
        val pageShown = b.page != null && !b.lockedOut && (ui is Ui.Page || searching && overPage)
        val bars = LocalBars.current; val lightIcons = searching && overPage || LocalInk.current.dark
        val marks = b.shelf == Shelf.Bookmarks; val scope = rememberCoroutineScope(); val darkPhone = isSystemInDarkTheme()
        if (marks) SideEffect { bars?.over(!darkPhone) }
        else if (ui !is Ui.Page) SideEffect { bars?.over(!lightIcons) }
        Box(Modifier.fillMaxSize().background(Color.Black)) {
            // Out of sight, a page has its video paused by the phone. So what plays in another tab stays on, behind everything else.
            val behind = if (b.floating != null || b.front != null || b.lockedOut) null else (b.player(if (pageShown) b.page?.tabId else null) ?: b.page?.takeIf { !pageShown && it.media?.playing == true })?.takeIf { !pageShown || it !== b.page }
            if (behind != null) {
                key(behind) { AndroidView({ c -> Behind(c) }, Modifier.fillMaxSize().statusBarsPadding(), update = { f -> if (behind.view.parent !== f) { (behind.view.parent as? ViewGroup)?.removeView(behind.view); f.addView(behind.view, FrameLayout.LayoutParams(-1, -1)) } }, onRelease = { it.removeAllViews() }) }
                Box(Modifier.fillMaxSize().background(Color.Black))
            }
            val up = remember { Animatable(0f) }; val box = remember { SearchBox() }
            // The bookmarks lie underneath, and everything else moves aside for them.
            val side = remember { Animatable(0f) }; val sideOn by remember { derivedStateOf { side.value > 0.001f } }; var wide by remember { mutableIntStateOf(1) }
            LaunchedEffect(marks) { if (marks && side.value < 0.001f) repeat(2) { withFrameNanos { } }; side.animateTo(if (marks) 1f else 0f, glide(if (marks) 230f else 300f)) }
            val part = marksPart()
            fun push(dx: Float) { scope.launch { side.snapTo((side.value - dx / (wide * part)).coerceIn(0f, 1f)) } }
            fun let(v: Float) { if (v > 900f || side.value < 0.72f && v > -900f) b.shelf = null else scope.launch { side.animateTo(1f, glide()) } }
            if (marks || sideOn) Look { MarksPanel(b, unlock, { side.value }, ::push, ::let) }
            Box(Modifier.fillMaxSize().onSizeChanged { wide = it.width.coerceAtLeast(1) }.graphicsLayer { val s = side.value; translationX = -size.width * part * s; clip = s > 0f; shape = RoundedCornerShape(44.dp * minOf(1f, s * 4f)) }
                .drawWithContent { drawContent(); val s = side.value; if (s > 0f) { drawRect(Color.Black.copy(alpha = 0.45f * s)); drawRoundRect(Color.White.copy(alpha = 0.13f * minOf(1f, s * 4f)), cornerRadius = androidx.compose.ui.geometry.CornerRadius(44.dp.toPx() * minOf(1f, s * 4f)), style = Stroke(1.5.dp.toPx())) } }) {
                if (pageShown) PageScreen(b, pageLayer, searching, marks, unlock)
                // As cards, the page itself shrinks into the row and grows back out of it, so nothing else has to move.
                val rise = remember(pageShown) { if (b.rising) EnterTransition.None else fadeIn(tween(180)) + scaleIn(tween(260), 1.08f) }
                val sink = remember(pageShown) { if (b.prefs.tabStyle == 3 && b.diving != null) fadeOut(tween(130, 260)) else fadeOut(tween(160)) + scaleOut(tween(220), 1.08f) }
                AnimatedVisibility(lingering(!pageShown), enter = rise, exit = sink) { TabsScreen(b, homeLayer, searching || pageShown, pageShown, unlock) }

                var last by remember { mutableStateOf(Ui.Search(private)) }; if (ui is Ui.Search) last = ui
                // Building the panel takes a long frame. The rise waits for it, or it would have skipped its first steps by then.
                val panelUp by remember(searching) { derivedStateOf { searching || up.value > 0.001f } }
                LaunchedEffect(searching) { if (searching && up.value == 0f) repeat(2) { withFrameNanos { } }; up.animateTo(if (searching) 1f else 0f, glide(if (searching) 300f else 420f)) }
                if (panelUp) CompositionLocalProvider(LocalBackdrop provides if (overPage && b.page != null) pageLayer.takeIf { !plain(b, b.page) } else homeLayer, LocalBackdropStart provides if (overPage && tabsBeside(b)) SIDE else 0.dp) { SearchPanel(b, last, searching, overPage, box) { up.value } }
                if (marks) Box(Modifier.fillMaxSize().draggable(rememberDraggableState(::push), Orientation.Horizontal, onDragStopped = { v -> let(v) }).pointerInput(Unit) { detectTapGestures { b.shelf = null } }.semantics { contentDescription = "Close bookmarks"; onClick { b.shelf = null; true } }) {
                    Box(Modifier.align(Alignment.CenterEnd).padding(end = 6.dp).graphicsLayer { alpha = side.value }.size(4.dp, 66.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.55f)))
                }
            }
            if (b.floating == null && b.front == null) { NoticeBar(b, Modifier.align(Alignment.BottomCenter).padding(start = if ((ui is Ui.Page || searching && overPage) && tabsBeside(b)) SIDE else 0.dp).widthIn(max = 600.dp), 78.dp + if (ui is Ui.Page && b.page?.collapsed == true) 0.dp else taller(b)) { box.height * up.value - box.pulled }; TopNotice(b, Modifier.align(Alignment.TopCenter)) }
            when (b.shelf) {
                Shelf.Settings -> SettingsSheet(b, unlock) { b.shelf = null }
                Shelf.Archive -> ArchiveSheet(b, unlock) { b.shelf = null }
                Shelf.Downloads -> DownloadsSheet(b) { b.shelf = null }
                Shelf.Bookmarks, null -> {}
            }
            Welcome(b)
            Clock()
            Overlays(b, null)
            PadTag(b)
        }
    }
}

/** Holds a page nobody sees: it can't be touched, read out or typed into. */
private class Behind(c: android.content.Context) : FrameLayout(c) {
    init { importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS; descendantFocusability = FOCUS_BLOCK_DESCENDANTS }
    override fun dispatchTouchEvent(e: android.view.MotionEvent) = false
}

/** Questions, held links and full screen video, for whichever [window] they came up in. */
@Composable
fun Overlays(b: Browser, window: String?) {
    val view = LocalView.current; val own = LocalBars.current
    // The browser's own shows inside the page, whose picture its glass looks through.
    if (window != null) Box(Modifier.fillMaxSize()) { HeldMenu(b, b.heldIn(window)) }
    b.wordsIn(window)?.let { WordsSheet(b, it) }
    b.askIn(window)?.let { a ->
        AlertDialog(onDismissRequest = { b.ask = null; a.no() }, title = { SameBars(); Text(a.title, style = MaterialTheme.typography.headlineSmall) }, text = { Text(a.body) },
            confirmButton = { Button({ b.ask = null; a.run() }) { Text(a.yes) } }, dismissButton = { TextButton({ b.ask = null; a.no() }) { Text("Not now") } })
    }
    b.loginIn(window)?.let { l -> key(l) { LoginBox(b, l) } }
    b.fullscreenIn(window)?.let { v ->
        BackHandler { b.leaveFullscreen() }
        DisposableEffect(Unit) {
            val bars = (view.context as? android.app.Activity)?.window?.let { androidx.core.view.WindowCompat.getInsetsController(it, view) }
            bars?.systemBarsBehavior = androidx.core.view.WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE; bars?.hide(androidx.core.view.WindowInsetsCompat.Type.systemBars())
            own?.whole = true
            onDispose { bars?.show(androidx.core.view.WindowInsetsCompat.Type.navigationBars()); own?.whole = false; own?.settle() }
        }
        AndroidView({ c -> FrameLayout(c).apply { setBackgroundColor(android.graphics.Color.BLACK); (v.parent as? ViewGroup)?.removeView(v); addView(v) } }, Modifier.fillMaxSize(), onRelease = { it.removeAllViews() })
    }
}

/** Asks for the name and password a server wants before it shows a page. */
@Composable
private fun LoginBox(b: Browser, l: Login) {
    var name by remember { mutableStateOf("") }; var word by remember { mutableStateOf("") }; val c = MaterialTheme.colorScheme; val first = remember { FocusRequester() }
    fun go() { if (name.isNotEmpty() || word.isNotEmpty()) b.answer(l, name, word) }
    AlertDialog(onDismissRequest = { b.answer(l) }, title = { SameBars(); Text("Sign in to ${l.host}", style = MaterialTheme.typography.headlineSmall) }, text = {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (l.again) Text("That name or password didn't work.", color = c.error, style = MaterialTheme.typography.bodyMedium)
            if (!l.safe) Text("This site isn't encrypted, so others on the same network could read what you type.", color = c.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
            OutlinedTextField(name, { name = it }, Modifier.fillMaxWidth().focusRequester(first).semantics { contentType = androidx.compose.ui.autofill.ContentType.Username }, label = { Text("Name") }, singleLine = true, shape = RoundedCornerShape(16.dp), keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, imeAction = ImeAction.Next))
            OutlinedTextField(word, { word = it }, Modifier.fillMaxWidth().semantics { contentType = androidx.compose.ui.autofill.ContentType.Password }, label = { Text("Password") }, singleLine = true, shape = RoundedCornerShape(16.dp), visualTransformation = androidx.compose.ui.text.input.PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, keyboardType = androidx.compose.ui.text.input.KeyboardType.Password, imeAction = ImeAction.Go), keyboardActions = KeyboardActions { go() })
        }
    }, confirmButton = { Button({ go() }) { Text("Sign In") } }, dismissButton = { TextButton({ b.answer(l) }) { Text("Cancel") } })
    LaunchedEffect(Unit) { runCatching { first.requestFocus() } }
}

/** How much of the screen the search box takes, for what has to stay clear of it. */
class SearchBox { var height by mutableIntStateOf(0); var pulled by mutableFloatStateOf(0f) }

/** Short news above the search button. It stands on top of whatever covers the bottom of the screen, [cover] pixels high, and a swipe sends it away. */
@Composable
fun NoticeBar(b: Browser, modifier: Modifier, rest: Dp, cover: () -> Float = { 0f }) {
    val n = b.notice?.takeIf { !it.top }; val scope = rememberCoroutineScope(); val density = LocalDensity.current
    val x = remember { Animatable(0f) }; val y = remember { Animatable(0f) }; var held by remember { mutableStateOf(false) }
    LaunchedEffect(n) { if (n != null) { x.snapTo(0f); y.snapTo(0f) } }
    // The clock stands still under a finger.
    LaunchedEffect(n, held) { if (n != null && !held) { kotlinx.coroutines.delay(if (n.action != null) 5000 else 2600); if (b.notice === n) b.notice = null } }
    val keys = WindowInsets.ime; val nav = WindowInsets.navigationBars; val status = WindowInsets.statusBars; val tall = LocalWindowInfo.current.containerSize.height
    // On its side a phone has no room left above the search box.
    val fits by remember(tall, density) { derivedStateOf { with(density) { cover() + 68.dp.toPx() + status.getTop(this) <= tall } } }
    AnimatedVisibility(n != null && fits, modifier.graphicsLayer { translationY = -(cover() + 12.dp.toPx() - maxOf(keys.getBottom(this), nav.getBottom(this)) - rest.toPx()).coerceAtLeast(0f) }.imePadding().navigationBarsPadding().padding(start = 24.dp, end = 24.dp, bottom = rest), enter = slideInVertically { it } + fadeIn() + scaleIn(initialScale = 0.9f), exit = fadeOut() + scaleOut(targetScale = 0.9f)) {
        val shown = remember { mutableStateOf(n) }; if (n != null) shown.value = n
        shown.value?.let { s ->
            fun away() { if (b.notice === s) b.notice = null }
            Box(Modifier.graphicsLayer { translationX = x.value; translationY = y.value; alpha = 1f - maxOf(abs(x.value) / (size.width * 0.9f), y.value / (size.height * 1.6f)).coerceIn(0f, 1f) }
                .semantics { dismiss { away(); true } }
                .pointerInput(s) {
                    // Sideways either way, or down: whichever it sets off in. Up only gives a little.
                    var flat = true; val speed = androidx.compose.ui.input.pointer.util.VelocityTracker(); var dx = 0f; var dy = 0f
                    fun back() { held = false; scope.launch { x.animateTo(0f, glide()) }; scope.launch { y.animateTo(0f, glide()) } }
                    detectDragGestures(onDragStart = { held = true; dx = 0f; dy = 0f; speed.resetTracking() }, onDragCancel = ::back, onDragEnd = {
                        val v = speed.calculateVelocity(); val gone = 600.dp.toPx()
                        if (flat && (abs(dx) > size.width * 0.3f || abs(v.x) > gone && v.x * dx > 0f)) scope.launch { x.animateTo((if (dx > 0f) 1f else -1f) * size.width, tween(140, easing = LinearOutSlowInEasing)); away(); held = false }
                        else if (!flat && (dy > size.height * 0.5f || dy > 0f && v.y > gone)) scope.launch { y.animateTo(size.height * 1.6f, tween(140, easing = LinearOutSlowInEasing)); away(); held = false }
                        else back()
                    }) { e, d ->
                        if (dx == 0f && dy == 0f) flat = abs(d.x) >= abs(d.y)
                        // Measured with what it has already moved added back, since the bar goes along with the finger.
                        e.consume(); dx += d.x; dy += d.y; speed.addPosition(e.uptimeMillis, androidx.compose.ui.geometry.Offset(dx, dy))
                        scope.launch { if (flat) x.snapTo(dx) else y.snapTo(if (dy > 0f) dy else dy * 0.2f) }
                    }
                }) { NoticePill(s.text, s.action) { b.notice = null; s.run() } }
        }
    }
}

/** Says that something was kept, at the top of the screen. */
@Composable
private fun TopNotice(b: Browser, modifier: Modifier) {
    val n = b.notice?.takeIf { it.top }; val c = MaterialTheme.colorScheme; val kept = remember { arrayOf(n) }; if (n != null) kept[0] = n
    LaunchedEffect(n) { if (n != null) { kotlinx.coroutines.delay(2200); if (b.notice === n) b.notice = null } }
    AnimatedVisibility(n != null, modifier.statusBarsPadding().padding(horizontal = 24.dp, vertical = 8.dp), enter = slideInVertically(glide()) { -it * 2 } + fadeIn(), exit = slideOutVertically(tween(200)) { -it * 2 } + fadeOut()) {
        Row(Modifier.shadow(12.dp, CircleShape).clip(CircleShape).background(c.surface).border(0.75.dp, c.outlineVariant, CircleShape).semantics { liveRegion = LiveRegionMode.Polite }.heightIn(min = 46.dp).padding(horizontal = 20.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) { Icon(I.Rounded.Bookmark, null, Modifier.size(19.dp)); Text(kept[0]?.text.orEmpty(), style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis) }
    }
}

/** The bar that pops up above the search button. [part] fills it from the left, [dismiss] adds a cross. */
@Composable
fun NoticePill(text: String, action: String?, part: Float? = null, dismiss: (() -> Unit)? = null, run: () -> Unit) {
    val c = MaterialTheme.colorScheme; val far by animateFloatAsState(part ?: 0f, tween(300), label = "part"); val fill = c.primary.copy(alpha = 0.16f)
    Row(Modifier.shadow(12.dp, CircleShape).clip(CircleShape).background(c.surfaceVariant).drawBehind { if (part != null) drawRect(fill, size = size.copy(width = size.width * far)) }.border(0.75.dp, c.outlineVariant, CircleShape).semantics { liveRegion = LiveRegionMode.Polite }.heightIn(min = 44.dp).padding(start = 18.dp, end = if (action != null || dismiss != null) 6.dp else 18.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(text, Modifier.weight(1f, false).padding(vertical = 10.dp), style = MaterialTheme.typography.bodyMedium)
        if (action != null) TextButton(run) { Text(action, fontWeight = FontWeight.SemiBold) }
        if (dismiss != null) Tap(I.Rounded.Close, if (part != null) "Cancel" else "Not now", Modifier.size(34.dp), tint = c.onSurfaceVariant) { dismiss() }
    }
}

/** Offers a new version of the app in the same bar, and follows it until Android takes over. */
@Composable
fun UpdateBar(b: Browser, on: Boolean, modifier: Modifier = Modifier) {
    val u = b.updates
    // Other news goes first.
    AnimatedVisibility(on && u.show && b.notice == null, modifier, enter = slideInVertically { it } + fadeIn() + scaleIn(initialScale = 0.9f), exit = fadeOut() + scaleOut(targetScale = 0.9f)) {
        val name = u.release?.name ?: return@AnimatedVisibility
        when (val s = u.step) {
            Updater.Step.Idle -> NoticePill("Version $name is available", "Update", dismiss = { u.later() }) { u.start() }
            is Updater.Step.Fetching -> NoticePill("Downloading… ${(s.part * 100).toInt()}%", null, s.part, { u.cancel() }) { }
            Updater.Step.Ready -> NoticePill("Version $name is ready", "Install", dismiss = { u.later() }) { u.start() }
            is Updater.Step.Failed -> NoticePill(s.why, "Try Again", dismiss = { u.later() }) { u.start() }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PageScreen(b: Browser, layer: GraphicsLayer, searching: Boolean, marks: Boolean, unlock: (String, () -> Unit) -> Unit) {
    val p = b.page ?: return
    var panel by remember(p.tabId) { mutableStateOf(Panel.None) }; val hold = remember(p.tabId) { Hold() }
    var article by remember(p.tabId, p.url) { mutableStateOf<JSONObject?>(null) }
    val rule = b.saved.rule(p.host)
    val phoneBar = LocalBars.current
    val barColor = Color(p.bar.takeIf { it != 0 } ?: 0xFFFFFFFF.toInt())
    val view = LocalView.current
    val dark = LocalInk.current.dark
    val reading = panel == Panel.Reader || panel == Panel.ReaderStyle
    val summary = b.summary?.takeIf { it.tabId == p.tabId }
    // The keyboard search used is still sliding away when the page comes back. It is none of the page's business, and
    // resizing the page along with it on every frame is what made that moment stutter.
    val keyboard = WindowInsets.isImeVisible; var leftover by remember { mutableStateOf(searching || keyboard) }
    // The same goes for the one used to ask about the page.
    LaunchedEffect(searching, summary != null, keyboard) { if (searching || summary != null) leftover = true else if (!keyboard) leftover = false }
    val typing = keyboard && !searching && !leftover
    val still = remember(p) { b.shots[p.tabId] }; val waiting = !p.ready && p.failure == null && !reading
    val top = when { reading -> Color(readerTheme(b.prefs.readerTheme, dark).bg); p.failure != null -> MaterialTheme.colorScheme.background; rule.dark == true && dark -> Color(0xFF121212); else -> barColor }
    // The buttons take their colour from the page under them, not from the phone's theme.
    val darkUnder = when { reading -> readerIsDark(b.prefs.readerTheme, dark); p.failure != null -> dark; waiting -> still?.let { Color(it.getPixel(0, 0)).luminance() < 0.4f } ?: dark; rule.dark == true && dark -> true; else -> Color(p.under).luminance() < 0.4f }
    // On a wide screen the tabs stand beside the page, in its color. They glide over it, and the page is laid out anew only once.
    val beside = tabsBeside(b); val slid = remember { Animatable(if (beside) 1f else 0f) }; var pushed by remember { mutableStateOf(beside) }
    LaunchedEffect(beside) { if (beside) { slid.animateTo(1f, glide()); pushed = true } else if (pushed || slid.value > 0f) { pushed = false; repeat(2) { withFrameNanos { } }; slid.animateTo(0f, glide()) } }
    val paper = MaterialTheme.colorScheme.background; val sideColor = remember { arrayOf(paper) }; if (!waiting) sideColor[0] = top; val sideNow = sideColor[0]; val sideDark = sideNow.luminance() <= 0.5f
    val sideShade = animateColorAsState(sideNow, tween(220), label = "side"); val sideOn by remember { derivedStateOf { slid.value > 0.001f } }
    if (!searching && !marks) SideEffect {
        phoneBar?.over(if (pushed) !sideDark else if (summary != null) !dark else if (waiting) !darkUnder else top.luminance() > 0.5f && !(rule.dark == true && dark))
    }

    suspend fun extract(): JSONObject? = article ?: runCatching { JSONObject(p.run(b.js("extract"))!!) }.getOrNull()?.also { article = it }
    fun read() { b.launch { if ((extract()?.optInt("words") ?: 0) < 60) { panel = Panel.None; b.say("There's no article on this page") } else panel = Panel.Reader } }
    LaunchedEffect(p.url, p.article) { if (p.article && rule.reader == true && panel == Panel.None) read() }

    BackHandler(!searching) {
        when {
            hold.open -> hold.open = false
            summary != null -> summary.leaving = true
            panel == Panel.ReaderStyle -> panel = Panel.Reader
            panel == Panel.Tint || panel == Panel.Css -> panel = Panel.Site
            panel != Panel.None -> panel = Panel.None
            b.canBack() || p.failure != null -> b.back()
            else -> b.exit()
        }
    }

    val menu = panel in setOf(Panel.Menu, Panel.Downloads) || hold.open; DisposableEffect(menu) { b.menu = menu; onDispose { b.menu = false } }
    // Opening search pushes the page back into a rounded card.
    val away by animateFloatAsState(if (searching) 1f else 0f, glide(), label = "away")
    // Arriving from the tabs or home there is no page on screen to move away.
    val stale = remember { b.turn }; val turn = b.turn.takeIf { it !== stale }; val moved = remember(turn) { Animatable(if (turn == null) 1f else 0f) }
    LaunchedEffect(turn) { if (turn != null) { moved.animateTo(1f, tween(if (turn.by == 0) 260 else 320, easing = FastOutSlowInEasing)); if (b.turn === turn) b.turn = null } }
    val strip by animateColorAsState(top, tween(220), label = "strip")
    // With a controller in hand the buttons are only in the way, so they stay folded up unless they are asked for, until the game goes on.
    val aside = aside(b); val peek = b.pads.peek
    val spare = peek && panel == Panel.None && !hold.open && !searching && summary == null
    if (aside) { LaunchedEffect(p, p.collapsed, peek) { if (!peek) p.collapsed = true }; LaunchedEffect(p, spare, b.pads.beat) { if (spare) { kotlinx.coroutines.delay(5000); b.pads.peek = false } }; DisposableEffect(p) { onDispose { b.pads.peek = false; p.collapsed = false } } }
    LaunchedEffect(aside, peek, waiting, p) { if (aside && !peek && !waiting) p.view.requestFocus() }
    val awake = aside && p.game && b.pads.active; DisposableEffect(awake) { view.keepScreenOn = awake; onDispose { view.keepScreenOn = false } }
    if (android.os.Build.VERSION.SDK_INT >= 35) LaunchedEffect(p, p.game) { p.view.requestedFrameRate = if (p.game) android.view.View.REQUESTED_FRAME_RATE_CATEGORY_HIGH else android.view.View.REQUESTED_FRAME_RATE_CATEGORY_DEFAULT }
    // A page with a bar of its own along the bottom ends above the buttons, so that neither covers the other. The bar's colour runs on under them.
    val raised = p.foot && b.floating == null && !typing && p.failure == null && rule.hideBar != true
    val floor by animateColorAsState(if (rule.dark == true && dark) Color(0xFF121212) else Color(p.under), tween(220), label = "floor")
    // Folded up into the site's name they take less room, and the bar comes down along with them.
    val stand = animateDpAsState(if (p.collapsed && !reading) 42.dp else 60.dp + taller(b), glide(), label = "stand")
    val player = if (searching || summary != null && keyboard) null else b.player(b.currentId)
    val statusTop = WindowInsets.statusBars.getTop(LocalDensity.current)
    // Where the graphics chip is short of breath already, the page is drawn straight to the screen, and the glass is plain.
    val plain = plain(b, p); val showing = hostOf(p.url)?.takeIf { !p.private }
    Watched(b, showing)
    CompositionLocalProvider(LocalBackdrop provides layer.takeIf { !plain }, LocalBackdropStart provides if (pushed && beside) SIDE else 0.dp) { Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().background(Color.Black).padding(start = if (pushed && beside) SIDE else 0.dp)) {
            // The player already stands clear of the edge of the phone, so what floats above it needn't.
            Box(Modifier.weight(1f).fillMaxWidth().then(if (player != null) Modifier.consumeWindowInsets(WindowInsets.navigationBars) else Modifier)) {
                Box(Modifier.fillMaxSize().then(if (plain) Modifier else Modifier.backdrop(layer)).background(Color.Black)) {
                    val round = if (player != null) 30.dp else 0.dp
                    Box(Modifier.fillMaxSize().graphicsLayer {
                        val s = 1f - 0.065f * away; scaleX = s; scaleY = s; transformOrigin = androidx.compose.ui.graphics.TransformOrigin(0.5f, 0f); translationY = statusTop * 1.05f * away
                        clip = away > 0f || round > 0.dp; shape = RoundedCornerShape(26.dp * away, 26.dp * away, maxOf(round, 26.dp * away), maxOf(round, 26.dp * away))
                    }.drawWithContent { drawContent(); if (away > 0f) drawRect(Color.Black.copy(alpha = (0.32f * away).coerceIn(0f, 1f))) }) {
                      Column(Modifier.fillMaxSize().graphicsLayer { translationX = size.width * (turn?.by ?: 0) * (1f - moved.value) }.drawBehind { drawRect(strip) }) {
                        if (b.floating == null) Spacer(Modifier.windowInsetsTopHeight(WindowInsets.statusBars))
                        Box(Modifier.weight(1f).fillMaxWidth().then(if (searching || panel == Panel.Find) Modifier else Modifier.windowInsetsPadding(if (leftover) WindowInsets(0) else WindowInsets.imeAnimationTarget))) {
                            key(p) {
                                AndroidView({ c -> FrameLayout(c) }, (if (raised) Modifier.drawBehind { drawRect(floor) }.windowInsetsPadding(WindowInsets.navigationBars).layout { m, c -> val h = (c.maxHeight - stand.value.roundToPx()).coerceAtLeast(0); val x = m.measure(c.copy(minHeight = h, maxHeight = h)); layout(x.width, c.maxHeight) { x.place(0, 0) } } else Modifier).fillMaxSize(), update = { f ->
                                    if (p.view.parent !== f) { (p.view.parent as? ViewGroup)?.removeView(p.view); f.removeAllViews(); f.addView(p.view, FrameLayout.LayoutParams(-1, -1)) }
                                }, onRelease = { it.removeAllViews() })
                            }
                            Pulled(p)
                            p.failure?.let { FailureView(b, p, it) }
                            if (reading) article?.let { ReaderView(b, it) }
                        }
                      }
                      // Nothing is shown of a new page until it has drawn itself, so there is never a blank white sheet.
                      key(p) {
                          val cover by animateFloatAsState(if (waiting) 1f else 0f, tween(260), label = "cover")
                          val covered by remember { derivedStateOf { cover > 0f } }
                          if (covered) Box(Modifier.fillMaxSize().graphicsLayer { alpha = cover; translationX = size.width * (turn?.by ?: 0) * (1f - moved.value) }.then(if (waiting) Modifier.pointerInput(Unit) { detectTapGestures { } } else Modifier)) {
                              if (still != null) Still(still) else { Sky(dark); Waiting(p) }
                          }
                      }
                      if (turn != null) Still(turn.shot, Modifier.graphicsLayer { if (turn.by == 0) alpha = 1f - moved.value else translationX = -size.width * turn.by * moved.value })
                    }
                }
                if (panel == Panel.Zap || panel == Panel.Inspect) Picker(b, p, panel == Panel.Zap) { panel = Panel.None }
                CompositionLocalProvider(LocalInk provides remember(darkUnder) { Ink(darkUnder) }) {
                    if (panel == Panel.Find) FindBar(p, Modifier.align(Alignment.BottomCenter)) { p.view.clearMatches(); panel = Panel.None }
                    androidx.compose.animation.AnimatedVisibility(b.floating == null && !searching && !typing && summary == null && panel in setOf(Panel.None, Panel.Reader, Panel.Site, Panel.Bookmark, Panel.Translate, Panel.Send, Panel.Install), Modifier.align(Alignment.BottomCenter), enter = fadeIn(tween(200)) + scaleIn(glide(), 0.8f), exit = fadeOut(tween(110)) + scaleOut(tween(140), 0.9f)) {
                        Dock(b, p, p.collapsed && !reading, rule.hideBar == true, reading, hold, ::read, { panel = it }) { panel = Panel.Menu }
                    }
                    HoldMenu(hold, b, p, p.private, { panel = Panel.Bookmark }, { panel = Panel.Send }) { panel = Panel.Install }
                }
                Scrim(panel == Panel.Menu, if (darkUnder) 0.4f else 0.5f) { panel = Panel.None }
                androidx.compose.animation.AnimatedVisibility(panel == Panel.Menu, Modifier.align(Alignment.BottomCenter), enter = slideInVertically(glide()) { it } + fadeIn(tween(120)), exit = slideOutVertically(tween(200)) { it }) {
                    PageMenu(b, p, { panel = Panel.None }) { to -> if (to == Panel.Reader) { panel = Panel.None; read() } else panel = to }
                }
                HeldMenu(b, b.heldIn(null))
                Scrim(panel == Panel.Downloads, 0.3f) { panel = Panel.None }
                androidx.compose.animation.AnimatedVisibility(panel == Panel.Downloads, Modifier.align(Alignment.BottomCenter), enter = slideInVertically(glide()) { it } + fadeIn(tween(120)), exit = slideOutVertically(tween(200)) { it }) {
                    CompositionLocalProvider(LocalInk provides remember(dark) { Ink(dark) }) { DownloadsCard(b) { panel = Panel.None } }
                    DisposableEffect(Unit) { onDispose { b.seenDownloads() } }
                }
                if (panel == Panel.ReaderStyle) Box(Modifier.fillMaxSize().pointerInput(Unit) { detectTapGestures { panel = Panel.Reader } })
                androidx.compose.animation.AnimatedVisibility(panel == Panel.ReaderStyle, Modifier.align(Alignment.BottomEnd).navigationBarsPadding().padding(14.dp), enter = scaleIn(glide(), 0.4f, androidx.compose.ui.graphics.TransformOrigin(0.85f, 1f)) + fadeIn(tween(100)), exit = scaleOut(tween(150), 0.5f, androidx.compose.ui.graphics.TransformOrigin(0.85f, 1f)) + fadeOut(tween(120))) {
                    CompositionLocalProvider(LocalInk provides remember(darkUnder) { Ink(darkUnder) }) { ReaderPopup(b) { panel = Panel.None } }
                }
                if (summary != null) SummaryView(b, p, summary)
            }
            if (player != null) key(player) { MiniPlayer(b, player) }
        }
        if (sideOn && b.floating == null && roomy()) SideTabs(b, p, sideDark, { sideShade.value }, Modifier.graphicsLayer { translationX = -size.width * (1f - slid.value) }
            .drawWithContent { drawContent(); if (away > 0f) drawRect(Color.Black.copy(alpha = (0.32f * away).coerceIn(0f, 1f))) })
    } }

    when (panel) {
        Panel.Site -> SiteSheet(b, p, { panel = Panel.None }) { panel = it }
        Panel.Tint -> TintSheet(b, p) { panel = Panel.Site }
        Panel.Translate -> TranslateSheet(b, p) { panel = Panel.None }
        Panel.Install -> InstallSheet(b, p) { panel = Panel.None }
        Panel.Send -> SendSheet(b, p, p.private) { panel = Panel.None }
        Panel.Css -> CssSheet(b, p) { panel = Panel.Site }
        Panel.Console -> ConsoleSheet(b, p) { panel = Panel.None }
        Panel.Source -> SourceSheet(p) { panel = Panel.None }
        Panel.Bookmark -> MarkSheet(b, p.url, p.title) { panel = Panel.None }
        else -> {}
    }
}

/** Whether the glass over [p] is plain: where the graphics chip has enough to do without drawing the page twice. */
@Composable
private fun plain(b: Browser, p: Page?) = p != null && (p.game || aside(b) || b.fragile.level(hostOf(p.url)) > 0)

/** Whether the buttons make way for a game played with a controller. */
@Composable
fun aside(b: Browser) = b.prefs.gaming && b.pads.name != null && b.floating == null && LocalConfiguration.current.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE

@Composable
private fun Scrim(on: Boolean, strength: Float, close: () -> Unit) {
    val a by animateFloatAsState(if (on) strength else 0f, tween(220), label = "scrim")
    if (a > 0f) Box(Modifier.fillMaxSize().drawBehind { drawRect(Color.Black.copy(alpha = a)) }.then(if (on) Modifier.pointerInput(Unit) { detectTapGestures { close() } } else Modifier))
}

/** A picture of a page, laid exactly where the page itself goes. */
@Composable
private fun Still(shot: android.graphics.Bitmap, modifier: Modifier = Modifier) {
    val image = remember(shot) { shot.asImageBitmap() }; val edge = remember(shot) { Color(shot.getPixel(0, 0)) }; val foot = remember(shot) { Color(shot.getPixel(0, shot.height - 1)) }; val top = WindowInsets.statusBars.getTop(LocalDensity.current)
    Canvas(modifier.fillMaxSize()) {
        val tall = (size.width * image.height / image.width).toInt(); drawRect(edge)
        // What the page didn't reach, such as where the buttons were, goes on in the colour it ended with.
        drawRect(foot, androidx.compose.ui.geometry.Offset(0f, top + tall - 1f)); drawImage(image, dstOffset = IntOffset(0, top), dstSize = IntSize(size.width.toInt(), tall))
    }
}

/** The round arrow that comes down while a page is pulled to load it again. Its ring closes when the pull is long enough; then it turns until the page is back. */
@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
@Composable
fun BoxScope.Pulled(p: Page) {
    val c = MaterialTheme.colorScheme; val pulling by remember(p) { derivedStateOf { p.pull.floatValue > 0f } }; val ready by remember(p) { derivedStateOf { p.pull.floatValue >= 1f } }
    val spin = p.refreshing
    // It follows the finger while held, and glides back or to its waiting place when let go.
    val rest = remember(p) { Animatable(0f) }
    LaunchedEffect(p, pulling, spin) { if (pulling) snapshotFlow { p.pull.floatValue }.collect { rest.snapTo(it) } else rest.animateTo(if (spin) 0.8f else 0f, if (spin) glide() else tween(220)) }
    if (spin) LaunchedEffect(p) {
        val began = System.currentTimeMillis()
        // Stopping the old page also counts as finished for a moment, so it has to last.
        kotlinx.coroutines.withTimeoutOrNull(15000) { snapshotFlow { p.progress >= 100 || p.failure != null }.mapLatest { if (it) kotlinx.coroutines.delay(300); it }.first { it } }
        // Long enough to be seen, however quick the page is.
        kotlinx.coroutines.delay((650 - (System.currentTimeMillis() - began)).coerceAtLeast(0)); p.refreshing = false
    }
    val shown by remember(p) { derivedStateOf { rest.value > 0f } }
    if (!shown) return
    val turn = if (spin) rememberInfiniteTransition(label = "turn").animateFloat(0f, 360f, infiniteRepeatable(tween(850, easing = LinearEasing)), label = "turn") else null
    val swell by animateFloatAsState(if (ready) 1.14f else 1f, spring(0.5f, 500f), label = "swell"); val tint by animateColorAsState(if (ready || spin) c.primary else c.onSurfaceVariant, tween(140), label = "tint")
    Box(Modifier.align(Alignment.TopCenter).graphicsLayer {
        val k = rest.value; translationY = (-52f + 92f * (1f - kotlin.math.exp(-1.7f * k)) / 0.82f).dp.toPx(); alpha = (k * 5f).coerceIn(0f, 1f); scaleX = swell; scaleY = swell
    }.size(46.dp).shadow(10.dp, CircleShape).clip(CircleShape).background(c.surface).border(0.75.dp, c.outlineVariant, CircleShape).semantics { if (spin) { contentDescription = "Refreshing"; liveRegion = LiveRegionMode.Polite } }, Alignment.Center) {
        Canvas(Modifier.size(34.dp).graphicsLayer { rotationZ = turn?.value ?: 0f }) {
            val w = Stroke(2.5.dp.toPx(), cap = StrokeCap.Round)
            if (spin) drawArc(tint, -90f, 100f, false, style = w) else { drawArc(tint.copy(alpha = 0.18f), 0f, 360f, false, style = w); drawArc(tint, -90f, 360f * rest.value.coerceIn(0f, 1f), false, style = w) }
        }
        Icon(I.Rounded.Refresh, null, Modifier.size(20.dp).graphicsLayer { rotationZ = if (spin) 0f else 300f * rest.value.coerceAtMost(1f) - 300f }, tint = tint)
    }
}

/** Says where a slow page is coming from. Quick ones are up before it appears. */
@Composable
private fun Waiting(p: Page) {
    val seen = remember { Animatable(0f) }; LaunchedEffect(Unit) { kotlinx.coroutines.delay(700); seen.animateTo(1f, tween(300)) }
    Column(Modifier.fillMaxSize().graphicsLayer { alpha = seen.value }, Arrangement.Center, Alignment.CenterHorizontally) {
        SiteIcon(hostOf(p.url), 44.dp); Text(hostOf(p.url) ?: "", Modifier.padding(top = 12.dp), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** Floating buttons: tabs, search and the page menu, joined by others when a page calls for them. */
@Composable
private fun Dock(b: Browser, p: Page, collapsed: Boolean, hidden: Boolean, reading: Boolean, hold: Hold, read: () -> Unit, open: (Panel) -> Unit, menu: () -> Unit) {
    val haptic = LocalHapticFeedback.current; val buzz = { haptic.performHapticFeedback(HapticFeedbackType.LongPress) }
    Box(Modifier.fillMaxWidth().navigationBarsPadding().padding(bottom = 6.dp, top = 8.dp).slides(hold).pointerInput(hold) {
        awaitEachGesture {
            val d = awaitFirstDown(requireUnconsumed = false); var x = 0f; var y = 0f; var chose = false
            while (true) {
                val e = awaitPointerEvent(PointerEventPass.Initial); val ch = e.changes.firstOrNull { it.id == d.id } ?: break
                x = ch.position.x - d.position.x; y = ch.position.y - d.position.y; if (hold.open) chose = true
                if (abs(x) > 16.dp.toPx() || -y > 16.dp.toPx()) ch.consume()
                if (!ch.pressed) break
            }
            if (chose) return@awaitEachGesture
            if (-y > 32.dp.toPx() && -y > abs(x)) { buzz(); b.showTabs() }
            else if (abs(x) > 56.dp.toPx()) { buzz(); b.step(if (x > 0) -1 else 1) }
        }
    }, Alignment.Center) {
        val opens = roomy() && !tabsBeside(b)
        AnimatedVisibility(opens && !collapsed, Modifier.align(Alignment.CenterStart).padding(start = 14.dp), enter = fadeIn(tween(200, 50)) + scaleIn(glide(), 0.72f), exit = fadeOut(tween(150)) + scaleOut(tween(220), 0.72f)) {
            val tint = LocalInk.current.ink; GlassButton(null, "Show the tabs beside the page", extra = { SideGlyph(tint) }) { b.setPrefs { it.copy(sideTabs = true) } }
        }
        AnimatedContent(collapsed, transitionSpec = { (fadeIn(tween(200, 50)) + scaleIn(glide(), 0.72f)) togetherWith (fadeOut(tween(150)) + scaleOut(tween(220), 0.72f)) using SizeTransform(clip = false) }, contentAlignment = Alignment.Center, label = "dock") { small ->
            if (small) {
                val bubble = LocalInk.current.ink; val makesWay = aside(b)
                if (!hidden) Row(Modifier.height(30.dp).glass(CircleShape).clickable { p.view.heldAt = null; if (makesWay) b.pads.show(); p.collapsed = false }.drawBehind { if (p.progress < 100) drawRect(bubble.copy(alpha = 0.16f), size = size.copy(width = size.width * p.progress / 100f)) }.semantics { contentDescription = "Show the buttons, ${p.host}" }.padding(horizontal = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(p.host ?: "", style = MaterialTheme.typography.labelMedium, color = LocalInk.current.ink)
                }
            } else {
                val on = b.prefs.buttons; val ink = LocalInk.current.ink
                // Search never leaves the middle, so each side has its own room: one guest on most phones, more on wide screens.
                // What only shows here comes before what the page menu also offers.
                val video = !reading && p.media?.let { it.video && it.playing } == true
                // Private pages aren't handed to other apps, where they would leave a trace.
                val post = if (p.private || "apollo" !in on || "apollo" !in b.kin) null else redditPost(p.url)
                val repo = if (p.private || "gitstore" !in on || "gitstore" !in b.kin) null else githubRepo(p.url)
                val full = compact(b)
                val wanted = buildList {
                    if (post != null) add("apollo")
                    if (repo != null) add("gitstore")
                    if (b.loading != null && "downloads" in on) add("downloads")
                    if (reading) add("reader")
                    if (p.translated != null) add("translate")
                    if (video && "pip" in on) add("pip")
                    // Ahead of full screen, which is in the player too.
                    if (!reading && "mini" in on && p.media?.playing == true || b.mini == p.tabId && p.media != null) add("mini")
                    if (video && "full" in on) add("full")
                    if (p.file && "save" in on) add("save")
                    if (p.translated == null && b.offersTranslation(p)) add("translate")
                    if (!reading && p.article && "reader" in on) add("reader")
                    if (!full && b.canBack() && "back" in on) add("back")
                }
                val room = (((LocalConfiguration.current.screenWidthDp - (if (tabsBeside(b)) SIDE.value.toInt() else 0) - 112) / 2 - (if (opens) 114 else 54)) / 54).coerceIn(1, if (full) 2 else 4).let { if (full && LocalConfiguration.current.screenWidthDp < 470) 1 else it }
                val left = mutableListOf<String>(); val right = mutableListOf<String>()
                for (id in wanted) {
                    val (own, other) = if (id in leftGuests) left to right else right to left
                    if (own.size < room) own += id else if (other.size < room) other += id
                }
                @Composable fun Guest(id: String) = when (id) {
                    "apollo" -> b.kin["apollo"]?.let { icon -> KinButton(icon, "Open in Apollo Delta") { redditPost(p.url)?.let(b::toApollo) } } ?: Unit
                    "gitstore" -> b.kin["gitstore"]?.let { icon -> KinButton(icon, "Follow in GitStore") { githubRepo(p.url)?.let(b::toGitStore) } } ?: Unit
                    "back" -> GlassButton(I.AutoMirrored.Rounded.ArrowBackIos, "Back") { b.back() }
                    "downloads" -> {
                        val at = b.loading ?: Browser.DONE
                        GlassButton(when (at) { Browser.DONE -> I.Rounded.DownloadDone; Browser.FAILED -> I.Rounded.PriorityHigh; else -> I.Rounded.ArrowDownward }, "Downloads", extra = { Canvas(Modifier.size(30.dp)) { drawArc(ink.copy(alpha = 0.25f), 0f, 360f, false, style = Stroke(2.dp.toPx())); drawArc(ink, -90f, 360f * at.coerceIn(0f, 1f), false, style = Stroke(2.dp.toPx(), cap = StrokeCap.Round)) } }) { open(Panel.Downloads) }
                    }
                    "pip" -> GlassButton(I.Outlined.PictureInPictureAlt, "Picture in Picture") { b.floatVideo(p) }
                    "translate" -> GlassButton(I.Rounded.Translate, if (p.translated != null) "Show original" else "Translate", tint = if (p.translated != null) MaterialTheme.colorScheme.primary else null, onHold = { open(Panel.Translate) }) { if (p.translated != null) b.showOriginal(p) else b.translate(p) }
                    "reader" -> GlassButton(if (reading) I.AutoMirrored.Rounded.Article else I.AutoMirrored.Outlined.Article, if (reading) "Reader options" else "Reader") { if (reading) open(Panel.ReaderStyle) else read() }
                    "mini" -> (b.mini == p.tabId).let { up -> GlassButton(I.Rounded.MusicNote, if (up) "Hide mini player" else "Mini player", tint = if (up) MaterialTheme.colorScheme.primary else null) { b.mini = if (up) null else p.tabId } }
                    "full" -> GlassButton(I.Rounded.OpenInFull, "Full screen video") { b.fullVideo(p) }
                    else -> GlassButton(I.Outlined.SaveAlt, "Save to phone") { b.download(p.url) }
                }
                @Composable fun Guests(here: List<String>) { for (id in leftGuests + rightGuests) AnimatedVisibility(id in here, enter = expandHorizontally(glide(), clip = false) + scaleIn(glide(), 0.3f) + fadeIn(), exit = shrinkHorizontally(clip = false) + scaleOut(targetScale = 0.3f) + fadeOut()) { Box(Modifier.padding(horizontal = 4.dp)) { Guest(id) } } }
                val load by animateFloatAsState(if (p.progress < 100) p.progress / 100f else 1f, label = "load")
                // The buttons keep the order they have around the search button: tabs on its left, the menu on its right.
                if (compact(b)) Box(Modifier.padding(horizontal = 14.dp)) { CompactBar(b, p.host ?: "", p.private, hold, { load }, { b.search() }) {
                    GlassButton(I.AutoMirrored.Rounded.ArrowBackIos, "Back", enabled = b.canBack()) { b.back() }
                    Guests(left - "back")
                    GlassButton(I.Outlined.FilterNone, "All tabs") { b.showTabs() }
                    GlassButton(I.Outlined.IosShare, "Share", enabled = p.host != null) { share(b, p.url, p.title) }
                    GlassButton(I.Rounded.MoreHoriz, "Page menu", onClick = menu)
                    Guests(right)
                    GlassButton(I.Outlined.BookmarkBorder, "Bookmarks") { b.shelf = Shelf.Bookmarks }
                } } else Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Row(Modifier.weight(1f), Arrangement.End) {
                        Guests(left)
                        GlassButton(I.Outlined.FilterNone, "All tabs", Modifier.padding(horizontal = 4.dp)) { b.showTabs() }
                    }
                    GlassButton(I.Rounded.Search, "Search or enter address. On ${p.host}", Modifier.padding(horizontal = 4.dp).graphicsLayer { alpha = if (hold.open) 0f else 1f }, 104.dp, onHold = { buzz(); hold.open = true }, extra = {
                        if (p.progress < 100) Box(Modifier.matchParentSize().drawBehind { drawRect(ink.copy(alpha = 0.16f), size = size.copy(width = size.width * load)) })
                    }) { b.search() }
                    Row(Modifier.weight(1f), Arrangement.Start) {
                        GlassButton(I.Rounded.MoreHoriz, "Page menu", Modifier.padding(horizontal = 4.dp), onClick = menu)
                        Guests(right)
                    }
                }
            }
        }
    }
}

private val leftGuests = listOf("back", "downloads", "pip", "translate")
private val rightGuests = listOf("apollo", "gitstore", "mini", "reader", "full", "save")

@Composable
fun Caret(color: Color, h: Dp = 18.dp) = Canvas(Modifier.size(h * 0.7f, h)) {
    val w = 2.5.dp.toPx()
    drawLine(color, androidx.compose.ui.geometry.Offset(w, 0f), androidx.compose.ui.geometry.Offset(w, size.height), w)
    val x = size.width - w; val m = size.height / 2; val a = size.height * 0.22f
    drawPath(Path().apply { moveTo(x - a, m - a); lineTo(x, m); lineTo(x - a, m + a) }, color, style = Stroke(w))
}

/** What is playing, here or in another tab, on a black strip under the page. Pull it down to put it away. */
@Composable
private fun MiniPlayer(b: Browser, m: Page) {
    val s = m.media ?: return
    val rates = listOf(1f, 1.25f, 1.5f, 2f, 0.75f); val scope = rememberCoroutineScope()
    var tall by remember { mutableIntStateOf(0) }; val down = remember { Animatable(1f) }
    LaunchedEffect(Unit) { down.animateTo(0f, glide()) }
    fun close() { scope.launch { down.animateTo(1f, tween(170)); b.closePlayer(m) } }
    Look(private = true) {
        Column(Modifier.fillMaxWidth().background(Color.Black).onSizeChanged { tall = it.height }.graphicsLayer { translationY = size.height * down.value.coerceAtLeast(0f) }
            .draggable(rememberDraggableState { d -> if (tall > 0) scope.launch { down.snapTo((down.value + d / tall).coerceIn(0f, 1f)) } }, Orientation.Vertical, onDragStopped = { v -> if (down.value > 0.4f || v > 900f) close() else scope.launch { down.animateTo(0f, glide()) } })
            .navigationBarsPadding().padding(horizontal = 14.dp).padding(bottom = 10.dp)) {
            Box(Modifier.align(Alignment.CenterHorizontally).padding(top = 7.dp, bottom = 9.dp).size(34.dp, 4.dp).clip(CircleShape).background(Color(0xFF4A4A4D)))
            Row(Modifier.align(Alignment.CenterHorizontally).panel(620.dp), Arrangement.spacedBy(7.dp), Alignment.CenterVertically) {
                Box(Modifier.size(42.dp).clip(CircleShape).background(Color.White).clickable { b.media(m, "toggle") }, Alignment.Center) { Icon(if (s.playing) I.Rounded.Pause else I.Rounded.PlayArrow, if (s.playing) "Pause" else "Play", tint = Color.Black) }
                @Composable fun Dot(label: String, back: Color = Color(0xFF232325), tap: () -> Unit, content: @Composable () -> Unit) = Box(Modifier.size(42.dp).clip(CircleShape).background(back).clickable(onClickLabel = label, onClick = tap), Alignment.Center) { content() }
                Dot("Back 15 seconds", tap = { b.media(m, "skip", -15) }) { Skip(false) }
                Dot("Forward 15 seconds", tap = { b.media(m, "skip", 15) }) { Skip(true) }
                Spacer(Modifier.weight(1f))
                Dot("Change speed", Color.Transparent, { b.media(m, "rate", rates[(rates.indexOf(s.rate) + 1) % rates.size]) }) { Text("${s.rate.toString().removeSuffix(".0")}×", maxLines = 1, softWrap = false, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold) }
                if (s.video) {
                    Dot("Picture in Picture", tap = { b.fromPlayer(m) { b.floatVideo(it) } }) { Icon(I.Outlined.PictureInPictureAlt, "Picture in Picture", Modifier.size(21.dp)) }
                    Dot("Full screen video", tap = { b.fromPlayer(m) { b.fullVideo(it) } }) { Icon(I.Rounded.OpenInFull, "Full screen video", Modifier.size(20.dp)) }
                }
                val here = m.tabId == b.currentId
                Dot(if (here) "Hide" else "Stop and hide", tap = ::close) { Icon(I.Rounded.Close, if (here) "Hide player" else "Stop and hide player", Modifier.size(21.dp)) }
            }
            Row(Modifier.fillMaxWidth().clickable(enabled = m.tabId != b.currentId) { b.select(m.tabId) }.padding(top = 10.dp), Arrangement.Center, Alignment.CenterVertically) {
                SiteIcon(m.host, 16.dp)
                Text(m.title.ifBlank { m.host ?: "" }, Modifier.padding(horizontal = 8.dp).weight(1f, false), maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                Text(m.host ?: "", maxLines = 1, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Levels(s.playing)
            }
        }
    }
}

/** A round arrow with 15 in it. */
@Composable
private fun Skip(ahead: Boolean) = Box(Modifier.size(28.dp), Alignment.Center) {
    Icon(I.Rounded.Replay, if (ahead) "Forward 15 seconds" else "Back 15 seconds", Modifier.fillMaxSize().graphicsLayer { scaleX = if (ahead) -1f else 1f })
    Text("15", Modifier.padding(top = 3.dp).clearAndSetSemantics { }, fontSize = with(LocalDensity.current) { 8.5.dp.toSp() }, lineHeight = with(LocalDensity.current) { 9.dp.toSp() }, fontWeight = FontWeight.Bold)
}

/** Three little bars that dance while something plays. */
@Composable
private fun Levels(playing: Boolean) {
    val beat = if (playing) rememberInfiniteTransition(label = "levels").animateFloat(0f, 6.2832f, infiniteRepeatable(tween(1100, easing = LinearEasing)), label = "beat") else null
    Canvas(Modifier.padding(start = 8.dp).size(12.dp, 10.dp)) {
        val w = 2.5.dp.toPx(); val t = beat?.value
        for (i in 0..2) { val h = size.height * (if (t == null) 0.35f else 0.62f + 0.36f * kotlin.math.sin(t * (1 + i % 2) + i * 2.1f)); drawRoundRect(Color(0xFFB9B9BE), androidx.compose.ui.geometry.Offset(i * (size.width - w) / 2, size.height - h), androidx.compose.ui.geometry.Size(w, h), androidx.compose.ui.geometry.CornerRadius(w / 2)) }
    }
}

@Composable
private fun FindBar(p: Page, modifier: Modifier, close: () -> Unit) {
    var q by remember { mutableStateOf("") }
    var hits by remember { mutableStateOf(0 to 0) }
    val focus = remember { FocusRequester() }; val ink = LocalInk.current
    LaunchedEffect(Unit) { p.view.setFindListener { i, n, _ -> hits = (if (n == 0) 0 else i + 1) to n }; focus.requestFocus() }
    CompositionLocalProvider(LocalContentColor provides ink.ink) {
        Row(modifier.panel(620.dp).imePadding().navigationBarsPadding().padding(12.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
            Row(Modifier.weight(1f).height(48.dp).glass(CircleShape, ink.tint.copy(alpha = 0.8f)).padding(start = 18.dp, end = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                PlainField(q, { q = it; p.view.findAllAsync(it) }, "Find on Page", Modifier.weight(1f).focusRequester(focus), KeyboardOptions(imeAction = ImeAction.Search)) { p.view.findNext(true) }
                if (q.isNotEmpty()) Text("${hits.first}/${hits.second}", style = MaterialTheme.typography.labelMedium)
                Tap(I.Rounded.KeyboardArrowUp, "Previous match", Modifier.size(38.dp)) { p.view.findNext(false) }
                Tap(I.Rounded.KeyboardArrowDown, "Next match", Modifier.size(38.dp)) { p.view.findNext(true) }
            }
            GlassButton(I.Rounded.Close, "Done", onClick = close)
        }
    }
}

@Composable
fun PlainField(value: String, change: (String) -> Unit, hint: String, modifier: Modifier = Modifier, options: KeyboardOptions = KeyboardOptions.Default, singleLine: Boolean = true, done: () -> Unit = {}) =
    BasicTextField(value, change, modifier, singleLine = singleLine, keyboardOptions = options, keyboardActions = KeyboardActions { done() },
        textStyle = MaterialTheme.typography.bodyLarge.copy(color = LocalContentColor.current), cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
        decorationBox = { inner -> Box(contentAlignment = Alignment.CenterStart) { if (value.isEmpty()) Text(hint, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1); inner() } })

@Composable
fun FailureView(b: Browser, p: Page, f: Failure) = Look(p.private) {
    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).padding(horizontal = 28.dp), Arrangement.Center) {
        Caret(MaterialTheme.colorScheme.primary, 40.dp)
        Text(f.title, Modifier.padding(top = 20.dp), style = MaterialTheme.typography.headlineSmall)
        Text(f.detail, Modifier.padding(top = 8.dp, bottom = 22.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
        Button({ if (f.blockedHost != null) b.setPrefs { it.copy(blockedSites = it.blockedSites.filterNot { s -> f.blockedHost == s || f.blockedHost.endsWith(".$s") }) }; b.reload(of = p) }, shape = soft) { Text(if (f.blockedHost != null) "Unblock and open" else "Try again") }
        if (p.app == null) TextButton({ b.ui = Ui.Search(p.private, f.url, newTab = false) }) { Text("Edit the address") }
        f.insecure?.let { u -> TextButton({ b.ask = Ask("Open without encryption?", "Anyone on the same network could read or change this page.", "Open anyway") { p.failure = null; p.view.loadUrl(u) } }) { Text("Open without encryption") } }
        if (p.app == null && b.canBack()) TextButton({ b.back() }) { Text("Go back") }
    }
}


/** Notes [host] as what is on screen for as long as this screen is in front. */
@Composable
fun Watched(b: Browser, host: String?) = androidx.lifecycle.compose.LifecycleResumeEffect(host) { b.fragile.show(host); onPauseOrDispose { b.fragile.show(null) } }
