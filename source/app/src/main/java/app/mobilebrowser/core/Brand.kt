package app.mobilebrowser.core

import java.net.URI

private val brands = mapOf(
    "amazon" to 0xFF9900, "ebay" to 0x0064D2, "youtube" to 0xFF0000, "reddit" to 0xFF4500, "github" to 0x24292F, "stackoverflow" to 0xF48024,
    "google" to 0x4285F4, "imdb" to 0xF5C518, "wikipedia" to 0x202122, "archive" to 0x202122, "x" to 0x0F1419,
)

/** The color a site is known by, for the few worth knowing by heart; amazon.co.uk is as orange as amazon.com. */
fun brandColor(host: String?): Int? = host?.split('.')?.dropLast(1)?.asReversed()?.firstNotNullOfOrNull { brands[it] }?.let { it or (0xFF shl 24) }

/** The color a logo is mostly made of, from its [pixels] (ARGB). White and see-through don't count; black does when there is nothing brighter. */
fun mainColor(pixels: IntArray): Int? {
    class Heap { var n = 0; var r = 0L; var g = 0L; var b = 0L }
    val bright = arrayOfNulls<Heap>(24); val dark = Heap(); var solid = 0
    for (p in pixels) {
        if (p ushr 24 < 128) continue
        solid++
        val r = p shr 16 and 255; val g = p shr 8 and 255; val b = p and 255; val hi = maxOf(r, g, b); val lo = minOf(r, g, b); val d = hi - lo
        val heap = if (hi > 50 && d * 100 > hi * 35) {
            val hue = when (hi) { r -> ((g - b) * 4f / d + 24) % 24; g -> (b - r) * 4f / d + 8; else -> (r - g) * 4f / d + 16 }
            // Off by half a step, so pure red isn't split over the first and the last.
            val i = (hue + 0.5f).toInt() % 24; bright[i] ?: Heap().also { bright[i] = it }
        } else if (hi < 110) dark else continue
        heap.n++; heap.r += r; heap.g += g; heap.b += b
    }
    val best = bright.filterNotNull().maxByOrNull { it.n }?.takeIf { it.n * 20 > solid && it.n * 6 > dark.n } ?: dark.takeIf { it.n * 20 > solid } ?: return null
    return (0xFF shl 24) or ((best.r / best.n).toInt() shl 16) or ((best.g / best.n).toInt() shl 8) or (best.b / best.n).toInt()
}

private fun rim(n: Int) = (0 until n).flatMap { listOf(it, (n - 1) * n + it, it * n, it * n + n - 1) }.distinct()

/** The color of a logo that fills its whole square with one, from its [px] ([n] by [n]), so that what it lies on can run on from it. */
fun tileColor(px: IntArray, n: Int): Int? {
    val rim = rim(n); val on = rim.map { px[it] }.filter { it ushr 24 > 200 }
    // Rounded corners may leave less than half of the edge.
    if (on.size * 100 < rim.size * 45) return null
    val c = IntArray(3) { k -> on.sumOf { it shr (16 - 8 * k) and 255 } / on.size }
    if (c.min() >= 225 || on.count { p -> (0..2).all { k -> kotlin.math.abs((p shr (16 - 8 * k) and 255) - c[k]) < 24 } } * 10 < on.size * 9) return null
    return (0xFF shl 24) or (c[0] shl 16) or (c[1] shl 8) or c[2]
}

/** A logo in its own colors with nothing behind it, from its [px] (ARGB, [n] by [n]). White around it is taken away. */
fun bareLogo(px: IntArray, n: Int): IntArray {
    val out = px.copyOf()
    fun a(p: Int) = p ushr 24
    fun r(p: Int) = p shr 16 and 255
    fun g(p: Int) = p shr 8 and 255
    fun b(p: Int) = p and 255
    fun low(p: Int) = minOf(r(p), g(p), b(p))
    val rim = rim(n)
    // The outline: where the logo starts, coming from the edge through whatever is see-through.
    fun flood(from: List<Int>, on: (Int) -> Boolean): BooleanArray {
        val seen = BooleanArray(n * n); val todo = ArrayDeque(from); from.forEach { seen[it] = true }
        while (todo.isNotEmpty()) {
            val i = todo.removeFirst(); if (!on(i)) continue
            val x = i % n; val y = i / n
            fun go(j: Int) { if (!seen[j]) { seen[j] = true; todo.addLast(j) } }
            if (x > 0) go(i - 1); if (x < n - 1) go(i + 1); if (y > 0) go(i - n); if (y < n - 1) go(i + n)
        }
        return seen
    }
    val outline = flood(rim) { a(px[it]) <= 200 }.let { seen -> px.indices.filter { seen[it] && a(px[it]) > 200 } }
    val pale = outline.filter { low(px[it]) >= 225 }
    if (pale.size * 10 > outline.size * 7) {
        // Some have a very light gray instead of white.
        val base = pale.map { low(px[it]) }.sorted()[pale.size / 2] - 6
        // Only what reaches the edge goes. Where it meets the logo, the mix of the two is taken apart again.
        val seen = flood(rim) { a(px[it]) <= 200 || low(px[it]) >= base - 8 }
        val kept = px.indices.count { a(px[it]) > 200 && low(px[it]) < base - 40 }
        // A white sign with little else to it is the logo. On a white square even a thin sign is one.
        if (kept * (if (rim.count { a(px[it]) > 200 } * 100 > rim.size * 45) 60 else 8) > px.count { a(it) > 200 }) for (i in px.indices) if (seen[i]) {
            val p = px[i]; val part = ((base - low(p)) * 255 / base).coerceIn(0, 255)
            fun c(v: Int) = if (part == 0) 0 else ((v - 255 + part) * 255 / part).coerceIn(0, 255)
            out[i] = (a(p) * part / 255 shl 24) or (c(r(p)) shl 16) or (c(g(p)) shl 8) or c(b(p))
        }
    }
    return out
}

