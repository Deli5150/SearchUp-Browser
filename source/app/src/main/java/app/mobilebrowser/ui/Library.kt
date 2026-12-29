package app.mobilebrowser.ui

import androidx.activity.compose.*
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.shape.*
import androidx.compose.material.icons.Icons as I
import androidx.compose.material.icons.automirrored.outlined.*
import androidx.compose.material.icons.automirrored.rounded.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.gestures.*
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.layout.*
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import app.mobilebrowser.core.*
import app.mobilebrowser.web.*
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch

fun ago(t: Long): String { val m = (System.currentTimeMillis() - t) / 60000; return when { m < 1 -> "just now"; m < 60 -> "$m min ago"; m < 1440 -> "${m / 60} h ago"; else -> "${m / 1440} d ago" } }

/**
 * Swipes away to the left. Nothing is decided while the finger is down: only letting go most of the way out, at the edge of the
 * screen, or with a flick to the left gets rid of it. Anything else puts it back.
 */
@Composable
fun Dismiss(modifier: Modifier = Modifier, gone: () -> Unit, part: Float = 0.6f, content: @Composable () -> Unit) {
    // Deliberately not saved: something brought back by Undo has to start out in its place, not swiped away.
    val x = remember { Animatable(0f) }; var w by remember { mutableIntStateOf(1) }; var left by remember { mutableFloatStateOf(0f) }
    var line by remember { mutableFloatStateOf(Float.MAX_VALUE) }; var leaving by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope(); val haptic = androidx.compose.ui.platform.LocalHapticFeedback.current; val density = androidx.compose.ui.platform.LocalDensity.current
    val moving by remember { derivedStateOf { x.value != 0f } }; val far by remember { derivedStateOf { -x.value > line } }
    // It fades, with a tick, once letting go would close it.
    val see = animateFloatAsState(if (leaving) 0f else if (far) 0.5f else 1f, tween(140), label = "see")
    LaunchedEffect(Unit) { snapshotFlow { far }.drop(1).collect { if (!leaving && x.targetValue != 0f) haptic.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.SegmentTick) } }
    Box(modifier.zIndex(if (moving) 0.5f else 0f).onGloballyPositioned { w = it.size.width.coerceAtLeast(1); left = it.positionInRoot().x }
        .draggable(rememberDraggableState { d -> scope.launch { x.snapTo((x.value + d).coerceAtMost(0f)) } }, Orientation.Horizontal, enabled = !leaving,
            // A thumb that starts close to the edge has less way to go than the card is wide.
            onDragStarted = { at -> with(density) { line = minOf(w * part, left + at.x - 36.dp.toPx()).coerceAtLeast(40.dp.toPx()) } },
            // Launched like the steps of the finger, so it waits its turn behind them. One coming after it would stop it halfway.
            onDragStopped = { v -> scope.launch {
                val fast = with(density) { 700.dp.toPx() }
                if (-v > fast && -x.value > with(density) { 20.dp.toPx() } || far && v < fast / 3) { leaving = true; try { x.animateTo(-w * 1.15f, tween(150)) } finally { gone() } }
                else x.animateTo(0f, glide())
            } })
        .graphicsLayer { translationX = x.value; alpha = see.value }) { content() }
}

