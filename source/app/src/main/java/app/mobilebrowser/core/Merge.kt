package app.mobilebrowser.core

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.*

/** What phones signed in to the same Google account share. */
@Serializable
data class Shared(val prefs: Prefs = Prefs().given(), val pins: List<Pin> = emptyList(), val rules: Map<String, SiteRule> = emptyMap(),
    /** Null in what was written before bookmarks were shared. */
    val spaces: List<Space>? = null)

val Saved.shared get() = Shared(prefs, pins, rules, spaces)

private val form = Json { ignoreUnknownKeys = true; encodeDefaults = true }
/** Choices about one phone rather than about the browser. */
private val own = setOf("beta", "sideTabs", "model", "padBrowse", "padTagAt")

/** Written down for the others to read. [Prefs.beta] and the like stay out. */
fun Shared.write(): JsonObject = form.encodeToJsonElement(Shared.serializer(), this).jsonObject.let { o -> JsonObject(o + ("prefs" to JsonObject(o.getValue("prefs").jsonObject - own))) }

/** Reads it back; what belongs to this phone alone is taken from [here]. */
fun readShared(o: JsonObject, here: Prefs): Shared = form.decodeFromJsonElement(Shared.serializer(), o).let { it.copy(prefs = it.prefs.copy(beta = here.beta, sideTabs = here.sideTabs, model = here.model, padBrowse = here.padBrowse, padTagAt = here.padTagAt).given()) }
fun readShared(text: String): Shared? = runCatching { form.decodeFromString(Shared.serializer(), text) }.getOrNull()
fun parseShared(text: String): JsonObject? = runCatching { form.parseToJsonElement(text).jsonObject }.getOrNull()

/**
 * Brings two phones together. [base] is what this phone last agreed on, so what differs from it is what changed since.
 * Changes on both sides are kept; where both changed the same thing this phone's is the later one, except the first
 * time ([base] is null), when what is already saved goes first. Things [theirs] has that this version doesn't know stay in it.
 */
fun merge(base: Shared?, mine: Shared, theirs: JsonObject): JsonObject {
    val b = (base ?: Shared()).write(); val m = mine.write(); val first = base == null
    fun part(o: JsonObject, k: String) = o[k] as? JsonObject ?: JsonObject(emptyMap())
    val prefs = join(part(b, "prefs"), part(m, "prefs"), part(theirs, "prefs"), first, keep = true) { k, x, y, z ->
        when (k) {
            "sites" -> join(x as JsonObject, y as JsonObject, z as JsonObject, first, keep = true)
            "shortcuts", "shortcutKeys" -> join(x as JsonObject, y as JsonObject, z as JsonObject, first)
            else -> null
        }
    }
    val rules = join(part(b, "rules"), part(m, "rules"), part(theirs, "rules"), first)
    val old = theirs["spaces"]?.takeIf { it != JsonNull }?.let { form.decodeFromJsonElement<List<Space>>(it) }
    val spaces = when { mine.spaces == null -> old; old == null -> mine.spaces; else -> mergeSpaces(base?.spaces, mine.spaces, old) }
    // Left exactly as it was found when nothing is different, so a newer version's extras survive.
    val marks = if (spaces == old) theirs["spaces"] ?: JsonNull else form.encodeToJsonElement(spaces)
    return JsonObject(theirs + mapOf("spaces" to marks, "prefs" to prefs, "rules" to rules, "pins" to pins(b["pins"] as JsonArray, m["pins"] as JsonArray, theirs["pins"] as? JsonArray ?: JsonArray(emptyList()), first)))
}

/** The one of three to go with; null means it isn't there. */
internal fun <T : Any> pick(b: T?, m: T?, t: T?, first: Boolean): T? = when { m == t || m == b -> t; t == b -> m; first -> t ?: m; else -> m ?: t }

/** With [keep], something [t] doesn't mention was never known there, rather than removed. New names go on top. */
private fun join(b: JsonObject, m: JsonObject, t: JsonObject, first: Boolean, keep: Boolean = false, inside: (String, JsonElement, JsonElement, JsonElement) -> JsonElement? = { _, _, _, _ -> null }): JsonObject {
    if (m == b && !keep) return t
    if (t == b) return m
    return JsonObject(((m.keys - t.keys) + t.keys).mapNotNull { k ->
        val x = b[k]; val y = m[k]; val z = t[k]
        val v = if (keep && z == null) y else if (x is JsonObject && y is JsonObject && z is JsonObject) inside(k, x, y, z) ?: pick(x, y, z, first) else pick(x, y, z, first)
        v?.let { k to it }
    }.toMap())
}

private fun pins(b: JsonArray, m: JsonArray, t: JsonArray, first: Boolean): JsonArray {
    if (m == b) return t
    if (t == b) return m
    fun by(a: JsonArray, k: String = "id") = a.mapNotNull { p -> (p as? JsonObject)?.get(k)?.let { it to p } }.toMap()
    val x = by(b); val y = by(m); val z = by(t)
    val all = (z.keys + y.keys).mapNotNull { pick(x[it], y[it], z[it], first) }
    // The same site pinned on both phones is one pin.
    return JsonArray(all.distinctBy { (it as JsonObject)["url"] })
}
