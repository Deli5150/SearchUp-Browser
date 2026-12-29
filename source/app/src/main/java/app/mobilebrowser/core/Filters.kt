package app.mobilebrowser.core

/** What a request is for. One request can be several when the web view doesn't say. */
object Kind {
    const val SCRIPT = 1; const val IMAGE = 2; const val STYLE = 4; const val FRAME = 8; const val FETCH = 16; const val MEDIA = 32; const val FONT = 64; const val OTHER = 128
    const val POPUP = 256
    const val ANY = 255
    val names = mapOf("script" to SCRIPT, "image" to IMAGE, "stylesheet" to STYLE, "css" to STYLE, "subdocument" to FRAME, "frame" to FRAME, "xmlhttprequest" to FETCH, "xhr" to FETCH,
        "media" to MEDIA, "font" to FONT, "other" to OTHER, "ping" to OTHER, "beacon" to OTHER, "websocket" to OTHER, "object" to OTHER, "popup" to POPUP, "popunder" to POPUP)
}

/** One network rule in Adblock Plus syntax, as used by EasyList, uBlock Origin and AdGuard. */
private class Rule(raw: String) {
    var ok = true; var kinds = 0; var party = 0; var important = false
    var on: List<String>? = null; var off: List<String>? = null; var deny: List<String>? = null
    var atHost = false; var atStart = false; var atEnd = false
    val text: String
    private val regex: Regex?

    init {
        val (body, opts) = split(raw)
        var not = 0
        for (o in opts) {
            val v = o.substringAfter('=', ""); val k = o.substringBefore('=')
            val bare = k.removePrefix("~"); val no = k.length != bare.length
            when {
                bare in Kind.names -> if (no) not = not or Kind.names.getValue(bare) else kinds = kinds or Kind.names.getValue(bare)
                bare == "third-party" || bare == "3p" || bare == "strict3p" -> party = if (no) 2 else 1
                bare == "first-party" || bare == "1p" || bare == "strict1p" -> party = if (no) 1 else 2
                k == "domain" || k == "from" -> { val l = v.lowercase().split('|').filter { it.isNotEmpty() && it[0] != '/' }; on = l.filter { it[0] != '~' }.ifEmpty { null }; off = l.filter { it[0] == '~' }.map { it.drop(1) }.ifEmpty { null }; if (l.isEmpty()) ok = false }
                k == "denyallow" -> deny = v.lowercase().split('|')
                k == "important" -> important = true
                k == "all" -> kinds = kinds or Kind.ANY or Kind.POPUP
                k == "document" || k == "doc" -> kinds = kinds or Kind.POPUP
                k == "match-case" || k == "redirect" || k == "rewrite" || k == "_" -> {}
                else -> ok = false // Rules that edit requests instead of stopping them.
            }
        }
        if (kinds == 0) kinds = Kind.ANY and not.inv()
        var t = body
        if (t.length > 2 && t[0] == '/' && t.endsWith("/")) {
            regex = runCatching { Regex(t.substring(1, t.length - 1), RegexOption.IGNORE_CASE) }.getOrNull(); if (regex == null) ok = false; text = ""
        } else {
            regex = null
            if (t.startsWith("||")) { atHost = true; t = t.substring(2) } else if (t.startsWith("|")) { atStart = true; t = t.substring(1) }
            if (t.endsWith("|")) { atEnd = true; t = t.dropLast(1) }
            text = t.trim('*').lowercase()
        }
    }

    /** [url] is lower case; the host sits from [h0] to [h1]. */
    fun matches(url: String, raw: String, h0: Int, h1: Int, host: String, page: String?, foreign: Boolean, kind: Int): Boolean {
        if (!ok || kinds and kind == 0) return false
        if (party == 1 && !foreign || party == 2 && foreign) return false
        on?.let { l -> if (page == null || l.none { inside(page, it) }) return false }
        off?.let { l -> if (page != null && l.any { inside(page, it) }) return false }
        deny?.let { l -> if (l.any { inside(host, it) }) return false }
        if (regex != null) return regex.containsMatchIn(raw)
        if (text.isEmpty()) return true
        if (atStart) return fits(url, 0, 0)
        if (atHost) {
            var i = h0
            while (true) { if (fits(url, i, 0)) return true; i = url.indexOf('.', i) + 1; if (i <= 0 || i >= h1) return false }
        }
        val c = text[0]
        for (i in url.indices) if ((c == '^' || url[i] == c) && fits(url, i, 0)) return true
        return false
    }

