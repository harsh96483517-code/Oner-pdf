package com.harsh.pdf.tools

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.harsh.pdf.LibraryVm
import com.harsh.pdf.data.FileOps
import com.harsh.pdf.data.NumberPos
import com.harsh.pdf.data.OpenResult
import com.harsh.pdf.data.PdfDoc
import com.harsh.pdf.data.PdfOps
import com.harsh.pdf.data.PdfSession
import com.harsh.pdf.data.formatSize
import com.harsh.pdf.ui.LargeTitle
import com.harsh.pdf.ui.PdfPickerSheet
import com.harsh.pdf.ui.PromptDialog
import com.harsh.pdf.ui.SectionLabel
import com.harsh.pdf.ui.fullSpan
import com.harsh.pdf.viewer.PagesEditorSheet
import com.kyant.capsule.ContinuousRoundedRectangle
import io.github.neoruaa.glasmio.core.GlasmioTheme
import io.github.neoruaa.glasmio.core.IosTypography
import io.github.neoruaa.glasmio.icons.SfIcon
import io.github.neoruaa.glasmio.scaffold.GlasmioPinnedPage
import io.github.neoruaa.glasmio.scaffold.rememberGlasmioHeaderCollapse
import io.github.neoruaa.glasmio.scaffold.rememberGlasmioHeaderScrollEdge
import io.github.neoruaa.glasmio.ui.GlasmioBottomSheet
import io.github.neoruaa.glasmio.ui.GlasmioButton
import io.github.neoruaa.glasmio.ui.GlasmioButtonSize
import io.github.neoruaa.glasmio.ui.GlasmioIconButton
import io.github.neoruaa.glasmio.ui.GlasmioSegmentedControl
import io.github.neoruaa.glasmio.ui.GlasmioSlider
import io.github.neoruaa.glasmio.ui.GlasmioSwitch
import io.github.neoruaa.glasmio.ui.GlasmioTextField
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

enum class ToolId(val title: String, val symbol: String, val blurb: String) {
    Merge("Merge PDFs", "arrow.triangle.merge", "Combine several PDFs into one"),
    Split("Split PDF", "scissors", "By page ranges or every N pages"),
    Extract("Extract pages", "doc.on.doc", "Keep only the pages you pick"),
    Rotate("Rotate pages", "rotate.right", "Turn pages 90° at a time"),
    Reorder("Reorder pages", "rectangle.stack", "Move or delete pages"),
    Compress("Compress PDF", "arrow.down.right.and.arrow.up.left", "Make a smaller copy"),
    Watermark("Add watermark", "drop.fill", "Stamp text on every page"),
    PageNumbers("Add page numbers", "number", "Number every page"),
    ImagesToPdf("Images to PDF", "photo.on.rectangle", "Turn photos into pages"),
    PdfToJpg("PDF to JPG", "photo.on.rectangle.angled", "Save pages as pictures"),
    Share("Share PDFs", "square.and.arrow.up", "Send one or more PDFs"),
    Print("Print PDF", "printer", "Use the system print dialog"),
    Protect("Protect PDF", "lock", "Add an open password"),
    Unlock("Unlock PDF", "lock.open", "Remove a password you know"),
}

private val sections = listOf(
    "ORGANISE" to listOf(ToolId.Merge, ToolId.Split, ToolId.Extract, ToolId.Rotate, ToolId.Reorder),
    "OPTIMISE & STAMP" to listOf(ToolId.Compress, ToolId.Watermark, ToolId.PageNumbers),
    "CONVERT & SHARE" to listOf(ToolId.ImagesToPdf, ToolId.PdfToJpg, ToolId.Share, ToolId.Print),
    "SECURITY" to listOf(ToolId.Protect, ToolId.Unlock),
)

