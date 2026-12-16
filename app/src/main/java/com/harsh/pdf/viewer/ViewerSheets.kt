package com.harsh.pdf.viewer

import android.graphics.Bitmap
import android.graphics.Canvas as AndroidCanvas
import android.graphics.Color as AColor
import android.graphics.Paint as APaint
import android.graphics.Path as APath
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.harsh.pdf.LibraryVm
import com.harsh.pdf.data.FileOps
import com.harsh.pdf.data.PageEdit
import com.harsh.pdf.data.PdfOps
import com.harsh.pdf.data.PdfSession
import com.harsh.pdf.data.SearchHit
import com.harsh.pdf.ui.SectionLabel
import com.kyant.capsule.ContinuousRoundedRectangle
import io.github.neoruaa.glasmio.core.GlasmioTheme
import io.github.neoruaa.glasmio.core.IosTypography
import io.github.neoruaa.glasmio.icons.SfIcon
import io.github.neoruaa.glasmio.ui.GlasmioBottomSheet
import io.github.neoruaa.glasmio.ui.GlasmioButton
import io.github.neoruaa.glasmio.ui.GlasmioButtonSize
import io.github.neoruaa.glasmio.ui.GlasmioGroupedList
import io.github.neoruaa.glasmio.ui.GlasmioListRow
import io.github.neoruaa.glasmio.ui.GlasmioTextField
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

@Composable
private fun SheetHeader(title: String, subtitle: String? = null) {
    val colors = GlasmioTheme.colors
    Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 6.dp)) {
        Text(title, style = IosTypography.title2, fontWeight = FontWeight.Bold, color = colors.content)
        if (subtitle != null) Text(subtitle, style = IosTypography.footnote, color = colors.secondaryContent)
    }
}

// ------------------------------------------------------------------------------------------ thumbnails

@Composable
fun PageThumb(session: PdfSession, index: Int, modifier: Modifier = Modifier, rotation: Int = 0) {
    val bmp by produceState<Bitmap?>(session.peekPage(index, PdfSession.THUMB_WIDTH), index, session) {
        if (value == null) value = session.renderThumb(index)
    }
    Box(modifier.background(Color.White), contentAlignment = Alignment.Center) {
        bmp?.let {
            Image(
                it.asImageBitmap(), null, contentScale = ContentScale.Fit,
                modifier = Modifier.fillMaxSize().graphicsLayer { rotationZ = rotation.toFloat() },
            )
        }
    }
}

@Composable
fun ThumbnailSheet(session: PdfSession, current: Int, onPick: (Int) -> Unit, onDismiss: () -> Unit) {
    val colors = GlasmioTheme.colors
    GlasmioBottomSheet(onDismissRequest = onDismiss, title = "Pages") {
        SheetHeader("Pages", "${session.pageCount} pages · tap to jump")
        LazyVerticalGrid(
            columns = GridCells.Fixed(3), modifier = Modifier.heightIn(max = 520.dp).padding(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(12.dp),
            contentPadding = PaddingValues(bottom = 20.dp, top = 8.dp),
        ) {
            itemsIndexed((0 until session.pageCount).toList(), key = { _, p -> p }) { _, p ->
                Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.clickable { onDismiss(); onPick(p) }) {
                    PageThumb(
                        session, p,
                        Modifier.fillMaxWidth().aspectRatio(0.72f).clip(ContinuousRoundedRectangle(10.dp))
                            .then(if (p == current) Modifier.border(2.5.dp, colors.accent, ContinuousRoundedRectangle(10.dp)) else Modifier),
                    )
                    Text("${p + 1}", style = IosTypography.caption1, color = if (p == current) colors.accent else colors.secondaryContent, modifier = Modifier.padding(top = 4.dp))
                }
            }
        }
    }
}

// ------------------------------------------------------------------------------------------ search inside the PDF

