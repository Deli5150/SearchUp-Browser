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