@Composable
fun ToolsPage(gridState: LazyGridState, bottomInset: Dp, onSettings: () -> Unit, onTool: (ToolId) -> Unit) {
    val collapse = rememberGlasmioHeaderCollapse(gridState)
    val edge = rememberGlasmioHeaderScrollEdge(gridState)
    GlasmioPinnedPage(
        title = "Tools", scrollBarState = gridState, bottomPadding = bottomInset,
        actions = { GlasmioIconButton(onSettings) { SfIcon("gearshape", "Settings") } },
        collapseProgress = collapse, topBarBlurProgress = edge,
    ) { padding ->
        LazyVerticalGrid(
            columns = GridCells.Fixed(2), state = gridState, contentPadding = padding,
            horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier.fillMaxSize(),
        ) {
            fullSpan("title") { LargeTitle("Tools", "Everything you can do with a PDF", false) }
            sections.forEach { (label, tools) ->
                fullSpan("h-$label") { SectionLabel(label) }
                tools.forEach { t -> item(key = t.name) { ToolTile(t) { onTool(t) } } }
            }
        }
    }
}

@Composable
private fun ToolTile(t: ToolId, onClick: () -> Unit) {
    val colors = GlasmioTheme.colors
    Column(
        Modifier.fillMaxWidth().clip(ContinuousRoundedRectangle(24.dp)).background(colors.elevatedBackground)
            .clickable(onClick = onClick).padding(16.dp),
    ) {
        Box(
            Modifier.size(46.dp).clip(CircleShape)
                .background(Brush.verticalGradient(listOf(colors.accent.copy(alpha = 0.30f), colors.accent.copy(alpha = 0.10f)))),
            contentAlignment = Alignment.Center,
        ) { SfIcon(t.symbol, null, tint = colors.accent, size = 24.dp) }
        Spacer(Modifier.height(12.dp))
        Text(t.title, style = IosTypography.subheadline, fontWeight = FontWeight.SemiBold, color = colors.content)
        Text(t.blurb, style = IosTypography.caption1, color = colors.secondaryContent)
    }
}

// ------------------------------------------------------------------------------------------ flows

private data class OpResult(val files: List<File>, val message: String)

