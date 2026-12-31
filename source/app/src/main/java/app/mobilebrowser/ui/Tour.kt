package app.mobilebrowser.ui

import android.animation.ValueAnimator
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.*
import androidx.compose.foundation.shape.*
import androidx.compose.material.icons.Icons as I
import androidx.compose.material.icons.automirrored.outlined.*
import androidx.compose.material.icons.automirrored.rounded.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.*
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.*
import androidx.compose.ui.util.lerp
import app.mobilebrowser.web.Browser
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

/** The very first launch: the tour, and then signing in to Google, for those who want to. */
@Composable
fun BoxScope.Welcome(b: Browser) {
    androidx.compose.animation.AnimatedVisibility(b.saved.greet, enter = androidx.compose.animation.EnterTransition.None, exit = androidx.compose.animation.fadeOut(tween(260))) {
        val s = b.sync; val c = MaterialTheme.colorScheme; var tour by rememberSaveable { mutableStateOf(true) }
        // Signed in, now or before the app was closed halfway through: nothing left to ask.
        LaunchedEffect(s.on, tour) { if (s.on && !tour) b.greeted() }
        BackHandler(!tour) { b.greeted() }
        Box(Modifier.fillMaxSize().background(c.background).pointerInput(Unit) { detectTapGestures { } })
        if (!tour) Column(Modifier.fillMaxSize().wrapContentWidth().widthIn(max = 560.dp).fillMaxSize().systemBarsPadding().padding(bottom = 12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text("One Last Thing", Modifier.padding(top = 26.dp, bottom = 18.dp).semantics { heading() }, style = MaterialTheme.typography.headlineMedium)
            Stage(true, synced.ms, Modifier.weight(1f)) { synced.scene(this) }
            Text("Sign in with Google?", Modifier.padding(start = 28.dp, end = 28.dp, top = 20.dp), style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center)
            Text("Your settings, bookmarks, pins and tab layout come along to every phone you use. They're kept in a private part of your own Google Drive.", Modifier.padding(start = 34.dp, end = 34.dp, top = 8.dp), style = MaterialTheme.typography.bodyMedium, color = c.onSurfaceVariant, textAlign = TextAlign.Center)
            Text(s.trouble ?: "You can also do this later in Settings.", Modifier.padding(horizontal = 34.dp, vertical = 10.dp).semantics { liveRegion = LiveRegionMode.Polite }, style = MaterialTheme.typography.bodySmall, color = if (s.trouble != null) c.error else c.onSurfaceVariant, textAlign = TextAlign.Center)
            val fix = s.remedy
            Button({ if (fix != null) s.mend() else s.connect() }, Modifier.fillMaxWidth().padding(horizontal = 16.dp).height(50.dp), enabled = !s.busy) { Text(if (s.busy) "Signing in\u2026" else if (fix != null) fix.first else if (s.trouble != null) "Try Again" else "Sign In With Google") }
            TextButton({ b.greeted() }, Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp).height(48.dp)) { Text("Not Now") }
        }
        if (tour) TourSheet("Continue") { tour = false }
    }
}

/** Shows the features one at a time, each acted out on a small phone. */
@Composable
fun TourSheet(end: String = "Start Browsing", close: () -> Unit) {
    val at = rememberPagerState { stops.size }; val scope = rememberCoroutineScope(); val c = MaterialTheme.colorScheme
    BigSheet(close, top = {
        val away = LocalClose.current
        Text(stops[at.currentPage].part, Modifier.align(Alignment.Center).semantics { heading() }, style = MaterialTheme.typography.titleMedium)
        Box(Modifier.align(Alignment.CenterEnd)) { Corner(I.Rounded.Close, "Close", tap = away) }
    }) {
        val away = LocalClose.current; val last = at.currentPage == stops.size - 1
        Column(Modifier.fillMaxSize().padding(top = 68.dp).navigationBarsPadding(), horizontalAlignment = Alignment.CenterHorizontally) {
            HorizontalPager(at, Modifier.weight(1f).fillMaxWidth(), beyondViewportPageCount = 1, key = { it }) { i ->
                val s = stops[i]
                Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
                    Stage(at.currentPage == i, s.ms, Modifier.weight(1f)) { s.scene(this) }
                    Text(s.title, Modifier.padding(start = 28.dp, end = 28.dp, top = 18.dp), style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center)
                    Text(s.how, Modifier.padding(start = 34.dp, end = 34.dp, top = 8.dp, bottom = 12.dp).heightIn(min = 62.dp), style = MaterialTheme.typography.bodyMedium, color = c.onSurfaceVariant, textAlign = TextAlign.Center)
                }
            }
            Box(Modifier.width(150.dp).height(4.dp).clip(CircleShape).background(c.outlineVariant).clearAndSetSemantics { contentDescription = "${at.currentPage + 1} of ${stops.size}" }) {
                Box(Modifier.fillMaxSize().drawBehind { drawRoundRect(c.primary, size = size.copy(width = size.width * (at.currentPage + at.currentPageOffsetFraction + 1f) / stops.size), cornerRadius = CornerRadius(size.height)) })
            }
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(top = 14.dp, bottom = 40.dp), Arrangement.spacedBy(10.dp)) {
                val first = at.currentPage == 0
                FilledTonalButton({ if (first) away() else scope.launch { at.animateScrollToPage(at.currentPage - 1) } }, Modifier.weight(1f).height(50.dp), colors = ButtonDefaults.filledTonalButtonColors(c.surfaceVariant, c.onSurface)) { Text(if (first) "Skip" else "Back") }
                Button({ if (last) away() else scope.launch { at.animateScrollToPage(at.currentPage + 1) } }, Modifier.weight(2f).height(50.dp)) { Text(if (last) end else "Next") }
            }
        }
    }
}

private class Stop(val part: String, val title: String, val how: String, val ms: Int = 4800, val scene: @Composable Play.() -> Unit)

/** What a scene is made with. [t] runs from 0 to 1 over and over and is only ever read while drawing, so nothing is composed again for a frame. */
private class Play(val clock: () -> Float, val page: Color, val card: Color, val ink: Color, val blue: Color, val dark: Boolean) {
    val bar get() = ink.copy(alpha = 0.15f)
    fun Modifier.play(f: GraphicsLayerScope.(Float) -> Unit) = graphicsLayer { f(clock()) }
    fun Modifier.show(f: (Float) -> Float) = graphicsLayer { alpha = f(clock()).coerceIn(0f, 1f) }
    /** Comes in the way it would be written. */
    fun Modifier.typed(a: Float, b: Float) = drawWithContent { val f = ((clock() - a) / (b - a)).coerceIn(0f, 1f); if (f > 0f) clipRect(right = size.width * f) { this@drawWithContent.drawContent() } }
}

/** From 0 to 1 between [a] and [b]. */
private fun up(t: Float, a: Float, b: Float) = FastOutSlowInEasing.transform(((t - a) / (b - a)).coerceIn(0f, 1f))
/** Up between [a] and [b], and back down between [c] and [d]. */
private fun hump(t: Float, a: Float, b: Float, c: Float, d: Float) = up(t, a, b) - up(t, c, d)

private const val W = 220
private const val H = 330

@Composable
private fun Stage(on: Boolean, ms: Int, modifier: Modifier, scene: @Composable Play.() -> Unit) {
    val ink = LocalInk.current; val c = MaterialTheme.colorScheme
    // Someone who switched animations off gets a still from the middle, where most of it can be seen.
    val still = remember { !ValueAnimator.areAnimatorsEnabled() }; val t = remember { Animatable(if (still) 0.6f else 0f) }
    LaunchedEffect(on) { if (!still) { t.snapTo(0f); while (on) { t.animateTo(1f, tween(ms, easing = LinearEasing)); t.snapTo(0f) } } }
    val play = remember(ink.dark) { Play({ t.value }, c.background, c.surface, ink.ink, c.primary, ink.dark) }
    BoxWithConstraints(modifier.fillMaxWidth().padding(horizontal = 16.dp).clip(RoundedCornerShape(28.dp)).clearAndSetSemantics { }, Alignment.Center) {
        Sky(ink.dark)
        val fit = minOf(maxWidth / 270.dp, maxHeight / 362.dp, 1.35f)
        Box(Modifier.requiredSize(W.dp, H.dp).graphicsLayer { scaleX = fit; scaleY = fit }) { play.scene() }
    }
}

// ---- the parts scenes are built from ----

@Composable
private fun Play.Phone(modifier: Modifier = Modifier, color: Color = page, body: @Composable BoxScope.() -> Unit) =
    Box(modifier.size(W.dp, H.dp).shadow(16.dp, RoundedCornerShape(28.dp)).clip(RoundedCornerShape(28.dp)).background(color), content = body)

