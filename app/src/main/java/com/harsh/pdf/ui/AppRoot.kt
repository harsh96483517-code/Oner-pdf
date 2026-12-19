package com.harsh.pdf.ui

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.harsh.pdf.LibraryVm
import com.harsh.pdf.data.FileOps
import com.harsh.pdf.data.PdfCollection
import com.harsh.pdf.data.PdfDoc
import com.harsh.pdf.tools.ToolFlow
import com.harsh.pdf.tools.ToolId
import com.harsh.pdf.tools.ToolsPage
import com.harsh.pdf.viewer.ViewerScreen
import com.kyant.capsule.ContinuousRoundedRectangle
import com.kyant.shapes.Capsule
import io.github.neoruaa.glasmio.core.GlasmioTheme
import io.github.neoruaa.glasmio.glass.GlassSurface
import io.github.neoruaa.glasmio.glass.GlasmioBackdropHost
import io.github.neoruaa.glasmio.glass.GlasmioBackdropProvider
import io.github.neoruaa.glasmio.glass.LocalBlurBackdrop
import io.github.neoruaa.glasmio.glass.LocalGlassBackdrop
import io.github.neoruaa.glasmio.glass.glassBackdropSource
import io.github.neoruaa.glasmio.glass.render.backdrops.rememberLayerBackdrop
import io.github.neoruaa.glasmio.glass.trackBackdropPosition
import io.github.neoruaa.glasmio.icons.SfIcon
import io.github.neoruaa.glasmio.icons.SfSymbol
import io.github.neoruaa.glasmio.scaffold.GlasmioFloatingSearch
import io.github.neoruaa.glasmio.scaffold.GlasmioNavigationBarWithTrailingItem
import io.github.neoruaa.glasmio.scaffold.glasmioNavigationScrollHint
import io.github.neoruaa.glasmio.scaffold.rememberGlasmioNavigationScrollState
import io.github.neoruaa.glasmio.scaffold.rememberGlasmioSearchTransition
import io.github.neoruaa.glasmio.ui.GlasmioAlertButtonRole
import io.github.neoruaa.glasmio.ui.GlasmioAlertButtonSpec
import io.github.neoruaa.glasmio.ui.GlasmioAlertDialog
import io.github.neoruaa.glasmio.ui.GlasmioTabItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

enum class Tab { Home, Folders, Recent, Tools, Search }

data class ViewerTarget(val doc: PdfDoc, val edit: Boolean)

private val DockHeight = 64.dp

private fun docOf(f: File) = PdfDoc(f.absolutePath, f.length(), f.lastModified())