/** Runs one tool end-to-end: pick input → options → work → result. Calls [onDone] when finished or cancelled. */
@Composable
fun ToolFlow(vm: LibraryVm, tool: ToolId, onDone: () -> Unit, onOpenDoc: (File) -> Unit, preselected: List<PdfDoc> = emptyList()) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var picked by remember { mutableStateOf(preselected) }
    var images by remember { mutableStateOf<List<android.net.Uri>>(emptyList()) }

    fun finish(res: Result<OpResult>) {
        vm.setBusy(null)
        res.onSuccess { r ->
            r.files.forEach { vm.addOrUpdateDoc(it) }
            val first = r.files.firstOrNull()
            vm.toast(r.message, actionLabel = if (first != null) "Open" else null, action = first?.let { f -> { onOpenDoc(f) } })
        }.onFailure { vm.toast(PdfOps.friendly(it), true) }
        onDone()
    }
    fun run(label: String, work: () -> OpResult) {
        scope.launch {
            vm.setBusy(label)
            val res = withContext(Dispatchers.IO) { runCatching { work() } }
            finish(res)
        }
    }
    fun progress(label: String): (Int, Int) -> Unit = { i, n -> scope.launch(Dispatchers.Main) { vm.setBusy("$label ${minOf(i + 1, n)} of $n…") } }

    // Step 1: choose input(s).
    val needsPdf = tool != ToolId.ImagesToPdf
    if (needsPdf && picked.isEmpty()) {
        val multi = tool == ToolId.Merge || tool == ToolId.Share
        PdfPickerSheet(
            vm, title = tool.title, multi = multi, minCount = if (tool == ToolId.Merge) 2 else 1,
            doneLabel = if (tool == ToolId.Share) "Share" else if (tool == ToolId.Print) "Print" else "Continue",
            onDismiss = onDone, onDone = { picked = it },
        )
        return
    }
    if (tool == ToolId.ImagesToPdf && images.isEmpty()) {
        val launcher = rememberLauncherForActivityResult(ActivityResultContracts.GetMultipleContents()) { uris ->
            if (uris.isEmpty()) onDone() else images = uris
        }
        LaunchedEffect(Unit) { launcher.launch("image/*") }
        return
    }

    val src = picked.firstOrNull()?.file
    when (tool) {
        ToolId.Merge -> PromptDialog(
            title = "Merge ${picked.size} PDFs", message = "Name of the new file", initial = "Merged", confirmLabel = "Merge", onDismiss = onDone,
            onConfirm = { name ->
                val files = picked.map { it.file }
                run("Merging…") {
                    val out = FileOps.outputFor(ctx, null, "", baseOverride = name.trim())
                    PdfOps.merge(files, out)
                    OpResult(listOf(out), "Merged into “${out.name}”")
                }
            },
        )
        ToolId.Share -> { LaunchedEffect(Unit) { FileOps.share(ctx, picked.map { it.file }); onDone() } }
        ToolId.Print -> { LaunchedEffect(Unit) { FileOps.print(ctx, src!!); onDone() } }
        ToolId.Protect -> PromptDialog(
            title = "Protect PDF", message = "Choose a password. There is no way to recover it if you forget it.",
            placeholder = "Password", confirmLabel = "Protect", password = true, onDismiss = onDone,
            onConfirm = { pw -> run("Encrypting…") {
                val out = FileOps.outputFor(ctx, src, "protected"); PdfOps.protect(src!!, pw, out)
                OpResult(listOf(out), "Saved protected copy “${out.name}”")
            } },
        )
        ToolId.Unlock -> PromptDialog(
            title = "Unlock PDF", message = "Enter the password you were given. If the PDF only restricts editing or printing, leave it empty.",
            placeholder = "Password", confirmLabel = "Unlock", password = true, allowBlank = true, onDismiss = onDone,
            onConfirm = { pw -> run("Unlocking…") {
                val out = FileOps.outputFor(ctx, src, "unlocked"); PdfOps.unlock(src!!, pw, out)
                OpResult(listOf(out), "Saved unlocked copy “${out.name}”")
            } },
        )
        ToolId.Extract, ToolId.Rotate, ToolId.Reorder -> PagesTool(vm, picked.first(), onDone, onOpenDoc)
        ToolId.Split -> SplitSheet(onDismiss = onDone) { mode, text, every ->
            run("Splitting…") {
                val total = PdfOps.pageCount(src!!)
                val ranges = if (mode == 0) parseRanges(text, total) else (1..total step every).map { it..minOf(it + every - 1, total) }
                require(ranges.isNotEmpty()) { "No page ranges to split." }
                val files = PdfOps.split(ctx, src, ranges)
                OpResult(files, "Created ${files.size} files in “${files.first().parentFile?.name}”")
            }
        }
        ToolId.Compress -> CompressSheet(picked.first(), onDismiss = onDone) { level ->
            val (w, q) = when (level) { 0 -> 1700 to 85; 1 -> 1250 to 70; else -> 900 to 55 }
            val label = "Compressing page"
            val prog = progress(label)
            run("Compressing…") {
                val out = FileOps.outputFor(ctx, src, "compressed")
                PdfOps.compress(src!!, out, w, q, prog)
                if (out.length() >= src.length()) {
                    out.delete()
                    throw IllegalStateException("This PDF is already well optimised: the compressed copy would not be smaller.")
                }
                OpResult(listOf(out), "Saved “${out.name}”: ${formatSize(src.length())} → ${formatSize(out.length())}")
            }
        }
        ToolId.Watermark -> WatermarkSheet(onDismiss = onDone) { text, opacity, color, diagonal ->
            run("Adding watermark…") {
                val out = FileOps.outputFor(ctx, src, "watermarked")
                PdfOps.watermark(src!!, text, opacity, color, diagonal, out)
                OpResult(listOf(out), "Saved “${out.name}”")
            }
        }
        ToolId.PageNumbers -> NumbersSheet(onDismiss = onDone) { pos, format, start ->
            run("Numbering pages…") {
                val out = FileOps.outputFor(ctx, src, "numbered")
                PdfOps.pageNumbers(src!!, pos, format, start, out)
                OpResult(listOf(out), "Saved “${out.name}”")
            }
        }
        ToolId.PdfToJpg -> JpgTool(vm, picked.first(), onDone)
        ToolId.ImagesToPdf -> PromptDialog(
            title = "${images.size} image${if (images.size == 1) "" else "s"} → PDF", message = "Name of the new file", initial = "Images",
            confirmLabel = "Create", onDismiss = onDone,
            onConfirm = { name ->
                val uris = images
                val prog = progress("Adding image")
                run("Creating PDF…") {
                    val out = FileOps.outputFor(ctx, null, "", baseOverride = name.trim())
                    PdfOps.imagesToPdf(ctx, uris, out, prog)
                    OpResult(listOf(out), "Created “${out.name}” with ${uris.size} page${if (uris.size == 1) "" else "s"}")
                }
            },
        )
    }
}

