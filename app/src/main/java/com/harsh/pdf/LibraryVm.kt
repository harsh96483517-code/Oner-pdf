package com.harsh.pdf

import android.app.Application
import android.app.PendingIntent
import android.content.Intent
import android.net.Uri
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import com.harsh.pdf.data.*
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale
import java.util.UUID

/** A transient glass message at the top of the screen. */
data class Banner(val text: String, val isError: Boolean = false, val actionLabel: String? = null, val action: (() -> Unit)? = null, val id: Long = System.nanoTime())

class LibraryVm(app: Application) : AndroidViewModel(app) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val store = LocalStore(app)
    val prefs = Prefs(app)
    val thumbs = ThumbnailRepository(app)

    // ---- library
    var docs by mutableStateOf<List<PdfDoc>>(emptyList()); private set
    var scanning by mutableStateOf(false); private set
    var hasAccess by mutableStateOf(PdfScanner.hasAllFilesAccess()); private set
    var scannedOnce by mutableStateOf(false); private set

    // ---- preferences
    var sortMode by mutableStateOf(prefs.sortMode); private set
    var viewMode by mutableStateOf(prefs.viewMode); private set
    var themeMode by mutableStateOf(prefs.themeMode); private set

    // ---- persisted user data
    private var data by mutableStateOf(store.load())
    val recents: List<RecentEntry> get() = data.recents
    val collections: List<PdfCollection> get() = data.collections
    fun bookmarksOf(path: String): List<Int> = data.bookmarks[path].orEmpty()

    // ---- search
    var query by mutableStateOf("")
    var searchResults by mutableStateOf<List<PdfDoc>>(emptyList()); private set
    private val metaIndex = HashMap<String, String>()
    private var metaJob: Job? = null

    // ---- PDFs opened from other apps (ACTION_VIEW)
    var externalOpen by mutableStateOf<File?>(null)

    fun handleViewIntent(uri: android.net.Uri) {
        scope.launch {
            val f = withContext(Dispatchers.IO) { FileOps.importUri(getApplication(), uri) }
            if (f == null) { toast("That PDF could not be opened", true); return@launch }
            addOrUpdateDoc(f)
            externalOpen = f
        }
    }

    // ---- in-app updates (GitHub Releases)
    var updateInfo by mutableStateOf<UpdateInfo?>(null); private set
    var updatePromptOpen by mutableStateOf(false); private set
    private var readyApk: Pair<String, File>? = null

    /** Looks for a newer release. [manual] = the user asked, so say something even when there is nothing new. */
    fun checkForUpdates(manual: Boolean) {
        scope.launch {
            if (manual) toast("Checking for updates…")
            val info = Updater.fetchLatest()
            val current = Updater.installedVersionName(getApplication())
            when {
                info == null -> if (manual) toast("Could not reach GitHub. Check your internet connection.", true)
                Updater.isNewer(info.tag, current) -> { updateInfo = info; updatePromptOpen = true }
                manual -> toast("You have the latest version ($current)")
            }
        }
    }

    fun dismissUpdatePrompt() { updatePromptOpen = false }

    fun openUrl(url: String) {
        runCatching {
            getApplication<Application>().startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }

    /** Downloads the APK of [updateInfo] and opens the system installer. */
    fun startUpdate() {
        val info = updateInfo ?: return
        updatePromptOpen = false
        scope.launch {
            val app = getApplication<Application>()
            var file = readyApk?.takeIf { it.first == info.tag && it.second.exists() }?.second
            if (file == null) {
                busyText = "Downloading update… 0%"
                val res = runCatching {
                    Updater.download(app, info) { pct -> scope.launch(Dispatchers.Main) { busyText = "Downloading update… $pct%" } }
                }
                busyText = null
                file = res.getOrNull()
                if (file == null) {
                    toast("Update download failed: ${res.exceptionOrNull()?.message ?: "network error"}", true, "Retry") { startUpdate() }
                    return@launch
                }
                val problem = Updater.verify(app, file)
                if (problem != null) {
                    toast(problem, true, "Open page") { openUrl(info.pageUrl) }
                    return@launch
                }
                readyApk = info.tag to file
            }
            when (val outcome = Updater.install(app, file)) {
                InstallOutcome.Started -> {}
                InstallOutcome.NeedsPermission -> toast(
                    "Allow “Install unknown apps” for HARSH PDF, come back and tap Update again.", false, "Update",
                ) { updatePromptOpen = true }
                is InstallOutcome.Rejected -> toast(outcome.message, true)
            }
        }
    }

    // ---- feedback
    var banner by mutableStateOf<Banner?>(null); private set
    var busyText by mutableStateOf<String?>(null); private set
    var pendingSystemDelete by mutableStateOf<PendingIntent?>(null)
    private var pendingDeleteCount = 0

    private var scanJob: Job? = null
    private var saveJob: Job? = null
    private var searchJob: Job? = null

    init {
        loadMetaCache()
        refresh()
        if (prefs.autoUpdateCheck) scope.launch { delay(4000); checkForUpdates(manual = false) }
    }

    // ------------------------------------------------------------------ scanning

    fun refresh() {
        hasAccess = PdfScanner.hasAllFilesAccess()
        scanJob?.cancel()
        scanJob = scope.launch {
            scanning = true
            try {
                PdfScanner.scan(getApplication()).collect { snap ->
                    // Merge partial results into what is shown; the final snapshot replaces the list (removes deleted files).
                    docs = if (snap.done) snap.docs else (docs + snap.docs).distinctBy { it.path }
                    if (snap.done) {
                        scannedOnce = true
                        pruneMissing()
                        startMetaIndexing()
                    }
                }
            } finally {
                scanning = false
            }
            recomputeSearch()
        }
    }

    /** Called when the app returns from system settings after the user granted "All files access". */
    fun onResume() {
        val now = PdfScanner.hasAllFilesAccess()
        if (now != hasAccess) refresh()
        hasAccess = now
    }

    private fun pruneMissing() {
        val alive = docs.map { it.path }.toHashSet()
        val newRecents = data.recents.filter { alive.contains(it.path) || File(it.path).exists() }
        val newCollections = data.collections.map { c -> c.copy(paths = c.paths.filter { alive.contains(it) || File(it).exists() }) }
        if (newRecents.size != data.recents.size || newCollections != data.collections) {
            data = data.copy(recents = newRecents, collections = newCollections)
            persist()
        }
    }

    fun addOrUpdateDoc(file: File) {
        FileOps.notifyNewFile(getApplication(), file)
        val d = PdfDoc(file.absolutePath, file.length(), file.lastModified())
        docs = (listOf(d) + docs.filter { it.path != d.path })
        recomputeSearch()
    }

    // ------------------------------------------------------------------ derived lists

    /** Cached by Compose: recomputed only when the library, sort order or history changes (never per scroll frame). */
    val sortedDocs: List<PdfDoc> by derivedStateOf { sortMode.sort(docs) }

    fun docByPath(path: String): PdfDoc? = docs.firstOrNull { it.path == path }

    val recentItems: List<Pair<PdfDoc, RecentEntry>> by derivedStateOf {
        val byPath = docs.associateBy { it.path }
        data.recents.sortedByDescending { it.lastOpenedMs }.mapNotNull { r ->
            val d = byPath[r.path] ?: File(r.path).takeIf { it.exists() }?.let { PdfDoc(r.path, it.length(), it.lastModified()) }
            d?.let { it to r }
        }
    }

    fun docsIn(collection: PdfCollection): List<PdfDoc> {
        val byPath = docs.associateBy { it.path }
        return sortMode.sort(collection.paths.mapNotNull { byPath[it] })
    }

    /** Real directories that contain PDFs, with their documents. */
    val deviceFolders: List<Pair<String, List<PdfDoc>>> by derivedStateOf {
        docs.groupBy { it.folderPath }.entries
            .sortedBy { it.key.lowercase(Locale.ROOT) }
            .map { it.key to sortMode.sort(it.value) }
    }

    // ------------------------------------------------------------------ preferences

    fun setSort(m: SortMode) { sortMode = m; prefs.sortMode = m }
    fun setView(m: ViewMode) { viewMode = m; prefs.viewMode = m }
    fun setTheme(m: ThemeMode) { themeMode = m; prefs.themeMode = m }

    // ------------------------------------------------------------------ recents / positions / bookmarks

    fun recordOpen(path: String, page: Int = 0, scale: Float = 1f) {
        val prev = data.recents.firstOrNull { it.path == path }
        val entry = RecentEntry(path, System.currentTimeMillis(), page.coerceAtLeast(0), scale.takeIf { it in 0.3f..8f } ?: 1f)
        data = data.copy(recents = (listOf(entry) + data.recents.filter { it.path != path }).take(200))
        if (prev == null || prev.page != page) persist()
        else persist()
    }

    fun savePosition(path: String, page: Int, scale: Float) {
        val cur = data.recents.firstOrNull { it.path == path } ?: return
        data = data.copy(recents = data.recents.map { if (it.path == path) cur.copy(page = page, scale = scale) else it })
        persist()
    }

    fun lastPosition(path: String): RecentEntry? = data.recents.firstOrNull { it.path == path }

    fun clearRecents() { data = data.copy(recents = emptyList()); persist() }

    fun toggleBookmark(path: String, page: Int) {
        val cur = data.bookmarks[path].orEmpty()
        val next = if (page in cur) cur - page else (cur + page).sorted()
        data = data.copy(bookmarks = data.bookmarks + (path to next))
        persist()
    }

    // ------------------------------------------------------------------ collections (virtual folders)

    fun createCollection(name: String, initial: List<String> = emptyList()): PdfCollection? {
        val n = name.trim()
        if (n.isEmpty()) return null
        if (data.collections.any { it.name.equals(n, true) }) { toast("A folder named “$n” already exists", true); return null }
        val c = PdfCollection(UUID.randomUUID().toString(), n, initial.distinct(), System.currentTimeMillis())
        data = data.copy(collections = data.collections + c)
        persist()
        return c
    }

    fun renameCollection(id: String, name: String) {
        val n = name.trim()
        if (n.isEmpty()) return
        data = data.copy(collections = data.collections.map { if (it.id == id) it.copy(name = n) else it })
        persist()
    }

    fun deleteCollection(id: String) {
        data = data.copy(collections = data.collections.filterNot { it.id == id })
        persist()
        toast("Folder deleted. Your PDFs were not touched.")
    }

    fun addToCollection(id: String, paths: List<String>) {
        data = data.copy(collections = data.collections.map { c ->
            if (c.id == id) c.copy(paths = (c.paths + paths).distinct()) else c
        })
        persist()
        val name = data.collections.firstOrNull { it.id == id }?.name ?: "folder"
        toast("${paths.size} PDF${if (paths.size == 1) "" else "s"} added to “$name”")
    }

    fun removeFromCollection(id: String, paths: List<String>) {
        data = data.copy(collections = data.collections.map { c ->
            if (c.id == id) c.copy(paths = c.paths - paths.toSet()) else c
        })
        persist()
    }

    // ------------------------------------------------------------------ delete / rename

    fun deleteDocs(paths: List<String>) {
        if (paths.isEmpty()) return
        scope.launch {
            busyText = "Deleting…"
            val result = withContext(Dispatchers.IO) { FileOps.delete(getApplication(), paths) }
            busyText = null
            applyDeleted(result.deleted)
            if (result.failed.isNotEmpty()) {
                val pi = withContext(Dispatchers.IO) { FileOps.systemDeleteRequest(getApplication(), result.failed) }
                if (pi != null) {
                    pendingDeleteCount = result.failed.size
                    pendingSystemDelete = pi
                    toast(if (result.deleted.isEmpty()) "Android needs your confirmation to delete this file" else "Deleted ${result.deleted.size}. Confirm the rest in the system dialog.")
                } else {
                    toast(
                        if (result.deleted.isEmpty()) "Could not delete ${result.failed.size} file${if (result.failed.size == 1) "" else "s"}. Permission denied."
                        else "Deleted ${result.deleted.size} of ${paths.size}. ${result.failed.size} could not be deleted (permission denied).",
                        true,
                    )
                }
            } else {
                toast("Deleted ${result.deleted.size} PDF${if (result.deleted.size == 1) "" else "s"}")
            }
        }
    }

    /** Result of the system delete confirmation. */
    fun onSystemDeleteResult(ok: Boolean) {
        pendingSystemDelete = null
        if (ok) { toast("Deleted $pendingDeleteCount PDF${if (pendingDeleteCount == 1) "" else "s"}"); refresh() }
        else toast("Deletion cancelled")
    }

    private fun applyDeleted(deleted: List<String>) {
        if (deleted.isEmpty()) return
        val gone = deleted.toHashSet()
        docs = docs.filterNot { it.path in gone }
        data = data.copy(
            recents = data.recents.filterNot { it.path in gone },
            bookmarks = data.bookmarks - gone,
            collections = data.collections.map { c -> c.copy(paths = c.paths.filterNot { it in gone }) },
        )
        gone.forEach { thumbs.forget(it) }
        persist()
        recomputeSearch()
    }

    fun rename(doc: PdfDoc, newName: String) {
        scope.launch {
            val dst = withContext(Dispatchers.IO) { FileOps.rename(getApplication(), doc.path, newName) }
            if (dst == null) { toast("Could not rename. The name may be invalid or already used.", true); return@launch }
            val newPath = dst.absolutePath
            docs = docs.map { if (it.path == doc.path) PdfDoc(newPath, dst.length(), dst.lastModified()) else it }
            data = data.copy(
                recents = data.recents.map { if (it.path == doc.path) it.copy(path = newPath) else it },
                bookmarks = data.bookmarks[doc.path]?.let { (data.bookmarks - doc.path) + (newPath to it) } ?: data.bookmarks,
                collections = data.collections.map { c -> c.copy(paths = c.paths.map { if (it == doc.path) newPath else it }) },
            )
            persist()
            recomputeSearch()
            toast("Renamed")
        }
    }

    // ------------------------------------------------------------------ search

    fun onQueryChange(q: String) { query = q; recomputeSearch() }

    private fun recomputeSearch() {
        searchJob?.cancel()
        val q = query.trim()
        if (q.isEmpty()) { searchResults = emptyList(); return }
        searchJob = scope.launch {
            delay(120) // debounce typing
            val snapshotDocs = docs
            val cols = data.collections
            val meta = HashMap(metaIndex)
            val result = withContext(Dispatchers.Default) {
                val tokens = q.lowercase(Locale.ROOT).split(Regex("\\s+")).filter { it.isNotEmpty() }
                val inCollections = cols.flatMap { c -> c.paths.map { it to c.name.lowercase(Locale.ROOT) } }
                    .groupBy({ it.first }, { it.second })
                snapshotDocs.filter { d ->
                    val hay = buildString {
                        append(d.fileName.lowercase(Locale.ROOT)).append(' ')
                        append(d.folderName.lowercase(Locale.ROOT)).append(' ')
                        inCollections[d.path]?.forEach { append(it).append(' ') }
                        meta[d.path]?.let { append(it.lowercase(Locale.ROOT)) }
                    }
                    tokens.all { hay.contains(it) }
                }
            }
            searchResults = sortMode.sort(result)
        }
    }

    // ------------------------------------------------------------------ metadata index (title/author/subject), background

    private fun loadMetaCache() {
        val sp = getApplication<Application>().getSharedPreferences("meta_index", 0)
        sp.all.forEach { (k, v) -> if (v is String) metaIndex[k.substringBefore('|')] = v }
    }

    /** Reads title/author of PDFs in the background, gently: small files only, one at a time, after the UI is idle. */
    private fun startMetaIndexing() {
        metaJob?.cancel()
        val sp = getApplication<Application>().getSharedPreferences("meta_index", 0)
        val todo = docs.filter { it.sizeBytes <= 6L * 1024 * 1024 && !sp.contains("${it.path}|${it.modifiedMs}") }
            .sortedByDescending { it.modifiedMs }.take(250)
        if (todo.isEmpty()) return
        metaJob = scope.launch(Dispatchers.IO) {
            delay(5000)
            var changed = 0
            for (d in todo) {
                kotlinx.coroutines.yield()
                val m = PdfOps.metadata(d.file).trim()
                sp.edit().putString("${d.path}|${d.modifiedMs}", m).apply()
                if (m.isNotEmpty()) synchronized(metaIndex) { metaIndex[d.path] = m }
                if (++changed % 40 == 0 && query.isNotBlank()) withContext(Dispatchers.Main) { recomputeSearch() }
                delay(120)
            }
            withContext(Dispatchers.Main) { recomputeSearch() }
        }
    }

    // ------------------------------------------------------------------ JPG export, maintenance

    /** Renders [pages] (0-based) of [renderFile] to JPG files in Pictures/HARSH PDF/<name>. */
    fun exportJpgs(source: File, renderFile: File, pages: List<Int>) {
        if (pages.isEmpty()) return
        scope.launch {
            busyText = "Exporting page 1 of ${pages.size}…"
            val res = withContext(Dispatchers.IO) {
                runCatching {
                    val base = source.name.removeSuffix(".pdf").removeSuffix(".PDF")
                    val dir = FileOps.imagesOutputDir(getApplication(), base)
                    val files = PdfOps.exportJpgs(renderFile, pages, prefs.jpgWidthPx, 92, dir, base) { i, n ->
                        scope.launch(Dispatchers.Main) { busyText = "Exporting page ${minOf(i + 1, n)} of $n…" }
                    }
                    FileOps.scanImages(getApplication(), files)
                    dir to files
                }
            }
            busyText = null
            res.onSuccess { (dir, files) ->
                toast(
                    "Saved ${files.size} JPG${if (files.size == 1) "" else "s"} in ${dir.parentFile?.name}/${dir.name}", false, "Share",
                ) { FileOps.shareImages(getApplication(), files) }
            }.onFailure { toast(PdfOps.friendly(it), true) }
        }
    }

    fun clearThumbnailCache() {
        thumbs.clearAll()
        toast("Preview cache cleared")
    }

    fun resetSettings() {
        prefs.resetAll()
        sortMode = prefs.sortMode; viewMode = prefs.viewMode; themeMode = prefs.themeMode
        toast("Settings reset to defaults")
    }

    // ------------------------------------------------------------------ feedback

    fun toast(text: String, isError: Boolean = false, actionLabel: String? = null, action: (() -> Unit)? = null) {
        banner = Banner(text, isError, actionLabel, action)
    }

    fun dismissBanner(id: Long) { if (banner?.id == id) banner = null }

    fun setBusy(text: String?) { busyText = text }

    // ------------------------------------------------------------------ persistence

    private fun persist() {
        saveJob?.cancel()
        val snapshot = data
        saveJob = scope.launch(Dispatchers.IO) {
            delay(400)
            store.save(snapshot)
        }
    }

    override fun onCleared() {
        runCatching { store.save(data) }
        scope.cancel()
        super.onCleared()
    }
}
