package app.mobilebrowser.ui

import android.app.DownloadManager
import android.content.Intent
import android.print.PrintManager
import android.webkit.WebView
import android.webkit.WebResourceRequest
import android.webkit.WebViewClient
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.*
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons as I
import androidx.compose.material.icons.automirrored.outlined.*
import androidx.compose.material.icons.automirrored.rounded.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import kotlinx.coroutines.launch
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.nestedscroll.*
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.*
import androidx.compose.ui.platform.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.*
import androidx.compose.ui.text.style.*
import androidx.compose.ui.unit.*
import androidx.compose.ui.viewinterop.AndroidView
import app.mobilebrowser.core.*
import app.mobilebrowser.web.*
import org.json.JSONObject
import kotlin.math.*

/** A round button for the corners of a sheet. */
@Composable
fun Corner(i: ImageVector, label: String, tint: Color = LocalContentColor.current, tap: () -> Unit) = Box(Modifier.size(44.dp).clip(CircleShape).background(MaterialTheme.colorScheme.surfaceVariant).border(0.75.dp, MaterialTheme.colorScheme.outlineVariant, CircleShape).clickable(role = Role.Button, onClick = tap), Alignment.Center) { Icon(i, label, Modifier.size(22.dp), tint = tint) }

/** Closes the sheet this is called in, letting it slide away first. */
val LocalClose = compositionLocalOf<() -> Unit> { {} }

/**
 * Pulling a tall sheet down to close it. Its lists get swiped up and down all the time, and a swipe that runs on past the top must not take the
 * sheet along. So a pull on the list only counts when it starts at the top with the list at rest for a moment, and not when it is a hard flick.
 * Then a fifth of the screen is enough, and a tick says when. On the title there is nothing to mistake it for, so there less will do.
 */
private class Tug(val far: Float, val fast: Float, val scope: kotlinx.coroutines.CoroutineScope, val tick: () -> Unit, val close: () -> Unit) : NestedScrollConnection {
    val shift = mutableFloatStateOf(0f)
    /** How far the finger has pulled. */
    private var pull = 0f; private var back: kotlinx.coroutines.Job? = null; private var gone = false
    /** When the list last moved, and whether the swipe going on may pull. Null until it has tried to. */
    private var moved = 0L; private var may: Boolean? = null
    private fun now() = android.os.SystemClock.uptimeMillis()
    private fun by(dy: Float, enough: Float): Float {
        if (gone) return 0f; back?.cancel(); val was = pull; pull = (pull + dy).coerceAtLeast(0f)
        if (was < enough && pull >= enough) tick()
        shift.floatValue = pull * LAG; return pull - was
    }
    private fun end(shut: Boolean) {
        if (pull == 0f || gone) return
        if (shut) { gone = true; close(); return }
        back = scope.launch { Animatable(pull).animateTo(0f, spring(stiffness = Spring.StiffnessMediumLow)) { pull = value.coerceAtLeast(0f); shift.floatValue = pull * LAG } }
    }
    fun title(dy: Float) { by(dy, far * 0.6f) }
    fun titleEnd(speed: Float) = end(pull >= far * 0.6f && speed > -fast / 4)
    override fun onPreScroll(available: Offset, source: NestedScrollSource) = if (source == NestedScrollSource.UserInput && pull > 0f && available.y < 0f) Offset(0f, by(available.y, far)) else Offset.Zero
    override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
        if (consumed.y != 0f) { moved = now(); if (source == NestedScrollSource.UserInput) may = false }
        // A controller's stick, or a wheel, never lets go, so it can't pull.
        if (source != NestedScrollSource.UserInput || available.y <= 0f || now() - Pointer.wheeled < 400) return Offset.Zero
        if (may == null) may = now() - moved > 500
        return if (may == true) Offset(0f, by(available.y, far)) else Offset.Zero
    }
    override suspend fun onPreFling(available: Velocity): Velocity {
        // Someone flicking at the top is still scrolling as far as they know.
        may = null; if (available.y > fast) moved = now()
        val held = pull > 0f; end(pull >= far && available.y in -fast / 4..fast); return if (held) available else Velocity.Zero
    }
    private companion object { const val LAG = 0.6f }
}