internal fun parseRanges(text: String, total: Int): List<IntRange> {
    val out = ArrayList<IntRange>()
    for (part in text.split(',', ';').map { it.trim() }.filter { it.isNotEmpty() }) {
        val bits = part.split('-').map { it.trim() }
        val a = bits[0].toIntOrNull() ?: throw IllegalArgumentException("“$part” is not a valid range. Use for example 1-3, 5, 8-10.")
        val b = if (bits.size > 1) bits[1].toIntOrNull() ?: throw IllegalArgumentException("“$part” is not a valid range.") else a
        require(a in 1..total && b in 1..total && a <= b) { "“$part” is outside this PDF (it has $total pages)." }
        out.add(a..b)
    }
    return out
}

/** Opens the picked PDF and shows the page organiser for Extract / Rotate / Reorder. */
@Composable
private fun PagesTool(vm: LibraryVm, doc: PdfDoc, onDone: () -> Unit, onOpenDoc: (File) -> Unit) {
    val ctx = LocalContext.current
    var session by remember { mutableStateOf<PdfSession?>(null) }
    LaunchedEffect(doc.path) {
        vm.setBusy("Opening…")
        val r = PdfSession.open(ctx, doc.file, null)
        vm.setBusy(null)
        when (r) {
            is OpenResult.Ok -> session = r.session
            OpenResult.NeedsPassword -> { vm.toast("This PDF is password protected. Unlock it first with Tools → Unlock PDF.", true); onDone() }
            is OpenResult.WrongPassword -> onDone()
            is OpenResult.Failed -> { vm.toast(r.message, true); onDone() }
        }
    }
    DisposableEffect(Unit) { onDispose { session?.close() } }
    session?.let { s -> PagesEditorSheet(vm, s, onDismiss = onDone, onSaved = onOpenDoc) }
}

@Composable
private fun OptionSheet(title: String, onDismiss: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    val colors = GlasmioTheme.colors
    GlasmioBottomSheet(onDismissRequest = onDismiss, fitContent = true, title = title) {
        Text(title, style = IosTypography.title2, fontWeight = FontWeight.Bold, color = colors.content, modifier = Modifier.padding(horizontal = 24.dp, vertical = 6.dp))
        Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(14.dp), content = content)
        Spacer(Modifier.height(12.dp))
    }
}

@Composable
private fun SplitSheet(onDismiss: () -> Unit, onRun: (mode: Int, ranges: String, every: Int) -> Unit) {
    val colors = GlasmioTheme.colors
    var mode by remember { mutableIntStateOf(0) }
    var ranges by remember { mutableStateOf("1-2") }
    var every by remember { mutableStateOf("1") }
    OptionSheet("Split PDF", onDismiss) {
        GlasmioSegmentedControl(listOf(0 to "Page ranges", 1 to "Every N pages"), mode, { mode = it }, Modifier.fillMaxWidth())
        if (mode == 0) {
            GlasmioTextField(ranges, { ranges = it }, placeholder = "e.g. 1-3, 5, 8-10")
            Text("Each range becomes its own PDF.", style = IosTypography.footnote, color = colors.secondaryContent)
        } else {
            GlasmioTextField(every, { every = it.filter(Char::isDigit) }, placeholder = "Pages per file")
        }
        GlasmioButton(
            onClick = { onDismiss(); onRun(mode, ranges, every.toIntOrNull()?.coerceAtLeast(1) ?: 1) },
            size = GlasmioButtonSize.Large, modifier = Modifier.fillMaxWidth(),
        ) { Text("Split", color = colors.content, fontWeight = FontWeight.SemiBold) }
    }
}