    private fun fits(u: String, from: Int, at: Int): Boolean {
        var i = from; var j = at
        while (j < text.length) {
            val c = text[j]
            if (c == '*') { while (j < text.length && text[j] == '*') j++; if (j == text.length) return true; for (k in i..u.length) if (fits(u, k, j)) return true; return false }
            if (i == u.length) return c == '^' && j == text.length - 1
            val x = u[i]
            if (c == '^') { if (x.isLetterOrDigit() || x == '_' || x == '-' || x == '.' || x == '%') return false } else if (x != c) return false
            i++; j++
        }
        return !atEnd || i == u.length
    }

    companion object {
        fun split(raw: String): Pair<String, List<String>> {
            // A '$' inside a regular expression isn't the start of the options.
            val d = if (raw.length > 1 && raw[0] == '/' && raw.endsWith("/")) -1 else raw.lastIndexOf('$')
            if (d < 0 || d == raw.length - 1 || raw[0] == '/' && raw.lastIndexOf('/') > d && raw.lastIndexOf('/') == raw.length - 1) return raw to emptyList()
            return raw.substring(0, d) to raw.substring(d + 1).split(',').map { it.trim() }.filter { it.isNotEmpty() }
        }
    }
}

/** True when [host] is [domain] or under it. "google.*" stands for every ending. */
private fun inside(host: String, domain: String): Boolean {
    if (domain.endsWith(".*")) { val stem = domain.dropLast(1); val i = host.indexOf(stem); return i == 0 && '.' !in host.substring(stem.length).removeSuffix(".uk").removePrefix("co.").removePrefix("com.") || i > 0 && host[i - 1] == '.' && inside(host.substring(i), domain) }
    return host == domain || host.length > domain.length && host.endsWith(domain) && host[host.length - domain.length - 1] == '.'
}

/** Rules filed under the rarest word each one must contain, so a request is only compared with a handful of them. */
private class Index {
    private val words = HashMap<String, ArrayList<Any>>(1 shl 14)
    private val loose = ArrayList<Any>()
    var size = 0; private set

    fun add(raw: String) {
        size++
        val body = Rule.split(raw).first.lowercase()
        var best: String? = null; var count = Int.MAX_VALUE
        if (body.isNotEmpty() && body[0] != '/' || !body.endsWith("/")) each(body) { a, b ->
            // A word cut short by a wildcard or an open end may be longer in the real address.
            val left = a > 0 && body[a - 1] != '*'; val right = b < body.length && body[b] != '*'
            if (left && right && b - a > 1) { val w = body.substring(a, b); val n = words[w]?.size ?: 0; if (n < count || n == count && w.length > best!!.length) { best = w; count = n } }
        }
        val w = best
        if (w == null) loose += raw else words.getOrPut(w) { ArrayList(1) } += raw
    }

    fun find(url: String, raw: String, h0: Int, h1: Int, host: String, page: String?, foreign: Boolean, kind: Int, bad: Set<String>, important: Boolean = false): Boolean {
        fun any(l: ArrayList<Any>): Boolean {
            for (i in l.indices) {
                var r = l[i]
                // Most rules are never looked at, so they stay as text until the first time one is.
                if (r is String) { val made = Rule(r); if (r in bad) made.ok = false; l[i] = made; r = made }
                r as Rule
                if ((!important || r.important) && r.matches(url, raw, h0, h1, host, page, foreign, kind)) return true
            }
            return false
        }
        if (any(loose)) return true
        var hit = false
        each(url) { a, b -> if (!hit && b - a > 1) words[url.substring(a, b)]?.let { if (any(it)) hit = true } }
        return hit
    }

    fun join(o: Index) { size += o.size; loose.addAll(o.loose); for ((w, l) in o.words) { val mine = words[w]; if (mine == null) words[w] = l else mine.addAll(l) } }

    private inline fun each(s: String, f: (Int, Int) -> Unit) {
        var i = 0
        while (i < s.length) {
            if (!word(s[i])) { i++; continue }
            val a = i; while (i < s.length && word(s[i])) i++
            f(a, i)
        }
    }
    private fun word(c: Char) = c in 'a'..'z' || c in '0'..'9' || c == '%'
}

