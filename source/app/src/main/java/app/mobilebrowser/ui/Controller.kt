package app.mobilebrowser.ui

import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.*
import androidx.compose.material.icons.Icons as I
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.*
import app.mobilebrowser.core.*
import app.mobilebrowser.web.*

fun padIcon(browse: Boolean): ImageVector = if (browse) I.Outlined.Mouse else I.Outlined.SportsEsports
fun padMode(browse: Boolean) = if (browse) "Browse" else "Gamepad"

/** A tag on the right edge while a controller is connected: a mouse while it browses, a gamepad while the page has it. A tap changes over; dragging moves it out of the way. */
@Composable
fun BoxScope.PadTag(b: Browser) {
    if (b.pads.name == null || !b.prefs.padTag || b.floating != null || b.saved.greet || b.menu || b.heldIn(b.front) != null || b.shelf == Shelf.Bookmarks) return
    val browse = b.prefs.padBrowse; val high = LocalWindowInfo.current.containerSize.height.coerceAtLeast(1); val feel = LocalHapticFeedback.current
    var at by remember { mutableFloatStateOf(b.prefs.padTagAt) }
    // Says what it is when it comes up and when it changes, and then keeps out of the way.
    var told by remember { mutableStateOf(true) }; LaunchedEffect(browse, b.pads.name) { told = true; kotlinx.coroutines.delay(2200); told = false }
    val see by animateFloatAsState(if (told) 1f else 0.62f, tween(400), label = "tag"); val shape = RoundedCornerShape(topStart = 16.dp, bottomStart = 16.dp)
    Box(Modifier.align(BiasAlignment(1f, at * 2 - 1)).graphicsLayer { alpha = see }
        .draggable(rememberDraggableState { d -> at = (at + d / high).coerceIn(0.08f, 0.92f) }, Orientation.Vertical, onDragStopped = { b.setPrefs { it.copy(padTagAt = at) } })
        .clickable(remember { androidx.compose.foundation.interaction.MutableInteractionSource() }, null, role = Role.Switch) { feel.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.ToggleOn); b.padMode(!browse) }
        .semantics { contentDescription = "Controller: ${padMode(browse)}. Switch to ${padMode(!browse)}" }.padding(start = 12.dp, top = 6.dp, bottom = 6.dp)) {
        Row(Modifier.clip(shape).background(Color(0xD91C1C20)).border(0.75.dp, Color.White.copy(alpha = 0.22f), shape).height(46.dp).padding(start = 10.dp, end = 9.dp), verticalAlignment = Alignment.CenterVertically) {
            Crossfade(browse, animationSpec = tween(180), label = "mode") { Icon(padIcon(it), null, Modifier.size(22.dp), tint = Color.White) }
            AnimatedVisibility(told, enter = expandHorizontally() + fadeIn(), exit = shrinkHorizontally() + fadeOut()) { Text(padMode(browse), Modifier.padding(start = 8.dp, end = 3.dp).clearAndSetSemantics { }, color = Color.White, style = MaterialTheme.typography.labelLarge, maxLines = 1, softWrap = false) }
        }
    }
}

@Composable
fun ControllerPage(b: Browser) {
    val p = b.prefs; fun set(f: (Prefs) -> Prefs) = b.setPrefs(f)
    Group(note = (if (p.padBrowse) "The controller moves a pointer and works the browser. Pages don't notice it." else "Pages get the controller as an ordinary gamepad (XInput), for web games.") + if (b.pads.name == null) " No controller is connected right now." else "") {
        for (m in listOf(true, false)) Line(padMode(m), if (m) "Mouse, scrolling and shortcuts" else "For games", lead = { Glyph(padIcon(m)) }, trail = { if (m == p.padBrowse) Icon(I.Outlined.Check, "In use", Modifier.size(22.dp), tint = MaterialTheme.colorScheme.primary) }) { b.padMode(m) }
    }
    Group(note = "A tag on the right edge of the screen while a controller is connected. Tap it to change the mode, or drag it up or down.") { Toggle("Show the Mode Tag", null, p.padTag) { v -> set { it.copy(padTag = v) } } }
    Group { Toggle("Hold Start + Select", "Changes the mode without touching the screen", p.padCombo) { v -> set { it.copy(padCombo = v) } } }
    Group("Sticks in Browse") {
        Pick("Left Stick", p.padLeft, padSticks) { v -> set { it.copy(padLeft = v) } }
        Pick("Right Stick", p.padRight, padSticks) { v -> set { it.copy(padRight = v) } }
        Pick("Mouse Speed", p.padPointer, padSpeeds) { v -> set { it.copy(padPointer = v) } }
        Pick("Scroll Speed", p.padScroll, padSpeeds) { v -> set { it.copy(padScroll = v) } }
    }
    Group("Buttons in Browse", "Names follow the Xbox layout. Right Click is the same as holding a finger on something.") { for (k in padButtons) Pick(k.name, p.padDoes(k.id), padActions) { v -> set { it.withPad(k.id, v) } } }
    val n = Prefs()
    if (p.padKeys.isNotEmpty() || p.padLeft != n.padLeft || p.padRight != n.padRight || p.padPointer != n.padPointer || p.padScroll != n.padScroll)
        Group { Line("Reset Controls", color = MaterialTheme.colorScheme.error) { set { it.copy(padKeys = n.padKeys, padLeft = n.padLeft, padRight = n.padRight, padPointer = n.padPointer, padScroll = n.padScroll) } } }
}
