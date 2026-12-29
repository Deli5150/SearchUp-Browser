package app.mobilebrowser.core

import kotlinx.serialization.json.*
import java.net.URI

/** A website as an app of its own. [scope] is the part of the site that belongs to it; anything else is a visit elsewhere. */
data class Site(val name: String, val start: String, val scope: String = "/", val background: Int = 0, val full: Boolean = false, val turn: String = "") {
    /** The same for every way of writing the same start, so installing twice replaces instead of doubling. */
    val id get() = java.security.MessageDigest.getInstance("SHA-256").digest(start.encodeToByteArray()).take(8).joinToString("") { "%02x".format(it) }
    fun holds(url: String): Boolean {
        if (!url.startsWith("http")) return true
        return hostOf(url) == hostOf(start) && pathOf(url).let { it.startsWith(scope) || "$it/" == scope }
    }
}

class Art(val url: String, val size: Int, val maskable: Boolean)
class Manifest(val site: Site, val art: List<Art>)

private fun pathOf(url: String) = url.substringAfter("://").substringBefore('?').substringBefore('#').let { val i = it.indexOf('/'); if (i < 0) "/" else it.substring(i) }
private fun origin(url: String) = runCatching { URI(url).run { "${scheme.lowercase()}://${rawAuthority.lowercase()}" } }.getOrNull()

/** Reads what a site says about itself as an app. It is only believed about its own pages. Null when it isn't a manifest at all. */
fun readManifest(text: String, at: String, page: String): Manifest? {
    val o = runCatching { Json.parseToJsonElement(text.removePrefix("\uFEFF")) as? JsonObject }.getOrNull() ?: return null
    fun say(e: JsonElement?) = (e as? JsonPrimitive)?.takeIf { it.isString }?.content?.trim()?.ifEmpty { null }
    fun link(s: String?) = s?.let { runCatching { URI(at).resolve(it).toString() }.getOrNull() }
    val home = origin(page)
    val start = link(say(o["start_url"]))?.takeIf { origin(it) == home } ?: page
    val scope = link(say(o["scope"]))?.takeIf { origin(it) == home }?.let(::pathOf)?.takeIf { pathOf(start).startsWith(it) } ?: pathOf(start).substringBeforeLast('/') + "/"
    val art = (o["icons"] as? JsonArray).orEmpty().mapNotNull { e ->
        val i = e as? JsonObject ?: return@mapNotNull null; val url = link(say(i["src"])) ?: return@mapNotNull null
        if (!url.startsWith("http") || pathOf(url).endsWith(".svg", true) || say(i["type"])?.contains("svg") == true) return@mapNotNull null
        val purpose = say(i["purpose"])?.lowercase()?.split(' ') ?: listOf("any")
        if ("any" !in purpose && "maskable" !in purpose) return@mapNotNull null
        Art(url, say(i["sizes"])?.lowercase()?.split(' ')?.mapNotNull { it.substringBefore('x').toIntOrNull() }?.maxOrNull() ?: 0, "maskable" in purpose)
    }.sortedWith(compareByDescending<Art> { it.size >= 144 }.thenByDescending { it.maskable }.thenBy { if (it.size >= 144) it.size else -it.size })
    return Manifest(Site((say(o["short_name"]) ?: say(o["name"])).orEmpty().take(60), start, scope, hexColor(say(o["background_color"])) ?: 0, say(o["display"]) == "fullscreen", say(o["orientation"]).orEmpty().substringBefore('-').takeIf { it == "landscape" || it == "portrait" }.orEmpty()), art)
}

/** #rgb or #rrggbb as a solid color. */
fun hexColor(s: String?): Int? {
    val h = s?.removePrefix("#")?.takeIf { it != s && it.all { c -> c in '0'..'9' || c in 'a'..'f' || c in 'A'..'F' } } ?: return null
    val six = when (h.length) { 3 -> h.map { "$it$it" }.joinToString(""); 6 -> h; 8 -> h.take(6); else -> return null }
    return six.toInt(16) or (0xFF shl 24)
}

/** A name short enough for under an icon, from what a page without a manifest calls itself. */
fun shortName(site: String?, title: String, host: String): String {
    site?.trim()?.takeIf { it.isNotEmpty() && it.length <= 40 }?.let { return it }
    val word = host.split('.').let { if (it.size > 1) it[it.size - (if (baseDomain(host).count { c -> c == '.' } > 1) 3 else 2).coerceAtMost(it.size)] else it[0] }
    // "Pancakes | Good Food": the part that sounds like the address is the site's own name.
    val parts = title.split(Regex("""\s+[-|–—·:•]\s+|:\s+""")).map { it.trim() }.filter { it.isNotEmpty() }
    return parts.firstOrNull { p -> p.length <= 24 && p.lowercase().filter { it.isLetterOrDigit() }.let { it.isNotEmpty() && (it == word || it in word && it.length > 3 || word in it && word.length > 3) } } ?: word.replaceFirstChar { it.uppercase() }
}
