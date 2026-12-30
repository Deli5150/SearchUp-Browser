package app.mobilebrowser.ui

import androidx.compose.animation.core.*
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.*
import androidx.compose.ui.hapticfeedback.*
import androidx.compose.ui.input.pointer.*
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.*
import kotlinx.coroutines.*

/** Where something of the list is on screen, as laid out: what is still gliding there counts as arrived. */
class Slot(val id: String, val at: Rect)

/**
 * Picks something out of a list by holding it, and takes it to another place in the order. A finger that moves on before
 * [HOLD] is up scrolls, or swipes away, as ever. The rest of the list makes room while it is carried.
 */
class Carry(private val spots: () -> List<Slot>, private val nudge: (Float) -> Unit, private val stay: () -> Unit, private val scope: CoroutineScope, private val haptic: HapticFeedback) {
    /** What is up, or on its way back down. */
    var id by mutableStateOf<String?>(null); private set
    /** The order while carrying; null as long as nothing has changed place. */
    var order by mutableStateOf<List<String>?>(null); private set
    var ids: List<String> = emptyList(); var drop: (List<String>) -> Unit = {}; var tap: (String) -> Unit = {}; var menu: (String) -> Unit = {}
    /** For a list with folders: what one can be dropped into, what to do as something leaves its place, and where it goes instead of [drop]. */
    var holds: (String) -> Boolean = { false }; var leave: (String) -> Unit = {}; var land: ((String, String?) -> Unit)? = null
    /** The folder it would drop into now. */
    var over by mutableStateOf<String?>(null); private set
    /** How far to the side it was taken. */
    val aside get() = if (away) moved.x else 0f
    private var moved by mutableStateOf(Offset.Zero); private var from = Rect.Zero; private var away by mutableStateOf(false); private var job: Job? = null
    val pop = Animatable(0f); private val home = Animatable(0f)

    private fun up(s: Slot) {
        job?.cancel(); order = null; id = s.id; from = s.at; moved = Offset.Zero; away = false; over = null
        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
        job = scope.launch { home.snapTo(1f); pop.animateTo(1f, spring(0.5f, 700f)) }
    }
    private fun down() { job?.cancel(); job = scope.launch { launch { pop.animateTo(0f, glide()) }; home.animateTo(0f, glide()); id = null } }

    /** How far from its place in the list it is drawn. Reads the layout, so only for drawing. */
    fun shift(): Offset { val now = spots().firstOrNull { it.id == id }?.at ?: return Offset.Zero; return (from.topLeft + moved - now.topLeft) * home.value }

    private fun settle() {
        val c = from.center + moved; val all = spots(); val near = all.minByOrNull { (it.at.center - c).getDistanceSquared() } ?: return
        val l = (order ?: ids); val me = id ?: return; if (near.id == me || near.id !in l || me !in l) { over = null; return }
        if (holds(near.id)) {
            // The middle of a folder is its inside. Only past that does it change places with it.
            val d = (c.y - near.at.center.y) / near.at.height * if (l.indexOf(me) < l.indexOf(near.id)) 1 else -1
            if (d < 0.28f) { val f = near.id.takeIf { d > -0.32f }; if (f != null && over != f) haptic.performHapticFeedback(HapticFeedbackType.GestureThresholdActivate); over = f; return }
        }
        over = null
        // The list holds on to whatever is at its top, and would scroll along with it.
        stay(); order = (l - me).toMutableList().apply { add(l.indexOf(near.id), me) }
        haptic.performHapticFeedback(HapticFeedbackType.SegmentTick)
    }

