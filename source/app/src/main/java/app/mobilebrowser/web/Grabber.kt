package app.mobilebrowser.web

import android.content.*
import android.graphics.*
import android.net.Uri
import android.provider.MediaStore
import android.webkit.MimeTypeMap
import android.webkit.URLUtil
import app.mobilebrowser.core.*
import kotlinx.coroutines.*
import org.json.JSONObject
import java.io.*
import java.net.HttpURLConnection
import java.net.URL

/** A file fetched for the user, kept with the app until it is saved, shared or copied. */
class Grab(val file: File, val mime: String, val name: String)

/** What a server says about a file before sending it. */
class About(val code: Int, val mime: String?, val disposition: String?)

/** Fetches single files the way the page itself would. */
class Grabber(private val app: Context, private val js: () -> String) {
    private val dir get() = File(app.cacheDir, "grab").apply { mkdirs() }
    /** Another app may still be reading what it was given, so files stay for a while. */
    fun clean(all: Boolean = false) { dir.listFiles()?.forEach { if (all || System.currentTimeMillis() - it.lastModified() > 6 * 3_600_000L) it.deleteRecursively() } }

    private fun place(name: String): File { val d = File(dir, java.util.UUID.randomUUID().toString().take(8)); d.mkdirs(); return File(d, safeName(name)) }

    /** Opens [url], following it from server to server. Each only ever gets its own cookies. */
    private fun open(url: String, ua: String, page: String?, cookies: (String) -> String?, accept: String): HttpURLConnection {
        var at = url
        repeat(9) {
            val c = URL(at).openConnection() as HttpURLConnection
            c.instanceFollowRedirects = false; c.connectTimeout = 12_000; c.readTimeout = 25_000
            c.setRequestProperty("User-Agent", ua); c.setRequestProperty("Accept", accept); c.setRequestProperty("Accept-Language", java.util.Locale.getDefault().toLanguageTag() + ",en;q=0.7")
            cookies(at)?.let { c.setRequestProperty("Cookie", it) }; refererFor(page, at)?.let { c.setRequestProperty("Referer", it) }
            val next = if (c.responseCode in 300..399) c.getHeaderField("Location") else null
            if (next == null) return c
            at = URL(URL(at), next).toString(); c.disconnect(); if (!at.startsWith("http")) error("not a web address")
        }
        error("too many redirects")
    }

    suspend fun about(url: String, ua: String, page: String?, cookies: (String) -> String?): About? = withContext(Dispatchers.IO) {
        withTimeoutOrNull(9000) { runInterruptible { runCatching { val c = open(url, ua, page, cookies, "*/*"); try { About(c.responseCode, c.contentType?.substringBefore(';')?.trim(), c.getHeaderField("Content-Disposition")) } finally { c.disconnect() } }.getOrNull() } }
    }

    /** A picture, wherever it is: written out in the page, made by the page, or on a server. Null when it can't be had. */
    suspend fun picture(p: Page, url: String, ua: String, cookies: (String) -> String?): Grab? {
        val from = p.url
        val got = when {
            url.startsWith("data:", true) -> withContext(Dispatchers.IO) { dataUrl(url)?.let { (m, b) -> place("image").also { it.writeBytes(b) } to m } }
            url.startsWith("http") -> withContext(Dispatchers.IO) { runCatching {
                // Kinds every app can open come first, for servers that let one choose.
                val c = open(url, ua, from, cookies, "image/jpeg,image/png,image/gif,image/*;q=0.9,*/*;q=0.5")
                try { if (c.responseCode != 200) null else { val f = place("image"); c.inputStream.use { i -> f.outputStream().use { o -> copy(i, o, 80_000_000) } }; f to c.contentType.orEmpty().substringBefore(';').trim() } } finally { c.disconnect() }
            }.getOrNull() }?.takeIf { kind(it.first, it.second) != null }
            else -> null
        } ?: fromPage(p, url)?.let { it.file to it.mime } ?: return null
        return withContext(Dispatchers.IO) {
            val mime = kind(got.first, got.second) ?: return@withContext null
            val ext = MimeTypeMap.getSingleton().getExtensionFromMimeType(mime) ?: "jpg"
            val raw = if (url.startsWith("http")) URLUtil.guessFileName(url, null, mime) else "image"
            val f = File(got.first.parentFile, safeName(raw.substringBeforeLast('.').takeIf { it.isNotBlank() && it != "downloadfile" }.let { it ?: "image" }.take(80) + "." + ext)); if (f != got.first) got.first.renameTo(f)
            Grab(f, mime, f.name)
        }
    }

