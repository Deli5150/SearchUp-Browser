package app.mobilebrowser.ui

import android.graphics.Bitmap
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.activity.compose.BackHandler
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons as I
import androidx.compose.material.icons.automirrored.outlined.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.platform.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.*
import androidx.compose.ui.unit.*
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.*
import app.mobilebrowser.core.*
import app.mobilebrowser.web.*
import kotlinx.coroutines.*

/** The whole screen of an installed website. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SiteScreen(b: Browser, s: SiteApp, badge: Bitmap?) = Look {
    val p = s.top ?: return@Look
    Watched(b, hostOf(p.url))
    val dark = LocalInk.current.dark; val view = LocalView.current; val video = b.fullscreenIn(s.id)
    val waiting = !p.ready && p.failure == null; val nightly = b.saved.rule(p.host).dark == true && dark; val own = s.site.holds(p.url)
    val paper = MaterialTheme.colorScheme.background; val back = if (s.site.background != 0 && !dark) Color(s.site.background) else paper
    val top = when { p.failure != null -> paper; waiting -> back; nightly -> Color(0xFF121212); p.bar != 0 -> Color(p.bar); else -> Color.White }
    val low = when { p.failure != null -> paper; waiting -> back; nightly -> Color(0xFF121212); else -> Color(p.under) }
    val above by animateColorAsState(if (own) top else MaterialTheme.colorScheme.surface, tween(220), label = "above"); val below by animateColorAsState(low, tween(220), label = "below")
    val lightTop = (if (own) top else MaterialTheme.colorScheme.surface).luminance() > 0.5f; val lightLow = low.luminance() > 0.5f
    val phoneBar = LocalBars.current
    val bars = remember { (view.context as android.app.Activity).window.let { WindowCompat.getInsetsController(it, view) } }
    SideEffect { phoneBar?.over(lightTop); bars.isAppearanceLightNavigationBars = lightLow }
    // A game that asked for the whole screen gets it back after a video had it.
    if (s.site.full) LaunchedEffect(video) { if (video == null) { bars.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE; bars.hide(WindowInsetsCompat.Type.systemBars()) } }
    var panel by remember { mutableStateOf(Panel.None) }
    BackHandler { if (!b.back(s)) (view.context as android.app.Activity).moveTaskToBack(true) }

    Box(Modifier.fillMaxSize().drawBehind { drawRect(below) }) {
        Column(Modifier.fillMaxSize()) {
            Column(Modifier.fillMaxWidth().drawBehind { drawRect(above) }) {
                if (!s.site.full) Spacer(Modifier.windowInsetsTopHeight(WindowInsets.statusBars))
                if (!own) Elsewhere(b, s, p)
            }
            Box(Modifier.weight(1f).fillMaxWidth().windowInsetsPadding(WindowInsets.navigationBars.union(WindowInsets.imeAnimationTarget).union(WindowInsets.displayCutout.only(WindowInsetsSides.Horizontal)))) {
                key(p) {
                    AndroidView({ c -> FrameLayout(c) }, Modifier.fillMaxSize(), update = { f ->
                        if (p.view.parent !== f) { (p.view.parent as? ViewGroup)?.removeView(p.view); f.removeAllViews(); f.addView(p.view, FrameLayout.LayoutParams(-1, -1)) }
                    }, onRelease = { it.removeAllViews() })
                    Pulled(p)
                    p.failure?.let { FailureView(b, p, it) }
                }
            }
        }
        key(p) {
            val cover by animateFloatAsState(if (waiting) 1f else 0f, tween(240), label = "cover"); val covered by remember { derivedStateOf { cover > 0f } }
            if (covered) Column(Modifier.fillMaxSize().graphicsLayer { alpha = cover }.background(back), Arrangement.Center, Alignment.CenterHorizontally) {
                if (s.stack.size == 1) {
                    if (badge != null) Image(badge.asImageBitmap(), null, Modifier.size(92.dp).shadow(6.dp, CircleShape)) else SiteIcon(hostOf(s.site.start), 92.dp)
                    Text(s.site.name, Modifier.padding(24.dp), style = MaterialTheme.typography.titleMedium, color = if (back.luminance() > 0.4f) Color.Black else Color.White)
                } else { SiteIcon(hostOf(p.url), 44.dp); Text(hostOf(p.url).orEmpty(), Modifier.padding(top = 12.dp), style = MaterialTheme.typography.bodyMedium, color = if (back.luminance() > 0.4f) Color.Black else Color.White) }
            }
        }
        if (b.front == s.id) NoticeBar(b, Modifier.align(Alignment.BottomCenter).offset(y = 50.dp), 78.dp)
        Clock()
        Overlays(b, s.id)
        PadTag(b)
    }

    if (s.menu) Sheet(s.site.name, { s.menu = false }) {
        val go = LocalClose.current
        Group {
            Line("Reload", lead = { Glyph(I.Rounded.Refresh) }) { b.reload(of = p); go() }
            Line("Share", lead = { Glyph(I.Outlined.IosShare) }) { go(); share(b, p.url, p.title) }
            Line("Copy Link", lead = { Glyph(I.Rounded.Link) }) { b.copy("Link", cleanLink(p.url)); b.say("Link copied"); go() }
            Line("Site Settings", "Blocking, dark version, text size", lead = { Glyph(I.Outlined.Tune) }) { s.menu = false; panel = Panel.Site }
            Line("Open in SearchUP", lead = { Glyph(I.AutoMirrored.Outlined.OpenInNew) }) { s.menu = false; b.open(p.url, false) }
        }
    }
    when (panel) {
        Panel.Site -> if (p.host == null) panel = Panel.None else SiteSheet(b, p, { panel = Panel.None }) { panel = it }
        Panel.Tint -> TintSheet(b, p) { panel = Panel.Site }
        Panel.Css -> CssSheet(b, p) { panel = Panel.Site }
        else -> {}
    }
}

/** Says whose page this is once an installed site leads somewhere else, with a way back. */
@Composable
private fun Elsewhere(b: Browser, s: SiteApp, p: Page) = Row(Modifier.fillMaxWidth().height(50.dp).padding(horizontal = 6.dp), verticalAlignment = Alignment.CenterVertically) {
    val c = MaterialTheme.colorScheme; val safe = p.url.startsWith("https")
    Tap(I.Rounded.Close, "Back to ${s.site.name}", Modifier.size(42.dp)) { b.home(s) }
    Icon(if (safe) I.Rounded.Lock else I.Rounded.LockOpen, if (safe) "Encrypted" else "Not encrypted", Modifier.padding(start = 6.dp).size(14.dp), tint = if (safe) c.onSurfaceVariant else c.error)
    // The end of an address says whose it is, so that is the part to keep when it doesn't fit.
    Text(hostOf(p.url) ?: "", Modifier.weight(1f).padding(horizontal = 6.dp), maxLines = 1, overflow = TextOverflow.StartEllipsis, style = MaterialTheme.typography.bodyLarge)
    Tap(I.AutoMirrored.Outlined.OpenInNew, "Open in SearchUP", Modifier.size(42.dp)) { b.open(p.url, false) }
}