/** Open tabs over the sky. With none open this is the home screen. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun TabsScreen(b: Browser, layer: GraphicsLayer, searching: Boolean, leaving: Boolean, unlock: (String, () -> Unit) -> Unit) {
    // Without private tabs there is no private side: closing the last one leads back to the others.
    var aside by remember { mutableStateOf(b.inPrivate) }; val none = b.privateTabs.isEmpty(); val private = aside && !none
    LaunchedEffect(none) { if (none) aside = false }
    val first = remember { booleanArrayOf(true) }; val come = remember(private) { Animatable(if (first[0]) 1f else 0f) }
    LaunchedEffect(private) { first[0] = false; come.animateTo(1f, tween(240)) }
    var held by remember { mutableStateOf<Tab?>(null) }; var more by remember { mutableStateOf(false) }; var tour by remember { mutableStateOf(false) }
    BackHandler(!searching) { if (b.current != null && !b.lockedOut && !b.landed) { b.diving = b.currentId; b.ui = Ui.Page } else b.activity?.moveTaskToBack(true) }
    // Once a page takes over, keep showing what was there: a tab that has just opened must not pop up on the way out.
    val now = (if (private) b.privateTabs.toList() else b.tabs).laid(b.prefs.tabStyle); val kept = remember { arrayOf(now) }; if (!leaving) kept[0] = now
    val list = kept[0]
    val locked = private && list.any { it.id in b.locked }
    val search = { b.diving = null; b.ui = Ui.Search(private) }
    val hold = remember { Hold() }; val haptic = androidx.compose.ui.platform.LocalHapticFeedback.current
    BackHandler(hold.open) { hold.open = false }
    Look(private) {
        val c = MaterialTheme.colorScheme; val dark = LocalInk.current.dark
        @Composable fun Shot(t: Tab, m: Modifier) { val s = b.shots[t.id]; Box(m.background(c.surface)) { if (s != null) Image(s.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop, alignment = Alignment.TopCenter) else Box(Modifier.align(Alignment.Center)) { SiteIcon(hostOf(t.url), 36.dp) } } }
        @Composable fun Close(t: Tab, tint: Color = c.onSurfaceVariant) = Tap(I.Rounded.Close, "Close ${t.label}", Modifier.size(34.dp), tint = tint) { b.close(t.id) }
        fun shiftTab(t: Tab, by: Int): Boolean { val l = list.map { it.id }; val to = l.indexOf(t.id) + by; if (to !in l.indices) return false; b.arrange((l - t.id).toMutableList().apply { add(to, t.id) }); return true }
        fun Carry.over(l: List<Tab>, back: Boolean): List<Tab> {
            ids = l.map { it.id }; drop = { b.arrange(if (back) it.asReversed() else it) }; tap = { b.select(it) }; menu = { id -> held = l.firstOrNull { it.id == id } }
            return order?.let { o -> l.sortedBy { t -> o.indexOf(t.id).let { if (it < 0) Int.MAX_VALUE else it } } } ?: l
        }
        fun Modifier.ring(shape: Shape) = border(0.75.dp, c.outlineVariant, shape)
        CompositionLocalProvider(LocalBackdrop provides layer) { Box(Modifier.fillMaxSize()) {
            Box(Modifier.fillMaxSize().backdrop(layer)) {
                Sky(dark)
                val insets = WindowInsets.systemBars.asPaddingValues()
                val wide = roomy(); val page = LocalConfiguration.current.screenWidthDp.dp
                // Rows are kept from growing longer than they are easy to read.
                val edge = if (b.prefs.tabStyle == 1) 14.dp else maxOf(14.dp, (page - 720.dp) / 2)
                val pad = PaddingValues(start = edge, end = edge, top = insets.calculateTopPadding() + 66.dp, bottom = insets.calculateBottomPadding() + 84.dp + taller(b))
                Box(Modifier.fillMaxSize().graphicsLayer { alpha = come.value }) { when {
                    locked -> Column(Modifier.align(Alignment.Center), horizontalAlignment = Alignment.CenterHorizontally) { Empty("Locked", "${list.size} private ${if (list.size == 1) "tab" else "tabs"}"); Button({ unlock("Unlock private tabs") { b.locked = emptySet() } }) { Text("Unlock") } }
                    list.isEmpty() -> Toy(dark) { search() }
                    b.prefs.tabStyle == 3 -> key(private) { Deck(b, list, leaving) { held = it } }
                    b.prefs.tabStyle == 1 -> key(private) {
                        // In the order they were opened, reading like a page. It starts at the tab last looked at.
                        val state = rememberLazyGridState((list.indexOfFirst { it.id == b.currentId } - 2).coerceAtLeast(0))
                        val carry = rememberCarry(state); val laid = carry.over(list, false); val card = RoundedCornerShape(24.dp)
                        LazyVerticalGrid(GridCells.Adaptive(if (wide) 250.dp else 150.dp), state = state, modifier = Modifier.carries(carry, edge, pad.calculateTopPadding(), pad.calculateBottomPadding()) { p, r -> p.y < r.top + 42.dp.toPx() && p.x > r.right - 44.dp.toPx() }.fade(top = pad.calculateTopPadding()), contentPadding = pad, horizontalArrangement = Arrangement.spacedBy(14.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                            items(laid, { it.id }) { t -> Dismiss((if (carry.id == t.id) Modifier.animateItem(placementSpec = null) else Modifier.animateItem()).carried(carry, t.id, card, 0.06f), { b.close(t.id) }) {
                                // Each tab is a framed card: its title along the top, the page set in with an even edge around it.
                                Column(Modifier.clip(card).background(if (dark) Color(0xFF38383D) else Color(0xFFDADAE2)).ring(card).clickable(remember { androidx.compose.foundation.interaction.MutableInteractionSource() }, null) { b.select(t.id) }.semantics { onLongClick("Tab options") { held = t; true }; customActions = listOf(CustomAccessibilityAction("Move earlier") { shiftTab(t, -1) }, CustomAccessibilityAction("Move later") { shiftTab(t, 1) }) }) {
                                    Row(Modifier.fillMaxWidth().height(42.dp).padding(start = 13.dp, end = 5.dp), verticalAlignment = Alignment.CenterVertically) { SiteIcon(hostOf(t.url), 20.dp); Text(t.label, Modifier.weight(1f).padding(start = 9.dp).trail(), maxLines = 1, softWrap = false, overflow = TextOverflow.Clip, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold); Close(t, c.onSurface) }
                                    Shot(t, Modifier.padding(start = 5.dp, end = 5.dp, bottom = 5.dp).fillMaxWidth().aspectRatio(if (wide) 1.15f else 0.76f).clip(RoundedCornerShape(19.dp)))
                                }
                            } }
                        }
                    }
                    b.prefs.tabStyle == 2 -> key(private) {
                        val state = rememberLazyListState((list.asReversed().indexOfFirst { it.id == b.currentId } - 2).coerceAtLeast(0)); val carry = rememberCarry(state); val laid = carry.over(list.asReversed(), true); val shape = RoundedCornerShape(22.dp); val raised = if (dark) Color(0xFF38383D) else Color.White
                        LazyColumn(Modifier.carries(carry, 0.dp, pad.calculateTopPadding(), pad.calculateBottomPadding()) { p, r -> p.x > r.right - edge.toPx() - 48.dp.toPx() }.fade(top = pad.calculateTopPadding()), state = state, contentPadding = PaddingValues(start = edge - 14.dp, end = edge - 14.dp, top = pad.calculateTopPadding(), bottom = pad.calculateBottomPadding())) { items(laid, { it.id }) { t -> Dismiss((if (carry.id == t.id) Modifier.animateItem(placementSpec = null) else Modifier.animateItem()).padding(horizontal = 8.dp).carried(carry, t.id, shape, 0.03f, 0.2f), { b.close(t.id) }) {
                        Row(Modifier.fillMaxWidth().clip(shape).drawBehind { if (carry.id == t.id) drawRect(raised, alpha = carry.pop.value.coerceIn(0f, 1f)) }.clickable { b.select(t.id) }.semantics { onLongClick("Tab options") { held = t; true }; customActions = listOf(CustomAccessibilityAction("Move earlier") { shiftTab(t, 1) }, CustomAccessibilityAction("Move later") { shiftTab(t, -1) }) }.padding(horizontal = 12.dp, vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
                            Box { Shot(t, Modifier.padding(end = 5.dp, bottom = 5.dp).size(56.dp, 70.dp).clip(RoundedCornerShape(12.dp)).ring(RoundedCornerShape(12.dp))); Box(Modifier.align(Alignment.BottomEnd)) { SiteIcon(hostOf(t.url), 24.dp) } }
                            Column(Modifier.weight(1f).padding(horizontal = 14.dp)) { Text(t.label, maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleMedium); Text(hostOf(t.url) ?: "", style = MaterialTheme.typography.bodyMedium, color = c.onSurfaceVariant) }
                            Close(t)
                        }
                    } } } }
                    // The drawer: cards filed behind one another, each showing its title and a strip of the page.
                    else -> {
                        val state = rememberLazyListState((list.indexOfFirst { it.id == b.currentId } - 2).coerceAtLeast(0)); val shape = RoundedCornerShape(24.dp)
                        LazyColumn(state = state, contentPadding = pad, verticalArrangement = Arrangement.spacedBy((-24).dp)) {
                            itemsIndexed(list, { _, t -> t.id }) { i, t -> Dismiss(Modifier.animateItem().zIndex(i.toFloat()), { b.close(t.id) }) {
                                Column(Modifier.shadow(10.dp, shape).clip(shape).background(c.surface).ring(shape).combinedClickable(onLongClick = { held = t }) { b.select(t.id) }) {
                                    Row(Modifier.fillMaxWidth().height(44.dp).padding(start = 16.dp, end = 6.dp), verticalAlignment = Alignment.CenterVertically) { SiteIcon(hostOf(t.url), 20.dp); Text(t.label, Modifier.weight(1f).padding(start = 10.dp), maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold); Close(t) }
                                    Shot(t, Modifier.fillMaxWidth().height(if (i == list.lastIndex) 340.dp else 130.dp))
                                }
                            } }
                        }
                    }
                } }
            }
            val shown = !searching
            fun closeAll() { val one = list.size == 1
                b.ask = Ask(if (one) "Close your ${if (private) "private " else ""}tab?" else "Close all ${list.size} ${if (private) "private " else ""}tabs?", if (private) "${if (one) "It" else "They"} can't be brought back." else "You can still find ${if (one) "it" else "them"} in the archive afterwards.", if (one) "Close" else "Close All") { b.closeAll(private) } }
            Row(Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 16.dp, vertical = 8.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                if (shown && list.isNotEmpty()) GlassButton(I.Outlined.DeleteSweep, "Close all tabs") { closeAll() } else Spacer(Modifier.width(46.dp))
                if (shown && !none) Choice(listOf(false to "Tabs", true to "Private"), private) { aside = it } else Spacer(Modifier)
                if (shown && list.isNotEmpty()) Box { GlassButton(I.Rounded.MoreHoriz, "Tab options") { more = true }
                    Options(more, { more = false }, tabStyles + (9 to "Close All Tabs"), b.prefs.tabStyle, { if (it == 9) Icon(I.Outlined.DeleteSweep, null, Modifier.size(24.dp)) else TabStyleGlyph(it) }) { v -> if (v == 9) closeAll() else b.setPrefs { it.copy(tabStyle = v) } } } else Spacer(Modifier.width(46.dp))
            }
            AnimatedVisibility(shown, Modifier.align(Alignment.BottomCenter), enter = fadeIn(tween(220)) + slideInVertically { it / 4 }, exit = fadeOut(tween(100))) {
                Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(start = 18.dp, end = 18.dp, bottom = 6.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    UpdateBar(b, !hold.open, Modifier.padding(bottom = if (list.isEmpty()) 16.dp else 26.dp))
                    if (list.isEmpty()) {
                        if (!b.saved.welcomed) Row(Modifier.padding(bottom = 14.dp).height(36.dp).glass(CircleShape).clickable { tour = true }.padding(start = 13.dp, end = 5.dp), verticalAlignment = Alignment.CenterVertically) {
                            Icon(I.Outlined.CardGiftcard, null, Modifier.size(16.dp), tint = c.onSurfaceVariant); Text("Take the tour", Modifier.padding(start = 8.dp, end = 4.dp), style = MaterialTheme.typography.labelLarge)
                            Tap(I.Rounded.Cancel, "Dismiss", Modifier.size(30.dp), tint = c.onSurfaceVariant) { b.update { it.copy(welcomed = true) } }
                        }
                        Text("Tap to search", style = MaterialTheme.typography.bodyMedium, color = c.onBackground.copy(alpha = 0.5f))
                        Icon(I.Rounded.ArrowDownward, null, Modifier.padding(top = 6.dp, bottom = 16.dp).size(15.dp), tint = c.onBackground.copy(alpha = 0.35f))
                    }
                    // What is beside the search button stands where a page has its own buttons.
                    if (compact(b)) Box(Modifier.slides(hold)) { CompactBar(b, null, private, hold, { 1f }, search) {
                        GlassButton(I.Outlined.Inventory2, "Archive") { b.shelf = Shelf.Archive }
                        GlassButton(when (b.loading) { null -> I.Outlined.FileDownload; Browser.DONE -> I.Rounded.DownloadDone; Browser.FAILED -> I.Rounded.PriorityHigh; else -> I.Rounded.ArrowDownward }, "Downloads") { b.shelf = Shelf.Downloads }
                        GlassButton(I.Outlined.BookmarkBorder, "Bookmarks") { b.shelf = Shelf.Bookmarks }
                        GlassButton(I.Outlined.Settings, "Settings") { b.shelf = Shelf.Settings }
                    } } else Row(Modifier.panel(560.dp), verticalAlignment = Alignment.CenterVertically) {
                        Row(Modifier.weight(1f), Arrangement.spacedBy(8.dp)) {
                            GlassButton(I.Outlined.Inventory2, "Archive") { b.shelf = Shelf.Archive }
                            if (b.loading != null) GlassButton(when (b.loading) { Browser.DONE -> I.Rounded.DownloadDone; Browser.FAILED -> I.Rounded.PriorityHigh; else -> I.Rounded.ArrowDownward }, "Downloads") { b.shelf = Shelf.Downloads }
                        }
                        Box(Modifier.slides(hold)) { GlassButton(I.Rounded.Search, "Search or enter address", Modifier.graphicsLayer { alpha = if (hold.open) 0f else 1f }, 104.dp, onHold = { haptic.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.LongPress); hold.open = true }, onClick = search) }
                        Row(Modifier.weight(1f).padding(start = 8.dp), Arrangement.SpaceBetween) { GlassButton(I.Outlined.BookmarkBorder, "Bookmarks") { b.shelf = Shelf.Bookmarks }; GlassButton(I.Outlined.Settings, "Settings") { b.shelf = Shelf.Settings } }
                    }
                }
            }
            HoldMenu(hold, b, null, private)
        } }
        if (tour) TourSheet { tour = false; b.update { it.copy(welcomed = true) } }
        held?.let { t -> Sheet(t.label, { held = null }) { Group {
            Line("Duplicate", lead = { Glyph(I.Outlined.ContentCopy) }) { held = null; b.open(t.url, t.private, parent = t.id) }
            Line("Share", lead = { Glyph(I.Outlined.IosShare) }) { held = null; share(b, t.url, t.title) }
            if (!t.private) Line("Pin to Search", lead = { Glyph(I.Outlined.PushPin) }) { held = null; b.update { it.copy(pins = it.pins + Pin(t.url, t.title)) }; b.say("Pinned") }
            Line("Close Other Tabs", lead = { Glyph(I.Outlined.ClearAll) }) { held = null; list.filter { it.id != t.id }.forEach { b.close(it.id, true) }; b.say("The others are in the archive") }
        } } }
    }
}

val archiveTimes = listOf(12 to "12 Hours", 24 to "24 Hours", 72 to "3 Days", 168 to "7 Days", 720 to "30 Days", 0 to "Never")

private class Entry(val key: String, val url: String, val title: String, val at: Long, val drop: (Saved) -> Saved)

/** Entries under a heading for each day or month, newest first. */
private fun dated(l: List<Entry>): List<Pair<String, List<Entry>>> {
    val zone = java.time.ZoneId.systemDefault(); val today = java.time.LocalDate.now()
    return l.groupBy { val d = java.time.Instant.ofEpochMilli(it.at).atZone(zone).toLocalDate(); val ago = java.time.temporal.ChronoUnit.DAYS.between(d, today)
        when { ago <= 0 -> "Today"; ago == 1L -> "Yesterday"; ago < 7 -> "Last 7 Days"; d.year == today.year -> d.format(java.time.format.DateTimeFormatter.ofPattern("LLLL")); else -> d.format(java.time.format.DateTimeFormatter.ofPattern("LLLL yyyy")) } }.toList()
}

