package app.mobilebrowser.ui

import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.*
import androidx.compose.ui.platform.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import app.mobilebrowser.core.*
import app.mobilebrowser.web.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.drop
import kotlin.math.*

private fun mix(a: Float, z: Float, t: Float) = a + (z - a) * t
private fun ease(t: Float): Float { val x = t.coerceIn(0f, 1f); return x * x * (3 - 2 * x) }

/** Where the row stands. Only [goal], a whole card, may be read while composing: [value] changes on every frame. */
@Stable
private class Reel(start: Float) {
    var value by mutableFloatStateOf(start); var goal by mutableFloatStateOf(start); private set
    var moving by mutableStateOf(false); private set
    var touched = false; private set
    private var job: Job? = null
    fun put(x: Float) { job?.cancel(); moving = false; value = x; goal = x }
    fun grab() { job?.cancel(); moving = false; touched = true }
    fun go(scope: CoroutineScope, to: Float, spec: AnimationSpec<Float>, speed: Float = 0f) {
        job?.cancel(); goal = to; moving = true
        job = scope.launch { animate(value, to, speed, spec) { x, _ -> value = x }; moving = false; touched = false }
    }
}
private class Hand { var raw = 0f; var from = 0f }

/** Lets the row linger on each card and hurry through the space between two. */
private fun notched(x: Float): Float { val n = floor(x); val f = x - n; return n + mix(f, ease(f), 0.5f) }
private fun unnotched(y: Float): Float { var a = floor(y); var z = a + 1; repeat(14) { val m = (a + z) / 2; if (notched(m) < y) a = m else z = m }; return (a + z) / 2 }

