package com.harsh.pdf.data

import java.io.File
import java.util.Locale

/** One PDF on disk. [path] is the identity used everywhere (recents, folders, bookmarks). */
data class PdfDoc(
    val path: String,
    val sizeBytes: Long,
    val modifiedMs: Long,
) {
    val file: File get() = File(path)
    val fileName: String get() = file.name
    val title: String get() = fileName.removeSuffix(".pdf").removeSuffix(".PDF").removeSuffix(".Pdf")
    val folderName: String get() = file.parentFile?.name ?: ""
    val folderPath: String get() = file.parent ?: ""
}

enum class SortMode(val label: String) {
    NameAsc("Name (A–Z)"),
    NameDesc("Name (Z–A)"),
    DateNew("Newest first"),
    DateOld("Oldest first"),
    SizeBig("Largest first"),
    SizeSmall("Smallest first");

    fun sort(list: List<PdfDoc>): List<PdfDoc> = when (this) {
        NameAsc -> list.sortedBy { it.title.lowercase(Locale.ROOT) }
        NameDesc -> list.sortedByDescending { it.title.lowercase(Locale.ROOT) }
        DateNew -> list.sortedByDescending { it.modifiedMs }
        DateOld -> list.sortedBy { it.modifiedMs }
        SizeBig -> list.sortedByDescending { it.sizeBytes }
        SizeSmall -> list.sortedBy { it.sizeBytes }
    }
}

enum class ViewMode(val label: String) {
    Auto("Auto (2–3 columns)"),
    Grid2("2 columns"),
    Grid3("3 columns"),
    List("List")
}

enum class ThemeMode(val label: String) { System("System"), Light("Light"), Dark("Dark") }

data class RecentEntry(
    val path: String,
    val lastOpenedMs: Long,
    val page: Int,
    val scale: Float,
)

/** A user-made folder. Virtual: membership only, the PDF files are never moved or modified. */
data class PdfCollection(
    val id: String,
    val name: String,
    val paths: List<String>,
    val createdMs: Long,
)

data class StoreData(
    val recents: List<RecentEntry> = emptyList(),
    val bookmarks: Map<String, List<Int>> = emptyMap(),
    val collections: List<PdfCollection> = emptyList(),
)

fun formatSize(bytes: Long): String {
    if (bytes < 1024) return "$bytes B"
    val kb = bytes / 1024.0
    if (kb < 1024) return String.format(Locale.US, "%.0f KB", kb)
    val mb = kb / 1024.0
    if (mb < 1024) return String.format(Locale.US, "%.1f MB", mb)
    return String.format(Locale.US, "%.2f GB", mb / 1024.0)
}
