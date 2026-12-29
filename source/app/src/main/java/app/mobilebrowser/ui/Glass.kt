package app.mobilebrowser.ui

import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.interaction.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.*
import androidx.compose.material3.Icon
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.layer.*
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.*
import kotlin.math.ceil

/** The one motion everything shares: quick to start, soft to land, no wobble. */
fun <T> glide(stiffness: Float = 340f) = spring<T>(0.94f, stiffness)

/** What the glass in the current screen looks through. Null inside sheets, which are windows of their own. */
val LocalBackdrop = staticCompositionLocalOf<GraphicsLayer?> { null }
/** How far from the left of the window that picture begins: past the tabs, when they stand beside the page. */
val LocalBackdropStart = compositionLocalOf { 0.dp }

/** Draws the content as usual and keeps a live copy for [glass]. Glass must never be drawn inside its own backdrop. */
fun Modifier.backdrop(layer: GraphicsLayer) = drawWithContent {
    // Offscreen, so the page is rendered once and every pane of glass reuses that picture. A web view asked to
    // draw itself several times a frame only keeps the part it was asked for last, and the rest goes blank.
    layer.compositingStrategy = androidx.compose.ui.graphics.layer.CompositingStrategy.Offscreen
    layer.record { this@drawWithContent.drawContent() }
    drawLayer(layer)
}

/** Colours for controls floating over something bright or something dark. */
class Ink(val dark: Boolean) {
    val ink = if (dark) Color.White else Color.Black
    val tint = if (dark) Color(0x66303033) else Color(0x73FFFFFF)
    val rim = if (dark) listOf(Color(0x40FFFFFF), Color(0x14FFFFFF)) else listOf(Color(0xE6FFFFFF), Color(0x1F000000))
}
val LocalInk = compositionLocalOf { Ink(true) }

