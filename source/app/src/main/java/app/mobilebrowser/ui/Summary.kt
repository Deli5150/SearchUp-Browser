package app.mobilebrowser.ui

import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import android.graphics.RenderEffect
import android.graphics.RuntimeShader
import android.os.Build
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.*
import androidx.compose.material.icons.Icons as I
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.focus.*
import androidx.compose.ui.platform.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.*
import androidx.compose.ui.unit.*
import app.mobilebrowser.core.*
import app.mobilebrowser.web.*
import kotlin.math.*
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/** Pinches the picture in at the waist and splits its colours a little, as if seen through thick glass. */
private const val FOLD = """
uniform shader src; uniform float2 from; uniform float2 size; uniform float k;
half4 at(float2 c) { return abs(c.x) > 0.5 || abs(c.y) > 0.5 ? half4(0) : src.eval(from + (c + 0.5) * size); }
half4 main(float2 p) {
    float2 c = (p - from) / size - 0.5;
    float2 s = float2(c.x * (1.0 + k * 0.42 * (1.0 - 4.0 * c.y * c.y)), c.y * (1.0 + k * 0.07 * (1.0 - 4.0 * c.x * c.x)));
    float d = k * 0.008 * (0.4 + abs(c.y) * 1.6);
    half4 m = at(s); half4 a = at(s - float2(0, d)); half4 b = at(s + float2(0, d));
    return m.a == 0 ? m : half4(a.a > 0 ? a.r : m.r, m.g, b.a > 0 ? b.b : m.b, m.a);
}"""

/**
 * Draws [x] towards a goal that may change at any moment, without ever losing its speed: a finger's lead, its letting go
 * and the landing are all one motion. A late frame slows it down for an instant rather than making it skip ahead.
 */
private suspend fun carry(x: MutableFloatState, goal: () -> Float, pace: () -> Float, step: (Float) -> Unit) {
    val slow = currentCoroutineContext()[MotionDurationScale]?.scaleFactor ?: 1f
    var speed = 0f; var last = 0L
    while (true) {
        withFrameNanos { now ->
            val dt = if (last == 0L) 0f else ((now - last) / 1e9f).coerceAtMost(0.025f); last = now
            val to = goal(); val p = pace(); val off = x.floatValue - to
            if (slow == 0f) x.floatValue = to else {
                val k = (speed + p * off) * dt / slow; val e = exp(-p * dt / slow)
                x.floatValue = to + (off + k) * e; speed = (speed - p * k) * e
            }
            step(x.floatValue)
        }
        val to = goal()
        if (abs(x.floatValue - to) < 0.0004f && abs(speed) < 0.01f) { x.floatValue = to; speed = 0f; last = 0L; snapshotFlow { goal() }.first { it != to } }
    }
}

/** Text rises into place as it turns up, one part after the other. */
@Composable
private fun Modifier.arrive(i: Int): Modifier {
    val a = remember { Animatable(0f) }
    LaunchedEffect(Unit) { a.animateTo(1f, tween(320, i.coerceAtMost(8) * 45, LinearOutSlowInEasing)) }
    // Nothing in a paragraph overlaps, so it can fade letter by letter instead of as a picture of its own.
    return graphicsLayer { compositingStrategy = CompositingStrategy.ModulateAlpha; alpha = a.value; translationY = 14.dp.toPx() * (1f - a.value) }
}

