package app.mobilebrowser.ui

import androidx.activity.compose.*
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.*
import androidx.compose.material.icons.Icons as I
import androidx.compose.material.icons.automirrored.outlined.*
import androidx.compose.material.icons.automirrored.rounded.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import app.mobilebrowser.core.*
import app.mobilebrowser.web.*

/** A page of settings. [words] are what the search field looks through. */
private class Spot(val name: String, val icon: ImageVector, val words: String)

private val spots = listOf(
    Spot("Default Browser", I.Outlined.OpenInBrowser, "set make main phone links open"),
    Spot("Search", I.Rounded.Search, "engine google duckduckgo suggestions recent ask ai perplexity chatgpt claude site search shortcuts custom amazon ebay youtube start open launch keyboard"),
    Spot("Privacy & Security", I.Outlined.PanTool, "blocking ads trackers cookies consent https encrypted links lists filters blocked sites malware lock history"),
    Spot("Private Browsing", I.Outlined.VisibilityOff, "private tabs lock fingerprint always incognito"),
    Spot("Passwords", I.Outlined.Key, "google password manager autofill fill in login sign in passkeys saved"),
    Spot("Tabs", I.Outlined.FilterNone, "layout cards drawer grid list archive close after"),
    Spot("Bookmarks", I.Outlined.BookmarkBorder, "spaces folders import"),
    Spot("History", I.Outlined.Schedule, "visited pages"),
    Spot("Downloads", I.Outlined.DownloadForOffline, "files saved"),
    Spot("Computers", I.Outlined.LaptopMac, "send tabs desktop chrome firefox extension connect pair browser"),
    Spot("Sync & Backup", I.Outlined.Devices, "google account drive sync restore export import bookmarks chrome transfer move phone"),
    Spot("Appearance", I.Outlined.Contrast, "dark light theme automatic"),
    Spot("Bottom Buttons", I.Outlined.SpaceBar, "minimal compact bar toolbar address search box layout style look shrink controller gamepad landscape sideways"),
    Spot("Controller", I.Outlined.SportsEsports, "gaming mode gamepad xinput joystick thumbstick mouse pointer cursor browse remap buttons sticks triggers d-pad tag odin"),
    Spot("Website Settings", I.Outlined.Language, "zoom dark desktop reader every site javascript reset"),
    Spot("Translation", I.Outlined.Translate, "language translate download offer"),
    Spot("Features", I.Outlined.ToggleOn, "mini player shrink buttons scroll swipe back open apps pull down refresh reload peek hold link preview"),
    Spot("Smart Buttons", I.Outlined.AutoAwesome, "reader translate fullscreen picture in picture mini player downloads save back apollo delta reddit notes gitstore github follow"),
    Spot("Summarize", I.AutoMirrored.Rounded.ShortText, "summary ai gemini nano qwen offline model download own api key claude openai chatgpt kimi openrouter ollama pinch key points ask question answer"),
    Spot("Website Data", I.Outlined.Storage, "clear cookies cache data history keep"),
    Spot("Developer Tools", I.Outlined.Construction, "inspect console source css"),
)
private fun spot(n: String) = spots.first { it.name == n }

