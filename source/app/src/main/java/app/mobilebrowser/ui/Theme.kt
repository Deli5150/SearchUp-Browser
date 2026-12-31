package app.mobilebrowser.ui

import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.layout.onSizeChanged
import kotlinx.coroutines.launch
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.gestures.*
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.*
import androidx.compose.material.icons.Icons as I
import androidx.compose.material.icons.rounded.*
import androidx.compose.material.icons.automirrored.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.layout.layout
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.*
import androidx.compose.ui.text.font.*
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import app.mobilebrowser.R
import app.mobilebrowser.web.Icons

@OptIn(ExperimentalTextApi::class)
private fun face(w: Int) = Font(R.font.inter, FontWeight(w), variationSettings = FontVariation.Settings(FontVariation.weight(w)))
val Inter = FontFamily(face(400), face(500), face(600), face(700))

private val light = lightColorScheme(
    primary = Color(0xFF0A6CFF), onPrimary = Color.White, secondaryContainer = Color(0xFFD6E6FF), onSecondaryContainer = Color(0xFF00255C),
    primaryContainer = Color(0xFFE4E4EA), onPrimaryContainer = Color.Black, background = Color(0xFFF2F2F6), onBackground = Color.Black, surface = Color.White, onSurface = Color.Black,
    surfaceVariant = Color(0xFFE6E6EB), onSurfaceVariant = Color(0xFF6D6D73), outline = Color(0xFFC3C3C9), outlineVariant = Color(0x24000000), error = Color(0xFFD92B20),
)
private val dark = darkColorScheme(
    primary = Color(0xFF3D8BFF), onPrimary = Color.White, secondaryContainer = Color(0xFF17355F), onSecondaryContainer = Color.White,
    primaryContainer = Color(0xFF38383B), onPrimaryContainer = Color.White, background = Color(0xFF19191B), onBackground = Color.White, surface = Color(0xFF242427), onSurface = Color.White,
    surfaceVariant = Color(0xFF303034), onSurfaceVariant = Color(0xFF98989F), outline = Color(0xFF55555A), outlineVariant = Color(0x1FFFFFFF), error = Color(0xFFFF5B50),
)

/** Private browsing is always dark, whatever the phone is set to. */
@Composable
fun Look(private: Boolean = false, content: @Composable () -> Unit) {
    val isDark = private || isSystemInDarkTheme()
    val scheme = (if (isDark) dark else light).let { it.copy(surfaceContainerLow = it.surface, surfaceContainer = it.surface, surfaceContainerHigh = it.surface, surfaceContainerHighest = it.surfaceVariant) }
    val t = Typography()
    fun TextStyle.g(size: Int? = null, w: FontWeight? = null) = copy(fontFamily = Inter, letterSpacing = (-0.1).sp, fontSize = size?.sp ?: fontSize, fontWeight = w ?: fontWeight)
    MaterialTheme(
        colorScheme = scheme,
        shapes = Shapes(RoundedCornerShape(10.dp), RoundedCornerShape(18.dp), RoundedCornerShape(20.dp), RoundedCornerShape(26.dp), RoundedCornerShape(34.dp)),
        typography = Typography(
            headlineMedium = t.headlineMedium.g(26, FontWeight.Bold), headlineSmall = t.headlineSmall.g(22, FontWeight.Bold), titleLarge = t.titleLarge.g(17, FontWeight.SemiBold), titleMedium = t.titleMedium.g(16, FontWeight.SemiBold), titleSmall = t.titleSmall.g(),
            bodyLarge = t.bodyLarge.g(16).copy(lineHeight = 21.sp), bodyMedium = t.bodyMedium.g(), bodySmall = t.bodySmall.g(12).copy(lineHeight = 16.sp), labelLarge = t.labelLarge.g(), labelMedium = t.labelMedium.g(), labelSmall = t.labelSmall.g(),
        ),
    ) { CompositionLocalProvider(LocalContentColor provides scheme.onBackground, LocalInk provides remember(isDark) { Ink(isDark) }, content = content) }
}

val soft = RoundedCornerShape(24.dp)

@Composable
fun Tap(icon: ImageVector, label: String, modifier: Modifier = Modifier, enabled: Boolean = true, tint: Color = LocalContentColor.current, onClick: () -> Unit) =
    IconButton(onClick, modifier, enabled) { Icon(icon, label, tint = if (enabled) tint else tint.copy(alpha = 0.3f)) }

