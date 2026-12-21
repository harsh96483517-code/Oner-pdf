package com.harsh.pdf.data

import android.app.PendingIntent
import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Environment
import android.print.PrintAttributes
import android.print.PrintDocumentAdapter
import android.print.PrintManager
import android.provider.MediaStore
import androidx.core.content.FileProvider
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream

data class DeleteResult(val deleted: List<String>, val failed: List<String>)

object FileOps {

    /** Hard delete. Returns exactly which files were removed and which were not. */
    fun delete(context: Context, paths: List<String>): DeleteResult {
        val ok = ArrayList<String>()
        val bad = ArrayList<String>()
        for (p in paths) {
            val f = File(p)
            val gone = try { !f.exists() || f.delete() } catch (_: Exception) { false }
            if (gone) ok.add(p) else bad.add(p)
        }
        if (ok.isNotEmpty()) {
            MediaScannerConnection.scanFile(context, ok.toTypedArray(), null, null)
        }
        return DeleteResult(ok, bad)
    }

    /**
     * For files that File.delete() could not remove, ask the system to confirm the deletion
     * (MediaStore delete request). Returns null if none of the files has a MediaStore row.
     */
    fun systemDeleteRequest(context: Context, paths: List<String>): PendingIntent? {
        val uris = ArrayList<Uri>()
        val base = MediaStore.Files.getContentUri("external")
        for (p in paths) {
            @Suppress("DEPRECATION")
            context.contentResolver.query(
                base, arrayOf(MediaStore.Files.FileColumns._ID),
                "${MediaStore.Files.FileColumns.DATA} = ?", arrayOf(p), null,
            )?.use { c -> if (c.moveToFirst()) uris.add(ContentUris.withAppendedId(base, c.getLong(0))) }
        }
        if (uris.isEmpty()) return null
        return try { MediaStore.createDeleteRequest(context.contentResolver, uris) } catch (_: Exception) { null }
    }

    /**
     * Really moves a PDF into [destDir]: the file leaves its old folder completely. Uses a rename when possible and
     * copy + delete across storage volumes. Never overwrites: a clashing name gets "(2)". Returns the new file, or null.
     */
    fun move(context: Context, src: File, destDir: File): File? {
        if (!src.exists()) return null
        if (!destDir.exists() && !destDir.mkdirs()) return null
        val same = try { src.parentFile?.canonicalPath == destDir.canonicalPath } catch (_: Exception) { false }
        if (same) return src
        val dst = uniqueFile(destDir, src.nameWithoutExtension, src.extension.ifEmpty { "pdf" })
        val ok = src.renameTo(dst) || try {
            src.copyTo(dst, overwrite = false)
            if (src.delete()) true else { dst.delete(); false }
        } catch (_: Exception) { dst.delete(); false }
        if (!ok) return null
        MediaScannerConnection.scanFile(context, arrayOf(src.absolutePath, dst.absolutePath), null, null)
        return dst
    }

    fun rename(context: Context, path: String, newBaseName: String): File? {
        val clean = newBaseName.trim().replace(Regex("[\\\\/:*?\"<>|]"), "_").removeSuffix(".pdf").removeSuffix(".PDF")
        if (clean.isBlank()) return null
        val src = File(path)
        val dst = File(src.parentFile, "$clean.pdf")
        if (dst.exists() && dst.absolutePath != src.absolutePath) return null
        if (!src.renameTo(dst)) return null
        MediaScannerConnection.scanFile(context, arrayOf(src.absolutePath, dst.absolutePath), null, null)
        return dst
    }