private fun LazyListScope.entries(b: Browser, rows: List<Entry>, keep: Boolean, close: () -> Unit) {
    for ((day, l) in dated(rows)) {
        item("d$day") { Heading(day) }
        itemsIndexed(l, { _, r -> r.key }) { i, r ->
            val big = 24.dp; val shape = RoundedCornerShape(if (i == 0) big else 0.dp, if (i == 0) big else 0.dp, if (i == l.lastIndex) big else 0.dp, if (i == l.lastIndex) big else 0.dp)
            val line = MaterialTheme.colorScheme.outlineVariant
            @Composable fun Wrap(content: @Composable (Modifier) -> Unit) {
                if (keep) Box(Modifier.animateItem().padding(horizontal = 16.dp)) { SwipeRow(b.pinned(r.url), { b.pin(r.url, r.title) }, { b.removeVisits { it.url == r.url } }, content) }
                else Dismiss(Modifier.animateItem().padding(horizontal = 16.dp), { b.update(r.drop) }, 0.4f) { content(Modifier) }
            }
            Wrap { m -> Box(Modifier.clip(shape).background(MaterialTheme.colorScheme.surface).drawWithContent { drawContent(); if (i > 0) drawRect(line, androidx.compose.ui.geometry.Offset(52.dp.toPx(), 0f), size.copy(width = size.width - 68.dp.toPx(), height = 1f)) }) {
                Line(r.title.ifBlank { r.url }, hostOf(r.url), m, lead = { SiteIcon(hostOf(r.url), 22.dp) }) { close(); if (!keep) b.update(r.drop); b.open(r.url, b.prefs.alwaysPrivate) }
            } }
        }
    }
}

