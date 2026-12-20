package com.harsh.pdf.viewer

import android.app.Activity
import android.content.Context
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.net.Uri
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.LifecycleOwner
import com.harsh.pdf.LibraryVm
import com.harsh.pdf.data.FileOps
import com.harsh.pdf.data.MarkKind
import com.harsh.pdf.data.NoteAnn
import com.harsh.pdf.data.OpenResult
import com.harsh.pdf.data.PdfDoc
import com.harsh.pdf.data.PdfOps
import com.harsh.pdf.data.PdfSession
import com.harsh.pdf.data.ShapeKind
import com.harsh.pdf.data.TextAnn
import com.harsh.pdf.tools.JpgExportSheet
import com.harsh.pdf.ui.PromptDialog
import com.harsh.pdf.ui.StateView
import com.kyant.capsule.ContinuousRoundedRectangle
import com.kyant.shapes.Capsule
import io.github.neoruaa.glasmio.core.GlasmioTheme
import io.github.neoruaa.glasmio.core.IosTypography
import io.github.neoruaa.glasmio.glass.GlassSurface
import io.github.neoruaa.glasmio.glass.GlasmioBackdropProvider
import io.github.neoruaa.glasmio.glass.glassBackdropSource
import io.github.neoruaa.glasmio.glass.render.backdrops.rememberLayerBackdrop
import io.github.neoruaa.glasmio.glass.trackBackdropPosition
import io.github.neoruaa.glasmio.icons.SfIcon
import io.github.neoruaa.glasmio.scaffold.GlasmioProgressIndicator
import io.github.neoruaa.glasmio.ui.GlasmioAlertButtonRole
import io.github.neoruaa.glasmio.ui.GlasmioAlertButtonSpec
import io.github.neoruaa.glasmio.ui.GlasmioAlertDialog
import io.github.neoruaa.glasmio.ui.GlasmioButton
import io.github.neoruaa.glasmio.ui.GlasmioButtonSize
import io.github.neoruaa.glasmio.ui.GlasmioIconButton
import io.github.neoruaa.glasmio.ui.GlasmioMenu
import io.github.neoruaa.glasmio.ui.GlasmioMenuItem
import io.github.neoruaa.glasmio.ui.GlasmioSegmentedControl
import io.github.neoruaa.glasmio.ui.GlasmioSlider
import io.github.neoruaa.glasmio.ui.GlasmioTopBar
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.ceil
import kotlin.math.roundToInt

sealed interface LoadState {
    data object Loading : LoadState
    data class NeedsPassword(val wrong: Boolean) : LoadState
    data class Failed(val message: String) : LoadState
    data object Ready : LoadState
}

private const val MAX_ZOOM = 5f

fun viewerBackground(pref: Int, dark: Boolean): Color = when (pref) {
    1 -> Color(0xFFE4E5EA)
    2 -> Color(0xFF1C1C1E)
    3 -> Color.Black
    4 -> Color(0xFFE9DFC8)
    else -> if (dark) Color(0xFF0B0B0D) else Color(0xFFE4E5EA)
}

