package app.mobilebrowser.ui

import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons as I
import androidx.compose.material.icons.outlined.*
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.*
import androidx.compose.ui.unit.*
import app.mobilebrowser.core.*
import app.mobilebrowser.web.*

/** A surface that stands out from the sheet: lighter at the top, with a rim that catches the light and a shadow below. */
@Composable
fun Modifier.raised(shape: Shape, lift: Dp = 8.dp): Modifier {
    val c = MaterialTheme.colorScheme; val dark = c.background.luminance() < 0.5f
    val fill = if (dark) listOf(Color(0xFF343438), Color(0xFF29292C)) else listOf(Color.White, Color(0xFFFAFAFC))
    val rim = if (dark) listOf(Color(0x33FFFFFF), Color(0x0FFFFFFF)) else listOf(Color.White, Color(0x1F000000))
    return shadow(lift, shape, ambientColor = Color.Black.copy(alpha = 0.5f), spotColor = Color.Black.copy(alpha = 0.5f)).clip(shape).background(Brush.verticalGradient(fill)).border(0.75.dp, Brush.verticalGradient(rim), shape)
}

/** One thing to fill in on a raised card, under its name. [say] is for when the field itself doesn't say that name to a screen reader. */
@Composable
fun Entry(i: ImageVector, label: String, say: Boolean = false, body: @Composable () -> Unit) = Row(Modifier.fillMaxWidth().heightIn(min = 66.dp).padding(horizontal = 18.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
    val c = MaterialTheme.colorScheme; Icon(i, null, Modifier.size(21.dp), tint = c.onSurfaceVariant)
    Column(Modifier.weight(1f).padding(start = 15.dp)) { Text(label, if (say) Modifier else Modifier.clearAndSetSemantics { }, style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant); body() }
}
@Composable
fun EntryLine() = HorizontalDivider(Modifier.padding(start = 54.dp, end = 18.dp), 0.75.dp, MaterialTheme.colorScheme.outlineVariant)

/** Changes a pin in the search box: its icon, name, address and place in the row. Nothing is kept until the tick. */
@Composable
fun PinSheet(b: Browser, pin: Pin, close: () -> Unit) {
    val c = MaterialTheme.colorScheme; val card = RoundedCornerShape(26.dp)
    var title by remember { mutableStateOf(pin.title) }; var url by remember { mutableStateOf(pin.url) }; var icon by remember { mutableStateOf(pin.icon ?: "") }
    val count = b.saved.pins.size; val was = remember { b.saved.pins.indexOfFirst { it.id == pin.id }.coerceAtLeast(0) }; var place by remember { mutableIntStateOf(was) }
    var icons by remember { mutableStateOf(false) }; var wrong by remember { mutableStateOf(false) }
    val site = hostOf(asAddress(url)) ?: hostOf(pin.url)
    LaunchedEffect(Unit) { b.launch { Icons.fetch(b.app, pin.url) } }
    fun keep(): Boolean {
        val u = asAddress(url); if (u == null) { wrong = true; return false }
        val new = pin.copy(title = title.trim().ifEmpty { hostOf(u) ?: u }, url = u, icon = icon.trim().ifEmpty { null })
        b.update { s ->
            if (place == was) s.copy(pins = s.pins.map { if (it.id == pin.id) new else it })
            else s.copy(pins = s.pins.filter { it.id != pin.id }.toMutableList().apply { add(place.coerceIn(0, size), new) })
        }
        if (u != pin.url) b.launch { Icons.fetch(b.app, u) }
        return true
    }
    TickSheet("Edit Pin", close, ready = url.isNotBlank(), done = ::keep) {
        val slide = LocalClose.current
        Column(Modifier.weight(1f, false).verticalScroll(rememberScrollState()), horizontalAlignment = Alignment.CenterHorizontally) {
            // The site's own color glows softly behind its icon.
            val logo = site?.let { Icons.get(LocalContext.current, it) }
            val glow by animateColorAsState(Color(brandColor(site) ?: logo?.let(Icons::color) ?: 0xFF3D8BFF.toInt()), tween(300), label = "glow")
            Column(
                Modifier.fillMaxWidth().drawBehind { val r = 64.dp.toPx(); val at = Offset(size.width / 2, r); scale(2.6f, 1f, at) { drawCircle(Brush.radialGradient(listOf(glow.copy(alpha = 0.5f), glow.copy(alpha = 0.16f), Color.Transparent), at, r), r, at) } }.padding(top = 10.dp, bottom = 18.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Box(Modifier.clickable(remember { androidx.compose.foundation.interaction.MutableInteractionSource() }, null, role = Role.Button, onClickLabel = "Choose an icon") { icons = true }.clearAndSetSemantics { contentDescription = "Icon"; role = Role.Button; onClick { icons = true; true } }) {
                    Box(Modifier.padding(6.dp).size(92.dp).raised(RoundedCornerShape(28.dp), 14.dp), Alignment.Center) { AnimatedContent(icon, transitionSpec = { (fadeIn(tween(180)) + scaleIn(glide(), 0.7f)) togetherWith (fadeOut(tween(110)) + scaleOut(targetScale = 0.7f)) }, label = "icon") { SiteIcon(site, 60.dp, it.ifEmpty { null }) } }
                    Box(Modifier.align(Alignment.BottomEnd).size(32.dp).shadow(6.dp, CircleShape).clip(CircleShape).background(c.primary).border(2.dp, c.background, CircleShape), Alignment.Center) { Icon(I.Rounded.Edit, null, Modifier.size(16.dp), tint = Color.White) }
                }
                Spacer(Modifier.height(12.dp))
                Text("Change Icon", Modifier.raised(CircleShape, 5.dp).clickable(role = Role.Button) { icons = true }.padding(horizontal = 18.dp, vertical = 9.dp), style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
            }
            Column(Modifier.padding(horizontal = 16.dp).fillMaxWidth().raised(card)) {
                Entry(I.Outlined.Title, "Name") { Written(title, "Name", style = MaterialTheme.typography.bodyLarge, keys = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences)) { title = it } }
                EntryLine()
                Entry(I.Rounded.Link, "Address") { Written(url, "Address", style = MaterialTheme.typography.bodyLarge, keys = KeyboardOptions(autoCorrectEnabled = false, keyboardType = KeyboardType.Uri)) { url = it.trim(); wrong = false } }
            }
            AnimatedVisibility(wrong) { Text("That isn't an address", Modifier.padding(top = 8.dp).semantics { liveRegion = LiveRegionMode.Polite }, style = MaterialTheme.typography.bodySmall, color = c.error) }
            Spacer(Modifier.height(12.dp))
            if (count > 1) {
                Row(Modifier.padding(horizontal = 16.dp).fillMaxWidth().raised(card).height(64.dp).padding(start = 18.dp, end = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(I.Rounded.SwapHoriz, null, Modifier.size(21.dp), tint = c.onSurfaceVariant)
                    Column(Modifier.weight(1f).padding(start = 15.dp)) { Text("Position", style = MaterialTheme.typography.bodyLarge); Text("${place + 1} of $count", Modifier.semantics { liveRegion = LiveRegionMode.Polite }, style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant) }
                    @Composable fun Step(i: ImageVector, label: String, by: Int) { val can = place + by in 0 until count
                        Box(Modifier.size(44.dp).clip(CircleShape).background(c.onBackground.copy(alpha = if (can) 0.1f else 0.04f)).clickable(can, role = Role.Button) { place += by }, Alignment.Center) { Icon(i, label, Modifier.size(24.dp), tint = c.onBackground.copy(alpha = if (can) 1f else 0.3f)) } }
                    Step(I.Rounded.ChevronLeft, "Move earlier", -1); Spacer(Modifier.width(8.dp)); Step(I.Rounded.ChevronRight, "Move later", 1)
                }
                Spacer(Modifier.height(12.dp))
            }
            Row(Modifier.padding(horizontal = 16.dp).fillMaxWidth().raised(card).clickable(role = Role.Button) { b.update { s -> s.copy(pins = s.pins.filter { it.id != pin.id }) }; slide() }.height(56.dp).padding(horizontal = 18.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(I.Outlined.Delete, null, Modifier.size(21.dp), tint = c.error); Text("Remove Pin", Modifier.padding(start = 15.dp), style = MaterialTheme.typography.bodyLarge, color = c.error)
            }
            Spacer(Modifier.height(28.dp))
        }
    }
    if (icons) IconSheet(icon, title, site ?: "", { icons = false }) { icon = it }
}