@Composable
private fun CompressSheet(doc: PdfDoc, onDismiss: () -> Unit, onRun: (Int) -> Unit) {
    val colors = GlasmioTheme.colors
    var level by remember { mutableIntStateOf(1) }
    OptionSheet("Compress PDF", onDismiss) {
        Text("${doc.title} · ${formatSize(doc.sizeBytes)}", style = IosTypography.subheadline, color = colors.secondaryContent)
        GlasmioSegmentedControl(listOf(0 to "High quality", 1 to "Balanced", 2 to "Smallest"), level, { level = it }, Modifier.fillMaxWidth())
        Text(
            "Pages are re-rendered as images, so text in the compressed copy can no longer be selected or searched. Your original is kept.",
            style = IosTypography.footnote, color = colors.secondaryContent,
        )
        GlasmioButton({ onDismiss(); onRun(level) }, size = GlasmioButtonSize.Large, modifier = Modifier.fillMaxWidth()) {
            Text("Compress", color = colors.content, fontWeight = FontWeight.SemiBold)
        }
    }
}

@Composable
private fun WatermarkSheet(onDismiss: () -> Unit, onRun: (String, Float, Int, Boolean) -> Unit) {
    val colors = GlasmioTheme.colors
    var text by remember { mutableStateOf("CONFIDENTIAL") }
    var opacity by remember { mutableFloatStateOf(0.25f) }
    var color by remember { mutableIntStateOf(0xFF888888.toInt()) }
    var diagonal by remember { mutableStateOf(true) }
    OptionSheet("Add watermark", onDismiss) {
        GlasmioTextField(text, { text = it }, placeholder = "Watermark text")
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Opacity", color = colors.secondaryContent, style = IosTypography.footnote, modifier = Modifier.width(76.dp))
            GlasmioSlider(opacity, { opacity = it }, Modifier.weight(1f), valueRange = 0.08f..0.8f)
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Colour", color = colors.secondaryContent, style = IosTypography.footnote, modifier = Modifier.width(62.dp))
            listOf(0xFF888888, 0xFFE53935, 0xFF1E88E5, 0xFF000000).map { it.toInt() }.forEach { c ->
                Box(
                    Modifier.size(30.dp).clip(CircleShape).background(Color(c))
                        .border(if (color == c) 3.dp else 1.dp, if (color == c) colors.accent else colors.separator, CircleShape)
                        .clickable(remember { MutableInteractionSource() }, null) { color = c },
                )
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Diagonal", color = colors.content, style = IosTypography.body, modifier = Modifier.weight(1f))
            GlasmioSwitch(diagonal, { diagonal = it })
        }
        GlasmioButton(
            onClick = { if (text.isNotBlank()) { onDismiss(); onRun(text.trim(), opacity, color, diagonal) } },
            enabled = text.isNotBlank(), size = GlasmioButtonSize.Large, modifier = Modifier.fillMaxWidth(),
        ) { Text("Add watermark", color = colors.content, fontWeight = FontWeight.SemiBold) }
    }
}