@Composable
private fun Play.Bar(w: Int, modifier: Modifier = Modifier, h: Int = 6, color: Color = bar) = Box(modifier.padding(bottom = 7.dp).size(w.dp, h.dp).clip(CircleShape).background(color))

@Composable
private fun Play.Web(hue: Color = blue, modifier: Modifier = Modifier) = Column(modifier.padding(16.dp)) {
    Box(Modifier.fillMaxWidth().height(84.dp).clip(RoundedCornerShape(14.dp)).background(hue.copy(alpha = 0.5f))); Spacer(Modifier.height(12.dp))
    Bar(150, h = 10); Bar(96, h = 10); Spacer(Modifier.height(3.dp)); for (w in listOf(188, 176, 184, 120, 182, 160)) Bar(w)
}

@Composable
private fun Play.Dot(i: ImageVector, w: Int = 30, hot: Boolean = false, modifier: Modifier = Modifier) =
    Box(modifier.size(w.dp, 30.dp).clip(CircleShape).background(if (hot) blue else if (dark) Color(0xFF3A3A3E) else Color(0xFFE2E2E8)), Alignment.Center) { Icon(i, null, Modifier.size(15.dp), tint = if (hot) Color.White else ink) }

/** The floating buttons, with room on either side for one more. */
@Composable
private fun BoxScope.Foot(p: Play, modifier: Modifier = Modifier, right: @Composable () -> Unit = {}) = with(p) {
    Row(modifier.align(Alignment.BottomCenter).padding(bottom = 14.dp).height(30.dp), Arrangement.spacedBy(6.dp)) { Spacer(Modifier.width(30.dp)); Dot(I.Outlined.FilterNone); Dot(I.Rounded.Search, 62); Dot(I.Rounded.MoreHoriz); Box(Modifier.width(30.dp)) { right() } }
}

/** A fingertip at [x], [y] in the phone, seen as far as [down] says. */
@Composable
private fun Play.Finger(x: (Float) -> Float, y: (Float) -> Float, down: (Float) -> Float) = Box(Modifier.size(34.dp).play { t ->
    val d = down(t); translationX = (x(t) - 17f).dp.toPx(); translationY = (y(t) - 17f).dp.toPx(); alpha = d.coerceIn(0f, 1f); scaleX = 1.5f - 0.5f * d; scaleY = scaleX
}.clip(CircleShape).background(blue.copy(alpha = 0.38f)).border(2.dp, Color.White.copy(alpha = 0.9f), CircleShape))

@Composable
private fun Play.Words(s: String, modifier: Modifier = Modifier, size: Int = 12, color: Color = ink, bold: Boolean = false) = Text(s, modifier, color = color, fontSize = size.sp, lineHeight = (size + 4).sp, fontWeight = if (bold) FontWeight.SemiBold else FontWeight.Normal, fontFamily = Inter, maxLines = 1, softWrap = false)

@Composable
private fun Play.Row2(i: ImageVector, s: String, modifier: Modifier = Modifier, tint: Color = ink) = Row(modifier.fillMaxWidth().height(34.dp).padding(horizontal = 14.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) { Icon(i, null, Modifier.size(15.dp), tint = tint); Words(s) }

@Composable
private fun Play.Pill(modifier: Modifier = Modifier, color: Color = if (dark) Color(0xFF3A3A3E) else Color.White, body: @Composable RowScope.() -> Unit) =
    Row(modifier.shadow(8.dp, CircleShape).clip(CircleShape).background(color).height(32.dp).padding(horizontal = 13.dp), Arrangement.spacedBy(7.dp), Alignment.CenterVertically, body)

/** The search box and what is under it, as it stands over a page. */
@Composable
private fun BoxScope.Panel(p: Play, modifier: Modifier = Modifier, color: Color = p.card, field: @Composable BoxScope.() -> Unit, body: @Composable ColumnScope.() -> Unit) = with(p) {
    Column(modifier.align(Alignment.BottomCenter).fillMaxWidth().height(206.dp).shadow(18.dp, RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp)).clip(RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp)).background(color)) {
        Box(Modifier.padding(10.dp).fillMaxWidth().height(38.dp).clip(CircleShape).background(ink.copy(alpha = 0.09f)).padding(horizontal = 6.dp), Alignment.CenterStart, content = field); body()
    }
}

private val red = Color(0xFFE5342B); private val green = Color(0xFF2FB85A); private val orange = Color(0xFFF08A24); private val violet = Color(0xFF8A5CF0)

@Composable
private fun Play.Leaf(hue: Color, modifier: Modifier) = Box(modifier.size(132.dp, 198.dp).shadow(12.dp, RoundedCornerShape(20.dp)).clip(RoundedCornerShape(20.dp)).background(card).padding(11.dp)) {
    Column { Box(Modifier.fillMaxWidth().height(62.dp).clip(RoundedCornerShape(11.dp)).background(hue.copy(alpha = 0.6f))); Spacer(Modifier.height(10.dp)); Bar(92, h = 8); for (w in listOf(108, 100, 106, 64, 104, 90)) Bar(w, h = 5) }
}

// ---- the tour ----