/** Whether a cut-out logo, or a good part of it, would be lost on [fill]. One that fills its square brings its own background. */
fun melts(px: IntArray, n: Int, fill: Int): Boolean {
    val rim = rim(n); if (rim.count { px[it] ushr 24 > 200 } * 100 > rim.size * 45) return false
    fun far(p: Int) = (0..16 step 8).sumOf { s -> val d = (p shr s and 255) - (fill shr s and 255); d * d }
    val solid = px.filter { it ushr 24 > 128 }
    return solid.isNotEmpty() && solid.count { far(it) < 90 * 90 } * 8 >= solid.size
}

/** A cut-out logo ([w] by [h]) with a white line of [r] around its shape. It comes back [r] + 1 bigger on every side. */
fun outlined(px: IntArray, w: Int, h: Int, r: Int): IntArray {
    val m = r + 1; val ww = w + 2 * m; val hh = h + 2 * m
    fun at(x: Int, y: Int) = if (x in 0 until w && y in 0 until h) px[y * w + x] else 0
    return IntArray(ww * hh) { i ->
        val x = i % ww - m; val y = i / ww - m; val p = at(x, y); val a = p ushr 24
        if (a == 255) return@IntArray p
        var line = 0f
        for (dy in -m..m) for (dx in -m..m) {
            val q = at(x + dx, y + dy) ushr 24; if (q == 0) continue
            line = maxOf(line, (r + 1 - kotlin.math.sqrt((dx * dx + dy * dy).toFloat())).coerceIn(0f, 1f) * q)
        }
        // The logo's soft edge, laid over the line.
        val under = line * (255 - a) / 255; val all = a + under; if (all < 1f) return@IntArray 0
        fun c(s: Int) = (((p shr s and 255) * a + 255 * under) / all).toInt().coerceIn(0, 255)
        (all.toInt().coerceAtMost(255) shl 24) or (c(16) shl 16) or (c(8) shl 8) or c(0)
    }
}

/** Whether white writing can be read on [color]; otherwise it has to be black. */
fun whiteOn(color: Int): Boolean {
    fun part(v: Int) = (v and 255).let { val c = it / 255.0; if (c <= 0.03928) c / 12.92 else Math.pow((c + 0.055) / 1.055, 2.4) }
    return 1.05 / (0.2126 * part(color shr 16) + 0.7152 * part(color shr 8) + 0.0722 * part(color) + 0.05) >= 2.85
}

/** The icons a page says it has, the most fitting first, then the places sites keep them without saying. */
fun iconAddresses(page: String, html: String): List<String> {
    val said = Regex("<link\\b[^>]*>", RegexOption.IGNORE_CASE).findAll(html).mapNotNull { m ->
        fun at(n: String) = Regex("""\s$n\s*=\s*(?:"([^"]*)"|'([^']*)'|([^\s>]+))""", RegexOption.IGNORE_CASE).find(m.value)?.groupValues?.drop(1)?.firstOrNull { it.isNotEmpty() }?.replace("&amp;", "&")
        val rel = at("rel")?.lowercase()?.split(' ') ?: return@mapNotNull null; val href = at("href") ?: return@mapNotNull null
        val touch = rel.any { it.startsWith("apple-touch-icon") }
        if (!touch && "icon" !in rel || href.substringBefore('?').endsWith(".svg", true) || at("type")?.contains("svg") == true) return@mapNotNull null
        val size = at("sizes")?.lowercase()?.substringBefore('x')?.toIntOrNull() ?: if (touch) 180 else 24
        // Big enough to be sharp, and no bigger than that needs.
        href to if (size >= 96) 1000 - size else size
    }.sortedByDescending { it.second }.map { it.first }.take(2).toList()
    return (said + "/apple-touch-icon.png" + "/favicon.ico").mapNotNull { runCatching { URI(page).resolve(it).toString() }.getOrNull() }.filter { it.startsWith("https://") }.distinct()
}
