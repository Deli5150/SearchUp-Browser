package app.mobilebrowser.core

/** A piece of a summary. The [lead] is the opening sentence or two, set larger. */
data class Part(val head: String?, val text: String, val lead: Boolean = false)

/** Splits the model's answer into its opening and headed sections. Copes with an answer that is still arriving. */
fun summaryParts(answer: String): List<Part> {
    val out = ArrayList<Part>(); var head: String? = null; val body = StringBuilder()
    fun flush() { val t = body.toString().trim(); if (t.isNotEmpty()) out += Part(head, t, lead = head == null && out.isEmpty()); body.clear() }
    for (raw in answer.lines()) {
        val l = raw.trim()
        if (l.startsWith("#")) { flush(); head = l.trimStart('#').trim().trim('*', ':').trim().ifEmpty { null } }
        else if (l.isNotEmpty()) { if (body.isNotEmpty()) body.append(' '); body.append(l.replace("**", "").removePrefix("- ").removePrefix("* ")) }
    }
    flush()
    return out
}

/** The sentence of [page] that shares most words with [part], or null when nothing is close. */
fun sourceOf(part: String, page: String): String? {
    fun words(s: String) = s.lowercase().split(Regex("""[^\p{L}\d]+""")).filter { it.length > 3 }.toSet()
    val want = words(part); if (want.isEmpty()) return null
    return page.lines().flatMap { it.split(Regex("""(?<=[.!?。！？])\s*""")) }.map { it.trim() }.filter { it.length > 20 }
        .map { s -> val w = words(s); s to (w intersect want).size.toDouble() / Math.sqrt((w.size + 3).toDouble()) }.maxByOrNull { it.second }?.takeIf { it.second > 0.6 }?.first
}
