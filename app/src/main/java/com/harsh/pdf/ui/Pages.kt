package com.harsh.pdf.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.harsh.pdf.LibraryVm
import com.harsh.pdf.data.PdfCollection
import com.harsh.pdf.data.PdfDoc
import com.harsh.pdf.data.RecentEntry
import com.harsh.pdf.data.SortMode
import com.harsh.pdf.data.ThemeMode
import com.harsh.pdf.data.ViewMode
import com.kyant.capsule.ContinuousRoundedRectangle
import io.github.neoruaa.glasmio.core.GlasmioTheme
import io.github.neoruaa.glasmio.core.IosTypography
import io.github.neoruaa.glasmio.core.systemGray5
import io.github.neoruaa.glasmio.icons.SfIcon
import io.github.neoruaa.glasmio.scaffold.GlasmioPinnedPage
import io.github.neoruaa.glasmio.scaffold.rememberGlasmioHeaderCollapse
import io.github.neoruaa.glasmio.scaffold.rememberGlasmioHeaderScrollEdge
import io.github.neoruaa.glasmio.ui.GlasmioButton
import io.github.neoruaa.glasmio.ui.GlasmioButtonSize
import io.github.neoruaa.glasmio.ui.GlasmioIconButton
import io.github.neoruaa.glasmio.ui.GlasmioMenu
import io.github.neoruaa.glasmio.ui.GlasmioMenuItem

/** Multi-select state shared by every grid. */
class Selection {
    val paths = mutableStateListOf<String>()
    var active by mutableStateOf(false)
    val count: Int get() = paths.size
    fun start(p: String) { active = true; if (p !in paths) paths.add(p) }
    fun toggle(p: String) { if (p in paths) paths.remove(p) else paths.add(p) }
    fun clear() { paths.clear(); active = false }
    fun selectAll(all: List<String>) { active = true; paths.clear(); paths.addAll(all) }
    operator fun contains(p: String) = p in paths
}

/** What the pages can ask the host (AppRoot) to do. */
class PageActions(
    val openDoc: (PdfDoc) -> Unit,
    val docMenu: (PdfDoc) -> Unit,
    val grantAccess: () -> Unit,
    val pickPdf: () -> Unit,
    val newFolder: () -> Unit,
    val folderMenu: (PdfCollection) -> Unit,
    val openCollection: (PdfCollection) -> Unit,
    val openDeviceFolder: (String) -> Unit,
    val openSettings: () -> Unit,
)