@Composable
fun PdfSearchSheet(session: PdfSession, onPick: (Int) -> Unit, onDismiss: () -> Unit) {
    val colors = GlasmioTheme.colors
    val scope = rememberCoroutineScope()
    var query by remember { mutableStateOf("") }
    var hits by remember { mutableStateOf<List<SearchHit>>(emptyList()) }
    var progress by remember { mutableStateOf<String?>(null) }
    var searched by remember { mutableStateOf(false) }
    var job by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }

    fun run() {
        job?.cancel()
        val q = query.trim()
        if (q.isEmpty()) return
        job = scope.launch {
            hits = emptyList(); searched = false
            val result = withContext(Dispatchers.IO) {
                try {
                    PdfOps.searchText(session.renderFile, q, 300, { isActive }, { p, n -> progress = "Searching page $p of $n…" })
                } catch (_: Throwable) { emptyList() }
            }
            hits = result; progress = null; searched = true
        }
    }
    DisposableEffect(Unit) { onDispose { job?.cancel() } }

    GlasmioBottomSheet(onDismissRequest = onDismiss, title = "Search in PDF") {
        SheetHeader("Search in PDF", "Searches the text of this document")
        Box(Modifier.padding(horizontal = 20.dp, vertical = 8.dp)) {
            GlasmioTextField(
                value = query, onValueChange = { query = it }, placeholder = "Word or phrase",
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { run() }),
                trailing = { if (query.isNotEmpty()) Box(Modifier.size(28.dp).clip(CircleShape).clickable { query = ""; hits = emptyList(); searched = false }, contentAlignment = Alignment.Center) { SfIcon("xmark.circle.fill", "Clear", size = 18.dp) } },
            )
        }
        if (progress != null) Text(progress!!, style = IosTypography.footnote, color = colors.secondaryContent, modifier = Modifier.padding(horizontal = 24.dp, vertical = 4.dp))
        if (searched && hits.isEmpty()) Text(
            "No matches. Scanned PDFs without a text layer can’t be searched.",
            style = IosTypography.subheadline, color = colors.secondaryContent, modifier = Modifier.padding(horizontal = 24.dp, vertical = 12.dp),
        )
        LazyColumn(Modifier.heightIn(max = 420.dp).padding(horizontal = 16.dp, vertical = 6.dp)) {
            items(hits.size) { i ->
                val h = hits[i]
                Column(
                    Modifier.fillMaxWidth().clip(ContinuousRoundedRectangle(14.dp)).clickable { onDismiss(); onPick(h.page) }.padding(horizontal = 10.dp, vertical = 9.dp),
                ) {
                    Text("Page ${h.page + 1}", style = IosTypography.caption1, fontWeight = FontWeight.SemiBold, color = colors.accent)
                    Text(h.snippet, style = IosTypography.subheadline, color = colors.content, maxLines = 3, overflow = TextOverflow.Ellipsis)
                }
            }
        }
        Spacer(Modifier.height(16.dp))
    }
}

// ------------------------------------------------------------------------------------------ bookmarks

@Composable
fun BookmarksSheet(vm: LibraryVm, path: String, onPick: (Int) -> Unit, onDismiss: () -> Unit) {
    val marks = vm.bookmarksOf(path)
    val colors = GlasmioTheme.colors
    GlasmioBottomSheet(onDismissRequest = onDismiss, fitContent = true, title = "Bookmarks") {
        SheetHeader("Bookmarks", if (marks.isEmpty()) "Tap the bookmark button while reading to add one." else "${marks.size} saved")
        if (marks.isNotEmpty()) GlasmioGroupedList(Modifier.padding(horizontal = 16.dp)) {
            marks.forEachIndexed { i, p ->
                GlasmioListRow(
                    title = "Page ${p + 1}", systemName = "bookmark.fill", showTopSeparator = i > 0,
                    onClick = { onDismiss(); onPick(p) },
                    trailing = { Box(Modifier.size(36.dp).clip(CircleShape).clickable { vm.toggleBookmark(path, p) }, contentAlignment = Alignment.Center) { SfIcon("trash", "Remove bookmark", tint = colors.destructive, size = 20.dp) } },
                )
            }
        }
        Spacer(Modifier.height(20.dp))
    }
}

// ------------------------------------------------------------------------------------------ signature