@Composable
fun SiteIcon(host: String?, size: Dp = 32.dp, custom: String? = null) {
    val ctx = LocalContext.current
    val b = if (custom == null && host != null) Icons.get(ctx, host) else null
    Box(Modifier.size(size).clip(RoundedCornerShape(size / 4)).background(if (b != null) Color.White else MaterialTheme.colorScheme.primaryContainer), Alignment.Center) {
        if (b != null) Image(b.asImageBitmap(), null, Modifier.size(size * 0.72f))
        else if (custom != null && custom in spaceIcons) Icon(spaceIcons.getValue(custom), null, Modifier.size(size * 0.62f), tint = MaterialTheme.colorScheme.onPrimaryContainer)
        // An emoji can be several characters long and still be one sign.
        else Text(custom ?: host?.take(1)?.uppercase() ?: "·", fontSize = (size.value * if (custom != null && custom.length > 2 && custom[0].isLetterOrDigit()) 0.32f else 0.46f).sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onPrimaryContainer, maxLines = 1)
    }
}

private val LocalGrouped = compositionLocalOf { false }

/** Rows on one rounded card, with hairlines between them. */
@Composable
fun Group(title: String? = null, note: String? = null, modifier: Modifier = Modifier, color: Color = MaterialTheme.colorScheme.surface, content: @Composable ColumnScope.() -> Unit) = Column(modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 9.dp)) {
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    if (title != null) Text(title, Modifier.padding(start = 16.dp, bottom = 7.dp).semantics { heading() }, style = MaterialTheme.typography.bodySmall, color = muted)
    // Every row draws a line along its top edge; shifting the lot up by one pixel hides the first.
    Column(Modifier.clip(soft).background(color).layout { m, c -> val p = m.measure(c); val h = (p.height - 1).coerceAtLeast(0); layout(p.width, h) { p.place(0, -1) } }) { CompositionLocalProvider(LocalGrouped provides true) { content() } }
    if (note != null) Text(note, Modifier.padding(start = 16.dp, end = 16.dp, top = 7.dp), style = MaterialTheme.typography.bodySmall, color = muted)
}

@Composable
private fun Modifier.hairline(inset: Dp): Modifier { val c = MaterialTheme.colorScheme.outlineVariant; return if (LocalGrouped.current) drawBehind { drawRect(c, androidx.compose.ui.geometry.Offset(inset.toPx(), 0f), size.copy(width = size.width - inset.toPx() - 16.dp.toPx(), height = 1f)) } else this }