@Composable
fun LargeTitle(title: String, subtitle: String?, showLogo: Boolean, modifier: Modifier = Modifier) {
    val colors = GlasmioTheme.colors
    Row(modifier.fillMaxWidth().padding(top = 2.dp, bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        if (showLogo) { HarshLogo(42.dp); Spacer(Modifier.width(12.dp)) }
        Column {
            Text(title, style = IosTypography.largeTitle, fontWeight = FontWeight.Bold, color = colors.content)
            if (subtitle != null) Text(subtitle, style = IosTypography.subheadline, color = colors.secondaryContent)
        }
    }
}

fun LazyGridScope.fullSpan(key: Any, content: @Composable () -> Unit) {
    item(key = key, span = { GridItemSpan(maxLineSpan) }) { content() }
}

@Composable
fun DocGrid(
    vm: LibraryVm,
    docs: List<PdfDoc>,
    state: LazyGridState,
    padding: PaddingValues,
    selection: Selection,
    actions: PageActions,
    modifier: Modifier = Modifier,
    openedAt: Map<String, Long> = emptyMap(),
    header: (LazyGridScope.() -> Unit)? = null,
    footer: (LazyGridScope.() -> Unit)? = null,
) {
    BoxWithConstraints(modifier.fillMaxSize()) {
        val cols = when (vm.viewMode) {
            ViewMode.Grid2 -> 2
            ViewMode.Grid3 -> 3
            ViewMode.List -> 1
            ViewMode.Auto -> if (maxWidth >= 600.dp) 3 else 2
        }
        LazyVerticalGrid(
            columns = GridCells.Fixed(cols),
            state = state,
            contentPadding = padding,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            verticalArrangement = Arrangement.spacedBy(if (cols == 1) 10.dp else 16.dp),
            modifier = Modifier.fillMaxSize(),
        ) {
            header?.invoke(this)
            items(items = docs, key = { it.path }) { doc ->
                val itemMod = if (vm.prefs.smoothMotion) Modifier.animateItem() else Modifier
                val sel = doc.path in selection
                val click = { if (selection.active) selection.toggle(doc.path) else actions.openDoc(doc) }
                val long = { if (selection.active) selection.toggle(doc.path) else selection.start(doc.path) }
                if (cols == 1) PdfRow(
                    vm, doc, selection.active, sel, openedAt[doc.path]?.let { "opened ${relTime(it)}" },
                    click, long, { actions.docMenu(doc) }, itemMod,
                ) else PdfCard(
                    vm, doc, selection.active, sel, openedAt[doc.path],
                    click, long, { actions.docMenu(doc) }, itemMod,
                )
            }
            footer?.invoke(this)
        }
    }
}

// ------------------------------------------------------------------------------------------ header menus

@Composable
private fun SortMenu(vm: LibraryVm) {
    var open by remember { mutableStateOf(false) }
    GlasmioMenu(
        expanded = open, onExpandedChange = { open = it }, itemCount = SortMode.entries.size,
        anchor = { toggle -> GlasmioIconButton(toggle) { SfIcon("arrow.up.arrow.down", "Sort") } },
    ) { backdrop, close ->
        SortMode.entries.forEach { m ->
            GlasmioMenuItem(m.label, { vm.setSort(m); close() }, systemName = if (vm.sortMode == m) "checkmark" else null, backdrop = backdrop)
        }
    }
}

@Composable
private fun LayoutMenu(vm: LibraryVm) {
    var open by remember { mutableStateOf(false) }
    GlasmioMenu(
        expanded = open, onExpandedChange = { open = it }, itemCount = ViewMode.entries.size,
        anchor = { toggle -> GlasmioIconButton(toggle) { SfIcon(if (vm.viewMode == ViewMode.List) "list.bullet" else "square.grid.2x2", "Layout") } },
    ) { backdrop, close ->
        ViewMode.entries.forEach { m ->
            GlasmioMenuItem(m.label, { vm.setView(m); close() }, systemName = if (vm.viewMode == m) "checkmark" else null, backdrop = backdrop)
        }
    }
}

@Composable
private fun MoreMenu(vm: LibraryVm, selection: Selection, actions: PageActions) {
    var open by remember { mutableStateOf(false) }
    val count = if (vm.hasAccess) 5 else 6
    GlasmioMenu(
        expanded = open, onExpandedChange = { open = it }, itemCount = count,
        anchor = { toggle -> GlasmioIconButton(toggle) { SfIcon("ellipsis", "More") } },
    ) { backdrop, close ->
        GlasmioMenuItem("Refresh library", { vm.refresh(); close() }, systemName = "arrow.clockwise", backdrop = backdrop)
        GlasmioMenuItem("Open a PDF…", { actions.pickPdf(); close() }, systemName = "doc.badge.plus", backdrop = backdrop)
        GlasmioMenuItem("Select PDFs", { selection.active = true; close() }, systemName = "checkmark.circle", backdrop = backdrop)
        val next = when (vm.themeMode) { ThemeMode.System -> ThemeMode.Light; ThemeMode.Light -> ThemeMode.Dark; ThemeMode.Dark -> ThemeMode.System }
        GlasmioMenuItem("Settings", { actions.openSettings(); close() }, systemName = "gearshape", backdrop = backdrop)
        GlasmioMenuItem("Appearance: ${vm.themeMode.label}", { vm.setTheme(next); close() }, systemName = if (vm.themeMode == ThemeMode.Dark) "moon" else "sun.max", backdrop = backdrop)
        if (!vm.hasAccess) GlasmioMenuItem("Allow access to all PDFs", { actions.grantAccess(); close() }, systemName = "lock.open", backdrop = backdrop)
    }
}

@Composable
fun androidx.compose.foundation.layout.RowScope.SelectionHeaderActions(selection: Selection, allPaths: List<String>) {
    GlasmioButton(onClick = { selection.selectAll(allPaths) }, size = GlasmioButtonSize.Medium) {
        Text("Select All", color = GlasmioTheme.colors.content, fontWeight = FontWeight.SemiBold)
    }
    GlasmioButton(onClick = { selection.clear() }, size = GlasmioButtonSize.Medium) {
        Text("Cancel", color = GlasmioTheme.colors.content)
    }
}

// ------------------------------------------------------------------------------------------ Home

@Composable
fun LibraryPage(
    vm: LibraryVm,
    gridState: LazyGridState,
    selection: Selection,
    bottomInset: Dp,
    actions: PageActions,
) {
    val docs = vm.sortedDocs
    val collapse = rememberGlasmioHeaderCollapse(gridState)
    val edge = rememberGlasmioHeaderScrollEdge(gridState)
    val openedAt = remember(vm.recents) { vm.recents.associate { it.path to it.lastOpenedMs } }
    GlasmioPinnedPage(
        title = if (selection.active) "${selection.count} Selected" else "Library",
        scrollBarState = gridState,
        bottomPadding = bottomInset,
        actions = {
            if (selection.active) SelectionHeaderActions(selection, docs.map { it.path })
            else { SortMenu(vm); LayoutMenu(vm); MoreMenu(vm, selection, actions) }
        },
        collapseProgress = collapse,
        topBarBlurProgress = edge,
    ) { padding ->
        DocGrid(
            vm, docs, gridState, padding, selection, actions, openedAt = openedAt,
            header = {
                fullSpan("title") {
                    val sub = when {
                        vm.scanning && docs.isEmpty() -> "Scanning…"
                        vm.scanning -> "${docs.size} PDFs · scanning…"
                        else -> "Library · ${docs.size} PDF${if (docs.size == 1) "" else "s"}"
                    }
                    LargeTitle("HARSH PDF", sub, showLogo = true)
                }
                if (!vm.hasAccess && docs.isNotEmpty()) fullSpan("access-note") {
                    AccessNote(actions.grantAccess)
                }
                if (docs.isEmpty()) fullSpan("state") {
                    when {
                        !vm.hasAccess -> StateView(
                            "lock.open", "Allow access to find your PDFs",
                            "HARSH PDF needs “All files access” once, so it can list every PDF on this phone automatically and delete or rename them without extra prompts. Nothing leaves your device.",
                            primaryLabel = "Allow access", onPrimary = actions.grantAccess,
                            secondaryLabel = "Open a single PDF", onSecondary = actions.pickPdf,
                        )
                        vm.scanning || !vm.scannedOnce -> StateView(
                            "doc.richtext", "Looking for PDFs…", "Scanning your storage. Documents appear here as they are found.",
                            loading = true,
                        )
                        else -> StateView(
                            "doc.richtext", "No PDFs found",
                            "There are no PDF files on this device yet. Download or save one and it will appear here.",
                            primaryLabel = "Scan again", onPrimary = { vm.refresh() },
                            secondaryLabel = "Open a PDF", onSecondary = actions.pickPdf,
                        )
                    }
                }
            },
        )
    }
}

@Composable
private fun AccessNote(onGrant: () -> Unit) {
    val colors = GlasmioTheme.colors
    Row(
        Modifier.fillMaxWidth().clip(ContinuousRoundedRectangle(18.dp)).background(colors.accent.copy(alpha = 0.12f))
            .clickable(onClick = onGrant).padding(14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        SfIcon("lock.open", null, tint = colors.accent, size = 22.dp)
        Spacer(Modifier.width(10.dp))
        Text("Only some PDFs are visible. Tap to allow access to all PDFs on this phone.", style = IosTypography.footnote, color = colors.content, modifier = Modifier.weight(1f))
    }
}

// ------------------------------------------------------------------------------------------ Recent

@Composable
fun RecentPage(
    vm: LibraryVm,
    gridState: LazyGridState,
    selection: Selection,
    bottomInset: Dp,
    actions: PageActions,
) {
    val items = vm.recentItems
    val collapse = rememberGlasmioHeaderCollapse(gridState)
    val edge = rememberGlasmioHeaderScrollEdge(gridState)
    val colors = GlasmioTheme.colors
    GlasmioPinnedPage(
        title = if (selection.active) "${selection.count} Selected" else "Recent",
        scrollBarState = gridState, bottomPadding = bottomInset,
        actions = {
            if (selection.active) SelectionHeaderActions(selection, items.map { it.first.path })
            else if (items.isNotEmpty()) GlasmioIconButton({ vm.clearRecents() }) { SfIcon("trash", "Clear history") }
        },
        collapseProgress = collapse, topBarBlurProgress = edge,
    ) { padding ->
        DocGrid(
            vm, items.map { it.first }, gridState, padding, selection, actions,
            openedAt = items.associate { it.first.path to it.second.lastOpenedMs },
            header = {
                fullSpan("title") { LargeTitle("Recent", "${items.size} recently opened", false) }
                if (items.isNotEmpty()) fullSpan("continue") {
                    val (doc, entry) = items.first()
                    ContinueCard(vm, doc, entry) { actions.openDoc(doc) }
                }
                if (items.isEmpty()) fullSpan("empty") {
                    StateView("clock", "Nothing here yet", "PDFs you open show up here, and HARSH PDF remembers the page where you stopped reading.")
                }
            },
        )
    }
}

@Composable
private fun ContinueCard(vm: LibraryVm, doc: PdfDoc, entry: RecentEntry, onClick: () -> Unit) {
    val colors = GlasmioTheme.colors
    val thumb by rememberThumb(vm, doc)
    Row(
        Modifier.fillMaxWidth().clip(ContinuousRoundedRectangle(24.dp))
            .background(Brush.linearGradient(listOf(colors.accent.copy(alpha = 0.22f), colors.accent.copy(alpha = 0.07f))))
            .clickable(onClick = onClick).padding(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.width(64.dp).aspectRatio(0.74f).clip(ContinuousRoundedRectangle(12.dp))) { PdfThumbnail(thumb, Modifier.fillMaxSize(), inset = 3.dp, radius = 2.dp) }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text("CONTINUE READING", style = IosTypography.caption2, fontWeight = FontWeight.Bold, color = colors.accent)
            Text(doc.title, style = IosTypography.headline, color = colors.content, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text("Page ${entry.page + 1} · ${relTime(entry.lastOpenedMs)}", style = IosTypography.footnote, color = colors.secondaryContent)
        }
        SfIcon("chevron.right", null, tint = colors.secondaryContent, size = 18.dp)
    }
}

// ------------------------------------------------------------------------------------------ Folders

@Composable
fun FoldersPage(
    vm: LibraryVm,
    gridState: LazyGridState,
    bottomInset: Dp,
    actions: PageActions,
) {
    val collapse = rememberGlasmioHeaderCollapse(gridState)
    val edge = rememberGlasmioHeaderScrollEdge(gridState)
    var sortByCount by remember { mutableStateOf(false) }
    val mine = vm.collections.let { l -> if (sortByCount) l.sortedByDescending { it.paths.size } else l.sortedBy { it.name.lowercase() } }
    val allDevice = vm.deviceFolders
    val device = remember(allDevice, sortByCount) { if (sortByCount) allDevice.sortedByDescending { it.second.size } else allDevice }
    var sortOpen by remember { mutableStateOf(false) }
    GlasmioPinnedPage(
        title = "Folders", scrollBarState = gridState, bottomPadding = bottomInset,
        actions = {
            GlasmioMenu(
                expanded = sortOpen, onExpandedChange = { sortOpen = it }, itemCount = 2,
                anchor = { toggle -> GlasmioIconButton(toggle) { SfIcon("arrow.up.arrow.down", "Sort folders") } },
            ) { backdrop, close ->
                GlasmioMenuItem("Name", { sortByCount = false; close() }, systemName = if (!sortByCount) "checkmark" else null, backdrop = backdrop)
                GlasmioMenuItem("Most PDFs", { sortByCount = true; close() }, systemName = if (sortByCount) "checkmark" else null, backdrop = backdrop)
            }
            GlasmioIconButton(actions.newFolder) { SfIcon("folder.badge.plus", "New folder") }
        },
        collapseProgress = collapse, topBarBlurProgress = edge,
    ) { padding ->
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val cols = if (maxWidth >= 600.dp) 3 else 2
            LazyVerticalGrid(
                columns = GridCells.Fixed(cols), state = gridState, contentPadding = padding,
                horizontalArrangement = Arrangement.spacedBy(14.dp), verticalArrangement = Arrangement.spacedBy(16.dp),
                modifier = Modifier.fillMaxSize(),
            ) {
                fullSpan("title") { LargeTitle("Folders", "${mine.size} folders · ${device.size} on device", false) }
                fullSpan("mine-h") { SectionLabel("MY FOLDERS") }
                if (mine.isEmpty()) fullSpan("mine-empty") {
                    StateView(
                        "folder.badge.plus", "Create your first folder",
                        "Folders are collections: group PDFs together without moving or changing the files.",
                        primaryLabel = "New folder", onPrimary = actions.newFolder,
                    )
                }
                items(mine, key = { "c" + it.id }) { c ->
                    val docs = remember(c, vm.docs, vm.sortMode) { vm.docsIn(c) }
                    FolderCard(vm, c.name, docs, virtual = true, onClick = { actions.openCollection(c) }, onMenu = { actions.folderMenu(c) }, modifier = Modifier.animateItem())
                }
                if (device.isNotEmpty()) fullSpan("dev-h") { SectionLabel("ON THIS DEVICE") }
                items(device, key = { "d" + it.first }) { (path, docs) ->
                    FolderCard(vm, java.io.File(path).name.ifEmpty { path }, docs, virtual = false, onClick = { actions.openDeviceFolder(path) }, onMenu = null, modifier = Modifier.animateItem())
                }
            }
        }
    }
}

@Composable
fun SectionLabel(text: String) {
    Text(text, style = IosTypography.caption1, fontWeight = FontWeight.SemiBold, color = GlasmioTheme.colors.secondaryContent, modifier = Modifier.padding(start = 4.dp, top = 6.dp))
}

@Composable
private fun MiniPage(vm: LibraryVm, doc: PdfDoc, modifier: Modifier) {
    val thumb by rememberThumb(vm, doc)
    val bmp = thumb?.bitmap
    Box(modifier.clip(androidx.compose.foundation.shape.RoundedCornerShape(5.dp)).background(Color.White)) {
        if (bmp != null) androidx.compose.foundation.Image(
            bitmap = bmp.asImageBitmap(), contentDescription = null,
            contentScale = androidx.compose.ui.layout.ContentScale.Crop, alignment = Alignment.TopCenter,
            modifier = Modifier.fillMaxSize(),
        )
    }
}

/** iOS-Files style folder: real first pages peek out of a frosted folder front. */
@Composable
fun FolderCard(
    vm: LibraryVm, name: String, docs: List<PdfDoc>, virtual: Boolean,
    onClick: () -> Unit, onMenu: (() -> Unit)?, modifier: Modifier = Modifier,
) {
    val colors = GlasmioTheme.colors
    val shape = ContinuousRoundedRectangle(26.dp)
    Column(modifier.clip(shape).clickable(onClick = onClick)) {
        Box(Modifier.fillMaxWidth().aspectRatio(1.08f)) {
            // back of the folder with its tab
            Box(
                Modifier.align(Alignment.TopStart).padding(start = 18.dp).size(width = 72.dp, height = 22.dp)
                    .clip(androidx.compose.foundation.shape.RoundedCornerShape(topStart = 12.dp, topEnd = 12.dp))
                    .background(colors.accent.copy(alpha = if (colors.isDark) 0.60f else 0.50f)),
            )
            Box(
                Modifier.fillMaxSize().padding(top = 16.dp).clip(shape)
                    .background(Brush.verticalGradient(listOf(colors.accent.copy(alpha = 0.55f), colors.accent.copy(alpha = 0.34f)))),
            )
            // pages peeking out
            val preview = docs.take(3)
            val mid = (preview.size - 1) / 2f
            Box(Modifier.align(Alignment.TopCenter).padding(top = 30.dp)) {
                preview.forEachIndexed { i, d ->
                    MiniPage(
                        vm, d,
                        Modifier.size(width = 58.dp, height = 78.dp)
                            .offset(x = ((i - mid) * 32).dp)
                            .graphicsLayer { rotationZ = (i - mid) * 7f },
                    )
                }
            }
            // frosted front panel
            Box(
                Modifier.align(Alignment.BottomCenter).fillMaxWidth().fillMaxHeight(0.52f)
                    .clip(androidx.compose.foundation.shape.RoundedCornerShape(topStart = 18.dp, topEnd = 18.dp, bottomStart = 26.dp, bottomEnd = 26.dp))
                    .background(Brush.verticalGradient(listOf(Color.White.copy(alpha = if (colors.isDark) 0.22f else 0.78f), Color.White.copy(alpha = if (colors.isDark) 0.12f else 0.52f)))),
            ) {
                Row(Modifier.align(Alignment.CenterStart).padding(start = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                    SfIcon("folder.fill", null, tint = colors.accent, size = 28.dp)
                    Spacer(Modifier.width(8.dp))
                    Text("${docs.size}", style = IosTypography.title3, fontWeight = FontWeight.Bold, color = colors.content)
                }
                if (onMenu != null) Box(
                    Modifier.align(Alignment.CenterEnd).padding(end = 6.dp).size(36.dp).clip(CircleShape).clickable(onClick = onMenu),
                    contentAlignment = Alignment.Center,
                ) { SfIcon("ellipsis", "Folder options", tint = colors.secondaryContent, size = 18.dp) }
            }
        }
        Spacer(Modifier.height(8.dp))
        Text(name, style = IosTypography.subheadline, fontWeight = FontWeight.SemiBold, color = colors.content, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(horizontal = 6.dp))
        Text("${docs.size} PDF${if (docs.size == 1) "" else "s"}${if (virtual) "" else " · on device"}", style = IosTypography.caption1, color = colors.secondaryContent, modifier = Modifier.padding(horizontal = 6.dp))
    }
}

@Composable
fun FolderDetailPage(
    vm: LibraryVm,
    title: String,
    docs: List<PdfDoc>,
    isCollection: Boolean,
    gridState: LazyGridState,
    selection: Selection,
    bottomInset: Dp,
    actions: PageActions,
    onBack: () -> Unit,
    onAddPdfs: (() -> Unit)?,
    onFolderOptions: (() -> Unit)?,
) {
    BackHandler(enabled = !selection.active, onBack = onBack)
    val collapse = rememberGlasmioHeaderCollapse(gridState)
    val edge = rememberGlasmioHeaderScrollEdge(gridState)
    GlasmioPinnedPage(
        title = if (selection.active) "${selection.count} Selected" else title,
        scrollBarState = gridState, bottomPadding = bottomInset,
        onNavigateBack = if (selection.active) null else onBack,
        actions = {
            if (selection.active) SelectionHeaderActions(selection, docs.map { it.path })
            else {
                if (onAddPdfs != null) GlasmioIconButton(onAddPdfs) { SfIcon("plus", "Add PDFs") }
                if (onFolderOptions != null) GlasmioIconButton(onFolderOptions) { SfIcon("ellipsis", "Folder options") }
            }
        },
        collapseProgress = collapse, topBarBlurProgress = edge,
    ) { padding ->
        DocGrid(
            vm, docs, gridState, padding, selection, actions,
            header = {
                fullSpan("title") { LargeTitle(title, "${docs.size} PDF${if (docs.size == 1) "" else "s"}", false) }
                if (docs.isEmpty()) fullSpan("empty") {
                    StateView(
                        "folder", "This folder is empty",
                        if (isCollection) "Add PDFs here, or use “Move to folder” from the library." else "No PDFs in this folder.",
                        primaryLabel = if (onAddPdfs != null) "Add PDFs" else null, onPrimary = onAddPdfs,
                    )
                }
            },
        )
    }
}

// ------------------------------------------------------------------------------------------ Search results

@Composable
fun SearchResults(
    vm: LibraryVm,
    padding: PaddingValues,
    selection: Selection,
    actions: PageActions,
) {
    val q = vm.query.trim().lowercase()
    val colMatches = vm.collections.filter { it.name.lowercase().contains(q) }
    val deviceMatches = remember(vm.deviceFolders, q) { vm.deviceFolders.filter { java.io.File(it.first).name.lowercase().contains(q) }.take(6) }
    val docs = vm.searchResults
    val state = androidx.compose.foundation.lazy.grid.rememberLazyGridState()
    DocGrid(
        vm, docs, state, padding, selection, actions,
        header = {
            if (colMatches.isNotEmpty() || deviceMatches.isNotEmpty()) {
                fullSpan("folders-h") { SectionLabel("FOLDERS") }
                colMatches.forEach { c ->
                    fullSpan("sc" + c.id) { FolderRowItem(c.name, "${c.paths.size} PDFs") { actions.openCollection(c) } }
                }
                deviceMatches.forEach { (path, list) ->
                    fullSpan("sd$path") { FolderRowItem(java.io.File(path).name, "${list.size} PDFs · device") { actions.openDeviceFolder(path) } }
                }
            }
            if (docs.isNotEmpty()) fullSpan("docs-h") { SectionLabel("PDFS · ${docs.size}") }
            if (docs.isEmpty() && colMatches.isEmpty() && deviceMatches.isEmpty()) fullSpan("none") {
                StateView("magnifyingglass", "No results", "Nothing matches “${vm.query.trim()}”. Try a shorter name, part of a folder name, or the document title.")
            }
        },
    )
}

@Composable
private fun FolderRowItem(name: String, sub: String, onClick: () -> Unit) {
    val colors = GlasmioTheme.colors
    Row(
        Modifier.fillMaxWidth().clip(ContinuousRoundedRectangle(16.dp)).background(colors.elevatedBackground).clickable(onClick = onClick).padding(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        SfIcon("folder.fill", null, tint = colors.accent, size = 26.dp)
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(name, style = IosTypography.subheadline, fontWeight = FontWeight.SemiBold, color = colors.content, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(sub, style = IosTypography.caption1, color = colors.secondaryContent)
        }
    }
}