/** Draw a signature with a finger; returns a transparent bitmap cropped to the ink. */
@Composable
fun SignaturePadSheet(onDone: (Bitmap) -> Unit, onDismiss: () -> Unit) {
    val colors = GlasmioTheme.colors
    val strokes = remember { mutableStateListOf<List<Offset>>() }
    var current by remember { mutableStateOf<List<Offset>>(emptyList()) }
    GlasmioBottomSheet(onDismissRequest = onDismiss, fitContent = true, title = "Signature") {
        SheetHeader("Draw your signature", "Use your finger. It is added to the page as an image.")
        Box(
            Modifier.padding(horizontal = 20.dp, vertical = 10.dp).fillMaxWidth().height(200.dp)
                .clip(ContinuousRoundedRectangle(22.dp)).background(Color.White),
        ) {
            Canvas(
                Modifier.fillMaxSize().pointerInput(Unit) {
                    detectDragGestures(
                        onDragStart = { current = listOf(it) },
                        onDrag = { c, _ -> current = current + c.position },
                        onDragEnd = { if (current.size > 1) strokes.add(current); current = emptyList() },
                        onDragCancel = { current = emptyList() },
                    )
                },
            ) {
                for (s in strokes + listOf(current)) {
                    if (s.size < 2) continue
                    val p = Path(); p.moveTo(s[0].x, s[0].y); for (i in 1 until s.size) p.lineTo(s[i].x, s[i].y)
                    drawPath(p, Color(0xFF111111), style = Stroke(width = 6f, cap = StrokeCap.Round, join = StrokeJoin.Round))
                }
            }
            if (strokes.isEmpty() && current.isEmpty()) Text("Sign here", color = Color(0xFFB0B0B5), modifier = Modifier.align(Alignment.Center), style = IosTypography.title3)
        }
        Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp)) {
            GlasmioButton({ strokes.clear(); current = emptyList() }, size = GlasmioButtonSize.Large, modifier = Modifier.weight(1f)) { Text("Clear", color = colors.content) }
            Spacer(Modifier.width(12.dp))
            GlasmioButton(
                onClick = { toSignatureBitmap(strokes.toList())?.let { onDone(it); onDismiss() } },
                enabled = strokes.isNotEmpty(), size = GlasmioButtonSize.Large, modifier = Modifier.weight(1f),
            ) { Text("Use signature", color = colors.content, fontWeight = FontWeight.SemiBold) }
        }
    }
}

private fun toSignatureBitmap(strokes: List<List<Offset>>): Bitmap? {
    val pts = strokes.flatten()
    if (pts.isEmpty()) return null
    val pad = 10f
    val minX = pts.minOf { it.x } - pad; val minY = pts.minOf { it.y } - pad
    val maxX = pts.maxOf { it.x } + pad; val maxY = pts.maxOf { it.y } + pad
    val w = (maxX - minX).toInt().coerceAtLeast(16); val h = (maxY - minY).toInt().coerceAtLeast(16)
    val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
    val c = AndroidCanvas(bmp)
    val paint = APaint(APaint.ANTI_ALIAS_FLAG).apply {
        color = AColor.parseColor("#111111"); style = APaint.Style.STROKE; strokeWidth = 6f
        strokeCap = APaint.Cap.ROUND; strokeJoin = APaint.Join.ROUND
    }
    for (s in strokes) {
        if (s.size < 2) continue
        val p = APath(); p.moveTo(s[0].x - minX, s[0].y - minY)
        for (i in 1 until s.size) p.lineTo(s[i].x - minX, s[i].y - minY)
        c.drawPath(p, paint)
    }
    return bmp
}

// ------------------------------------------------------------------------------------------ page organiser

private data class PageEntry(val src: Int, val rot: Int)

/**
 * Rotate / delete / reorder / extract pages. Nothing touches the original: "Save" writes a new PDF.
 */
