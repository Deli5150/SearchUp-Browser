package app.mobilebrowser.core

import java.io.ByteArrayOutputStream

/** What a page tells the server of a file about where it is asked from. The same as other browsers do, as picky servers turn away anything else. */
fun refererFor(page: String?, file: String): String? {
    fun origin(u: String) = Regex("^(https?)://(?:[^/?#@]*@)?([^/?#]+)", RegexOption.IGNORE_CASE).find(u)?.let { "${it.groupValues[1].lowercase()}://${it.groupValues[2].lowercase()}" }
    val from = page?.let(::origin) ?: return null; val to = origin(file) ?: return null
    if (from.startsWith("https:") && to.startsWith("http:")) return null
    // The site itself knows which of its pages it was. To anyone else only the site is named.
    return if (from == to) page.substringBefore('#') else "$from/"
}

/** The type and content of a file that is written out in its own address. */
fun dataUrl(url: String): Pair<String, ByteArray>? {
    if (!url.startsWith("data:", true)) return null
    val comma = url.indexOf(','); if (comma < 0) return null
    val head = url.substring(5, comma); val body = url.substring(comma + 1)
    val out = ByteArrayOutputStream(body.length); var i = 0
    while (i < body.length) {
        val c = body[i]; val n = if (c == '%' && i + 2 < body.length) body.substring(i + 1, i + 3).toIntOrNull(16) else null
        if (n != null) { out.write(n); i += 3 } else if (c.code < 128) { out.write(c.code); i++ } else { val w = Character.charCount(body.codePointAt(i)); out.write(body.substring(i, i + w).toByteArray()); i += w }
    }
    val mime = head.substringBefore(';').trim().lowercase().ifEmpty { "text/plain" }
    if (!head.trim().endsWith(";base64", true)) return mime to out.toByteArray()
    return runCatching { mime to java.util.Base64.getMimeDecoder().decode(out.toString("ISO-8859-1").replace('-', '+').replace('_', '/')) }.getOrNull()
}

/** The name a server gives a file, in either of the two ways there are to write it. */
fun dispositionName(d: String?): String? {
    if (d == null) return null
    Regex("""filename\*\s*=\s*([^';\s]*)'[^']*'([^;\s]+)""", RegexOption.IGNORE_CASE).find(d)?.let { m -> runCatching { java.net.URLDecoder.decode(m.groupValues[2].replace("+", "%2B"), m.groupValues[1].ifEmpty { "UTF-8" }) }.getOrNull()?.let { return it } }
    val m = Regex("""filename\s*=\s*(?:"((?:[^"\\]|\\.)*)"|([^;\s]+))""", RegexOption.IGNORE_CASE).find(d) ?: return null
    return m.groupValues[1].replace(Regex("""\\(.)"""), "$1").ifEmpty { m.groupValues[2] }.ifEmpty { null }
}

/** A name any phone can store. A very long one, or one with a slash in it, would make the download fail. */
fun safeName(name: String): String {
    val s = name.map { if (it in "\\/:*?\"<>|" || it.code < 32 || it.code == 127) '_' else it }.joinToString("").trim().trimStart('.').trimEnd('.', ' ')
    if (s.toByteArray().size <= 140) return s.ifEmpty { "download" }
    val ext = s.substringAfterLast('.', "").takeIf { it.length in 1..8 }?.let { ".$it" }.orEmpty()
    var stem = s.removeSuffix(ext); while ((stem + ext).toByteArray().size > 140) stem = stem.dropLast(1)
    if (stem.isNotEmpty() && stem.last().isHighSurrogate()) stem = stem.dropLast(1)
    return stem + ext
}

/** True for the index of a video that is sent in many small pieces. */
fun isPieced(url: String): Boolean = url.substringBefore('?').substringBefore('#').lowercase().let { it.endsWith(".m3u8") || it.endsWith(".mpd") }

/** What sort of file something is, going by its name. */
enum class FileKind { Picture, Video, Sound, Pdf, App, Archive, Text, Other }
fun fileKind(name: String): FileKind = when (name.substringAfterLast('.', "").lowercase()) {
    "jpg", "jpeg", "png", "gif", "webp", "avif", "heic", "heif", "bmp", "ico", "svg", "jfif", "tif", "tiff" -> FileKind.Picture
    "mp4", "m4v", "webm", "mkv", "mov", "3gp", "avi", "ts", "mpg", "mpeg", "ogv" -> FileKind.Video
    "mp3", "m4a", "aac", "ogg", "oga", "opus", "wav", "flac", "mid", "midi", "amr" -> FileKind.Sound
    "pdf" -> FileKind.Pdf
    "apk" -> FileKind.App
    "zip", "rar", "7z", "gz", "tar", "tgz", "xz", "bz2", "zst", "apks", "xapk" -> FileKind.Archive
    "txt", "md", "csv", "json", "xml", "html", "htm", "doc", "docx", "odt", "rtf", "epub", "log" -> FileKind.Text
    else -> FileKind.Other
}
