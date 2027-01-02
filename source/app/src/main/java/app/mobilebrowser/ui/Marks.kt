package app.mobilebrowser.ui

import android.net.Uri
import androidx.activity.compose.*
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.pager.*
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
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.nestedscroll.*
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.*
import androidx.compose.ui.platform.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.*
import androidx.compose.ui.text.style.*
import androidx.compose.ui.unit.*
import app.mobilebrowser.core.*
import app.mobilebrowser.web.*
import kotlinx.coroutines.*
import kotlin.math.roundToInt
import kotlinx.coroutines.flow.drop

/** How much of the screen the bookmarks take. The rest keeps showing the edge of what was there, as the way back. */
@Composable
fun marksPart() = minOf(5f / 6f, 400f / LocalConfiguration.current.screenWidthDp)

/** What a space is called by when there is only room for one sign: an icon, an emoji, or its first letter. */
@Composable
fun SpaceMark(icon: String, name: String, color: Long, size: Dp = 18.dp, plain: Color = LocalContentColor.current) {
    val v = spaceIcons[icon]; val tint = if (color == 0L) plain else Color(color)
    if (v != null) Icon(v, null, Modifier.size(size), tint = tint)
    else Text(icon.ifEmpty { name.trim().take(1).uppercase().ifEmpty { "N" } }, Modifier.clearAndSetSemantics { }, color = tint, fontSize = (size.value * 0.9f).sp, lineHeight = size.value.sp, fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false)
}

/** Every space as a round button; the one that is open also says its name. */
@Composable
private fun SpaceChips(spaces: List<Space>, now: String?, modifier: Modifier = Modifier, held: ((Space) -> Unit)? = null, add: (() -> Unit)? = null, pick: (Space) -> Unit) {
    val c = MaterialTheme.colorScheme; val haptic = LocalHapticFeedback.current; val row = rememberScrollState()
    @Composable fun Chip(label: String, on: Boolean, hold: (() -> Unit)?, tap: () -> Unit, body: @Composable RowScope.() -> Unit) = Row(
        Modifier.height(42.dp).widthIn(min = 42.dp).clip(CircleShape).background(if (on) c.surfaceVariant else c.surface).border(0.75.dp, c.outlineVariant, CircleShape)
            .combinedClickable(role = Role.Tab, onLongClick = hold?.let { { haptic.performHapticFeedback(HapticFeedbackType.LongPress); it() } }, onClick = tap).padding(horizontal = 12.dp).semantics { contentDescription = label; selected = on },
        Arrangement.Center, Alignment.CenterVertically, body)
    Row(modifier.horizontalScroll(row), Arrangement.spacedBy(8.dp)) {
        for (s in spaces) key(s.id) {
            val on = s.id == now
            Chip(s.name, on, held?.let { { it(s) } }, { pick(s) }) {
                SpaceMark(s.icon, s.name, s.color)
                androidx.compose.animation.AnimatedVisibility(on, enter = expandHorizontally(glide()) + fadeIn(tween(200, 60)), exit = shrinkHorizontally(glide()) + fadeOut(tween(110))) { Text(s.name, Modifier.padding(start = 8.dp, end = 2.dp).widthIn(max = 180.dp).clearAndSetSemantics { }, style = MaterialTheme.typography.titleMedium, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis) }
            }
        }
        if (add != null) Chip("New space", false, null, add) { Icon(I.Rounded.Add, null, Modifier.size(18.dp), tint = c.onSurfaceVariant) }
    }
}

/** A sheet that asks for something: a cross to forget it, a tick to keep it. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TickSheet(title: String, close: () -> Unit, full: Boolean = false, ready: Boolean = true, done: () -> Boolean, body: @Composable ColumnScope.() -> Unit) {
    val state = rememberModalBottomSheetState(!full); val scope = rememberCoroutineScope(); val c = MaterialTheme.colorScheme
    val slide = { scope.launch { state.hide() }.invokeOnCompletion { close() }; Unit }
    ModalBottomSheet(close, sheetState = state, containerColor = c.background, dragHandle = null, shape = RoundedCornerShape(topStart = 34.dp, topEnd = 34.dp)) {
        SameBars()
        CompositionLocalProvider(LocalClose provides slide) {
            Box(Modifier.align(Alignment.CenterHorizontally).padding(top = 7.dp).size(44.dp, 4.dp).clip(CircleShape).background(c.onSurfaceVariant.copy(alpha = 0.4f)))
            Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 5.dp, bottom = 12.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                Corner(I.Rounded.Close, "Cancel", tap = slide)
                Text(title, Modifier.weight(1f).padding(horizontal = 12.dp).semantics { heading() }, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
                Box(Modifier.size(44.dp).clip(CircleShape).background(c.onBackground.copy(alpha = if (ready) 1f else 0.25f)).clickable(ready, role = Role.Button) { if (done()) slide() }, Alignment.Center) { Icon(I.Rounded.Check, "Done", Modifier.size(24.dp), tint = c.background) }
            }
            body()
        }
    }
}

@Composable
fun Modifier.field() = padding(horizontal = 16.dp).fillMaxWidth().clip(RoundedCornerShape(28.dp)).background(MaterialTheme.colorScheme.surfaceVariant)

@Composable
fun Written(value: String, hint: String, modifier: Modifier = Modifier, style: androidx.compose.ui.text.TextStyle = MaterialTheme.typography.titleMedium, lines: Int = 1, keys: KeyboardOptions = KeyboardOptions.Default, done: () -> Unit = {}, change: (String) -> Unit) = Box(modifier, Alignment.CenterStart) {
    val c = MaterialTheme.colorScheme; if (value.isEmpty()) Text(hint, style = style, color = c.onSurfaceVariant)
    BasicTextField(value, change, Modifier.fillMaxWidth().semantics { contentDescription = hint }, textStyle = style.copy(color = c.onBackground), singleLine = lines == 1, maxLines = lines, cursorBrush = SolidColor(c.primary), keyboardOptions = keys.copy(imeAction = ImeAction.Done), keyboardActions = KeyboardActions { done() })
}

/** Makes a space, or changes one. */
@Composable
private fun SpaceSheet(b: Browser, s: Space, unlock: (String, () -> Unit) -> Unit, close: () -> Unit, made: (Space) -> Unit) {
    val fresh = b.saved.spaces.none { it.id == s.id }; val c = MaterialTheme.colorScheme
    var name by remember { mutableStateOf(s.name) }; var icon by remember { mutableStateOf(s.icon) }; var color by remember { mutableLongStateOf(s.color) }; var lock by remember { mutableStateOf(s.locked) }; var icons by remember { mutableStateOf(false) }
    val focus = remember { FocusRequester() }
    fun keep(): Boolean { val n = s.copy(name = name.trim().ifEmpty { "New Space" }, icon = icon, color = color, locked = lock); b.update { x -> x.copy(spaces = if (x.spaces.any { it.id == n.id }) x.spaces.map { if (it.id == n.id) n.copy(items = it.items) else it } else x.spaces + n) }; made(n); return true }
    TickSheet(if (fresh) "New Space" else "Edit Space", close, done = ::keep) {
        val slide = LocalClose.current
        if (fresh) LaunchedEffect(Unit) { delay(120); runCatching { focus.requestFocus() } }
        Row(Modifier.field().height(58.dp).padding(horizontal = 7.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(44.dp).clip(CircleShape).background(c.background.copy(alpha = 0.6f)).clickable(onClickLabel = "Choose an icon", role = Role.Button) { icons = true }.semantics { contentDescription = "Icon" }, Alignment.Center) { SpaceMark(icon, name, color, 21.dp) }
            Written(name, "New Space", Modifier.weight(1f).padding(horizontal = 12.dp).focusRequester(focus), keys = KeyboardOptions(capitalization = KeyboardCapitalization.Words), done = { keep(); slide() }) { name = it.take(40) }
        }
        Row(Modifier.padding(vertical = 14.dp).horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp), Arrangement.spacedBy(12.dp)) { for ((x, n) in markColors) {
            val on = x == color
            Box(Modifier.size(34.dp).clip(CircleShape).then(if (on) Modifier.border(2.dp, c.onSurfaceVariant, CircleShape) else Modifier).padding(if (on) 4.dp else 1.dp).clip(CircleShape).background(if (x == 0L) c.surfaceVariant else Color(x)).clickable(role = Role.RadioButton) { color = x }.semantics { contentDescription = n; selected = on })
        } }
        if (!fresh) {
            Group { Toggle("Lock This Space", "Needs your fingerprint, face or PIN, and opens in private tabs", lock, icon = I.Outlined.Lock) { v -> if (!v && s.locked) unlock("Turn off the lock") { lock = false } else lock = v } }
            if (b.saved.spaces.size > 1) Group { Line("Delete Space", lead = { Icon(I.Outlined.Delete, null, Modifier.size(21.dp), tint = c.error) }, color = c.error) { b.ask = Ask("Delete ${s.name}?", if (s.items.isEmpty()) "It's empty." else "Its ${s.items.flat().size} bookmarks go with it.", "Delete") { b.update { x -> x.copy(spaces = x.spaces.filter { it.id != s.id }) } }; slide() } }
        }
        Spacer(Modifier.height(14.dp))
    }
    if (icons) IconSheet(icon, name, close = { icons = false }) { icon = it }
}

