package app.mobilebrowser.core

import kotlin.math.abs

/**
 * Shares a translated paragraph out over the pieces it was made of (plain text, links, bold words), so it reads as one
 * sentence and keeps its links. [alone] is a piece's own translation where it has one; when those words turn up in about
 * the right place the piece gets exactly them. Everything else is divided by length, at word breaks.
 * The result always joins up to [full].
 */
fun spread(full: String, parts: List<String>, alone: List<String?>): List<String> {
    if (parts.size == 1) return listOf(full)
    val total = parts.sumOf { it.length }.coerceAtLeast(1)
    val spans = arrayOfNulls<IntRange>(parts.size)
    var cursor = 0; var before = 0
    for (i in parts.indices) {
        val a = alone[i]?.trim()?.trimEnd('.')
        val expected = (before.toLong() * full.length / total).toInt()
        before += parts[i].length
        if (a.isNullOrEmpty()) continue
        var at = full.indexOf(a, cursor, ignoreCase = true)
        while (at >= 0 && a[0].isLetter() && at > 0 && full[at - 1].isLetter() && ' ' in full) at = full.indexOf(a, at + 1, ignoreCase = true)
        if (at >= 0 && abs(at - expected) < maxOf(40, full.length * 35 / 100)) { spans[i] = at until at + a.length; cursor = at + a.length }
    }
    val out = MutableList(parts.size) { "" }
    var i = 0; var pos = 0
    while (i < parts.size) {
        val s = spans[i]
        if (s != null) { if (pos < s.first && i > 0) out[i - 1] += full.substring(pos, s.first) else pos = minOf(pos, s.first); out[i] = full.substring(if (i == 0) pos else s.first, s.last + 1); pos = s.last + 1; i++; continue }
        var j = i; while (j < parts.size && spans[j] == null) j++
        val end = if (j < parts.size) spans[j]!!.first else full.length
        val weight = (i until j).sumOf { parts[it].length }.coerceAtLeast(1)
        val start = pos; var used = 0
        for (k in i until j) {
            used += parts[k].length
            var cut = if (k == j - 1) end else start + ((end - start).toLong() * used / weight).toInt()
            if (k < j - 1) { val sp = full.indexOf(' ', cut); val back = full.lastIndexOf(' ', cut); cut = when { back > pos && cut - back < 20 -> back; sp in cut until end -> sp; else -> cut } }
            cut = cut.coerceIn(pos, end)
            out[k] = full.substring(pos, cut); pos = cut
        }
        i = j
    }
    if (pos < full.length) out[out.lastIndex] += full.substring(pos)
    return out
}