/** One question and what the page has to say about it. */
@Composable
private fun Asked(q: Question, show: (String) -> Unit) {
    val c = MaterialTheme.colorScheme
    Column(Modifier.arrive(0).fillMaxWidth().padding(top = 16.dp)) {
        Text(q.text, Modifier.align(Alignment.End).padding(start = 44.dp).clip(RoundedCornerShape(20.dp, 20.dp, 6.dp, 20.dp)).background(c.primary).padding(horizontal = 15.dp, vertical = 9.dp), style = MaterialTheme.typography.bodyLarge, color = c.onPrimary)
        Column(Modifier.fillMaxWidth().padding(top = 12.dp).semantics { liveRegion = LiveRegionMode.Polite }) {
            if (q.answer.isEmpty()) Row(verticalAlignment = Alignment.CenterVertically) { CircularProgressIndicator(Modifier.padding(end = 12.dp).size(16.dp), c.onSurfaceVariant, 2.dp); Text("Looking through the page\u2026", color = c.onSurfaceVariant, style = MaterialTheme.typography.bodyLarge) }
            else if (q.byModel || !q.found) Text(q.answer, style = MaterialTheme.typography.bodyLarge, color = if (q.byModel) c.onBackground else c.onSurfaceVariant)
            else for (x in q.answer.split("\n\n")) Row(Modifier.padding(bottom = 6.dp).clip(RoundedCornerShape(12.dp)).clickable(onClickLabel = "Show on the page") { show(x) }.height(IntrinsicSize.Min).padding(vertical = 4.dp)) {
                Box(Modifier.width(3.dp).fillMaxHeight().clip(CircleShape).background(c.primary.copy(alpha = 0.6f))); Text(x, Modifier.padding(start = 12.dp), style = MaterialTheme.typography.bodyLarge)
            }
            if (q.done && q.found) Text(if (q.byModel) "Written by ${q.writer?.name}, ${q.writer?.sentTo?.let { "from $it" } ?: "on this phone"}. AI can make mistakes." else "Quoted from the page. Tap to see it there.", Modifier.padding(top = 5.dp), style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant)
        }
    }
}

