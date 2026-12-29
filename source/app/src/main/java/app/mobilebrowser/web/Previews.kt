package app.mobilebrowser.web

import android.content.Context
import android.graphics.*
import android.graphics.pdf.PdfRenderer
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.util.LruCache
import android.util.Size
import app.mobilebrowser.core.FileKind
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.*

/** Small square pictures of what downloaded files hold. They are made on the phone and only kept in memory. */
object Previews {
    const val SIDE = 160
    private val made = LruCache<Long, Bitmap>(60)
    private val none = java.util.Collections.synchronizedSet(HashSet<Long>())
    /** A long list shouldn't set the whole phone to work at once. */
    private val turns = Semaphore(2)

    fun ready(id: Long): Bitmap? = made.get(id)

    /** Null when the file has nothing to show, or can't be read. [keep] is off for private downloads. */
    suspend fun of(c: Context, id: Long, uri: Uri, kind: FileKind, keep: Boolean): Bitmap? {
        made.get(id)?.let { return it }; if (id in none) return null
        val b = turns.withPermit { withContext(Dispatchers.IO) { runCatching { runInterruptible { make(c, uri, kind) } }.onFailure { if (it is CancellationException) throw it }.getOrNull() } }
        if (keep) { if (b != null) made.put(id, b) else none += id }
        return b
    }

    private fun make(c: Context, uri: Uri, kind: FileKind): Bitmap? = when (kind) {
        FileKind.Picture -> ImageDecoder.decodeBitmap(ImageDecoder.createSource(c.contentResolver, uri)) { d, i, _ ->
            d.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            val t = fit(i.size.width, i.size.height); d.setTargetSize(t.width, t.height)
            val s = minOf(t.width, t.height); val x = (t.width - s) / 2; val y = (t.height - s) / 2; d.crop = Rect(x, y, x + s, y + s)
        }
        FileKind.Video -> media(c, uri) { m -> square(m.getScaledFrameAtTime(1_000_000, MediaMetadataRetriever.OPTION_CLOSEST_SYNC, SIDE * 3, SIDE * 3) ?: m.embeddedPicture?.let(::cover)) }
        FileKind.Sound -> media(c, uri) { m -> square(m.embeddedPicture?.let(::cover)) }
        FileKind.Pdf -> open(c, uri) { f -> PdfRenderer(f).use { r -> r.openPage(0).use { p ->
            // The top of the first page, where the title is, without the white around it.
            val scale = SIDE * 1.5f / p.width; val edge = -SIDE * 0.1f; val b = Bitmap.createBitmap(SIDE, SIDE, Bitmap.Config.ARGB_8888); b.eraseColor(Color.WHITE)
            p.render(b, null, Matrix().apply { setScale(scale, scale); postTranslate(edge, edge) }, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY); b
        } } }
        FileKind.App -> open(c, uri) { f ->
            val at = "/proc/self/fd/${f.fd}"; val pm = c.packageManager
            pm.getPackageArchiveInfo(at, 0)?.applicationInfo?.let { a -> a.sourceDir = at; a.publicSourceDir = at; if (a.icon == 0) null else a.loadIcon(pm).let { d ->
                Bitmap.createBitmap(SIDE, SIDE, Bitmap.Config.ARGB_8888).also { b -> d.setBounds(0, 0, SIDE, SIDE); d.draw(Canvas(b)) } } }
        }
        else -> null
    }

    private fun <T> open(c: Context, uri: Uri, use: (ParcelFileDescriptor) -> T): T? = c.contentResolver.openFileDescriptor(uri, "r")?.use(use)
    private fun <T> media(c: Context, uri: Uri, use: (MediaMetadataRetriever) -> T): T? = open(c, uri) { f -> val m = MediaMetadataRetriever(); try { m.setDataSource(f.fileDescriptor); use(m) } finally { m.release() } }
    private fun cover(b: ByteArray): Bitmap = ImageDecoder.decodeBitmap(ImageDecoder.createSource(java.nio.ByteBuffer.wrap(b))) { d, i, _ -> d.allocator = ImageDecoder.ALLOCATOR_SOFTWARE; fit(i.size.width, i.size.height).let { d.setTargetSize(it.width, it.height) } }

    /** Just large enough to fill the square, and never huge, however long and thin the picture is. */
    private fun fit(w: Int, h: Int): Size { val s = minOf(SIDE.toFloat() / minOf(w, h), SIDE * 10f / maxOf(w, h)); return Size((w * s).toInt().coerceAtLeast(1), (h * s).toInt().coerceAtLeast(1)) }
    private fun square(b: Bitmap?): Bitmap? { val s = minOf(b?.width ?: return null, b.height); return Bitmap.createScaledBitmap(Bitmap.createBitmap(b, (b.width - s) / 2, (b.height - s) / 2, s, s), SIDE, SIDE, true) }
}