@Composable
fun ViewerScreen(
    vm: LibraryVm,
    doc: PdfDoc,
    startEditing: Boolean,
    onClose: () -> Unit,
    onOpenOther: (File) -> Unit,
) {
    val ctx = LocalContext.current
    val colors = GlasmioTheme.colors
    var session by remember { mutableStateOf<PdfSession?>(null) }
    var load by remember { mutableStateOf<LoadState>(LoadState.Loading) }
    var password by remember { mutableStateOf<String?>(null) }
    val resume = remember { if (vm.prefs.restorePosition) vm.lastPosition(doc.path) else null }

    LaunchedEffect(password) {
        load = LoadState.Loading
        if (!doc.file.exists()) {
            load = LoadState.Failed("This file no longer exists. It was deleted or moved outside HARSH PDF.")
            vm.refresh()
            return@LaunchedEffect
        }
        when (val r = PdfSession.open(ctx, doc.file, password)) {
            is OpenResult.Ok -> {
                session?.close()
                session = r.session
                load = LoadState.Ready
                vm.recordOpen(doc.path, resume?.page ?: 0, resume?.scale ?: 1f)
            }
            OpenResult.NeedsPassword -> load = LoadState.NeedsPassword(false)
            is OpenResult.WrongPassword -> load = LoadState.NeedsPassword(true)
            is OpenResult.Failed -> load = LoadState.Failed(r.message)
        }
    }
    DisposableEffect(Unit) { onDispose { session?.close() } }

    // Keep the screen awake while reading (setting).
    DisposableEffect(vm.prefs.keepScreenOn) {
        val window = (ctx as? Activity)?.window
        if (vm.prefs.keepScreenOn) window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        onDispose { window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) }
    }

    val bg = viewerBackground(vm.prefs.viewerBg, colors.isDark)
    Box(Modifier.fillMaxSize().background(bg)) {
        val s = session
        when (val l = load) {
            LoadState.Ready -> if (s != null) ViewerContent(
                vm, doc, s, resume?.page ?: 0, resume?.scale ?: 1f, startEditing, onClose, onOpenOther,
            )
            LoadState.Loading -> Column(Modifier.align(Alignment.Center), horizontalAlignment = Alignment.CenterHorizontally) {
                GlasmioProgressIndicator()
                Spacer(Modifier.height(12.dp))
                Text("Opening…", color = colors.secondaryContent, style = IosTypography.subheadline)
            }
            is LoadState.NeedsPassword -> {
                Box(Modifier.align(Alignment.TopStart).statusBarsPadding().padding(12.dp)) {
                    GlasmioIconButton(onClose) { SfIcon("chevron.left", "Back") }
                }
                StateView("lock.fill", "Password protected", "Enter the password to open ${doc.title}.", Modifier.align(Alignment.Center))
                PromptDialog(
                    title = "Password required", message = if (l.wrong) "That password is not correct. Try again." else "This PDF is protected.",
                    placeholder = "Password", confirmLabel = "Open", password = true,
                    onDismiss = onClose, onConfirm = { password = it },
                )
            }
            is LoadState.Failed -> {
                Box(Modifier.align(Alignment.TopStart).statusBarsPadding().padding(12.dp)) {
                    GlasmioIconButton(onClose) { SfIcon("chevron.left", "Back") }
                }
                StateView(
                    "exclamationmark.triangle", "Can’t open this PDF", l.message, Modifier.align(Alignment.Center),
                    primaryLabel = "Back to library", onPrimary = onClose,
                )
            }
        }
    }
}

private fun loadImage(ctx: Context, uri: Uri): Bitmap? = try {
    ImageDecoder.decodeBitmap(ImageDecoder.createSource(ctx.contentResolver, uri)) { decoder, info, _ ->
        decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
        val longest = maxOf(info.size.width, info.size.height)
        if (longest > 1600) {
            val k = 1600f / longest
            decoder.setTargetSize((info.size.width * k).toInt().coerceAtLeast(1), (info.size.height * k).toInt().coerceAtLeast(1))
        }
    }
} catch (_: Throwable) { null }

/**
 * Two fingers: pinch-zoom + pan (consumed). One finger while zoomed: only the horizontal movement is read here
 * (not consumed) so the list underneath still scrolls vertically with its normal fling.
 */
private fun Modifier.zoomPanGestures(
    zoomNow: () -> Float,
    singlePanEnabled: () -> Boolean,
    onPinch: (centroid: Offset, pan: Offset, zoomChange: Float) -> Unit,
    onPanX: (Float) -> Unit,
): Modifier = pointerInput(Unit) {
    awaitEachGesture {
        awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
        var pinched = false
        do {
            val event = awaitPointerEvent(PointerEventPass.Initial)
            val down = event.changes.count { it.pressed }
            if (down >= 2) {
                pinched = true
                val z = event.calculateZoom()
                val pan = event.calculatePan()
                val c = event.calculateCentroid(useCurrent = true)
                if (z != 1f || pan != Offset.Zero) onPinch(c, pan, z)
                event.changes.forEach { if (it.positionChanged()) it.consume() }
            } else if (down == 1 && !pinched && zoomNow() > 1.01f && singlePanEnabled()) {
                val ch = event.changes.first { it.pressed }
                val dx = ch.position.x - ch.previousPosition.x
                if (dx != 0f) onPanX(dx)
            }
        } while (event.changes.any { it.pressed })
    }
}

