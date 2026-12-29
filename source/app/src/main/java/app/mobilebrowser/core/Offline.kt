package app.mobilebrowser.core

/** A model that can be fetched onto the phone. [memory] is the least a phone needs, as Android counts it: a little under what is on the box. */
data class OfflineModel(val id: String, val name: String, val about: String, val url: String, val bytes: Long, val sha: String, val memory: Long, val phone: String) {
    val file get() = "$id.litertlm"
    val size get() = if (bytes >= 1_000_000_000) "%.1f GB".format(java.util.Locale.US, bytes / 1e9) else "${bytes / 1_000_000} MB"
}

/** Gemini Nano, where the phone has it. */
const val NANO = "nano"
/** No model at all: the page in its own words. */
const val QUOTES = "quotes"

private const val HOME = "https://huggingface.co/litert-community"
/** Best first. Each address names one exact revision, and what arrives is checked against [OfflineModel.sha]. */
val offlineModels = listOf(
    OfflineModel("qwen35-2b", "Qwen3.5 2B", "Best summaries and answers",
        "$HOME/Qwen3.5-2B/resolve/fd68c5270d9757025b047568ccd08acfbb9b9b29/Qwen3.5-2B_int8_fp16_gpu_composite_v0200.litertlm",
        2_043_740_160, "b3cb155924a5b60e82063bcfc1e3cdd14914ea58da6667b28ab633121f102e1b", 6_800_000_000, "8 GB"),
    OfflineModel("qwen35-08b", "Qwen3.5 0.8B", "Smaller and faster, less exact",
        "$HOME/Qwen3.5-0.8B/resolve/c35e1d1b0a855f085b3ddd970061b0a409293c47/Qwen3.5-0.8B_dynamic_wi8_afp32.litertlm",
        790_659_072, "63f10ec01fcc6b8fbe36612658593ae99c2b369cada6558f6e18b28ca01824c4", 5_000_000_000, "6 GB"))

/**
 * Up to [count] stretches of [text], in order and spread over all of it, each about [size] long and cut between lines or sentences.
 * A small model writes better about a short stretch than about a whole page, and never has to hold more than one.
 */
fun piecesOf(text: String, count: Int, size: Int): List<String> {
    val t = text.trim(); if (t.isEmpty()) return emptyList()
    if (t.length <= size) return listOf(t)
    val n = ((t.length + size - 1) / size).coerceAtMost(count)
    // The end of a very long page is mostly notes and links.
    val span = t.length.coerceAtMost(size * n * 5); val step = span / n; val room = step.coerceAtMost(size)
    return (0 until n).map { i ->
        var a = i * step
        if (a > 0) { val line = t.indexOf('\n', a); a = if (line in a..a + room / 4) line + 1 else t.indexOf(' ', a).let { if (it in a..a + 40) it + 1 else a } }
        val p = t.substring(a, (a + room).coerceAtMost(t.length))
        if (a + room >= t.length) p else maxOf(p.lastIndexOf('\n'), p.lastIndexOf(". ") + 1, p.lastIndexOf('。') + 1).let { if (it > room * 0.6) p.substring(0, it) else p }
    }.map { it.trim() }.filter { it.isNotEmpty() }
}

/** Signs that stand for a word or a syllable: the same length of text holds far more of it. */
fun dense(text: String): Boolean { val t = text.take(2000); return t.count { it.code in 0x3040..0x30FF || it.code in 0x3400..0x9FFF || it.code in 0xAC00..0xD7AF } > t.length * 0.25 }

private val bullet = Regex("""^\s*(?:[-*•]\s+|\d{1,2}[.)]\s+|#+\s*)""")
/** What a small model wrote, without the lists and stars it likes to add. */
fun tidied(answer: String): String = answer.lines().map { it.replace(bullet, "").replace("**", "").trim() }.filter { it.isNotEmpty() }.joinToString(" ")

/** Drops an unfinished last sentence, as the model may have been stopped in the middle of one. */
fun whole(s: String): String { val t = s.trim(); if (t.isEmpty() || t.last() in ".!?。！？…\"”»)") return t; val at = t.indexOfLast { it in ".!?。！？" }; return if (at > 20) t.substring(0, at + 1) else t }

/** A heading short enough to be one, or null. */
fun headOf(answer: String): String? {
    val l = tidied(answer.lines().firstOrNull { it.isNotBlank() } ?: return null).replace(Regex("^(?i:heading|title)\\s*:\\s*"), "").trim().trim('"', '“', '”', '.', ':', '*', '#').trim()
    return l.takeIf { it.isNotEmpty() && it.length <= 48 && it.split(' ').size <= 7 }?.replaceFirstChar { it.uppercase() }
}

/** Whether [a] says little that [b] hasn't said already. */
fun repeats(a: String, b: String): Boolean {
    fun words(s: String) = s.lowercase().split(Regex("""[^\p{L}\d]+""")).filter { it.length > 3 }.toSet()
    val x = words(a); if (x.size < 3) return a.isBlank() || a.trim() == b.trim()
    return x.count { it in words(b) } > x.size * 0.7
}

/** Some graphics chips compute nonsense, which shows as one sign over and over. */
fun garbled(s: String): Boolean = s.length >= 12 && (s.count { it.isLetter() } < s.length * 0.3 || Regex("""(.{1,6}?)\1{11,}""").containsMatchIn(s))
