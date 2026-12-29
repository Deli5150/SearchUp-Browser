package app.mobilebrowser.ui

import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.RuntimeShader
import android.hardware.*
import android.os.Build
import android.view.HapticFeedbackConstants
import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.input.pointer.*
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.*
import kotlinx.coroutines.*
import kotlin.math.*

/** The logo as one piece cut out of the screen, measured from its middle, one unit wide. */
private object Cutout {
    val face: Path
    /** The same, with a little room all around. */
    val slot: Path
    val height: Float

    init {
        fun card(turn: Float, grow: Float = 0f) = Path().apply { addRoundRect(RectF(39.5f - grow, 33f - grow, 68.5f + grow, 72f + grow), 7f + grow, 7f + grow, Path.Direction.CW); transform(Matrix().apply { setRotate(turn, 54f, 82f) }) }
        fun wide(p: Path, by: Float) = Path().also { Paint().apply { style = Paint.Style.STROKE; strokeWidth = by * 2; strokeJoin = Paint.Join.ROUND; strokeCap = Paint.Cap.ROUND }.getFillPath(p, it) }
        val front = card(0f); val sides = card(-24f).apply { op(card(24f), Path.Op.UNION); op(card(0f, 1.5f), Path.Op.DIFFERENCE) }
        val whole = card(-24f).apply { op(card(24f), Path.Op.UNION); op(front, Path.Op.UNION) }
        val glass = wide(Path().apply { addCircle(52.6f, 51f, 6f, Path.Direction.CW) }, 1.8f).apply { op(wide(Path().apply { moveTo(57f, 55.4f); lineTo(61f, 59.4f) }, 1.9f), Path.Op.UNION) }
        front.op(glass, Path.Op.DIFFERENCE); front.op(sides, Path.Op.UNION)
        slot = wide(whole, 2.6f).apply { op(whole, Path.Op.UNION) }
        val r = RectF(); whole.computeBounds(r, true); height = r.height() / r.width()
        val home = Matrix().apply { setTranslate(-r.centerX(), -r.centerY()); postScale(1 / r.width(), 1 / r.width()) }
        front.transform(home); slot.transform(home); face = front
    }
}

/** A grainy sheen. Its colors lie across the screen, so they stay put while the logo turns under them. */
private const val SHEEN = """
uniform float2 turn; uniform float2 way; uniform float hue; uniform float grain;
float noise(float2 p) { p = fract(p * float2(0.1031, 0.1030)); float3 q = float3(p.xy, p.x); q += dot(q, q.yzx + 33.33); return fract((q.x + q.y) * q.z); }
half3 tone(float h, float s, float v) { float3 k = clamp(abs(fract(h + float3(0.0, 0.6667, 0.3333)) * 6.0 - 3.0) - 1.0, 0.0, 1.0); return half3(v * mix(float3(1.0), k, s)); }
half4 main(float2 p) {
    float2 q = float2(p.x * turn.x - p.y * turn.y, p.x * turn.y + p.y * turn.x);
    float2 c = floor(p * grain);
    float a = noise(c + 71.0); float b = noise(c + 517.0);
    return half4(tone(hue + dot(q, way) + (a - 0.5) * 0.17, 0.43, 0.575 + (b - 0.5) * 0.1), 1.0);
}
"""

