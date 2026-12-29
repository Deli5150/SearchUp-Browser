package app.mobilebrowser.ui

import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.outlined.*
import androidx.compose.material.icons.Icons as I
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.focus.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.*
import androidx.compose.ui.unit.*
import app.mobilebrowser.core.*
import app.mobilebrowser.web.Browser
import app.mobilebrowser.web.Icons

/** The sites that can be searched from the search box: a button to add one, and below it all there are, newest first. */
@Composable
fun ShortcutsSheet(b: Browser, close: () -> Unit) {
    /** The editor is open. [old] is the shortcut being changed, null for a new one. */
    var writing by remember { mutableStateOf(false) }; var old by remember { mutableStateOf<String?>(null) }
    var gone by remember { mutableStateOf<Prefs?>(null) }
    val all = b.prefs.shortcuts; val keys = b.prefs.shortcutKeys; val c = MaterialTheme.colorScheme; val card = RoundedCornerShape(26.dp)
    fun remove(name: String) { gone = b.prefs; b.setPrefs { it.copy(shortcuts = it.shortcuts - name, shortcutKeys = it.shortcutKeys - name) } }
    Sheet("Site Search Shortcuts", close, tall = true) {
        Box(Modifier.fillMaxWidth()) {
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 28.dp)) {
                Row(Modifier.fillMaxWidth().raised(card).clickable(role = Role.Button) { old = null; writing = true }.heightIn(min = 68.dp).padding(horizontal = 14.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(40.dp).clip(CircleShape).background(c.primary), Alignment.Center) { Icon(I.Rounded.Add, null, Modifier.size(24.dp), tint = Color.White) }
                    Column(Modifier.weight(1f).padding(horizontal = 14.dp)) { Text("Create Shortcut", style = MaterialTheme.typography.titleMedium); Text("Search any site from the search box", style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant) }
                    Icon(I.Rounded.ChevronRight, null, tint = c.onSurfaceVariant)
                }
                if (all.isEmpty()) Empty("No shortcuts", "Create one to search a site straight from the search box.")
                else {
                    Text("Your Shortcuts", Modifier.padding(start = 18.dp, top = 22.dp, bottom = 8.dp).semantics { heading() }, style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant)
                    Column(Modifier.fillMaxWidth().raised(card)) {
                        for ((i, e) in all.entries.withIndex()) key(e.key) {
                            val (name, url) = e; val host = logoHost(url); LaunchedEffect(url) { Icons.fetch(b.app, url) }
                            if (i > 0) HorizontalDivider(Modifier.padding(start = 68.dp, end = 18.dp), 0.75.dp, c.outlineVariant)
                            Row(Modifier.fillMaxWidth().clickable(onClickLabel = "Edit") { old = name; writing = true }.heightIn(min = 66.dp).padding(start = 14.dp, end = 8.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                                SiteIcon(host, 40.dp)
                                Column(Modifier.weight(1f).padding(horizontal = 14.dp)) { Text(name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis); Text(host.orEmpty(), style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                                val typed = shortcutKey(name, keys); if (typed.isNotEmpty()) Box(Modifier.clearAndSetSemantics { contentDescription = "Keyboard shortcut $typed" }) { Key(typed) }
                                Tap(I.Rounded.Close, "Remove $name", Modifier.padding(start = 4.dp).size(40.dp), tint = c.onSurfaceVariant) { remove(name) }
                            }
                        }
                    }
                    Text("In the search box, type a name or its keyboard shortcut, tap space twice, and search inside that site.", Modifier.padding(horizontal = 18.dp, vertical = 10.dp), style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant)
                }
            }
            LaunchedEffect(gone) { if (gone != null) { kotlinx.coroutines.delay(5000); gone = null } }
            androidx.compose.animation.AnimatedVisibility(gone != null, Modifier.align(Alignment.BottomCenter).padding(24.dp), enter = slideInVertically { it } + fadeIn() + scaleIn(initialScale = 0.9f), exit = fadeOut() + scaleOut(targetScale = 0.9f)) {
                val kept = remember { arrayOf(gone) }; if (gone != null) kept[0] = gone
                val was = kept[0]; val name = was?.shortcuts?.keys?.firstOrNull { it !in all }
                NoticePill(if (name != null) "Removed $name" else "Removed", "Undo") { was?.let { w -> b.setPrefs { it.copy(shortcuts = w.shortcuts, shortcutKeys = w.shortcutKeys) } }; gone = null }
            }
        }
    }
    if (writing) Editor(b, old, { writing = false; old = null }, ::remove)
}

/** A key as it looks on a keyboard. */
@Composable
private fun Key(text: String, wide: Boolean = false) = Text(text, Modifier.raised(RoundedCornerShape(9.dp), 2.dp).padding(horizontal = if (wide) 16.dp else 10.dp, vertical = 5.dp), style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold, maxLines = 1)

/** Makes a shortcut, or changes the one called [old]: its name, where it searches, and what to type for it. */
@Composable
private fun Editor(b: Browser, old: String?, close: () -> Unit, remove: (String) -> Unit) {
    val all = b.prefs.shortcuts; val keys = b.prefs.shortcutKeys; val c = MaterialTheme.colorScheme
    var name by remember { mutableStateOf(old ?: "") }; var url by remember { mutableStateOf(all[old] ?: "") }; var key by remember { mutableStateOf(old?.let { shortcutKey(it, keys) } ?: "") }
    var wrong by remember { mutableStateOf<String?>(null) }
    val focus = remember { FocusRequester() }; if (old == null) LaunchedEffect(Unit) { kotlinx.coroutines.delay(120); runCatching { focus.requestFocus() } }
    fun done(): Boolean {
        val n = name.trim(); val s = readShortcut("$n $url"); val taken = keyTaken(key, old, all, keys)
        if (n.isEmpty()) wrong = "Give it a name." else if (s == null) wrong = shortcutProblem("$n $url")
        else if (taken != null) wrong = "$taken already uses “$key”. Choose something else to type." else { b.setPrefs { it.withShortcut(s, key, old) }; return true }
        return false
    }
    TickSheet(if (old == null) "New Shortcut" else "Edit Shortcut", close, ready = name.isNotBlank() && url.isNotBlank(), done = ::done) { val slide = LocalClose.current; Column(Modifier.weight(1f, false).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp)) {
        val card = RoundedCornerShape(26.dp); val big = MaterialTheme.typography.bodyLarge
        Column(Modifier.padding(top = 6.dp).fillMaxWidth().raised(card)) {
            Entry(I.Outlined.Title, "Name", true) { Written(name, "BBC", Modifier.focusRequester(focus), big, keys = KeyboardOptions(capitalization = KeyboardCapitalization.Words)) { name = it.take(40); wrong = null } }
            EntryLine()
            Entry(I.Rounded.Link, "Search address", true) { Written(url, "https://www.bbc.co.uk/search?q=%s", style = big, lines = 3, keys = KeyboardOptions(autoCorrectEnabled = false, keyboardType = KeyboardType.Uri)) { url = it.filterNot(Char::isWhitespace); wrong = null } }
        }
        Text("Search for anything on the site, copy the address, and put %s where your words were.", Modifier.padding(horizontal = 18.dp, vertical = 9.dp), style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant)
        Column(Modifier.fillMaxWidth().raised(card)) {
            Entry(I.Outlined.Keyboard, "Keyboard shortcut", true) { Written(key, "bbc", style = big, keys = KeyboardOptions(autoCorrectEnabled = false, keyboardType = KeyboardType.Ascii), done = { if (done()) slide() }) { key = it.filterNot(Char::isWhitespace).lowercase().take(12); wrong = null } }
            EntryLine()
            // Shows just what to press, as it is being chosen.
            val say = key.ifEmpty { name.trim().lowercase() }.ifEmpty { "bbc" }
            Row(Modifier.fillMaxWidth().padding(start = 18.dp, end = 18.dp, top = 12.dp, bottom = 14.dp).clearAndSetSemantics { contentDescription = "Type $say, then space twice" }, Arrangement.spacedBy(7.dp), Alignment.CenterVertically) {
                Text("Type", style = MaterialTheme.typography.bodyMedium, color = c.onSurfaceVariant); Box(Modifier.weight(1f, false)) { Key(say) }; Key("space", true); Key("space", true)
            }
        }
        Text(wrong ?: "A few letters are enough. The name works too.", Modifier.padding(horizontal = 18.dp, vertical = 9.dp).semantics { if (wrong != null) liveRegion = LiveRegionMode.Polite }, style = MaterialTheme.typography.bodySmall, color = if (wrong != null) c.error else c.onSurfaceVariant)
        if (old != null) Row(Modifier.padding(top = 4.dp).fillMaxWidth().raised(card).clickable(role = Role.Button) { remove(old); slide() }.height(56.dp).padding(horizontal = 18.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(I.Outlined.Delete, null, Modifier.size(21.dp), tint = c.error); Text("Remove Shortcut", Modifier.padding(start = 15.dp), style = MaterialTheme.typography.bodyLarge, color = c.error)
        }
        Spacer(Modifier.height(24.dp))
    } }
}