@Composable
private fun ViewerContent(
    vm: LibraryVm,
    doc: PdfDoc,
    session: PdfSession,
    resumePage: Int,
    resumeZoom: Float,
    startEditing: Boolean,
    onClose: () -> Unit,
    onOpenOther: (File) -> Unit,
) {
    val ctx = LocalContext.current
    val density = LocalDensity.current
    val prefs = vm.prefs
    val scope = rememberCoroutineScope()
    val pageCount = session.pageCount

    val listState = rememberLazyListState(initialFirstVisibleItemIndex = resumePage.coerceIn(0, pageCount - 1))
    var zoom by remember { mutableFloatStateOf(resumeZoom.coerceIn(1f, MAX_ZOOM)) }
    var tx by remember { mutableFloatStateOf(0f) }
    var renderZoom by remember { mutableFloatStateOf(ceil(zoom * 2f) / 2f) }
    var chrome by remember { mutableStateOf(true) }
    var sizesVersion by remember { mutableIntStateOf(0) }
    val editor = remember { EditorState(prefs.penColor, prefs.penWidthPct / 1000f) }
    var editing by remember { mutableStateOf(startEditing) }

    var showThumbs by remember { mutableStateOf(false) }
    var showSearch by remember { mutableStateOf(false) }
    var showBookmarks by remember { mutableStateOf(false) }
    var showGoTo by remember { mutableStateOf(false) }
    var showPages by remember { mutableStateOf(false) }
    var showSignature by remember { mutableStateOf(false) }
    var showJpg by remember { mutableStateOf(false) }
    var pillVisible by remember { mutableStateOf(false) }
    var confirmDiscard by remember { mutableStateOf(false) }

    var vwPx by remember { mutableFloatStateOf(1080f) }
    var vhPx by remember { mutableFloatStateOf(1920f) }
    var centered by remember { mutableStateOf(false) }

    LaunchedEffect(session) { session.preloadSizes { sizesVersion++ } }
    LaunchedEffect(Unit) {
        snapshotFlow { listState.isScrollInProgress }.collectLatest { scrolling ->
            if (scrolling) pillVisible = true else { delay(1400); pillVisible = false }
        }
    }

    val currentPage by remember {
        derivedStateOf {
            val info = listState.layoutInfo
            val vis = info.visibleItemsInfo
            if (vis.isEmpty()) listState.firstVisibleItemIndex else {
                // the page under the middle of what the user actually sees (the view is magnified by [zoom])
                val center = info.viewportStartOffset + ((info.viewportEndOffset - info.viewportStartOffset) / 2)
                (vis.firstOrNull { it.offset <= center && it.offset + it.size >= center } ?: vis.first()).index
            }
        }
    }

    // ---- reading position
    DisposableEffect(session) {
        val owner = ctx as? LifecycleOwner
        val obs = LifecycleEventObserver { _, e -> if (e == Lifecycle.Event.ON_PAUSE) vm.savePosition(doc.path, currentPage, zoom) }
        owner?.lifecycle?.addObserver(obs)
        onDispose { vm.savePosition(doc.path, currentPage, zoom); owner?.lifecycle?.removeObserver(obs) }
    }

    val firstAspect = remember(sizesVersion) { session.cachedPageSize(0)?.let { it[1].toFloat() / it[0] } ?: 1.414f }

    // ---- zoom / pan: a GPU transform of the whole page column (no re-layout per frame), pages re-render when it settles
    fun clampTx(t: Float, z: Float): Float {
        val extra = vwPx * (z - 1f)
        return if (extra <= 0f) 0f else t.coerceIn(-extra, 0f)
    }
    fun zoomAbout(cx: Float, cy: Float, target: Float, panX: Float = 0f, panY: Float = 0f) {
        val old = zoom
        val nz = target.coerceIn(1f, MAX_ZOOM)
        val ntx = clampTx(cx - (cx - tx) * (nz / old) + panX, nz)
        // keep the same spot of the page under the fingers: scroll the list by the difference
        listState.dispatchRawDelta(cy * (1f / old - 1f / nz) - panY / nz)
        tx = ntx
        zoom = nz
    }
    fun animateZoom(target: Float, cx: Float, cy: Float) {
        scope.launch {
            val a = Animatable(zoom)
            a.animateTo(target.coerceIn(1f, MAX_ZOOM), spring(stiffness = Spring.StiffnessMediumLow)) { zoomAbout(cx, cy, value) }
        }
    }
    LaunchedEffect(Unit) {
        // re-render pages at the new sharpness only after the gesture has settled (no recomposition per frame)
        snapshotFlow { zoom }.collectLatest { z -> delay(170); renderZoom = ceil(z * 2f) / 2f }
    }
    LaunchedEffect(vwPx) {
        if (!centered && vwPx > 1f) { centered = true; tx = clampTx(-(vwPx * (zoom - 1f)) / 2f, zoom) }
    }

    fun goTo(page: Int) { scope.launch { listState.scrollToItem(page.coerceIn(0, pageCount - 1)) } }

    // ---- editing helpers
    val pickImage = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) {
            val bmp = loadImage(ctx, uri)
            if (bmp != null) { editor.pendingImageId = editor.images.put(bmp); editor.tool = Tool.Image }
            else vm.toast("That image could not be loaded", true)
        }
    }
    fun selectTool(t: Tool) {
        editor.tool = t
        when (t) {
            Tool.Signature -> showSignature = true
            Tool.Image -> pickImage.launch("image/*")
            else -> {}
        }
    }
    fun save() {
        scope.launch {
            vm.setBusy("Saving PDF…")
            val res = withContext(Dispatchers.IO) {
                runCatching {
                    val out = FileOps.outputFor(ctx, session.source, "edited")
                    PdfOps.flatten(session.renderFile, editor.anns, editor.images.snapshot(), out)
                    out
                }
            }
            vm.setBusy(null)
            res.onSuccess { out ->
                editor.markSaved(); vm.addOrUpdateDoc(out)
                vm.toast("Saved “${out.name}”. The original is untouched.", actionLabel = "Open", action = { onOpenOther(out) })
            }.onFailure { vm.toast(PdfOps.friendly(it), true) }
        }
    }
    fun leaveEditing() { if (editor.dirty) confirmDiscard = true else { editing = false; editor.tool = Tool.Hand } }

    BackHandler { if (editing) leaveEditing() else onClose() }

    val pageBackdrop = rememberLayerBackdrop()
    val topInset = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val bottomInset = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val bookmarked = currentPage in vm.bookmarksOf(doc.path)
    val tapEnabled = !(editing && editor.tool != Tool.Hand)
    val night = prefs.nightMode
    val renderW = (((vwPx * renderZoom) / 16f).roundToInt() * 16).coerceIn(480, 2560)

    Box(Modifier.fillMaxSize()) {
        // ------------------------------------------------ pages (this layer is what the glass bars sample)
        Box(Modifier.fillMaxSize().glassBackdropSource(pageBackdrop).trackBackdropPosition(pageBackdrop)) {
            Box(
                Modifier.fillMaxSize().clipToBounds()
                    .onSizeChanged { vwPx = it.width.toFloat(); vhPx = it.height.toFloat() }
                    .zoomPanGestures(
                        zoomNow = { zoom },
                        singlePanEnabled = { !(editing && editor.tool != Tool.Hand) },
                        onPinch = { c, pan, z -> zoomAbout(c.x, c.y, zoom * z, pan.x, pan.y) },
                        onPanX = { dx -> tx = clampTx(tx + dx, zoom) },
                    )
                    .then(
                        if (tapEnabled) Modifier.pointerInput(Unit) {
                            detectTapGestures(
                                onTap = { chrome = !chrome },
                                onDoubleTap = { o -> if (zoom < 1.4f) animateZoom(prefs.doubleTapScale, o.x, o.y) else animateZoom(1f, o.x, o.y) },
                            )
                        } else Modifier
                    ),
            ) {
                Box(
                    Modifier.fillMaxSize()
                        .graphicsLayer {
                            transformOrigin = TransformOrigin(0f, 0f)
                            scaleX = zoom; scaleY = zoom; translationX = tx
                        }
                        .layout { measurable, c ->
                            // the list only needs to be as tall as the part that is actually visible
                            val h = (c.maxHeight / zoom).roundToInt().coerceAtLeast(1)
                            val p = measurable.measure(Constraints.fixed(c.maxWidth, h))
                            layout(c.maxWidth, c.maxHeight) { p.place(0, 0) }
                        },
                ) {
                    LazyColumn(
                        state = listState,
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(top = topInset + 76.dp, bottom = bottomInset + if (editing) 190.dp else 28.dp),
                        verticalArrangement = Arrangement.spacedBy(prefs.pageGapDp.dp),
                    ) {
                        items(count = pageCount, key = { it }) { i ->
                            PageItem(session, i, renderW, sizesVersion, firstAspect, editor, editing, night)
                        }
                    }
                }
            }
        }

        // ------------------------------------------------ glass chrome
        GlasmioBackdropProvider(pageBackdrop) {
            val showChrome = chrome || editing
            AnimatedVisibility(
                visible = showChrome, modifier = Modifier.align(Alignment.TopCenter),
                enter = fadeIn() + slideInVertically(spring(0.8f, Spring.StiffnessMediumLow)) { -it },
                exit = fadeOut() + slideOutVertically { -it },
            ) {
                if (editing) EditTopBar(editor, onClose = ::leaveEditing, onSave = ::save)
                else ReadTopBar(
                    session, doc, bookmarkLabel = if (bookmarked) "Remove bookmark (page ${currentPage + 1})" else "Bookmark this page",
                    night = night,
                    onBack = onClose, onEdit = { editing = true },
                    onSearch = { showSearch = true },
                    onBookmark = { vm.toggleBookmark(doc.path, currentPage) },
                    onBookmarks = { showBookmarks = true },
                    onGoTo = { showGoTo = true }, onThumbs = { showThumbs = true },
                    onZoomIn = { animateZoom(zoom * 1.4f, vwPx / 2f, vhPx / 2f) },
                    onZoomOut = { animateZoom(zoom / 1.4f, vwPx / 2f, vhPx / 2f) },
                    onFitWidth = { animateZoom(1f, vwPx / 2f, vhPx / 2f) },
                    onPages = { showPages = true }, onJpg = { showJpg = true },
                    onNight = { prefs.nightMode = !prefs.nightMode },
                )
            }
            // Editing keeps its tool bar (it is needed to annotate). Reading has no dock at all.
            AnimatedVisibility(
                visible = editing, modifier = Modifier.align(Alignment.BottomCenter),
                enter = fadeIn() + slideInVertically(spring(0.8f, Spring.StiffnessMediumLow)) { it },
                exit = fadeOut() + slideOutVertically { it },
            ) { EditBottomBar(editor, onSelect = ::selectTool, onPages = { showPages = true }) }

            // Small page-number pill: appears while scrolling or when the bars are shown, then fades away.
            AnimatedVisibility(
                visible = !editing && (pillVisible || chrome),
                modifier = Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 18.dp),
                enter = fadeIn() + scaleIn(initialScale = 0.9f), exit = fadeOut() + scaleOut(targetScale = 0.9f),
            ) {
                GlassSurface(shape = Capsule()) {
                    Text(
                        "${currentPage + 1} / $pageCount", color = GlasmioTheme.colors.content,
                        style = IosTypography.subheadline, fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.clip(Capsule()).clickable { showGoTo = true }.padding(horizontal = 18.dp, vertical = 9.dp),
                    )
                }
            }

            // ------------------------------------------------ sheets & dialogs
            if (showThumbs) ThumbnailSheet(session, currentPage, onPick = ::goTo, onDismiss = { showThumbs = false })
            if (showSearch) PdfSearchSheet(session, onPick = ::goTo, onDismiss = { showSearch = false })
            if (showBookmarks) BookmarksSheet(vm, doc.path, onPick = ::goTo, onDismiss = { showBookmarks = false })
            if (showPages) PagesEditorSheet(vm, session, onDismiss = { showPages = false }, onSaved = onOpenOther)
            if (showJpg) JpgExportSheet(
                pageCount, currentPage, prefs.jpgWidthPx, onDismiss = { showJpg = false },
                onRun = { list -> vm.exportJpgs(session.source, session.renderFile, list) },
            )
            if (showSignature) SignaturePadSheet(
                onDone = { bmp -> editor.pendingImageId = editor.images.put(bmp); editor.tool = Tool.Signature },
                onDismiss = { showSignature = false },
            )
            if (showGoTo) PromptDialog(
                title = "Go to page", message = "1 – $pageCount", placeholder = "Page number", confirmLabel = "Go", numeric = true,
                onDismiss = { showGoTo = false },
                onConfirm = { t -> t.trim().toIntOrNull()?.let { goTo(it - 1) }; showGoTo = false },
            )
            editor.textRequest?.let { req ->
                PromptDialog(
                    title = if (req.isNote) "Add note" else "Add text", placeholder = "Type here", confirmLabel = "Add",
                    onDismiss = { editor.textRequest = null },
                    onConfirm = { t ->
                        editor.add(if (req.isNote) NoteAnn(req.page, t, req.x, req.y) else TextAnn(req.page, t, req.x, req.y, editor.textSize, editor.color))
                        editor.textRequest = null
                    },
                )
            }
            if (confirmDiscard) GlasmioAlertDialog(
                onDismissRequest = { confirmDiscard = false },
                title = "Discard your edits?", message = "You have annotations that are not saved to a new PDF yet.",
                buttons = listOf(
                    GlasmioAlertButtonSpec("Keep editing", { confirmDiscard = false }, GlasmioAlertButtonRole.Cancel),
                    GlasmioAlertButtonSpec("Discard", { confirmDiscard = false; editing = false; editor.tool = Tool.Hand; editor.commit(emptyList()); editor.markSaved() }, GlasmioAlertButtonRole.Destructive),
                ),
            )
        }
    }
}

