package app.mobilebrowser.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons as I
import androidx.compose.material.icons.automirrored.outlined.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.style.*
import androidx.compose.ui.unit.*
import app.mobilebrowser.core.*
import app.mobilebrowser.web.*

/** The menu for a link, a picture or a video a finger was held on. It rises over the page like the page's own menu, with what it is about above it. */
@Composable
fun BoxScope.HeldMenu(b: Browser, now: Held?) {
    // Stays while it slides away.
    val kept = remember { arrayOf(now) }; if (now != null) kept[0] = now
    val dim by animateFloatAsState(if (now != null) 0.5f else 0f, tween(220), label = "scrim"); val close = { b.held = null }
    if (dim > 0f) Box(Modifier.fillMaxSize().drawBehind { drawRect(Color.Black.copy(alpha = dim)) }.then(if (now != null) Modifier.pointerInput(Unit) { detectTapGestures { close() } }.semantics { contentDescription = "Close menu" } else Modifier))
    BackHandler(now != null) { close() }
    AnimatedVisibility(now != null, Modifier.align(Alignment.BottomCenter), enter = slideInVertically(glide()) { it } + fadeIn(tween(120)), exit = slideOutVertically(tween(200)) { it }) {
        val dark = isSystemInDarkTheme() || b.inPrivate
        kept[0]?.let { h -> key(h) { CompositionLocalProvider(LocalInk provides remember(dark) { Ink(dark) }, LocalContentColor provides if (dark) Color.White else Color.Black) { HeldCard(b, h, close) } } }
    }
}

