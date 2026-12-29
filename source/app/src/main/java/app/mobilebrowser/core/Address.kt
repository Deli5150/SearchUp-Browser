package app.mobilebrowser.core

import java.net.URI
import java.net.URLEncoder

fun hostOf(url: String?): String? = runCatching {
    val rest = url?.substringAfter("://", "")?.takeIf { it.isNotEmpty() && url.startsWith("http") } ?: return null
    rest.substringBefore('/').substringBefore('?').substringBefore('#').substringAfterLast('@').substringBefore(':')
        .lowercase().removePrefix("www.").ifEmpty { null }
}.getOrNull()

private val secondLevel = setOf("co", "com", "org", "net", "ac", "gov", "edu", "ne", "or", "go")

/** Last two labels, or three under names like co.uk. Good enough for first/third-party checks without shipping the public suffix list. */
fun baseDomain(host: String): String {
    val p = host.split('.')
    if (p.size <= 2) return host
    val n = if (p.last().length == 2 && p[p.size - 2] in secondLevel) 3 else 2
    return p.takeLast(n).joinToString(".")
}

class Engine(val id: String, val name: String, val search: String, val suggest: String?, val note: String)

val engines = listOf(
    Engine("ddg", "DuckDuckGo", "https://duckduckgo.com/?q=%s", "https://duckduckgo.com/ac/?type=list&q=%s", "Doesn't keep a profile of your searches"),
    Engine("brave", "Brave Search", "https://search.brave.com/search?q=%s", "https://search.brave.com/api/suggest?q=%s", "Independent index, doesn't profile you"),
    Engine("kagi", "Kagi", "https://kagi.com/search?q=%s", "https://kagi.com/api/autosuggest?q=%s", "Paid and ad-free, needs a Kagi account"),
    Engine("ecosia", "Ecosia", "https://www.ecosia.org/search?q=%s", "https://ac.ecosia.org/autocomplete?type=list&q=%s", "Ad income funds tree planting"),
    Engine("google", "Google", "https://www.google.com/search?q=%s", "https://suggestqueries.google.com/complete/search?client=firefox&q=%s", "Ties searches to you when signed in"),
    Engine("bing", "Bing", "https://www.bing.com/search?q=%s", "https://api.bing.com/osjson.aspx?query=%s", "Run by Microsoft, personalises results"),
    Engine("qwant", "Qwant", "https://www.qwant.com/?q=%s", null, "Based in France, no suggestions here"),
)

val askServices = listOf(
    "Perplexity" to "https://www.perplexity.ai/search?q=%s",
    "ChatGPT" to "https://chatgpt.com/?q=%s",
    "Claude" to "https://claude.ai/new?q=%s",
    "Google AI Mode" to "https://www.google.com/search?udm=50&q=%s",
)

class SiteSearch(val name: String, val url: String, vararg val aliases: String)

/** The shortcuts everyone starts with. They can be changed and removed like any other. */
val firstShortcuts = mapOf(
    "Amazon" to "https://www.amazon.com/s?k=%s",
    "eBay" to "https://www.ebay.com/sch/i.html?_nkw=%s",
    "YouTube" to "https://m.youtube.com/results?search_query=%s",
)
/** These joined later, so they are handed out by themselves to those who had the first ones already. */
val moreShortcuts = mapOf(
    "Google" to "https://www.google.com/search?q=%s",
    "Google Images" to "https://www.google.com/search?udm=2&q=%s",
    "Wikipedia" to "https://en.wikipedia.org/w/index.php?search=%s",
    "Reddit" to "https://www.reddit.com/search/?q=%s",
    "X" to "https://x.com/search?q=%s",
    "GitHub" to "https://github.com/search?q=%s",
    "Wolfram Alpha" to "https://www.wolframalpha.com/input?i=%s",
)
/** What to type for them, until someone chooses something else. */
val firstKeys = mapOf("amazon" to "az", "ebay" to "eb", "youtube" to "yt", "google" to "g", "google images" to "gi", "wikipedia" to "w", "reddit" to "r", "x" to "x", "github" to "gh", "wolfram alpha" to "wa")
fun shortcutKey(name: String, keys: Map<String, String>): String = keys[name] ?: firstKeys[name.lowercase()] ?: ""