private val InvertMatrix = ColorMatrix(
    floatArrayOf(
        -1f, 0f, 0f, 0f, 255f,
        0f, -1f, 0f, 0f, 255f,
        0f, 0f, -1f, 0f, 255f,
        0f, 0f, 0f, 1f, 0f,
    )
)

@Composable
private fun PageItem(
    session: PdfSession, index: Int, renderW: Int, sizesVersion: Int, firstAspect: Float,
    editor: EditorState, editing: Boolean, night: Boolean,
) {
    val aspect = session.cachedPageSize(index)?.let { it[1].toFloat() / it[0] } ?: firstAspect
    var bmp by remember(session, index) { mutableStateOf(session.peekPage(index, renderW)) }
    LaunchedEffect(session, index, renderW) {
        if (session.peekPage(index, renderW) == null) delay(60) // let a gesture settle before spending time on a render
        session.renderPage(index, renderW)?.let { bmp = it }
    }
    Box(Modifier.fillMaxWidth().aspectRatio(1f / aspect).background(if (night) Color.Black else Color.White)) {
        bmp?.let {
            Image(
                it.asImageBitmap(), "Page ${index + 1}", Modifier.fillMaxSize(), contentScale = ContentScale.FillBounds,
                colorFilter = if (night) ColorFilter.colorMatrix(InvertMatrix) else null,
            )
        }
        EditorOverlay(editor, index, interactive = editing, modifier = Modifier.fillMaxSize())
    }
}