@Composable
fun PagesEditorSheet(vm: LibraryVm, session: PdfSession, onDismiss: () -> Unit, onSaved: (File) -> Unit) {
    val colors = GlasmioTheme.colors
    val scope = rememberCoroutineScope()
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val entries = remember { mutableStateListOf<PageEntry>().apply { addAll((0 until session.pageCount).map { PageEntry(it, 0) }) } }
    var selected by remember { mutableStateOf<Set<Int>>(emptySet()) } // indices into [entries]
    val changed = entries.size != session.pageCount || entries.withIndex().any { (i, e) -> e.src != i || e.rot != 0 }

    fun rotateSelected() {
        selected.forEach { i -> if (i in entries.indices) entries[i] = entries[i].copy(rot = (entries[i].rot + 90) % 360) }
    }
    fun deleteSelected() {
        if (selected.size >= entries.size) { vm.toast("A PDF needs at least one page", true); return }
        selected.sortedDescending().forEach { if (it in entries.indices) entries.removeAt(it) }
        selected = emptySet()
    }
    fun move(dir: Int) {
        val i = selected.singleOrNull() ?: return
        val j = i + dir
        if (j !in entries.indices) return
        val e = entries.removeAt(i); entries.add(j, e); selected = setOf(j)
    }
    fun write(only: List<PageEntry>, suffix: String) {
        scope.launch {
            vm.setBusy("Saving PDF…")
            val res = withContext(Dispatchers.IO) {
                runCatching {
                    val out = FileOps.outputFor(ctx, session.source, suffix)
                    PdfOps.rebuild(session.renderFile, only.map { PageEdit(it.src, it.rot) }, out)
                    out
                }
            }
            vm.setBusy(null)
            res.onSuccess { out -> vm.addOrUpdateDoc(out); vm.toast("Saved “${out.name}”", actionLabel = "Open", action = { onSaved(out) }); onDismiss() }
                .onFailure { vm.toast(PdfOps.friendly(it), true) }
        }
    }

    GlasmioBottomSheet(onDismissRequest = onDismiss, title = "Organise pages") {
        SheetHeader("Organise pages", "${entries.size} pages · select pages, then rotate, move, delete or extract")
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            GlasmioButton({ selected = if (selected.size == entries.size) emptySet() else entries.indices.toSet() }, size = GlasmioButtonSize.Small) { Text(if (selected.size == entries.size) "None" else "All", color = colors.content) }
            GlasmioButton({ rotateSelected() }, enabled = selected.isNotEmpty(), size = GlasmioButtonSize.Small) { SfIcon("rotate.right", "Rotate", size = 18.dp) }
            GlasmioButton({ move(-1) }, enabled = selected.size == 1 && selected.first() > 0, size = GlasmioButtonSize.Small) { SfIcon("chevron.left", "Move earlier", size = 18.dp) }
            GlasmioButton({ move(1) }, enabled = selected.size == 1 && selected.first() < entries.size - 1, size = GlasmioButtonSize.Small) { SfIcon("chevron.right", "Move later", size = 18.dp) }
            GlasmioButton({ deleteSelected() }, enabled = selected.isNotEmpty(), size = GlasmioButtonSize.Small) { SfIcon("trash", "Delete", tint = colors.destructive, size = 18.dp) }
        }
        LazyVerticalGrid(
            columns = GridCells.Fixed(3), modifier = Modifier.heightIn(max = 380.dp).padding(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp),
            contentPadding = PaddingValues(vertical = 8.dp),
        ) {
            itemsIndexed(entries.toList(), key = { _, e -> e.src }) { idx, e ->
                val isSel = idx in selected
                Box(
                    Modifier.fillMaxWidth().aspectRatio(0.72f).clip(ContinuousRoundedRectangle(10.dp))
                        .then(if (isSel) Modifier.border(2.5.dp, colors.accent, ContinuousRoundedRectangle(10.dp)) else Modifier)
                        .clickable { selected = if (isSel) selected - idx else selected + idx },
                ) {
                    PageThumb(session, e.src, Modifier.fillMaxSize(), rotation = e.rot)
                    Box(Modifier.align(Alignment.BottomStart).padding(4.dp).clip(CircleShape).background(Color.Black.copy(alpha = 0.55f)).padding(horizontal = 7.dp, vertical = 2.dp)) {
                        Text("${idx + 1}", color = Color.White, style = IosTypography.caption2, fontWeight = FontWeight.Bold)
                    }
                    if (isSel) Box(Modifier.align(Alignment.TopEnd).padding(5.dp).size(22.dp).clip(CircleShape).background(colors.accent), contentAlignment = Alignment.Center) { SfIcon("checkmark", null, tint = Color.White, size = 12.dp) }
                }
            }
        }
        Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 14.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            GlasmioButton(
                onClick = { write(selected.sorted().mapNotNull { entries.getOrNull(it) }, "extract") },
                enabled = selected.isNotEmpty(), size = GlasmioButtonSize.Large, modifier = Modifier.weight(1f),
            ) { Text("Extract selected", color = colors.content) }
            GlasmioButton(
                onClick = { write(entries.toList(), "edited") },
                enabled = changed, size = GlasmioButtonSize.Large, modifier = Modifier.weight(1f),
            ) { Text("Save as new PDF", color = colors.content, fontWeight = FontWeight.SemiBold) }
        }
    }
}
