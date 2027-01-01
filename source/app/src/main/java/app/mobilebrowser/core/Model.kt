package app.mobilebrowser.core

import kotlinx.serialization.Serializable
import java.util.UUID

fun newId(): String = UUID.randomUUID().toString()

@Serializable
data class Tab(
    val id: String = newId(),
    val url: String = "",
    val title: String = "",
    val private: Boolean = false,
    val seen: Long = System.currentTimeMillis(),
    val parent: String? = null,
    val dirty: Boolean = false,
    /** When it was opened, never the same for two, unless it was moved by hand: then its place among the others. The list itself is in order of last use. */
    val made: Long = 0,
) {
    val label get() = title.ifBlank { hostOf(url) ?: "New tab" }
}

/** Tabs from before [Tab.made] existed count as opened in the order they are in. */
fun List<Tab>.numbered() = mapIndexed { i, t -> if (t.made == 0L) t.copy(made = i + 1L) else t }

/** The order tabs are shown in: cards and the drawer go by last use, the grid and the list by when each was opened, or as [arranged] by hand. */
fun List<Tab>.laid(tabStyle: Int) = if (tabStyle == 1 || tabStyle == 2) sortedBy { it.made } else this

/** Puts the grid and the list in the order of [ids]. The times are dealt out again among the same tabs, so a new one still comes last. */
fun List<Tab>.arranged(ids: List<String>): List<Tab> {
    val times = filter { it.id in ids }.map { it.made }.sorted(); val to = ids.filter { id -> any { it.id == id } }.zip(times).toMap()
    return map { t -> to[t.id]?.takeIf { it != t.made }?.let { t.copy(made = it) } ?: t }
}

@Serializable
data class Closed(val url: String, val title: String, val at: Long, val auto: Boolean, val id: String = newId())

@Serializable
data class Sent(val url: String, val title: String, val at: Long, val id: String = newId(), /** The computer it goes to; null for whichever asks first. */ val to: String? = null)

/** A paired browser. [key] seals everything said to it and never leaves this phone. */
@Serializable
data class Computer(val name: String, val key: String, val id: String = newId())

@Serializable
data class Visit(val url: String, val title: String, val at: Long, val count: Int = 1)

/** [icon] is an emoji or up to three letters; null means the site's own icon. */
@Serializable
data class Pin(val url: String, val title: String, val icon: String? = null, val id: String = newId())

/** A bookmark when [url] is set, otherwise a folder. */
@Serializable
data class Node(val title: String, val url: String? = null, val children: List<Node> = emptyList(), val id: String = newId())

@Serializable
data class Space(val name: String, val icon: String, val color: Long, val locked: Boolean = false, val items: List<Node> = emptyList(), val id: String = newId())

/** Per-site choices. Null means "same as every other site". */
@Serializable
data class SiteRule(
    val blocking: Boolean? = null,
    val js: Boolean? = null,
    val desktop: Boolean? = null,
    val dark: Boolean? = null,
    val zoom: Int? = null,
    val reader: Boolean? = null,
    val hideBar: Boolean? = null,
    val downloads: Boolean? = null,
    val tint: Long? = null,
    val css: String = "",
    val hidden: List<String> = emptyList(),
)

/** [own] is where the file is when the app fetched it itself, instead of the phone's download service. Its [id] is below zero then. */
@Serializable
data class Download(val id: Long, val name: String, val url: String, val at: Long, val own: String? = null)