@Composable
private fun rememberTug(close: () -> Unit): Tug {
    val d = LocalDensity.current; val far = LocalWindowInfo.current.containerSize.height * 0.2f; val scope = rememberCoroutineScope(); val feel = LocalHapticFeedback.current; val last by rememberUpdatedState(close)
    return remember(far, d) { Tug(far, with(d) { 2800.dp.toPx() }, scope, { feel.performHapticFeedback(HapticFeedbackType.GestureThresholdActivate) }) { last() } }
}
/** Everything that isn't a list can be pulled as well. */
@Composable
private fun Modifier.tug(t: Tug) = graphicsLayer { translationY = t.shift.floatValue }.nestedScroll(t).handle(t)
@Composable
private fun Modifier.handle(t: Tug) = draggable(rememberDraggableState { t.title(it) }, Orientation.Vertical, onDragStopped = { t.titleEnd(it) })

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun Sheet(title: String, close: () -> Unit, back: (() -> Unit)? = null, tall: Boolean = false, trail: @Composable () -> Unit = {}, body: @Composable ColumnScope.() -> Unit) {
    val state = rememberModalBottomSheetState(tall); val scope = rememberCoroutineScope()
    val slide = { scope.launch { state.hide() }.invokeOnCompletion { close() }; Unit }
    val tug = rememberTug(slide)
    ModalBottomSheet(close, if (tall) Modifier.tug(tug) else Modifier, state, sheetGesturesEnabled = !tall, containerColor = MaterialTheme.colorScheme.background, dragHandle = null, shape = RoundedCornerShape(topStart = 34.dp, topEnd = 34.dp)) {
        SameBars()
        CompositionLocalProvider(LocalClose provides slide) {
            Row(Modifier.fillMaxWidth().padding(12.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                if (back != null) Corner(I.Rounded.ChevronLeft, "Back", tap = back) else Spacer(Modifier.width(44.dp))
                Text(title, Modifier.weight(1f).padding(horizontal = 8.dp).semantics { heading() }, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
                Corner(I.Rounded.Close, "Close", tap = slide)
            }
            Row(Modifier.align(Alignment.End).padding(horizontal = 12.dp)) { trail() }
            body()
            Spacer(Modifier.height(16.dp))
        }
    }
}

/**
 * A sheet that fills the screen, with controls floating over the list at both ends. [half] opens it half way up first.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BigSheet(close: () -> Unit, half: Boolean = false, top: @Composable BoxScope.() -> Unit, foot: (@Composable RowScope.() -> Unit)? = null, body: @Composable () -> Unit) {
    val state = rememberModalBottomSheetState(!half); val scope = rememberCoroutineScope()
    val slide = { scope.launch { state.hide() }.invokeOnCompletion { close() }; Unit }
    val d = LocalDensity.current; val gap = WindowInsets.statusBars.getTop(d) + with(d) { 8.dp.roundToPx() }
    val full = LocalWindowInfo.current.containerSize.height - gap
    val tug = rememberTug(slide)
    ModalBottomSheet(close, if (half) Modifier else Modifier.tug(tug), state, sheetGesturesEnabled = half, containerColor = MaterialTheme.colorScheme.background, dragHandle = null, shape = RoundedCornerShape(topStart = 34.dp, topEnd = 34.dp), contentWindowInsets = { WindowInsets(0) }) {
        SameBars()
        CompositionLocalProvider(LocalClose provides slide) {
            // The keyboard shortens the space on offer; keep the gap at the top then too.
            Box(Modifier.fillMaxWidth().layout { m, k -> val h = minOf(full, k.maxHeight - gap).coerceAtLeast(0); val x = m.measure(k.copy(minHeight = h, maxHeight = h)); layout(x.width, h) { x.place(0, 0) } }) {
                Box(Modifier.fillMaxSize().fade(top = 76.dp, bottom = 40.dp)) { body() }
                // The list runs on under the title, and would take its touches.
                Box((if (half) Modifier else Modifier.handle(tug)).fillMaxWidth().padding(12.dp).height(44.dp), content = top)
                // Rides up while the sheet is only half open, so the controls never sit below the screen.
                if (foot != null) Row(Modifier.align(Alignment.BottomCenter).offset { IntOffset(0, -(runCatching { state.requireOffset() }.getOrDefault(0f).toInt() - gap).coerceAtLeast(0)) }.fillMaxWidth().imePadding().navigationBarsPadding().padding(horizontal = 16.dp, vertical = 8.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically, foot)
            }
        }
    }
}
val bigPad = PaddingValues(top = 72.dp, bottom = 120.dp)

@Composable
fun Glyph(i: ImageVector) = Icon(i, null, Modifier.size(21.dp))

fun share(b: Browser, url: String, title: String) {
    b.activity?.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, cleanLink(url)).putExtra(Intent.EXTRA_SUBJECT, title), null))
}

/** The frosted card behind the three dots. Lives in the page's own window so the page shows through it. */
@Composable
fun PageMenu(b: Browser, p: Page, close: () -> Unit, open: (Panel) -> Unit) {
    val pinned = b.saved.pins.firstOrNull { it.url == p.url }; val rule = b.saved.rule(p.host); val host = p.host
    val dark = LocalInk.current.dark; val card = if (dark) Color(0x17FFFFFF) else Color(0x99FFFFFF); val c = MaterialTheme.colorScheme
    var pulled by remember { mutableFloatStateOf(0f) }
    val screen = LocalConfiguration.current.screenHeightDp
    fun print() { close(); b.activity?.getSystemService(PrintManager::class.java)?.print(p.title.ifBlank { "Page" }, p.view.createPrintDocumentAdapter(p.title.ifBlank { "page" }), null) }
    val shape = RoundedCornerShape(38.dp)
    Box(Modifier.navigationBarsPadding().padding(6.dp).graphicsLayer { translationY = pulled }.panel().height((screen * 0.53f).dp.coerceAtLeast(300.dp)).glass(shape, if (dark) Color(0xCC2B2B2E) else Color(0xCCEFEFF4), 26.dp).pointerInput(Unit) { detectTapGestures { } }) {
        Column(Modifier.fillMaxSize().fade(top = 66.dp, bottom = 64.dp).verticalScroll(rememberScrollState()).padding(top = 66.dp, bottom = 74.dp)) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp), Arrangement.spacedBy(8.dp)) {
                @Composable fun Big(i: ImageVector, n: String, on: Boolean = false, tap: () -> Unit) = Column(Modifier.weight(1f).clip(RoundedCornerShape(22.dp)).background(if (on) c.primary.copy(alpha = 0.45f) else card).clickable(role = Role.Button) { tap() }.padding(top = 13.dp, bottom = 11.dp), horizontalAlignment = Alignment.CenterHorizontally) { Icon(i, null, Modifier.size(23.dp)); Text(n, Modifier.padding(top = 5.dp), style = MaterialTheme.typography.labelMedium) }
                Big(I.Outlined.IosShare, "Share") { close(); share(b, p.url, p.title) }
                Big(I.Outlined.PushPin, if (pinned != null) "Unpin" else "Pin", pinned != null) {
                    b.update { s -> if (pinned != null) s.copy(pins = s.pins - pinned) else s.copy(pins = s.pins + Pin(p.url, p.title)) }
                    b.say(if (pinned != null) "Unpinned" else "Pinned to search"); close()
                }
                Big(I.Outlined.BookmarkBorder, "Save") { open(Panel.Bookmark) }
                Big(I.Outlined.LaptopMac, "Desktop", rule.desktop == true) { if (host != null) { b.setRule(host) { it.copy(desktop = rule.desktop != true) }; b.reload() }; close() }
            }
            Group(color = card) {
                var more by remember { mutableStateOf(false) }
                Line("Show Reader", lead = { Glyph(I.AutoMirrored.Outlined.Article) }, trail = { Box { Box(Modifier.size(34.dp).clip(CircleShape).clickable(onClickLabel = "Reader options") { more = true }, Alignment.Center) { UpDown() }
                    Options(more, { more = false }, listOf(0 to "Show Reader", 1 to if (rule.reader == true) "Stop opening automatically here" else "Always open on this site"), null) { if (it == 1 && host != null) { b.setRule(host) { r -> r.copy(reader = rule.reader != true) }; if (rule.reader != true) open(Panel.Reader) } else open(Panel.Reader) } } }) { open(Panel.Reader) }
                Line("Hide Elements", lead = { Glyph(I.Outlined.Bolt) }) { open(Panel.Zap) }
                Line("Find on Page", lead = { Glyph(I.Outlined.FindInPage) }) { open(Panel.Find) }
                Line(if (p.translated != null) "Show Original" else "Translate Page", lead = { Glyph(I.Outlined.Translate) }, trail = { Box(Modifier.size(34.dp).clip(CircleShape).clickable(onClickLabel = "Choose a language") { open(Panel.Translate) }, Alignment.Center) { UpDown() } }) { close(); if (p.translated != null) b.showOriginal(p) else b.translate(p) }
                Zoom(rule.zoom ?: 100, "Page Zoom", I.Outlined.FormatSize) { z -> if (host != null) b.setRule(host) { it.copy(zoom = z) } }
                if (b.prefs.summarize) Line("Summarize", lead = { Glyph(I.AutoMirrored.Rounded.ShortText) }) { close(); b.summarize() }
                if (b.prefs.summarize) Line("Ask About This Page", lead = { Glyph(I.Outlined.QuestionAnswer) }) { close(); b.askPage() }
            }
            Group(color = card) {
                Line("View Old Versions", "From the Wayback Machine", lead = { Glyph(I.Outlined.History) }) { close(); b.open("https://web.archive.org/web/*/${p.url}", parent = p.tabId) }
                Line("Reload Without Blocking", "If something looks broken", lead = { Glyph(I.Outlined.RemoveModerator) }) { b.reload(false); close() }
                Line("Copy as Markdown", lead = { Glyph(I.Outlined.ContentCopy) }) { close(); b.launch { val o = runCatching { JSONObject(p.run(b.js("extract"))!!) }.getOrNull(); if (o == null) b.say("Couldn't read this page") else { b.copy(p.title, o.optString("md")); b.say("Copied as Markdown") } } }
                if (b.prefs.devTools) {
                    Line("Inspect", lead = { Glyph(I.Outlined.HighlightAlt) }) { open(Panel.Inspect) }
                    Line("Console", lead = { Glyph(I.Outlined.Terminal) }, value = if (p.log.isEmpty()) null else "${p.log.size}") { open(Panel.Console) }
                    Line("Page Source", lead = { Glyph(I.Outlined.Code) }) { open(Panel.Source) }
                }
            }
            if (host != null) Group(color = card) { Line("Forget This Website", lead = { Icon(I.Outlined.Delete, null, Modifier.size(21.dp), tint = c.error) }, color = c.error) { b.ask = Ask("Forget $host?", "You'll be signed out there, and its history and settings are removed.", "Forget") { b.forget(host); close() } } }
        }
        val pill = if (dark) Color(0xF03B3B3F) else Color(0xF5FFFFFF)
        Row(Modifier.padding(11.dp).fillMaxWidth().height(46.dp).clip(CircleShape).background(pill).border(0.75.dp, Brush.verticalGradient(LocalInk.current.rim), CircleShape)
            .draggable(rememberDraggableState { pulled = (pulled + it).coerceAtLeast(0f) }, Orientation.Vertical, onDragStopped = { v -> if (pulled > 160f || v > 900f) close() else animate(pulled, 0f) { x, _ -> pulled = x } }).padding(horizontal = 5.dp), verticalAlignment = Alignment.CenterVertically) {
            Tap(I.Rounded.ChevronLeft, "Back", Modifier.size(38.dp), enabled = b.canBack()) { b.back(); close() }
            Tap(I.Rounded.ChevronRight, "Forward", Modifier.size(38.dp), enabled = p.canForward) { p.view.goForward(); close() }
            Row(Modifier.weight(1f).fillMaxHeight().clickable(onClickLabel = "Edit the address") { close(); b.ui = Ui.Search(p.private, p.url, newTab = false) }, Arrangement.Center, Alignment.CenterVertically) {
                val safe = p.url.startsWith("https")
                Icon(if (safe) I.Rounded.Lock else I.Rounded.LockOpen, if (safe) "Encrypted" else "Not encrypted", Modifier.size(14.dp), tint = if (safe) c.onSurfaceVariant else c.error)
                Text(host ?: "This page", Modifier.padding(start = 5.dp), maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyLarge)
            }
            Tap(I.Rounded.Link, "Copy link", Modifier.size(38.dp)) { b.copy("Link", cleanLink(p.url)); b.say("Link copied"); close() }
            Tap(I.Rounded.Refresh, "Reload", Modifier.size(38.dp)) { b.reload(); close() }
        }
        Row(Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(11.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
            @Composable fun Round(i: ImageVector, n: String, tap: () -> Unit) = Box(Modifier.size(46.dp).clip(CircleShape).background(pill).border(0.75.dp, Brush.verticalGradient(LocalInk.current.rim), CircleShape).clickable(role = Role.Button, onClick = tap), Alignment.Center) { Icon(i, n, Modifier.size(22.dp)) }
            Round(I.Outlined.SaveAlt, "Save as PDF or print") { print() }
            Row(Modifier.height(46.dp).clip(CircleShape).background(pill).border(0.75.dp, Brush.verticalGradient(LocalInk.current.rim), CircleShape).clickable(role = Role.Button) { open(Panel.Site) }.padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) { SiteIcon(host, 20.dp); Text("Site Settings", Modifier.padding(start = 8.dp), style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold) }
            Round(I.Outlined.Settings, "Settings") { close(); b.shelf = Shelf.Settings }
        }
    }
}

