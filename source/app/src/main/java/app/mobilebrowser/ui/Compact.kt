package app.mobilebrowser.ui

import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.*
import androidx.compose.material.icons.Icons as I
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.style.*
import androidx.compose.ui.unit.*
import app.mobilebrowser.web.*

/** The two ways the buttons at the bottom can look. */
val barStyles = listOf(0 to "Minimal", 1 to "Compact")

/** Whether buttons stand on a panel that is glass already, and need none of their own. */
val LocalFlat = compositionLocalOf { false }

@Composable
fun compact(b: Browser) = b.prefs.barStyle == 1
/** On its side a phone has little height to give, so the box and the buttons share one row there. */
@Composable
private fun low() = LocalConfiguration.current.screenHeightDp < 480
/** How much higher the buttons reach than the round ones do. */
@Composable
fun taller(b: Browser) = if (!compact(b)) 0.dp else if (low()) 16.dp else 64.dp

/** Address box and buttons on one panel. [host] is null where no page is open. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun CompactBar(b: Browser, host: String?, private: Boolean, hold: Hold, load: () -> Float, search: () -> Unit, buttons: @Composable RowScope.() -> Unit) {
    val ink = LocalInk.current; val dark = ink.dark; val quiet = ink.ink.copy(alpha = 0.55f); val haptic = LocalHapticFeedback.current; val shape = RoundedCornerShape(32.dp)
    @Composable fun Field(m: Modifier) {
        val press = remember { MutableInteractionSource() }; val down by press.collectIsPressedAsState()
        Row(m.height(46.dp).clip(CircleShape).background(if (dark) Color(if (down) 0x40000000 else 0x66000000) else Color(if (down) 0x24000000 else 0x12000000))
            .drawBehind { val at = load(); if (at < 1f) drawRect(ink.ink.copy(alpha = 0.14f), size = size.copy(width = size.width * at)) }
            .combinedClickable(press, null, role = Role.Button, onLongClick = { haptic.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.LongPress); hold.open = true }, onClick = search)
            .semantics { contentDescription = if (host == null) "Search or enter address" else "Search or enter address. On $host" }, verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.width(52.dp), Alignment.Center) { Icon(I.Rounded.Search, null, Modifier.size(22.dp), tint = ink.ink) }
            Text(host ?: "Search or enter address", Modifier.weight(1f).clearAndSetSemantics { }, color = if (host == null) quiet else ink.ink, style = MaterialTheme.typography.bodyLarge, textAlign = TextAlign.Center, maxLines = 1, overflow = TextOverflow.Ellipsis)
            // The same eyes as in the search box: shut is private. A tap searches on the other side.
            Box(Modifier.size(52.dp, 46.dp).clip(CircleShape).toggleable(private, role = Role.Switch) { if (it && !b.multiProfile) b.say("Private tabs need a newer Android System WebView") else { b.diving = null; b.ui = Ui.Search(it) } }.semantics { contentDescription = "Private" }, Alignment.Center) { Eyes(private, ink.ink, 28.dp) }
        }
    }
    Box(Modifier.panel(if (low()) 640.dp else 460.dp).graphicsLayer { alpha = if (hold.open) 0f else 1f }.glass(shape, if (dark) Color(0xB8323236) else Color(0xC7F4F4F8), 22.dp).pointerInput(Unit) { detectTapGestures { } }) {
        CompositionLocalProvider(LocalFlat provides true) {
            if (low()) Row(Modifier.padding(8.dp), verticalAlignment = Alignment.CenterVertically) { Field(Modifier.weight(1f)); Spacer(Modifier.width(4.dp)); buttons() }
            else Column(Modifier.padding(start = 9.dp, end = 9.dp, top = 9.dp, bottom = 5.dp)) {
                Field(Modifier.fillMaxWidth())
                Row(Modifier.padding(top = 4.dp).fillMaxWidth().padding(horizontal = 3.dp), Arrangement.SpaceBetween, Alignment.CenterVertically, buttons)
            }
        }
    }
}

/** A little drawing of the buttons in the look [style]. */
@Composable
fun BarStyleGlyph(style: Int) {
    val ink = LocalContentColor.current
    Canvas(Modifier.size(24.dp)) {
        val u = size.width / 24f; val pen = Stroke(1.7f * u)
        fun pill(x: Float, y: Float, w: Float, h: Float, r: Float, fill: Boolean = false) = drawRoundRect(ink, Offset(x * u, y * u), Size(w * u, h * u), CornerRadius(r * u), style = if (fill) androidx.compose.ui.graphics.drawscope.Fill else pen)
        if (style == 0) { drawCircle(ink, 2.6f * u, Offset(3.6f * u, 12f * u), style = pen); pill(8f, 9.4f, 8f, 5.2f, 2.6f); drawCircle(ink, 2.6f * u, Offset(20.4f * u, 12f * u), style = pen) }
        else { pill(2f, 4.5f, 20f, 15f, 4.6f); pill(5.2f, 7.8f, 13.6f, 4f, 2f, true); for (x in listOf(7f, 12f, 17f)) drawCircle(ink, 1.1f * u, Offset(x * u, 15.7f * u)) }
    }
}