    /** What kind of picture [f] really is. Servers often have it wrong, or send a web page instead. */
    private fun kind(f: File, said: String): String? {
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }; runCatching { BitmapFactory.decodeFile(f.path, o) }
        return o.outMimeType ?: said.takeIf { it.startsWith("image/") && f.length() > 0 }
    }

    /** Has the page fetch [url] itself. It can reach what it made, and what only opens for its own requests. */
    suspend fun fromPage(p: Page, url: String, id: String = hold(p, url), name: String = "file", step: (Float) -> Unit = {}): Grab? = try { runCatching {
        var s: JSONObject; var waited = 0
        while (true) { s = JSONObject(p.run(js(), id, "state") ?: return null); if (s.optString("s") != "wait") break; if (waited > 600_000) return null; delay(120); waited += 120 }
        if (s.optString("s") != "ok") return null
        val size = s.getLong("size"); val f = place(name); val piece = 1_500_000L
        withContext(Dispatchers.IO) { f.outputStream().buffered() }.use { out ->
            var at = 0L
            while (at < size) {
                p.run(js(), id, "read", null, at, piece)
                var part: String? = null; var tries = 0
                while (part == null) { delay(if (tries < 10) 8 else 60); part = p.run(js(), id, "part"); if (++tries > 500) return null }
                if (part == "!") return null
                withContext(Dispatchers.IO) { out.write(android.util.Base64.decode(part, android.util.Base64.DEFAULT)) }
                at += piece; step((at.toFloat() / size).coerceAtMost(1f))
            }
        }
        Grab(f, s.optString("type").substringBefore(';').trim(), f.name)
    }.onFailure { if (it is CancellationException) throw it }.getOrNull() } finally { withContext(NonCancellable) { drop(p, id) } }

    /** Has the page keep hold of [url] until it is fetched or dropped. Pages tend to throw a file away right after offering it. */
    fun hold(p: Page, url: String): String = java.util.UUID.randomUUID().toString().also { p.view.evaluateJavascript("(${js()})(${JSONObject.quote(it)},'start',${JSONObject.quote(url)})", null) }
    fun drop(p: Page, id: String) = runCatching { p.view.evaluateJavascript("(${js()})(${JSONObject.quote(id)},'drop')", null) }
    /** Whether the page really has the file it was asked to hold. */
    suspend fun has(p: Page, id: String): Boolean { repeat(80) { when (runCatching { JSONObject(p.run(js(), id, "state")!!).optString("s") }.getOrNull()) { "ok" -> return true; "wait" -> delay(120); else -> return false } }; return false }
    /** The name the page's own link gave this file. */
    suspend fun nameOf(p: Page, url: String): String? = p.run(js(), "", "name", url)?.ifBlank { null }

    /** Puts [f] in the phone's Downloads folder. */
    suspend fun keep(f: File, name: String, said: String): Uri? = withContext(Dispatchers.IO) {
        // The phone puts another ending behind a name that doesn't go with its kind, so the name decides.
        val ext = name.substringAfterLast('.', "").lowercase()
        val mime = if (ext.isEmpty() || ext.length > 8) said else MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext) ?: "application/octet-stream"
        val r = app.contentResolver; var to: Uri? = null
        runCatching {
            to = r.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, ContentValues().apply { put(MediaStore.Downloads.DISPLAY_NAME, safeName(name)); put(MediaStore.Downloads.IS_PENDING, 1); if (mime.isNotBlank()) put(MediaStore.Downloads.MIME_TYPE, mime) })!!
            f.inputStream().use { i -> r.openOutputStream(to!!)!!.use { i.copyTo(it) } }
            r.update(to!!, ContentValues().apply { put(MediaStore.Downloads.IS_PENDING, 0) }, null, null); to
        }.onFailure { to?.let { runCatching { r.delete(it, null, null) } } }.getOrNull()
    }

    fun link(g: Grab): Uri = androidx.core.content.FileProvider.getUriForFile(app, "${app.packageName}.files", g.file)

    /** The picture itself, no larger than [most] along its longest side. */
    suspend fun decode(f: File, most: Int): Bitmap? = withContext(Dispatchers.IO) { runCatching {
        ImageDecoder.decodeBitmap(ImageDecoder.createSource(f)) { d, i, _ ->
            d.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            val big = maxOf(i.size.width, i.size.height); if (big > most) d.setTargetSize((i.size.width.toLong() * most / big).toInt().coerceAtLeast(1), (i.size.height.toLong() * most / big).toInt().coerceAtLeast(1))
        }
    }.getOrNull() }

    /** Sends the picture to Google Lens and returns the address of what it found, which only opens with the cookies that come with it. */
    suspend fun lens(g: Grab, ua: String, jar: android.webkit.CookieManager): String? {
        val b = decode(g.file, 1000) ?: return null
        return withContext(Dispatchers.IO) { runCatching {
            // On white, as a picture without a background would turn black.
            val flat = Bitmap.createBitmap(b.width, b.height, Bitmap.Config.ARGB_8888).also { Canvas(it).run { drawColor(Color.WHITE); drawBitmap(b, 0f, 0f, null) } }
            val shot = ByteArrayOutputStream().also { flat.compress(Bitmap.CompressFormat.JPEG, 88, it) }.toByteArray(); val line = "searchup" + System.nanoTime()
            val at = "https://lens.google.com/v3/upload?ep=ccm&re=dcsp&s=4&st=${System.currentTimeMillis()}&sideimagesize=0"
            val c = URL(at).openConnection() as HttpURLConnection
            try {
                c.instanceFollowRedirects = false; c.doOutput = true; c.connectTimeout = 10_000; c.readTimeout = 20_000
                jar.getCookie(at)?.let { c.setRequestProperty("Cookie", it) }
                c.setRequestProperty("User-Agent", ua); c.setRequestProperty("Content-Type", "multipart/form-data; boundary=$line")
                c.outputStream.use { o -> o.write("--$line\r\nContent-Disposition: form-data; name=\"encoded_image\"; filename=\"image.jpg\"\r\nContent-Type: image/jpeg\r\n\r\n".toByteArray()); o.write(shot); o.write("\r\n--$line--\r\n".toByteArray()) }
                val code = c.responseCode; c.headerFields.filterKeys { it.equals("Set-Cookie", true) }.values.flatten().forEach { jar.setCookie(at, it) }; jar.flush()
                if (code in 300..399) c.getHeaderField("Location")?.takeIf { it.startsWith("https://") && hostOf(it)?.endsWith("google.com") == true } else null
            } finally { c.disconnect() }
        }.getOrNull() }
    }

    private fun copy(i: InputStream, o: OutputStream, limit: Long) { val b = ByteArray(65536); var n = 0L; while (true) { val r = i.read(b); if (r < 0) return; n += r; if (n > limit) error("too large"); o.write(b, 0, r) } }
}