@Composable
fun SiteSheet(b: Browser, p: Page, close: () -> Unit, open: (Panel) -> Unit) {
    val host = p.host ?: return
    val r = b.saved.rule(host)
    fun set(reload: Boolean = false, f: (SiteRule) -> SiteRule) { b.setRule(host, f); if (reload) b.reload(of = p) }
    Sheet(host, close, tall = true, trail = { TextButton({ b.reload(of = p); close() }) { Icon(I.Rounded.Refresh, null, Modifier.size(18.dp)); Text("Reload", Modifier.padding(start = 6.dp)) } }) {
        Column(Modifier.verticalScroll(rememberScrollState())) {
            Group(note = "${p.blocked} requests blocked on this page.") { Toggle("Block Ads and Trackers", null, r.blocking != false, icon = I.Outlined.Shield) { v -> set(true) { it.copy(blocking = v) } } }
            Group {
                Zoom(r.zoom ?: 100, "Page Zoom", I.Outlined.FormatSize) { z -> set { it.copy(zoom = z) } }
                Line("Site Color", lead = { if (r.tint != null) Box(Modifier.size(21.dp).clip(CircleShape).background(Color(r.tint))) else Glyph(I.Outlined.Palette) }, value = if (r.tint == null) "None" else null, trail = { More() }) { open(Panel.Tint) }
                Toggle("Dark Version", "When your phone is dark", r.dark == true, icon = I.Outlined.DarkMode) { v -> set(true) { it.copy(dark = v) } }
                Toggle("Desktop Version", null, r.desktop == true, icon = I.Outlined.LaptopMac) { v -> set(true) { it.copy(desktop = v) } }
                if (p.app == null) Toggle("Open Articles in Reader", null, r.reader == true, icon = I.AutoMirrored.Outlined.Article) { v -> set { it.copy(reader = v) } }
                if (p.app == null) Toggle("Hide the Buttons", "While you read. Scroll up quickly to see them", r.hideBar == true, icon = I.Outlined.Fullscreen) { v -> set { it.copy(hideBar = v) } }
            }
            Group {
                Toggle("Allow Downloads", null, r.downloads != false, icon = I.Outlined.FileDownload) { v -> set { it.copy(downloads = v) } }
                Toggle("JavaScript", "Many sites need it", r.js != false, icon = I.Outlined.Code) { v -> set(true) { it.copy(js = v) } }
                Pick("3D Graphics", b.fragile.level(host), listOf(0 to "Full", 1 to "Lighter", 2 to "Off"), I.Outlined.ViewInAr) { v -> b.fragile.set(host, v); b.reload(of = p) }
                if (b.prefs.devTools) Line("Custom CSS", lead = { Glyph(I.Outlined.Brush) }, value = if (r.css.isBlank()) "None" else "${r.css.lines().size} lines", trail = { More() }) { open(Panel.Css) }
            }
            if (r.hidden.isNotEmpty()) Group("Hidden Elements") {
                for (h in r.hidden) Line(h.substringAfterLast(" > "), lead = { Glyph(I.Outlined.Bolt) }, trail = { TextButton({ set { it.copy(hidden = it.hidden - h) } }) { Text("Show") } }) {}
                if (r.hidden.size > 1) Line("Show Everything Again", color = MaterialTheme.colorScheme.primary) { set { it.copy(hidden = emptyList()) } }
            }
            Group { Line("Forget This Website", lead = { Icon(I.Outlined.Delete, null, Modifier.size(21.dp), tint = MaterialTheme.colorScheme.error) }, color = MaterialTheme.colorScheme.error) {
                b.ask = Ask("Forget $host?", "You'll be signed out there, and its history and settings are removed.", "Forget") { b.forget(host); close() }
            } }
        }
    }
}