@Composable
private fun NumbersSheet(onDismiss: () -> Unit, onRun: (NumberPos, Int, Int) -> Unit) {
    val colors = GlasmioTheme.colors
    var top by remember { mutableStateOf(false) }
    var horiz by remember { mutableIntStateOf(0) } // 0 centre, 1 right, 2 left
    var format by remember { mutableIntStateOf(0) }
    var start by remember { mutableStateOf("1") }
    OptionSheet("Add page numbers", onDismiss) {
        GlasmioSegmentedControl(listOf(false to "Bottom", true to "Top"), top, { top = it }, Modifier.fillMaxWidth())
        GlasmioSegmentedControl(listOf(2 to "Left", 0 to "Centre", 1 to "Right"), horiz, { horiz = it }, Modifier.fillMaxWidth())
        GlasmioSegmentedControl(listOf(0 to "1", 1 to "Page 1", 2 to "1 / N", 3 to "Page 1 of N"), format, { format = it }, Modifier.fillMaxWidth())
        GlasmioTextField(start, { start = it.filter(Char::isDigit) }, placeholder = "Start at")
        GlasmioButton(
            onClick = {
                val pos = when {
                    !top && horiz == 0 -> NumberPos.BottomCenter; !top && horiz == 1 -> NumberPos.BottomRight; !top -> NumberPos.BottomLeft
                    horiz == 0 -> NumberPos.TopCenter; horiz == 1 -> NumberPos.TopRight; else -> NumberPos.TopLeft
                }
                onDismiss(); onRun(pos, format, start.toIntOrNull() ?: 1)
            },
            size = GlasmioButtonSize.Large, modifier = Modifier.fillMaxWidth(),
        ) { Text("Add numbers", color = colors.content, fontWeight = FontWeight.SemiBold) }
    }
}


@Composable
private fun JpgTool(vm: LibraryVm, doc: PdfDoc, onDone: () -> Unit) {
    var pages by remember { mutableStateOf<Int?>(null) }
    LaunchedEffect(doc.path) {
        val n = withContext(Dispatchers.IO) { runCatching { PdfOps.pageCount(doc.file) } }
        n.onSuccess { pages = it }.onFailure { vm.toast(PdfOps.friendly(it), true); onDone() }
    }
    pages?.let { n ->
        JpgExportSheet(n, null, vm.prefs.jpgWidthPx, onDismiss = onDone) { list -> vm.exportJpgs(doc.file, doc.file, list) }
    }
}

/** Choose which pages to save as JPG (all, the page being read, or a range). [onRun] gets 0-based page numbers. */
@Composable
fun JpgExportSheet(pageCount: Int, currentPage: Int?, widthPx: Int, onDismiss: () -> Unit, onRun: (List<Int>) -> Unit) {
    val colors = GlasmioTheme.colors
    var mode by remember { mutableIntStateOf(0) } // 0 all, 1 current, 2 range
    var range by remember { mutableStateOf("1-${minOf(3, pageCount)}") }
    val parsed: Result<List<Int>> = remember(mode, range, pageCount, currentPage) {
        runCatching {
            when (mode) {
                0 -> (0 until pageCount).toList()
                1 -> listOf(requireNotNull(currentPage))
                else -> parseRanges(range, pageCount).flatMap { r -> r.map { it - 1 } }.distinct().sorted().also { require(it.isNotEmpty()) { "Enter at least one page." } }
            }
        }
    }
    val items = buildList {
        add(0 to "All pages")
        if (currentPage != null) add(1 to "This page")
        add(2 to "Range")
    }
    OptionSheet("Save pages as JPG", onDismiss) {
        Text("$pageCount page${if (pageCount == 1) "" else "s"} in this PDF · pictures are $widthPx px wide (change in Settings)", style = IosTypography.footnote, color = colors.secondaryContent)
        GlasmioSegmentedControl(items, mode, { mode = it }, Modifier.fillMaxWidth())
        if (mode == 2) {
            GlasmioTextField(range, { range = it }, placeholder = "e.g. 1-3, 5, 8-10")
            parsed.exceptionOrNull()?.let { Text(it.message ?: "Invalid range", style = IosTypography.footnote, color = colors.destructive) }
        }
        val count = parsed.getOrNull()?.size ?: 0
        GlasmioButton(
            onClick = { parsed.getOrNull()?.let { onDismiss(); onRun(it) } },
            enabled = parsed.isSuccess, size = GlasmioButtonSize.Large, modifier = Modifier.fillMaxWidth(),
        ) { Text(if (count > 0) "Save $count JPG${if (count == 1) "" else "s"}" else "Save as JPG", color = colors.content, fontWeight = FontWeight.SemiBold) }
        Text("Saved in Pictures/HARSH PDF, so they also appear in your gallery.", style = IosTypography.footnote, color = colors.secondaryContent)
    }
}
