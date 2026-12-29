package app.mobilebrowser.core

/** Words that say nothing about what is being asked. */
private val filler = ("a an the and or but if of in on at to from for with by about as into is are was were be been being do does did done has have had can could will would should may might " +
    "this that these those it its he she they them his her their there here what which who whom whose when where why how much many some any all not no me my you your we our us i please tell say says explain page article").split(' ').toSet()

private val wide = Regex("[\\u3040-\\u30ff\\u3400-\\u9fff\\uac00-\\ud7af]{2,}")

/** The telling words of [s], cut back far enough that "building" and "builds" are the same. Scripts without spaces go by pairs of signs. */
private fun stems(s: String): List<String> {
    val low = s.lowercase()
    return low.split(Regex("""[^\p{L}\p{M}\d]+""")).filter { (it.length > 1 || it.firstOrNull()?.isDigit() == true) && it !in filler && !wide.matches(it) }.map { w ->
        val end = listOf("ings", "ing", "ies", "ed", "es", "s", "y", "e").firstOrNull { w.endsWith(it) && w.length - it.length >= 3 }
        if (end == null) w else w.dropLast(end.length)
    } + wide.findAll(low).flatMap { it.value.windowed(2) }
}

/** How well each of [parts] fits [question]. Words that turn up everywhere on the page count for little. */
private fun fits(question: String, parts: List<String>): List<Double> {
    val want = stems(question).toSet(); val has = parts.map { stems(it).toSet() }
    val worth = want.associateWith { w -> val n = has.count { w in it }; if (n == 0) 0.0 else Math.log(1.0 + parts.size.toDouble() / n) }
    return has.map { h -> want.sumOf { if (it in h) worth.getValue(it) else 0.0 } }
}

/** As much of [text] as fits in [room] letters: its opening, and then what has most to do with [question], in the page's own order. */
fun passagesFor(question: String, text: String, room: Int): String {
    if (text.length <= room) return text
    val parts = text.lines().filter { it.isNotBlank() }.flatMap { it.chunked(700) }
    val fit = fits(question, parts); val kept = java.util.TreeSet<Int>(); var used = 0
    fun take(i: Int) { if (i !in kept && used + parts[i].length + 1 <= room) { kept += i; used += parts[i].length + 1 } }
    for (i in parts.indices) if (used < room / 8) take(i) else break
    for (i in parts.indices.filter { fit[it] > 0 }.sortedByDescending { fit[it] }) { take(i); if (i + 1 < parts.size) take(i + 1) }
    for (i in parts.indices) take(i)
    return kept.joinToString("\n") { parts[it] }
}

/** The sentences of [text] that best fit [question], word for word and in the page's order. Empty when nothing does. */
fun quotesFor(question: String, text: String, count: Int = 3): List<String> {
    val lines = text.lines().flatMap { it.split(Regex("""(?<=[.!?])\s+|(?<=[。！？])""")) }.map { it.trim() }.filter { it.length in (if (wide.containsMatchIn(it)) 6 else 12)..600 }.distinct()
    val fit = fits(question, lines); val best = fit.maxOrNull() ?: return emptyList(); if (best <= 0) return emptyList()
    return lines.indices.filter { fit[it] >= best * 0.6 }.sortedByDescending { fit[it] }.take(count).sorted().map { lines[it] }
}
