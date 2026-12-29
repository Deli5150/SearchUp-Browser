package app.mobilebrowser.core

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.*

/** An AI service reached with the user's own key, in place of [OfflineModel.id]. */
const val OWN = "own"
const val CLAUDE = "claude"
/** Any other server that speaks the way OpenAI's does. Its address is typed in. */
const val OTHER = "other"

/** [first] is the model offered before the list of them has been fetched, and [keys] the page where a key is made. */
class OwnProvider(val id: String, val name: String, val company: String, val base: String, val first: String, val keys: String)
val ownProviders = listOf(
    OwnProvider(CLAUDE, "Claude", "Anthropic", "https://api.anthropic.com/v1", "claude-opus-5-6", "https://platform.claude.com/settings/keys"),
    OwnProvider("openai", "OpenAI", "OpenAI", "https://api.openai.com/v1", "gpt-6.1-terra", "https://platform.openai.com/api-keys"),
    OwnProvider("gemini", "Gemini", "Google", "https://generativelanguage.googleapis.com/v1beta/openai", "gemini-helium", "https://aistudio.google.com/apikey"),
    OwnProvider("kimi", "Kimi", "Moonshot AI", "https://api.moonshot.ai/v1", "kimi-k3.2-flash", "https://platform.kimi.ai/console/api-keys"),
    OwnProvider("openrouter", "OpenRouter", "OpenRouter", "https://openrouter.ai/api/v1", "", "https://openrouter.ai/settings/keys"),
    OwnProvider(OTHER, "Another Service", "", "", "", ""))

/** What was chosen, without the key. [base] only counts for [OTHER]. */
@Serializable
data class OwnSetup(val provider: String, val model: String, val base: String = "") {
    val service get() = ownProviders.firstOrNull { it.id == provider } ?: ownProviders.last()
    val root get() = if (provider == OTHER) base else service.base
    /** Who gets to read the page. */
    val company get() = if (provider == OTHER) hostOf(base) ?: base else service.company
    val name get() = if (provider == OTHER) company else service.name
}

/** A computer at home, which a key may be sent to without encryption. */
fun atHome(host: String): Boolean {
    val h = host.lowercase(); val n = h.split('.').map { it.toIntOrNull() ?: -1 }
    if (h == "localhost" || h.endsWith(".local") || h.isNotEmpty() && '.' !in h && ':' !in h) return true
    return n.size == 4 && n.all { it in 0..255 } && (n[0] == 10 || n[0] == 127 || n[0] == 192 && n[1] == 168 || n[0] == 172 && n[1] in 16..31 || n[0] == 100 && n[1] in 64..127)
}

/** The address of a service as typed, tidied up. Null if it isn't one, or if a key would cross the internet for all to read. */
fun ownAddress(typed: String): String? {
    val t = typed.trim().trimEnd('/').removeSuffix("/chat/completions").trimEnd('/'); if (t.isEmpty()) return null
    fun read(s: String) = runCatching { java.net.URI(s) }.getOrNull()?.takeIf { !it.host.isNullOrEmpty() && it.userInfo == null && it.query == null && it.fragment == null }
    val u = if ("://" in t) read(t) else read("https://$t")?.let { if (atHome(it.host)) read("http://$t") else it }
    if (u == null || u.scheme.lowercase() != "https" && !(u.scheme.lowercase() == "http" && atHome(u.host))) return null
    return u.toString() + if (u.path.isNullOrEmpty()) "/v1" else ""
}

/** The most a reply may run to, with whatever thinking comes before it. */
private const val MOST = 8000

/**
 * One request, answered bit by bit. [plain] leaves out all that some models don't know, for a second try.
 * A page needs no long thinking, so the rest ask for little of it. Claude may hand a page it won't read to another of its models.
 */
fun ownRequest(provider: String, model: String, system: String, prompt: String, plain: Boolean): String = buildJsonObject {
    fun JsonArrayBuilder.say(who: String, what: String) = addJsonObject { put("role", who); put("content", what) }
    put("model", model); put("stream", true)
    if (provider == CLAUDE) {
        put("max_tokens", MOST); put("system", system); putJsonArray("messages") { say("user", prompt) }
        if (!plain) { putJsonObject("output_config") { put("effort", "low") }; put("fallbacks", "default") }
    } else {
        putJsonArray("messages") { say("system", system); say("user", prompt) }
        if (!plain) { put("max_completion_tokens", MOST); put("reasoning_effort", "low") }
    }
}.toString()

/** What one line of the reply brings. */
sealed interface Bit { data class Words(val text: String) : Bit; data object Declined : Bit; data class Broken(val why: String) : Bit; data object End : Bit }

private fun JsonElement?.obj() = this as? JsonObject
private fun JsonElement?.str() = (this as? JsonPrimitive)?.contentOrNull

fun ownBit(provider: String, line: String): Bit? {
    if (!line.startsWith("data:")) return null
    val d = line.substring(5).trim(); if (d == "[DONE]") return Bit.End
    val o = runCatching { Json.parseToJsonElement(d) }.getOrNull().obj() ?: return null
    if (o["error"] != null && o["error"] !is JsonNull) return Bit.Broken(ownProblem(d) ?: "")
    if (provider == CLAUDE) return when (o["type"].str()) {
        "content_block_delta" -> o["delta"].obj()?.takeIf { it["type"].str() == "text_delta" }?.get("text").str()?.let(Bit::Words)
        "message_delta" -> if (o["delta"].obj()?.get("stop_reason").str() == "refusal") Bit.Declined else null
        "message_stop" -> Bit.End
        else -> null
    }
    val c = (o["choices"] as? JsonArray)?.firstOrNull().obj() ?: return null
    if (c["finish_reason"].str() == "content_filter") return Bit.Declined
    return c["delta"].obj()?.get("content").str()?.takeIf { it.isNotEmpty() }?.let(Bit::Words)
}

/** The service's own words about what went wrong, if there are any. */
fun ownProblem(body: String): String? = runCatching {
    val e = Json.parseToJsonElement(body).let { if (it is JsonArray) it.first() else it }.obj()?.get("error")
    (e.str() ?: e.obj()?.get("message").str())?.replace(Regex("\\s+"), " ")?.trim()?.take(160)?.ifEmpty { null }
}.getOrNull()

/** Some open models think out loud first. Only what comes after that is meant to be read. */
fun aloud(text: String): String {
    val t = text.trimStart(); if (!t.startsWith("<think>")) return if ("<think>".startsWith(t)) "" else text
    val end = t.indexOf("</think>"); return if (end < 0) "" else t.substring(end + 8).trimStart()
}

private val notForText = Regex("embed|image|tts|whisper|audio|realtime|transcri|moderation|dall-e|sora|veo-|imagen|lyria|-live|aqa|computer-use|robotics|translate|rerank", RegexOption.IGNORE_CASE)
/** The models in a service's list that can write, newest first where it says when they were made. */
fun ownModels(body: String): List<String> {
    val all = (Json.parseToJsonElement(body).obj()?.get("data") as? JsonArray).orEmpty().mapNotNull { it.obj() }
    return all.sortedByDescending { (it["created"] as? JsonPrimitive)?.longOrNull ?: 0 }.mapNotNull { it["id"].str()?.removePrefix("models/") }.filter { !notForText.containsMatchIn(it) }.distinct()
}