@Serializable
data class Prefs(
    val engine: String = "ddg",
    val privateEngine: String = "",
    val customEngine: String = "",
    val suggestions: Boolean = true,
    /** In private tabs too, as long as [suggestions] is on. */
    val privateSuggestions: Boolean = true,
    val recents: Boolean = true,
    /** Opening the app without any tabs goes straight to the search box. */
    val searchAtStart: Boolean = false,
    val ask: String = "Perplexity",
    /** Sites to search inside, by name, newest first. Addresses have %s where the words go. */
    val shortcuts: Map<String, String> = emptyMap(),
    /** What to type for each of them instead of its name, by that name. Empty is nothing; missing is what [firstKeys] says. */
    val shortcutKeys: Map<String, String> = emptyMap(),
    /** The first few shortcuts have been handed out, so removing them is for good. */
    val shortcutsGiven: Boolean = false,
    val moreShortcutsGiven: Boolean = false,
    /** 0 drawer, 1 grid, 2 list, 3 cards. */
    val tabStyle: Int = 3,
    val archiveHours: Int = 24,
    val httpsOnly: Boolean = true,
    val cleanLinks: Boolean = true,
    val cookies: Boolean = true,
    val lists: Set<String> = setOf("ads", "trackers", "cookies"),
    val blockedSites: List<String> = emptyList(),
    val myFilters: String = "",
    val lockPrivate: Boolean = true,
    val lockHistory: Boolean = false,
    val alwaysPrivate: Boolean = false,
    /** Days to keep; 0 keeps everything, -1 keeps nothing. */
    val historyDays: Int = 0,
    val collapseBar: Boolean = true,
    /** The small bubble stays until tapped, instead of opening up on the way back up the page. */
    val collapseStay: Boolean = true,
    val swipeNav: Boolean = false,
    /** A long pull down from the top of a page loads it again. */
    val pullRefresh: Boolean = true,
    /** Holding a link shows the page behind it at once, instead of offering to in the menu. */
    val peekAtOnce: Boolean = true,
    val miniPlayer: Boolean = true,
    val openApps: Boolean = true,
    /** 0 automatic, 1 light, 2 dark. */
    val appearance: Int = 0,
    /** The buttons at the bottom: 0 round ones on their own, 1 together with an address box on one panel. */
    val barStyle: Int = 0,
    /** With a game controller connected and the phone on its side, the buttons stay folded up. */
    val gaming: Boolean = true,
    /** A controller browses, instead of being left to the page. Kept on each device. */
    val padBrowse: Boolean = true,
    /** The tag that changes that, and how far down the edge it sits. */
    val padTag: Boolean = true,
    val padTagAt: Float = 0.5f,
    /** Holding Start and Select changes it as well, for when the screen is out of reach. */
    val padCombo: Boolean = true,
    /** Buttons that do something else than at first; see [padButtons]. */
    val padKeys: Map<String, String> = emptyMap(),
    val padLeft: String = "scroll",
    val padRight: String = "mouse",
    val padPointer: Int = 1,
    val padScroll: Int = 1,
    val devTools: Boolean = false,
    /** Look for new versions of the app by itself. */
    val updates: Boolean = true,
    /** Offer test versions as well. */
    val beta: Boolean = false,
    /** Language code; empty follows the phone. */
    val translateTo: String = "",
    /** Which buttons may appear beside the bar. */
    val smart: Set<String> = setOf("reader", "translate", "full", "pip", "downloads", "save"),
    /** The mini player's button came later than the others, so it has a place of its own: it is then on for everyone at first. */
    val miniButton: Boolean = true,
    /** Buttons that came later still and were turned off. Kept this way around, a new one is on for everyone at first. */
    val noButtons: Set<String> = emptySet(),
    val summarize: Boolean = true,
    /** What writes summaries on this phone: an [OfflineModel.id], [NANO], [OWN], [QUOTES], or empty for whatever the phone has. */
    val model: String = "",
    /** Tabs beside the page on a wide screen; null until someone shows or hides them. */
    val sideTabs: Boolean? = null,
    val readerTheme: Int = 0,
    val readerFont: String = "serif",
    val readerSize: Int = 100,
    val sites: SiteRule = SiteRule(blocking = true, js = true, desktop = false, dark = false, zoom = 100, reader = false, hideBar = false, downloads = true),
)

/** Every button that may appear beside the bar. */
val Prefs.buttons get() = (if (miniButton) smart + "mini" else smart) + (kinButtons - noButtons)
/** Those that lead to another app. */
val kinButtons = setOf("apollo", "gitstore", "notes")
fun Prefs.withButton(id: String, on: Boolean) = if (id == "mini") copy(miniButton = on) else if (id in kinButtons) copy(noButtons = if (on) noButtons - id else noButtons + id) else copy(smart = if (on) smart + id else smart - id)

@Serializable
data class Saved(
    val prefs: Prefs = Prefs(),
    val tabs: List<Tab> = emptyList(),
    val current: String? = null,
    val closed: List<Closed> = emptyList(),
    val history: List<Visit> = emptyList(),
    val pins: List<Pin> = emptyList(),
    val spaces: List<Space> = listOf(Space("Bookmarks", "bookmark", 0)),
    val rules: Map<String, SiteRule> = emptyMap(),
    val downloads: List<Download> = emptyList(),
    val welcomed: Boolean = false,
    /** Set on a phone that has never had the app, until its welcome is over. Someone who updates isn't greeted. */
    val greet: Boolean = false,
    /** Pages waiting for the browser on the computer to fetch them. */
    val outbox: List<Sent> = emptyList(),
    val computers: List<Computer> = emptyList(),
    /** Someone said no to connecting a computer from the bookmarks. */
    val deskShy: Boolean = false,
    /** Until when the phone answers computers that aren't paired yet, to hand out the extension. */
    val deskUntil: Long = 0,
    /** How tall the keyboard is, by the height of the screen, so search can open to its full height at once. */
    val keyboards: Map<Int, Int> = emptyMap(),
) {
    fun rule(host: String?): SiteRule {
        val g = prefs.sites
        val s = rules[host] ?: return g
        return s.copy(
            blocking = s.blocking ?: g.blocking, js = s.js ?: g.js, desktop = s.desktop ?: g.desktop, dark = s.dark ?: g.dark,
            zoom = s.zoom ?: g.zoom, reader = s.reader ?: g.reader, hideBar = s.hideBar ?: g.hideBar, downloads = s.downloads ?: g.downloads,
        )
    }
}

