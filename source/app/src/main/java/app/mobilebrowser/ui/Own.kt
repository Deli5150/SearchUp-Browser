package app.mobilebrowser.ui

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.*
import androidx.compose.material.icons.Icons as I
import androidx.compose.material.icons.outlined.*
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.input.*
import androidx.compose.ui.unit.*
import app.mobilebrowser.core.*
import app.mobilebrowser.web.*
import kotlinx.coroutines.*

/** Sets up an AI service with the user's own key. It is only kept once the service has answered. */
@Composable
fun OwnSheet(b: Browser, close: () -> Unit) {
    val own = b.summarizer.own; val old = remember { own.setup }; val c = MaterialTheme.colorScheme; val card = RoundedCornerShape(26.dp); val big = MaterialTheme.typography.bodyLarge; val small = MaterialTheme.typography.bodySmall
    var service by remember { mutableStateOf(old?.service ?: ownProviders.first()) }
    var base by remember { mutableStateOf(old?.base.orEmpty()) }; var key by remember { mutableStateOf("") }; var model by remember { mutableStateOf(old?.model ?: service.first) }
    /** The key kept from last time, which counts until another service or address is chosen. */
    val had = old != null && service.id == old.provider && (service.id != OTHER || ownAddress(base) == old.base)
    var wrong by remember { mutableStateOf<String?>(null) }; var list by remember { mutableStateOf<List<String>?>(null) }; var find by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf<String?>(null) }; var menu by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope(); val keys = LocalSoftwareKeyboardController.current; val other = service.id == OTHER
    fun changed() { wrong = null; list = null }
    fun work(what: String, needsModel: Boolean, run: suspend (OwnSetup, String) -> Unit) {
        if (busy != null) return
        val at = if (other) ownAddress(base) else ""
        if (at == null) { wrong = if (base.isBlank()) "Enter the service's address." else "That address won't work. It needs to start with https://, unless it's a computer at home."; return }
        if (needsModel && model.isBlank()) { wrong = "Choose a model first."; return }
        keys?.hide(); wrong = null; busy = what
        scope.launch {
            try {
                val k = key.trim().ifEmpty { if (had) own.key().orEmpty() else "" }
                if (k.isEmpty() && !other) throw Trouble("Paste your ${service.name} key.")
                // A stray line break or a curly quote from copying can't be part of a key.
                if (k.any { it.code !in 33..126 }) throw Trouble("That key has characters keys don't have. Copy it again.")
                run(OwnSetup(service.id, model.trim(), at), k)
            } catch (e: CancellationException) { throw e } catch (e: Trouble) { wrong = e.why + if (e.why.endsWith(".")) "" else "." } catch (e: Exception) { wrong = "That didn't work. Try again." }
            busy = null
        }
    }
    Sheet("Your Own AI", close, tall = true) { val slide = LocalClose.current; Column(Modifier.weight(1f, false).imePadding().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp)) {
        Column(Modifier.padding(top = 6.dp).fillMaxWidth().raised(card)) {
            Box(Modifier.clickable(role = Role.DropdownList) { menu = true }) {
                Entry(I.Outlined.AutoAwesome, "Service", true) { Row(verticalAlignment = Alignment.CenterVertically) { Text(service.name, Modifier.weight(1f), style = big); Icon(I.Rounded.UnfoldMore, null, Modifier.size(20.dp), tint = c.onSurfaceVariant) } }
                Options(menu, { menu = false }, ownProviders.map { it to it.name }, service) { if (it !== service) { service = it; key = ""; base = ""; model = if (it.id == old?.provider) { base = old.base; old.model } else it.first; changed() } }
            }
            if (other) { EntryLine(); Entry(I.Outlined.Language, "Address", true) { Written(base, "https://example.com/v1", style = big, keys = KeyboardOptions(autoCorrectEnabled = false, keyboardType = KeyboardType.Uri)) { base = it.filterNot(Char::isWhitespace); key = ""; changed() } } }
            EntryLine()
            Entry(I.Outlined.Key, if (other) "Key, if it needs one" else "API key", true) { Secret(key, if (had) "Saved. Paste a new one to change it" else "Paste your key", big) { key = it; changed() } }
        }
        if (other) Text("Works with any service that offers an OpenAI-style API, such as Ollama or LM Studio on your computer.", Modifier.padding(horizontal = 18.dp, vertical = 9.dp), style = small, color = c.onSurfaceVariant)
        else Row(Modifier.padding(horizontal = 18.dp, vertical = 4.dp).clickable(role = Role.Button) { slide(); b.shelf = null; b.open(service.keys, false) }.heightIn(min = 40.dp), verticalAlignment = Alignment.CenterVertically) { Text("Get a key from ${service.name}", style = MaterialTheme.typography.bodyMedium, color = c.primary) }
        Column(Modifier.padding(top = if (other) 0.dp else 4.dp).fillMaxWidth().raised(card)) {
            Entry(I.Outlined.Psychology, "Model", true) { Written(model, "Choose or type a model", style = big, keys = KeyboardOptions(autoCorrectEnabled = false, keyboardType = KeyboardType.Uri)) { model = it.filterNot(Char::isWhitespace); wrong = null } }
            EntryLine()
            val l = list
            if (l == null) Line(if (busy == "list") "Looking\u2026" else "Show the Models", modifier = Modifier.padding(start = 38.dp), inset = 400.dp, color = c.primary) { work("list", false) { s, k -> list = own.models(s, k).ifEmpty { throw Trouble("${s.name} listed no models. Type a name instead.") }; find = "" } }
            else {
                if (l.size > 8) Entry(I.Rounded.Search, "Find", true) { Written(find, "Part of a name", style = big, keys = KeyboardOptions(autoCorrectEnabled = false)) { find = it } }
                val hits = l.filter { find.trim().lowercase() in it.lowercase() }
                for (m in hits.take(30)) Line(m, modifier = Modifier.padding(start = 38.dp), trail = { if (m == model) Glyph(I.Rounded.Check) }) { model = m; wrong = null; list = null }
                if (hits.size > 30) Text("${hits.size - 30} more. Type part of a name to find them.", Modifier.padding(horizontal = 18.dp, vertical = 10.dp), style = small, color = c.onSurfaceVariant)
            }
        }
        wrong?.let { Text(it, Modifier.padding(horizontal = 18.dp, vertical = 9.dp).semantics { liveRegion = LiveRegionMode.Polite }, style = MaterialTheme.typography.bodyMedium, color = c.error) }
        val to = if (other) "that service" else service.company
        Text("When you sum up a page or ask about it, the page's text and your question are sent to $to, under your account there. It may charge you and has its own privacy rules. Private tabs never use it. Your key is encrypted and stays on this phone.", Modifier.padding(horizontal = 18.dp, vertical = 9.dp), style = small, color = c.onSurfaceVariant)
        Button({ work("check", true) { s, k -> own.check(s, k); own.save(s, k); b.setPrefs { it.copy(model = OWN) }; b.say("${s.name} now writes your summaries"); slide() } }, Modifier.padding(top = 6.dp).fillMaxWidth().height(52.dp), enabled = busy == null) {
            if (busy == "check") { CircularProgressIndicator(Modifier.size(18.dp), LocalContentColor.current, 2.dp); Spacer(Modifier.width(12.dp)); Text("Trying It Out\u2026") } else Text("Try It and Use It")
        }
        if (old != null) TextButton({ b.ask = Ask("Remove your ${old.name} key?", "It is deleted from this phone. It stays valid at ${old.company} until you revoke it there.", "Remove") { own.forget(); if (b.prefs.model == OWN) b.setPrefs { it.copy(model = "") }; slide() } }, Modifier.padding(top = 4.dp).fillMaxWidth()) { Text("Remove This Key", color = c.error) }
        Spacer(Modifier.height(24.dp))
    } }
}

/** A field for a key. It isn't shown, and the keyboard is told not to learn it. */
@Composable
private fun Secret(value: String, hint: String, style: androidx.compose.ui.text.TextStyle, change: (String) -> Unit) = Box(contentAlignment = Alignment.CenterStart) {
    val c = MaterialTheme.colorScheme; if (value.isEmpty()) Text(hint, Modifier.clearAndSetSemantics { }, style = style, color = c.onSurfaceVariant)
    BasicTextField(value, { t -> change(t.filterNot(Char::isWhitespace)) }, Modifier.fillMaxWidth().semantics { contentDescription = hint; password() }, textStyle = style.copy(color = c.onBackground), singleLine = true, cursorBrush = SolidColor(c.primary),
        visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, keyboardType = KeyboardType.Password, imeAction = ImeAction.Done))
}