@Composable
private fun HeldCard(b: Browser, h: Held, close: () -> Unit) {
    val dark = LocalInk.current.dark; val card = if (dark) Color(0x17FFFFFF) else Color(0x99FFFFFF); val c = MaterialTheme.colorScheme
    val link = h.link?.let(::cleanLink)?.takeIf { it.isNotBlank() }; val web = link?.startsWith("http") == true; val media = h.image != null || h.video != null
    var onLink by remember { mutableStateOf(!media) }; var peek by remember { mutableStateOf(b.prefs.peekAtOnce) }; var pulled by remember { mutableFloatStateOf(0f) }
    val screen = LocalConfiguration.current.screenHeightDp; val from = h.page.tabId.takeIf { h.page.app == null }; val shape = RoundedCornerShape(38.dp)
    val shot by produceState<ImageBitmap?>(null, h) { if (h.image != null) value = b.preview(h)()?.asImageBitmap() }
    val look = onLink && web && peek; val wait = if (b.prefs.peekAtOnce) 260L else 0L
    @Composable fun Menu(modifier: Modifier) {
        Column(modifier.glass(shape, if (dark) Color(0xCC2B2B2E) else Color(0xCCEFEFF4), 26.dp).pointerInput(Unit) { detectTapGestures { } }) {
            val pill = if (dark) Color(0xF03B3B3F) else Color(0xF5FFFFFF)
            Row(Modifier.padding(11.dp).fillMaxWidth().height(46.dp).clip(CircleShape).background(pill).border(0.75.dp, Brush.verticalGradient(LocalInk.current.rim), CircleShape)
                .draggable(rememberDraggableState { pulled = (pulled + it).coerceAtLeast(0f) }, Orientation.Vertical, onDragStopped = { v -> if (pulled > 160f || v > 900f) close() else animate(pulled, 0f) { x, _ -> pulled = x } }).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                if (media && link != null) for (l in listOf(false, true)) Box(Modifier.weight(1f).height(38.dp).clip(CircleShape).background(if (onLink == l) LocalInk.current.ink.copy(alpha = 0.1f) else Color.Transparent).selectable(onLink == l, role = Role.Tab) { onLink = l; peek = b.prefs.peekAtOnce }, Alignment.Center) { Text(if (l) "Link" else if (h.video != null) "Video" else "Image", style = MaterialTheme.typography.labelLarge) }
                else Row(Modifier.weight(1f).padding(start = 42.dp), Arrangement.Center, Alignment.CenterVertically) {
                    val host = if (media) h.page.host else hostOf(link); if (host != null) SiteIcon(host, 20.dp)
                    Text(if (link != null) host ?: link else if (h.video != null) "Video" else "Image", Modifier.padding(start = 8.dp).semantics { heading() }, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyLarge)
                }
                Tap(I.Rounded.Close, "Close", Modifier.size(38.dp)) { close() }
            }
            Column(Modifier.heightIn(max = (screen * if (look && screen < 480) 0.78f else 0.5f).dp).verticalScroll(rememberScrollState()).padding(bottom = 8.dp)) {
                if (onLink) {
                    if (link != null) Text(link, Modifier.padding(horizontal = 32.dp).padding(bottom = 4.dp), maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant)
                    if (web) Group(color = card) {
                        if (!peek) Line("Peek", "Look at the page before opening it", lead = { Glyph(I.Outlined.Preview) }) { peek = true }
                        Line("Open in New Tab", lead = { Glyph(I.Outlined.AddBox) }) { close(); b.open(link!!, parent = from) }
                        Line("Open in Background", lead = { Glyph(I.Outlined.Layers) }) { close(); b.open(link!!, background = true, parent = from) }
                        if (!h.page.private) Line("Open Privately", lead = { Glyph(I.Outlined.VisibilityOff) }) { close(); b.open(link!!, private = true) }
                        Line("Pin", lead = { Glyph(I.Outlined.PushPin) }) { close(); b.update { it.copy(pins = it.pins + Pin(link!!, hostOf(link) ?: link)) }; b.say("Pinned to search") }
                        Line("Download Linked File", lead = { Glyph(I.Outlined.FileDownload) }) { close(); b.download(link!!, page = h.page, private = h.page.private, from = h.page.url) }
                    }
                    if (link != null) Group(color = card) {
                        Line("Copy Link", lead = { Glyph(I.Rounded.Link) }) { close(); b.copy("Link", link); b.say("Link copied") }
                        Line("Share Link", lead = { Glyph(I.Outlined.IosShare) }) { close(); share(b, link, "") }
                    }
                } else if (h.video != null) Group(color = card) {
                    val u = h.video.takeIf { it.startsWith("http") }
                    if (u != null) Line("Share", lead = { Glyph(I.Outlined.IosShare) }) { close(); share(b, u, "") }
                    if (u != null) Line("Open Video in New Tab", lead = { Glyph(I.Outlined.AddBox) }) { close(); b.open(u, h.page.private, parent = from) }
                    Line("Save Video", lead = { Glyph(I.Outlined.FileDownload) }) { close(); b.saveVideo(h) }
                    if (u != null) Line("Copy Link", lead = { Glyph(I.Rounded.Link) }) { close(); b.copy("Link", u); b.say("Link copied") }
                } else Group(color = card) {
                    Line("Share", lead = { Glyph(I.Outlined.IosShare) }) { close(); b.sharePicture(h) }
                    Line("Open Image in New Tab", lead = { Glyph(I.Outlined.AddBox) }) { close(); b.openPicture(h) }
                    Line("Save Image", lead = { Glyph(I.Outlined.FileDownload) }) { close(); b.savePicture(h) }
                    Line("Copy", lead = { Glyph(I.Outlined.ContentCopy) }) { close(); b.copyPicture(h) }
                    Line("Show Text", lead = { Glyph(I.Outlined.TextFields) }) { close(); b.readPicture(h) }
                    Line("Look Up", "With Google Lens", lead = { Glyph(I.Outlined.ImageSearch) }) { close(); b.lookUpPicture(h) }
                }
            }
        }
    }
    val around = Modifier.statusBarsPadding().navigationBarsPadding().padding(6.dp).graphicsLayer { translationY = pulled }
    // On its side a phone has no room for one above the other.
    if (look && screen < 480) Row(around.panel(860.dp), Arrangement.spacedBy(10.dp)) {
        Peek(b, link!!, h.page.private, Modifier.weight(1f).height((screen * 0.78f).dp).clip(RoundedCornerShape(26.dp)), after = wait); Menu(Modifier.weight(1f).height((screen * 0.78f).dp))
    } else Column(around.panel(), horizontalAlignment = Alignment.CenterHorizontally) {
        // A held link shows where it leads right away, unless that is turned off.
        if (look) Peek(b, link!!, h.page.private, Modifier.fillMaxWidth().padding(horizontal = 6.dp).padding(bottom = 10.dp).height((screen * 0.42f).dp).clip(RoundedCornerShape(26.dp)), after = wait)
        else if (!onLink) AnimatedVisibility(shot != null, enter = fadeIn(tween(200)) + scaleIn(glide(), 0.92f) + expandVertically(glide(), Alignment.Bottom)) {
            shot?.let { s -> Image(s, "The picture", Modifier.padding(horizontal = 10.dp).padding(bottom = 12.dp).heightIn(max = (screen * 0.3f).dp).aspectRatio((s.width.toFloat() / s.height).coerceIn(0.3f, 4f), matchHeightConstraintsFirst = s.height > s.width).shadow(16.dp, RoundedCornerShape(24.dp)).clip(RoundedCornerShape(24.dp)).background(if (dark) Color(0xFF2B2B2E) else Color.White), contentScale = ContentScale.Fit) }
        }
        Menu(Modifier.fillMaxWidth())
    }
}

/** The words found in a picture, to select, copy or share. */
@Composable
fun WordsSheet(b: Browser, w: Words) {
    val t = w.text
    Sheet("Text in Image", { b.words = null }, tall = true) {
        if (t == null) Box(Modifier.fillMaxWidth().height(180.dp), Alignment.Center) { CircularProgressIndicator(Modifier.size(30.dp).semantics { contentDescription = "Reading the picture" }) }
        else if (t.isBlank()) Empty("No text found", "This picture doesn't seem to have any words in it.")
        else {
            Box(Modifier.weight(1f, fill = false).padding(horizontal = 16.dp).fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(MaterialTheme.colorScheme.surface).verticalScroll(rememberScrollState())) { SelectionContainer { Text(t, Modifier.padding(18.dp), style = MaterialTheme.typography.bodyLarge) } }
            Group {
                Line("Copy All", lead = { Glyph(I.Outlined.ContentCopy) }) { b.copy("Text", t); b.words = null; b.say("Text copied") }
                Line("Share", lead = { Glyph(I.Outlined.IosShare) }) { b.activity?.startActivity(android.content.Intent.createChooser(android.content.Intent(android.content.Intent.ACTION_SEND).setType("text/plain").putExtra(android.content.Intent.EXTRA_TEXT, t), null)) }
                Line("Search For This", lead = { Glyph(I.Outlined.Search) }) { b.words = null; b.open(b.searchUrl(t.replace(Regex("\\s+"), " ").take(300), b.inPrivate)) }
            }
        }
    }
}
