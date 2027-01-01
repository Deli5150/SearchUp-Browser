package app.mobilebrowser.core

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
class Found(val marks: List<Node>, val left: Int = 0, val zip: Boolean = false)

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

/** Reads a bookmarks file, or the one inside a zip file. Of everything else in there, such as the history, nothing is kept. */
fun findBookmarks(from: java.io.InputStream): Found {
    val max = 64 shl 20; val i = from.buffered(); i.mark(4); val zip = i.read() == 'P'.code && i.read() == 'K'.code; i.reset()
    // Browsers list their own folders even with nothing in them.
    fun Found.tidy(zip: Boolean) = Found(marks.filter { it.url != null || it.children.isNotEmpty() }.let { if (zip) it.namedAsChrome() else it }, left, zip)
    if (!zip) return readMarks(i.readNBytes(max).decodeToString()).tidy(false)
    val z = java.util.zip.ZipInputStream(i); var best = Found(emptyList()); var named = false
    while (true) {
        val name = (z.nextEntry ?: break).name.lowercase()
        if (!name.endsWith(".html") && !name.endsWith(".htm")) continue
        // The reading list is written the same way. File names follow the account's language, so without the word the longest list it is.
        val sure = "bookmark" in name.substringAfterLast('/'); if (named && !sure) continue
        val got = readMarks(z.readNBytes(max).decodeToString())
        if (sure && !named || got.marks.flat().size > best.marks.flat().size) { best = got; named = sure }
    }
    return best.tidy(true)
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
