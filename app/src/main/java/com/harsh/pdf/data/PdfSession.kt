package com.harsh.pdf.data

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import android.util.LruCache
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File

sealed interface OpenResult {
    data class Ok(val session: PdfSession) : OpenResult
    data object NeedsPassword : OpenResult
    data class WrongPassword(val message: String) : OpenResult
    data class Failed(val message: String) : OpenResult
}

/**
 * One opened document for the viewer. PdfRenderer allows a single open page at a time, so every access is
 * serialised through [lock]; all work runs off the main thread. Pages are rendered lazily (only what is on screen)
 * into a byte-bounded LRU cache.
 */
class PdfSession private constructor(
    /** The file the user chose. */
    val source: File,
    /** The file actually rendered (an unlocked temp copy when the PDF was password protected). */
    val renderFile: File,
    private val pfd: ParcelFileDescriptor,
    private val renderer: PdfRenderer,
    val unlockedWithPassword: Boolean,
) {
    val pageCount: Int = renderer.pageCount
    private val lock = Mutex()
    private val sizes = arrayOfNulls<IntArray>(pageCount)
    @Volatile private var closed = false

    private val cache = object : LruCache<String, Bitmap>((Runtime.getRuntime().maxMemory() / 6L).toInt().coerceAtLeast(16 * 1024 * 1024)) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount
    }

    fun cachedPageSize(index: Int): IntArray? = sizes.getOrNull(index)

    /** Page size in PDF points (width, height). */
    suspend fun pageSize(index: Int): IntArray {
        sizes[index]?.let { return it }
        return withContext(Dispatchers.IO) {
            lock.withLock {
                sizes[index] ?: if (closed) intArrayOf(612, 792) else
                    renderer.openPage(index).use { intArrayOf(it.width, it.height) }.also { sizes[index] = it }
            }
        }
    }

    /** Reads every page size in the background so continuous scrolling has exact layout heights. */
    suspend fun preloadSizes(onProgress: () -> Unit) {
        for (i in 0 until pageCount) {
            if (closed) return
            pageSize(i)
            if (i % 8 == 7) kotlinx.coroutines.yield()
            if (i % 24 == 23) onProgress()
        }
        onProgress()
    }

    fun peekPage(index: Int, widthPx: Int): Bitmap? = cache.get("$index@$widthPx")

    suspend fun renderPage(index: Int, widthPx: Int): Bitmap? {
        peekPage(index, widthPx)?.let { return it }
        return withContext(Dispatchers.Default) {
            lock.withLock {
                peekPage(index, widthPx)?.let { return@withLock it }
                if (closed) return@withLock null
                try {
                    renderer.openPage(index).use { page ->
                        sizes[index] = intArrayOf(page.width, page.height)
                        var w = widthPx
                        var h = (page.height * (w.toFloat() / page.width.toFloat())).toInt().coerceAtLeast(1)
                        if (h > MAX_SIDE) { // GPU textures are limited to ~4096px; keep very tall pages renderable
                            w = (w * (MAX_SIDE.toFloat() / h)).toInt().coerceAtLeast(1)
                            h = MAX_SIDE
                        }
                        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                        bmp.eraseColor(Color.WHITE)
                        page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                        cache.put("$index@$widthPx", bmp)
                        bmp
                    }
                } catch (_: Throwable) { null }
            }
        }
    }

    /** Small page previews for the thumbnail navigator. */
    suspend fun renderThumb(index: Int): Bitmap? = renderPage(index, THUMB_WIDTH)

    fun dropCache() = cache.evictAll()

    fun close() {
        closed = true
        try { cache.evictAll() } catch (_: Exception) { }
        try { renderer.close() } catch (_: Exception) { }
        try { pfd.close() } catch (_: Exception) { }
        if (unlockedWithPassword) renderFile.delete()
    }

    companion object {
        const val THUMB_WIDTH = 240
        private const val MAX_SIDE = 4096

        suspend fun open(context: android.content.Context, file: File, password: String?): OpenResult =
            withContext(Dispatchers.IO) {
                var target = file
                var unlocked = false
                try {
                    if (!password.isNullOrEmpty()) {
                        val tmpDir = File(context.cacheDir, "unlocked").apply { mkdirs() }
                        val tmp = File.createTempFile("u", ".pdf", tmpDir)
                        try {
                            PdfOps.unlock(file, password, tmp)
                        } catch (e: Exception) {
                            tmp.delete()
                            return@withContext OpenResult.WrongPassword("Wrong password")
                        }
                        target = tmp
                        unlocked = true
                    }
                    val pfd = ParcelFileDescriptor.open(target, ParcelFileDescriptor.MODE_READ_ONLY)
                    try {
                        val r = PdfRenderer(pfd)
                        if (r.pageCount <= 0) {
                            r.close(); pfd.close()
                            return@withContext OpenResult.Failed("This PDF has no pages.")
                        }
                        OpenResult.Ok(PdfSession(file, target, pfd, r, unlocked))
                    } catch (e: SecurityException) {
                        pfd.close()
                        if (unlocked) target.delete()
                        OpenResult.NeedsPassword
                    } catch (e: Exception) {
                        pfd.close()
                        if (unlocked) target.delete()
                        OpenResult.Failed("This PDF could not be opened. It may be damaged.")
                    }
                } catch (e: Exception) {
                    OpenResult.Failed(e.message ?: "Could not open this file.")
                }
            }
    }
}