@Composable
fun InstallSheet(b: Browser, p: Page, close: () -> Unit) {
    val c = MaterialTheme.colorScheme
    var offer by remember { mutableStateOf<Offer?>(null) }; var name by remember { mutableStateOf("") }; var here by remember { mutableStateOf(true) }
    LaunchedEffect(Unit) { val o = b.installer.look(p, b.js("about")); name = o.site.name; offer = o }
    val o = offer; val letter = name.trim().take(1)
    val icon = remember(o, if (o?.art == null) letter else "") { o?.let { Installer.icon(it.art, it.maskable, name, brandColor(hostOf(it.site.start)) ?: 0xFF0A6CFF.toInt()) } }
    Sheet("Install App", close, tall = true) {
        val slide = LocalClose.current
        Row(Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 10.dp), Arrangement.spacedBy(16.dp), Alignment.CenterVertically) {
            Box(Modifier.size(68.dp).clip(CircleShape).background(c.surfaceVariant), Alignment.Center) { if (icon != null) Image(remember(icon) { Installer.rounded(icon) }.asImageBitmap(), null, Modifier.fillMaxSize()) else CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.5.dp) }
            OutlinedTextField(name, { name = it.take(60) }, Modifier.weight(1f), enabled = o != null, label = { Text("Name") }, singleLine = true, shape = RoundedCornerShape(18.dp), keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words))
        }
        Text("Opens from your home screen like any other app, without the browser around it. Pinch the page there to reload it, share it or change its settings.", Modifier.padding(horizontal = 28.dp, vertical = 8.dp), style = MaterialTheme.typography.bodyMedium, color = c.onSurfaceVariant)
        // Sites that are made to be installed say themselves where they start.
        val home = remember(p.url) { p.url.substringBefore("://") + "://" + p.url.substringAfter("://").substringBefore('/').substringBefore('?').substringBefore('#') + "/" }
        if (o != null && !o.known && p.url != home) Group { Toggle("Start on This Page", if (here) p.url.substringAfter("://") else "Starts on the home page", here) { here = it } }
        Button({
            val s = o!!.site.copy(name = name.trim(), start = if (!o.known && !here) home else o.site.start)
            if (b.installer.install(s, icon!!) { b.say("${s.name} is on your home screen") }) slide() else b.say("Your home screen didn't take it")
        }, Modifier.fillMaxWidth().padding(16.dp).height(50.dp), enabled = o != null && icon != null && name.isNotBlank()) { Text("Install", fontWeight = FontWeight.SemiBold) }
    }
}