    /** Output folder for results of operations that have no single source file. */
    fun defaultOutputDir(context: Context): File {
        val dir = if (PdfScanner.hasAllFilesAccess())
            File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOCUMENTS), "HARSH PDF")
        else PdfScanner.importedDir(context)
        dir.mkdirs()
        return dir
    }

    /** `name_suffix.pdf` next to the source when possible, otherwise in the default output folder. Never overwrites. */
    fun outputFor(context: Context, source: File?, suffix: String, baseOverride: String? = null): File {
        val nextToOriginal = context.getSharedPreferences("harsh_prefs", Context.MODE_PRIVATE).getBoolean("saveNext", true)
        val dir = (if (nextToOriginal) source?.parentFile?.takeIf { it.canWrite() && PdfScanner.hasAllFilesAccess() } else null)
            ?: defaultOutputDir(context)
        val base = (baseOverride ?: source?.name?.removeSuffix(".pdf")?.removeSuffix(".PDF") ?: "HARSH PDF")
            .replace(Regex("[\\\\/:*?\"<>|]"), "_")
        return uniqueFile(dir, if (suffix.isEmpty()) base else "${base}_$suffix", "pdf")
    }

    /** Folder for pages exported as JPG: Pictures/HARSH PDF/<name> (shows up in the gallery). */
    fun imagesOutputDir(context: Context, baseName: String): File {
        val root = if (PdfScanner.hasAllFilesAccess())
            File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES), "HARSH PDF")
        else (context.getExternalFilesDir(Environment.DIRECTORY_PICTURES) ?: File(context.filesDir, "pictures"))
        val clean = baseName.replace(Regex("[\\\\/:*?\"<>|]"), "_").ifBlank { "PDF" }
        var dir = File(root, clean)
        var n = 2
        while (dir.exists()) { dir = File(root, "$clean ($n)"); n++ }
        dir.mkdirs()
        return dir
    }

    fun scanImages(context: Context, files: List<File>) {
        MediaScannerConnection.scanFile(context, files.map { it.absolutePath }.toTypedArray(), arrayOf("image/jpeg"), null)
    }

    fun uniqueFile(dir: File, base: String, ext: String): File {
        var f = File(dir, "$base.$ext")
        var n = 2
        while (f.exists()) { f = File(dir, "$base ($n).$ext"); n++ }
        return f
    }

    fun notifyNewFile(context: Context, file: File) {
        MediaScannerConnection.scanFile(context, arrayOf(file.absolutePath), arrayOf("application/pdf"), null)
    }

    private fun uriFor(context: Context, file: File): Uri {
        val authority = "${context.packageName}.fileprovider"
        return try {
            FileProvider.getUriForFile(context, authority, file)
        } catch (_: IllegalArgumentException) {
            // e.g. SD card volumes: share a cached copy instead.
            val shared = File(context.cacheDir, "shared").apply { mkdirs() }
            val copy = File(shared, file.name)
            FileInputStream(file).use { i -> FileOutputStream(copy).use { o -> i.copyTo(o) } }
            FileProvider.getUriForFile(context, authority, copy)
        }
    }

    fun share(context: Context, files: List<File>, mime: String = "application/pdf") {
        val uris = ArrayList(files.map { uriFor(context, it) })
        val intent = if (uris.size == 1) Intent(Intent.ACTION_SEND).putExtra(Intent.EXTRA_STREAM, uris[0])
        else Intent(Intent.ACTION_SEND_MULTIPLE).putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
        intent.type = mime
        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        val chooser = Intent.createChooser(intent, "Share").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(chooser)
    }

    fun shareImages(context: Context, files: List<File>) = share(context, files, "image/jpeg")

    fun print(context: Context, file: File) {
        val pm = context.getSystemService(Context.PRINT_SERVICE) as PrintManager
        val adapter = object : PrintDocumentAdapter() {
            override fun onLayout(
                oldAttributes: PrintAttributes?, newAttributes: PrintAttributes?,
                cancellationSignal: android.os.CancellationSignal?,
                callback: LayoutResultCallback, extras: android.os.Bundle?,
            ) {
                if (cancellationSignal?.isCanceled == true) { callback.onLayoutCancelled(); return }
                callback.onLayoutFinished(
                    android.print.PrintDocumentInfo.Builder(file.name)
                        .setContentType(android.print.PrintDocumentInfo.CONTENT_TYPE_DOCUMENT)
                        .setPageCount(android.print.PrintDocumentInfo.PAGE_COUNT_UNKNOWN).build(),
                    true,
                )
            }

            override fun onWrite(
                pages: Array<out android.print.PageRange>?, destination: android.os.ParcelFileDescriptor,
                cancellationSignal: android.os.CancellationSignal?, callback: WriteResultCallback,
            ) {
                try {
                    FileInputStream(file).use { i -> FileOutputStream(destination.fileDescriptor).use { o -> i.copyTo(o) } }
                    callback.onWriteFinished(arrayOf(android.print.PageRange.ALL_PAGES))
                } catch (e: Exception) {
                    callback.onWriteFailed(e.message)
                }
            }
        }
        pm.print(file.name, adapter, null)
    }

    /** Copies a content:// or file:// PDF into the app's imported folder so it can be viewed/edited like any other file. */
    fun importUri(context: Context, uri: Uri): File? {
        return try {
            if (uri.scheme == "file") {
                val f = File(requireNotNull(uri.path))
                if (f.exists() && f.canRead()) return f
            }
            var name = "document.pdf"
            context.contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) c.getString(0)?.let { name = it }
            }
            if (!name.endsWith(".pdf", true)) name += ".pdf"
            val dst = uniqueFile(PdfScanner.importedDir(context), name.removeSuffix(".pdf").removeSuffix(".PDF"), "pdf")
            context.contentResolver.openInputStream(uri)?.use { i -> FileOutputStream(dst).use { o -> i.copyTo(o) } } ?: return null
            dst
        } catch (_: Exception) { null }
    }
}