/** Paints the logo: the slot it was cut from, its sheen, and the light along its edge. */
private class LogoPaint {
    private val sheen = if (Build.VERSION.SDK_INT >= 33) RuntimeShader(SHEEN) else null
    private val face = Paint(Paint.ANTI_ALIAS_FLAG); private val slot = Paint(Paint.ANTI_ALIAS_FLAG)
    private val edge = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }; private val rim = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val glint = android.graphics.LinearGradient(0f, -Cutout.height / 2, 0f, Cutout.height * 0.42f, intArrayOf(0xD9FFFFFF.toInt(), 0x59FFFFFF, 0x0DFFFFFF), floatArrayOf(0f, 0.45f, 1f), android.graphics.Shader.TileMode.CLAMP)

    /** With its middle at [spot], [wide] across, turned by [angle], and lifted off the screen as far as [up] says. */
    fun DrawScope.draw(spot: Offset, wide: Float, angle: Float, up: Float, hue: Float, dark: Boolean, leanX: Float = 0f, leanY: Float = 0.6f) {
        val big = wide * (1f + 0.2f * up); val rad = Math.toRadians((angle % 360f).toDouble()); val px = 1.dp.toPx() / big
        val lie = atan2(0.5f + leanY * 0.3f, 1f + leanX * 1.6f); val wayX = -0.2f * cos(lie); val wayY = -0.2f * sin(lie)
        if (Build.VERSION.SDK_INT >= 33 && sheen != null) {
            sheen.setFloatUniform("turn", cos(rad).toFloat(), sin(rad).toFloat()); sheen.setFloatUniform("way", wayX, wayY); sheen.setFloatUniform("hue", hue - floor(hue)); sheen.setFloatUniform("grain", wide / 1.1.dp.toPx())
            face.shader = sheen
        } else {
            fun tone(x: Float) = android.graphics.Color.HSVToColor(floatArrayOf(((hue + x) - floor(hue + x)) * 360f, 0.41f, 0.57f))
            val l = hypot(wayX, wayY); val x = wayX / l * 0.5f; val y = wayY / l * 0.5f
            face.shader = android.graphics.LinearGradient(-x, -y, x, y, intArrayOf(tone(-l / 2), tone(0f), tone(l / 2)), null, android.graphics.Shader.TileMode.CLAMP).apply { setLocalMatrix(Matrix().apply { setRotate(-angle) }) }
        }
        drawIntoCanvas { canvas ->
            val n = canvas.nativeCanvas; n.save(); n.translate(spot.x, spot.y); n.rotate(angle); n.scale(big, big)
            val clear = up.coerceIn(0f, 1f)
            slot.color = if (dark) Color(0xFF14110E).copy(alpha = 0.72f + 0.2f * clear).toArgb() else Color(0xFF3C4A60).copy(alpha = 0.3f + 0.15f * clear).toArgb()
            if (clear > 0.01f) slot.setShadowLayer(26 * px, 0f, 12 * px, Color.Black.copy(alpha = (if (dark) 0.75f else 0.4f) * clear).toArgb()) else slot.clearShadowLayer()
            n.drawPath(Cutout.slot, slot)
            edge.strokeWidth = px; edge.color = if (dark) 0x24FFE2C8 else 0x80FFFFFF.toInt(); n.drawPath(Cutout.slot, edge)
            n.drawPath(Cutout.face, face)
            // Light catches the inside of the edge, most of all at the top.
            n.save(); n.clipPath(Cutout.face); rim.strokeWidth = 1.7f * px; rim.shader = glint; n.drawPath(Cutout.face, rim); n.restore()
            n.restore()
        }
    }
}

/**
 * Something to play with while no tab is open: the logo lies in the middle, to be picked up and carried around, or set
 * spinning with a swipe beside it. Its colors move as the phone is tilted. [tap] is for touches that turn out to be neither.
 */