/** Also what is shown when asking to sign in. */
private val synced = Stop("Everywhere", "The same on every phone", "Sign in with Google in Settings under Sync & Backup, and your settings, bookmarks, pins and tab layout follow you.", 5200) {
    Box(Modifier.fillMaxSize()) {
        fun a(t: Float) = hump(t, 0.14f, 0.24f, 0.92f, 1f)
        fun z(t: Float) = hump(t, 0.6f, 0.7f, 0.92f, 1f)
        Box(Modifier.align(Alignment.TopCenter).padding(top = 22.dp).size(76.dp).play { t -> val k = 1f + 0.12f * hump(t, 0.4f, 0.46f, 0.48f, 0.56f); scaleX = k; scaleY = k }.shadow(12.dp, CircleShape).clip(CircleShape).background(card), Alignment.Center) { Icon(I.Outlined.CloudSync, null, Modifier.size(36.dp), tint = blue) }
        Canvas(Modifier.fillMaxSize()) {
            val d = 1.dp.toPx(); val from = Offset(50 * d, 142 * d); val top = Offset(110 * d, 62 * d); val to = Offset(170 * d, 142 * d); val t = clock()
            for (i in 0..2) { val f = ((t - 0.24f - i * 0.025f) / 0.18f); val g = ((t - 0.44f - i * 0.025f) / 0.18f); if (f in 0f..1f) drawCircle(blue, (5 - i) * d, androidx.compose.ui.geometry.lerp(from, top, f)); if (g in 0f..1f) drawCircle(blue, (5 - i) * d, androidx.compose.ui.geometry.lerp(top, to, g)) }
        }
        @Composable fun Small(m: Modifier, on: (Float) -> Float) = Box(m.size(100.dp, 178.dp).shadow(14.dp, RoundedCornerShape(18.dp)).clip(RoundedCornerShape(18.dp)).background(page).border(3.dp, Color(0xFF2B2B30), RoundedCornerShape(18.dp)).padding(12.dp)) {
            Box(Modifier.fillMaxSize().show(on).background(page)) { }
            Column {
                Row(Modifier.fillMaxWidth().padding(bottom = 12.dp), Arrangement.SpaceBetween) { for (h in listOf(orange, green)) Box(Modifier.size(22.dp).clip(RoundedCornerShape(7.dp)).background(h.copy(alpha = 0.7f))); Box(Modifier.play { t -> val f = on(t); alpha = f; scaleX = f; scaleY = f }.size(22.dp).clip(RoundedCornerShape(7.dp)).background(violet), Alignment.Center) { Icon(I.Rounded.PushPin, null, Modifier.size(12.dp), tint = Color.White) } }
                for (i in 0..2) Row(Modifier.fillMaxWidth().padding(bottom = 10.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) { Box(Modifier.size(34.dp, 6.dp).clip(CircleShape).background(bar))
                    Canvas(Modifier.size(28.dp, 16.dp)) { val f = if (i == 1) on(clock()) else if (i == 0) 1f else 0f; drawRoundRect(androidx.compose.ui.graphics.lerp(ink.copy(alpha = 0.2f), green, f), cornerRadius = CornerRadius(size.height / 2)); drawCircle(Color.White, size.height / 2 - 2.dp.toPx(), Offset(lerp(size.height / 2, size.width - size.height / 2, f), size.height / 2)) } }
            }
        }
        Small(Modifier.align(Alignment.BottomStart), ::a); Small(Modifier.align(Alignment.BottomEnd), ::z)
        Finger({ 77f }, { 232f }, { hump(it, 0.04f, 0.1f, 0.15f, 0.21f) })
    }
}

private val stops = listOf(
    Stop("Searching", "Everything starts at the bottom", "Tap the search button, then type an address or a question. You can also hand your question to an AI.") {
        Phone {
            Web(); Foot(this@Stop)
            Panel(this@Stop, Modifier.play { t -> translationY = size.height * 1.1f * (1f - hump(t, 0.13f, 0.27f, 0.9f, 1f)) }, field = { Words("best pizza near me", Modifier.padding(start = 10.dp).typed(0.3f, 0.52f), 13) }) {
                listOf("best pizza near me", "best pizza dough recipe", "best pizza in town").forEachIndexed { i, s -> Row2(I.Rounded.Search, s, Modifier.play { t -> val a = up(t, 0.46f + i * 0.05f, 0.58f + i * 0.05f); alpha = a; translationY = (1f - a) * 14.dp.toPx() }) }
                Row2(I.Rounded.AutoAwesome, "Ask an AI", Modifier.show { up(it, 0.62f, 0.74f) }, blue)
            }
            Finger({ 110f }, { 301f }, { hump(it, 0.02f, 0.08f, 0.12f, 0.17f) })
        }
    },
    Stop("Searching", "Search inside a site", "Type a site's name, or a shortcut like yt, tap space twice, then what you're looking for. Add your own sites in Settings under Search.", 5200) {
        Phone {
            Web(red)
            Panel(this@Stop, field = {
                Words("youtube", Modifier.padding(start = 10.dp).show { 1f - up(it, 0.36f, 0.4f) + up(it, 0.99f, 1f) }.typed(0.05f, 0.22f), 13)
                Row(Modifier.play { t -> val a = hump(t, 0.36f, 0.46f, 0.93f, 1f); alpha = a; scaleX = 0.7f + 0.3f * a; scaleY = scaleX; transformOrigin = TransformOrigin(0f, 0.5f) }.clip(CircleShape).background(Color.Red).height(27.dp).padding(start = 5.dp, end = 10.dp), Arrangement.spacedBy(6.dp), Alignment.CenterVertically) {
                    Box(Modifier.size(19.dp).clip(RoundedCornerShape(5.dp)).background(Color.White), Alignment.Center) { Icon(I.Rounded.PlayArrow, null, Modifier.size(15.dp), tint = Color.Red) }; Words("YouTube", color = Color.White, bold = true)
                }
                Words("cute cats", Modifier.padding(start = 98.dp).show { 1f - up(it, 0.93f, 1f) }.typed(0.52f, 0.68f), 13)
            }) {
                for (i in 0..2) Row(Modifier.play { t -> val a = hump(t, 0.68f + i * 0.04f, 0.78f + i * 0.04f, 0.93f, 1f); alpha = a; translationY = (1f - a) * 14.dp.toPx() }.padding(start = 14.dp, bottom = 8.dp), Arrangement.spacedBy(10.dp)) { Box(Modifier.size(56.dp, 32.dp).clip(RoundedCornerShape(7.dp)).background(listOf(orange, violet, green)[i].copy(alpha = 0.6f)), Alignment.Center) { Icon(I.Rounded.PlayArrow, null, Modifier.size(16.dp), tint = Color.White) }; Column(Modifier.padding(top = 6.dp)) { Bar(110); Bar(70) } }
            }
            Row(Modifier.align(Alignment.BottomCenter).padding(bottom = 22.dp), Arrangement.spacedBy(8.dp)) { for (i in 0..1) Box(Modifier.play { t -> val a = 0.25f + i * 0.05f; alpha = hump(t, 0.22f, 0.25f, 0.38f, 0.42f); val k = 1f - 0.14f * hump(t, a, a + 0.015f, a + 0.03f, a + 0.05f); scaleX = k; scaleY = k }.size(82.dp, 28.dp).clip(RoundedCornerShape(9.dp)).background(ink.copy(alpha = 0.13f)), Alignment.Center) { Words("space", size = 11) } }
        }
    },
    Stop("Searching", "Close the eyes to go private", "Tap the eyes in the search box. Private pages stay out of your history, and their cookies go when you close the last one.") {
        val shut by remember { derivedStateOf { clock() in 0.26f..0.88f } }
        Phone {
            Web(); Box(Modifier.fillMaxSize().show { 0.75f * hump(it, 0.26f, 0.4f, 0.88f, 0.98f) }.background(Color.Black))
            @Composable fun Face(night: Boolean) = Panel(this@Stop, if (night) Modifier.show { hump(it, 0.26f, 0.4f, 0.88f, 0.98f) } else Modifier, if (night) Color(0xFF1B1B1D) else card, {
                val ink = if (night) Color.White else ink; Words("Search or enter address", Modifier.padding(start = 10.dp), 12, ink.copy(alpha = 0.5f)); Box(Modifier.align(Alignment.CenterEnd).padding(end = 6.dp)) { Eyes(shut, ink, 30.dp) }
            }) {
                if (night) Column(Modifier.fillMaxWidth().padding(top = 26.dp), horizontalAlignment = Alignment.CenterHorizontally) { Eyes(shut, Color(0xFF98989F), 54.dp); Words("You\u2019re browsing privately", Modifier.padding(top = 12.dp), 13, Color.White, true) }
                else { Row2(I.Outlined.Schedule, "Last night's recipe"); Row2(I.Outlined.Schedule, "Train times"); Row2(I.Outlined.Schedule, "Weekend weather") }
            }
            Face(false); Face(true)
            Finger({ 187f }, { 153f }, { hump(it, 0.14f, 0.2f, 0.26f, 0.32f) + hump(it, 0.78f, 0.83f, 0.88f, 0.93f) })
        }
    },
    Stop("Searching", "Swipe a recent page", "Right pins it to the top of your search box. Left deletes it from your history.", 5200) {
        Phone {
            Web()
            Panel(this@Stop, field = { Words("Search or enter address", Modifier.padding(start = 10.dp), 12, ink.copy(alpha = 0.5f)) }) {
                Row(Modifier.padding(horizontal = 12.dp).fillMaxWidth().height(32.dp), Arrangement.spacedBy(7.dp)) { for (h in listOf(orange, violet)) Box(Modifier.size(43.dp, 30.dp).clip(RoundedCornerShape(10.dp)).background(h.copy(alpha = 0.5f))); Box(Modifier.play { t -> val a = hump(t, 0.36f, 0.46f, 0.94f, 1f); alpha = a; scaleX = a; scaleY = a }.size(43.dp, 30.dp).clip(RoundedCornerShape(10.dp)).background(blue), Alignment.Center) { Icon(I.Outlined.Restaurant, null, Modifier.size(15.dp), tint = Color.White) } }
                @Composable fun Swipe(i: ImageVector, s: String, act: ImageVector, hue: Color, left: Boolean, x: (Float) -> Float, gone: (Float) -> Float) = Box(Modifier.fillMaxWidth().height(36.dp).show { 1f - gone(it) }) {
                    Box(Modifier.align(if (left) Alignment.CenterStart else Alignment.CenterEnd).padding(horizontal = 6.dp, vertical = 2.dp).size(58.dp, 32.dp).play { t -> alpha = kotlin.math.abs(x(t)) * 1.6f }.clip(RoundedCornerShape(11.dp)).background(hue), Alignment.Center) { Icon(act, null, Modifier.size(15.dp), tint = Color.White) }
                    Row2(i, s, Modifier.play { t -> translationX = x(t) * 66.dp.toPx() })
                }
                Swipe(I.Outlined.Restaurant, "Last night's recipe", I.Rounded.PushPin, blue, true, { hump(it, 0.12f, 0.28f, 0.34f, 0.42f) }, { 0f })
                Swipe(I.Outlined.Train, "Train times", I.Rounded.DeleteOutline, red, false, { -hump(it, 0.54f, 0.7f, 0.97f, 1f) }, { hump(it, 0.74f, 0.82f, 0.94f, 1f) })
                Row2(I.Outlined.Cloud, "Weekend weather", Modifier.play { t -> translationY = -36.dp.toPx() * hump(t, 0.78f, 0.88f, 0.94f, 1f) })
            }
            Finger({ if (it < 0.45f) 60f + 70f * up(it, 0.12f, 0.28f) else 160f - 70f * up(it, 0.54f, 0.7f) }, { if (it < 0.45f) 232f else 268f }, { hump(it, 0.06f, 0.11f, 0.29f, 0.34f) + hump(it, 0.48f, 0.53f, 0.71f, 0.76f) })
        }
    },
    Stop("Tabs", "Slide between tabs", "Swipe the floating buttons sideways to go to the tab before or after.") {
        Phone {
            fun at(t: Float) = up(t, 0.16f, 0.32f) + up(t, 0.42f, 0.58f) - 2f * up(t, 0.8f, 0.96f)
            listOf(blue, orange, green).forEachIndexed { i, h -> Box(Modifier.fillMaxSize().play { t -> translationX = (i - at(t)) * 232.dp.toPx() }.background(page)) { Web(h) } }
            Foot(this@Stop, Modifier.play { t -> translationX = -16.dp.toPx() * (hump(t, 0.14f, 0.22f, 0.24f, 0.34f) + hump(t, 0.4f, 0.48f, 0.5f, 0.6f)) })
            Finger({ if (it < 0.36f) 150f - 80f * up(it, 0.14f, 0.28f) else if (it < 0.7f) 150f - 80f * up(it, 0.4f, 0.54f) else 60f + 100f * up(it, 0.78f, 0.92f) }, { 301f }, { hump(it, 0.08f, 0.13f, 0.27f, 0.32f) + hump(it, 0.35f, 0.39f, 0.53f, 0.58f) + hump(it, 0.73f, 0.77f, 0.91f, 0.96f) })
        }
    },
    Stop("Tabs", "Swipe up for all your tabs", "Drag the floating buttons up and the page joins the others. Tap one to go back in.") {
        Phone(color = if (dark) Color(0xFF111113) else Color(0xFFCFE0F6)) {
            fun open(t: Float) = hump(t, 0.16f, 0.42f, 0.8f, 0.95f)
            Leaf(orange, Modifier.align(Alignment.Center).play { t -> translationX = -146.dp.toPx() - 70.dp.toPx() * (1f - open(t)); alpha = open(t) }); Leaf(green, Modifier.align(Alignment.Center).play { t -> translationX = 146.dp.toPx() + 70.dp.toPx() * (1f - open(t)); alpha = open(t) })
            Box(Modifier.fillMaxSize().play { t -> val k = lerp(1f, 0.6f, open(t)); scaleX = k; scaleY = k; shape = RoundedCornerShape(30.dp); clip = true }.background(page)) { Web() }
            Foot(this@Stop, Modifier.play { t -> alpha = 1f - open(t); translationY = -30.dp.toPx() * open(t) })
            Finger({ 110f }, { if (it < 0.6f) 301f - 130f * up(it, 0.15f, 0.38f) else 165f }, { hump(it, 0.08f, 0.14f, 0.36f, 0.43f) + hump(it, 0.7f, 0.75f, 0.8f, 0.85f) })
        }
    },
    Stop("Tabs", "Throw a tab away", "Flick a card up to close it, or swipe left in the other layouts. Changed your mind? Tap Undo.") {
        Phone(color = if (dark) Color(0xFF111113) else Color(0xFFCFE0F6)) {
            fun gone(t: Float) = hump(t, 0.16f, 0.36f, 0.74f, 0.9f)
            Leaf(orange, Modifier.align(Alignment.Center).play { t -> translationX = -146.dp.toPx() }); Leaf(green, Modifier.align(Alignment.Center).play { t -> translationX = 146.dp.toPx() * (1f - hump(t, 0.32f, 0.46f, 0.72f, 0.84f)) })
            Leaf(blue, Modifier.align(Alignment.Center).play { t -> translationY = -300.dp.toPx() * gone(t); rotationZ = -5f * gone(t) })
            Pill(Modifier.align(Alignment.BottomCenter).padding(bottom = 18.dp).play { t -> val a = hump(t, 0.36f, 0.46f, 0.74f, 0.82f); alpha = a; translationY = (1f - a) * 30.dp.toPx() }) { Words("Tab closed"); Words("Undo", color = blue, bold = true) }
            Finger({ if (it < 0.5f) 110f else 146f }, { if (it < 0.5f) 200f - 130f * up(it, 0.14f, 0.3f) else 296f }, { hump(it, 0.07f, 0.13f, 0.27f, 0.32f) + hump(it, 0.62f, 0.68f, 0.73f, 0.79f) })
        }
    },
    Stop("Tabs", "Four ways to see your tabs", "Cards, grid, list or drawer: choose in Settings under Tabs. In the grid and list, hold a tab to move it. Tabs you leave alone for a day move to the archive.", 7600) {
        Phone(color = if (dark) Color(0xFF111113) else Color(0xFFCFE0F6)) {
            val hues = listOf(blue, orange, green, violet)
            // Where each of the four tabs is, in each of the layouts.
            fun spot(l: Int, i: Int) = when (l) {
                0 -> Rect(Offset(49f + (i - 1) * 134f, 62f), Size(122f, 186f))
                1 -> Rect(Offset(16f + i % 2 * 98f, 22f + i / 2 * 128f), Size(90f, 118f))
                2 -> Rect(Offset(16f, 24f + i * 60f), Size(188f, 50f))
                else -> Rect(Offset(12f, 112f + i * 43f), Size(196f, 36f))
            }
            Canvas(Modifier.fillMaxSize()) {
                val x = clock() * 4; val l = x.toInt().coerceAtMost(3); val f = up(x - l, 0.76f, 1f); val d = 1.dp.toPx()
                if (l == 3 || l == 2) { val a = if (l == 2) f else 1f - f; drawRoundRect(card.copy(alpha = 0.7f * a), Offset(0f, 98 * d + (1 - a) * 60 * d), Size(size.width, size.height), CornerRadius(24 * d)) }
                for (i in 0..3) {
                    val r = androidx.compose.ui.geometry.lerp(spot(l, i), spot((l + 1) % 4, i), f); val o = r.topLeft * d; val s = r.size * d
                    drawRoundRect(card, o, s, CornerRadius(14 * d))
                    // A picture with lines below it when tall, beside it when flat.
                    val tall = ((r.height - 60f) / 50f).coerceIn(0f, 1f); val m = 7 * d; val pic = Size(lerp(s.height - 2 * m, s.width - 2 * m, tall), lerp(s.height - 2 * m, s.height * 0.42f, tall))
                    drawRoundRect(hues[i].copy(alpha = 0.6f), o + Offset(m, m), pic, CornerRadius(8 * d))
                    val at = o + Offset(lerp(pic.width + 2 * m, m, tall), lerp(s.height / 2 - 6 * d, pic.height + 2.2f * m, tall)); val room = s.width - (at.x - o.x) - m
                    drawRoundRect(bar, at, Size(room * 0.8f, 6 * d), CornerRadius(3 * d)); drawRoundRect(bar, at + Offset(0f, 11 * d), Size(room * 0.5f, 5 * d), CornerRadius(3 * d))
                }
            }
            Box(Modifier.align(Alignment.BottomCenter).padding(bottom = 12.dp)) { listOf("Cards", "Grid", "List", "Drawer").forEachIndexed { i, s -> Pill(Modifier.align(Alignment.Center).show { t -> val x = t * 4; if (i == 0) 1f - up(x, 0.76f, 0.9f) + up(x, 3.88f, 4f) else hump(x, i - 0.12f, i.toFloat(), i + 0.76f, i + 0.88f) }) { Words(s, bold = true) } } }
        }
    },
    Stop("Reading", "Pinch a page to sum it up", "Put two fingers on a page and close them. It folds into its key points, and you can ask it questions, all on your phone.") {
        Phone(color = if (dark) Color(0xFF111113) else Color(0xFFCFE0F6)) {
            fun fold(t: Float) = hump(t, 0.16f, 0.46f, 0.86f, 0.98f)
            Box(Modifier.fillMaxSize().play { t -> val f = fold(t); scaleX = 1f - 0.4f * f; scaleY = 1f - 0.72f * f; rotationX = 34f * f; alpha = 1f - up(f, 0.7f, 1f); shape = RoundedCornerShape(28.dp); clip = true }.background(page)) { Web(violet) }
            Column(Modifier.align(Alignment.Center).width(188.dp).play { t -> val a = up(fold(t), 0.72f, 1f); alpha = a; scaleX = 0.8f + 0.2f * a; scaleY = scaleX }.shadow(14.dp, RoundedCornerShape(22.dp)).clip(RoundedCornerShape(22.dp)).background(card).padding(16.dp)) {
                Row(Modifier.padding(bottom = 12.dp), Arrangement.spacedBy(7.dp), Alignment.CenterVertically) { Icon(I.Rounded.AutoAwesome, null, Modifier.size(16.dp), tint = violet); Words("Key points", size = 14, bold = true) }
                for (i in 0..2) Row(Modifier.play { t -> val a = up(t, 0.46f + i * 0.07f, 0.58f + i * 0.07f); alpha = a; translationX = (1f - a) * -12.dp.toPx() }.padding(bottom = 7.dp), Arrangement.spacedBy(9.dp)) { Box(Modifier.padding(top = 2.dp).size(5.dp).clip(CircleShape).background(violet)); Column { Bar(136); Bar(listOf(104, 120, 76)[i]) } }
            }
            for (s in listOf(-1f, 1f)) Finger({ 110f + s * (74f - 50f * up(it, 0.15f, 0.42f)) }, { 165f + s * (78f - 56f * up(it, 0.15f, 0.42f)) }, { hump(it, 0.06f, 0.13f, 0.42f, 0.5f) })
        }
    },
    Stop("Reading", "Reader", "On articles a button appears that clears everything away but the words. Choose the font, size and paper you like.") {
        Phone {
            fun on(t: Float) = hump(t, 0.3f, 0.42f, 0.9f, 0.99f)
            Column(Modifier.show { 1f - on(it) }.padding(16.dp)) {
                Row(Modifier.fillMaxWidth().padding(bottom = 10.dp), Arrangement.SpaceBetween) { for (h in listOf(red, orange, green, blue)) Box(Modifier.size(42.dp, 16.dp).clip(RoundedCornerShape(5.dp)).background(h.copy(alpha = 0.45f))) }
                Bar(150, h = 10); Row { Column { for (w in listOf(112, 104, 110, 90, 108)) Bar(w) }; Spacer(Modifier.width(10.dp)); Box(Modifier.size(64.dp, 60.dp).clip(RoundedCornerShape(8.dp)).background(orange.copy(alpha = 0.45f))) }
                Box(Modifier.padding(vertical = 5.dp).fillMaxWidth().height(40.dp).clip(RoundedCornerShape(8.dp)).background(red.copy(alpha = 0.35f))); for (w in listOf(188, 176, 184, 120)) Bar(w)
            }
            Column(Modifier.fillMaxSize().show(::on).background(if (dark) Color(0xFF211F1A) else Color(0xFFFAF4E6)).padding(20.dp)) {
                Text("A quiet morning", fontSize = 19.sp, fontFamily = androidx.compose.ui.text.font.FontFamily.Serif, fontWeight = FontWeight.Bold, color = ink); Spacer(Modifier.height(14.dp))
                for (w in listOf(178, 170, 176, 132, 0, 174, 178, 168, 150)) if (w == 0) Spacer(Modifier.height(8.dp)) else Bar(w, Modifier.padding(bottom = 4.dp), 7)
            }
            Foot(this@Stop) { Dot(I.AutoMirrored.Outlined.Article, hot = true, modifier = Modifier.play { t -> val a = hump(t, 0.06f, 0.16f, 0.95f, 1f); alpha = a; scaleX = a; scaleY = a }) }
            Finger({ 192f }, { 301f }, { hump(it, 0.2f, 0.26f, 0.3f, 0.36f) })
        }
    },
    Stop("Reading", "Read any language", "On a page in another language, tap Translate. It's done on your phone, so the page isn't sent anywhere.") {
        Phone {
            fun on(t: Float) = hump(t, 0.32f, 0.5f, 0.88f, 0.98f)
            Column(Modifier.padding(18.dp)) {
                Box(Modifier.fillMaxWidth().height(84.dp).clip(RoundedCornerShape(14.dp)).background(green.copy(alpha = 0.5f))); Spacer(Modifier.height(14.dp))
                listOf("Bonjour le monde" to "Hello, world", "Il fait beau aujourd'hui" to "The weather is lovely today", "On va à la plage ?" to "Shall we go to the beach?", "Avec plaisir !" to "I'd love to!").forEachIndexed { i, (a, z) ->
                    // Line after line turns over.
                    Box(Modifier.height(if (i == 0) 30.dp else 23.dp)) { val f = { t: Float -> hump(t, 0.32f + i * 0.05f, 0.42f + i * 0.05f, 0.88f, 0.98f) }
                        Words(a, Modifier.play { t -> val x = f(t); alpha = 1f - x; translationY = -8.dp.toPx() * x }, if (i == 0) 17 else 13, bold = i == 0); Words(z, Modifier.play { t -> val x = f(t); alpha = x; translationY = 8.dp.toPx() * (1f - x) }, if (i == 0) 17 else 13, bold = i == 0) }
                }
            }
            Foot(this@Stop) { Dot(I.Outlined.Translate, hot = true, modifier = Modifier.play { t -> val a = hump(t, 0.06f, 0.16f, 0.95f, 1f); alpha = a; scaleX = a; scaleY = a }) }
            Finger({ 192f }, { 301f }, { hump(it, 0.2f, 0.26f, 0.3f, 0.36f) })
        }
    },
    Stop("On the Page", "Buttons when you need them", "Reader, Translate, full screen, downloads and more join the bar when a page needs them, then leave.", 7200) {
        Phone {
            val kinds = listOf(I.AutoMirrored.Outlined.Article to violet, I.Outlined.Translate to green, I.Rounded.OpenInFull to red, I.Outlined.DownloadForOffline to orange)
            fun at(t: Float, i: Int) = hump(t * 4, i + 0.1f, i + 0.3f, i + 0.8f, i + 1f)
            kinds.forEachIndexed { i, (_, h) -> Web(h, Modifier.show { val x = it * 4; if (i == 0) 1f - up(x, 0.85f, 1.1f) + up(x, 3.85f, 4f) else hump(x, i - 0.15f, i + 0.1f, i + 0.85f, i + 1.1f) }) }
            Foot(this@Stop) { kinds.forEachIndexed { i, (icon, _) -> Dot(icon, hot = true, modifier = Modifier.play { t -> val a = at(t, i); alpha = a; scaleX = 0.4f + 0.6f * a; scaleY = scaleX; translationX = (1f - a) * -20.dp.toPx() }) } }
        }
    },
    Stop("On the Page", "A mini player for your music", "Tap the note button while something plays. The controls follow you to other tabs. Pull them down to put them away.", 7600) {
        Phone {
            val tall = 80
            fun open(t: Float) = hump(t, 0.17f, 0.27f, 0.88f, 0.95f)
            fun next(t: Float) = hump(t, 0.39f, 0.5f, 0.96f, 1f)
            fun still(t: Float) = hump(t, 0.665f, 0.68f, 0.96f, 1f)
            Box(Modifier.fillMaxSize().play { translationX = -232.dp.toPx() * next(it) }.background(page)) {
                Column(Modifier.fillMaxWidth().padding(top = 26.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Box(Modifier.size(124.dp).clip(RoundedCornerShape(18.dp)).background(Brush.linearGradient(listOf(violet, orange))), Alignment.Center) { Icon(I.Rounded.MusicNote, null, Modifier.size(48.dp), tint = Color.White) }
                    Spacer(Modifier.height(14.dp)); Bar(110, h = 9); Bar(70)
                }
            }
            Box(Modifier.fillMaxSize().play { translationX = 232.dp.toPx() * (1f - next(it)) }.background(page)) { Web(green) }
            // The bar makes room for the player, which stays where it is while the pages change.
            Foot(this@Stop, Modifier.play { t -> translationY = -(tall - 4).dp.toPx() * open(t); translationX = -16.dp.toPx() * hump(t, 0.37f, 0.44f, 0.45f, 0.53f) }) { Dot(I.Outlined.MusicNote, hot = true, modifier = Modifier.play { t -> val a = up(t, 0.02f, 0.09f) - up(t, 0.4f, 0.48f); alpha = a; scaleX = a; scaleY = a }) }
            Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(tall.dp).play { translationY = size.height * (1f - open(it)) }.background(Color.Black).padding(horizontal = 14.dp)) {
                Box(Modifier.align(Alignment.CenterHorizontally).padding(top = 5.dp, bottom = 6.dp).size(24.dp, 3.dp).clip(CircleShape).background(Color(0xFF4A4A4D)))
                Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(6.dp), Alignment.CenterVertically) {
                    @Composable fun Key(back: Color = Color(0xFF2A2A2D), body: @Composable BoxScope.() -> Unit) = Box(Modifier.size(30.dp).clip(CircleShape).background(back), Alignment.Center, content = body)
                    Key(Color.White) { Icon(I.Rounded.Pause, null, Modifier.size(18.dp).show { 1f - still(it) }, tint = Color.Black); Icon(I.Rounded.PlayArrow, null, Modifier.size(18.dp).show(::still), tint = Color.Black) }
                    for (ahead in listOf(false, true)) Key { Icon(I.Rounded.Replay, null, Modifier.size(21.dp).graphicsLayer { scaleX = if (ahead) -1f else 1f }, tint = Color.White); Words("15", Modifier.padding(top = 2.dp), 6, Color.White, true) }
                    Spacer(Modifier.weight(1f)); Words("1×", color = Color.White, bold = true); Spacer(Modifier.width(2.dp)); Key { Icon(I.Rounded.Close, null, Modifier.size(15.dp), tint = Color.White) }
                }
                Row(Modifier.fillMaxWidth().padding(top = 7.dp), Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally), Alignment.CenterVertically) {
                    Box(Modifier.size(12.dp).clip(RoundedCornerShape(4.dp)).background(Brush.linearGradient(listOf(violet, orange)))); Words("Your favorite song", size = 10, color = Color.White, bold = true)
                    Canvas(Modifier.size(11.dp, 9.dp)) { val t = clock(); val w = 2.dp.toPx(); val on = 1f - still(t); for (i in 0..2) { val h = size.height * lerp(0.35f, 0.62f + 0.36f * sin(t * 6.2832f * (6 + i % 2 * 5) + i * 2.1f), on); drawRoundRect(Color(0xFFB9B9BE), Offset(i * (size.width - w) / 2, size.height - h), Size(w, h), CornerRadius(w / 2)) } }
                }
            }
            Finger({ if (it < 0.3f) 192f else if (it < 0.57f) 150f - 80f * up(it, 0.37f, 0.48f) else if (it < 0.76f) 29f else 110f }, { if (it < 0.3f) 301f else if (it < 0.57f) 225f else if (it < 0.76f) 279f else 257f + 62f * up(it, 0.87f, 0.93f) },
                { hump(it, 0.09f, 0.14f, 0.17f, 0.22f) + hump(it, 0.31f, 0.36f, 0.47f, 0.52f) + hump(it, 0.6f, 0.65f, 0.68f, 0.73f) + hump(it, 0.8f, 0.86f, 0.91f, 0.96f) })
        }
    },
    Stop("On the Page", "Ads and trackers, gone", "Blocking is on from the start, cookie pop-ups included. If a site breaks, turn it off for just that one.") {
        Phone {
            fun gone(t: Float, i: Int) = hump(t, 0.2f + i * 0.16f, 0.34f + i * 0.16f, 0.9f, 1f)
            @Composable fun Ad(i: Int) = Box(Modifier.fillMaxWidth().height(50.dp).play { t -> val f = gone(t, i); alpha = 1f - f; scaleX = 1f - 0.12f * f; scaleY = 1f - f }.clip(RoundedCornerShape(10.dp)).background(red.copy(alpha = 0.6f)), Alignment.Center) { Words("AD", color = Color.White, bold = true) }
            Column(Modifier.padding(16.dp)) {
                Bar(150, h = 10); Bar(180); Bar(160); Spacer(Modifier.height(3.dp)); Ad(0)
                Column(Modifier.play { t -> translationY = -48.dp.toPx() * gone(t, 0) }.padding(top = 10.dp)) { for (w in listOf(188, 172, 184, 110)) Bar(w); Spacer(Modifier.height(3.dp)); Ad(1); Column(Modifier.play { t -> translationY = -48.dp.toPx() * gone(t, 1) }.padding(top = 10.dp)) { for (w in listOf(184, 170, 188, 120)) Bar(w) } }
            }
            Foot(this@Stop); Pill(Modifier.align(Alignment.BottomCenter).padding(bottom = 58.dp).play { t -> val a = hump(t, 0.52f, 0.62f, 0.88f, 0.96f); alpha = a; scaleX = 0.8f + 0.2f * a; scaleY = scaleX }) { Icon(I.Outlined.Shield, null, Modifier.size(15.dp), tint = green); Words("Blocked", bold = true) }
        }
    },
    Stop("On the Page", "Tap anything away", "Choose Hide Elements in the page menu, then tap what you don't want to see. It stays gone every time you come back.") {
        Phone {
            Web(orange); Foot(this@Stop)
            fun pop(t: Float) = hump(t, 0.42f, 0.56f, 0.94f, 1f)
            Column(Modifier.offset(28.dp, 106.dp).size(164.dp, 104.dp).play { t -> val f = pop(t); alpha = 1f - f; scaleX = 1f - 0.3f * f; scaleY = scaleX }.shadow(14.dp, RoundedCornerShape(16.dp)).clip(RoundedCornerShape(16.dp)).background(card).padding(14.dp)) { Words("Join our newsletter!", size = 13, bold = true); Spacer(Modifier.height(10.dp)); Bar(130); Bar(100); Box(Modifier.size(70.dp, 20.dp).clip(CircleShape).background(blue)) }
            Box(Modifier.offset(24.dp, 102.dp).size(172.dp, 112.dp).show { hump(it, 0.24f, 0.32f, 0.42f, 0.46f) }.border(2.5.dp, red, RoundedCornerShape(19.dp)))
            Canvas(Modifier.fillMaxSize()) {
                val f = ((clock() - 0.42f) / 0.24f).coerceIn(0f, 1f); if (f > 0f && f < 1f) for (i in 0 until 26) { val a = i * 2.4f; val far = (28 + i * 37 % 74).dp.toPx() * FastOutSlowInEasing.transform(f)
                    drawCircle(listOf(blue, orange, red, violet)[i % 4].copy(alpha = 1f - f), (2 + i % 3).dp.toPx() * (1f - 0.5f * f), Offset(110.dp.toPx() + cos(a) * far * 1.3f, 158.dp.toPx() + sin(a) * far)) }
            }
            Finger({ 110f }, { 160f }, { hump(it, 0.28f, 0.36f, 0.42f, 0.48f) })
        }
    },
    Stop("On the Page", "Hold the search button", "Pin, save, share or copy the page, or bring back a tab you closed, all from under your thumb.") {
        Phone {
            Web(green); Foot(this@Stop)
            fun open(t: Float) = hump(t, 0.24f, 0.4f, 0.86f, 0.96f)
            Column(Modifier.align(Alignment.BottomCenter).padding(bottom = 54.dp).width(158.dp).play { t -> val a = open(t); alpha = a; scaleX = 0.5f + 0.5f * a; scaleY = scaleX; transformOrigin = TransformOrigin(0.5f, 1.1f) }.shadow(16.dp, RoundedCornerShape(20.dp)).clip(RoundedCornerShape(20.dp)).background(card).padding(vertical = 6.dp)) {
                listOf(I.Outlined.PushPin to "Pin", I.Outlined.BookmarkBorder to "Save", I.Outlined.IosShare to "Share", I.Rounded.Link to "Copy Link", I.AutoMirrored.Rounded.Undo to "Reopen Tab").forEachIndexed { i, (icon, s) -> Row2(icon, s, Modifier.show { up(it, 0.3f + (4 - i) * 0.03f, 0.4f + (4 - i) * 0.03f) }) }
            }
            Finger({ 110f }, { 301f }, { hump(it, 0.05f, 0.11f, 0.42f, 0.5f) })
        }
    },
    Stop("On the Page", "Peek at a link", "Hold a link to see the page behind it, without leaving the one you're on.") {
        Phone {
            Column(Modifier.padding(16.dp)) { Bar(150, h = 10); for (w in listOf(188, 176, 184)) Bar(w); Bar(120, h = 8, color = blue); for (w in listOf(182, 160, 188, 174, 150, 184, 176, 120)) Bar(w) }
            fun open(t: Float) = hump(t, 0.3f, 0.46f, 0.86f, 0.96f)
            Box(Modifier.fillMaxSize().show { 0.45f * open(it) }.background(Color.Black)); Foot(this@Stop)
            Box(Modifier.align(Alignment.Center).size(188.dp, 236.dp).play { t -> val a = open(t); alpha = up(a, 0f, 0.4f); scaleX = 0.25f + 0.75f * a; scaleY = scaleX; translationY = -70.dp.toPx() * (1f - a); translationX = -30.dp.toPx() * (1f - a) }.shadow(16.dp, RoundedCornerShape(22.dp)).clip(RoundedCornerShape(22.dp)).background(page)) { Web(violet) }
            Finger({ 76f }, { 78f }, { hump(it, 0.06f, 0.13f, 0.32f, 0.4f) })
        }
    },
    Stop("On the Page", "Keep watching", "Pop a video out and it floats over whatever you do next, even outside the browser.") {
        Phone {
            fun out(t: Float) = hump(t, 0.24f, 0.44f, 0.86f, 0.98f)
            Column(Modifier.show { 1f - out(it) }.padding(16.dp)) { Spacer(Modifier.height(118.dp)); Bar(150, h = 10); for (w in listOf(188, 176, 120, 184, 160)) Bar(w) }
            Column(Modifier.fillMaxSize().show(::out).background(if (dark) Color(0xFF16202E) else Color(0xFFCFE0F6)).padding(24.dp), Arrangement.spacedBy(22.dp)) { for (r in 0..3) Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) { for (k in 0..3) Box(Modifier.size(32.dp).clip(RoundedCornerShape(10.dp)).background(listOf(blue, orange, green, violet, red)[(r * 3 + k) % 5].copy(alpha = 0.7f))) } }
            Foot(this@Stop, Modifier.show { 1f - out(it) }) { Dot(I.Outlined.PictureInPictureAlt, hot = true) }
            Box(Modifier.offset(16.dp, 16.dp).size(188.dp, 106.dp).play { t -> val f = out(t); transformOrigin = TransformOrigin(1f, 0f); scaleX = 1f - 0.36f * f; scaleY = scaleX; translationY = 196.dp.toPx() * f }.shadow(10.dp, RoundedCornerShape(14.dp)).clip(RoundedCornerShape(14.dp)).background(Brush.linearGradient(listOf(Color(0xFF26324D), Color(0xFF7A3F6B))))) {
                Icon(I.Rounded.PlayArrow, null, Modifier.align(Alignment.Center).size(38.dp), tint = Color.White)
                Box(Modifier.align(Alignment.BottomStart).padding(10.dp).fillMaxWidth().height(4.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.3f)).drawBehind { drawRect(Color.Red, size = size.copy(width = size.width * (0.15f + 0.7f * clock()))) })
            }
            Finger({ 192f }, { 301f }, { hump(it, 0.1f, 0.17f, 0.22f, 0.28f) })
        }
    },
    Stop("Your Things", "Downloads you can see", "A button shows how far along files are. Tap it for the list, and they land in your phone's Downloads.") {
        Phone {
            Column(Modifier.padding(16.dp)) {
                Bar(150, h = 10); for (w in listOf(188, 176, 120)) Bar(w); Spacer(Modifier.height(6.dp))
                Row(Modifier.fillMaxWidth().height(58.dp).clip(RoundedCornerShape(14.dp)).background(card).padding(12.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) { Icon(I.Outlined.Description, null, Modifier.size(28.dp), tint = blue); Words("Tickets.pdf", bold = true) }
                Spacer(Modifier.height(14.dp)); for (w in listOf(184, 170, 188, 140)) Bar(w)
            }
            Icon(I.Outlined.Description, null, Modifier.offset(28.dp, 95.dp).size(28.dp).play { t -> val f = up(t, 0.16f, 0.36f); alpha = up(t, 0.12f, 0.16f) - up(t, 0.32f, 0.37f); translationX = 150.dp.toPx() * f; translationY = 192.dp.toPx() * f * f; scaleX = 1f - 0.5f * f; scaleY = scaleX }, tint = blue)
            fun done(t: Float) = hump(t, 0.76f, 0.84f, 0.94f, 1f)
            Foot(this@Stop) {
                Box(Modifier.show { hump(it, 0.28f, 0.38f, 0.94f, 1f) }) {
                    Dot(I.Rounded.ArrowDownward); Dot(I.Rounded.Check, hot = true, modifier = Modifier.show(::done))
                    Canvas(Modifier.size(30.dp)) { val p = 1.5.dp.toPx(); drawArc(blue, -90f, 360f * up(clock(), 0.38f, 0.76f), false, Offset(p, p), Size(size.width - 2 * p, size.height - 2 * p), style = Stroke(2 * p, cap = StrokeCap.Round)) }
                }
            }
            Finger({ 80f }, { 109f }, { hump(it, 0.03f, 0.08f, 0.12f, 0.18f) })
        }
    },
    Stop("Your Things", "Bookmarks in spaces", "Tap the bookmark button on the tabs screen and everything moves aside for them. Swipe between spaces, or past the last one to make a new one. Folders drop open in place, and anything you hold can be dragged to where you want it.", 6500) {
        // They lie under the page, the way they do in the app.
        val kinds = listOf(Triple("Bookmarks", I.Rounded.Bookmark, ink), Triple("Work", I.Rounded.Work, blue), Triple("Travel", I.Rounded.Flight, orange))
        fun out(t: Float) = hump(t, 0.12f, 0.24f, 0.9f, 0.99f)
        fun step(t: Float) = up(t, 0.38f, 0.48f) + up(t, 0.62f, 0.72f)
        Phone(color = if (dark) Color.Black else card) {
            Box(Modifier.padding(start = 37.dp).fillMaxSize().clip(androidx.compose.ui.graphics.RectangleShape).show { (out(it) - 0.3f) / 0.5f }) {
                kinds.forEachIndexed { i, (n, icon, h) -> Row(Modifier.padding(start = 12.dp, top = 20.dp).show { 1f - abs(step(it) - i) * 1.6f }, Arrangement.spacedBy(6.dp), Alignment.CenterVertically) {
                    for (k in 0..<i) Dot(kinds[k].second, 28); Pill { Icon(icon, null, Modifier.size(14.dp), tint = h); Words(n, bold = true) }; for (k in i + 1..2) Dot(kinds[k].second, 28)
                } }
                listOf(listOf("Recipes", "Garden plans", "Paint colors", "School calendar"), listOf("Team calendar", "Invoices", "Design notes", "Time sheets"), listOf("Flights", "Hotels in Lisbon", "Packing list", "City map")).forEachIndexed { k, l ->
                    Column(Modifier.padding(top = 66.dp).play { translationX = (k - step(it)) * 183.dp.toPx() }) { l.forEachIndexed { i, s -> Row2(if (i == 0) I.Rounded.Folder else I.Outlined.BookmarkBorder, s, tint = kinds[k].third) } }
                }
            }
            Box(Modifier.fillMaxSize().play { translationX = -183.dp.toPx() * out(it) }.shadow(10.dp, RoundedCornerShape(28.dp)).clip(RoundedCornerShape(28.dp)).background(page)) {
                Column(Modifier.padding(16.dp)) { for (r in 0..1) Row(Modifier.padding(bottom = 12.dp), Arrangement.spacedBy(12.dp)) { for (k in 0..1) Box(Modifier.size(88.dp, 112.dp).clip(RoundedCornerShape(14.dp)).background(listOf(blue, violet, green, orange)[r * 2 + k].copy(alpha = 0.4f))) } }
                Row(Modifier.align(Alignment.BottomCenter).padding(bottom = 14.dp).height(30.dp), Arrangement.spacedBy(6.dp)) { Dot(I.Outlined.Inventory2); Spacer(Modifier.width(30.dp)); Dot(I.Rounded.Search, 62); Dot(I.Outlined.BookmarkBorder); Dot(I.Outlined.Settings) }
            }
            Finger({ 157f }, { 301f }, { hump(it, 0.04f, 0.09f, 0.12f, 0.17f) })
            Finger({ 175f - 95f * (up(it, 0.36f, 0.47f) + up(it, 0.6f, 0.71f) - up(it, 0.5f, 0.55f)) }, { 235f }, { hump(it, 0.31f, 0.36f, 0.45f, 0.5f) + hump(it, 0.55f, 0.6f, 0.69f, 0.74f) })
        }
    },
    Stop("Your Things", "Make every site yours", "Give a site its own dark version, text size, color and more. SearchUP remembers it for next time.") {
        Phone {
            fun night(t: Float) = hump(t, 0.2f, 0.34f, 0.88f, 0.98f)
            fun big(t: Float) = hump(t, 0.5f, 0.64f, 0.88f, 0.98f)
            @Composable fun Face(ink: Color, m: Modifier) = Column(m.fillMaxSize().padding(16.dp)) { Box(Modifier.fillMaxWidth().height(84.dp).clip(RoundedCornerShape(14.dp)).background(violet.copy(alpha = 0.6f))); Spacer(Modifier.height(12.dp))
                Column(Modifier.play { t -> transformOrigin = TransformOrigin(0f, 0f); scaleX = 1f + 0.35f * big(t); scaleY = scaleX }) { Words("Good evening", size = 17, color = ink, bold = true); Spacer(Modifier.height(8.dp)); Words("Here is what's new", color = ink); Words("in your town today", color = ink) } }
            Face(Color.Black, Modifier.background(Color.White)); Face(Color.White, Modifier.show(::night).background(Color(0xFF17171A)))
            Row(Modifier.align(Alignment.BottomCenter).padding(bottom = 20.dp), Arrangement.spacedBy(10.dp)) {
                @Composable fun Key(i: ImageVector, s: String, on: (Float) -> Float) = Box { Pill { Icon(i, null, Modifier.size(15.dp), tint = ink); Words(s, bold = true) }; Pill(Modifier.show(on), blue) { Icon(i, null, Modifier.size(15.dp), tint = Color.White); Words(s, color = Color.White, bold = true) } }
                Key(I.Outlined.DarkMode, "Dark", ::night); Key(I.Outlined.FormatSize, "Bigger", ::big)
            }
            Finger({ if (it < 0.36f) 62f else 156f }, { 294f }, { hump(it, 0.1f, 0.16f, 0.21f, 0.27f) + hump(it, 0.4f, 0.46f, 0.51f, 0.57f) })
        }
    },
    Stop("Your Things", "Turn a site into an app", "Hold the search button and choose Install App. The site gets its own icon on your home screen and opens without the browser around it.", 5600) {
        Phone(color = if (dark) Color(0xFF111113) else Color(0xFFCFE0F6)) {
            fun open(t: Float) = hump(t, 0.6f, 0.74f, 0.93f, 1f)
            Column(Modifier.padding(top = 40.dp).fillMaxWidth(), Arrangement.spacedBy(20.dp)) { for (r in 0..2) Row(Modifier.fillMaxWidth().padding(horizontal = 18.dp), Arrangement.SpaceBetween) { for (i in 0..3) {
                val new = r == 1 && i == 2; val h = listOf(blue, orange, green, violet)[(r * 3 + i) % 4]
                if (r < 2 && (r == 0 || i < 3)) Box((if (new) Modifier.play { t -> val f = hump(t, 0.36f, 0.46f, 0.98f, 1f); alpha = f; scaleX = 1.8f - 0.8f * f; scaleY = scaleX } else Modifier).size(36.dp).clip(CircleShape).background(if (new) red else h.copy(alpha = 0.55f)), Alignment.Center) { if (new) Icon(I.Outlined.Restaurant, null, Modifier.size(18.dp), tint = Color.White) } else Spacer(Modifier.size(36.dp))
            } } }
            // The browser, until the icon has left it.
            Box(Modifier.fillMaxSize().play { t -> val f = 1f - up(t, 0.28f, 0.38f) + up(t, 0.99f, 1f); alpha = f; scaleX = 0.86f + 0.14f * f; scaleY = scaleX }.background(page)) { Web(red); Foot(this@Stop)
                Pill(Modifier.align(Alignment.BottomCenter).padding(bottom = 60.dp).play { t -> val f = hump(t, 0.06f, 0.14f, 0.27f, 0.33f); alpha = f; scaleX = 0.8f + 0.2f * f; scaleY = scaleX }) { Icon(I.Outlined.InstallMobile, null, Modifier.size(15.dp), tint = blue); Words("Install App", bold = true) } }
            Box(Modifier.fillMaxSize().play { t -> val f = open(t); alpha = (f * 3f).coerceAtMost(1f); scaleX = 0.16f + 0.84f * f; scaleY = scaleX; transformOrigin = TransformOrigin(0.62f, 0.35f); shape = RoundedCornerShape(30.dp); clip = true }.background(page)) {
                Column { Box(Modifier.fillMaxWidth().height(46.dp).background(red), Alignment.BottomStart) { Words("Good Food", Modifier.padding(start = 16.dp, bottom = 8.dp), 14, Color.White, true) }; Web(red) } }
            Finger({ if (it < 0.45f) 110f else 137f }, { if (it < 0.45f) 301f - 47f * up(it, 0.15f, 0.23f) else 114f }, { hump(it, 0.01f, 0.05f, 0.26f, 0.31f) + hump(it, 0.5f, 0.55f, 0.59f, 0.65f) })
        }
    },
    Stop("Everywhere", "Send it to your computer", "Pair Chrome or Firefox once in Settings under Computers. Then send a page across, in either direction, over your own Wi-Fi.") {
        Box(Modifier.fillMaxSize()) {
            Box(Modifier.align(Alignment.TopCenter).padding(top = 14.dp).size(212.dp, 136.dp).shadow(12.dp, RoundedCornerShape(12.dp)).clip(RoundedCornerShape(12.dp)).background(Color(0xFF2B2B30)).padding(7.dp).clip(RoundedCornerShape(6.dp)).background(page)) {
                Row(Modifier.fillMaxWidth().height(17.dp).background(bar).padding(5.dp), Arrangement.spacedBy(4.dp)) { for (h in listOf(red, orange, green)) Box(Modifier.size(7.dp).clip(CircleShape).background(h)) }
                Row(Modifier.play { t -> val a = hump(t, 0.56f, 0.68f, 0.92f, 1f); alpha = a; scaleX = 0.7f + 0.3f * a; scaleY = scaleX }.padding(top = 27.dp, start = 12.dp), Arrangement.spacedBy(12.dp)) { Box(Modifier.size(78.dp, 72.dp).clip(RoundedCornerShape(9.dp)).background(blue.copy(alpha = 0.6f))); Column { Bar(74, h = 8); for (w in listOf(82, 76, 80, 50)) Bar(w, h = 5) } }
            }
            Box(Modifier.align(Alignment.TopCenter).padding(top = 150.dp).size(248.dp, 9.dp).requiredWidth(248.dp).clip(RoundedCornerShape(bottomStart = 9.dp, bottomEnd = 9.dp)).background(Color(0xFF8D8D95)))
            Box(Modifier.align(Alignment.BottomCenter).size(88.dp, 150.dp).shadow(14.dp, RoundedCornerShape(16.dp)).clip(RoundedCornerShape(16.dp)).background(page).border(3.dp, Color(0xFF2B2B30), RoundedCornerShape(16.dp)).padding(10.dp)) {
                Column { Box(Modifier.size(68.dp, 40.dp).clip(RoundedCornerShape(8.dp)).background(blue.copy(alpha = 0.6f))); Spacer(Modifier.height(8.dp)); for (w in listOf(54, 66, 60, 40)) Bar(w, h = 5) }
                Dot(I.Outlined.LaptopMac, 40, true, Modifier.align(Alignment.BottomCenter))
            }
            Box(Modifier.align(Alignment.BottomCenter).padding(bottom = 74.dp).size(62.dp, 66.dp).play { t -> val f = up(t, 0.3f, 0.58f); alpha = hump(t, 0.26f, 0.32f, 0.54f, 0.6f); translationY = -150.dp.toPx() * f; translationX = 34.dp.toPx() * sin(f * 3.14f); rotationZ = 10f * sin(f * 3.14f) }.shadow(12.dp, RoundedCornerShape(12.dp)).clip(RoundedCornerShape(12.dp)).background(card).padding(7.dp)) { Column { Box(Modifier.fillMaxWidth().height(24.dp).clip(RoundedCornerShape(6.dp)).background(blue.copy(alpha = 0.7f))); Spacer(Modifier.height(6.dp)); Bar(44, h = 4); Bar(30, h = 4) } }
            Finger({ 110f }, { 303f }, { hump(it, 0.12f, 0.19f, 0.25f, 0.31f) })
        }
    },
    synced,
    Stop("Just for Fun", "Play with the logo", "With no tabs open, pick it up and carry it around, or swipe beside it to make it spin.", 6800) {
        Phone(color = if (dark) Color(0xFF111113) else Color(0xFFCFE0F6)) {
            // Three plain cards. They close up while they're held, and fan out when they're let go or spun.
            fun held(t: Float) = hump(t, 0.08f, 0.14f, 0.42f, 0.47f)
            fun x(t: Float) = 42f * hump(t, 0.14f, 0.24f, 0.26f, 0.38f) - 42f * hump(t, 0.26f, 0.38f, 0.42f, 0.5f)
            fun y(t: Float) = -56f * hump(t, 0.14f, 0.24f, 0.42f, 0.5f)
            fun fan(t: Float) = 24f - 12f * held(t) + 8f * hump(t, 0.43f, 0.48f, 0.49f, 0.55f) + 8f * hump(t, 0.63f, 0.68f, 0.76f, 0.9f)
            fun turn(t: Float): Float { val f = 1f - ((t - 0.63f) / 0.29f).coerceIn(0f, 1f); return 720f * (1f - f * f * f) }
            Box(Modifier.offset(50.dp, 86.dp).size(120.dp).play { t -> translationX = x(t).dp.toPx(); translationY = y(t).dp.toPx(); rotationZ = turn(t); scaleX = 1f + 0.12f * held(t); scaleY = scaleX }, Alignment.Center) {
                for ((side, hue) in listOf(-1 to orange, 1 to blue, 0 to card)) Box(Modifier.offset(y = (-4).dp).size(50.dp, 66.dp).play { t -> transformOrigin = TransformOrigin(0.5f, 1.256f); rotationZ = side * fan(t) }
                    .shadow(if (side == 0) 8.dp else 0.dp, RoundedCornerShape(12.dp)).clip(RoundedCornerShape(12.dp)).background(if (side == 0) hue else androidx.compose.ui.graphics.lerp(page, hue, 0.7f)), Alignment.Center) { if (side == 0) Icon(I.Rounded.Search, null, Modifier.size(32.dp), tint = ink) }
            }
            Box(Modifier.align(Alignment.BottomCenter).padding(bottom = 14.dp).size(200.dp, 30.dp)) {
                Dot(I.Outlined.Inventory2); Row(Modifier.align(Alignment.Center)) { Spacer(Modifier.width(36.dp)); Dot(I.Rounded.Search, 56); Spacer(Modifier.width(6.dp)); Dot(I.Outlined.BookmarkBorder) }; Dot(I.Outlined.Settings, modifier = Modifier.align(Alignment.CenterEnd))
            }
            Finger({ 110f + x(it) }, { 158f + y(it) }, { hump(it, 0.04f, 0.09f, 0.41f, 0.45f) })
            Finger({ 186f }, { 96f + 110f * up(it, 0.58f, 0.67f) }, { hump(it, 0.53f, 0.58f, 0.65f, 0.7f) })
        }
    },
)