/** Rule for a page: a scriptlet with its arguments, or a selector that needs more than CSS. */
class Extra(val name: String, val args: List<String>)

/** Everything a page needs besides stopped requests. */
class Dressing(val css: List<String>, val common: Boolean, val scripts: List<Extra>, val steps: List<String>)

/** Ad and tracker rules: addresses to stop, boxes to hide and small scripts that switch ads off inside a page. */
class Filters {
    private val any = HashSet<String>()
    private val third = HashSet<String>()
    private val allow = HashSet<String>()
    private val stop = Index(); private val spare = Index()
    private val bad = HashSet<String>()
    private val pages = ArrayList<Pair<Rule, Int>>()

    private val generic = LinkedHashSet<String>()
    private val perHost = HashMap<String, MutableList<String>>()
    private val exceptions = HashMap<String, MutableSet<String>>()
    val size get() = any.size + third.size + stop.size

    fun add(text: String): Filters {
        var skip = 0
        text.lineSequence().forEach { raw ->
            // uBlock lists carry sections meant for other browsers.
            if (raw.startsWith("!#if")) { if (skip > 0 || !holds(raw.substring(4))) skip++ else depth++ }
            else if (raw.startsWith("!#endif")) { if (skip > 0) skip-- else if (depth > 0) depth-- }
            else if (raw.startsWith("!#else")) { if (skip == 1) { skip = 0; depth++ } else if (skip == 0 && depth > 0) { depth--; skip = 1 } }
            else if (skip == 0) line(raw)
        }
        depth = 0
        return this
    }
    private var depth = 0

    /** Takes over the rules of [o], which was filled by itself so that several lists can be read at once. */
    fun join(o: Filters): Filters {
        any.addAll(o.any); third.addAll(o.third); allow.addAll(o.allow); bad.addAll(o.bad); pages.addAll(o.pages); generic.addAll(o.generic); stop.join(o.stop); spare.join(o.spare)
        for ((h, l) in o.perHost) { val mine = perHost[h]; if (mine == null) perHost[h] = l else mine.addAll(l) }
        for ((h, l) in o.exceptions) { val mine = exceptions[h]; if (mine == null) exceptions[h] = l else mine.addAll(l) }
        return this
    }
    private fun holds(c: String): Boolean {
        val on = setOf("env_chromium", "env_mobile", "cap_user_stylesheet", "ext_ublock", "true", "adguard_ext_chromium")
        fun one(t: String) = t.trim().let { if (it.startsWith("!")) it.drop(1).trim() !in on else it in on }
        return c.replace("(", "").replace(")", "").split("||").any { g -> g.split("&&").all(::one) }
    }

    private fun line(raw: String) {
        val l = raw.trim()
        if (l.length < 3 || l[0] == '!' || l[0] == '[' || l.startsWith("# ")) return
        val h = l.indexOf('#')
        if (h >= 0 && h < l.length - 2) {
            val mark = marks.firstOrNull { l.startsWith(it, h) }
            if (mark != null) return cosmetic(l.substring(0, h), l.substring(h + mark.length).trim(), '@' in mark)
            if (l.startsWith("#\$", h) || l.startsWith("#%#", h) || l.startsWith("#@\$", h) || l.startsWith("#@%", h)) return
        }
        if (l.endsWith("badfilter")) { bad += l.removeSuffix("badfilter").trimEnd(',', '$'); return }
        val exception = l.startsWith("@@")
        val r = if (exception) l.substring(2) else l
        val (body, opts) = Rule.split(r)
        if (exception) {
            // Exceptions for whole pages: no blocking at all, or no hiding.
            var mode = 0; val rest = ArrayList<String>()
            for (o in opts) when (o) { "document", "doc" -> mode = mode or 1; "generichide", "ghide" -> mode = mode or 2; "elemhide", "ehide" -> mode = mode or 4; "specifichide", "shide" -> mode = mode or 8; else -> rest += o }
            if (mode != 0) { val x = Rule(if (rest.isEmpty()) body else body + "$" + rest.joinToString(",")); if (x.ok) pages += x to mode; return }
        }
        if (body.startsWith("||")) {
            val host = body.substring(2).removeSuffix("^")
            if ('.' in host && host.all { it.isLetterOrDigit() || it == '.' || it == '-' || it == '_' }) when {
                opts.isEmpty() -> if (body.endsWith("^")) { (if (exception) allow else any) += host.lowercase(); return }
                exception -> {}
                opts == thirdOnly || opts == thirdShort -> if (body.endsWith("^")) { third += host.lowercase(); return }
            }
        }
        if (body.length < 3 && opts.none { it.startsWith("domain=") || it.startsWith("from=") }) return
        (if (exception) spare else stop).add(r)
    }