@Composable
fun Modifier.glass(shape: Shape, tint: Color = LocalInk.current.tint, blur: Dp = 14.dp): Modifier {
    val src = LocalBackdrop.current
    val own = rememberGraphicsLayer()
    var at by remember { mutableStateOf(Offset.Zero) }
    val ink = LocalInk.current; val start = LocalBackdropStart.current
    return onGloballyPositioned { at = it.positionInRoot() }.clip(shape).drawBehind {
        if (src != null && size.minDimension >= 1f) {
            val r = blur.toPx(); val pos = at; val from = start.toPx()
            // A blur this wide looks the same worked out on a quarter-size picture, at a fraction of the effort.
            val q = if (r > 60f) 4f else 1f
            own.renderEffect = BlurEffect(r / q, r / q, TileMode.Clamp)
            own.record(size = IntSize(ceil(size.width / q).toInt(), ceil(size.height / q).toInt())) { scale(1f / q, Offset.Zero) { translate(from - pos.x, -pos.y) { drawLayer(src) } } }
            scale(q, Offset.Zero) { drawLayer(own) }
        } else drawRect(if (ink.dark) Color(0xFF2C2C2E) else Color(0xFFF4F4F6))
        drawRect(tint)
    }.border(0.75.dp, Brush.verticalGradient(ink.rim), shape)
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun GlassButton(icon: ImageVector?, label: String, modifier: Modifier = Modifier, width: Dp = 46.dp, tint: Color? = null, enabled: Boolean = true, onHold: (() -> Unit)? = null, extra: @Composable BoxScope.() -> Unit = {}, onClick: () -> Unit) {
    val ink = LocalInk.current; val flat = LocalFlat.current
    val press = remember { MutableInteractionSource() }; val down by press.collectIsPressedAsState()
    val swell by animateFloatAsState(if (down) 1.1f else 1f, spring(0.5f, 500f), label = "press")
    Box(
        modifier.graphicsLayer { scaleX = swell; scaleY = swell }.size(width, 46.dp).then(if (flat) Modifier.clip(CircleShape).background(if (down) ink.ink.copy(alpha = 0.12f) else Color.Transparent) else Modifier.glass(CircleShape, if (down) ink.tint.copy(alpha = 0.75f).compositeOver(ink.ink.copy(alpha = 0.2f)) else ink.tint))
            .combinedClickable(press, null, enabled, role = Role.Button, onLongClick = onHold, onClick = onClick).semantics { contentDescription = label },
        Alignment.Center,
    ) { extra(); if (icon != null) Icon(icon, null, Modifier.size(22.dp), tint = (tint ?: ink.ink).let { if (enabled) it else it.copy(alpha = 0.32f) }) }
}

/** Leads to another app, which shows by its own icon. */
@Composable
fun KinButton(icon: android.graphics.Bitmap, label: String, modifier: Modifier = Modifier, onClick: () -> Unit) =
    GlassButton(null, label, modifier, extra = { Image(remember(icon) { icon.asImageBitmap() }, null, Modifier.size(28.dp).clip(CircleShape)) }, onClick = onClick)

/** Lets a list melt away under a floating header or footer. */
fun Modifier.fade(top: Dp = 0.dp, bottom: Dp = 0.dp) = graphicsLayer { compositingStrategy = androidx.compose.ui.graphics.CompositingStrategy.Offscreen }.drawWithContent {
    drawContent()
    val t = top.toPx(); val b = bottom.toPx()
    if (t > 0) drawRect(Brush.verticalGradient(0f to Color.Transparent, 0.45f to Color.Black.copy(alpha = 0.12f), 1f to Color.Black, endY = t), size = size.copy(height = t), blendMode = BlendMode.DstIn)
    if (b > 0) drawRect(Brush.verticalGradient(0f to Color.Black, 0.55f to Color.Black.copy(alpha = 0.12f), 1f to Color.Transparent, startY = size.height - b, endY = size.height), Offset(0f, size.height - b), size.copy(height = b), blendMode = BlendMode.DstIn)
}

/** Lets a line of text that is too long melt away at its end instead of stopping in dots. */
fun Modifier.trail(width: Dp = 22.dp) = graphicsLayer { compositingStrategy = androidx.compose.ui.graphics.CompositingStrategy.Offscreen }.drawWithContent {
    drawContent()
    val w = width.toPx(); val rtl = layoutDirection == androidx.compose.ui.unit.LayoutDirection.Rtl
    drawRect(Brush.horizontalGradient(listOf(Color.Black, Color.Transparent), if (rtl) w else size.width - w, if (rtl) 0f else size.width), blendMode = BlendMode.DstIn)
}

/** The backdrop behind tabs and the empty home screen: slow drifting light under a faint grid of dots. */
@Composable
fun Sky(dark: Boolean, modifier: Modifier = Modifier) {
    val t by rememberInfiniteTransition(label = "sky").animateFloat(0f, 1f, infiniteRepeatable(tween(26_000, easing = LinearEasing), RepeatMode.Reverse), label = "drift")
    Canvas(modifier.fillMaxSize()) {
        fun glow(c: Color, x: Float, y: Float, r: Float) { val o = Offset(size.width * x, size.height * y); drawRect(Brush.radialGradient(listOf(c, c.copy(alpha = 0f)), o, size.height * r)) }
        if (dark) {
            drawRect(Color(0xFF0A0A0A))
            glow(Color(0x70302F1C), 0.35f + 0.4f * t, 0.38f, 0.42f); glow(Color(0x5C2B2718), 0.25f - 0.1f * t, 0.62f, 0.34f); glow(Color(0x4D3A1714), 1f - 0.2f * t, 0.98f, 0.3f)
        } else {
            drawRect(Color(0xFFBFD8F8))
            glow(Color(0xD9F3F6FF), 0.25f + 0.45f * t, 0.4f, 0.4f); glow(Color(0xCCF9DDE9), 0.9f - 0.3f * t, 0.95f, 0.45f); glow(Color(0x99DDE3FB), 0.1f + 0.2f * t, 0.75f, 0.35f)
        }
    }
    // The dots never move, so they sit in a layer of their own and are drawn once.
    Spacer(modifier.fillMaxSize().graphicsLayer { }.drawWithCache {
        val step = 13.dp.toPx(); val dot = if (dark) Color(0x12FFFFFF) else Color(0x47FFFFFF)
        val pts = ArrayList<Offset>(); var y = step / 2
        while (y < size.height) { var x = step / 2; while (x < size.width) { pts += Offset(x, y); x += step }; y += step }
        onDrawBehind { drawPoints(pts, PointMode.Points, dot, 1.6.dp.toPx(), StrokeCap.Round) }
    })
}

/** A pair of eyes that shut when [closed]. */
@Composable
fun Eyes(closed: Boolean, color: Color, width: Dp = 34.dp) {
    val shut by animateFloatAsState(if (closed) 1f else 0f, spring(0.72f, 380f), label = "eyes")
    Canvas(Modifier.size(width, width * 0.6f)) {
        val s = shut.coerceIn(0f, 1.08f); val line = size.width * 0.058f; val w = size.width * 0.385f; val mid = size.height / 2
        // Both lids meet in one soft downward curve.
        val upper = -size.height * 0.62f + size.height * 0.94f * s; val lower = size.height * 0.62f - size.height * 0.30f * s
        for (x in listOf(line / 2, size.width - w - line / 2)) {
            val eye = Path().apply { moveTo(x, mid); cubicTo(x + w * 0.12f, mid + upper, x + w * 0.88f, mid + upper, x + w, mid); cubicTo(x + w * 0.88f, mid + lower, x + w * 0.12f, mid + lower, x, mid); close() }
            if (s < 0.97f) clipPath(eye) { drawCircle(color, w * 0.24f, Offset(x + w * 0.5f, mid)) }
            drawPath(eye, color, style = Stroke(line, cap = StrokeCap.Round, join = StrokeJoin.Round))
            val lash = ((s - 0.6f) / 0.4f).coerceIn(0f, 1f)
            if (lash > 0f) for ((at, lean, drop) in listOf(Triple(0.16f, -0.07f, 0.13f), Triple(0.5f, 0f, 0.235f), Triple(0.84f, 0.07f, 0.13f))) {
                val from = Offset(x + w * at, mid + size.height * drop)
                drawLine(color, from, from + Offset(w * lean, size.height * 0.2f) * lash, line, StrokeCap.Round)
            }
        }
    }
}