// ---------------------------------------------------------------------------------------------- bars

@Composable
private fun ReadTopBar(
    session: PdfSession, doc: PdfDoc, bookmarkLabel: String, night: Boolean,
    onBack: () -> Unit, onEdit: () -> Unit, onSearch: () -> Unit, onBookmark: () -> Unit, onBookmarks: () -> Unit,
    onGoTo: () -> Unit, onThumbs: () -> Unit, onZoomIn: () -> Unit, onZoomOut: () -> Unit, onFitWidth: () -> Unit,
    onPages: () -> Unit, onJpg: () -> Unit, onNight: () -> Unit,
) {
    val ctx = LocalContext.current
    var menu by remember { mutableStateOf(false) }
    GlasmioTopBar(
        title = doc.title,
        modifier = Modifier.fillMaxWidth().statusBarsPadding(),
        collapseProgress = 1f,
        navigation = { GlasmioIconButton(onBack) { SfIcon("chevron.left", "Back") } },
        actions = {
            GlasmioMenu(
                expanded = menu, onExpandedChange = { menu = it }, itemCount = 14,
                anchor = { toggle -> GlasmioIconButton(toggle) { SfIcon("ellipsis", "All features") } },
            ) { backdrop, close ->
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    GlasmioMenuItem("Edit PDF", { close(); onEdit() }, systemName = "pencil", backdrop = backdrop)
                    GlasmioMenuItem("Search in PDF", { close(); onSearch() }, systemName = "magnifyingglass", backdrop = backdrop)
                    GlasmioMenuItem(bookmarkLabel, { close(); onBookmark() }, systemName = "bookmark", backdrop = backdrop)
                    GlasmioMenuItem("Bookmarks", { close(); onBookmarks() }, systemName = "bookmark.fill", backdrop = backdrop)
                    GlasmioMenuItem("Go to page…", { close(); onGoTo() }, systemName = "number", backdrop = backdrop)
                    GlasmioMenuItem("Page thumbnails", { close(); onThumbs() }, systemName = "square.grid.2x2", backdrop = backdrop)
                    GlasmioMenuItem("Zoom in", { close(); onZoomIn() }, systemName = "plus.magnifyingglass", backdrop = backdrop)
                    GlasmioMenuItem("Zoom out", { close(); onZoomOut() }, systemName = "minus.magnifyingglass", backdrop = backdrop)
                    GlasmioMenuItem("Reset zoom", { close(); onFitWidth() }, systemName = "arrow.up.left.and.arrow.down.right", backdrop = backdrop)
                    GlasmioMenuItem("Organise pages", { close(); onPages() }, systemName = "rectangle.stack", backdrop = backdrop)
                    GlasmioMenuItem("Save pages as JPG…", { close(); onJpg() }, systemName = "photo.on.rectangle.angled", backdrop = backdrop)
                    GlasmioMenuItem(if (night) "Night mode: on" else "Night mode: off", { close(); onNight() }, systemName = "moon", backdrop = backdrop)
                    GlasmioMenuItem("Share", { close(); FileOps.share(ctx, listOf(session.source)) }, systemName = "square.and.arrow.up", backdrop = backdrop)
                    GlasmioMenuItem("Print", { close(); FileOps.print(ctx, session.source) }, systemName = "printer", backdrop = backdrop)
                }
            }
        },
    )
}

