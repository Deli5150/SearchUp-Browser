package app.mobilebrowser.core

private val token = Regex("""<H3[^>]*>(.*?)</H3>|<A\s[^>]*?HREF="([^"]*)"[^>]*>(.*?)</A>|<DL>|</DL>""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))

private fun plain(s: String) = s.replace(Regex("<[^>]+>"), "").replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"").replace("&#39;", "'").replace("&amp;", "&").trim()

/** Reads the bookmarks file every desktop browser can export. */
fun parseBookmarks(html: String): List<Node> {
    class Folder(val name: String) { val items = ArrayList<Node>() }
    val stack = ArrayDeque(listOf(Folder("")))
    var pending: String? = null
    for (m in token.findAll(html)) {
        val t = m.value.uppercase()
        when {
            t.startsWith("<H3") -> pending = plain(m.groupValues[1])
            t == "<DL>" -> stack.addLast(Folder(pending ?: "")).also { pending = null }
            t == "</DL>" -> if (stack.size > 1) {
                val f = stack.removeLast()
                if (f.name.isEmpty()) stack.last().items += f.items else stack.last().items += Node(f.name, children = f.items)
            }
            else -> plain(m.groupValues[2]).takeIf { it.startsWith("http") }?.let { stack.last().items += Node(plain(m.groupValues[3]).ifEmpty { it }, it) }
        }
    }
    while (stack.size > 1) { val f = stack.removeLast(); stack.last().items += f.items }
    return stack.last().items
}

/** What a file held, and whether it was the zip file Google makes of someone's Chrome data. */
class Found(val marks: List<Node>, val zip: Boolean)

/** Reads a bookmarks file, or the one inside a zip file. Of everything else in there, such as the history, nothing is kept. */
fun findBookmarks(from: java.io.InputStream): Found {
    val max = 64 shl 20; val i = from.buffered(); i.mark(4); val zip = i.read() == 'P'.code && i.read() == 'K'.code; i.reset()
    if (!zip) return Found(parseBookmarks(i.readNBytes(max).decodeToString()), false)
    val z = java.util.zip.ZipInputStream(i); var best = emptyList<Node>(); var named = false
    while (true) {
        val name = (z.nextEntry ?: break).name.lowercase()
        if (!name.endsWith(".html") && !name.endsWith(".htm")) continue
        // The reading list is written the same way. File names follow the account's language, so without the word the longest list it is.
        val sure = "bookmark" in name.substringAfterLast('/'); if (named && !sure) continue
        val got = parseBookmarks(z.readNBytes(max).decodeToString())
        if (sure && !named || got.flat().size > best.flat().size) { best = got; named = sure }
    }
    return Found(best, true)
}

/** Adds [more], without what is here already. Folders of the same name become one. */
fun List<Node>.joined(more: List<Node>): List<Node> {
    val have = flat().mapTo(HashSet()) { it.url }
    fun fresh(l: List<Node>): List<Node> = l.mapNotNull { n -> if (n.url != null) n.takeIf { it.url !in have } else fresh(n.children).takeIf { it.isNotEmpty() }?.let { n.copy(children = it) } }
    fun put(to: List<Node>, l: List<Node>): List<Node> = l.fold(to) { all, n ->
        val at = if (n.url != null) -1 else all.indexOfFirst { it.url == null && it.title == n.title }
        if (at < 0) all + n else all.toMutableList().also { it[at] = it[at].copy(children = put(it[at].children, n.children)) }
    }
    return put(this, fresh(more))
}
