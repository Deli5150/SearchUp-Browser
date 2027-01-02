package app.mobilebrowser.core

import java.io.ByteArrayOutputStream
import java.io.EOFException
import java.io.IOException
import java.io.InputStream
import java.util.zip.ZipException
import java.util.zip.ZipInputStream

private val entity = Regex("&(#[0-9]{1,7}|#[xX][0-9a-fA-F]{1,6}|[a-zA-Z]+);")
private val href = Regex("""\bHREF\s*=\s*(?:"([^"]*)"|'([^']*)'|([^\s"'>]+))""", RegexOption.IGNORE_CASE)

private fun decoded(s: String) = entity.replace(s) { m ->
    val e = m.groupValues[1]
    when {
        e[0] == '#' -> (if (e[1] in "xX") e.drop(2).toInt(16) else e.drop(1).toInt()).takeIf { Character.isValidCodePoint(it) && it > 0 }?.let { String(Character.toChars(it)) } ?: m.value
        else -> when (e.lowercase()) { "amp" -> "&"; "lt" -> "<"; "gt" -> ">"; "quot" -> "\""; "apos" -> "'"; "nbsp" -> " "; else -> m.value }
    }
}
private fun plain(s: String) = decoded(s.replace(Regex("</?[a-zA-Z][^>]*>"), "")).replace(Regex("\\s+"), " ").trim()

/** What a file held: [marks] just as they were laid out, and how many were [left] out as no browser page is behind them. [zip] is Google's file of someone's Chrome data. */
class Found(val marks: List<Node>, val left: Int = 0, val zip: Boolean = false) {
    /** Empty folders can be nested several levels deep in a valid export. */
    fun hasBookmarks(): Boolean {
        fun containsLink(nodes: List<Node>): Boolean = nodes.any { it.url != null || containsLink(it.children) }
        return containsLink(marks)
    }
}

/** Reads the bookmarks file every browser can export. Every folder and every bookmark keeps its place, also those that are there twice. */
fun parseBookmarks(html: String): List<Node> = readMarks(html).marks

private fun readMarks(html: String): Found {
    class Folder(val name: String) { val items = ArrayList<Node>() }
    val stack = ArrayDeque(listOf(Folder(""))); var pending: String? = null; var left = 0; var i = 0
    fun flush() { pending?.let { stack.last().items += Node(it) }; pending = null }
    fun shut() { flush(); val f = stack.removeLast(); if (f.name.isEmpty()) stack.last().items += f.items else stack.last().items += Node(f.name, children = f.items) }
    /** What is written up to the closing [tag], after which reading goes on. */
    fun text(tag: String): String { val e = html.indexOf("</$tag", i, true).let { if (it < 0) html.length else it }; return plain(html.substring(i, e)).also { i = e } }
    while (true) {
        val at = html.indexOf('<', i); if (at < 0) break
        if (html.startsWith("<!--", at)) { i = html.indexOf("-->", at).let { if (it < 0) html.length else it + 3 }; continue }
        // An address or a name in quotes may have a > in it.
        var e = at + 1; var quote = 0.toChar()
        while (e < html.length && (quote != 0.toChar() || html[e] != '>')) { val c = html[e]; if (quote != 0.toChar()) { if (c == quote) quote = 0.toChar() } else if ((c == '"' || c == '\'') && html[e - 1] == '=') quote = c; e++ }
        if (e >= html.length) e = html.indexOf('>', at).let { if (it < 0) html.length - 1 else it }
        val tag = html.substring(at + 1, e); i = e + 1
        when (tag.takeWhile { it == '/' || it.isLetterOrDigit() }.uppercase()) {
            "H3" -> { flush(); pending = text("H3").ifEmpty { "Folder" } }
            "DL" -> { stack.addLast(Folder(pending ?: "")); pending = null }
            "/DL" -> if (stack.size > 1) shut()
            "A" -> {
                flush(); val u = href.find(tag)?.let { m -> decoded(m.groupValues.drop(1).first { it.isNotEmpty() || m.groupValues.drop(1).all(String::isEmpty) }).trim() }.orEmpty(); val name = text("A")
                if (u.startsWith("http://", true) || u.startsWith("https://", true)) stack.last().items += Node(name.ifEmpty { u }, u) else left++
            }
        }
    }
    while (stack.size > 1) shut(); flush()
    return Found(stack.last().items, left)
}

class BookmarkTooLarge : IOException("Bookmark HTML exceeds the size limit")
class BookmarkChoice(val entries: List<String>) : IOException("Choose the bookmarks file in this archive")

/** Bound the uncompressed bytes, including when the provider or ZIP has no size information. */
internal fun InputStream.readBookmarkHtml(limit: Int = 64 shl 20): String {
    val out = ByteArrayOutputStream()
    val buffer = ByteArray(8192)
    while (true) {
        val n = read(buffer)
        if (n < 0) return out.toString("UTF-8")
        if (n > limit - out.size()) throw BookmarkTooLarge()
        out.write(buffer, 0, n)
    }
}