/** Known without being on anyone's list. */
val siteSearches = listOf(
    SiteSearch("Wikipedia", "https://en.wikipedia.org/w/index.php?search=%s", "wiki", "w"),
    SiteSearch("Reddit", "https://www.reddit.com/search/?q=%s", "r"),
    SiteSearch("GitHub", "https://github.com/search?q=%s", "gh"),
    SiteSearch("Stack Overflow", "https://stackoverflow.com/search?q=%s", "so"),
    SiteSearch("MDN", "https://developer.mozilla.org/search?q=%s", "mdn"),
    SiteSearch("Maps", "https://www.openstreetmap.org/search?query=%s", "osm"),
    SiteSearch("IMDb", "https://www.imdb.com/find/?q=%s", "imdb"),
    SiteSearch("Internet Archive", "https://archive.org/search?query=%s", "archive"),
)

fun fill(template: String, q: String): String = template.replace("%s", URLEncoder.encode(q.trim(), "UTF-8"))

/** Matches a site's name, or its key from [keys], typed on its own. [text] has already lost its trailing spaces. */
fun findSiteSearch(text: String, shortcuts: Map<String, String> = emptyMap(), keys: Map<String, String> = emptyMap()): SiteSearch? {
    val t = text.trim().lowercase()
    if (t.isEmpty()) return null
    (shortcuts.entries.firstOrNull { it.key.lowercase() == t } ?: shortcuts.entries.firstOrNull { shortcutKey(it.key, keys).lowercase() == t })?.let { return SiteSearch(it.key, it.value) }
    return siteSearches.firstOrNull { it.name.lowercase() == t || t in it.aliases }
}

/** Whose logo a search address goes by: the mobile site has none of its own. */
fun logoHost(url: String): String? = hostOf(url)?.removePrefix("m.")

class Shortcut(val name: String, val url: String)

/** "BBC News https://www.bbc.co.uk/search?q=%s": the address comes last, and all before it is the name. */
fun readShortcut(text: String): Shortcut? {
    val words = text.trim().split(Regex("\\s+")); val name = words.dropLast(1).joinToString(" ")
    val url = words.last().takeIf { "%s" in it }?.let { w -> asAddress(w.replace("%s", "SEARCHWORDS"))?.replace("SEARCHWORDS", "%s") } ?: return null
    return if (name.isEmpty() || !url.startsWith("http") || "%s" !in url || "%s" in (url.substringAfter("://").substringBefore('/'))) null else Shortcut(name.take(40), url)
}

fun shortcutProblem(text: String): String {
    val words = text.trim().split(Regex("\\s+"))
    return when {
        "%s" !in text -> "Search for anything on the site, copy the address, and put %s in place of what you searched for."
        words.size < 2 -> "Start with a name, then a space, then the address."
        else -> "That address doesn't look right. It comes last, like https://example.com/search?q=%s"
    }
}

/** The shortcut that already answers to [key], by name or by its own key, apart from the one called [but]. */
fun keyTaken(key: String, but: String?, shortcuts: Map<String, String>, keys: Map<String, String>): String? =
    if (key.isEmpty()) null else shortcuts.keys.firstOrNull { it != but && (it.equals(key, true) || shortcutKey(it, keys).equals(key, true)) }

/** Keeps [s] with [key], in place of [old] if that is given. */
fun Prefs.withShortcut(s: Shortcut, key: String, old: String? = null): Prefs { val all = shortcuts.with(s, old); return copy(shortcuts = all, shortcutKeys = (shortcutKeys + (s.name to key)).filterKeys { it in all }) }

/** Puts [s] at the top, or where [old] was if it only changes that one. */
fun Map<String, String>.with(s: Shortcut, old: String? = null): Map<String, String> {
    val rest = entries.filter { it.key == old || !it.key.equals(s.name, true) }
    return if (old == null || old !in this) (listOf(s.name to s.url) + rest.map { it.toPair() }).toMap() else rest.associate { if (it.key == old) s.name to s.url else it.toPair() }
}

