package app.mobilebrowser.core

/** Walks over the fields of a protobuf message: their number, and where their content is, or the value itself. */
private class Proto(val b: ByteArray, var i: Int, val end: Int) {
    fun number(): Long { var r = 0L; var s = 0; while (i < end) { val x = b[i++].toInt(); r = r or ((x and 0x7f).toLong() shl s); if (x >= 0) break; s += 7 }; return r }
    inline fun each(f: (Int, Long, Proto?) -> Unit) { while (i < end) { val t = number(); when ((t and 7).toInt()) {
        0 -> f((t shr 3).toInt(), number(), null); 1 -> i += 8; 5 -> i += 4
        2 -> { val n = number().toInt(); if (n < 0 || n > end - i) return; val p = Proto(b, i, i + n); i += n; f((t shr 3).toInt(), 0, p) }
        else -> return
    } } }
    fun text() = String(b, i, end - i)
}

/** Where a native crash happened, from the file Android keeps about it (tombstone.proto): the thread, the reason, and the functions it was in. */
fun crashPlace(file: ByteArray): String? {
    var tid = -1L; var why = ""; val threads = HashMap<Long, Proto>()
    Proto(file, 0, file.size).each { f, v, p -> when {
        f == 6 && p == null -> tid = v
        f == 14 && p != null -> why = p.text().take(200)
        f == 16 && p != null -> { var id = -1L; var t: Proto? = null; p.each { g, w, q -> if (g == 1) id = w else if (g == 2) t = q }; t?.let { threads[id] = it } }
    } }
    val t = threads[tid] ?: return null; var name = ""; val frames = mutableListOf<String>()
    t.each { f, _, p -> if (f == 2 && p != null) name = p.text() else if (f == 4 && p != null && frames.size < 24) {
        var pc = 0L; var function = ""; var lib = ""; p.each { g, w, q -> when (g) { 1 -> pc = w; 4 -> function = q?.text().orEmpty(); 6 -> lib = q?.text().orEmpty().substringAfterLast('/') } }
        frames += "$lib ${pc.toString(16)} ${function.take(70)}".trim()
    } }
    return "Thread: $name (of ${threads.size})" + (if (why.isEmpty()) "" else "\nSaid: $why") + frames.joinToString("") { "\n  $it" }
}
