package app.mobilebrowser.ui

import android.content.ClipDescription
import android.content.ClipboardManager
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.*
import androidx.compose.material.icons.Icons as I
import androidx.compose.material.icons.automirrored.rounded.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.*
import androidx.compose.ui.layout.*
import androidx.compose.ui.platform.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.*
import app.mobilebrowser.core.*
import app.mobilebrowser.web.*

/** The menu behind the search button. A finger that is still down can slide onto a row and let go there. */
class Hold {
    var open by mutableStateOf(false)
    /** Where the holding finger is on the screen, once it has set off. */
    var finger by mutableStateOf<Offset?>(null)
    val spots = mutableStateMapOf<String, Rect>()
    val hot by derivedStateOf { finger?.let { f -> spots.entries.firstOrNull { it.value.contains(f) }?.key } }
    var run: Map<String, () -> Unit> = emptyMap()
    fun release() { val id = hot; finger = null; if (id != null) pick(id) }
    fun pick(id: String) { val f = run[id] ?: return; open = false; f() }
}

/** Lets the finger that opened the menu go on to choose from it. */
fun Modifier.slides(h: Hold) = composed {
    val corner = remember { arrayOf(Offset.Zero) }
    onGloballyPositioned { corner[0] = it.positionInRoot() }.pointerInput(h) {
        awaitEachGesture {
            val d = awaitFirstDown(requireUnconsumed = false)
            while (true) {
                val ch = awaitPointerEvent(PointerEventPass.Initial).changes.firstOrNull { it.id == d.id } ?: break
                if (h.open) { if (h.finger != null || (ch.position - d.position).getDistance() > 14.dp.toPx()) h.finger = corner[0] + ch.position; ch.consume(); if (!ch.pressed) h.release() }
                if (!ch.pressed) break
            }
        }
    }
}

/** Round like a button while small, a card once it has grown. */
private val growing = object : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density) = Outline.Rounded(RoundRect(size.toRect(), CornerRadius(minOf(size.minDimension / 2, with(density) { 34.dp.toPx() }))))
}

private class Act(val id: String, val icon: ImageVector?, val name: String, val on: Boolean = true, val bad: Boolean = false, val run: () -> Unit)