/** Two spaces after a site's name. Android keyboards turn a double space into ". ", so that counts too. */
fun siteSearchTrigger(text: String, shortcuts: Map<String, String> = emptyMap(), keys: Map<String, String> = emptyMap()): SiteSearch? = when {
    text.endsWith("  ") -> findSiteSearch(text, shortcuts, keys)
    text.endsWith(". ") -> findSiteSearch(text.dropLast(2), shortcuts, keys)
    else -> null
}

private val ip = Regex("""\d{1,3}(\.\d{1,3}){3}""")
private val hostLike = Regex("""[\p{L}\d]([\p{L}\d_-]*[\p{L}\d])?(\.[\p{L}\d]([\p{L}\d-]*[\p{L}\d])?)*\.(\p{L}{2,}|xn--[a-z\d-]+)""")

/** Hosts on the user's own network, where HTTPS usually isn't available. */
fun isLocal(host: String): Boolean {
    if (host == "localhost" || host.endsWith(".local") || host.endsWith(".home.arpa")) return true
    if (!ip.matches(host)) return false
    val (a, b) = host.split('.').map { it.toInt() }
    return a == 10 || a == 127 || (a == 192 && b == 168) || (a == 172 && b in 16..31)
}

/** The address [input] names, or null when it should be searched for. */
fun asAddress(input: String): String? {
    val t = input.trim()
    if (t.isEmpty() || t.any { it.isWhitespace() }) return null
    if (t.startsWith("https://", true) || t.startsWith("http://", true)) return t
    if ("://" in t || t.startsWith("javascript:", true)) return null
    val authority = t.substringBefore('/').substringBefore('?').substringBefore('#')
    if ('@' in authority) return null
    val host = authority.substringBefore(':')
    if (':' in authority && authority.substringAfter(':').toIntOrNull() == null) return null
    return when {
        isLocal(host) -> "http://$t"
        ip.matches(host) || hostLike.matches(host) -> "https://$t"
        else -> null
    }
}

/** An address the way people say it: "youtube.com/feed". */
fun shortAddress(url: String): String = url.replace(Regex("^https?://(www\\.)?", RegexOption.IGNORE_CASE), "").trimEnd('/').let { a -> val n = a.indexOfAny(charArrayOf('/', '?', '#')).let { if (it < 0) a.length else it }; a.take(n).lowercase() + a.drop(n) }

/** The two or three letter code at the front of a language tag, with old and variant codes folded together. */
fun langCode(tag: String): String = when (val c = tag.trim().lowercase().substringBefore('-').substringBefore('_')) { "iw" -> "he"; "in" -> "id"; "nb", "nn" -> "no"; "fil" -> "tl"; else -> c }

private val trackers = setOf(
    "fbclid", "gclid", "gclsrc", "dclid", "gbraid", "wbraid", "msclkid", "yclid", "ttclid", "twclid", "li_fat_id", "igshid", "igsh",
    "mc_cid", "mc_eid", "_hsenc", "_hsmi", "__hssc", "__hstc", "__hsfp", "hsCtaTracking", "vero_id", "vero_conv", "mkt_tok", "oly_anon_id",
    "oly_enc_id", "_openstat", "wickedid", "rb_clickid", "s_cid", "ml_subscriber", "ml_subscriber_hash", "srsltid", "epik",
)

/** Drops tracking parameters and leaves every other byte of the address alone. */
fun cleanLink(url: String): String {
    val hash = url.indexOf('#').let { if (it < 0) url.length else it }
    val q = url.indexOf('?')
    if (q < 0 || q > hash) return url
    val all = url.substring(q + 1, hash).split('&')
    val kept = all.filter { val n = it.substringBefore('='); n !in trackers && !n.startsWith("utm_") }
    if (kept.size == all.size) return url
    return url.substring(0, q) + (if (kept.isEmpty()) "" else "?" + kept.joinToString("&")) + url.substring(hash)
}

fun toHttps(url: String): String = if (url.startsWith("http://", true) && hostOf(url)?.let(::isLocal) == false && runCatching { URI(url).port }.getOrDefault(-1) == -1)
    "https://" + url.substring(7) else url