@Composable
private fun Locked(what: String, unlock: () -> Unit) = Column(Modifier.fillMaxWidth().padding(top = 110.dp), horizontalAlignment = Alignment.CenterHorizontally) { Empty("Locked", "$what is behind your screen lock."); Button(unlock) { Text("Unlock") } }

private fun hit(q: String, e: Entry) = q.isBlank() || q.trim().lowercase() in e.title.lowercase() || q.trim().lowercase() in e.url.lowercase()

@Composable
fun ArchiveSheet(b: Browser, unlock: (String, () -> Unit) -> Unit, close: () -> Unit) {
    var auto by remember { mutableStateOf(true) }; var q by remember { mutableStateOf("") }
    var open by remember { mutableStateOf(!b.prefs.lockHistory) }; var times by remember { mutableStateOf(false) }
    val rows = remember(auto, q, b.saved.closed) { b.saved.closed.filter { it.auto == auto }.map { v -> Entry(v.id, v.url, v.title, v.at) { s -> s.copy(closed = s.closed - v) } }.filter { hit(q, it) } }
    BigSheet(close, half = true, top = {
        Choice(listOf(true to "Auto-Archived", false to "Manually Closed"), auto, Modifier.align(Alignment.Center)) { auto = it }
        val away = LocalClose.current; Box(Modifier.align(Alignment.CenterEnd)) { Corner(I.Rounded.Close, "Close", tap = away) }
    }, foot = {
        SearchPill(q, if (auto) "Search Archived Tabs" else "Search Closed Tabs", Modifier.weight(1f)) { q = it }
        if (open) Corner(I.Outlined.Delete, "Clear this list", MaterialTheme.colorScheme.error) { b.ask = Ask("Clear this list?", "This can't be undone.", "Clear") { b.update { s -> s.copy(closed = s.closed.filter { it.auto != auto }) } } }
    }) {
        val away = LocalClose.current
        if (!open) Locked("Your archive") { unlock("Unlock the archive") { open = true } }
        else LazyColumn(Modifier.fillMaxSize(), contentPadding = bigPad) {
            if (auto) item("after") { Group { Line("Archive Tabs After", value = archiveTimes.firstOrNull { it.first == b.prefs.archiveHours }?.second, trail = { UpDown(); Options(times, { times = false }, archiveTimes, b.prefs.archiveHours) { v -> b.setPrefs { it.copy(archiveHours = v) } } }) { times = true } } }
            if (rows.isEmpty()) item("none") { Empty(if (q.isBlank()) "Nothing here" else "No matches", if (q.isNotBlank()) "" else if (auto) "Tabs you haven't looked at for a while move here on their own." else "Tabs you close are kept here.") }
            entries(b, rows, false, away)
        }
    }
}