@Composable
fun BoxScope.Toy(dark: Boolean, tap: () -> Unit) {
    val view = LocalView.current; val density = LocalDensity.current; val scope = rememberCoroutineScope(); val act by rememberUpdatedState(tap)
    var size by remember { mutableStateOf(IntSize.Zero) }
    val wide = minOf(size.width / 3f, with(density) { 170.dp.toPx() }, size.height / 3f); val middle = Offset(size.width / 2f, size.height / 2f)
    var at by remember { mutableStateOf(Offset.Zero) }; var angle by remember { mutableFloatStateOf(0f) }; var held by remember { mutableStateOf(false) }
    val lift = animateFloatAsState(if (held) 1f else 0f, spring(0.62f, 420f), label = "lift")
    val moves = remember { arrayOfNulls<Job>(2) }
    /** Turns by the second, in degrees, while it spins by itself. */
    val pace = remember { floatArrayOf(0f) }; val ticked = remember { longArrayOf(0) }

    fun buzz(kind: Int) { view.performHapticFeedback(kind) }
    /** Clicks past every twelfth of a turn, like a wheel, but never so fast that it blurs into nothing. */
    fun turn(to: Float) {
        val step = floor(to / 30f) != floor(angle / 30f); angle = to; val now = android.os.SystemClock.uptimeMillis()
        if (step && now - ticked[0] >= 40) { ticked[0] = now; buzz(HapticFeedbackConstants.CLOCK_TICK) }
    }
    /** Lets it run out, and come to rest the right way up. */
    fun spin(v: Float) {
        moves[1]?.cancel(); moves[1] = scope.launch {
            var w = v.coerceIn(-2600f, 2600f); var last = withFrameNanos { it }
            while (abs(w) > 200f) withFrameNanos { val dt = ((it - last) / 1e9f).coerceAtMost(0.05f); last = it; w *= exp(-0.42f * dt); pace[0] = w; turn(angle + w * dt) }
            pace[0] = 0f
            val up = (angle + w * 0.5f).let { round(it / 360f) * 360f }
            animate(angle, up, w, spring(0.72f, 20f, 0.05f)) { x, _ -> turn(x) }
            angle = 0f
        }
    }

    // Leaning the phone moves the colors. Nobody has to be asked for this.
    val lean = remember { floatArrayOf(0f, 0f) }; val context = LocalContext.current; val here = LocalWindowInfo.current.isWindowFocused
    DisposableEffect(here) {
        val m = context.getSystemService(SensorManager::class.java); val s = m?.getDefaultSensor(Sensor.TYPE_GRAVITY) ?: m?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
        val l = object : SensorEventListener {
            override fun onSensorChanged(e: SensorEvent) { lean[0] += (e.values[0] / 9.81f - lean[0]) * 0.18f; lean[1] += (e.values[1] / 9.81f - lean[1]) * 0.18f }
            override fun onAccuracyChanged(s: Sensor?, a: Int) {}
        }
        if (here && s != null) m.registerListener(l, s, SensorManager.SENSOR_DELAY_GAME)
        onDispose { m?.unregisterListener(l) }
    }
    val drift = rememberInfiniteTransition(label = "sheen").animateFloat(0f, 1f, infiniteRepeatable(tween(48_000, easing = LinearEasing)), label = "sheen")

    val paint = remember { LogoPaint() }

    Box(Modifier.matchParentSize().onSizeChanged { size = it }.pointerInput(Unit) {
        awaitEachGesture {
            val d = awaitFirstDown(); val w = minOf(this.size.width / 3f, 170.dp.toPx(), this.size.height / 3f); val mid = Offset(this.size.width / 2f, this.size.height / 2f); val from = at
            val speed = VelocityTracker(); speed.addPosition(d.uptimeMillis, d.position)
            if ((d.position - mid - from).getDistance() < w * 0.56f) {
                // Taking hold slows a spin down; it winds down from there.
                d.consume(); held = true; moves[0]?.cancel(); buzz(HapticFeedbackConstants.CONTEXT_CLICK)
                if (angle != 0f) spin(pace[0].coerceIn(-250f, 250f))
                while (true) { val c = awaitPointerEvent().changes.firstOrNull { it.id == d.id } ?: break; speed.addPosition(c.uptimeMillis, c.position); at = from + (c.position - d.position); c.consume(); if (!c.pressed) break }
                held = false; val v = speed.calculateVelocity()
                moves[0] = scope.launch { launch { delay(170); buzz(HapticFeedbackConstants.CLOCK_TICK) }; animate(Offset.VectorConverter, at, Offset.Zero, Offset(v.x, v.y) * 0.6f, spring(0.74f, 210f, Offset(0.5f, 0.5f))) { x, _ -> at = x } }
            } else {
                var turning = false; var last = d.position; var up = false
                while (true) {
                    val c = awaitPointerEvent().changes.firstOrNull { it.id == d.id } ?: break
                    if (c.isConsumed) break
                    speed.addPosition(c.uptimeMillis, c.position)
                    if (!turning && (c.position - d.position).getDistance() > viewConfiguration.touchSlop) { turning = true; moves[1]?.cancel(); last = c.position }
                    if (turning) { turn(angle + around(last - mid, c.position - last, w)); last = c.position; c.consume() }
                    if (!c.pressed) { up = true; break }
                }
                // Swiping again the same way adds to the spin there was.
                if (turning) { val v = speed.calculateVelocity(); val new = around(last - mid, Offset(v.x, v.y), w); spin(if (new * pace[0] > 0) new + pace[0] * 0.6f else new) }
                else if (up) act()
            }
        }
    }) {
        Canvas(Modifier.matchParentSize().semantics { contentDescription = "SearchUP logo. Drag it around, or swipe beside it to spin it" }) {
            if (wide <= 0f) return@Canvas
            // Where it is, how the phone leans and the time all shift the colors.
            val hue = 0.40f + drift.value + lean[0] * 0.55f + (lean[1] - 0.6f) * 0.5f - at.x / size.width * 0.35f - at.y / size.height * 0.55f
            with(paint) { draw(middle + at, wide, angle, lift.value, hue, dark, lean[0], lean[1]) }
        }
    }
}

/** How far something moving by [d] at [r] from the middle goes around it, in degrees. Close to the middle counts as at its rim. */
private fun around(r: Offset, d: Offset, wide: Float): Float { val far = maxOf(r.getDistance(), wide * 0.55f); return Math.toDegrees(((r.x * d.y - r.y * d.x) / (far * far)).toDouble()).toFloat() }