@Composable
fun AppRoot(vm: LibraryVm) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val colors = GlasmioTheme.colors

    // ------------------------------------------------------------------ navigation / UI state
    var tab by rememberSaveable { mutableStateOf(Tab.Home) }
    val selection = remember { Selection() }
    var viewer by remember { mutableStateOf<ViewerTarget?>(null) }
    var shownViewer by remember { mutableStateOf<ViewerTarget?>(null) }
    if (viewer != null) shownViewer = viewer

    var openCollectionId by rememberSaveable { mutableStateOf<String?>(null) }
    var openDevicePath by rememberSaveable { mutableStateOf<String?>(null) }

    var menuDoc by remember { mutableStateOf<PdfDoc?>(null) }
    var detailsDoc by remember { mutableStateOf<PdfDoc?>(null) }
    var renameDoc by remember { mutableStateOf<PdfDoc?>(null) }
    var deleteTargets by remember { mutableStateOf<List<String>?>(null) }
    var moveTargets by remember { mutableStateOf<List<String>?>(null) }
    var newFolderFor by remember { mutableStateOf<List<String>?>(null) }
    var folderMenu by remember { mutableStateOf<PdfCollection?>(null) }
    var renameFolder by remember { mutableStateOf<PdfCollection?>(null) }
    var deleteFolder by remember { mutableStateOf<PdfCollection?>(null) }
    var addToFolderId by remember { mutableStateOf<String?>(null) }
    var selectionMore by remember { mutableStateOf(false) }
    var showSettings by remember { mutableStateOf(false) }
    var toolSheet by remember { mutableStateOf<ToolId?>(null) }
    var toolPreselected by remember { mutableStateOf<List<PdfDoc>>(emptyList()) }

    var searchActive by remember { mutableStateOf(false) }
    var queryTfv by remember { mutableStateOf(TextFieldValue("")) }
    var searchBounds by remember { mutableStateOf<Rect?>(null) }

    val homeGrid = rememberLazyGridState()
    val foldersGrid = rememberLazyGridState()
    val recentGrid = rememberLazyGridState()
    val toolsGrid = rememberLazyGridState()
    val detailGrid = rememberLazyGridState()

    // ------------------------------------------------------------------ system launchers
    val allFilesLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { vm.onResume() }
    fun grantAccess() {
        val pkg = Uri.parse("package:${ctx.packageName}")
        try { allFilesLauncher.launch(Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, pkg)) }
        catch (_: Exception) { allFilesLauncher.launch(Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION)) }
    }
    val pickPdf = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            vm.setBusy("Opening…")
            val f = withContext(Dispatchers.IO) { FileOps.importUri(ctx, uri) }
            vm.setBusy(null)
            if (f == null) vm.toast("That file could not be opened", true)
            else { vm.addOrUpdateDoc(f); viewer = ViewerTarget(docOf(f), false) }
        }
    }
    val sysDelete = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { r ->
        vm.onSystemDeleteResult(r.resultCode == Activity.RESULT_OK)
    }
    LaunchedEffect(vm.pendingSystemDelete) {
        vm.pendingSystemDelete?.let { sysDelete.launch(IntentSenderRequest.Builder(it.intentSender).build()) }
    }
    LaunchedEffect(vm.externalOpen) {
        vm.externalOpen?.let { viewer = ViewerTarget(docOf(it), false); vm.externalOpen = null }
    }

    val actions = remember(vm) {
        PageActions(
            openDoc = { d -> viewer = ViewerTarget(d, false) },
            docMenu = { menuDoc = it },
            grantAccess = { grantAccess() },
            pickPdf = { pickPdf.launch(arrayOf("application/pdf")) },
            newFolder = { newFolderFor = emptyList() },
            folderMenu = { folderMenu = it },
            openCollection = { c -> openCollectionId = c.id; openDevicePath = null; tab = Tab.Folders; searchActive = false },
            openDeviceFolder = { p -> openDevicePath = p; openCollectionId = null; tab = Tab.Folders; searchActive = false },
            openSettings = { showSettings = true },
        )
    }

    // ------------------------------------------------------------------ derived
    val navInset = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val selecting = selection.count > 0
    val dockTotal = navInset + 8.dp + DockHeight
    val contentBottom by animateDpAsState(dockTotal + if (selecting) 78.dp else 0.dp, spring(0.85f, Spring.StiffnessMediumLow), label = "bottom")

    val collection = vm.collections.firstOrNull { it.id == openCollectionId }
    val deviceDocs = remember(openDevicePath, vm.sortedDocs) { openDevicePath?.let { p -> vm.sortedDocs.filter { it.folderPath == p } } }
    val collectionDocs = remember(collection, vm.docs, vm.sortMode) { collection?.let { vm.docsIn(it) } ?: emptyList() }
    val inCollection = tab == Tab.Folders && collection != null

    fun visiblePaths(): List<String> = when {
        searchActive && vm.query.isNotBlank() -> vm.searchResults.map { it.path }
        tab == Tab.Home -> vm.sortedDocs.map { it.path }
        tab == Tab.Recent -> vm.recentItems.map { it.first.path }
        tab == Tab.Folders && collection != null -> collectionDocs.map { it.path }
        tab == Tab.Folders && deviceDocs != null -> deviceDocs.map { it.path }
        else -> emptyList()
    }

    BackHandler(enabled = selection.active) { selection.clear() }
    BackHandler(enabled = tab != Tab.Home && !selection.active && !searchActive && viewer == null) {
        if (tab == Tab.Folders && (openCollectionId != null || openDevicePath != null)) { openCollectionId = null; openDevicePath = null }
        else tab = Tab.Home
    }

    val tabScroll = when (tab) {
        Tab.Home -> homeGrid
        Tab.Folders -> if (openCollectionId != null || openDevicePath != null) detailGrid else foldersGrid
        Tab.Recent -> recentGrid
        else -> toolsGrid
    }
    val navScroll = rememberGlasmioNavigationScrollState(scrollState = tabScroll)

    val navItems = remember(tab) {
        listOf(
            GlasmioTabItem(Tab.Home, "Library", if (tab == Tab.Home) SfSymbol.BooksVerticalFilled else SfSymbol.BooksVertical),
            GlasmioTabItem(Tab.Folders, "Folders", if (tab == Tab.Folders) SfSymbol.FolderFilled else SfSymbol.Folder),
            GlasmioTabItem(Tab.Recent, "Recent", SfSymbol.ClockCirclePath),
            GlasmioTabItem(Tab.Tools, "Tools", SfSymbol.WandStars),
        )
    }
    val searchItem = remember { GlasmioTabItem(Tab.Search, "Search", SfSymbol.Search) }

    // ------------------------------------------------------------------ UI
    GlasmioBackdropHost(sampledColor = colors.groupedBackground, modifier = Modifier.fillMaxSize()) { hostBackdrop ->
        val contentBackdrop = rememberLayerBackdrop()
        val searchTransition = rememberGlasmioSearchTransition(searchActive)

        Box(Modifier.fillMaxSize()) {
            GlasmioFloatingSearch(
                active = searchActive,
                query = queryTfv,
                onQueryChange = { queryTfv = it; vm.onQueryChange(it.text) },
                onSearch = { },
                onDismiss = { searchActive = false },
                placeholder = "Search PDFs, folders, titles",
                cancelLabel = "Close",
                modifier = Modifier.fillMaxSize(),
                backdrop = contentBackdrop,
                handleBack = true,
                transition = searchTransition,
                sourceBoundsInWindow = searchBounds,
                results = { padding ->
                    if (vm.query.isNotBlank()) SearchResults(vm, padding, selection, actions)
                },
            ) {
                // Everything the glass dock / search bar can see through.
                Box(
                    Modifier.fillMaxSize()
                        .glassBackdropSource(contentBackdrop).trackBackdropPosition(contentBackdrop)
                        .nestedScroll(navScroll.nestedScrollConnection),
                ) {
                    CompositionLocalProvider(LocalGlassBackdrop provides hostBackdrop, LocalBlurBackdrop provides contentBackdrop) {
                        run {
                            when (tab) {
                                Tab.Home -> LibraryPage(vm, homeGrid, selection, contentBottom, actions)
                                Tab.Recent -> RecentPage(vm, recentGrid, selection, contentBottom, actions)
                                Tab.Tools -> ToolsPage(toolsGrid, contentBottom, onSettings = { showSettings = true }) { toolPreselected = emptyList(); toolSheet = it }
                                Tab.Folders -> when {
                                    collection != null -> FolderDetailPage(
                                        vm, collection.name, collectionDocs, true, detailGrid, selection, contentBottom, actions,
                                        onBack = { openCollectionId = null },
                                        onAddPdfs = { addToFolderId = collection.id },
                                        onFolderOptions = { folderMenu = collection },
                                    )
                                    deviceDocs != null -> FolderDetailPage(
                                        vm, File(openDevicePath!!).name, deviceDocs, false, detailGrid, selection, contentBottom, actions,
                                        onBack = { openDevicePath = null }, onAddPdfs = null, onFolderOptions = null,
                                    )
                                    else -> FoldersPage(vm, foldersGrid, contentBottom, actions)
                                }
                                Tab.Search -> {}
                            }
                        }
                    }
                }
            }

            // ---------------------------------------------------------- floating glass chrome (samples the page content)
            GlasmioBackdropProvider(contentBackdrop) {
                // Selection action toolbar: floats ABOVE the dock.
                AnimatedVisibility(
                    visible = selecting && viewer == null,
                    modifier = Modifier.align(Alignment.BottomCenter),
                    enter = slideInVertically(spring(0.72f, Spring.StiffnessMediumLow)) { it * 2 } + fadeIn(),
                    exit = slideOutVertically(tween(180)) { it * 2 } + fadeOut(tween(160)),
                ) {
                    val bottom = if (searchActive) navInset + 92.dp else dockTotal + 10.dp
                    SelectionToolbar(
                        modifier = Modifier.padding(horizontal = 22.dp).padding(bottom = bottom),
                        onShare = { FileOps.share(ctx, selection.paths.map { File(it) }) },
                        onMove = { moveTargets = selection.paths.toList() },
                        onDelete = { deleteTargets = selection.paths.toList() },
                        onMore = { selectionMore = true },
                    )
                }

                // Dock: Home / Folders / Recent / Tools  +  detached Search.
                if (viewer == null) GlasmioNavigationBarWithTrailingItem(
                    items = navItems,
                    trailingItem = searchItem,
                    selectedKey = tab,
                    onSelected = { key ->
                        when {
                            key == Tab.Search -> searchActive = true
                            key != tab -> { tab = key; selection.clear(); openCollectionId = null; openDevicePath = null }
                            else -> {
                                if (key == Tab.Folders) { openCollectionId = null; openDevicePath = null }
                                scope.launch { tabScroll.animateScrollToItem(0) }
                            }
                        }
                    },
                    onExpand = navScroll::expand,
                    compactProgress = navScroll.compactProgress,
                    onItemBoundsChanged = { key, bounds -> if (key == Tab.Search) searchBounds = bounds },
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp)
                        .navigationBarsPadding()
                        .padding(bottom = 8.dp)
                        .glasmioNavigationScrollHint(navScroll.scrollHintProgress)
                        .graphicsLayer { alpha = 1f - searchTransition.progressState.value },
                )
            }

            // ---------------------------------------------------------- modals
            CompositionLocalProvider(LocalBlurBackdrop provides contentBackdrop) {
                menuDoc?.let { d ->
                    DocActionSheet(
                        d, onDismiss = { menuDoc = null },
                        onOpen = { viewer = ViewerTarget(d, false) },
                        onEdit = { viewer = ViewerTarget(d, true) },
                        onRename = { renameDoc = d },
                        onShare = { FileOps.share(ctx, listOf(d.file)) },
                        onMove = { moveTargets = listOf(d.path) },
                        onDelete = { deleteTargets = listOf(d.path) },
                        onDetails = { detailsDoc = d },
                    )
                }
                detailsDoc?.let { d ->
                    DetailsSheet(vm, d, onDismiss = { detailsDoc = null }, onOpen = { viewer = ViewerTarget(d, false) }, onShare = { FileOps.share(ctx, listOf(d.file)) })
                }
                renameDoc?.let { d ->
                    PromptDialog(
                        title = "Rename PDF", initial = d.title, placeholder = "Name", confirmLabel = "Rename",
                        onDismiss = { renameDoc = null }, onConfirm = { vm.rename(d, it); renameDoc = null },
                    )
                }
                deleteTargets?.let { list ->
                    ConfirmDeleteDialog(
                        list.size, onDismiss = { deleteTargets = null },
                        onConfirm = { vm.deleteDocs(list); selection.clear(); deleteTargets = null },
                    )
                }
                moveTargets?.let { paths ->
                    MoveToFolderSheet(
                        vm, paths, onDismiss = { moveTargets = null },
                        onNewFolder = { newFolderFor = paths }, onMoved = { selection.clear() },
                    )
                }
                newFolderFor?.let { initial ->
                    PromptDialog(
                        title = "New folder", message = if (initial.isEmpty()) null else "${initial.size} PDF${if (initial.size == 1) "" else "s"} will be added.",
                        placeholder = "Folder name", confirmLabel = "Create",
                        onDismiss = { newFolderFor = null },
                        onConfirm = { name ->
                            val c = vm.createCollection(name, initial)
                            if (c != null) { if (initial.isNotEmpty()) { vm.toast("Added to “${c.name}”"); selection.clear() } else vm.toast("Folder “${c.name}” created") }
                            newFolderFor = null
                        },
                    )
                }
                folderMenu?.let { c ->
                    ActionSheet(
                        c.name, "${c.paths.size} PDFs",
                        listOf(
                            SheetAction("Rename", "pencil.line") { renameFolder = c },
                            SheetAction("Delete folder", "trash", destructive = true) { deleteFolder = c },
                        ),
                        onDismiss = { folderMenu = null },
                    )
                }
                renameFolder?.let { c ->
                    PromptDialog(
                        title = "Rename folder", initial = c.name, placeholder = "Folder name", confirmLabel = "Rename",
                        onDismiss = { renameFolder = null }, onConfirm = { vm.renameCollection(c.id, it); renameFolder = null },
                    )
                }
                deleteFolder?.let { c ->
                    GlasmioAlertDialog(
                        onDismissRequest = { deleteFolder = null },
                        title = "Delete “${c.name}”?", message = "Only the folder is removed. The PDFs inside stay on your device.",
                        buttons = listOf(
                            GlasmioAlertButtonSpec("Cancel", { deleteFolder = null }, GlasmioAlertButtonRole.Cancel),
                            GlasmioAlertButtonSpec("Delete", { vm.deleteCollection(c.id); if (openCollectionId == c.id) openCollectionId = null; deleteFolder = null }, GlasmioAlertButtonRole.Destructive),
                        ),
                    )
                }
                addToFolderId?.let { id ->
                    val c = vm.collections.firstOrNull { it.id == id }
                    if (c != null) PdfPickerSheet(
                        vm, title = "Add to “${c.name}”", multi = true, doneLabel = "Add", exclude = c.paths.toSet(),
                        onDismiss = { addToFolderId = null },
                        onDone = { vm.addToCollection(id, it.map { d -> d.path }); addToFolderId = null },
                    )
                }
                vm.updateInfo?.let { info ->
                    if (vm.updatePromptOpen) GlasmioAlertDialog(
                        onDismissRequest = { vm.dismissUpdatePrompt() },
                        title = "Update available",
                        message = buildString {
                            append("HARSH PDF ").append(info.tag.removePrefix("v"))
                            if (info.apkSize > 0) append(" · ").append(com.harsh.pdf.data.formatSize(info.apkSize))
                            if (info.notes.isNotBlank()) append("\n\n").append(info.notes.take(420))
                        },
                        buttons = listOf(
                            GlasmioAlertButtonSpec("Later", { vm.dismissUpdatePrompt() }, GlasmioAlertButtonRole.Cancel),
                            GlasmioAlertButtonSpec("Update now", { vm.startUpdate() }, GlasmioAlertButtonRole.Default),
                        ),
                    )
                }
                if (selectionMore) ActionSheet(
                    "${selection.count} selected", null,
                    buildList {
                        add(SheetAction("Select all", "checkmark.circle") { selection.selectAll(visiblePaths()) })
                        if (selection.count >= 2) add(SheetAction("Merge into one PDF", "arrow.triangle.merge") {
                            val byPath = vm.docs.associateBy { it.path }
                            toolPreselected = selection.paths.mapNotNull { byPath[it] }
                            toolSheet = ToolId.Merge
                            selection.clear()
                        })
                        if (inCollection && collection != null) add(SheetAction("Remove from this folder", "folder.badge.plus") {
                            vm.removeFromCollection(collection.id, selection.paths.toList()); selection.clear()
                        })
                        add(SheetAction("Cancel selection", "xmark") { selection.clear() })
                    },
                    onDismiss = { selectionMore = false },
                )
                toolSheet?.let { t ->
                    ToolFlow(
                        vm, t, preselected = toolPreselected,
                        onDone = { toolSheet = null; toolPreselected = emptyList() },
                        onOpenDoc = { f -> viewer = ViewerTarget(docOf(f), false) },
                    )
                }
            }

            // ---------------------------------------------------------- settings
            AnimatedVisibility(
                visible = showSettings,
                enter = slideInHorizontally(spring(0.9f, Spring.StiffnessMediumLow)) { it } + fadeIn(tween(140)),
                exit = slideOutHorizontally(tween(200)) { it } + fadeOut(tween(180)),
            ) {
                Box(Modifier.fillMaxSize()) {
                    SettingsScreen(vm, onGrantAccess = { grantAccess() }, onClose = { showSettings = false })
                }
            }

            // ---------------------------------------------------------- PDF viewer (full screen, slides over the library)
            AnimatedVisibility(
                visible = viewer != null,
                enter = slideInHorizontally(spring(0.88f, Spring.StiffnessMediumLow)) { it } + fadeIn(tween(160)),
                exit = slideOutHorizontally(tween(220)) { it } + fadeOut(tween(200)),
            ) {
                shownViewer?.let { t ->
                    key(t.doc.path, t.edit) {
                        ViewerScreen(
                            vm, t.doc, t.edit,
                            onClose = { viewer = null },
                            onOpenOther = { f -> viewer = ViewerTarget(docOf(f), false) },
                        )
                    }
                }
            }

            // ---------------------------------------------------------- feedback (always on top)
            GlassBanner(vm.banner) { vm.dismissBanner(it) }
            BusyOverlay(vm.busyText)
        }
    }
}

