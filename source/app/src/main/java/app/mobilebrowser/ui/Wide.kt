package app.mobilebrowser.ui

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.*
import androidx.compose.material.icons.Icons as I
import androidx.compose.material.icons.outlined.*
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import app.mobilebrowser.core.*
import app.mobilebrowser.web.*

/** How wide the tabs beside a page are. */
val SIDE = 264.dp

/** A tablet or an unfolded phone, with the app in a big enough part of it. A phone on its side is wide, but far too low. */
@Composable
fun roomy() = LocalConfiguration.current.let { it.screenWidthDp >= 600 && it.screenHeightDp >= 480 }

/** Whether the tabs stand beside the page. Until someone chooses, they do where the page keeps enough room for itself. */
@Composable
fun tabsBeside(b: Browser) = b.floating == null && roomy() && (b.prefs.sideTabs ?: (LocalConfiguration.current.screenWidthDp >= 840))

/** Keeps panels that rise from the bottom at a size a hand can use. */
fun Modifier.panel(most: Dp = 460.dp) = widthIn(max = most).fillMaxWidth()

/** A panel with a line, drawn for either side of the screen; here it stands on the left. */
@Composable
fun SideGlyph(tint: Color, size: Dp = 22.dp) = Icon(I.Outlined.ViewSidebar, null, Modifier.size(size).graphicsLayer { scaleX = -1f }, tint = tint)

/** The open tabs, in the order they were opened, in the color of the page they stand beside. */
@Composable
fun SideTabs(b: Browser, p: Page, dark: Boolean, color: () -> Color, modifier: Modifier = Modifier) {
    val ink = if (dark) Color.White else Color.Black; val list = (if (p.private) b.privateTabs.toList() else b.tabs).sortedBy { it.made }
    val state = rememberLazyListState((list.indexOfFirst { it.id == b.currentId } - 3).coerceAtLeast(0))
    LaunchedEffect(b.currentId, list.size) {
        val i = list.indexOfFirst { it.id == b.currentId }; val seen = state.layoutInfo
        if (i >= 0 && seen.visibleItemsInfo.none { it.index == i && it.offset >= 0 && it.offset + it.size <= seen.viewportEndOffset }) state.animateScrollToItem((i - 2).coerceAtLeast(0))
    }
    CompositionLocalProvider(LocalInk provides remember(dark) { Ink(dark) }, LocalContentColor provides ink) {
        Column(modifier.width(SIDE).fillMaxHeight().drawBehind { drawRect(color()); drawRect(ink.copy(alpha = 0.05f)); drawRect(ink.copy(alpha = 0.1f), androidx.compose.ui.geometry.Offset(size.width - 1f, 0f), size.copy(width = 1f)) }.systemBarsPadding()) {
            Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 6.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(if (p.private) "Private Tabs" else "Tabs", Modifier.weight(1f).semantics { heading() }, style = MaterialTheme.typography.titleMedium)
                IconButton({ b.setPrefs { it.copy(sideTabs = false) } }, Modifier.size(42.dp)) { Box(Modifier.semantics { contentDescription = "Hide the tabs beside the page" }) { SideGlyph(ink) } }
            }
            if (!p.private) for (row in b.saved.pins.take(8).chunked(4)) Row(Modifier.fillMaxWidth().padding(horizontal = 10.dp).padding(bottom = 7.dp), Arrangement.spacedBy(7.dp)) {
                for (pin in row) Box(Modifier.weight(1f).height(42.dp).clip(RoundedCornerShape(14.dp)).background(ink.copy(alpha = 0.08f)).clickable(role = Role.Button) { b.all.firstOrNull { it.url == pin.url && !it.private }?.let { b.select(it.id) } ?: b.go(pin.url, false, true) }.semantics { contentDescription = pin.title }, Alignment.Center) { SiteIcon(hostOf(pin.url), 24.dp, pin.icon) }
                repeat(4 - row.size) { Spacer(Modifier.weight(1f)) }
            }
            LazyColumn(Modifier.weight(1f).fillMaxWidth().fade(top = 8.dp, bottom = 14.dp), state, PaddingValues(start = 10.dp, end = 10.dp, top = 6.dp, bottom = 16.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                items(list, { it.id }) { t -> Dismiss(Modifier.animateItem(), { b.close(t.id) }) {
                    val on = t.id == b.currentId
                    Row(Modifier.fillMaxWidth().height(46.dp).clip(RoundedCornerShape(14.dp)).background(if (on) ink.copy(alpha = 0.13f) else Color.Transparent).clickable(role = Role.Tab) { b.select(t.id) }.semantics { selected = on }.padding(start = 10.dp, end = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                        SiteIcon(hostOf(t.url), 22.dp)
                        Text(t.label, Modifier.weight(1f).padding(start = 11.dp).trail(), maxLines = 1, softWrap = false, overflow = TextOverflow.Clip, style = MaterialTheme.typography.labelLarge, fontWeight = if (on) FontWeight.SemiBold else FontWeight.Medium)
                        Tap(I.Rounded.Close, "Close ${t.label}", Modifier.size(38.dp), tint = ink.copy(alpha = if (on) 0.8f else 0.45f)) { b.close(t.id) }
                    }
                } }
            }
            Row(Modifier.fillMaxWidth().padding(start = 10.dp, end = 6.dp, top = 4.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Row(Modifier.weight(1f).height(44.dp).clip(CircleShape).background(ink.copy(alpha = 0.1f)).clickable(role = Role.Button) { b.search() }.padding(horizontal = 14.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) { Icon(I.Rounded.Add, null, Modifier.size(20.dp)); Text("New Tab", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold, maxLines = 1) }
                Tap(I.Outlined.BookmarkBorder, "Bookmarks", Modifier.size(44.dp)) { b.shelf = Shelf.Bookmarks }
                Tap(I.Outlined.Settings, "Settings", Modifier.size(44.dp)) { b.shelf = Shelf.Settings }
            }
        }
    }
}