/** Grows out of the search button at the bottom of the screen. Without a page only the rows that need none are there. */
@Composable
fun HoldMenu(h: Hold, b: Browser, p: Page?, private: Boolean, save: () -> Unit = {}, send: () -> Unit = {}, install: () -> Unit = {}) {
    val grow = remember { Animatable(0f) }; val shown by remember { derivedStateOf { h.open || grow.value > 0.001f } }
    LaunchedEffect(h.open) { if (h.open) b.notice = null; if (h.open) grow.animateTo(1f, spring(0.74f, 420f)) else { h.finger = null; grow.animateTo(0f, spring(1f, 900f)) } }
    if (!shown) return
    val context = LocalContext.current; val haptic = LocalHapticFeedback.current; val ink = LocalInk.current; val red = MaterialTheme.colorScheme.error
    val clips = remember { context.getSystemService(ClipboardManager::class.java) }
    val text = remember(h.open) { clips.primaryClipDescription?.let { it.hasMimeType("text/*") || it.hasMimeType(ClipDescription.MIMETYPE_TEXT_URILIST) } == true }
    val last = b.saved.closed.firstOrNull()
    // Private pages leave nothing behind, so they can't go on the home screen either.
    val fit = p != null && !private && p.host != null && !p.file && p.failure == null && b.installer.possible
    val own = remember(h.open, p?.url) { if (fit) b.installer.find(p.url) else null }
    val top = if (p == null) emptyList() else listOf(
        Act("pin", if (b.pinned(p.url)) I.Rounded.PushPin else I.Outlined.PushPin, if (b.pinned(p.url)) "Unpin" else "Pin") { b.pin(p.url, p.title) },
        Act("save", I.Outlined.BookmarkBorder, "Save", run = save),
        Act("share", I.Outlined.IosShare, "Share") { share(b, p.url, p.title) },
    )
    val rows = buildList {
        if (p != null) {
            add(buildList {
                add(Act("mac", I.Outlined.LaptopMac, "To Computer", run = send))
                if (own != null) add(Act("app", I.Outlined.InstallMobile, "Open App") { runCatching { b.activity?.startActivity(own) } })
                else if (fit) add(Act("app", I.Outlined.InstallMobile, "Install App", run = install))
            })
            add(listOf(Act("copy", I.Rounded.Link, "Copy Link") { b.copy("Link", cleanLink(p.url)); b.say("Link copied") }))
        }
        add(listOf(Act("paste", I.Outlined.ContentPaste, "Paste", text) { val s = clips.primaryClip?.getItemAt(0)?.coerceToText(context)?.toString()?.trim().orEmpty(); if (s.isEmpty()) b.say("There's no text to paste") else b.go(s.take(4000), private, true) }))
        add(listOf(
            Act("reopen", I.AutoMirrored.Rounded.Undo, "Reopen Last Closed Tab", last != null) { if (last != null) { b.update { s -> s.copy(closed = s.closed - last) }; b.open(last.url, false) } },
            Act("private", null, "New Private Tab") { b.ui = Ui.Search(true) },
        ))
        if (p != null) add(listOf(Act("close", I.Rounded.Close, "Close Tab", bad = true) { b.close(p.tabId) }))
    }
    SideEffect { h.run = (top + rows.flatten()).filter { it.on }.associate { it.id to it.run } }
    LaunchedEffect(h.hot) { if (h.hot != null) haptic.performHapticFeedback(HapticFeedbackType.SegmentFrequentTick) }

    fun Modifier.act(a: Act) = onGloballyPositioned { if (a.on) h.spots[a.id] = it.boundsInRoot() else h.spots.remove(a.id) }
        .background(if (h.hot == a.id) ink.ink.copy(alpha = 0.1f) else Color.Transparent, RoundedCornerShape(16.dp))
        .clip(RoundedCornerShape(16.dp)).clickable(a.on, role = Role.Button) { h.pick(a.id) }
    @Composable fun Rule() = Box(Modifier.padding(horizontal = 14.dp, vertical = 4.dp).fillMaxWidth().height(0.75.dp).background(ink.ink.copy(alpha = 0.12f)))

    Box(Modifier.fillMaxSize()) {
        if (h.open) Box(Modifier.fillMaxSize().pointerInput(Unit) { detectTapGestures { h.open = false } }.semantics { contentDescription = "Close menu" })
        GrowingCard(grow, Modifier.align(Alignment.BottomCenter)) {
            Column(Modifier.width(232.dp).verticalScroll(rememberScrollState()).padding(12.dp)) {
                if (top.isNotEmpty()) { Row(Modifier.fillMaxWidth()) { for (a in top) Column(Modifier.weight(1f).act(a).padding(vertical = 8.dp), Arrangement.spacedBy(5.dp), Alignment.CenterHorizontally) {
                    Icon(a.icon!!, null, Modifier.size(22.dp), tint = ink.ink); Text(a.name, style = MaterialTheme.typography.labelMedium, color = ink.ink)
                } }; Rule() }
                rows.forEachIndexed { i, group -> if (i > 0) Rule(); for (a in group) {
                    val c = (if (a.bad) red else ink.ink).copy(alpha = if (a.on) 1f else 0.32f)
                    Row(Modifier.fillMaxWidth().act(a).heightIn(min = 46.dp).padding(horizontal = 14.dp, vertical = 4.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
                        Box(Modifier.width(23.dp), Alignment.Center) { if (a.icon != null) Icon(a.icon, null, Modifier.size(22.dp), tint = c) else Eyes(false, c, 23.dp) }
                        Text(a.name, style = MaterialTheme.typography.bodyLarge, color = c)
                    }
                } }
            }
        }
    }
}

@Composable
private fun GrowingCard(grow: Animatable<Float, *>, modifier: Modifier, content: @Composable () -> Unit) {
    val dark = LocalInk.current.dark
    Layout({ Box(Modifier.graphicsLayer { alpha = ((grow.value - 0.35f) / 0.5f).coerceIn(0f, 1f) }) { content() } },
        modifier.statusBarsPadding().navigationBarsPadding().padding(bottom = 6.dp).shadow(26.dp, growing, clip = false).glass(growing, if (dark) Color(0xD62A2A2D) else Color(0xD6FAFAFC), 24.dp)) { m, c ->
        // The frame grows around rows that already have their final size, so nothing in them moves about.
        val full = m[0].measure(Constraints(maxWidth = c.maxWidth, maxHeight = c.maxHeight)); val g = grow.value
        fun mix(a: Int, z: Int) = (a + (z - a) * g).toInt().coerceIn(1, c.maxHeight.coerceAtLeast(1))
        val w = mix(104.dp.roundToPx(), full.width); val t = mix(46.dp.roundToPx(), full.height)
        layout(w, t) { full.place((w - full.width) / 2, t - full.height) }
    }
}
