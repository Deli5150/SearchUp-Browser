package app.mobilebrowser.core

import java.text.BreakIterator
import java.util.Locale

/** Picks the sentences that carry most of a page's vocabulary. Runs on the phone and only ever quotes the page. */
fun keyPoints(text: String, count: Int = 5): List<String> {
    val sentences = text.lines().flatMap { line ->
        val it = BreakIterator.getSentenceInstance(Locale.getDefault()).apply { setText(line) }
        val out = ArrayList<String>()
        var a = it.first(); var b = it.next()
        while (b != BreakIterator.DONE) { out += line.substring(a, b).trim(); a = b; b = it.next() }
        out
    }.filter { it.length in 50..320 }.distinct().take(400)
    if (sentences.size <= count) return sentences
    fun words(s: String) = s.lowercase().split(Regex("""[^\p{L}\d]+""")).filter { it.length > 3 }
    val freq = sentences.flatMap(::words).groupingBy { it }.eachCount()
    val scored = sentences.mapIndexed { i, s ->
        val w = words(s).distinct()
        val lead = if (i == 0) 1.6 else if (i < 4) 1.2 else 1.0
        i to w.sumOf { (freq[it] ?: 0).toDouble() } / (w.size + 4) * lead
    }.sortedByDescending { it.second }
    val picked = ArrayList<Int>()
    for ((i, _) in scored) {
        val w = words(sentences[i]).toSet()
        // Skip near repeats of something already chosen.
        if (picked.none { p -> words(sentences[p]).toSet().let { o -> (o intersect w).size > 0.5 * minOf(o.size, w.size) } }) picked += i
        if (picked.size == count) break
    }
    return picked.sorted().map { sentences[it] }
}