// Folder trees are immutable, so edits rebuild the path to the node.
fun List<Node>.without(id: String): List<Node> = filter { it.id != id }.map { it.copy(children = it.children.without(id)) }
fun List<Node>.replaced(id: String, f: (Node) -> Node): List<Node> = map { if (it.id == id) f(it) else it.copy(children = it.children.replaced(id, f)) }
fun List<Node>.flat(): List<Node> = flatMap { if (it.url != null) listOf(it) else it.children.flat() }

/** The nodes with these [ids], without the ones that come along inside another. */
fun List<Node>.chosen(ids: Set<String>): List<Node> = flatMap { if (it.id in ids) listOf(it) else it.children.chosen(ids) }
private fun List<Node>.has(id: String): Boolean = any { it.id == id || it.children.has(id) }
/** The folder [id] is in, or null for the top of the list. */
fun parentOf(l: List<Node>, id: String): String? { for (n in l) if (n.url == null) { if (n.children.any { it.id == id }) return n.id; parentOf(n.children, id)?.let { return it } }; return null }

/** Puts [nodes] at the bottom of a [folder], or of the whole [space], taking them away from wherever they were. */
fun List<Space>.placed(nodes: List<Node>, space: String, folder: String?): List<Space> = if (none { it.id == space }) this else map { s ->
    val left = nodes.fold(s.items) { l, n -> l.without(n.id) }
    if (s.id != space) s.copy(items = left) else s.copy(items = if (folder == null || !left.has(folder)) left + nodes else left.replaced(folder) { it.copy(children = it.children + nodes) })
}

/** Puts [n] in [folder], or at the top level, right below [after] or else first. */
fun List<Node>.put(n: Node, folder: String?, after: String?): List<Node> {
    val left = without(n.id); fun at(l: List<Node>) = l.toMutableList().apply { add(l.indexOfFirst { it.id == after } + 1, n) }
    return if (folder == null) at(left) else if (!left.has(folder)) this else left.replaced(folder) { it.copy(children = at(it.children)) }
}

/** Where something let go of between the rows of a list with folders ends up. [depth] is how far in that is. */
data class Landing(val depth: Int, val folder: String?, val after: String?)

/**
 * [rows] is what the list shows from top to bottom and how far in each of them is, with what is carried ([me]) among them. Below the
 * last thing in a folder can mean in it as well as after it, which is what [want], the depth it is held at, decides.
 */
fun landing(rows: List<Pair<Node, Int>>, me: String, want: Int, open: Collection<String>): Landing {
    val i = rows.indexOfFirst { it.first.id == me }; val above = rows.take(i.coerceAtLeast(0))
    val most = above.lastOrNull()?.let { (n, d) -> if (n.url == null && n.id in open) d + 1 else d } ?: 0
    val depth = want.coerceIn(minOf(rows.getOrNull(i + 1)?.second ?: 0, most), most)
    val near = above.lastOrNull { it.second <= depth }?.takeIf { it.second == depth }?.first?.id
    return Landing(depth, if (depth == 0) null else above.last { it.second == depth - 1 }.first.id, near)
}

/** The space everyone used to start with, as long as nobody has made it their own, is now simply called Bookmarks. */
fun Saved.renewed(): Saved = spaces.singleOrNull()?.takeIf { it.name == "Home" && it.icon == "home" && it.color == 0xFF2E7D5B && !it.locked }?.let { copy(spaces = listOf(it.copy(name = "Bookmarks", icon = "bookmark", color = 0))) } ?: this

/** Adds the shortcuts everyone starts with, once, below any there already are. */
fun Prefs.given(): Prefs {
    val new = (if (shortcutsGiven) emptyMap() else firstShortcuts) + if (moreShortcutsGiven) emptyMap() else moreShortcuts
    return if (new.isEmpty()) this else copy(shortcutsGiven = true, moreShortcutsGiven = true, shortcuts = shortcuts + new.filterKeys { k -> shortcuts.keys.none { it.equals(k, true) } })
}