@Composable
fun Zoom(value: Int, title: String = "Page Zoom", icon: ImageVector? = null, set: (Int) -> Unit) {
    val steps = listOf(50, 65, 75, 85, 90, 95, 100, 105, 110, 115, 125, 130, 140, 150, 160, 175, 200)
    @Composable fun Step(i: ImageVector, n: String, on: Boolean, tap: () -> Unit) = Box(Modifier.size(32.dp).clip(CircleShape).background(LocalContentColor.current.copy(alpha = if (on) 0.18f else 0.07f)).clickable(on, role = Role.Button, onClick = tap), Alignment.Center) { Icon(i, n, Modifier.size(19.dp)) }
    Line(title, lead = icon?.let { { Glyph(it) } }, trail = { Row(verticalAlignment = Alignment.CenterVertically) {
        Step(I.Rounded.Remove, "Smaller", value > steps.first()) { set(steps.last { it < value }) }
        Text("$value%", Modifier.width(58.dp), textAlign = TextAlign.Center, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Step(I.Rounded.Add, "Larger", value < steps.last()) { set(steps.first { it > value }) }
    } }) { set(100) }
}

@Composable
fun TintSheet(b: Browser, p: Page, back: () -> Unit) {
    val host = p.host ?: return
    val now = b.saved.rule(host).tint
    val hsv = remember { FloatArray(3).also { android.graphics.Color.colorToHSV((now ?: 0xFF7FB69A).toInt(), it) } }
    var hue by remember { mutableFloatStateOf(hsv[0]) }; var sat by remember { mutableFloatStateOf(hsv[1]) }
    fun apply(c: Color) = b.setRule(host) { it.copy(tint = c.toArgb().toLong() and 0xFFFFFFFFL) }
    Sheet("Site Color", back, back, trail = { if (now != null) TextButton({ b.setRule(host) { it.copy(tint = null) } }) { Text("Remove") } }) {
        Column(Modifier.padding(horizontal = 20.dp), Arrangement.spacedBy(18.dp)) {
            Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
                for (c in spaceColors) { val col = Color(c); Box(Modifier.size(36.dp).clip(RoundedCornerShape(10.dp)).background(col).border(if (now == c) 3.dp else 0.dp, MaterialTheme.colorScheme.onBackground, RoundedCornerShape(10.dp)).clickable { val o = FloatArray(3); android.graphics.Color.colorToHSV(c.toInt(), o); hue = o[0]; sat = o[1]; apply(col) }) }
            }
            // A hue wheel: angle is the colour, distance from the centre its strength.
            val pick = { o: Offset, s: Float -> val d = o - Offset(s / 2, s / 2); hue = ((atan2(d.y, d.x) * 180f / PI.toFloat()) + 360f) % 360f; sat = (d.getDistance() / (s / 2)).coerceIn(0f, 1f); apply(Color.hsv(hue, sat, 0.9f)) }
            Canvas(Modifier.size(220.dp).align(Alignment.CenterHorizontally).semantics { contentDescription = "Colour wheel" }.pointerInput(host) { detectTapGestures { pick(it, size.width.toFloat()) } }.pointerInput(host) { detectDragGestures { c, _ -> c.consume(); pick(c.position, size.width.toFloat()) } }) {
                drawCircle(Brush.sweepGradient((0..12).map { Color.hsv(it * 30f % 360f, 1f, 0.9f) }))
                drawCircle(Brush.radialGradient(listOf(Color(0xFFE6E6E6), Color(0x00E6E6E6))))
                val a = hue * PI.toFloat() / 180f; val at = center + Offset(cos(a), sin(a)) * (sat * size.width / 2 * 0.92f)
                drawCircle(Color.White, 13.dp.toPx(), at); drawCircle(Color.hsv(hue, sat, 0.9f), 10.dp.toPx(), at)
            }
        }
    }
}

@Composable
fun TranslateSheet(b: Browser, p: Page, close: () -> Unit) {
    val usual = b.translateTarget()
    Sheet("Translate Into", close, tall = true, trail = { if (p.translated != null) TextButton({ b.showOriginal(p); close() }) { Text("Show original") } }) {
        LazyColumn(Modifier.padding(horizontal = 4.dp)) { items(listOf(usual) + (b.translator.languages - usual)) { l -> Line(b.translator.nameOf(l), if (l == usual) "Your usual language" else null, trail = { if (l == p.translated) Glyph(I.Rounded.Check) }) { b.translate(p, l); close() } } }
    }
}

@Composable
fun CssSheet(b: Browser, p: Page, back: () -> Unit) {
    val host = p.host ?: return
    var t by remember { mutableStateOf(b.saved.rules[host]?.css.orEmpty()) }
    Sheet("CSS for $host", back, back, tall = true, trail = { TextButton({ b.setRule(host) { it.copy(css = t) }; back() }) { Text("Save") } }) {
        OutlinedTextField(t, { t = it }, Modifier.fillMaxWidth().heightIn(min = 220.dp).padding(horizontal = 20.dp), textStyle = LocalTextStyle.current.copy(fontFamily = FontFamily.Monospace, fontSize = 14.sp), placeholder = { Text("body { font-family: serif }") })
    }
}

/** A page to look at without going there. [after] is how long to leave it, so that what it rises with isn't held up by the page being built. */
@Composable
fun Peek(b: Browser, url: String, private: Boolean = b.inPrivate, modifier: Modifier = Modifier.fillMaxWidth().padding(16.dp).height(340.dp).clip(soft), after: Long = 0) {
    var page by remember { mutableStateOf<Page?>(null) }; val c = MaterialTheme.colorScheme
    // Goes through the same page setup as a tab, so blocking and private data rules apply here too.
    LaunchedEffect(Unit) { kotlinx.coroutines.delay(after); page = b.ensure(Tab(id = Page.PEEK + newId(), url = url, private = private)) }
    DisposableEffect(Unit) { onDispose { page?.let { b.pages.remove(it.tabId); it.view.destroy() } } }
    Box(modifier.background(c.background)) {
        val p = page; val wrong = p?.failure
        if (p != null) AndroidView({ p.view.apply { (parent as? android.view.ViewGroup)?.removeView(this); setOnTouchListener { v, _ -> v.parent.requestDisallowInterceptTouchEvent(true); false } } }, Modifier.fillMaxSize())
        val cover by animateFloatAsState(if (p?.ready == true && wrong == null) 0f else 1f, tween(220), label = "cover"); val covered by remember { derivedStateOf { cover > 0f } }
        if (covered) Column(Modifier.fillMaxSize().graphicsLayer { alpha = cover }.background(c.background).pointerInput(Unit) { detectTapGestures { } }.padding(28.dp), Arrangement.Center, Alignment.CenterHorizontally) {
            val host = hostOf(wrong?.url?.takeIf { it.startsWith("http") } ?: p?.url ?: url)
            SiteIcon(host, 40.dp)
            Text(wrong?.title ?: host.orEmpty(), Modifier.padding(top = 12.dp), style = if (wrong != null) MaterialTheme.typography.titleMedium else MaterialTheme.typography.bodyMedium, color = if (wrong != null) c.onBackground else c.onSurfaceVariant, textAlign = TextAlign.Center)
            if (wrong != null) Text(wrong.detail, Modifier.padding(top = 4.dp), style = MaterialTheme.typography.bodyMedium, color = c.onSurfaceVariant, textAlign = TextAlign.Center)
        }
    }
}