@Composable
fun SettingsSheet(b: Browser, unlock: (String, () -> Unit) -> Unit, close: () -> Unit) {
    var at by remember { mutableStateOf<String?>(null) }; var q by remember { mutableStateOf("") }
    var over by remember { mutableStateOf<String?>(null) }; var tour by remember { mutableStateOf(false) }
    val open = { n: String -> if (n == "Bookmarks") b.shelf = Shelf.Bookmarks else if (n in setOf("History", "Downloads", "Computers")) over = n else at = n }
    BigSheet(close, top = {
        val away = LocalClose.current
        BackHandler(at != null) { at = null }
        Text(at ?: "Settings", Modifier.align(Alignment.Center).semantics { heading() }, style = MaterialTheme.typography.titleMedium)
        if (at != null) Box(Modifier.align(Alignment.CenterStart)) { Corner(I.Rounded.ChevronLeft, "Back") { at = null } }
        else Box(Modifier.align(Alignment.CenterEnd)) { Corner(I.Rounded.Check, "Done", tap = away) }
    }, foot = if (at == null) ({ SearchPill(q, "Search Settings", Modifier.weight(1f)) { q = it } }) else null) {
        // The list is where it was left when a page of it closes.
        val list = rememberScrollState(); LaunchedEffect(q) { if (q.isNotBlank()) list.scrollTo(0) }
        AnimatedContent(at, transitionSpec = { if (targetState != null) (slideInHorizontally(tween(280)) { it } togetherWith slideOutHorizontally(tween(280)) { -it / 3 } + fadeOut()) else (slideInHorizontally(tween(260)) { -it / 3 } + fadeIn() togetherWith slideOutHorizontally(tween(260)) { it }) }, label = "settings") { page ->
            Column(Modifier.fillMaxSize().verticalScroll(if (page == null) list else rememberScrollState()).padding(top = 68.dp, bottom = 120.dp).imePadding()) {
                if (page != null) SettingsPage(b, page, unlock) else if (q.isNotBlank()) {
                    val found = spots.filter { s -> q.trim().lowercase().split(" ").all { it in (s.name + " " + s.words).lowercase() } }
                    if (found.isEmpty()) Empty("No setting like that", "Try another word.") else Group { for (s in found) if (s.name == "Appearance") Appearance(b) else if (s.name == "Default Browser") DefaultLine(b) else Line(s.name, lead = { Glyph(s.icon) }, trail = { More() }) { open(s.name) } }
                } else {
                    val p = b.prefs
                    @Composable fun Go(n: String, value: String? = null) = Line(n, lead = { Glyph(spot(n).icon) }, value = value, trail = { More() }) { open(n) }
                    DefaultBrowser(b)
                    Group { Go("Search", engines.firstOrNull { it.id == p.engine }?.name ?: "Custom") }
                    Group { Go("Privacy & Security", if (p.lists.isEmpty() || p.sites.blocking == false) "Blocking Off" else "Blocking On"); Go("Private Browsing"); Go("Passwords") }
                    Group { Go("Tabs"); Go("Bookmarks", "${b.saved.spaces.filter { !it.locked }.sumOf { it.items.flat().size }}"); Go("History"); Go("Downloads") }
                    Group { Go("Computers", b.saved.computers.size.takeIf { it > 0 }?.toString()); Go("Sync & Backup", if (b.sync.on) "On" else null) }
                    Group { Appearance(b); Go("Bottom Buttons", barStyles.firstOrNull { it.first == p.barStyle }?.second); Go("Controller", padMode(p.padBrowse).takeIf { b.pads.name != null }); Go("Website Settings"); Go("Translation", b.translator.nameOf(b.translateTarget())); Go("Features"); Go("Smart Buttons"); Go("Summarize", if (p.summarize) "On" else "Off") }
                    Group { Go("Website Data"); Go("Developer Tools", if (p.devTools) "On" else "Off") }
                    Group { Line("Welcome Tour", lead = { Glyph(I.Outlined.Lightbulb) }) { tour = true } }
                    val ctx = LocalContext.current; val version = remember { ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName.orEmpty() }
                    val u = b.updates; var said by remember { mutableStateOf<String?>(null) }
                    Group(note = "Looks on GitHub a few times a day. Nothing about you is sent." + if (p.beta || "beta" in version) " If you turn betas off, you keep the version you have until the next full release." else "") {
                        val s = u.step; val r = u.release
                        if (r == null) Line(if (u.checking) "Checking…" else "Check for Updates", lead = { Glyph(I.Outlined.SystemUpdate) }, value = said) { said = null; u.check(true) { ok -> said = if (!ok) "No Connection" else if (u.release == null) "Up to Date" else null } }
                        else Line(when (s) { is Updater.Step.Fetching -> "Downloading… ${(s.part * 100).toInt()}%"; Updater.Step.Ready -> "Install Version ${r.name}"; is Updater.Step.Failed -> s.why; else -> "Update to Version ${r.name}" }, r.notes.ifBlank { null }, lead = { Glyph(I.Outlined.SystemUpdate) }, value = when (s) { is Updater.Step.Fetching -> "Cancel"; is Updater.Step.Failed -> "Try Again"; else -> null }, color = MaterialTheme.colorScheme.primary) { if (s is Updater.Step.Fetching) u.cancel() else u.start() }
                        Toggle("Check Automatically", null, p.updates) { v -> b.setPrefs { it.copy(updates = v) }; if (v) u.check() }
                        Toggle("Beta Updates", "Try new features early. They may have rough edges.", p.beta) { v -> said = null; b.setPrefs { it.copy(beta = v) }; u.rejoin { ok -> said = if (!ok) "No Connection" else if (u.release == null) "Up to Date" else null } }
                    }
                    b.fragile.report?.let { r -> Group(note = "What Android noted the last time SearchUP closed by itself. It isn't sent to anyone.") { Line("Copy Crash Report", lead = { Glyph(I.Outlined.BugReport) }) { b.copy("Crash report", r) } } }
                    Text("SearchUP $version", Modifier.align(Alignment.CenterHorizontally).padding(20.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
    when (over) { "History" -> HistorySheet(b, unlock) { over = null }; "Downloads" -> DownloadsSheet(b) { over = null }; "Computers" -> SendSheet(b, null, false) { over = null } }
    if (tour) TourSheet { tour = false }
}

/** Whether links on this phone come here. Looked up again on every return, as Android's own settings are where it changes. */
@Composable
private fun isDefault(): Boolean {
    val roles = LocalContext.current.getSystemService(android.app.role.RoleManager::class.java); val here = LocalWindowInfo.current.isWindowFocused
    return remember(here) { roles?.isRoleHeld(android.app.role.RoleManager.ROLE_BROWSER) == true }
}

@Composable
private fun DefaultLine(b: Browser) { val on = isDefault()
    Line(if (on) "Default Browser" else "Set as Default Browser", lead = { Glyph(spot("Default Browser").icon) }, value = if (on) "SearchUP" else null, trail = { More() }) {
        askDefault(b)
    } }
private fun askDefault(b: Browser) { runCatching { b.activity?.startActivity(android.content.Intent(android.provider.Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS)) }.onFailure { b.say("Look for Default apps in your phone's settings") } }

/** Google keeps the page itself to its own apps, but its small Password Manager app is a door to it that anyone may open. */
private const val PASSWORDS = "com.google.android.apps.credentialmanager"
private fun openPasswords(b: Browser) {
    val a = b.activity ?: return
    fun go(i: android.content.Intent) = runCatching { a.startActivity(i) }.isSuccess
    if (a.packageManager.getLaunchIntentForPackage(PASSWORDS)?.let(::go) == true) return
    if (go(android.content.Intent().setClassName("com.google.android.gms", "com.google.android.gms.credential.manager.PasswordManagerActivity"))) return
    b.ask = Ask("Get Google Password Manager?", "Your phone needs Google's small, free app before other apps can open your passwords. You only need to install it once.", "Open Play Store") {
        if (!go(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse("market://details?id=$PASSWORDS")))) { b.shelf = null; b.open("https://play.google.com/store/apps/details?id=$PASSWORDS", false) }
    }
}

/** Android 14 has one page for passwords and passkeys; before that there was only a choice of autofill service. */
private fun openAutofill(b: Browser) {
    val a = b.activity ?: return; val us = android.net.Uri.parse("package:${a.packageName}")
    val ways = listOfNotNull(if (android.os.Build.VERSION.SDK_INT >= 34) android.content.Intent(android.provider.Settings.ACTION_CREDENTIAL_PROVIDER, us) else null, android.content.Intent(android.provider.Settings.ACTION_REQUEST_SET_AUTOFILL_SERVICE, us))
    if (ways.none { runCatching { a.startActivity(it) }.isSuccess }) b.say("Look for Autofill in your phone's settings")
}

@Composable
private fun DefaultBrowser(b: Browser) = Group(note = if (isDefault()) null else "Opens your phone's settings. Tap Browser app there, then SearchUP.") { DefaultLine(b) }

@Composable
private fun Appearance(b: Browser) { val names = listOf(0 to "Automatic", 1 to "Light", 2 to "Dark"); Pick("Appearance", b.prefs.appearance, names, spot("Appearance").icon) { v -> b.setPrefs { it.copy(appearance = v) } } }

@Composable
fun <T> Pick(title: String, now: T, options: List<Pair<T, String>>, icon: ImageVector? = null, lead: (@Composable (T) -> Unit)? = null, pick: (T) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Line(title, lead = icon?.let { { Glyph(it) } }, value = options.firstOrNull { it.first == now }?.second, trail = { UpDown(); if (options.size <= 10) Options(open, { open = false }, options, now, lead, pick) }) { open = true }
    if (open && options.size > 10) Sheet(title, { open = false }, tall = true) { Column(Modifier.verticalScroll(rememberScrollState())) { Group { for ((k, n) in options) Line(n, trail = { if (k == now) Glyph(I.Rounded.Check) }) { pick(k); open = false } } } }
}

@Composable
private fun Write(title: String, sub: String, value: String, hint: String, save: (String) -> Unit) {
    var open by remember { mutableStateOf(false) }; var t by remember(open) { mutableStateOf(value) }
    Line(title, sub, trail = { More() }) { open = true }
    if (open) Sheet(title, { open = false }, tall = true) {
        OutlinedTextField(t, { t = it }, Modifier.fillMaxWidth().heightIn(min = 160.dp).padding(horizontal = 16.dp), placeholder = { Text(hint) }, shape = RoundedCornerShape(20.dp))
        Button({ save(t); open = false }, Modifier.fillMaxWidth().padding(16.dp).height(48.dp)) { Text("Save") }
    }
}

@Composable
private fun SettingsPage(b: Browser, page: String, unlock: (String, () -> Unit) -> Unit) {
    val p = b.prefs
    fun set(f: (Prefs) -> Prefs) = b.setPrefs(f)
    when (page) {
        "Search" -> {
            val options = engines.map { it.id to it.name } + ("custom" to "Custom")
            Group(note = engines.firstOrNull { it.id == p.engine }?.note?.plus(".")) {
                Pick("Search Engine", p.engine, options) { v -> set { it.copy(engine = v) } }
                Pick("In Private Tabs", p.privateEngine, listOf("" to "Same") + options) { v -> set { it.copy(privateEngine = v) } }
                Write("Custom Engine", p.customEngine.ifEmpty { "Use %s where the words go" }, p.customEngine, "https://example.com/?q=%s") { v -> if (v.isBlank() || ("%s" in v && asAddress(v.trim()) != null)) set { it.copy(customEngine = v.trim().let { a -> asAddress(a) ?: "" }) } else b.say("It needs to be an address with %s in it") }
            }
            Group(note = "Opens the search box, ready to type, when you open the app and have no tabs.") { Toggle("Start With Search", null, p.searchAtStart) { v -> set { it.copy(searchAtStart = v) } } }
            Group(note = "A button that opens the app with the search box up.") {
                // Told in the line itself: a message would come up behind this sheet.
                var told by remember { mutableStateOf<String?>(null) }
                Line("Add to Control Center", told, lead = { Glyph(I.Rounded.Search) }) { b.activity?.let { a -> app.mobilebrowser.SearchTile.offer(a) { told = it } } }
            }
            Group(note = "Suggestions send what you type to your search engine, without cookies. Type a website, and its logo is fetched from that site.") {
                Toggle("Suggestions", null, p.suggestions) { v -> set { it.copy(suggestions = v) } }
                Toggle("Suggestions in Private Mode", null, p.suggestions && p.privateSuggestions, p.suggestions) { v -> set { it.copy(privateSuggestions = v) } }
                Toggle("Recent Pages", null, p.recents) { v -> set { it.copy(recents = v) } }
            }
            Group(note = "Adds a row under the search field. Nothing is sent until you tap it. Not shown in private mode.") { Pick("Ask an AI", p.ask, listOf("" to "Off") + askServices.map { it.first to it.first }) { v -> set { it.copy(ask = v) } } }
            var sites by remember { mutableStateOf(false) }
            Group(note = "Type a site's name or its keyboard shortcut, tap space twice, and search inside it.") { Line("Site Search Shortcuts", value = p.shortcuts.size.toString(), trail = { More() }) { sites = true } }
            if (sites) ShortcutsSheet(b) { sites = false }
        }
        "Passwords" -> {
            Group(note = "Opens Google Password Manager on your phone.") {
                Line("Google Password Manager", "See, add, change and check your passwords", lead = { Glyph(I.Outlined.Key) }, trail = { More() }) { openPasswords(b) }
            }
            Group(note = "Passwords on websites are filled in by the service you choose here. SearchUP doesn't save them itself.") {
                Line("Autofill Service", lead = { Glyph(I.Outlined.Password) }, trail = { More() }) { openAutofill(b) }
            }
        }
        "Privacy & Security" -> {
            var updating by remember { mutableStateOf(false) }; val at = b.blocker.updated()
            val on = p.sites.blocking != false
            Group(note = if (on) null else "Every website shows its ads.") { Toggle("Block Ads and Trackers", null, on, icon = I.Outlined.Shield) { v -> b.setBlocking(v) } }
            Group("Blocking", if (on && "ads" !in p.lists && "trackers" in p.lists) "Some ads come from trackers, so a few stay away until Trackers is off too." else null) { for (l in filterLists) Toggle(l.name, l.about, on && l.id in p.lists, on) { v -> set { it.copy(lists = if (v) it.lists + l.id else it.lists - l.id) } }
                Toggle("Refuse Cookies for Me", "Presses the refuse button where a site has one", p.cookies) { v -> set { it.copy(cookies = v) } } }
            Group(note = (if (at == 0L) "Not downloaded yet" else "Updated ${ago(at)}") + ". ${"%,d".format(b.blocker.filters.size)} blocking rules.") {
                Line(if (updating) "Updating…" else "Update Lists Now", color = MaterialTheme.colorScheme.primary) { updating = true; b.reloadFilters(true) { updating = false } }
                Write("Blocked Websites", if (p.blockedSites.isEmpty()) "Sites that should never open" else p.blockedSites.joinToString(), p.blockedSites.joinToString("\n"), "One per line:\nexample.com") { v -> set { it.copy(blockedSites = v.lines().mapNotNull { x -> hostOf(asAddress(x)) }.distinct()) } }
                Write("My Filters", "||domain.com^ and site.com##.selector", p.myFilters, "||ads.example.com^\nexample.com##.promo") { v -> set { it.copy(myFilters = v) } }
            }
            Group("Privacy") {
                Toggle("Always Use HTTPS", "Asks before opening anything unencrypted", p.httpsOnly) { v -> set { it.copy(httpsOnly = v) } }
                Toggle("Clean Links", "Removes tracking codes", p.cleanLinks) { v -> set { it.copy(cleanLinks = v) } }
                Toggle("Lock History and Archive", null, p.lockHistory) { v -> if (v) set { it.copy(lockHistory = true) } else unlock("Turn off the lock") { set { it.copy(lockHistory = false) } } }
            }
            Text("Nothing leaves your phone except the pages you open, your searches and suggestions, block list downloads, and pictures you choose to look up with Google Lens. There is no account. Translation, summaries, answers and reading text in pictures run on the phone. Google supplies their language and model files, and its library reports usage figures to Google, but not the text of the page.", Modifier.padding(horizontal = 32.dp, vertical = 8.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        "Private Browsing" -> Group(note = "Private pages stay out of your history and screenshots. Their cookies and data go when the last private tab closes.") {
            Toggle("Lock Private Tabs", "Whenever you leave the app", p.lockPrivate) { v -> if (v) set { it.copy(lockPrivate = true) } else unlock("Turn off the lock") { b.locked = emptySet(); set { it.copy(lockPrivate = false) } } }
            Toggle("Always Browse Privately", null, p.alwaysPrivate) { v -> set { it.copy(alwaysPrivate = v) } }
        }
        "Tabs" -> { Group { Pick("Layout", p.tabStyle, tabStyles, lead = { TabStyleGlyph(it) }) { v -> set { it.copy(tabStyle = v) } } }
            Group(note = "Tabs you haven't looked at for this long move to the archive. Tabs with a half-filled form stay.") { Pick("Archive Tabs After", p.archiveHours, archiveTimes) { v -> set { it.copy(archiveHours = v) } } } }
        "Sync & Backup" -> {
            SyncGroup(b)
            val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { it?.let(b::backUp) }
            val load = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { it?.let(b::restore) }
            Group(note = "One file with your bookmarks, pins and settings. Keep it in Google Drive or send it to another phone. It isn't encrypted, and it includes locked spaces. Open tabs, history and passwords are left out.") {
                Line("Back Up to a File", lead = { Glyph(I.Outlined.FileUpload) }) { save.launch("SearchUP-backup.json") }
                Line("Restore From a File", lead = { Glyph(I.Outlined.FileDownload) }) { load.launch(arrayOf("application/json", "application/octet-stream")) }
            }
            var bring by remember { mutableStateOf(false) }
            Group("Bring Bookmarks Into SearchUP", "Import once from Chrome on this phone, a Google Takeout ZIP or a browser's HTML file.") {
                Line("Import Bookmarks", lead = { Glyph(I.Outlined.BookmarkBorder) }, trail = { More() }) { bring = true }
            }
            if (bring) ImportSheet(b, null, { bring = false })
        }
        "Website Settings" -> {
            val g = p.sites; fun site(f: (SiteRule) -> SiteRule) = set { it.copy(sites = f(it.sites)) }
            Group("Every Website") {
                Zoom(g.zoom ?: 100) { v -> site { it.copy(zoom = v) } }
                Toggle("Dark Versions", "When your phone is dark", g.dark == true) { v -> site { it.copy(dark = v) } }
                Toggle("Desktop Versions", null, g.desktop == true) { v -> site { it.copy(desktop = v) } }
                Toggle("Open Articles in Reader", null, g.reader == true) { v -> site { it.copy(reader = v) } }
            }
            val own = b.saved.rules.keys.sorted()
            if (own.isNotEmpty()) Group("Sites With Their Own Settings") { for (h in own) Line(h, lead = { SiteIcon(h, 22.dp) }, trail = { TextButton({ b.setRule(h) { SiteRule() } }) { Text("Reset") } }) { b.open("https://$h") } }
        }
        "Translation" -> {
            var have by remember { mutableStateOf(emptySet<String>()) }; LaunchedEffect(Unit) { have = runCatching { b.translator.downloaded() }.getOrDefault(emptySet()) - "en" }
            Group(note = "Pages are translated on your phone.") {
                Pick("Translate Into", p.translateTo, listOf("" to "Phone's Language") + b.translator.languages.map { it to b.translator.nameOf(it) }) { v -> set { it.copy(translateTo = v) } }
                Toggle("Offer to Translate", "Shows a button on pages in another language", "translate" in p.smart) { v -> set { it.copy(smart = if (v) it.smart + "translate" else it.smart - "translate") } }
            }
            if (have.isNotEmpty()) Group("Downloaded Languages") { for (l in have.sortedBy(b.translator::nameOf)) Line(b.translator.nameOf(l), trail = { TextButton({ b.launch { runCatching { b.translator.delete(l) }.onSuccess { have = have - l }.onFailure { b.say("Couldn't remove that language") } } }) { Text("Remove") } }) {} }
        }
        "Features" -> {
            Group {
                Toggle("Shrink Buttons on Scroll", null, p.collapseBar) { v -> set { it.copy(collapseBar = v) } }
                Toggle("Keep Them Small Until Tapped", "Turn off to bring the buttons back whenever you scroll up", p.collapseStay && p.collapseBar, p.collapseBar) { v -> set { it.copy(collapseStay = v) } }
                Toggle("Mini Player", "Controls for sound playing in another tab", p.miniPlayer) { v -> set { it.copy(miniPlayer = v) } }
                Toggle("Peek When Holding a Link", "Shows the page right away. Turn off to choose Peek in the menu instead", p.peekAtOnce) { v -> set { it.copy(peekAtOnce = v) } }
                Toggle("Pull Down to Refresh", "A long pull from the top of a page", p.pullRefresh) { v -> set { it.copy(pullRefresh = v) } }
                Toggle("Swipe to Go Back", "Sideways, anywhere on the page. Android's own edge swipe always works", p.swipeNav) { v -> set { it.copy(swipeNav = v) } }
                Toggle("Offer to Open Links in Apps", null, p.openApps) { v -> set { it.copy(openApps = v) } }
            }
        }
        "Bottom Buttons" -> {
            Group { for ((k, n) in barStyles) Line(n, lead = { BarStyleGlyph(k) }, trail = { if (k == p.barStyle) Icon(I.Rounded.Check, "In use", Modifier.size(22.dp), tint = MaterialTheme.colorScheme.primary) }) { set { it.copy(barStyle = k) } } }
            Group(note = "With a controller connected and your phone on its side, the buttons shrink to the website's name. Tap the name to bring them back for a few seconds.") { Toggle("Shrink With a Controller", null, p.gaming) { v -> set { it.copy(gaming = v) } } }
        }
        "Controller" -> ControllerPage(b)
        "Smart Buttons" -> {
            SmartPreview(p.buttons.filter { it !in kinButtons || it in b.kin }.toSet())
            Text("These join the floating buttons when a page needs them, then slip away again. If several want in at once, the most useful show.", Modifier.padding(horizontal = 32.dp, vertical = 4.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Group(note = "Reader and Translate are always in the page menu. Their buttons also show while a page is in Reader or translated, even when turned off here.") { for (s in smartKinds) if (s.id !in kinButtons) Toggle(s.name, s.about, s.id in p.buttons, icon = s.icon) { v -> set { it.withButton(s.id, v) } } }
            if (b.kin.isNotEmpty()) Group("Other Apps", "These hand the page to an app on this phone. They don't show in private tabs.") {
                for (s in smartKinds) if (s.id in b.kin) Toggle(s.name, s.about, s.id in p.buttons, icon = s.icon) { v -> set { it.withButton(s.id, v) } }
                if ("notes" in b.kin) Toggle("Save to Delta Notes", "On summaries", "notes" in p.buttons, icon = I.AutoMirrored.Outlined.NoteAdd) { v -> set { it.withButton("notes", v) } }
            }
        }
        "Summarize" -> {
            Group(note = "Pinch a page to fold it into a summary, or choose Summarize in the page menu. Below a summary you can ask your own questions about the page.") { Toggle("Summarize", null, p.summarize) { v -> set { it.copy(summarize = v) } } }
            Writers(b)
        }
        "Website Data" -> {
            var h by remember { mutableStateOf(true) }; var k by remember { mutableStateOf(false) }; var c by remember { mutableStateOf(true) }
            Group("Clear") { Toggle("History and Archive", null, h) { h = it }; Toggle("Cookies and Site Data", "Signs you out of websites", k) { k = it }; Toggle("Saved Copies of Pages", null, c) { c = it }
                Line("Clear Now", color = MaterialTheme.colorScheme.error) { if (h || k || c) b.ask = Ask("Clear this data?", "This can't be undone.", "Clear") { b.clearData(h, k, c) } } }
            Group { Pick("Keep History", p.historyDays, listOf(0 to "Forever", 365 to "A Year", 30 to "A Month", 7 to "A Week", 1 to "A Day", -1 to "Never")) { v -> set { it.copy(historyDays = v) }; if (v == -1) b.update { it.copy(history = emptyList()) } } }
        }
        "Developer Tools" -> Group(note = "Adds Inspect, Console and Page Source to the page menu, and Custom CSS to Site Settings.") { Toggle("Developer Tools", null, p.devTools) { v -> set { it.copy(devTools = v) }; android.webkit.WebView.setWebContentsDebuggingEnabled(v) } }
    }
}

/** What writes the summaries: a downloaded model, the phone's own, or nobody. */
@Composable
private fun Writers(b: Browser) {
    var nano by remember { mutableStateOf<Int?>(null) }; var got by remember { mutableLongStateOf(-1L) }
    LaunchedEffect(Unit) { nano = b.summarizer.state() }
    val o = b.models; val off = b.summarizer.offline()
    val own = b.summarizer.own.setup; var setting by remember { mutableStateOf(false) }
    val using = if (own != null && b.prefs.model == OWN) OWN else off?.id ?: if (b.prefs.model != QUOTES && nano == Summarizer.Ready) NANO else QUOTES
    fun use(id: String) = b.setPrefs { it.copy(model = id) }
    fun fetch(m: OfflineModel) = b.launch {
        if (!o.room(m)) { b.say("${m.name} needs ${m.size} of free space"); return@launch }
        val net = b.app.getSystemService(android.net.ConnectivityManager::class.java)
        val metered = net.activeNetwork != null && net.isActiveNetworkMetered
        b.ask = Ask("Download ${m.name}?", if (metered) "It's ${m.size}, and you're on mobile data. It comes from Hugging Face, once, and then works offline." else "It's ${m.size} and downloads over Wi-Fi from Hugging Face, once. After that it works offline.", if (metered) "Use Mobile Data" else "Download") { o.fetch(m, metered) }
    }
    @Composable fun Tick(on: Boolean) { if (on) Icon(I.Rounded.Check, "In use", Modifier.size(22.dp), tint = MaterialTheme.colorScheme.primary) else Spacer(Modifier.size(22.dp)) }
    if (o.possible) Group("Offline Models", "Free and open models by Qwen. They run on your phone, so pages you sum up and questions you ask aren't sent anywhere. Each summary uses some battery.") {
        for (m in offlineModels) {
            val s = o.state(m); val fits = o.fits(m)
            Line(m.name, when (s) {
                OfflineModels.State.None -> if (fits) "${m.about} · ${m.size}" else "Needs a phone with ${m.phone} of memory"
                is OfflineModels.State.Fetching -> s.held ?: "Downloading ${m.size}"
                OfflineModels.State.Checking -> "Checking the download…"
                OfflineModels.State.Ready -> "${m.about} · ${m.size}"
            }, lead = { if (s == OfflineModels.State.Ready) Tick(using == m.id) else Glyph(I.Outlined.FileDownload) }, inset = 52.dp,
                value = when { s is OfflineModels.State.Fetching -> "${(s.part * 100).toInt()}%"; s == OfflineModels.State.None && fits -> "Get"; else -> null },
                color = if (s == OfflineModels.State.None && !fits) MaterialTheme.colorScheme.onSurfaceVariant else Color.Unspecified,
                trail = if (s == OfflineModels.State.None || s == OfflineModels.State.Checking) null else ({
                    val going = s is OfflineModels.State.Fetching
                    IconButton({ b.ask = if (going) Ask("Stop the download?", "What has arrived of ${m.name} is deleted.", "Stop") { o.remove(m) } else Ask("Delete ${m.name}?", "This frees ${m.size}. You can download it again.", "Delete") { o.remove(m); if (b.prefs.model == m.id) use("") } }, Modifier.size(36.dp)) {
                        Icon(if (going) I.Rounded.Close else I.Outlined.Delete, if (going) "Stop the download" else "Delete ${m.name}", Modifier.size(20.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                })) { if (s == OfflineModels.State.Ready) use(m.id) else if (s == OfflineModels.State.None && fits) fetch(m) }
        }
    }
    Group("Your Own AI", "Use your own API key for Claude, OpenAI, Gemini, Kimi, OpenRouter or another service. Page text is sent to that service, except from private tabs.") {
        if (own == null) Line("Add an API Key", lead = { Glyph(I.Outlined.Key) }, inset = 52.dp, trail = { More() }) { setting = true }
        else Line(own.name, own.model, lead = { Tick(using == OWN) }, inset = 52.dp, trail = { IconButton({ setting = true }, Modifier.size(36.dp)) { Icon(I.Outlined.Tune, "Change ${own.name}", Modifier.size(20.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant) } }) { use(OWN) }
    }
    if (setting) OwnSheet(b) { setting = false }
    Group(if (o.possible) "Without a Download" else "Written By", if (o.possible) null else "Offline models need a 64-bit phone.") {
        if (nano != null && nano != Summarizer.Missing) Line("Gemini Nano", if (nano == Summarizer.Ready) "Google's model, already on this phone" else "Google's model for this phone. A large download, best over Wi-Fi", lead = { if (nano == Summarizer.Ready) Tick(using == NANO) else Glyph(I.Outlined.FileDownload) }, inset = 52.dp,
            value = when (nano) { Summarizer.CanDownload -> if (got >= 0) "${got / 1_000_000} MB" else "Get"; Summarizer.Downloading -> "Downloading"; else -> null }) {
            if (nano == Summarizer.Ready) use(NANO)
            else if (nano == Summarizer.CanDownload && got < 0) { got = 0; b.launch { val ok = b.summarizer.download { got = it }; got = -1; nano = b.summarizer.state(); if (ok) use(NANO) else b.say("Couldn't download the model") } }
        }
        Line("Quote the Page", "Its most telling sentences, word for word. No AI", lead = { Tick(using == QUOTES) }, inset = 52.dp) { use(QUOTES) }
    }
}

private class Smart(val id: String, val name: String, val about: String, val icon: ImageVector, val left: Boolean)
private val smartKinds = listOf(
    Smart("reader", "Reader", "On articles", I.AutoMirrored.Outlined.Article, false),
    Smart("translate", "Translate", "On pages in other languages", I.Outlined.Translate, true),
    Smart("full", "Video Full Screen", "While a video plays", I.Rounded.OpenInFull, false),
    Smart("pip", "Picture in Picture", "While a video plays", I.Outlined.PictureInPictureAlt, true),
    Smart("mini", "Mini Player", "While music or a video plays", I.Outlined.MusicNote, false),
    Smart("downloads", "Downloads", "While files download", I.Outlined.DownloadForOffline, true),
    Smart("save", "Save to Phone", "On pictures and other files", I.Outlined.SaveAlt, false),
    Smart("back", "Back", "When you can go back", I.AutoMirrored.Rounded.ArrowBackIos, true),
    Smart("apollo", "Open in Apollo Delta", "On Reddit posts", I.Outlined.Forum, false),
    Smart("gitstore", "Follow in GitStore", "On GitHub repositories", I.Outlined.Storefront, false),
)

/** A small page that acts out each button in turn. */
@Composable
private fun SmartPreview(on: Set<String>) {
    val shown = smartKinds.filter { it.id in on }
    var step by remember { mutableIntStateOf(0) }
    LaunchedEffect(Unit) { while (true) { kotlinx.coroutines.delay(1500); step++ } }
    val now = shown.takeIf { it.isNotEmpty() }?.let { it[(step / 2) % it.size] }; val out = step % 2 == 1 && now != null
    val ink = LocalInk.current; val bar = ink.ink.copy(alpha = 0.16f)
    Box(Modifier.padding(horizontal = 16.dp, vertical = 9.dp).fillMaxWidth().height(230.dp).clip(RoundedCornerShape(24.dp)), Alignment.Center) {
        Sky(ink.dark)
        Column(Modifier.width(212.dp).height(176.dp).shadow(14.dp, RoundedCornerShape(22.dp)).clip(RoundedCornerShape(22.dp)).background(MaterialTheme.colorScheme.background).padding(14.dp)) {
            @Composable fun Bar(w: Float, h: Dp = 5.dp, c: Color = bar) = Box(Modifier.padding(bottom = 6.dp).fillMaxWidth(w).height(h).clip(CircleShape).background(c))
            AnimatedContent(now?.id to (now?.id == "translate" && out), Modifier.weight(1f), transitionSpec = { fadeIn(tween(300)) togetherWith fadeOut(tween(200)) }, label = "scene") { (id, done) ->
                Column(Modifier.fillMaxWidth()) { when (id) {
                    "translate" -> { Text(if (done) "Hello" else "Bonjour", Modifier.padding(bottom = 8.dp), style = MaterialTheme.typography.titleMedium); Bar(1f); Bar(0.9f); Bar(0.96f); Bar(0.6f) }
                    "full", "pip", "mini" -> { Box(Modifier.fillMaxWidth().height(74.dp).clip(RoundedCornerShape(10.dp)).background(Color.Black), Alignment.Center) { Icon(I.Rounded.PlayArrow, null, tint = Color.White) }; Spacer(Modifier.height(9.dp)); Bar(0.7f) }
                    "downloads", "save" -> { Bar(0.7f, 8.dp); Bar(1f); Row(Modifier.padding(vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) { Icon(I.Outlined.Description, null, Modifier.size(28.dp), tint = ink.ink.copy(alpha = 0.5f)); Spacer(Modifier.width(8.dp)); Bar(0.5f) }; Bar(0.9f) }
                    else -> { Bar(1f, 14.dp, Color(0xFF3D8BFF).copy(alpha = 0.45f)); Bar(0.8f, 7.dp); Bar(0.5f, 7.dp); Bar(1f); Bar(0.95f); Bar(0.9f) }
                } }
            }
            Row(Modifier.fillMaxWidth(), Arrangement.Center, Alignment.CenterVertically) {
                @Composable fun Dot(i: ImageVector, w: Dp = 26.dp, hot: Boolean = false) = Box(Modifier.padding(horizontal = 2.5.dp).size(w, 26.dp).clip(CircleShape).background(if (hot) MaterialTheme.colorScheme.primary else ink.ink.copy(alpha = 0.13f)), Alignment.Center) { Icon(i, null, Modifier.size(13.dp), tint = if (hot) Color.White else ink.ink) }
                Row(Modifier.weight(1f), Arrangement.End) { AnimatedVisibility(out && now!!.left) { now?.let { Dot(it.icon, hot = true) } }; Dot(I.Outlined.FilterNone) }
                Dot(I.Rounded.Search, 54.dp)
                Row(Modifier.weight(1f), Arrangement.Start) { Dot(I.Rounded.MoreHoriz); AnimatedVisibility(out && !now!!.left) { now?.let { Dot(it.icon, hot = true) } } }
            }
        }
    }
}

@Composable
private fun SyncGroup(b: Browser) {
    val s = b.sync; val what = "Your settings, bookmarks, pins, tab switcher layout, site search shortcuts and sites with their own settings"
    @Composable fun State(idle: String) = Text(s.trouble ?: if (s.busy) "Syncing\u2026" else idle, Modifier.padding(horizontal = 32.dp).padding(bottom = 9.dp).semantics { liveRegion = LiveRegionMode.Polite }, style = MaterialTheme.typography.bodySmall, color = if (s.trouble != null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant)
    if (!s.on) {
        Group("Sync SearchUP With Google Drive", "$what stay the same across your SearchUP devices. Open tabs, history and passwords stay on your phone. To bring in Chrome bookmarks, use Import Bookmarks below.") {
            Line("Sign In With Google", "Sync SearchUP data in your private Google Drive folder.", lead = { Glyph(I.Outlined.CloudSync) }, trail = { More() }) { s.connect() }
            s.remedy?.let { Line("${it.first} Google Play Services", lead = { Glyph(I.Outlined.Build) }, trail = { More() }) { s.mend() } }
        }
        if (s.trouble != null || s.busy) State("")
    } else {
        Group("Sync SearchUP With Google Drive", "$what sync across SearchUP devices. Locked spaces stay locked. Beta Updates is set on each phone. For Chrome, use Import Bookmarks below.") {
            Line(if (s.lapsed) "Sign In Again" else "Sync Now", s.email, lead = { Glyph(I.Outlined.CloudSync) }, value = if (s.lapsed || s.busy) null else ago(s.last)) { s.now() }
            Line("Turn Off on This Phone", lead = { Glyph(I.Outlined.CloudOff) }) { s.leave() }
            Line("Delete the Copy at Google", lead = { Glyph(I.Outlined.DeleteOutline) }, color = MaterialTheme.colorScheme.error) {
                b.ask = Ask("Delete the synced copy?", "It goes from your Google Drive and syncing stops on this phone. Your settings, bookmarks and pins here stay as they are. Another phone that still syncs would save its own again.", "Delete") { s.erase { b.say("Deleted") } }
            }
        }
        if (s.trouble != null || s.busy) State("")
    }
}