@Composable
private fun EditTopBar(editor: EditorState, onClose: () -> Unit, onSave: () -> Unit) {
    val colors = GlasmioTheme.colors
    GlasmioTopBar(
        title = "Edit PDF",
        modifier = Modifier.fillMaxWidth().statusBarsPadding(),
        collapseProgress = 1f,
        navigation = { GlasmioIconButton(onClose) { SfIcon("xmark", "Close editor") } },
        actions = {
            GlasmioIconButton({ editor.undo() }, enabled = editor.canUndo) { SfIcon("arrow.uturn.backward", "Undo") }
            GlasmioIconButton({ editor.redo() }, enabled = editor.canRedo) { SfIcon("arrow.uturn.forward", "Redo") }
            GlasmioButton(onSave, enabled = editor.anns.isNotEmpty() && editor.dirty, size = GlasmioButtonSize.Medium) {
                Text("Save", color = colors.content, fontWeight = FontWeight.SemiBold)
            }
        },
    )
}

@Composable
private fun EditBottomBar(editor: EditorState, onSelect: (Tool) -> Unit, onPages: () -> Unit) {
    val colors = GlasmioTheme.colors
    Column(Modifier.navigationBarsPadding().padding(bottom = 8.dp)) {
        EditOptions(editor)
        GlassSurface(shape = Capsule(), modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp).height(68.dp)) {
            Row(Modifier.fillMaxSize().horizontalScroll(rememberScrollState()).padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Tool.entries.forEach { t ->
                    val sel = editor.tool == t
                    Column(
                        Modifier.width(60.dp).clip(ContinuousRoundedRectangle(16.dp))
                            .background(if (sel) colors.accent.copy(alpha = 0.22f) else Color.Transparent)
                            .clickable { onSelect(t) }.padding(vertical = 7.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        SfIcon(
                            when (t) {
                                Tool.Mark -> when (editor.markKind) { MarkKind.Highlight -> "highlighter"; MarkKind.Underline -> "underline"; MarkKind.Strike -> "strikethrough" }
                                Tool.Shape -> when (editor.shapeKind) { ShapeKind.Rect -> "rectangle"; ShapeKind.Ellipse -> "oval"; ShapeKind.Line -> "line.diagonal"; ShapeKind.Arrow -> "line.diagonal.arrow" }
                                else -> t.symbol
                            },
                            t.label, size = 22.dp, tint = if (sel) colors.accent else colors.content,
                        )
                        Text(t.label, fontSize = 10.sp, color = if (sel) colors.accent else colors.secondaryContent, maxLines = 1)
                    }
                }
                Box(Modifier.padding(horizontal = 6.dp).width(1.dp).height(34.dp).background(colors.separator))
                Column(
                    Modifier.width(60.dp).clip(ContinuousRoundedRectangle(16.dp)).clickable(onClick = onPages).padding(vertical = 7.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    SfIcon("rectangle.stack", "Organise pages", size = 22.dp)
                    Text("Pages", fontSize = 10.sp, color = colors.secondaryContent, maxLines = 1)
                }
            }
        }
    }
}

@Composable
private fun EditOptions(editor: EditorState) {
    val colors = GlasmioTheme.colors
    val tool = editor.tool
    GlassSurface(
        shape = ContinuousRoundedRectangle(24.dp),
        modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp).padding(bottom = 8.dp),
    ) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            when (tool) {
                Tool.Hand -> Hint("Scroll and pinch to zoom. Pick a tool below to annotate this PDF.")
                Tool.Eraser -> Hint("Drag over annotations to remove them.")
                Tool.Note -> Hint("Tap on the page where the sticky note should go.")
                Tool.Text -> { Hint("Tap on the page to add text."); ColorRow(editor); SliderRow("Size", editor.textSize, 0.018f..0.08f) { editor.textSize = it } }
                Tool.Pen, Tool.Highlighter -> { ColorRow(editor); SliderRow("Thickness", editor.penWidth, 0.0015f..0.012f) { editor.penWidth = it } }
                Tool.Mark -> {
                    GlasmioSegmentedControl(
                        items = listOf(MarkKind.Highlight to "Highlight", MarkKind.Underline to "Underline", MarkKind.Strike to "Strike"),
                        selected = editor.markKind, onSelected = { editor.markKind = it }, modifier = Modifier.fillMaxWidth(),
                    )
                    if (editor.markKind != MarkKind.Highlight) ColorRow(editor)
                    Hint("Drag a rectangle over the text you want to mark.")
                }
                Tool.Shape -> {
                    GlasmioSegmentedControl(
                        items = listOf(ShapeKind.Rect to "Box", ShapeKind.Ellipse to "Oval", ShapeKind.Line to "Line", ShapeKind.Arrow to "Arrow"),
                        selected = editor.shapeKind, onSelected = { editor.shapeKind = it }, modifier = Modifier.fillMaxWidth(),
                    )
                    ColorRow(editor)
                    SliderRow("Thickness", editor.penWidth, 0.0015f..0.012f) { editor.penWidth = it }
                }
                Tool.Signature, Tool.Image -> {
                    Hint(if (editor.pendingImageId == null) (if (tool == Tool.Image) "Choose an image to place." else "Draw your signature first.") else "Tap on the page where it should go. Tap again to place more.")
                    SliderRow("Size", editor.imageWidth, 0.1f..0.8f) { editor.imageWidth = it }
                }
            }
        }
    }
}

@Composable
private fun Hint(text: String) {
    Text(text, style = IosTypography.footnote, color = GlasmioTheme.colors.secondaryContent)
}

@Composable
private fun SliderRow(label: String, value: Float, range: ClosedFloatingPointRange<Float>, onChange: (Float) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(label, style = IosTypography.footnote, color = GlasmioTheme.colors.secondaryContent, modifier = Modifier.width(76.dp))
        GlasmioSlider(value = value, onValueChange = onChange, valueRange = range, modifier = Modifier.weight(1f))
    }
}

@Composable
private fun ColorRow(editor: EditorState) {
    val colors = GlasmioTheme.colors
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        EditColors.forEach { c ->
            val sel = editor.color == c
            Box(
                Modifier.size(28.dp).clip(CircleShape).background(Color(c))
                    .border(if (sel) 3.dp else 1.dp, if (sel) colors.accent else colors.separator, CircleShape)
                    .clickable(remember { MutableInteractionSource() }, null) { editor.color = c },
            )
        }
    }
}