/** What is in a downloaded file, or a sign for its kind while there is nothing to see. */
@Composable
private fun Preview(b: Browser, d: Download, done: Boolean, gone: Boolean) {
    val c = LocalContext.current; val kind = remember(d.name) { fileKind(d.name) }
    val pic by produceState(Previews.ready(d.id), d.id, done) {
        if (!done || value != null) return@produceState
        val at = if (d.own != null) d.own.takeIf { it.isNotEmpty() }?.let(android.net.Uri::parse) else runCatching { c.getSystemService(DownloadManager::class.java).getUriForDownloadedFile(d.id) }.getOrNull()
        if (at != null) value = Previews.of(c, d.id, at, kind, d !in b.privateDownloads)
    }
    val shape = RoundedCornerShape(10.dp); val dark = LocalInk.current.dark
    Box(Modifier.size(42.dp).graphicsLayer { alpha = if (gone) 0.45f else 1f }.clip(shape).background(if (dark) Color(0x1FFFFFFF) else Color(0x12000000)), Alignment.Center) {
        Crossfade(pic.takeIf { !gone }, animationSpec = tween(200), label = "preview") { p ->
            Box(Modifier.fillMaxSize(), Alignment.Center) {
                if (p == null) Icon(when (kind) {
                    FileKind.Picture -> I.Outlined.Image; FileKind.Video -> I.Outlined.Movie; FileKind.Sound -> I.Outlined.MusicNote; FileKind.Pdf -> I.Outlined.PictureAsPdf
                    FileKind.App -> I.Outlined.Android; FileKind.Archive -> I.Outlined.FolderZip; else -> I.Outlined.Description
                }, null, Modifier.size(22.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                else {
                    Image(remember(p) { p.asImageBitmap() }, null, Modifier.fillMaxSize().border(0.5.dp, if (dark) Color(0x26FFFFFF) else Color(0x1F000000), shape), contentScale = androidx.compose.ui.layout.ContentScale.Crop)
                    if (kind == FileKind.Video) Box(Modifier.size(18.dp).background(Color(0x8C000000), CircleShape), Alignment.Center) { Icon(I.Rounded.PlayArrow, null, Modifier.size(14.dp), tint = Color.White) }
                }
            }
        }
    }
}

/** Every download with where it has got to. Tapping one shows it in its folder. */
@Composable
private fun DownloadRows(b: Browser, modifier: Modifier = Modifier, pad: PaddingValues = PaddingValues()) {
    val dm = LocalContext.current.getSystemService(DownloadManager::class.java)
    val files = LocalContext.current.contentResolver
    var state by remember { mutableStateOf<Map<Long, Pair<Int, Int>>?>(null) }; val list = b.downloads
    LaunchedEffect(list) {
        while (true) {
            val ids = list.map { it.id }.filter { it > 0 }.toLongArray(); val going = b.fetching.toMap()
            state = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { buildMap {
                for (d in list) if (d.own != null) { val at = going[d.id]
                    if (at != null) put(d.id, (if (at < 0) DownloadManager.STATUS_FAILED else DownloadManager.STATUS_RUNNING) to at.coerceAtLeast(0))
                    else if (d.own!!.isEmpty()) put(d.id, DownloadManager.STATUS_FAILED to 0)
                    else if (runCatching { files.query(android.net.Uri.parse(d.own), arrayOf("_id"), null, null, null)?.use { it.count > 0 } }.getOrNull() == true) put(d.id, DownloadManager.STATUS_SUCCESSFUL to 100) }
                if (ids.isNotEmpty()) dm.query(DownloadManager.Query().setFilterById(*ids))?.use { c -> while (c.moveToNext()) {
                val total = c.getLong(c.getColumnIndexOrThrow(DownloadManager.COLUMN_TOTAL_SIZE_BYTES)); val got = c.getLong(c.getColumnIndexOrThrow(DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR))
                put(c.getLong(c.getColumnIndexOrThrow(DownloadManager.COLUMN_ID)), c.getInt(c.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS)) to if (total > 0) (got * 100 / total).toInt() else 0) } } } }
            kotlinx.coroutines.delay(700)
        }
    }
    if (list.isEmpty()) Box(modifier.padding(pad)) { Empty("No downloads yet", "Files you save land in your phone's Downloads folder.") }
    else LazyColumn(modifier, contentPadding = pad) { items(list, { it.id }) { d ->
        val s = state?.get(d.id); val done = s?.first == DownloadManager.STATUS_SUCCESSFUL; val going = s != null && !done && s.first != DownloadManager.STATUS_FAILED
        val text = when (s?.first) { DownloadManager.STATUS_SUCCESSFUL -> "Tap to show in folder"; DownloadManager.STATUS_FAILED -> "Failed. Tap to try again"; DownloadManager.STATUS_RUNNING -> "${s.second}%"; DownloadManager.STATUS_PAUSED -> "Waiting for a connection"; DownloadManager.STATUS_PENDING -> "Starting"; else -> if (state == null || System.currentTimeMillis() - d.at < 1500) null else "File moved or deleted" }
        Column(Modifier.animateItem()) {
            Line(d.name, listOfNotNull(text, hostOf(d.url)).joinToString(" · "), inset = 70.dp, lead = { Preview(b, d, done, s == null && text != null) }, trail = {
                if (going) Tap(I.Rounded.Close, "Cancel ${d.name}") { if (d.own != null) b.stopFetching(d.id) else { dm.remove(d.id); b.dropDownloads { it.id == d.id } } }
                else if (done) TextButton({ runCatching { b.activity?.startActivity(Intent(Intent.ACTION_VIEW).apply { val own = d.own?.let(android.net.Uri::parse); setDataAndType(own ?: dm.getUriForDownloadedFile(d.id), if (own != null) files.getType(own) else dm.getMimeTypeForDownloadedFile(d.id)) }.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)) }.onFailure { b.say("No app on this phone opens that file") } }) { Text("Open") }
            }) {
                if (s?.first == DownloadManager.STATUS_FAILED) { val private = d in b.privateDownloads; if (d.own != null) b.stopFetching(d.id) else dm.remove(d.id); b.dropDownloads { it.id == d.id }; b.download(d.url, d.name, private = private) } else b.openFolder()
            }
            if (s?.first == DownloadManager.STATUS_RUNNING) LinearProgressIndicator({ s.second / 100f }, Modifier.fillMaxWidth().padding(start = 70.dp, end = 16.dp, bottom = 4.dp))
        }
    } }
}