    /** [skip] says which parts of an item, such as its close button, are left alone. [top] and [bottom] are where the list starts to run along. */
    suspend fun PointerInputScope.watch(skip: (Offset, Rect) -> Boolean, inset: Offset, top: Float, bottom: Float) = coroutineScope {
        awaitEachGesture {
            val first = awaitFirstDown(false, PointerEventPass.Initial); val began = first.uptimeMillis
            val s = spots().firstOrNull { it.at.translate(inset).contains(first.position) } ?: return@awaitEachGesture
            if (skip(first.position - inset, s.at)) return@awaitEachGesture
            val left = withTimeoutOrNull(HOLD) { while (true) { val e = awaitPointerEvent(PointerEventPass.Final); val c = e.changes.firstOrNull { it.id == first.id }
                if (e.changes.size > 1 || c == null || !c.pressed || (c.position - first.position).getDistance() > viewConfiguration.touchSlop) break }; true }
            if (left == true) return@awaitEachGesture
            up(s); var y = first.position.y
            // Held near an end of the list, it goes on to what is beyond.
            val run = this@coroutineScope.launch { val zone = 84.dp.toPx(); while (true) { withFrameNanos { }; if (!away) continue
                val v = when { y < top + zone -> -(top + zone - y) / zone; y > size.height - bottom - zone -> (y - size.height + bottom + zone) / zone; else -> 0f }.coerceIn(-1.4f, 1.4f)
                if (v != 0f) { nudge(v * 15.dp.toPx()); settle() } } }
            var held = false; var end = began
            try {
                while (true) {
                    val e = awaitPointerEvent(PointerEventPass.Initial); val c = e.changes.firstOrNull { it.id == first.id } ?: break
                    e.changes.forEach { it.consume() }; end = c.uptimeMillis
                    if (!c.pressed) { held = true; break }
                    y = c.position.y; val d = c.position - first.position; if (!away && d.getDistance() > viewConfiguration.touchSlop) { away = true; id?.let(leave) }
                    if (away) { moved = d; settle() }
                }
            } finally {
                run.cancel(); val me = id; val l = order
                val go = land; if (go != null) { if (away && me != null) go(me, over) } else if (l != null) drop(l)
                over = null; order = null; down()
                // Let go of in its place: a short press is still a tap, a longer one asks what to do with it.
                if (held && !away && me != null) if (end - began < viewConfiguration.longPressTimeoutMillis) tap(me) else menu(me)
            }
        }
    }
    companion object { const val HOLD = 260L }
}

@Composable
fun rememberCarry(state: LazyGridState): Carry { val scope = rememberCoroutineScope(); val h = LocalHapticFeedback.current
    return remember(state) { Carry({ state.layoutInfo.visibleItemsInfo.map { Slot(it.key.toString(), Rect(Offset(it.offset.x.toFloat(), it.offset.y.toFloat()), it.size.let { s -> androidx.compose.ui.geometry.Size(s.width.toFloat(), s.height.toFloat()) })) } },
        { state.dispatchRawDelta(it) }, { state.requestScrollToItem(state.firstVisibleItemIndex, state.firstVisibleItemScrollOffset) }, scope, h) } }

@Composable
fun rememberCarry(state: LazyListState): Carry { val scope = rememberCoroutineScope(); val h = LocalHapticFeedback.current
    return remember(state) { Carry({ val w = state.layoutInfo.viewportSize.width.toFloat(); state.layoutInfo.visibleItemsInfo.map { Slot(it.key.toString(), Rect(0f, it.offset.toFloat(), w, (it.offset + it.size).toFloat())) } },
        { state.dispatchRawDelta(it) }, { state.requestScrollToItem(state.firstVisibleItemIndex, state.firstVisibleItemScrollOffset) }, scope, h) } }

/** Goes on the list itself, which starts [start] and [top] in from its edges. */
@Composable
fun Modifier.carries(c: Carry, start: Dp, top: Dp, bottom: Dp, skip: Density.(Offset, Rect) -> Boolean): Modifier =
    pointerInput(c, start, top, bottom) { with(c) { watch({ p, r -> skip(p, r) }, Offset(start.toPx(), top.toPx()), top.toPx(), bottom.toPx()) } }

/** Goes on each item. [sideways] is how much of a move to the side it follows. */
fun Modifier.carried(c: Carry, id: String, shape: Shape, grow: Float, sideways: Float = 1f): Modifier = if (c.id != id) this else zIndex(3f).graphicsLayer {
    val o = c.shift(); val p = c.pop.value; translationX = o.x * sideways; translationY = o.y; scaleX = 1f + grow * p; scaleY = scaleX; this.shape = shape; shadowElevation = 22.dp.toPx() * p.coerceIn(0f, 1f)
}
