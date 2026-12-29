package app.mobilebrowser.ui

import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.compose.animation.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.*
import androidx.compose.material.icons.Icons as I
import androidx.compose.material.icons.outlined.*
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.*
import androidx.compose.ui.unit.*
import androidx.core.net.toUri
import app.mobilebrowser.core.*
import app.mobilebrowser.web.*

/** Hands the page to the browser on a computer, connects new ones, and gives out the extension they need. [p] is null in Settings. */
@Composable
fun SendSheet(b: Browser, p: Page?, private: Boolean, close: () -> Unit) {
    val desk = b.desk; var pairing by remember { mutableStateOf(false) }; val computers = b.saved.computers
    LaunchedEffect(Unit) { b.handed = null; desk.wake() }
    // Once the other end has used the code there is nothing left to show.
    val before = remember { mutableIntStateOf(0) }
    LaunchedEffect(computers.size) { if (computers.size > before.intValue) pairing = false }
    DisposableEffect(pairing) { val shown = pairing; if (shown) { before.intValue = computers.size; desk.invite() }; onDispose { if (shown) desk.uninvite() } }
    Sheet(if (pairing) "Connect a browser" else if (p == null) "Computers" else "Send to computer", close, back = if (pairing) ({ pairing = false }) else null, tall = true) {
        BackHandler(pairing) { pairing = false }
        Column(Modifier.animateContentSize(glide()).verticalScroll(rememberScrollState()).padding(bottom = 16.dp)) { if (pairing) Pairing(b) else Overview(b, p, private) { pairing = true } }
    }
}

@Composable
private fun Overview(b: Browser, p: Page?, private: Boolean, pair: () -> Unit) {
    val c = MaterialTheme.colorScheme; val desk = b.desk; val computers = b.saved.computers; val waiting = b.outbox(private)
    if (p != null) {
        val url = cleanLink(p.url)
        Row(Modifier.padding(horizontal = 24.dp, vertical = 6.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
            SiteIcon(p.host, 42.dp)
            Column(Modifier.weight(1f)) { Text(p.title.ifBlank { p.host ?: url }, maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleMedium); Text(p.host ?: "", style = MaterialTheme.typography.bodyMedium, color = c.onSurfaceVariant) }
        }
        val green = androidx.compose.ui.graphics.Color(0xFF34C759); var target by remember { mutableStateOf<String?>(null) }
        @Composable fun Big(text: String, icon: @Composable () -> Unit, on: Boolean = true, good: Boolean = false, run: () -> Unit) = Button(run, Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 5.dp).height(50.dp), enabled = on, colors = if (good) ButtonDefaults.buttonColors(disabledContainerColor = green, disabledContentColor = androidx.compose.ui.graphics.Color.White) else ButtonDefaults.buttonColors()) { icon(); Text(text, Modifier.padding(start = 10.dp), maxLines = 1, overflow = TextOverflow.Ellipsis) }
        if (computers.isEmpty()) Big("Connect Your Browser", { Icon(I.Rounded.Link, null, Modifier.size(20.dp)) }, run = pair)
        for (x in computers) {
            val queued = waiting.any { it.url == url && (it.to == x.id || it.to == null) }
            val went = !queued && b.handed == url && target == x.id
            Big(if (went) "Sent" else if (queued) "Waiting for ${x.name}" else "Send to ${x.name}", { Icon(if (went) I.Rounded.Check else if (queued) I.Rounded.Schedule else I.Outlined.LaptopMac, null, Modifier.size(20.dp)) }, !queued && !went, went) { target = x.id; b.handed = null; b.sendToBrowser(p, x.id) }
        }
    }
    if (computers.isNotEmpty() || p == null) Group("Your Browsers", if (computers.isEmpty()) "Send pages between this phone and Chrome or Firefox on your computer. Both have to be on the same Wi-Fi." else "Pages go straight from one to the other over your Wi-Fi, encrypted. Whatever can't be delivered waits until both are open.") {
        for (x in computers) { val on = x.id in desk.here
            Line(x.name, if (on) "Connected" else "Not connected right now", lead = { Glyph(I.Outlined.LaptopMac) }, trail = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(9.dp).clip(CircleShape).background(if (on) androidx.compose.ui.graphics.Color(0xFF34C759) else c.outline))
                    Tap(I.Rounded.Close, "Disconnect ${x.name}", tint = c.onSurfaceVariant) { b.ask = Ask("Disconnect ${x.name}?", "To use it again you'll have to connect it with a new code.", "Disconnect") { desk.forget(x.id) } }
                }
            }) {} }
        Line("Connect a Browser", color = c.primary, lead = { Icon(I.Rounded.Add, null, Modifier.size(21.dp), tint = c.primary) }, onClick = pair)
    }
    if (waiting.isNotEmpty()) Group("Waiting to Be Sent") {
        for (s in waiting) Line(s.title.ifBlank { s.url }, hostOf(s.url), lead = { SiteIcon(hostOf(s.url), 24.dp) }, trail = { Tap(I.Rounded.Close, "Don't send ${s.title}", tint = c.onSurfaceVariant) { b.unsend(s.id) } }) {}
    }
    GetExtension(b)
    if (p != null) Group { Line("Share Another Way", lead = { Glyph(I.Outlined.IosShare) }) { share(b, p.url, p.title) } }
}