/** Empties the list but not the folder. Downloads still on their way stay, or there would be no way left to stop them. */
@Composable
private fun ClearDownloads(b: Browser) {
    val dm = LocalContext.current.getSystemService(DownloadManager::class.java)
    TextButton({ b.launch {
        val live = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { buildSet { dm.query(DownloadManager.Query().setFilterByStatus(DownloadManager.STATUS_RUNNING or DownloadManager.STATUS_PENDING or DownloadManager.STATUS_PAUSED))?.use { c -> while (c.moveToNext()) add(c.getLong(c.getColumnIndexOrThrow(DownloadManager.COLUMN_ID))) } } }
        b.dropDownloads { it.id !in live && (b.fetching[it.id] ?: -1) < 0 }
    } }, enabled = b.downloads.isNotEmpty()) { Text("Clear") }
}

/** The small window the downloads button opens over the page. */
@Composable
fun DownloadsCard(b: Browser, close: () -> Unit) {
    val dark = LocalInk.current.dark; val screen = LocalConfiguration.current.screenHeightDp; var pulled by remember { mutableFloatStateOf(0f) }
    Box(Modifier.navigationBarsPadding().padding(6.dp).graphicsLayer { translationY = pulled }.panel().height((screen * 0.46f).dp.coerceAtLeast(260.dp)).glass(RoundedCornerShape(38.dp), if (dark) Color(0xDB2B2B2E) else Color(0xDBEFEFF4), 26.dp).pointerInput(Unit) { detectTapGestures { } }) {
        DownloadRows(b, Modifier.fillMaxSize().fade(top = 62.dp), PaddingValues(top = 62.dp, bottom = 14.dp))
        Row(Modifier.fillMaxWidth().draggable(rememberDraggableState { pulled = (pulled + it).coerceAtLeast(0f) }, Orientation.Vertical, onDragStopped = { v -> if (pulled > 160f || v > 900f) close() else animate(pulled, 0f) { x, _ -> pulled = x } }).padding(8.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
            Box(Modifier.width(88.dp)) { ClearDownloads(b) }
            Text("Downloads", Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium)
            Box(Modifier.width(88.dp), Alignment.CenterEnd) { Corner(I.Rounded.Close, "Close", tap = close) }
        }
    }
}

@Composable
fun DownloadsSheet(b: Browser, close: () -> Unit) {
    DisposableEffect(Unit) { onDispose { b.seenDownloads() } }
    Sheet("Downloads", close, tall = true, trail = { ClearDownloads(b) }) { DownloadRows(b) }
}

// ---- reader ----

class ReaderTheme(val name: String, val bg: Long, val ink: Long, val link: Long)
val readerThemes = listOf(
    ReaderTheme("Match phone", 0, 0, 0), ReaderTheme("Plain", 0xFFFFFFFF, 0xFF1A1A1C, 0xFF0A5FD6), ReaderTheme("Oat", 0xFFEFE9DA, 0xFF332F25, 0xFF7A4B12), ReaderTheme("Fern", 0xFFDDE8DB, 0xFF1C2B21, 0xFF1F5B42),
    ReaderTheme("Harbour", 0xFFD9E4EA, 0xFF1B2830, 0xFF1C5877), ReaderTheme("Clay", 0xFFF0DDD3, 0xFF3A251C, 0xFF99401F), ReaderTheme("Slate", 0xFF2A302D, 0xFFDDE4DE, 0xFF8AB4FF), ReaderTheme("Midnight", 0xFF000000, 0xFFBFC7C1, 0xFF8AB4FF),
)
fun readerTheme(i: Int, dark: Boolean) = if (i == 0) readerThemes[if (dark) 6 else 1] else readerThemes[i]
fun readerIsDark(i: Int, dark: Boolean) = readerTheme(i, dark) === readerThemes[6] || readerTheme(i, dark) === readerThemes[7]
private fun hex(c: Long) = "#%06X".format(c and 0xFFFFFF)

@Composable
fun ReaderView(b: Browser, a: JSONObject) {
    val t = readerTheme(b.prefs.readerTheme, isSystemInDarkTheme() || b.inPrivate)
    fun esc(s: String) = s.replace("&", "&amp;").replace("<", "&lt;")
    val html = remember(a, t, b.prefs.readerFont, b.prefs.readerSize) {
        val meta = listOf(a.optString("by"), "${max(1, a.optInt("words") / 230)} min").filter { it.isNotBlank() && !it.startsWith("http") }.joinToString(" · ")
        """<!doctype html><meta charset=utf-8><meta name=viewport content="width=device-width,initial-scale=1"><meta http-equiv="Content-Security-Policy" content="default-src 'none';img-src https:;style-src 'unsafe-inline'">
<style>html{background:${hex(t.bg)};color:${hex(t.ink)};font:${18 * b.prefs.readerSize / 100}px/1.62 ${b.prefs.readerFont}}body{margin:0 auto;max-width:38em;padding:32px 22px 140px;overflow-wrap:break-word}
h1{font-size:1.75em;line-height:1.15;margin:.3em 0;text-wrap:balance}h2,h3,h4{line-height:1.25;margin:1.6em 0 .4em}small{opacity:.7;font:.8em sans-serif}a{color:${hex(t.link)}}img{max-width:100%;height:auto;border-radius:8px}
figure{margin:1.4em 0}figcaption{font-size:.8em;opacity:.7}blockquote{margin:1.2em 0;padding-left:1em;font-style:italic;opacity:.85}pre{overflow:auto;font-size:.82em}table{display:block;overflow:auto;border-collapse:collapse}td,th{border:1px solid color-mix(in srgb,currentColor 25%,transparent);padding:.35em .6em}</style>
<small>${esc(a.optString("site"))}</small><h1>${esc(a.optString("title"))}</h1><small>${esc(meta)}</small>${a.optString("html")}"""
    }
    var life by remember { mutableIntStateOf(0) }; val p = remember { b.page }
    key(life) { AndroidView({ c ->
        WebView(c).apply {
            p?.reader = this
            // Article markup comes from the page, so it is shown with scripting off.
            settings.javaScriptEnabled = false; settings.allowFileAccess = false; settings.allowContentAccess = false; settings.blockNetworkLoads = b.inPrivate
            webViewClient = object : SafeClient({ life++ }) { override fun shouldOverrideUrlLoading(v: WebView, r: WebResourceRequest): Boolean { b.open(r.url.toString().takeIf { it.startsWith("http") } ?: return true, parent = b.currentId.takeIf { b.front == null }); return true } }
        }
    }, Modifier.fillMaxSize(), update = { v -> v.setBackgroundColor(t.bg.toInt()); if (v.tag != html) { v.tag = html; v.loadDataWithBaseURL(null, html, "text/html", "utf-8", null) } }, onRelease = { if (p?.reader === it) p.reader = null; it.destroy() }) }
}

/** The small menu that grows out of the Reader button. */
@Composable
fun ReaderPopup(b: Browser, hide: () -> Unit) {
    val ink = LocalInk.current; val fonts = listOf("serif" to "Serif", "sans-serif" to "Sans Serif", "monospace" to "Mono")
    val dark = isSystemInDarkTheme() || b.inPrivate; val muted = ink.ink.copy(alpha = 0.6f)
    CompositionLocalProvider(LocalContentColor provides ink.ink) {
        Column(Modifier.width(248.dp).glass(RoundedCornerShape(30.dp), if (ink.dark) Color(0xCC2B2B2E) else Color(0xB3FFFFFF), 24.dp).pointerInput(Unit) { detectTapGestures { } }.padding(vertical = 8.dp)) {
            var pick by remember { mutableStateOf(false) }
            Row(Modifier.fillMaxWidth().clickable { pick = true }.padding(horizontal = 20.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("Aa", Modifier.width(38.dp), style = MaterialTheme.typography.titleMedium)
                Column(Modifier.weight(1f)) { Text("Font", style = MaterialTheme.typography.bodyLarge); Text(fonts.firstOrNull { it.first == b.prefs.readerFont }?.second ?: "", style = MaterialTheme.typography.bodySmall, color = muted) }
                Icon(I.Rounded.ChevronRight, null, Modifier.size(20.dp))
                Options(pick, { pick = false }, fonts, b.prefs.readerFont) { f -> b.setPrefs { it.copy(readerFont = f) } }
            }
            Text("Theme", Modifier.padding(start = 20.dp, top = 6.dp, bottom = 4.dp), style = MaterialTheme.typography.bodySmall, color = muted)
            for (row in readerThemes.indices.chunked(4)) Row(Modifier.padding(horizontal = 12.dp)) { for (i in row) {
                val t = readerTheme(i, dark); val on = b.prefs.readerTheme == i
                Box(Modifier.weight(1f).clip(RoundedCornerShape(12.dp)).background(if (on) ink.ink.copy(alpha = 0.12f) else Color.Transparent).clickable(role = Role.RadioButton) { b.setPrefs { it.copy(readerTheme = i) } }.semantics { selected = on; contentDescription = readerThemes[i].name }.padding(vertical = 8.dp), Alignment.Center) {
                    if (i == 0) Canvas(Modifier.size(28.dp)) { drawArc(Color.White, 135f, 180f, true); drawArc(Color.Black, -45f, 180f, true); drawCircle(Color.Gray.copy(alpha = 0.5f), style = Stroke(1.dp.toPx())) }
                    else Box(Modifier.size(28.dp).clip(CircleShape).background(Color(t.bg)).border(1.dp, Color.Gray.copy(alpha = 0.45f), CircleShape), Alignment.Center) { Text("A", color = Color(t.ink), fontSize = 13.sp, fontWeight = FontWeight.SemiBold) }
                }
            } }
            Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                @Composable fun Size(size: Int, n: String, on: Boolean, by: Int) = Box(Modifier.weight(1f).height(44.dp).clip(CircleShape).clickable(on, onClickLabel = n) { b.setPrefs { it.copy(readerSize = it.readerSize + by) } }.semantics { contentDescription = n }, Alignment.Center) { Text("A", fontSize = size.sp, color = if (on) ink.ink else muted) }
                Size(13, "Smaller text", b.prefs.readerSize > 70, -10); Text("${b.prefs.readerSize}%", Modifier.weight(1f), textAlign = TextAlign.Center); Size(21, "Larger text", b.prefs.readerSize < 200, 10)
            }
            Box(Modifier.padding(horizontal = 20.dp).fillMaxWidth().height(0.75.dp).background(ink.ink.copy(alpha = 0.15f)))
            Row(Modifier.fillMaxWidth().clickable(onClick = hide).padding(horizontal = 20.dp, vertical = 13.dp), verticalAlignment = Alignment.CenterVertically) { Icon(I.AutoMirrored.Rounded.Article, null, Modifier.size(21.dp)); Text("Hide Reader", Modifier.padding(start = 17.dp), style = MaterialTheme.typography.bodyLarge) }
        }
    }
}

// ---- zap and inspect ----

/** Point at parts of the page: to hide them, or to look at how they are made. */
@Composable
fun Picker(b: Browser, p: Page, zap: Boolean, close: () -> Unit) {
    var sel by remember { mutableStateOf<JSONObject?>(null) }
    val before = remember { b.saved.rule(p.host).hidden }
    // What was hidden on earlier visits can be brought back here as well, latest first.
    val done = remember { mutableStateListOf<String>().apply { addAll(before) } }; val undone = remember { mutableStateListOf<String>() }
    fun ask(op: String, x: Float = 0f, y: Float = 0f) = b.launch { sel = runCatching { JSONObject(p.run(b.js("pick"), op, x, y)!!) }.getOrNull() }
    DisposableEffect(Unit) { onDispose { b.launch { p.run(b.js("pick"), "clear", 0, 0) } } }
    val host = p.host ?: return
    fun hide(x: String) { done += x; b.setRule(host) { it.copy(hidden = (it.hidden + x).distinct()) }; sel = null }
    val mark = if (zap) Color(0xFFFF453A) else Color(0xFF3D8BFF); val s = sel
    Box(Modifier.fillMaxSize()) {
        // Covers exactly the web view, so taps select instead of clicking the page. Drags still scroll it.
        Canvas(Modifier.fillMaxSize().statusBarsPadding().pointerInput(p) { detectTapGestures { ask("at", it.x / size.width, it.y / size.height) } }.pointerInput(p) { detectDragGestures { c, d -> c.consume(); sel = null; p.view.scrollBy(-d.x.toInt(), -d.y.toInt()) } }.semantics { contentDescription = "Page. Tap a part to select it." }) {
            sel?.optJSONArray("rect")?.let { r ->
                val o = Offset(r.optDouble(0).toFloat() * size.width, r.optDouble(1).toFloat() * size.height); val z = Size(r.optDouble(2).toFloat() * size.width, r.optDouble(3).toFloat() * size.height)
                // Everything else steps back, so what's picked stands out.
                if (zap) clipPath(Path().apply { addRect(Rect(o, z)) }, ClipOp.Difference) { drawRect(Color.Black.copy(alpha = 0.5f)) }
                drawRect(mark.copy(alpha = if (zap) 0.12f else 0.3f), o, z); drawRect(mark, o, z, style = Stroke(1.5.dp.toPx()))
            }
        }
        Row(Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 14.dp, vertical = 8.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
            GlassButton(I.Rounded.Close, if (zap) "Cancel" else "Close") { if (zap) b.setRule(host) { it.copy(hidden = before) }; close() }
            if (zap) Row(Modifier.height(46.dp).glass(CircleShape).padding(horizontal = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                val ink = LocalInk.current.ink
                Tap(I.AutoMirrored.Rounded.Undo, "Undo", enabled = done.isNotEmpty(), tint = ink) { val x = done.removeAt(done.lastIndex); undone += x; b.setRule(host) { it.copy(hidden = it.hidden - x) } }
                Text("${done.size}", color = ink, style = MaterialTheme.typography.labelLarge)
                Tap(I.AutoMirrored.Rounded.Redo, "Redo", enabled = undone.isNotEmpty(), tint = ink) { hide(undone.removeAt(undone.lastIndex)) }
            } else Column(Modifier.height(46.dp).glass(CircleShape).padding(horizontal = 22.dp), Arrangement.Center, Alignment.CenterHorizontally) { Text("Inspector", color = LocalInk.current.ink, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold); Text("Tap any element", color = LocalInk.current.ink.copy(alpha = 0.6f), style = MaterialTheme.typography.labelSmall, lineHeight = 13.sp) }
            GlassButton(I.Rounded.Check, "Done") { close() }
        }
        if (zap) Column(Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 8.dp), Arrangement.spacedBy(8.dp), Alignment.CenterHorizontally) {
            Row(Modifier.height(36.dp).glass(CircleShape).padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                val ink = LocalInk.current.ink
                Text(if (s == null) "Tap something to hide it" else s.optString("text").ifBlank { s.optString("name") }.take(22), color = ink, maxLines = 1, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                if (s != null) Text("${s.optDouble("w").toInt()} × ${s.optDouble("h").toInt()}", Modifier.padding(start = 8.dp), color = ink.copy(alpha = 0.6f), style = MaterialTheme.typography.labelMedium)
            }
            if (s != null) Row(Modifier, Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
                GlassButton(I.Rounded.ZoomInMap, "Select less") { ask("child") }
                Row(Modifier.height(46.dp).clip(CircleShape).background(Color(0xFFFF453A)).clickable(!s.optBoolean("root"), role = Role.Button) { undone.clear(); hide(s.optString("selector")) }.padding(horizontal = 26.dp), verticalAlignment = Alignment.CenterVertically) { Icon(I.Rounded.Bolt, null, Modifier.size(20.dp), tint = Color.White); Text("Hide", Modifier.padding(start = 5.dp), color = Color.White, fontWeight = FontWeight.SemiBold) }
                GlassButton(I.Rounded.ZoomOutMap, "Select more") { ask("parent") }
            }
        } else if (s != null) Column(Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(6.dp).panel().glass(RoundedCornerShape(38.dp), if (LocalInk.current.dark) Color(0xCC2B2B2E) else Color(0xCCEFEFF4), 26.dp).pointerInput(Unit) { detectTapGestures { } }.padding(16.dp)) {
            Text(s.optString("name"), fontFamily = FontFamily.Monospace, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.Bold)
            Text("${s.optDouble("w").toInt()} × ${s.optDouble("h").toInt()}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            InspectDetails(b, s)
            Row(Modifier.padding(top = 10.dp).align(Alignment.CenterHorizontally), Arrangement.spacedBy(10.dp)) {
                for ((n, op) in listOf("Parent" to "parent", "Child" to "child")) Box(Modifier.height(46.dp).width(120.dp).clip(CircleShape).background(LocalInk.current.ink).clickable(role = Role.Button) { ask(op) }, Alignment.Center) { Text(n, color = if (LocalInk.current.dark) Color.Black else Color.White, fontWeight = FontWeight.SemiBold) }
            }
        }
    }
}

private fun contrast(a: Int, b: Int): Double { val x = Color(a).luminance() + 0.05; val y = Color(b).luminance() + 0.05; return max(x, y) / min(x, y) }

@Composable
private fun InspectDetails(b: Browser, s: JSONObject) = Column(Modifier.heightIn(max = 260.dp).verticalScroll(rememberScrollState()).padding(horizontal = 8.dp)) {
    fun four(k: String) = s.optJSONArray(k)?.let { a -> (0 until a.length()).joinToString("  ") { a.optDouble(it).toString().removeSuffix(".0") } } ?: ""
    val ink = Browser.cssColor(s.optString("color")); val bg = Browser.cssColor(s.optString("bg")); val ratio = contrast(ink, bg)
    @Composable fun Fact(k: String, v: String, dot: Int? = null) { if (v.isNotBlank()) Row(Modifier.fillMaxWidth().clickable { b.copy(k, v); b.say("Copied $v") }.heightIn(min = 40.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(k, Modifier.width(104.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (dot != null) Box(Modifier.padding(end = 8.dp).size(16.dp).border(1.dp, MaterialTheme.colorScheme.outline, CircleShape).padding(1.dp).clip(CircleShape).background(Color(dot)))
        Text(v, fontFamily = FontFamily.Monospace, fontSize = 13.sp, maxLines = 2, overflow = TextOverflow.Ellipsis) } }
    Fact("Margin", four("margin")); Fact("Border", four("border")); Fact("Padding", four("padding"))
    Fact("Font", s.optString("font")); Fact("Text", "${s.optString("size")} / ${s.optString("line")}, weight ${s.optString("weight")}")
    Fact("Color", "#%06X".format(ink and 0xFFFFFF), ink); Fact("Background", "#%06X".format(bg and 0xFFFFFF), bg)
    Fact("Contrast", "%.2f:1 ".format(ratio) + if (ratio >= 7) "AAA" else if (ratio >= 4.5) "AA" else if (ratio >= 3) "AA for large text" else "fails AA")
    Fact("Layout", "${s.optString("display")}, ${s.optString("position")}"); Fact("Role", s.optString("role")); Fact("Label", s.optString("label")); Fact("Selector", s.optString("selector"))
}

@Composable
fun ConsoleSheet(b: Browser, p: Page, close: () -> Unit) {
    var cmd by remember { mutableStateOf("") }
    fun run() { val c = cmd; if (c.isBlank()) return; cmd = ""; p.log += LogLine("input", c, ""); p.view.evaluateJavascript(c) { r -> p.log += LogLine("result", r ?: "null", "") } }
    Sheet("Console", close, tall = true, trail = { TextButton({ p.log.clear() }) { Text("Clear") } }) {
        LazyColumn(Modifier.fillMaxWidth().weight(1f, false).heightIn(min = 160.dp), reverseLayout = true) { items(p.log.asReversed()) { l ->
            Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 5.dp)) { SelectionContainer { Text((if (l.level == "input") "› " else "") + l.text, fontFamily = FontFamily.Monospace, fontSize = 13.sp, color = if (l.level == "error") MaterialTheme.colorScheme.error else LocalContentColor.current) }; if (l.where.isNotBlank()) Text("${l.level} · ${l.where}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        } }
        OutlinedTextField(cmd, { cmd = it }, Modifier.fillMaxWidth().imePadding().padding(horizontal = 20.dp), placeholder = { Text("Run JavaScript") }, textStyle = LocalTextStyle.current.copy(fontFamily = FontFamily.Monospace), trailingIcon = { Tap(I.AutoMirrored.Rounded.ArrowForward, "Run") { run() } })
    }
}

@Composable
fun SourceSheet(p: Page, close: () -> Unit) {
    var lines by remember { mutableStateOf<List<String>?>(null) }; var q by remember { mutableStateOf("") }
    LaunchedEffect(Unit) { lines = p.run("function(){return document.documentElement.outerHTML}").orEmpty().replace("><", ">\n<").lines().flatMap { it.chunked(400) } }
    Sheet("Page source", close, tall = true) {
        OutlinedTextField(q, { q = it }, Modifier.fillMaxWidth().padding(horizontal = 20.dp), placeholder = { Text("Search the source") }, singleLine = true)
        val shown = remember(lines, q) { lines?.withIndex()?.filter { q.isBlank() || q.lowercase() in it.value.lowercase() }.orEmpty() }
        LazyColumn(Modifier.fillMaxWidth().weight(1f, false).padding(top = 8.dp)) { items(shown) { (i, l) -> Row(Modifier.padding(horizontal = 14.dp)) { Text("${i + 1}", Modifier.width(44.dp), fontFamily = FontFamily.Monospace, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant); SelectionContainer { Text(l, fontFamily = FontFamily.Monospace, fontSize = 12.sp) } } } }
    }
}