    private fun cosmetic(where: String, what: String, exception: Boolean) {
        if (what.isEmpty() || what[0] == '^') return
        var sel = what.replace(":-abp-has(", ":has(")
        if (!sel.startsWith("+js(")) {
            // Selectors end up inside a stylesheet, so anything that could close the rule is refused.
            if ('{' in sel || '}' in sel || "/*" in sel) return
            sel = sel.replace(":-abp-contains(", ":has-text(").replace(":contains(", ":has-text(")
        }
        val hosts = where.lowercase().split(',').map { it.trim() }.filter { it.isNotEmpty() }
        if (hosts.any { it[0] == '/' }) return
        if (exception) { for (x in hosts.ifEmpty { listOf("") }) exceptions.getOrPut(x.removePrefix("www.")) { HashSet(2) } += sel; return }
        val yes = hosts.filter { it[0] != '~' }
        for (x in hosts) if (x[0] == '~') exceptions.getOrPut(x.drop(1)) { HashSet(2) } += sel
        if (yes.isEmpty()) { if (!sel.startsWith("+js(") && !special(sel)) generic += sel }
        else for (x in yes) perHost.getOrPut(x.removePrefix("www.")) { ArrayList(1) } += sel
    }

    /** True when the request should not go out. */
    fun blocks(url: String, page: String?, kind: Int = Kind.ANY): Boolean {
        val host = hostRaw(url) ?: return false
        val foreign = page == null || baseDomain(host) != baseDomain(page)
        val low = url.lowercase(); val h0 = low.indexOf("://") + 3; val h1 = h0 + host.length
        var hit = false; var free = false
        // Whole-domain rules aren't about pop-ups unless they say so, but a pop-up from an ad server is still an ad.
        var h = host
        while ('.' in h) { if (h in allow) free = true; if ((h in any || foreign && h in third) && h !in bad && "||$h^" !in bad) hit = true; h = h.substringAfter('.') }
        if (!hit) hit = stop.find(low, url, h0, h1, host, page, foreign, kind, bad)
        if (!hit) return false
        if (!free && !spare.find(low, url, h0, h1, host, page, foreign, kind, bad)) return true
        return stop.find(low, url, h0, h1, host, page, foreign, kind, bad, important = true)
    }

    fun mode(url: String): Int {
        val host = hostRaw(url) ?: return 0; val low = url.lowercase(); val h0 = low.indexOf("://") + 3
        return pages.fold(0) { m, (r, k) -> if (r.matches(low, url, h0, h0 + host.length, host, host, false, Kind.ANY)) m or k else m }
    }
    /** Pages the lists say to leave alone entirely, such as an ad company's own dashboard. */
    fun spares(url: String) = mode(url) and 1 != 0

    val common: List<String> by lazy { val no = exceptions[""].orEmpty(); generic.filter { it !in no } }

    fun dress(url: String): Dressing {
        val host = hostRaw(url) ?: return Dressing(emptyList(), false, emptyList(), emptyList())
        val m = mode(url); val out = LinkedHashSet<String>(); val no = HashSet<String>()
        val base = baseDomain(host); val stem = base.substringBefore('.')
        val names = ArrayList<String>(); var h = host
        while ('.' in h) { names += h; h = h.substringAfter('.') }
        h = host.removeSuffix(base) + stem
        while (true) { names += "$h.*"; if ('.' !in h) break; h = h.substringAfter('.') }
        for (n in names) { perHost[n]?.let(out::addAll); exceptions[n]?.let(no::addAll) }
        if (m and 1 != 0) return Dressing(emptyList(), false, emptyList(), emptyList())
        val js = out.filter { it.startsWith("+js(") && it !in no && "+js()" !in no }.mapNotNull(::scriptlet)
        val own = if (m and 12 != 0) emptyList() else out.filter { !it.startsWith("+js(") && it !in no }
        val css = own.filterNot(::special)
        // The shared rules are long and nearly always the same, so they're only written out again where a site needs some left out.
        val shared = m and 6 == 0; val changed = shared && no.any { it in generic }
        return Dressing(if (changed) css + common.filter { it !in no } else css, shared && !changed, js, own.filter(::special))
    }