@Composable
private fun GetExtension(b: Browser) {
    val context = LocalContext.current; val address = b.desk.address?.let { "http://$it:${Wire.PORT}" }
    // The app's own notices sit underneath a sheet.
    fun tell(text: String) = android.widget.Toast.makeText(context, text, android.widget.Toast.LENGTH_SHORT).show()
    Group("Get the Extension", "The email has the links for Chrome and Firefox." + if (address != null) " You can also type $address into either one on your computer, while SearchUP is open and both are on the same Wi-Fi." else "") {
        Line("Send to Email", lead = { Glyph(I.Outlined.MailOutline) }) {
            runCatching {
                context.startActivity(Intent(Intent.ACTION_SENDTO, "mailto:".toUri()).putExtra(Intent.EXTRA_SUBJECT, "SearchUP for your computer").putExtra(Intent.EXTRA_TEXT,
                    "Get the SearchUP extension for the browser on your computer:\n\nChrome:\n${Desk.CHROME}\n\nFirefox:\n${Desk.FIREFOX}\n\nThen open SearchUP on your phone, go to Settings, Computers, Connect a Browser, and type the code into the extension. Both have to be on the same Wi-Fi."))
            }.onFailure { tell("There's no email app on this phone") }
        }
        Line("Download to Phone", "For Chrome, to install by hand", lead = { Glyph(I.Outlined.FileDownload) }) { b.launch { tell(if (b.saveExtension()) "Saved to Downloads as ${Desk.FILE}" else "Couldn't save it") } }
    }
}

@Composable
private fun Pairing(b: Browser) {
    val c = MaterialTheme.colorScheme; val code = b.desk.code
    if (code == null) { Empty("No Wi-Fi", "Join the same Wi-Fi as your computer, then try again."); return }
    Text("Open the extension on your computer and type this code", Modifier.fillMaxWidth().padding(horizontal = 32.dp, vertical = 6.dp), textAlign = TextAlign.Center, style = MaterialTheme.typography.bodyMedium, color = c.onSurfaceVariant)
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp).semantics(mergeDescendants = true) { contentDescription = "Code: " + code.toList().joinToString(" ") }, Arrangement.spacedBy(8.dp)) {
        for (part in code.chunked(4)) Box(Modifier.weight(1f).height(68.dp).clip(RoundedCornerShape(20.dp)).background(c.surface), Alignment.Center) { Text(part, Modifier.clearAndSetSemantics { }, fontSize = 25.sp, letterSpacing = 1.5.sp, fontWeight = FontWeight.SemiBold, maxLines = 1) }
    }
    Text("Keep this open until it says it's connected. The code works once.", Modifier.fillMaxWidth().padding(horizontal = 32.dp), textAlign = TextAlign.Center, style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant)
    Spacer(Modifier.height(10.dp)); GetExtension(b)
}