/**
 * Open tabs as tall cards in a row. The one in front stands in the middle, those before it tuck in behind its left edge and those
 * after it wait on the right. Flick sideways to go through them, tap one to open it, throw it upwards to close it.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun Deck(b: Browser, list: List<Tab>, leaving: Boolean, held: (Tab) -> Unit) = BoxWithConstraints(Modifier.fillMaxSize().clipToBounds()) {
    val w = constraints.maxWidth.toFloat(); val h = constraints.maxHeight.toFloat(); val status = WindowInsets.statusBars.getTop(LocalDensity.current).toFloat()
    val tall = h * 0.59f; val aside = if (tabsBeside(b)) with(LocalDensity.current) { SIDE.toPx() } else 0f
    // Cards are shaped like the page: upright on a phone, broader where the page is.
    val wide = minOf(w * 0.7f, tall * maxOf(0.62f, (w - aside) / (h - status))); val step = wide * 1.004f; val rest = (w - wide) / 2
    val scope = rememberCoroutineScope(); val density = LocalDensity.current
    fun home() = list.indexOfFirst { it.id == b.currentId }.let { if (it < 0) list.lastIndex else it }.toFloat()
    /** Which card is in front, in whole and part cards. */
    val at = remember { Reel(home()) }
    /** 0 while the front card fills the screen as the page itself, 1 once it is a card. */
    val out = remember { Animatable(if (b.rising) 0f else 1f) }
    /** The room a closed card leaves behind, as it shuts. */
    val gap = remember { Animatable(0f) }; var gapAt by remember { mutableIntStateOf(0) }
    LaunchedEffect(leaving) {
        if (leaving) { if (list.any { it.id == b.diving }) { at.go(scope, home(), tween(230)); out.animateTo(0f, tween(270, easing = FastOutSlowInEasing)) } }
        else { if (b.rising) { b.rising = false; at.put(home()); out.snapTo(0f); repeat(2) { withFrameNanos { } } }; out.animateTo(1f, glide(260f)) }
    }
    // Tabs can arrive while the row is up. Whichever card is in front stays in front.
    val ids = remember { arrayOf(list.map { it.id }) }
    remember(list) {
        val now = list.map { it.id }; val old = ids[0]; ids[0] = now
        if (now.size > old.size) old.getOrNull(at.goal.roundToInt())?.let(now::indexOf)?.takeIf { it >= 0 && it != at.goal.roundToInt() }?.let { at.put(it.toFloat()) }
    }
    LaunchedEffect(list.size) { if (at.goal > list.lastIndex) at.go(scope, list.lastIndex.coerceAtLeast(0).toFloat(), glide()) }
    val haptic = LocalHapticFeedback.current
    LaunchedEffect(Unit) { snapshotFlow { at.value.roundToInt() }.drop(1).collect { if (at.touched) haptic.performHapticFeedback(HapticFeedbackType.SegmentFrequentTick) } }
    /** How far the finger goes for one card. Less than a card's width, so going through them is quick. */
    val stride = minOf(w, wide * 1.5f) * 0.42f
    val hand = remember { Hand() }
    val drag = rememberDraggableState { dx ->
        val beyond = hand.raw < 0f && dx > 0 || hand.raw > list.lastIndex && dx < 0
        hand.raw -= dx / stride * if (beyond) 0.25f else 1f; at.value = notched(hand.raw)
    }
    fun distance(i: Int) = i - at.value + if (i >= gapAt) gap.value else 0f
    fun left(d: Float) = if (d >= 0) rest + step * d else rest - wide * 0.19f * ease(-d) - wide * 0.012f * (-d - 1).coerceIn(0f, 3f)
    fun size(d: Float) = if (d >= 0) 1f + 0.035f * d.coerceAtMost(1.5f) else 1f - 0.026f * ease(-d) - 0.02f * (-d - 1).coerceIn(0f, 3f)
    fun shut(i: Int, t: Tab) { scope.launch { if (i < list.lastIndex) { gapAt = i; gap.snapTo(1f) }; b.close(t.id); gap.animateTo(0f, glide()) } }

    val near by remember(list) { derivedStateOf { val c = at.value.roundToInt(); (c - 3).coerceAtLeast(0)..(c + 3).coerceAtMost(list.lastIndex) } }
    Box(Modifier.fillMaxSize().draggable(drag, Orientation.Horizontal, startDragImmediately = at.moving, onDragStarted = { at.grab(); hand.from = at.goal; hand.raw = unnotched(at.value) }, onDragStopped = { v ->
        // Always ends on a card: a flick takes at least one, a hard one several, and a slow drag has to get a third of the way.
        val gone = hand.raw - hand.from; val fast = -v / stride; val flick = abs(v) > with(density) { 260.dp.toPx() }
        val way = if (flick) sign(fast) else sign(gone); val far = gone + if (flick) fast * 0.13f else 0f
        val cards = if (flick && far * way <= 0f) 0f else maxOf(floor(abs(far) + 0.66f), if (flick) 1f else 0f)
        at.go(scope, (hand.from + way * cards).coerceIn(0f, list.lastIndex.coerceAtLeast(0).toFloat()), spring(0.92f, 480f), fast.coerceIn(-14f, 14f))
    })) {
        for (i in near) { val t = list.getOrNull(i) ?: continue; key(t.id) {
            val front = if (leaving && b.diving != null) t.id == b.diving else i == at.goal.roundToInt()
            val lift = remember { Animatable(0f) }; val shot = b.shots[t.id]; val image = remember(shot) { shot?.asImageBitmap() }; val edge = remember(shot) { shot?.let { Color(it.getPixel(0, 0)) } }
            val c = MaterialTheme.colorScheme
            Box(Modifier.layout { m, _ ->
                val z = if (front) out.value else 1f
                val p = m.measure(Constraints.fixed(mix(w - aside, wide, z).roundToInt(), mix(h, tall, z).roundToInt())); layout(p.width, p.height) { p.place(0, 0) }
            }.graphicsLayer {
                val d = distance(i); val s = size(d); val z = out.value; val k = mix((w - aside) / wide, 1f, z); val x = left(d) + wide / 2
                // The rest of the row grows along with the front card, as if seen from closer by.
                val cx = if (front) mix((w + aside) / 2, x, z) else w / 2 + (x - w / 2) * k
                translationX = cx - this.size.width / 2; translationY = h / 2 - this.size.height / 2 + lift.value
                val scale = if (front) mix(1f, s, z) else s * k; scaleX = scale; scaleY = scale
                alpha = (1f + lift.value / (h * 0.75f)).coerceIn(0f, 1f)
            }) {
                Row(Modifier.graphicsLayer { translationY = -34.dp.toPx(); alpha = ease(out.value * 2 - 1); compositingStrategy = CompositingStrategy.Offscreen }.drawWithContent {
                    drawContent()
                    // The next card covers this title as well as this page.
                    val d = distance(i); val cut = if (i < list.lastIndex) left(distance(i + 1)) - left(d) else this.size.width
                    if (cut < this.size.width) drawRect(Brush.horizontalGradient(listOf(Color.Black, Color.Transparent), cut - 26.dp.toPx(), cut), blendMode = BlendMode.DstIn)
                }.fillMaxWidth().height(24.dp).padding(horizontal = 18.dp).clearAndSetSemantics { }, Arrangement.spacedBy(9.dp), Alignment.CenterVertically) {
                    SiteIcon(hostOf(t.url), 18.dp); Text(t.label, maxLines = 1, softWrap = false, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold, color = c.onBackground)
                }
                Box(Modifier.fillMaxSize().graphicsLayer { val z = if (front) out.value else 1f; shape = RoundedCornerShape(26.dp * z); clip = true; shadowElevation = 14.dp.toPx() * z }.background(c.surface)
                    .draggable(rememberDraggableState { dy -> scope.launch { lift.snapTo((lift.value + dy * if (lift.value > 0) 0.25f else 1f).coerceAtMost(40f)) } }, Orientation.Vertical, onDragStopped = { v ->
                        scope.launch { if (lift.value < -tall * 0.28f && v < 500f || v < -1400f && lift.value < 0) { lift.animateTo(-h * 0.8f, tween(190)); shut(i, t) } else lift.animateTo(0f, glide()) }
                    })
                    .combinedClickable(remember { MutableInteractionSource() }, null, onLongClick = { held(t) }) { if (!leaving) { b.diving = t.id; b.select(t.id) } }
                    .semantics {
                        contentDescription = t.label; selected = t.id == b.currentId
                        customActions = listOf(CustomAccessibilityAction("Close tab") { shut(i, t); true }, CustomAccessibilityAction("Next tab") { at.go(scope, (i + 1).coerceAtMost(list.lastIndex).toFloat(), glide()); true }, CustomAccessibilityAction("Previous tab") { at.go(scope, (i - 1).coerceAtLeast(0).toFloat(), glide()); true })
                    }
                    .drawWithContent {
                        if (image != null && edge != null) {
                            // As the page itself it starts below the status bar; as a card it needs no such room.
                            val top = if (front) status * (1 - out.value) else 0f
                            drawRect(edge)
                            // Taken before the phone was turned or folded, the picture may be too low for its card. As a card it fills it all the same.
                            val fit = this.size.width / image.width; val k = mix(fit, maxOf(fit, this.size.height / image.height), if (front) out.value else 1f); val across = image.width * k
                            drawImage(image, dstOffset = IntOffset(((this.size.width - across) / 2).roundToInt(), top.roundToInt()), dstSize = IntSize(across.roundToInt(), (image.height * k).roundToInt()), filterQuality = FilterQuality.Medium)
                        }
                        drawContent()
                        val back = ease(-distance(i)); if (back > 0f) drawRect(Color.Black.copy(alpha = 0.16f * back))
                    }, Alignment.Center) { if (image == null) SiteIcon(hostOf(t.url), 44.dp) }
            }
        } }
    }
}