    private fun special(s: String) = steps.any { it in s }

    private fun scriptlet(s: String): Extra? {
        val body = s.removePrefix("+js(").removeSuffix(")"); val parts = ArrayList<String>(); val b = StringBuilder(); var q = 0.toChar(); var i = 0
        while (i < body.length) {
            val c = body[i]
            if (c == '\\' && i + 1 < body.length) { if (body[i + 1] == ',') b.append(',') else b.append(c).append(body[i + 1]); i += 2; continue }
            if (q == 0.toChar() && b.isBlank() && (c == '\'' || c == '"' || c == '`') && body.indexOf(c, i + 1).let { e -> e > 0 && body.substring(e + 1).trimStart().let { it.isEmpty() || it[0] == ',' } }) { q = c; b.clear() }
            else if (c == q && q != 0.toChar()) { q = 1.toChar() }
            else if (c == ',' && (q == 0.toChar() || q == 1.toChar())) { parts += if (q == 1.toChar()) b.toString() else b.toString().trim(); b.clear(); q = 0.toChar() }
            else if (q != 1.toChar()) b.append(c)
            i++
        }
        parts += if (q == 1.toChar()) b.toString() else b.toString().trim()
        return parts.firstOrNull()?.takeIf { it.isNotEmpty() }?.let { Extra(it.removeSuffix(".js"), parts.drop(1)) }
    }

    private companion object {
        val marks = listOf("##", "#@#", "#?#", "#@?#")
        val thirdOnly = listOf("third-party"); val thirdShort = listOf("3p")
        val steps = listOf(":has-text(", ":upward(", ":remove(", ":style(", ":matches-", ":xpath(", ":min-text-length(", ":others(", ":watch-attr(", ":nth-ancestor(", ":remove-attr(", ":remove-class(", ":if(", ":if-not(", ":-abp-properties(", ":shadow(", ":matches(")
    }
}

/** The host in an address, by position only: these come from the web engine already checked, a few thousand times per page. */
private fun hostRaw(u: String): String? {
    val a = u.indexOf("://"); if (a < 0) return null
    var e = a + 3; while (e < u.length && u[e] != '/' && u[e] != '?' && u[e] != '#') e++
    val s = u.substring(a + 3, e).substringAfterLast('@'); return s.substringBeforeLast(':', s).takeIf { it.isNotEmpty() }?.lowercase()
}

class FilterList(val id: String, val name: String, val about: String, vararg val urls: String)

private const val UBLOCK = "https://ublockorigin.github.io/uAssets/filters"
val filterLists = listOf(
    FilterList("ads", "Ads", "EasyList, uBlock Origin, AdGuard's list for phones and Peter Lowe's ad servers", "https://easylist.to/easylist/easylist.txt", "$UBLOCK/filters.txt", "$UBLOCK/filters-mobile.txt", "$UBLOCK/quick-fixes.txt", "$UBLOCK/unbreak.txt",
        "https://filters.adtidy.org/extension/ublock/filters/11.txt", "https://pgl.yoyo.org/adservers/serverlist.php?hostformat=adblockplus&showintro=1&mimetype=plaintext"),
    FilterList("trackers", "Trackers", "EasyPrivacy, for analytics and profiling", "https://easylist.to/easylist/easyprivacy.txt", "$UBLOCK/privacy.txt"),
    FilterList("cookies", "Cookie notices", "Hides consent banners that are left after saying no", "https://secure.fanboy.co.nz/fanboy-cookiemonster.txt"),
    FilterList("annoyances", "Annoyances", "Newsletter boxes, app prompts and social buttons", "https://secure.fanboy.co.nz/fanboy-annoyance.txt"),
    FilterList("malware", "Malware sites", "URLhaus addresses that hand out malware", "https://malware-filter.gitlab.io/malware-filter/urlhaus-filter-agh-online.txt"),
    FilterList("phishing", "Scam sites", "Known phishing pages", "https://malware-filter.gitlab.io/malware-filter/phishing-filter-agh.txt"),
)

/** Services that only check a visitor is a person. Stop any part of one and the site behind it never opens. */
const val HUMAN = "@@||awswaf.com^\n@@||captcha-delivery.com^\n@@||challenges.cloudflare.com^\n@@||hcaptcha.com^"