@Composable
fun More() = Icon(I.Rounded.ChevronRight, null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f))
@Composable
fun UpDown() = Icon(I.Rounded.UnfoldMore, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun Line(title: String, sub: String? = null, modifier: Modifier = Modifier, lead: (@Composable () -> Unit)? = null, trail: (@Composable () -> Unit)? = null, value: String? = null, color: Color = Color.Unspecified, inset: Dp = if (lead == null) 16.dp else 52.dp, onHold: (() -> Unit)? = null, onClick: () -> Unit) {
    Row(modifier.fillMaxWidth().hairline(inset).combinedClickable(onClick = onClick, onLongClick = onHold).heightIn(min = 48.dp).padding(horizontal = 16.dp, vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
        if (lead != null) { Box(Modifier.widthIn(min = 24.dp), Alignment.Center) { lead() }; Spacer(Modifier.width(12.dp)) }
        Column(Modifier.weight(1f)) {
            Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyLarge, color = color)
            if (!sub.isNullOrEmpty()) Text(sub, maxLines = 3, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (value != null) Text(value, Modifier.padding(start = 10.dp).widthIn(max = 170.dp), maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (trail != null) { Spacer(Modifier.width(6.dp)); trail() }
    }
}

@Composable
fun Toggle(title: String, sub: String? = null, on: Boolean, enabled: Boolean = true, icon: ImageVector? = null, change: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().hairline(if (icon == null) 16.dp else 52.dp).clickable(enabled, role = Role.Switch) { change(!on) }.semantics { toggleableState = androidx.compose.ui.state.ToggleableState(on) }.heightIn(min = 50.dp).padding(horizontal = 16.dp, vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
        if (icon != null) { Box(Modifier.width(24.dp), Alignment.Center) { Glyph(icon) }; Spacer(Modifier.width(12.dp)) }
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            if (sub != null) Text(sub, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Spacer(Modifier.width(12.dp))
        val x by animateDpAsState(if (on) 22.dp else 2.dp, glide(), label = "knob"); val back by animateColorAsState(if (on) Color(0xFF2FC759) else MaterialTheme.colorScheme.outline.copy(alpha = 0.6f), label = "track")
        Box(Modifier.size(56.dp, 28.dp).clip(CircleShape).background(back)) { Box(Modifier.offset(x, 2.dp).size(32.dp, 24.dp).clip(CircleShape).background(Color.White)) }
    }
}

/** One choice out of a few, shown side by side. */
@Composable
fun <T> Choice(options: List<Pair<T, String>>, value: T, modifier: Modifier = Modifier, pick: (T) -> Unit) {
    Row(modifier.clip(CircleShape).background(MaterialTheme.colorScheme.surfaceVariant).border(0.75.dp, MaterialTheme.colorScheme.outlineVariant, CircleShape).padding(3.dp)) {
        for ((v, name) in options) {
            val on = v == value
            Box(Modifier.weight(1f, false).clip(CircleShape).background(if (on) (if (LocalInk.current.dark) Color(0xFF1C1C1E) else Color.White) else Color.Transparent).clickable(role = Role.RadioButton) { pick(v) }.semantics { selected = on }.heightIn(min = 38.dp).padding(horizontal = 13.dp), Alignment.Center) {
                Text(name, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Medium, maxLines = 1)
            }
        }
    }
}

@Composable
fun Heading(text: String) = Text(text, Modifier.padding(start = 32.dp, top = 14.dp, bottom = 4.dp).semantics { heading() }, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)

/** The ways to lay out the open tabs. */
val tabStyles = listOf(3 to "Cards", 0 to "Drawer", 1 to "Grid", 2 to "List")

/** A little drawing of how the tabs lie in the layout [style]. */
@Composable
fun TabStyleGlyph(style: Int) {
    val ink = LocalContentColor.current
    Canvas(Modifier.size(24.dp).graphicsLayer { compositingStrategy = androidx.compose.ui.graphics.CompositingStrategy.Offscreen }) {
        val u = size.width / 24f; val pen = Stroke(1.7f * u, cap = StrokeCap.Round)
        // Each card covers what lies under it.
        fun card(x: Float, y: Float, w: Float, h: Float, r: Float) {
            val at = Offset(x * u, y * u); val s = Size(w * u, h * u); val c = androidx.compose.ui.geometry.CornerRadius(r * u)
            drawRoundRect(Color.Black, at, s, c, blendMode = BlendMode.Clear); drawRoundRect(ink, at, s, c, style = pen)
        }
        when (style) {
            3 -> { card(2.5f, 7f, 9f, 10f, 2f); card(5.5f, 5f, 10.5f, 14f, 2.4f); card(9.5f, 3f, 12f, 18f, 3f) }
            1 -> for (x in listOf(3.5f, 13.5f)) for (y in listOf(3f, 13.2f)) card(x, y, 7f, 7.8f, 2f)
            2 -> for (y in listOf(3.2f, 10.1f, 17f)) { card(3f, y, 3.8f, 3.8f, 1.2f); drawLine(ink, Offset(10.8f * u, (y + 1.9f) * u), Offset(21f * u, (y + 1.9f) * u), pen.width, StrokeCap.Round) }
            else -> { card(3.5f, 3f, 17f, 9f, 2.6f); card(3.5f, 7.6f, 17f, 9f, 2.6f); card(3.5f, 12.2f, 17f, 9f, 2.6f) }
        }
    }
}

/** A short list of options in a small floating menu. */
@Composable
fun <T> Options(open: Boolean, close: () -> Unit, options: List<Pair<T, String>>, now: T?, lead: (@Composable (T) -> Unit)? = null, pick: (T) -> Unit) {
    // Android passes no stick on to a menu with the focus. With a controller the window under it keeps that, and with it the way back.
    val view = LocalView.current; val pad = (view.context.applicationContext as? app.mobilebrowser.App)?.browser?.pointer?.takeIf { it.on }
    if (pad != null) androidx.activity.compose.BackHandler(open) { close() }
    DropdownMenu(open, close, shape = RoundedCornerShape(20.dp), containerColor = MaterialTheme.colorScheme.surfaceVariant, properties = androidx.compose.ui.window.PopupProperties(focusable = pad == null)) {
    SameBars()
    val own = LocalView.current; if (pad != null) DisposableEffect(own) { pad.menu = own.rootView; onDispose { pad.menu = null } }
    for ((v, n) in options) DropdownMenuItem({ Text(n, style = MaterialTheme.typography.bodyLarge) }, { close(); pick(v) }, leadingIcon = lead?.let { { it(v) } }, trailingIcon = { if (v == now) Icon(I.Rounded.Check, null, Modifier.size(20.dp)) })
    }
}

/** The rounded search field that floats at the foot of settings and lists. */
@Composable
fun SearchPill(value: String, hint: String, modifier: Modifier = Modifier, change: (String) -> Unit) = Row(modifier.height(48.dp).glass(CircleShape, if (LocalInk.current.dark) Color(0xF03A3A3D) else Color(0xF5FFFFFF)).padding(horizontal = 14.dp), verticalAlignment = Alignment.CenterVertically) {
    Icon(I.Rounded.Search, null, Modifier.size(20.dp))
    PlainField(value, change, hint, Modifier.weight(1f).padding(start = 10.dp))
    if (value.isNotEmpty()) Tap(I.Rounded.Cancel, "Clear", Modifier.size(36.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant) { change("") }
}

@Composable
fun Empty(title: String, body: String) = Column(Modifier.fillMaxWidth().padding(40.dp), horizontalAlignment = Alignment.CenterHorizontally) {
    Text(title, style = MaterialTheme.typography.titleMedium)
    Text(body, Modifier.padding(top = 6.dp), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
}

/** What a space can be marked with. The names are kept in the saved file, so they can be added to but not changed. */
val spaceIcons = linkedMapOf(
    "globe" to I.Rounded.Public,
    "compass" to I.Rounded.Explore,
    "search" to I.Rounded.Search,
    "home" to I.Rounded.Home,
    "star" to I.Rounded.Star,
    "heart" to I.Rounded.Favorite,
    "bookmark" to I.Rounded.Bookmark,
    "pin" to I.Rounded.PushPin,
    "flag" to I.Rounded.Flag,
    "bell" to I.Rounded.Notifications,
    "bolt" to I.Rounded.Bolt,
    "spark" to I.Rounded.AutoAwesome,
    "folder" to I.Rounded.Folder,
    "box" to I.Rounded.Inventory2,
    "parcel" to I.Rounded.ViewInAr,
    "tray" to I.Rounded.Inbox,
    "trays" to I.Rounded.AllInbox,
    "page" to I.AutoMirrored.Rounded.Article,
    "scroll" to I.Rounded.ReceiptLong,
    "check" to I.Rounded.CheckBox,
    "calendar" to I.Rounded.CalendarMonth,
    "clock" to I.Rounded.Schedule,
    "read" to I.AutoMirrored.Rounded.MenuBook,
    "books" to I.AutoMirrored.Rounded.LibraryBooks,
    "news" to I.Rounded.Newspaper,
    "glasses" to I.Rounded.Visibility,
    "quote" to I.Rounded.FormatQuote,
    "study" to I.Rounded.School,
    "person" to I.Rounded.Person,
    "people" to I.Rounded.People,
    "mail" to I.Rounded.Email,
    "chat" to I.Rounded.ChatBubble,
    "talk" to I.Rounded.Sms,
    "forum" to I.Rounded.Forum,
    "phone" to I.Rounded.Call,
    "at" to I.Rounded.AlternateEmail,
    "video" to I.Rounded.Videocam,
    "camera" to I.Rounded.PhotoCamera,
    "photo" to I.Rounded.Image,
    "play" to I.Rounded.PlayArrow,
    "watch" to I.Rounded.SmartDisplay,
    "tv" to I.Rounded.LiveTv,
    "screen" to I.Rounded.DesktopWindows,
    "film" to I.Rounded.Movie,
    "music" to I.Rounded.MusicNote,
    "listen" to I.Rounded.Headphones,
    "mic" to I.Rounded.Mic,
    "stage" to I.Rounded.TheaterComedy,
    "grid" to I.Rounded.GridView,
    "apps" to I.Rounded.Apps,
    "layers" to I.Rounded.Layers,
    "copy" to I.Rounded.ContentCopy,
    "data" to I.Rounded.Storage,
    "square" to I.Rounded.Square,
    "circle" to I.Rounded.Circle,
    "triangle" to I.Rounded.ChangeHistory,
    "egg" to I.Rounded.Egg,
    "shapes" to I.Rounded.Category,
    "asterisk" to I.Rounded.Emergency,
    "hash" to I.Rounded.Tag,
    "code" to I.Rounded.Code,
    "terminal" to I.Rounded.Terminal,
    "laptop" to I.Rounded.LaptopMac,
    "chip" to I.Rounded.Memory,
    "drive" to I.Rounded.Dns,
    "wifi" to I.Rounded.Wifi,
    "link" to I.Rounded.Link,
    "clip" to I.Rounded.AttachFile,
    "list" to I.AutoMirrored.Rounded.List,
    "pen" to I.Rounded.Edit,
    "brush" to I.Rounded.Brush,
    "art" to I.Rounded.Palette,
    "hammer" to I.Rounded.Hardware,
    "tools" to I.Rounded.Construction,
    "idea" to I.Rounded.Lightbulb,
    "mind" to I.Rounded.Psychology,
    "gear" to I.Rounded.Settings,
    "lock" to I.Rounded.Lock,
    "key" to I.Rounded.Key,
    "shield" to I.Rounded.Shield,
    "work" to I.Rounded.Work,
    "chart" to I.Rounded.BarChart,
    "money" to I.Rounded.AttachMoney,
    "card" to I.Rounded.CreditCard,
    "cart" to I.Rounded.ShoppingCart,
    "shop" to I.Rounded.ShoppingBag,
    "basket" to I.Rounded.ShoppingBasket,
    "gift" to I.Rounded.CardGiftcard,
    "ticket" to I.Rounded.ConfirmationNumber,
    "map" to I.Rounded.Map,
    "navigate" to I.Rounded.Navigation,
    "earth" to I.Rounded.Language,
    "mountain" to I.Rounded.Terrain,
    "travel" to I.Rounded.Flight,
    "train" to I.Rounded.Train,
    "car" to I.Rounded.DirectionsCar,
    "bike" to I.AutoMirrored.Rounded.DirectionsBike,
    "camp" to I.Rounded.Cabin,
    "store" to I.Rounded.Store,
    "bed" to I.Rounded.Hotel,
    "bank" to I.Rounded.AccountBalance,
    "food" to I.Rounded.Restaurant,
    "pizza" to I.Rounded.LocalPizza,
    "coffee" to I.Rounded.LocalCafe,
    "snack" to I.Rounded.Fastfood,
    "fit" to I.Rounded.FitnessCenter,
    "ball" to I.Rounded.SportsBaseball,
    "trophy" to I.Rounded.EmojiEvents,
    "game" to I.Rounded.SportsEsports,
    "puzzle" to I.Rounded.Extension,
    "health" to I.Rounded.Healing,
    "pet" to I.Rounded.Pets,
    "leaf" to I.Rounded.Eco,
    "garden" to I.Rounded.Yard,
    "drop" to I.Rounded.WaterDrop,
    "fire" to I.Rounded.LocalFireDepartment,
    "cloud" to I.Rounded.Cloud,
    "weather" to I.Rounded.WbCloudy,
    "sun" to I.Rounded.WbSunny,
    "moon" to I.Rounded.DarkMode,
    "thumb" to I.Rounded.ThumbUp,
    "robot" to I.Rounded.Android,
)
/** Colors of spaces; 0 is none. */
val markColors = listOf(0L to "No color", 0xFFFF5260 to "Red", 0xFFFF8A3A to "Orange", 0xFFFFC23E to "Yellow", 0xFF4BC96D to "Green", 0xFF4FDDBB to "Mint", 0xFF33BDE2 to "Cyan", 0xFF4287FF to "Blue", 0xFF6C63FF to "Indigo", 0xFFA45CF5 to "Purple", 0xFFFF6BB5 to "Pink", 0xFFA98467 to "Brown")
val spaceColors = listOf(0xFF2E7D5B, 0xFFC4542D, 0xFF3566B8, 0xFF8A4FA3, 0xFFB08A12, 0xFFB23A5E, 0xFF2A8790, 0xFF5F6B63)

/** A row with something under each side: swipe right to pin, left to delete. A short swipe shows the button, a long one does it. */
@Composable
fun SwipeRow(pinned: Boolean, pin: () -> Unit, delete: (() -> Unit)?, content: @Composable (Modifier) -> Unit) {
    val x = remember { Animatable(0f) }; val shut = remember { Animatable(0f) }; val scope = rememberCoroutineScope()
    var w by remember { mutableIntStateOf(1) }; val rest = with(LocalDensity.current) { 88.dp.toPx() }
    val haptic = LocalHapticFeedback.current
    fun settle(to: Float) { scope.launch { x.animateTo(to, glide()) } }
    fun doPin() { pin(); settle(0f) }
    fun doDelete() { scope.launch { x.animateTo(-w.toFloat(), tween(170)); shut.animateTo(1f, tween(170)); delete?.invoke(); x.snapTo(0f); shut.snapTo(0f) } }
    val open by remember { derivedStateOf { x.value != 0f } }
    val far by remember { derivedStateOf { kotlin.math.abs(x.value) > w * 0.55f } }
    LaunchedEffect(far) { if (far) haptic.performHapticFeedback(HapticFeedbackType.LongPress) }
    val actions = listOfNotNull(CustomAccessibilityAction(if (pinned) "Unpin" else "Pin") { doPin(); true }, delete?.let { CustomAccessibilityAction("Delete from history") { doDelete(); true } })
    Box(Modifier.fillMaxWidth().clipToBounds().layout { m, c -> val p = m.measure(c); layout(p.width, (p.height * (1f - shut.value)).toInt()) { p.place(0, 0) } }.onSizeChanged { if (it.width > 0) w = it.width }
        .draggable(rememberDraggableState { d -> scope.launch { x.snapTo((x.value + d).coerceIn(if (delete != null) -w.toFloat() else 0f, w.toFloat())) } }, Orientation.Horizontal, onDragStopped = { v ->
            val at = x.value
            when {
                at < -w * 0.55f -> doDelete()
                at > w * 0.55f -> doPin()
                at < -rest * 0.45f && v < 600f || at < 0f && v < -900f -> settle(-rest)
                at > rest * 0.45f && v > -600f || at > 0f && v > 900f -> settle(rest)
                else -> settle(0f)
            }
        })) {
        @Composable fun Act(left: Boolean, icon: ImageVector, label: String, color: Color, act: () -> Unit) = Box(
            // Exactly as wide as the gap the row leaves behind.
            Modifier.matchParentSize().layout { m, c -> val room = (if (left) x.value else -x.value).coerceAtLeast(0f).toInt(); val p = m.measure(c.copy(minWidth = room, maxWidth = room)); layout(c.maxWidth, p.height) { p.place(if (left) 0 else c.maxWidth - room, 0) } }
                .padding(horizontal = 5.dp, vertical = 3.dp).clip(RoundedCornerShape(16.dp)).background(color).clickable(onClick = act), Alignment.Center,
        ) { Column(Modifier.wrapContentWidth(unbounded = true), horizontalAlignment = Alignment.CenterHorizontally) { Icon(icon, null, Modifier.size(19.dp), tint = Color.White); Text(label, color = Color.White, style = MaterialTheme.typography.labelSmall, maxLines = 1) } }
        if (open) { Act(true, if (pinned) I.Rounded.Close else I.Rounded.PushPin, if (pinned) "Unpin" else "Pin", Color(0xFF0A6CFF), ::doPin); if (delete != null) Act(false, I.Rounded.DeleteOutline, "Delete", Color(0xFFE5342B), ::doDelete) }
        Box(Modifier.graphicsLayer { translationX = x.value }) {
            content(Modifier.semantics { customActions = actions })
            if (open) Box(Modifier.matchParentSize().pointerInput(Unit) { detectTapGestures { settle(0f) } })
        }
    }
}
