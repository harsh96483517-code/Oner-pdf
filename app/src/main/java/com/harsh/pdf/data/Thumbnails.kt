package com.harsh.pdf.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import android.util.LruCache
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest

enum class ThumbState { Ready, Encrypted, Error }

data class Thumb(val bitmap: Bitmap?, val pages: Int, val state: ThumbState)

/**
 * Real first-page thumbnails: memory LRU (byte-bounded) -> JPEG disk cache -> PdfRenderer.
 * Renders run on a background dispatcher, at most three at a time, and are cancelled with the composable that asked.
 */
class ThumbnailRepository(private val context: Context) {
    private val memory = object : LruCache<String, Bitmap>((Runtime.getRuntime().maxMemory() / 7L).toInt().coerceAtLeast(16 * 1024 * 1024)) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount
    }
    private val gate = Semaphore(3)
    private val dir = File(context.cacheDir, "thumbs").apply { mkdirs() }
    private val meta = context.getSharedPreferences("thumb_meta", Context.MODE_PRIVATE)

    private fun key(doc: PdfDoc, widthPx: Int) = "${doc.path}|${doc.modifiedMs}|${doc.sizeBytes}|$widthPx"
    private fun metaKey(doc: PdfDoc) = "${doc.path}|${doc.modifiedMs}|${doc.sizeBytes}"

    /** Page count if it is already known (from an earlier render), else null. */
    fun cachedPages(doc: PdfDoc): Int? = meta.getInt(metaKey(doc), Int.MIN_VALUE).takeIf { it > 0 }

    fun peek(doc: PdfDoc, widthPx: Int): Thumb? {
        val bmp = memory.get(key(doc, widthPx)) ?: return null
        return Thumb(bmp, cachedPages(doc) ?: 0, ThumbState.Ready)
    }

    suspend fun load(doc: PdfDoc, widthPx: Int): Thumb {
        peek(doc, widthPx)?.let { return it }
        val k = key(doc, widthPx)
        val knownMeta = meta.getInt(metaKey(doc), Int.MIN_VALUE)
        if (knownMeta == STATE_ENCRYPTED) return Thumb(null, 0, ThumbState.Encrypted)
        if (knownMeta == STATE_ERROR) return Thumb(null, 0, ThumbState.Error)
        return gate.withPermit {
            withContext(Dispatchers.IO) {
                peek(doc, widthPx)?.let { return@withContext it }
                val diskFile = File(dir, md5(k) + ".jpg")
                if (diskFile.exists() && knownMeta > 0) {
                    BitmapFactory.decodeFile(diskFile.absolutePath)?.let { bmp ->
                        memory.put(k, bmp)
                        return@withContext Thumb(bmp, knownMeta, ThumbState.Ready)
                    }
                }
                val result = render(doc.file, widthPx)
                when (result.state) {
                    ThumbState.Ready -> {
                        meta.edit().putInt(metaKey(doc), result.pages).apply()
                        result.bitmap?.let { bmp ->
                            memory.put(k, bmp)
                            try {
                                FileOutputStream(diskFile).use { bmp.compress(Bitmap.CompressFormat.JPEG, 88, it) }
                            } catch (_: Exception) { }
                        }
                    }
                    ThumbState.Encrypted -> meta.edit().putInt(metaKey(doc), STATE_ENCRYPTED).apply()
                    ThumbState.Error -> meta.edit().putInt(metaKey(doc), STATE_ERROR).apply()
                }
                result
            }
        }
    }

    private fun render(file: File, widthPx: Int): Thumb {
        return try {
            ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
                PdfRenderer(pfd).use { renderer ->
                    if (renderer.pageCount <= 0) return Thumb(null, 0, ThumbState.Error)
                    renderer.openPage(0).use { page ->
                        val scale = widthPx.toFloat() / page.width.toFloat()
                        val h = (page.height * scale).toInt().coerceIn(1, widthPx * 4)
                        val bmp = Bitmap.createBitmap(widthPx, h, Bitmap.Config.ARGB_8888)
                        bmp.eraseColor(Color.WHITE)
                        page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                        Thumb(bmp, renderer.pageCount, ThumbState.Ready)
                    }
                }
            }
        } catch (_: SecurityException) {
            Thumb(null, 0, ThumbState.Encrypted)
        } catch (_: Throwable) {
            Thumb(null, 0, ThumbState.Error)
        }
    }

    fun clearAll() {
        memory.evictAll()
        dir.listFiles()?.forEach { it.delete() }
        meta.edit().clear().apply()
    }

    fun forget(path: String) {
        // Entries are keyed by path+mtime, so stale ones simply age out of the LRU / cache dir.
        memory.snapshot().keys.filter { it.startsWith("$path|") }.forEach { memory.remove(it) }
    }

    private fun md5(s: String): String =
        MessageDigest.getInstance("MD5").digest(s.toByteArray()).joinToString("") { "%02x".format(it) }

    companion object {
        private const val STATE_ENCRYPTED = -1
        private const val STATE_ERROR = -2
    }
}