@Composable
private fun AskField(s: Summary, typing: Boolean, modifier: Modifier, ask: (String) -> Unit) {
    val c = MaterialTheme.colorScheme; val dark = LocalInk.current.dark; var t by remember(s) { mutableStateOf("") }; val focus = remember { FocusRequester() }; val keys = LocalSoftwareKeyboardController.current; val away = LocalFocusManager.current
    LaunchedEffect(s.asking) { if (s.asking) { s.asking = false; runCatching { focus.requestFocus() }; keys?.show() } }
    // Putting the keyboard away also takes the cursor out. With real keys the cursor stays, ready for the next question; it would only jump to some button.
    val modes = LocalInputModeManager.current
    var had by remember { mutableStateOf(false) }; LaunchedEffect(typing) { if (typing) had = true else if (had) { had = false; if (modes.inputMode == androidx.compose.ui.input.InputMode.Touch) away.clearFocus() } }
    fun send() { if (t.isNotBlank()) { ask(t); t = ""; keys?.hide() } }
    Row(modifier.heightIn(min = 50.dp).shadow(10.dp, RoundedCornerShape(25.dp)).clip(RoundedCornerShape(25.dp)).background(if (dark) Color(0xFF3A3A3D) else Color.White).border(0.75.dp, c.outlineVariant, RoundedCornerShape(25.dp)).padding(start = 18.dp, end = 5.dp), verticalAlignment = Alignment.CenterVertically) {
        PlainField(t, { t = it.replace('\n', ' ') }, "Ask about this page", Modifier.weight(1f).padding(vertical = 12.dp).focusRequester(focus), androidx.compose.foundation.text.KeyboardOptions(capitalization = androidx.compose.ui.text.input.KeyboardCapitalization.Sentences, imeAction = androidx.compose.ui.text.input.ImeAction.Send)) { send() }
        val on = t.isNotBlank()
        Box(Modifier.padding(start = 6.dp).size(40.dp).clip(CircleShape).background(if (on) c.primary else c.onBackground.copy(alpha = 0.08f)).clickable(on, role = Role.Button) { send() }, Alignment.Center) { Icon(I.Rounded.ArrowUpward, "Ask", Modifier.size(21.dp), tint = if (on) c.onPrimary else c.onSurfaceVariant) }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SummaryView(b: Browser, p: Page, s: Summary) {
    val c = MaterialTheme.colorScheme; val dark = LocalInk.current.dark
    // How far the page has folded: 0 fills the screen, 1 is the thumbnail. It changes on every frame, so it is only ever
    // read while placing and drawing, never while composing.
    val fold = remember(s) { mutableFloatStateOf(0f) }
    // The text is laid out once the page has all but landed, when a slow frame can't be seen.
    var landed by remember(s) { mutableStateOf(false) }
    LaunchedEffect(s) {
        carry(fold, { when { s.leaving -> -0.01f; s.open -> 1f; else -> s.pull * 0.6f } }, { when { s.leaving -> 13f; s.open -> 8.5f; else -> 45f } }) { x ->
            if (s.open && x > 0.97f) landed = true
            if (s.leaving && x <= 0f) { fold.floatValue = 0f; if (b.summary === s) b.summary = null }
        }
    }
    val keys = LocalSoftwareKeyboardController.current
    LaunchedEffect(s.leaving) { if (s.leaving) { keys?.hide(); s.job?.cancel(); s.work.cancel() } }
    val shader = remember { if (Build.VERSION.SDK_INT >= 33) RuntimeShader(FOLD) else null }
    val typing = WindowInsets.isImeVisible; val scroll = rememberScrollState()
    BoxWithConstraints(Modifier.fillMaxSize().then(if (s.open) Modifier.pointerInput(Unit) { detectTapGestures { } } else Modifier)) {
        val d = LocalDensity.current; val w = constraints.maxWidth.toFloat(); val h = constraints.maxHeight.toFloat()
        val status = WindowInsets.statusBars.getTop(d).toFloat()
        // Solid almost at once: the page covers it, and the real page mustn't show through behind its own copy.
        Box(Modifier.matchParentSize().graphicsLayer { alpha = (fold.floatValue * 18f).coerceIn(0f, 1f) }.glass(RectangleShape, if (dark) Color(0xD0343436) else Color(0xC4F1F1F5), 44.dp))
        // Content waits until the page has nearly landed.
        val thumbW = with(d) { 98.dp.toPx() }; val thumbH = with(d) { 122.dp.toPx() }; val side = maxOf(0.dp, (maxWidth - 700.dp) / 2); val left = with(d) { (side + 18.dp).toPx() }; val top = status + with(d) { 56.dp.toPx() }
        Column(Modifier.fillMaxSize().graphicsLayer { compositingStrategy = CompositingStrategy.ModulateAlpha; alpha = ((fold.floatValue - 0.8f) / 0.15f).coerceIn(0f, 1f) }.statusBarsPadding().padding(horizontal = side)) {
            Text("Summary", Modifier.fillMaxWidth().padding(vertical = 16.dp).semantics { heading() }, textAlign = TextAlign.Center, style = MaterialTheme.typography.titleMedium)
            Column(Modifier.height(130.dp).padding(start = 130.dp, end = 20.dp), Arrangement.Center) {
                Text(s.title, maxLines = 3, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleMedium)
                Text(s.host, Modifier.padding(top = 3.dp), style = MaterialTheme.typography.bodyMedium, color = c.onSurfaceVariant)
            }
            fun show(from: String) { s.leaving = true; p.view.findAllAsync(from.take(60)); p.view.postDelayed({ p.view.clearMatches() }, 6000) }
            // Follows an answer as it is written, until a finger says otherwise.
            LaunchedEffect(s.talk.size) { if (s.talk.isNotEmpty()) { val stop = launch { scroll.interactionSource.interactions.first { it is androidx.compose.foundation.interaction.DragInteraction.Start } }
                val go = launch { snapshotFlow { scroll.maxValue }.collectLatest { scroll.animateScrollTo(it, glide(260f)) } }; stop.join(); go.cancel() } }
            if (landed) Column(Modifier.weight(1f).imePadding().fade(top = 14.dp, bottom = if (typing) 74.dp else 142.dp).verticalScroll(scroll).padding(start = 18.dp, end = 18.dp, top = 12.dp)) {
                val lastWritten = s.byModel && s.status != null
                s.parts.forEachIndexed { i, x -> Column(Modifier.arrive(i).fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable(onClickLabel = "Show on the page") {
                    val from = sourceOf(x.text, s.text)
                    if (from == null) b.say("Couldn't find that on the page") else show(from)
                }.padding(bottom = 16.dp)) {
                    if (x.head != null) Text(x.head, Modifier.padding(bottom = 2.dp), style = MaterialTheme.typography.titleMedium)
                    Text(x.text, style = MaterialTheme.typography.bodyLarge, fontSize = if (x.lead) 18.sp else 16.sp, lineHeight = if (x.lead) 25.sp else 22.sp, color = if (x.lead) c.onBackground else c.onBackground.copy(alpha = 0.82f))
                } }
                s.status?.let { Row(Modifier.arrive(0).padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (lastWritten || it.endsWith("…")) CircularProgressIndicator(Modifier.padding(end = 12.dp).size(16.dp), c.onSurfaceVariant, 2.dp)
                    Text(it, color = c.onSurfaceVariant, style = MaterialTheme.typography.bodyLarge)
                } }
                if (s.parts.isNotEmpty()) Column(Modifier.arrive(s.parts.size)) {
                    if (s.status == null) Text("Tap any part to see where it comes from.", Modifier.padding(top = 4.dp, bottom = 14.dp), style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant)
                    Text(if (s.byModel) "Written by ${s.writer?.name}, ${s.writer?.sentTo?.let { "from $it" } ?: "on this phone"}" else "Quoted from the page, on this phone", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold, color = c.onSurfaceVariant)
                    Text(if (s.byModel) "${s.writer?.sentTo?.let { "The page's text was sent to $it, with your key." } ?: "The page isn't sent anywhere."} AI can make mistakes." else "The page's most telling sentences, word for word. No AI is used.", style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant)
                }
                for (q in s.talk) key(q) { Asked(q) { from -> if (from == null) b.say("Couldn't find that on the page") else show(from) } }
                Spacer(Modifier.height(if (typing) 84.dp else 156.dp).then(if (typing) Modifier else Modifier.navigationBarsPadding()))
            }
        }
        // The page itself, on its way from filling the screen to a thumbnail.
        val page = LocalBackdrop.current
        val ph = h - status; val outline = remember { Path() }
        // Falls through the middle of the screen before settling in the corner.
        fun scale(t: Float) = 1f + (thumbW / w - 1f) * t
        fun x(t: Float) = w / 2 + (left + thumbW / 2 - w / 2) * (t * t * t) - w / 2 * scale(t)
        fun y(t: Float) = status + ph / 2 + (top + thumbH / 2 - (status + ph / 2)) * (t * t) - ph / 2 * scale(t)
        // The page is drawn at the size it is seen and bent afterwards. Bending it full size and shrinking the result is slow.
        Canvas(Modifier.fillMaxSize().graphicsLayer {
            val t = fold.floatValue; val bend = sin(PI.toFloat() * t.coerceIn(0f, 1f)).coerceAtLeast(0f)
            renderEffect = if (shader != null && bend > 0.001f && Build.VERSION.SDK_INT >= 33) {
                shader.setFloatUniform("from", x(t), y(t)); shader.setFloatUniform("size", w * scale(t), ph * scale(t)); shader.setFloatUniform("k", bend)
                RenderEffect.createRuntimeShaderEffect(shader, "src").asComposeRenderEffect()
            } else null
        }) {
            val t = fold.floatValue; val k = scale(t); val showH = (ph + (thumbH / (thumbW / w) - ph) * t) * k
            val r = 14.dp.toPx().coerceAtMost(w * k / 5) * (t * 5f).coerceIn(0f, 1f); val x0 = x(t); val y0 = y(t) + (ph * k - showH) / 2
            outline.rewind(); outline.addRoundRect(androidx.compose.ui.geometry.RoundRect(x0, y0, x0 + w * k, y0 + showH, androidx.compose.ui.geometry.CornerRadius(r, r)))
            drawContext.canvas.save(); drawContext.canvas.clipPath(outline)
            if (page != null) translate(x0, y0) { scale(k, androidx.compose.ui.geometry.Offset.Zero) { translate(0f, -status) { drawLayer(page) } } }
            drawContext.canvas.restore()
        }
        // Above the way out, and above the keyboard while something is typed.
        if (landed && !s.leaving) AskField(s, typing, Modifier.align(Alignment.BottomCenter).imePadding().then(if (typing) Modifier.padding(bottom = 10.dp) else Modifier.navigationBarsPadding().padding(bottom = 64.dp)).padding(horizontal = 14.dp).panel(620.dp)) { b.ask(s, it) }
        // Beside the way out, once there is a whole summary to keep.
        val notes = b.kin["notes"]
        if (!typing && notes != null && !p.private && "notes" in b.prefs.buttons) Box(Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 6.dp).offset(x = 83.dp).graphicsLayer { alpha = (fold.floatValue * 5f).coerceIn(0f, 1f) }) {
            AnimatedVisibility(landed && s.status == null && s.parts.isNotEmpty(), enter = scaleIn(spring(0.7f, 420f), 0.3f) + fadeIn(), exit = scaleOut(targetScale = 0.3f) + fadeOut()) { KinButton(notes, "Save to Delta Notes") { b.toNotes(s) } }
        }
        if (!typing) GlassButton(I.Rounded.Close, "Close summary", Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 6.dp).graphicsLayer { alpha = (fold.floatValue * 5f).coerceIn(0f, 1f) }, 104.dp) { s.leaving = true }
    }
}