@Composable
private fun SelectionToolbar(
    modifier: Modifier,
    onShare: () -> Unit, onMove: () -> Unit, onDelete: () -> Unit, onMore: () -> Unit,
) {
    GlassSurface(shape = Capsule(), modifier = modifier.height(64.dp)) {
        Row(
            Modifier.fillMaxSize().padding(horizontal = 10.dp),
            horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically,
        ) {
            ToolbarAction("Share", "square.and.arrow.up", false, onShare)
            ToolbarAction("Move", "folder", false, onMove)
            ToolbarAction("Delete", "trash", true, onDelete)
            ToolbarAction("More", "ellipsis", false, onMore)
        }
    }
}

@Composable
private fun RowScope.ToolbarAction(label: String, symbol: String, destructive: Boolean, onClick: () -> Unit) {
    val colors = GlasmioTheme.colors
    val tint = if (destructive) colors.destructive else colors.content
    Column(
        Modifier.weight(1f).clip(ContinuousRoundedRectangle(18.dp))
            .clickable(remember { MutableInteractionSource() }, null, onClick = onClick).padding(vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        SfIcon(symbol, label, tint = tint, size = 22.dp)
        Text(label, color = tint, fontSize = 11.sp, fontWeight = FontWeight.Medium)
    }
}
