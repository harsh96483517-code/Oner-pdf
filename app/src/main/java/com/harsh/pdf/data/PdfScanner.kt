package com.harsh.pdf.data

import android.content.Context
import android.os.Environment
import android.os.storage.StorageManager
import android.provider.MediaStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import java.io.File

/** Snapshot emitted while scanning. [done] is true for the final, authoritative list. */
data class ScanSnapshot(val docs: List<PdfDoc>, val done: Boolean)

object PdfScanner {

    fun hasAllFilesAccess(): Boolean = Environment.isExternalStorageManager()

    /** Folder that holds PDFs opened from other apps / pickers (works without any storage permission). */
    fun importedDir(context: Context): File = File(context.filesDir, "imported").apply { mkdirs() }

    /**
     * Incremental scan: 1) the app's own imported folder, 2) MediaStore (fast), 3) a full walk of every
     * mounted storage volume so un-indexed files are found as well. Results are de-duplicated by canonical path.
     */
    fun scan(context: Context): Flow<ScanSnapshot> = flow {
        val found = LinkedHashMap<String, PdfDoc>()

        fun add(f: File) {
            if (!f.isFile || f.length() <= 0L) return
            val key = try { f.canonicalPath } catch (_: Exception) { f.absolutePath }
            if (!found.containsKey(key)) found[key] = PdfDoc(key, f.length(), f.lastModified())
        }

        importedDir(context).walkTopDown().forEach { if (it.isFile && it.name.endsWith(".pdf", true)) add(it) }
        emit(ScanSnapshot(found.values.toList(), false))

        if (hasAllFilesAccess()) {
            // Stage 1: MediaStore index.
            try {
                val uri = MediaStore.Files.getContentUri("external")
                @Suppress("DEPRECATION")
                val projection = arrayOf(MediaStore.Files.FileColumns.DATA)
                context.contentResolver.query(
                    uri, projection,
                    "${MediaStore.Files.FileColumns.MIME_TYPE} = ? OR ${MediaStore.Files.FileColumns.DISPLAY_NAME} LIKE ?",
                    arrayOf("application/pdf", "%.pdf"), null,
                )?.use { c ->
                    val idx = c.getColumnIndex(MediaStore.Files.FileColumns.DATA)
                    while (c.moveToNext()) {
                        currentCoroutineContext().ensureActive()
                        val p = if (idx >= 0) c.getString(idx) else null
                        if (!p.isNullOrBlank() && !isHiddenPath(p)) add(File(p))
                    }
                }
            } catch (_: Exception) { /* fall through to the file walk */ }
            emit(ScanSnapshot(found.values.toList(), false))

            // Stage 2: walk every mounted volume (catches files MediaStore has not indexed yet).
            var sinceEmit = 0
            for (root in storageRoots(context)) {
                val stack = ArrayDeque<Pair<File, Int>>()
                stack.addLast(root to 0)
                while (stack.isNotEmpty()) {
                    currentCoroutineContext().ensureActive()
                    val (dir, depth) = stack.removeLast()
                    val children = dir.listFiles() ?: continue
                    for (f in children) {
                        if (f.isDirectory) {
                            if (depth < 14 && !skipDir(root, f)) stack.addLast(f to depth + 1)
                        } else if (f.name.endsWith(".pdf", ignoreCase = true)) {
                            val before = found.size
                            add(f)
                            if (found.size != before && ++sinceEmit >= 120) {
                                sinceEmit = 0
                                emit(ScanSnapshot(found.values.toList(), false))
                            }
                        }
                    }
                }
            }
        }
        emit(ScanSnapshot(found.values.toList(), true))
    }.flowOn(Dispatchers.IO)

    private fun storageRoots(context: Context): List<File> {
        val roots = LinkedHashSet<File>()
        roots.add(Environment.getExternalStorageDirectory())
        try {
            val sm = context.getSystemService(StorageManager::class.java)
            sm.storageVolumes.forEach { v ->
                val d = v.directory
                if (d != null && v.state == Environment.MEDIA_MOUNTED) roots.add(d)
            }
        } catch (_: Exception) { }
        return roots.filter { it.exists() && it.canRead() }
    }

    private fun skipDir(root: File, dir: File): Boolean {
        val name = dir.name
        if (name.startsWith(".")) return true               // .thumbnails, .Trash, hidden app caches
        if (name.equals("cache", true) && dir.parentFile?.name == "Android") return true
        val rel = dir.absolutePath.removePrefix(root.absolutePath)
        if (rel == "/Android/data" || rel == "/Android/obb" || rel.startsWith("/Android/data/") || rel.startsWith("/Android/obb/")) return true
        return false
    }

    private fun isHiddenPath(p: String): Boolean =
        p.split('/').any { it.startsWith(".") && it.length > 1 } || p.contains("/Android/data/") || p.contains("/Android/obb/")
}