// Takeout translates filenames. The reading list uses the same HTML format as bookmarks.
private val bookmarkNames = setOf(
    "bookmarks", "lesezeichen", "marcadores", "favoritos", "favoris", "preferiti",
    "bladwijzers", "zakładki", "закладки", "ブックマーク", "书签", "書籤", "북마크"
)
private val otherNames = setOf(
    "archive_browser", "index", "reading list", "reading_list", "reading-list", "readinglist",
    "leseliste", "lista de lectura", "lista de leitura", "liste de lecture", "elenco di lettura",
    "leeslijst", "список для чтения", "リーディング リスト", "阅读清单", "閱讀清單", "읽기 목록"
)

private fun candidateName(name: String): String? {
    val path = name.replace('\\', '/').lowercase()
    if (!path.endsWith(".html") && !path.endsWith(".htm")) return null
    // Full Takeout archives may also contain HTML from other products.
    val parent = path.substringBeforeLast('/', "")
    if (parent.startsWith("takeout/") && parent.substringAfter('/').substringBefore('/') != "chrome") return null
    val file = path.substringAfterLast('/').substringBeforeLast('.')
    return file.takeUnless { it in otherNames || it.startsWith("._") }
}

/** Return the HTML only when identified by name or chosen explicitly. Never guess by link count. */
private fun ZipInputStream.bookmarkEntry(selectedEntry: String?): String? {
    val known = mutableListOf<String>()
    val unknown = mutableListOf<String>()
    var html: String? = null
    var entry = nextEntry ?: throw ZipException("Missing ZIP entry")
    while (true) {
        val name = entry.name
        val file = candidateName(name)
        if (file != null && (selectedEntry == null || name == selectedEntry)) {
            if (selectedEntry != null) return readBookmarkHtml()
            if (file in bookmarkNames) {
                known += name
                if (known.size == 1) html = readBookmarkHtml()
            } else unknown += name
        }
        entry = nextEntry ?: break
    }
    if (selectedEntry != null) throw ZipException("The selected file is no longer in the archive")
    if (known.size == 1) return html
    val choices = known.ifEmpty { unknown }
    if (choices.isNotEmpty()) throw BookmarkChoice(choices)
    return null
}

/** To resolve [BookmarkChoice], reopen the archive and pass the full chosen name as [selectedEntry]. */
fun findBookmarks(from: InputStream, selectedEntry: String? = null): Found {
    val input = from.buffered()
    input.mark(4)
    val zip = input.read() == 'P'.code && input.read() == 'K'.code
    val emptyZip = zip && input.read() == 5 && input.read() == 6
    input.reset()
    val html = when {
        !zip && selectedEntry != null -> throw ZipException("Expected a ZIP archive")
        !zip -> input.readBookmarkHtml()
        emptyZip -> {
            repeat(22) { if (input.read() == -1) throw ZipException("Incomplete ZIP header") }
            if (selectedEntry != null) throw ZipException("The selected file is no longer in the archive")
            return Found(emptyList(), zip = true)
        }
        else -> try {
            ZipInputStream(input).use { it.bookmarkEntry(selectedEntry) } ?: return Found(emptyList(), zip = true)
        } catch (e: EOFException) {
            throw ZipException("Incomplete ZIP archive").apply { initCause(e) }
        } catch (e: IllegalArgumentException) {
            throw ZipException("Invalid ZIP entry").apply { initCause(e) }
        }
    }
    val got = readMarks(html)
    // Browsers list their own folders even with nothing in them.
    val items = got.marks.filter { it.url != null || it.children.isNotEmpty() }
    return Found(if (zip) items.namedAsChrome() else items, got.left, zip)
}

/** Google's file has other names for Chrome's own folders than Chrome does on the phone. */
fun List<Node>.namedAsChrome() = map { n -> if (n.url != null) n else when (n.title) { "Synced Bookmarks" -> n.copy(title = "Mobile bookmarks"); "Bookmark Bar" -> n.copy(title = "Bookmarks bar"); "Other Bookmarks" -> n.copy(title = "Other bookmarks"); else -> n } }

/**
 * Adds [more], folder by folder. Only what is in the very same folder already is left out: a page that is also kept somewhere else
 * belongs in both. What is new goes below whatever comes before it in [more].
 */
fun List<Node>.joined(more: List<Node>): List<Node> {
    val out = toMutableList(); val used = HashSet<String>()
    fun twin(n: Node) = out.indexOfFirst { it.id !in used && (if (n.url != null) it.url == n.url else it.url == null && it.title == n.title) }
    var at = if (more.any { twin(it) >= 0 }) 0 else size
    for (n in more) {
        val i = twin(n)
        if (i >= 0) { if (n.url == null) out[i] = out[i].copy(children = out[i].children.joined(n.children)); used += out[i].id; at = i + 1 } else { out.add(at++, n); used += n.id }
    }
    return out
}