/**
 * Every icon a space or a pin can have. The first is what it has when none is picked, "": the first letter of its name, or for a
 * pin the logo of its site ([site]), which gets a row to itself. Then any emoji, and letters of your own.
 */
@Composable
fun IconSheet(now: String, name: String, site: String? = null, close: () -> Unit, pick: (String) -> Unit) {
    val c = MaterialTheme.colorScheme; var at by remember { mutableStateOf(now) }; var typing by remember { mutableStateOf<Boolean?>(null) }; var own by remember { mutableStateOf("") }
    val free = at.isNotEmpty() && at !in spaceIcons; val emoji = free && !at[0].isLetterOrDigit()
    TickSheet("Icon", close, full = true, done = { pick(at); true }) {
        if (typing != null) {
            val focus = remember { FocusRequester() }; LaunchedEffect(typing) { runCatching { focus.requestFocus() } }
            Row(Modifier.field().height(56.dp).padding(start = 20.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Written(own, if (typing == true) "Type an emoji" else "One to three letters", Modifier.weight(1f).focusRequester(focus), done = { typing = null }) { s ->
                    // An emoji can be several characters long, so it is told by where a letter as people see it ends.
                    own = if (typing == true) s.graphemes().lastOrNull { !it[0].isLetterOrDigit() && it.isNotBlank() }.orEmpty() else s.filter { it.isLetterOrDigit() }.take(3).uppercase(); at = own
                }
                TextButton({ typing = null }) { Text("OK") }
            }
        }
        LazyVerticalGrid(GridCells.Fixed(5), Modifier.fillMaxWidth().weight(1f, false), contentPadding = PaddingValues(16.dp, 10.dp, 16.dp, 40.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            @Composable fun Cell(label: String, on: Boolean, tap: () -> Unit, body: @Composable BoxScope.() -> Unit) = Box(Modifier.height(54.dp).clip(RoundedCornerShape(15.dp)).background(c.surfaceVariant).then(if (on) Modifier.border(2.dp, c.onSurfaceVariant, RoundedCornerShape(15.dp)) else Modifier).clickable(role = Role.RadioButton, onClick = tap).semantics { contentDescription = label; selected = on }, Alignment.Center, content = body)
            if (site != null) item(span = { GridItemSpan(maxLineSpan) }) {
                val on = at.isEmpty(); val shape = RoundedCornerShape(18.dp)
                Row(Modifier.fillMaxWidth().height(64.dp).clip(shape).background(c.surfaceVariant).then(if (on) Modifier.border(2.dp, c.onSurfaceVariant, shape) else Modifier).clickable(role = Role.RadioButton) { typing = null; at = "" }.semantics(true) { selected = on }.padding(horizontal = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                    SiteIcon(site, 38.dp)
                    Column(Modifier.weight(1f).padding(horizontal = 12.dp)) { Text("Website Icon", style = MaterialTheme.typography.titleMedium); Text(site, style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                    if (on) Icon(I.Rounded.Check, null, Modifier.size(22.dp))
                }
            } else item { Cell("First letter of the name", at.isEmpty(), { typing = null; at = "" }) { SpaceMark("", name, 0, 20.dp, c.onSurfaceVariant) } }
            item { Cell("Emoji", emoji, { own = ""; typing = true }) { Text(if (emoji) at else "\uD83D\uDE00", fontSize = 19.sp) } }
            item { Cell("Your own letters", free && !emoji, { own = ""; typing = false }) { Text(if (free && !emoji) at else "Aa", fontSize = 17.sp, fontWeight = FontWeight.SemiBold, color = c.onSurfaceVariant) } }
            items(spaceIcons.entries.toList(), { it.key }) { (k, v) -> Cell(k, k == at, { typing = null; at = k }) { Icon(v, null, Modifier.size(22.dp), tint = if (k == at) c.onBackground else c.onSurfaceVariant) } }
        }
    }
}

private fun String.graphemes(): List<String> { val i = android.icu.text.BreakIterator.getCharacterInstance(); i.setText(this); val out = ArrayList<String>(); var a = i.first(); var z = i.next(); while (z != android.icu.text.BreakIterator.DONE) { out += substring(a, z); a = z; z = i.next() }; return out }

private fun nameOf(s: Space, folder: String?): String { fun f(l: List<Node>): String? = l.firstNotNullOfOrNull { if (it.id == folder) it.title else f(it.children) }
    return (if (folder != null) f(s.items) else null) ?: s.name }

/** Where a bookmark goes: which space, and which folder in it or the bottom of its list. */
@Composable
private fun Whereto(b: Browser, space: String?, folder: String?, without: Set<String>, pick: (String, String?) -> Unit) {
    var make by remember { mutableStateOf<Space?>(null) }; var fold by remember { mutableStateOf(false) }; val c = MaterialTheme.colorScheme; val s = b.saved.spaces.firstOrNull { it.id == space }
    fun folders(l: List<Node>, d: Int = 0): List<Pair<Node, Int>> = l.filter { it.url == null && it.id !in without }.flatMap { listOf(it to d) + folders(it.children, d + 1) }
    SpaceChips(b.saved.spaces, space, Modifier.padding(horizontal = 16.dp, vertical = 12.dp), add = { make = Space("", "", 0) }) { pick(it.id, null) }
    Column(Modifier.field()) {
        @Composable fun Spot(name: String, on: Boolean, d: Int, mark: @Composable () -> Unit, tap: () -> Unit) = Row(Modifier.fillMaxWidth().heightIn(min = 50.dp).clickable(role = Role.RadioButton, onClick = tap).semantics { selected = on }.padding(start = (18 + d * 20).dp, end = 18.dp), verticalAlignment = Alignment.CenterVertically) { Box(Modifier.width(22.dp), Alignment.Center) { mark() }; Text(name, Modifier.weight(1f).padding(start = 12.dp), style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis); if (on) Icon(I.Rounded.Check, null, Modifier.size(20.dp)) }
        // What a locked space holds isn't shown here either.
        if (s != null && !s.locked) for ((f, d) in folders(s.items)) Spot(f.title, folder == f.id, d, { Icon(I.Outlined.Folder, null, Modifier.size(19.dp), tint = c.onSurfaceVariant) }) { pick(s.id, f.id) }
        Spot("Bottom of the List", folder == null, 0, { if (s != null) SpaceMark(s.icon, s.name, s.color, 16.dp, c.onSurfaceVariant) }) { if (s != null) pick(s.id, null) }
        if (s != null && !s.locked) Spot("New Folder", false, 0, { Icon(I.Outlined.CreateNewFolder, null, Modifier.size(19.dp), tint = c.primary) }) { fold = true }
    }
    if (fold && s != null) FolderSheet({ fold = false }) { n -> val f = Node(n); b.update { it.copy(spaces = it.spaces.placed(listOf(f), s.id, null)) }; pick(s.id, f.id) }
    make?.let { m -> SpaceSheet(b, m, { _, _ -> }, { make = null }) { pick(it.id, null) } }
}

/** Saves a page, writes down an address, or changes a bookmark that is there already ([old]). */
@Composable
fun MarkSheet(b: Browser, url: String, name: String, start: String? = null, old: Node? = null, into: String? = null, close: () -> Unit) {
    var title by remember { mutableStateOf(name) }; var link by remember { mutableStateOf(url) }; val c = MaterialTheme.colorScheme
    val home = remember { b.saved.spaces.firstOrNull { it.id == start } ?: b.saved.spaces.firstOrNull { !it.locked } ?: b.saved.spaces.firstOrNull() }
    val from = remember { if (old != null && home != null) parentOf(home.items, old.id) else into }
    var space by remember { mutableStateOf(home?.id) }; var folder by remember { mutableStateOf(from) }; val page = old == null || old.url != null
    TickSheet(if (page) "Bookmark" else "Folder", close, ready = if (page) link.isNotBlank() else title.isNotBlank(), done = {
        val u = if (page) asAddress(link) else null; val to = b.saved.spaces.firstOrNull { it.id == space }
        if (page && u == null || to == null) { b.say("That isn't an address"); false } else {
            val n = (old ?: Node("")).copy(title = title.trim().ifEmpty { hostOf(u) ?: link }, url = u)
            // One that stays in its folder also keeps its place there.
            if (old != null && to.id == home?.id && folder == from) b.update { s -> s.copy(spaces = s.spaces.map { x -> if (x.id == to.id) x.copy(items = x.items.replaced(n.id) { it.copy(title = n.title, url = n.url) }) else x }) }
            else b.update { it.copy(spaces = it.spaces.placed(listOf(n), to.id, folder)) }
            b.notice = Notice(if (old != null) "Saved" else "Added to ${nameOf(to, folder)}", top = true); true
        }
    }) {
        Column(Modifier.weight(1f, false).verticalScroll(rememberScrollState())) {
            Row(Modifier.field().heightIn(min = 60.dp).padding(horizontal = 10.dp, vertical = 9.dp), verticalAlignment = Alignment.CenterVertically) {
                if (page) SiteIcon(logoHost(link) ?: hostOf(link), 40.dp) else Box(Modifier.size(40.dp), Alignment.Center) { Icon(I.Rounded.Folder, null) }
                Written(title, "Name", Modifier.weight(1f).padding(horizontal = 12.dp), lines = 3) { title = it }
            }
            if (page) { Spacer(Modifier.height(10.dp)); Row(Modifier.field().height(52.dp).padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(I.Rounded.Link, null, Modifier.size(20.dp), tint = c.onSurfaceVariant); Written(link, "Address", Modifier.weight(1f).padding(start = 12.dp), MaterialTheme.typography.bodyLarge, keys = KeyboardOptions(autoCorrectEnabled = false, keyboardType = KeyboardType.Uri)) { link = it.trim() }
            } }
            Whereto(b, space, folder, setOfNotNull(old?.id)) { s, f -> space = s; folder = f }
            Spacer(Modifier.height(28.dp))
        }
    }
}

@Composable
private fun MoveSheet(b: Browser, nodes: List<Node>, start: String, close: () -> Unit, moved: () -> Unit) {
    var space by remember { mutableStateOf(start) }; var folder by remember { mutableStateOf<String?>(null) }
    TickSheet(nodes.singleOrNull()?.title ?: "Move ${nodes.size}", close, done = {
        b.update { it.copy(spaces = it.spaces.placed(nodes, space, folder)) }; b.notice = Notice("Moved to ${b.saved.spaces.firstOrNull { it.id == space }?.let { nameOf(it, folder) }}", top = true); moved(); true
    }) { Column(Modifier.weight(1f, false).verticalScroll(rememberScrollState())) { Whereto(b, space, folder, nodes.map { it.id }.toSet()) { s, f -> space = s; folder = f }; Spacer(Modifier.height(90.dp)) } }
}

@Composable
private fun FolderSheet(close: () -> Unit, make: (String) -> Unit) {
    var name by remember { mutableStateOf("") }; val focus = remember { FocusRequester() }
    TickSheet("New Folder", close, ready = name.isNotBlank(), done = { make(name.trim()); true }) {
        val slide = LocalClose.current; LaunchedEffect(Unit) { delay(120); runCatching { focus.requestFocus() } }
        Row(Modifier.field().height(58.dp).padding(horizontal = 18.dp), verticalAlignment = Alignment.CenterVertically) { Icon(I.Rounded.Folder, null, Modifier.size(22.dp)); Written(name, "Name", Modifier.weight(1f).padding(start = 14.dp).focusRequester(focus), keys = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences), done = { if (name.isNotBlank()) { make(name.trim()); slide() } }) { name = it.take(80) } }
        Spacer(Modifier.height(24.dp))
    }
}

/** A bookmark that is being held: where its row is, and which it is. */
private class Lifted(val node: Node, val at: Rect)

/**
 * The bookmarks, lying under the rest of the app, which moves aside for them. Swipe between spaces; pull past the last one to make
 * another. [drag] and [drop] pass on a finger that is pushing the app back over them.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun MarksPanel(b: Browser, unlock: (String, () -> Unit) -> Unit, side: () -> Float, drag: (Float) -> Unit, drop: (Float) -> Unit) {
    val c = MaterialTheme.colorScheme; val dark = LocalInk.current.dark; val scope = rememberCoroutineScope(); val haptic = LocalHapticFeedback.current; val density = LocalDensity.current
    val spaces = b.saved.spaces; val pager = rememberPagerState(remember { spaces.indexOfFirst { it.id == b.space }.coerceAtLeast(0) }) { b.saved.spaces.size }; val close = { b.shelf = null }
    val open = remember { mutableStateListOf<String>() }; var free by remember { mutableStateOf(setOf<String>()) }
    var make by remember { mutableStateOf<Space?>(null) }; var write by remember { mutableStateOf<String?>(null) }; var folder by remember { mutableStateOf<String?>(null) }; var computers by remember { mutableStateOf(false) }; var plus by remember { mutableStateOf(false) }
    var lifted by remember { mutableStateOf<Lifted?>(null) }; var edit by remember { mutableStateOf<Node?>(null) }; var move by remember { mutableStateOf<List<Node>>(emptyList()) }; var peek by remember { mutableStateOf<String?>(null) }
    val logos = remember { mutableSetOf<String>() }
    /** What is ticked, while choosing several; null the rest of the time. */
    var chosen by remember { mutableStateOf<Set<String>?>(null) }
    val now = spaces.getOrNull(pager.targetPage.coerceIn(0, (spaces.size - 1).coerceAtLeast(0)))
    fun shut(s: Space) = s.locked && s.id !in free
    LaunchedEffect(now?.id) { chosen = null; b.space = now?.id }
    // Bookmarks that were brought in while this was open are shown.
    LaunchedEffect(b.space, spaces.size) {
        // A space that has just been added can't be gone to until it has been laid out, and the way there ends early without saying so.
        for (n in 0..9) {
            val i = spaces.indexOfFirst { it.id == b.space }; if (i < 0 || i == pager.targetPage && i == pager.settledPage) break
            withFrameNanos { }; if (n < 3) pager.animateScrollToPage(i) else pager.scrollToPage(i)
        }
    }
    BackHandler { if (lifted != null) lifted = null else if (chosen != null) chosen = null else close() }
    var bring by remember { mutableStateOf(false) }; val import = { bring = true }

    // Pulling past the last space brings out a plus; far enough, letting go makes a new one.
    var pull by remember { mutableFloatStateOf(0f) }; val far = with(density) { 74.dp.toPx() }; val armed by remember { derivedStateOf { pull > far } }
    LaunchedEffect(Unit) { snapshotFlow { armed }.drop(1).collect { haptic.performHapticFeedback(if (it) HapticFeedbackType.GestureThresholdActivate else HapticFeedbackType.SegmentFrequentTick) } }
    val nest = remember { object : NestedScrollConnection {
        override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
            if (source != NestedScrollSource.UserInput) return Offset.Zero
            if (pull > 0 && available.x > 0) { val u = minOf(pull / 0.55f, available.x); pull -= u * 0.55f; return Offset(u, 0f) }
            if (side() < 1f && available.x < 0) { drag(available.x); return Offset(available.x, 0f) }
            return Offset.Zero
        }
        override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
            if (source != NestedScrollSource.UserInput || available.x == 0f) return Offset.Zero
            if (available.x < 0) pull = (pull - available.x * 0.55f).coerceAtMost(far * 1.7f) else drag(available.x)
            return Offset(available.x, 0f)
        }
        override suspend fun onPreFling(available: Velocity): Velocity {
            if (pull > 0) { if (armed) make = Space("", "", 0); scope.launch { animate(pull, 0f, animationSpec = glide()) { x, _ -> pull = x } }; return Velocity(available.x, 0f) }
            if (side() < 1f) { drop(available.x); return Velocity(available.x, 0f) }
            return Velocity.Zero
        }
    } }

    fun setSpace(id: String, f: (Space) -> Space) = b.update { s -> s.copy(spaces = s.spaces.map { if (it.id == id) f(it) else it }) }
    fun remove(sp: Space, ids: Set<String>, what: String) { val old = sp.items; setSpace(sp.id) { x -> x.copy(items = ids.fold(x.items) { l, i -> l.without(i) }) }; b.say("Deleted $what", "Undo") { setSpace(sp.id) { it.copy(items = old) } } }
    fun visit(sp: Space, n: Node) { b.open(n.url!!, sp.locked || b.prefs.alwaysPrivate) }

    val raised = if (dark) Color(0xFF3A3A3D) else Color.White
    val dim by animateFloatAsState(if (lifted != null) 0.28f else 1f, tween(200), label = "dim")
    BoxWithConstraints(Modifier.fillMaxSize().background(if (dark) Color.Black else c.background)) {
        val part = marksPart(); val left = maxWidth * (1 - part); val width = maxWidth * part; val high = constraints.maxHeight
        Box(Modifier.fillMaxSize().graphicsLayer { alpha = ((side() - 0.35f) / 0.5f).coerceIn(0f, 1f) * dim }) {
            Box(Modifier.padding(start = left).fillMaxSize().clipToBounds().nestedScroll(nest)) {
                HorizontalPager(pager, Modifier.fillMaxSize().graphicsLayer { translationX = -pull * 0.6f }, key = { spaces.getOrNull(it)?.id ?: it }, overscrollEffect = null) { i ->
                    val sp = spaces.getOrNull(i) ?: return@HorizontalPager
                    fun rows(l: List<Node>, d: Int): List<Pair<Node, Int>> = l.flatMap { n -> listOf(n to d) + if (n.url == null && n.id in open) rows(n.children, d + 1) else emptyList() }
                    val rows = if (shut(sp)) emptyList() else rows(sp.items, 0)
                    if (shut(sp)) Bare(I.Outlined.Lock, "${sp.name} Is Locked", I.Outlined.LockOpen, "Unlock") { unlock("Unlock ${sp.name}") { free = free + sp.id } }
                    else if (rows.isEmpty()) Bare(I.Outlined.BookmarkBorder, "No Bookmarks Yet", I.Outlined.SaveAlt, "Import", import)
                    else { val list = rememberLazyListState(); val carry = rememberCarry(list); val step = with(density) { 22.dp.toPx() }; val spots = remember { HashMap<String, Rect>() }
                    val laid = carry.order?.let { o -> rows.sortedBy { r -> o.indexOf(r.first.id).let { if (it < 0) Int.MAX_VALUE else it } } } ?: rows
                    // Carried further in or out, it goes into the folder above it or comes out.
                    fun lands(): Landing? = carry.id?.let { id -> laid.firstOrNull { it.first.id == id }?.let { landing(laid, id, it.second + (carry.aside / step).roundToInt(), open) } }
                    val deep by remember(laid) { derivedStateOf { lands()?.depth ?: 0 } }; val kept = remember { mutableStateOf<String?>(null) }
                    fun tap(n: Node) { val some = chosen; when { some != null -> chosen = if (n.id in some) some - n.id else some + n.id; n.url == null -> { if (!open.remove(n.id)) open += n.id }; else -> visit(sp, n) } }
                    fun hold(n: Node) { if (chosen == null) lifted = Lifted(n, spots[n.id] ?: Rect.Zero) }
                    fun shift(n: Node, by: Int): Boolean { val f = parentOf(sp.items, n.id); val l = rows.filter { parentOf(sp.items, it.first.id) == f }.map { it.first.id }; val to = l.indexOf(n.id) + by; if (to !in l.indices) return false; setSpace(sp.id) { s -> s.copy(items = s.items.put(n, f, (l - n.id).getOrNull(to - 1))) }; return true }
                    carry.ids = rows.map { it.first.id }; carry.tap = { id -> rows.firstOrNull { it.first.id == id }?.let { tap(it.first) } }; carry.menu = { id -> rows.firstOrNull { it.first.id == id }?.let { hold(it.first) } }
                    carry.holds = { id -> rows.any { (n, _) -> n.id == id && n.url == null && (id !in open || n.children.isEmpty()) } }
                    // An open folder closes while it is carried, as what is in it comes along.
                    carry.leave = { id -> if (id in open) { val inside = rows.first { it.first.id == id }.first.children.every(); open.remove(id); kept.value = id; carry.ids = carry.ids.filter { it !in inside } } }
                    carry.land = { id, into ->
                        val n = rows.firstOrNull { it.first.id == id }?.first; val old = sp.items; val f = rows.firstOrNull { it.first.id == into }?.first; val to = lands()
                        if (n != null && f != null) { setSpace(sp.id) { s -> s.copy(items = s.items.put(n, f.id, f.children.lastOrNull { it.id != id }?.id)) }; b.say("Moved to ${f.title}", "Undo") { setSpace(sp.id) { it.copy(items = old) } } }
                        else if (n != null && to != null) setSpace(sp.id) { s -> s.copy(items = s.items.put(n, to.folder, to.after)) }
                        kept.value?.let { if (it !in open) open += it }; kept.value = null
                    }
                    LazyColumn(Modifier.fillMaxSize().statusBarsPadding().padding(top = 58.dp).carries(carry, 0.dp, 12.dp, 130.dp) { _, _ -> false }.fade(top = 14.dp), list, PaddingValues(top = 12.dp, bottom = 130.dp)) { items(laid, { it.first.id }) { (n, d) ->
                        val mine = carry.id == n.id; val into = carry.over == n.id; val inset by animateDpAsState((12 + (if (mine) deep else d) * 22).dp, glide(500f), label = "inset")
                        // What drops out of a folder shows once the rows below have made room, so they never cross.
                        val ticked = chosen?.contains(n.id)
                        Row((if (mine) Modifier.animateItem(null, null, null) else Modifier.animateItem(tween(170, 120), glide(420f), tween(70))).fillMaxWidth().padding(horizontal = 6.dp).onGloballyPositioned { spots[n.id] = it.boundsInRoot() }.carried(carry, n.id, CircleShape, 0.03f, 0.15f).graphicsLayer { alpha = if (lifted?.node?.id == n.id) 0f else if (mine && carry.over != null) 0.6f else 1f }.clip(CircleShape)
                            .drawBehind { if (carry.id == n.id) drawRect(raised, alpha = carry.pop.value.coerceIn(0f, 1f)) else if (into) drawRect(c.primary, alpha = 0.22f) }
                            .clickable { tap(n) }.semantics { onLongClick("Bookmark options") { hold(n); true }; customActions = listOf(CustomAccessibilityAction("Move up") { shift(n, -1) }, CustomAccessibilityAction("Move down") { shift(n, 1) }) }
                            .heightIn(min = 50.dp).padding(start = inset, end = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                            // A site that was never visited has no logo here yet. For a locked space none is fetched, as that would leave a trace.
                            if (n.url != null && !sp.locked) LaunchedEffect(n.url) { if (logos.add(n.url)) b.launch { Icons.fetch(b.app, n.url) } }
                            MarkRow(sp, n, n.id in open || into, ticked)
                        }
                    } } }
                }
                SpaceChips(spaces, now?.id, Modifier.statusBarsPadding().padding(start = 18.dp, end = 12.dp, top = 10.dp), held = { s -> if (shut(s)) unlock("Unlock ${s.name}") { free = free + s.id; make = s } else make = s }) { s -> scope.launch { pager.animateScrollToPage(spaces.indexOf(s), animationSpec = glide(300f)) } }
            }
            Pulled({ pull / far }, armed, Modifier.align(Alignment.CenterEnd))
        }
        // This stays reachable over the edge of the app as well, as there would be little room beside it.
        Row(Modifier.align(Alignment.BottomEnd).navigationBarsPadding().padding(start = 12.dp, end = 14.dp, bottom = 8.dp).graphicsLayer { alpha = ((side() - 0.6f) / 0.4f).coerceIn(0f, 1f) * dim }.width(width - 8.dp), Arrangement.spacedBy(9.dp, Alignment.End), Alignment.CenterVertically) {
            val some = chosen; val pill = Modifier.weight(1f).height(52.dp).clip(CircleShape).background(c.surface).border(0.75.dp, c.outlineVariant, CircleShape)
            if (some != null && now != null) {
                Row(pill.padding(start = 18.dp, end = 5.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(if (some.isEmpty()) "Select" else "${some.size} Selected", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, maxLines = 1)
                    Tap(I.AutoMirrored.Rounded.OpenInNew, "Open", Modifier.size(42.dp), some.isNotEmpty()) { val l = now.items.chosen(some).flat().take(20); chosen = null; l.forEachIndexed { i, n -> b.open(n.url!!, now.locked || b.prefs.alwaysPrivate, background = i < l.lastIndex) } }
                    Tap(I.AutoMirrored.Outlined.DriveFileMove, "Move", Modifier.size(42.dp), some.isNotEmpty()) { move = now.items.chosen(some) }
                    Tap(I.Outlined.Delete, "Delete", Modifier.size(42.dp), some.isNotEmpty(), c.error) { remove(now, some, if (some.size == 1) "1 bookmark" else "${some.size} bookmarks"); chosen = null }
                }
                Corner(I.Rounded.Check, "Done") { chosen = null }
            } else {
                if (b.saved.computers.isEmpty() && !b.saved.deskShy) Row(pill.clickable { computers = true }.padding(start = 6.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(40.dp).clip(CircleShape).background(c.primary), Alignment.Center) { Icon(I.Outlined.LaptopMac, null, Modifier.size(20.dp), tint = Color.White) }
                    Column(Modifier.weight(1f).padding(start = 11.dp)) { Text("Your computer, here.", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis); Text("Connect \u203A", style = MaterialTheme.typography.labelMedium, color = c.primary) }
                    Tap(I.Rounded.Close, "Not now", Modifier.size(38.dp), tint = c.onSurfaceVariant) { b.update { it.copy(deskShy = true) } }
                }
                Box { Box(Modifier.size(50.dp).clip(CircleShape).background(c.surfaceVariant).border(0.75.dp, c.outlineVariant, CircleShape).clickable(role = Role.Button) { plus = true }, Alignment.Center) { Icon(I.Rounded.Add, "Add", Modifier.size(24.dp)) }
                    Options(plus, { plus = false }, listOfNotNull(("mark" to "New Bookmark"), ("folder" to "New Folder").takeIf { now != null && !shut(now) }, "space" to "New Space", "import" to "Import Bookmarks"), null) { when (it) { "mark" -> write = ""; "folder" -> folder = ""; "space" -> make = Space("", "", 0); else -> import() } } }
            }
        }
        lifted?.let { l -> if (now != null) LiftedMenu(l, now, now.locked, l.node.url?.let(b::pinned) == true, width, high, { lifted = null }) { what ->
            val n = l.node; lifted = null
            when (what) {
                "edit" -> edit = n; "move" -> move = listOf(n); "delete" -> remove(now, setOf(n.id), n.title.take(24)); "peek" -> peek = n.url
                "private" -> b.open(n.url!!, true); "pin" -> b.pin(n.url!!, n.title); "copy" -> { b.copy("Link", n.url!!); b.say("Link copied") }; "share" -> share(b, n.url!!, n.title)
                "all" -> { val a = n.children.flat().take(20); a.forEachIndexed { i, x -> b.open(x.url!!, now.locked || b.prefs.alwaysPrivate, background = i < a.lastIndex) } }
                "select" -> chosen = setOf(n.id)
                "mark" -> { if (n.id !in open) open += n.id; write = n.id }; "folder" -> { if (n.id !in open) open += n.id; folder = n.id }
            }
        } }
    }
    make?.let { m -> SpaceSheet(b, m, unlock, { make = null }) { s -> if (m.name.isEmpty()) scope.launch { withFrameNanos { }; pager.animateScrollToPage(b.saved.spaces.indexOfFirst { it.id == s.id }.coerceAtLeast(0)) } } }
    // Empty for the bottom of the list, or else the folder it goes in, which is opened to show it.
    write?.let { f -> val p = b.page?.takeIf { !it.private && it.url.startsWith("http") }; MarkSheet(b, p?.url.orEmpty(), p?.title.orEmpty(), now?.id, into = f.ifEmpty { null }) { write = null } }
    folder?.let { f -> if (now != null) FolderSheet({ folder = null }) { n -> b.update { it.copy(spaces = it.spaces.placed(listOf(Node(n)), now.id, f.ifEmpty { null })) } } }
    edit?.let { n -> MarkSheet(b, n.url.orEmpty(), n.title, now?.id, n) { edit = null } }
    if (move.isNotEmpty() && now != null) MoveSheet(b, move, now.id, { move = emptyList() }) { chosen = null }
    peek?.let { u -> Sheet(hostOf(u) ?: "Peek", { peek = null }, tall = true) { Peek(b, u, now?.locked == true || b.prefs.alwaysPrivate); Group { Line("Open", lead = { Glyph(I.AutoMirrored.Outlined.OpenInNew) }) { peek = null; b.open(u, now?.locked == true || b.prefs.alwaysPrivate) } } } }
    if (computers) SendSheet(b, null, false) { computers = false }
    if (bring) ImportSheet(b, now?.takeIf { !shut(it) }?.id, { bring = false }) { id -> scope.launch { withFrameNanos { }; pager.animateScrollToPage(b.saved.spaces.indexOfFirst { it.id == id }.coerceAtLeast(0)) } }
}

private fun List<Node>.every(): Set<String> = flatMap { listOf(it.id) + it.children.every() }.toSet()

private data class ImportDocument(val uri: Uri, val entry: String? = null)
private enum class ImportMode { CHOOSE, CHROME, GOOGLE }

/** Keep file access and parsing off the UI thread. A cancelled sheet cannot commit an import. */
private suspend fun readDocument(b: Browser, document: ImportDocument): Found = withContext(Dispatchers.IO) {
    val stream = b.app.contentResolver.openInputStream(document.uri) ?: throw java.io.FileNotFoundException()
    stream.use { findBookmarks(it, document.entry) }
}

private fun importError(error: Exception) = when (error) {
    is BookmarkTooLarge -> "The bookmarks file is over 64 MiB. Export a smaller file and try again."
    is java.util.zip.ZipException -> "Couldn't read this ZIP. Download a fresh ZIP export from Google Takeout."
    is SecurityException -> "Access to the file was denied. Choose it again from Downloads."
    is java.io.FileNotFoundException -> "Couldn't open the file. Download it to your phone, then choose it again."
    is java.io.IOException -> "Couldn't finish reading the file. Check the download and try again."
    else -> "Couldn't read this format. Choose a browser bookmarks HTML file or a Google Takeout ZIP."
}

/** Adds what was [got] to the bookmarks. [short] says why it isn't everything. */
fun adopt(b: Browser, got: Found, space: String?, short: String? = null, report: String? = null, then: (String) -> Unit = {}) {
    fun tell(t: String) = if (report == null) b.say(t) else b.say(t, "Copy Report") { b.copy("Report", report) }
    if (!got.hasBookmarks()) {
        tell(when {
            short != null -> "Nothing was copied. $short"
            got.left > 0 -> "No web links to copy. SearchUP imports HTTP and HTTPS bookmarks."
            else -> "There are no bookmarks in Chrome"
        })
        return
    }
    val name = if (got.zip) "Chrome" else "Imported"
    val old = b.saved.spaces.firstOrNull { if (got.zip) it.name == name else it.id == space }; val to = old ?: Space(name, "tray", 0)
    fun with(l: List<Node>) = (if (got.zip) l.namedAsChrome() else l).joined(got.marks)
    val items = with(to.items); val all = got.marks.flat().size; val new = items.flat().size - to.items.flat().size; val folders = got.marks.folders()
    if (items != to.items) b.update { s -> s.copy(spaces = if (old == null) s.spaces + to.copy(items = items) else s.spaces.map { if (it.id == to.id) it.copy(items = with(it.items)) else it }) }
    b.space = to.id; b.shelf = Shelf.Bookmarks; then(to.id)
    fun some(n: Int, what: String) = if (n == 1) "1 $what" else "$n ${what}s"
    tell(((if (new == 0) "Those bookmarks are all here already" else if (new < all) "Imported ${some(new, "new bookmark")}" else "Imported ${some(new, "bookmark")}" + if (folders > 0) " in ${some(folders, "folder")}" else "") + if (got.left > 0) ". ${got.left} can't be opened here" else "").let { it + if (short != null) ". $short, so copy again for the rest" else "" })
}

private fun List<Node>.folders(): Int = sumOf { if (it.url != null) 0 else 1 + it.children.folders() }

/** Google's export page with only Chrome ticked. */
private const val TAKEOUT = "https://takeout.google.com/settings/takeout/custom/chrome"

private const val EXPORTS = "https://takeout.google.com/manage"

@Composable
fun ImportSheet(b: Browser, space: String?, close: () -> Unit, then: (String) -> Unit = {}) {
    var mode by remember { mutableStateOf(ImportMode.CHOOSE) }
    var request by remember { mutableStateOf<CopyRequest?>(null) }
    var document by remember { mutableStateOf<ImportDocument?>(null) }
    var choices by remember { mutableStateOf<Pair<Uri, List<String>>?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    fun cancelRequest() { request?.let(Copier::forget); request = null }
    fun up() {
        cancelRequest()
        error = null
        when {
            document != null -> document = null
            choices != null -> choices = null
            else -> mode = ImportMode.CHOOSE
        }
    }
    DisposableEffect(Unit) { onDispose { request?.let(Copier::forget) } }
    val title = when {
        choices != null -> "Choose Bookmark HTML"
        mode == ImportMode.CHROME -> "Copy From Chrome"
        mode == ImportMode.GOOGLE -> "Google Takeout"
        else -> "Import Bookmarks"
    }
    val nested = mode != ImportMode.CHOOSE || choices != null || document != null
    Sheet(title, { document = null; cancelRequest(); close() }, back = if (nested) ::up else null, tall = true) {
        BackHandler(nested) { up() }
        val context = LocalContext.current
        val slide by rememberUpdatedState(LocalClose.current)
        val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            if (uri != null) { error = null; document = ImportDocument(uri) }
        }
        fun pick(zipOnly: Boolean) {
            val types = mutableListOf("application/zip", "application/x-zip-compressed", "application/octet-stream")
            if (!zipOnly) types.addAll(listOf("text/html", "application/xhtml+xml"))
            runCatching { picker.launch(types.toTypedArray()) }.onFailure { error = "No app on this phone can pick files." }
        }
        fun takeout(url: String) {
            val intent = android.content.Intent(android.content.Intent.ACTION_VIEW, Uri.parse(url)).setPackage(Copier.CHROME)
            runCatching { context.startActivity(intent) }.onFailure { slide(); b.shelf = null; b.open(url, false) }
        }
        fun settings(action: String, data: Uri? = null) {
            runCatching { context.startActivity(android.content.Intent(action, data)) }.onFailure {
                cancelRequest()
                error = "Couldn't open Android settings. You can also import a file."
            }
        }
        fun startCopy() {
            error = null
            cancelRequest()
            val enabled = Copier.allowed(context)
            request = Copier.ask()
            if (!enabled) settings(android.provider.Settings.ACTION_ACCESSIBILITY_SETTINGS)
        }

        val window = LocalWindowInfo.current
        // The enabled setting can change before Android connects the service.
        LaunchedEffect(request) {
            val current = request ?: return@LaunchedEffect
            var away = false
            var returnedAt: Long? = null
            while (true) {
                val now = android.os.SystemClock.elapsedRealtime()
                val enabled = Copier.allowed(context)
                when (current.status(now, enabled)) {
                    CopyRequest.State.WAITING -> {
                        if (!window.isWindowFocused) { away = true; returnedAt = null }
                        else if (away && !enabled) {
                            // Give Android time to publish a permission change after returning.
                            val returned = returnedAt ?: now.also { returnedAt = it }
                            if (now - returned >= 2_000L) {
                                cancelRequest()
                                error = "Accessibility is still off. Try Start Copy again or import a file."
                                return@LaunchedEffect
                            }
                        }
                        delay(250)
                    }
                    CopyRequest.State.STARTED -> { slide(); return@LaunchedEffect }
                    CopyRequest.State.EXPIRED -> {
                        cancelRequest()
                        error = "The Chrome copy service didn't start. Check Accessibility, retry, or import a file."
                        return@LaunchedEffect
                    }
                    CopyRequest.State.CANCELLED -> {
                        request = null
                        error = "A copy is already in progress or has stopped. Try again when it's finished."
                        return@LaunchedEffect
                    }
                }
            }
        }
        LaunchedEffect(document) {
            val file = document ?: return@LaunchedEffect
            val got = try {
                readDocument(b, file).also { if (document !== file) return@LaunchedEffect }
            } catch (e: CancellationException) {
                throw e
            } catch (e: BookmarkChoice) {
                if (document !== file) return@LaunchedEffect
                choices = file.uri to e.entries
                null
            } catch (e: Exception) {
                if (document !== file) return@LaunchedEffect
                error = importError(e)
                null
            }
            document = null
            if (got == null) return@LaunchedEffect
            if (!got.hasBookmarks()) {
                error = when {
                    got.left > 0 -> "The file contains only unsupported addresses. SearchUP imports HTTP and HTTPS links."
                    got.zip -> "No bookmarks found in this ZIP. Check the Google account and include Chrome bookmarks in the export."
                    else -> "No bookmarks found. Choose the HTML file exported by your browser."
                }
                return@LaunchedEffect
            }
            slide()
            adopt(b, got, space, then = then)
        }

        error?.let {
            Text(it, Modifier.padding(horizontal = 24.dp, vertical = 8.dp).semantics { liveRegion = LiveRegionMode.Polite },
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error)
        }
        val archive = choices
        when {
            document != null -> {
                LinearProgressIndicator(Modifier.fillMaxWidth().padding(horizontal = 24.dp))
                Text("Reading bookmarks…", Modifier.padding(24.dp))
            }
            archive != null -> {
                Text("Select the bookmarks file in this ZIP. Skip reading lists and browser history.",
                    Modifier.padding(horizontal = 24.dp, vertical = 8.dp), style = MaterialTheme.typography.bodyMedium)
                LazyColumn(Modifier.fillMaxWidth().weight(1f, fill = false)) {
                    items(archive.second) { path ->
                        Text(path, Modifier.fillMaxWidth().clickable(role = Role.Button) {
                            error = null
                            document = ImportDocument(archive.first, path)
                        }.padding(horizontal = 24.dp, vertical = 16.dp))
                    }
                }
            }
            else -> Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom = 16.dp)) {
                when (mode) {
                    ImportMode.CHROME -> {
                        Group("Chrome on This Phone", "Accessibility lets SearchUP read Chrome's bookmark screens. It only works in Chrome, only while copying, and turns itself off when it's done. Nothing in Chrome is changed.") {
                            if (request == null) {
                                Line("Start Copy", "If prompted, turn on “SearchUP: Copy From Chrome” under Accessibility.", lead = { Glyph(I.Outlined.AccessibilityNew) }) { startCopy() }
                            } else {
                                Line("Cancel Request", "Waiting for Android to start the copy service…", lead = { Glyph(I.Outlined.Close) }) { cancelRequest() }
                            }
                        }
                        Group("If Android Says It's Restricted", "Android does this with apps that aren't from the Play Store. The three dots only offer it after you've tried to turn it on once. You can also import a file instead.") {
                            Line("Open App Info", "Tap the three dots at the top, then Allow restricted settings. Come back here and tap Start Copy", lead = { Glyph(I.Outlined.Info) }) {
                                cancelRequest()
                                settings(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null))
                            }
                        }
                    }
                    ImportMode.GOOGLE -> {
                        Group("Chrome Bookmarks in Your Google Account", "This is a one-time import. Phone-only bookmarks stay on the phone. A Takeout ZIP may contain history and other private data. Keep it private and delete it when finished.") {
                            Line("1. Request an Export", "Select Chrome bookmarks in Google Takeout, choose ZIP and create the export.", lead = { Glyph(I.AutoMirrored.Outlined.OpenInNew) }) { takeout(TAKEOUT) }
                            Line("2. Open My Exports", "Download the ready ZIP from Google Takeout or use the link Google emails you.", lead = { Glyph(I.Outlined.CloudDownload) }) { takeout(EXPORTS) }
                            Line("3. Choose the ZIP File", "Use the downloaded ZIP without unpacking it.", lead = { Glyph(I.Outlined.FolderZip) }) { pick(true) }
                        }
                    }
                    ImportMode.CHOOSE -> {
                        if (Copier.installed(context)) {
                            Group("From Chrome on This Phone", "SearchUP opens Chrome to read your bookmarks and folders. Allow a few seconds per bookmark and leave the phone alone while it copies.") {
                                Line("Copy Every Bookmark", lead = { Glyph(I.Outlined.BookmarkAdd) }) {
                                    error = null
                                    mode = ImportMode.CHROME
                                    if (Copier.allowed(context)) startCopy()
                                }
                            }
                        } else {
                            Text("Direct copying requires Google Chrome to be installed and enabled. You can still import from a file.",
                                Modifier.padding(horizontal = 24.dp, vertical = 8.dp), style = MaterialTheme.typography.bodyMedium)
                        }
                        Copier.report?.let { report ->
                            Group(note = "Copy the last diagnostic report without bookmark names or addresses. Review it before sharing.") {
                                Line("Copy Report", lead = { Glyph(I.Outlined.BugReport) }) { b.copy("Report", report); slide() }
                            }
                        }
                        Group("Import a File") {
                            Line("From Your Google Account", "Import a Chrome bookmark export from Google Takeout.", lead = { Glyph(I.Outlined.CloudDownload) }) {
                                error = null
                                mode = ImportMode.GOOGLE
                            }
                            Line("From a File", "Choose bookmark HTML or a Google Takeout ZIP.", lead = { Glyph(I.Outlined.BookmarkBorder) }) { pick(false) }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun RowScope.MarkRow(sp: Space, n: Node, open: Boolean, ticked: Boolean? = null) {
    val c = MaterialTheme.colorScheme
    if (n.url == null) Box(Modifier.size(30.dp), Alignment.Center) { Icon(if (open) I.Rounded.FolderOpen else I.Rounded.Folder, null, Modifier.size(24.dp), tint = if (sp.color == 0L) c.onSurfaceVariant else Color(sp.color)) } else SiteIcon(logoHost(n.url) ?: hostOf(n.url), 30.dp)
    Text(n.title.ifBlank { hostOf(n.url) ?: "" }, Modifier.weight(1f).padding(horizontal = 14.dp), style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
    if (ticked != null) Icon(if (ticked) I.Rounded.CheckCircle else I.Outlined.Circle, if (ticked) "Selected" else "Not selected", Modifier.size(24.dp), tint = if (ticked) c.primary else c.onSurfaceVariant)
    else if (n.url == null) { val turn by animateFloatAsState(if (open) 90f else 0f, glide(), label = "turn"); Icon(I.Rounded.ChevronRight, if (open) "Open" else "Closed", Modifier.size(22.dp).graphicsLayer { rotationZ = turn }, tint = c.onSurfaceVariant) }
}

/** A page of the panel with nothing on it. */
@Composable
private fun Bare(icon: ImageVector, title: String, act: ImageVector, label: String, tap: () -> Unit) = Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
    val c = MaterialTheme.colorScheme
    Spacer(Modifier.fillMaxHeight(0.34f))
    Box(Modifier.size(66.dp).clip(CircleShape).background(c.surfaceVariant), Alignment.Center) { Icon(icon, null, Modifier.size(29.dp)) }
    Text(title, Modifier.padding(top = 20.dp, bottom = 22.dp), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Medium)
    Row(Modifier.height(42.dp).clip(CircleShape).background(c.surface).border(0.75.dp, c.outlineVariant, CircleShape).clickable(role = Role.Button, onClick = tap).padding(horizontal = 17.dp), Arrangement.spacedBy(9.dp), Alignment.CenterVertically) { Icon(act, null, Modifier.size(18.dp)); Text(label, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold) }
}

/** The plus that comes out of the edge, like a drop, and lets go of it once it has been pulled far enough. */
@Composable
private fun Pulled(part: () -> Float, armed: Boolean, modifier: Modifier) {
    val on by remember { derivedStateOf { part() > 0f } }; if (!on) return
    val c = MaterialTheme.colorScheme; val dark = LocalInk.current.dark; val full by animateFloatAsState(if (armed) 1f else 0f, spring(0.6f, 600f), label = "armed")
    val drop = remember { Path() }; val plain = if (dark) Color.Black else Color.White
    Canvas(modifier.fillMaxHeight().width(150.dp).clearAndSetSemantics { }) {
        val p = part().coerceIn(0f, 1.7f); val y = size.height / 2; val x = size.width - 62.dp.toPx() * p + 16.dp.toPx() * (1 - p.coerceAtMost(1f)); val r = (15.dp.toPx() + 5.dp.toPx() * p.coerceAtMost(1f)) * (1f + 0.14f * full)
        val glow = p.coerceAtMost(1f)
        drawRect(Brush.radialGradient(listOf(Color(0xFF7FA6C9).copy(alpha = 0.5f * glow), Color(0xFF3E6486).copy(alpha = 0.18f * glow), Color.Transparent), Offset(size.width, y), size.width * (0.6f + 0.35f * glow)))
        if (full < 0.5f) {
            // The neck between the drop and the edge gets thinner until it breaks.
            val neck = r * (1f - 0.75f * p.coerceAtMost(1f)); val e = size.width
            drop.rewind(); drop.moveTo(x, y - r); drop.cubicTo(x + r * 0.9f, y - r, x + (e - x) * 0.45f, y - neck, e, y - r * 1.7f); drop.lineTo(e, y + r * 1.7f); drop.cubicTo(x + (e - x) * 0.45f, y + neck, x + r * 0.9f, y + r, x, y + r); drop.close()
            drawPath(drop, plain)
        }
        val fill = androidx.compose.ui.graphics.lerp(plain, c.onBackground, full.coerceIn(0f, 1f)); val sign = androidx.compose.ui.graphics.lerp(c.onBackground, c.background, full.coerceIn(0f, 1f))
        drawCircle(fill, r, Offset(x, y)); val a = 6.dp.toPx(); val w = 2.dp.toPx()
        drawLine(sign, Offset(x - a, y), Offset(x + a, y), w, StrokeCap.Round); drawLine(sign, Offset(x, y - a), Offset(x, y + a), w, StrokeCap.Round)
    }
}

/** The held row, raised over the dimmed panel, with everything that can be done to it below, or above when it is near the bottom. */
@Composable
private fun LiftedMenu(l: Lifted, sp: Space, locked: Boolean, pinned: Boolean, width: Dp, high: Int, close: () -> Unit, pick: (String) -> Unit) {
    val c = MaterialTheme.colorScheme; val n = l.node; val grow = remember { Animatable(0f) }; LaunchedEffect(Unit) { grow.animateTo(1f, spring(0.78f, 500f)) }
    Box(Modifier.fillMaxSize().pointerInput(Unit) { detectTapGestures { close() } }.semantics { contentDescription = "Close menu" })
    val raised = if (LocalInk.current.dark) Color(0xFF3A3A3D) else Color.White
    Layout({
        Row(Modifier.width(width - 22.dp).graphicsLayer { val s = 1f + 0.02f * grow.value; scaleX = s; scaleY = s }.shadow(14.dp, CircleShape).clip(CircleShape).background(raised).height(60.dp).padding(start = 13.dp, end = 9.dp), verticalAlignment = Alignment.CenterVertically) {
            MarkRow(sp, n, false, null)
            if (n.url != null) Box(Modifier.size(42.dp).clip(CircleShape).background(c.onBackground.copy(alpha = 0.14f)).clickable(role = Role.Button) { pick("peek") }, Alignment.Center) { Icon(I.Outlined.Visibility, "Peek", Modifier.size(22.dp)) }
        }
        Column(Modifier.width(250.dp).graphicsLayer { alpha = grow.value.coerceIn(0f, 1f); val s = 0.6f + 0.4f * grow.value; scaleX = s; scaleY = s; transformOrigin = TransformOrigin(0.8f, if (l.at.center.y > high * 0.55f) 1f else 0f) }.shadow(20.dp, RoundedCornerShape(30.dp)).clip(RoundedCornerShape(30.dp)).background(if (LocalInk.current.dark) Color(0xFF262629) else c.surface).border(0.75.dp, c.outlineVariant, RoundedCornerShape(30.dp)).verticalScroll(rememberScrollState()).padding(vertical = 12.dp)) {
            @Composable fun Big(i: ImageVector, s: String, id: String, m: Modifier, tint: Color = c.onBackground) = Column(m.clip(RoundedCornerShape(16.dp)).clickable(role = Role.Button) { pick(id) }.padding(vertical = 7.dp), Arrangement.spacedBy(5.dp), Alignment.CenterHorizontally) { Icon(i, null, Modifier.size(22.dp), tint = tint); Text(s, style = MaterialTheme.typography.labelMedium, color = tint) }
            @Composable fun Small(i: ImageVector?, s: String, id: String) = Row(Modifier.fillMaxWidth().clickable(role = Role.Button) { pick(id) }.heightIn(min = 46.dp).padding(horizontal = 24.dp), Arrangement.spacedBy(16.dp), Alignment.CenterVertically) { Box(Modifier.width(23.dp), Alignment.Center) { if (i != null) Icon(i, null, Modifier.size(21.dp)) else Eyes(false, c.onBackground, 23.dp) }; Text(s, style = MaterialTheme.typography.bodyLarge) }
            @Composable fun Rule() = Box(Modifier.padding(horizontal = 24.dp, vertical = 6.dp).fillMaxWidth().height(0.75.dp).background(c.outlineVariant))
            Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp)) { Big(I.Outlined.Edit, "Edit", "edit", Modifier.weight(1f)); Big(I.AutoMirrored.Outlined.DriveFileMove, "Move", "move", Modifier.weight(1f)); Big(I.Outlined.Delete, "Delete", "delete", Modifier.weight(1f), c.error) }
            Rule()
            if (n.url != null) {
                if (!locked) Small(null, "Open in Private Tab", "private")
                if (!pinned && !locked) Small(I.Outlined.PushPin, "Pin", "pin")
                Small(I.Rounded.Link, "Copy Link", "copy"); Small(I.Outlined.IosShare, "Share", "share")
            } else { Small(I.Outlined.BookmarkAdd, "New Bookmark", "mark"); Small(I.Outlined.CreateNewFolder, "New Folder", "folder"); if (n.children.isNotEmpty()) Small(I.Outlined.Layers, "Open All", "all") }
            Rule()
            Small(I.Outlined.CheckCircle, "Select", "select")
        }
    }) { m, k ->
        val gap = 10.dp.roundToPx(); val end = 11.dp.roundToPx(); val edge = 40.dp.roundToPx(); val row = m[0].measure(Constraints())
        val menu = m[1].measure(Constraints(maxHeight = (k.maxHeight - row.height - gap - 2 * edge).coerceAtLeast(0)))
        val up = l.at.center.y > k.maxHeight * 0.55f; val low = if (up) menu.height + gap + edge else edge; val top = (l.at.center.y.toInt() - row.height / 2)
        val y = top.coerceIn(low, (k.maxHeight - edge - row.height - if (up) 0 else menu.height + gap).coerceAtLeast(low))
        layout(k.maxWidth, k.maxHeight) { row.place(k.maxWidth - end - row.width, y); menu.place(k.maxWidth - end - menu.width, if (up) y - gap - menu.height else y + row.height + gap) }
    }
}