@Composable
fun HistorySheet(b: Browser, unlock: (String, () -> Unit) -> Unit, close: () -> Unit) {
    var q by remember { mutableStateOf("") }; var open by remember { mutableStateOf(!b.prefs.lockHistory) }
    val rows = remember(q, b.saved.history) { b.saved.history.map { v -> Entry(v.url, v.url, v.title, v.at) { s -> s.copy(history = s.history.filter { it.url != v.url }) } }.filter { hit(q, it) } }
    BigSheet(close, top = {
        val away = LocalClose.current
        Text("History", Modifier.align(Alignment.Center).semantics { heading() }, style = MaterialTheme.typography.titleMedium); Box(Modifier.align(Alignment.CenterStart)) { Corner(I.Rounded.ChevronLeft, "Back", tap = away) }
    }, foot = {
        SearchPill(q, "Search History", Modifier.weight(1f)) { q = it }
        if (open) Corner(I.Outlined.Delete, "Clear history", MaterialTheme.colorScheme.error) { b.ask = Ask("Clear all history?", "This can't be undone.", "Clear") { b.update { it.copy(history = emptyList()) } } }
    }) {
        val away = LocalClose.current
        if (!open) Locked("Your history") { unlock("Unlock history") { open = true } }
        else LazyColumn(Modifier.fillMaxSize(), contentPadding = bigPad) { if (rows.isEmpty()) item("none") { Empty(if (q.isBlank()) "No history yet" else "No matches", "") }; entries(b, rows, true, away) }
    }
}
