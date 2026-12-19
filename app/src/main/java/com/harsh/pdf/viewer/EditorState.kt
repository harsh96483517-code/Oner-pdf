package com.harsh.pdf.viewer

import android.graphics.Bitmap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import com.harsh.pdf.data.Ann
import com.harsh.pdf.data.AnnRaster
import com.harsh.pdf.data.ImageAnn
import com.harsh.pdf.data.ImageRegistry
import com.harsh.pdf.data.InkAnn
import com.harsh.pdf.data.MarkAnn
import com.harsh.pdf.data.MarkKind
import com.harsh.pdf.data.NoteAnn
import com.harsh.pdf.data.P
import com.harsh.pdf.data.ShapeAnn
import com.harsh.pdf.data.ShapeKind
import com.harsh.pdf.data.TextAnn
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

enum class Tool(val label: String, val symbol: String) {
    Hand("Move", "hand.draw"),
    Pen("Pen", "pencil.tip"),
    Highlighter("Highlighter", "highlighter"),
    Eraser("Eraser", "eraser"),
    Text("Text", "textformat"),
    Mark("Markup", "underline"),
    Shape("Shapes", "rectangle"),
    Note("Note", "note.text"),
    Signature("Sign", "signature"),
    Image("Image", "photo"),
}

/** A tap that needs text from the user before an annotation can be created. */
data class TextRequest(val page: Int, val x: Float, val y: Float, val isNote: Boolean)

/** All state of one editing session, with undo/redo over immutable annotation lists. */
class EditorState(initialColor: Int = 0xFFE53935.toInt(), initialPenWidth: Float = 0.004f) {
    val images = ImageRegistry()
    var tool by mutableStateOf(Tool.Hand)
    var color by mutableIntStateOf(initialColor)
    var penWidth by mutableFloatStateOf(initialPenWidth.coerceIn(0.0015f, 0.012f))
    var textSize by mutableFloatStateOf(0.035f)
    var markKind by mutableStateOf(MarkKind.Highlight)
    var shapeKind by mutableStateOf(ShapeKind.Rect)
    var imageWidth by mutableFloatStateOf(0.30f)
    var pendingImageId by mutableStateOf<Int?>(null)
    var textRequest by mutableStateOf<TextRequest?>(null)

    private val history = mutableStateListOf<List<Ann>>(emptyList())
    private var index by mutableIntStateOf(0)
    private var savedIndex by mutableIntStateOf(0)

    val anns: List<Ann> get() = history[index]
    val canUndo: Boolean get() = index > 0
    val canRedo: Boolean get() = index < history.size - 1
    val dirty: Boolean get() = index != savedIndex

    fun commit(next: List<Ann>) {
        while (history.size - 1 > index) history.removeAt(history.size - 1)
        history.add(next)
        index = history.size - 1
    }

    fun add(a: Ann) = commit(anns + a)
    fun undo() { if (canUndo) index-- }
    fun redo() { if (canRedo) index++ }
    fun markSaved() { savedIndex = index }

    private val raster = HashMap<Ann, Bitmap>()
    fun rasterOf(a: Ann): Bitmap? = when (a) {
        is TextAnn -> raster.getOrPut(a) { AnnRaster.textBitmap(a.text, a.sizeN, a.color) }
        is NoteAnn -> raster.getOrPut(a) { AnnRaster.noteBitmap(a.text) }
        is ImageAnn -> images[a.imageId]
        else -> null
    }
}

val EditColors = listOf(0xFFE53935, 0xFFFB8C00, 0xFFFDD835, 0xFF43A047, 0xFF1E88E5, 0xFF8E24AA, 0xFF000000, 0xFFFFFFFF).map { it.toInt() }

private fun Offset.norm(w: Float, h: Float) = P((x / w).coerceIn(0f, 1f), (y / h).coerceIn(0f, 1f))

/** Draws the page's annotations and handles drawing gestures for the active tool. [pageIndex] selects its annotations. */
@Composable
fun EditorOverlay(editor: EditorState, pageIndex: Int, interactive: Boolean, modifier: Modifier = Modifier) {
    var live by remember { mutableStateOf<List<P>>(emptyList()) }
    var dragA by remember { mutableStateOf<P?>(null) }
    var dragB by remember { mutableStateOf<P?>(null) }
    val tool = if (interactive) editor.tool else Tool.Hand

    val gesture: Modifier = when (tool) {
        Tool.Hand -> Modifier
        Tool.Pen, Tool.Highlighter -> Modifier.pointerInput(tool, editor.color, editor.penWidth) {
            detectDragGestures(
                onDragStart = { o -> live = listOf(o.norm(size.width.toFloat(), size.height.toFloat())) },
                onDrag = { c, _ -> live = live + c.position.norm(size.width.toFloat(), size.height.toFloat()) },
                onDragEnd = {
                    if (live.size >= 2) {
                        val hl = tool == Tool.Highlighter
                        editor.add(InkAnn(pageIndex, live, editor.color, if (hl) editor.penWidth * 4f else editor.penWidth, if (hl) 0.38f else 1f))
                    }
                    live = emptyList()
                },
                onDragCancel = { live = emptyList() },
            )
        }
        Tool.Mark, Tool.Shape -> Modifier.pointerInput(tool, editor.markKind, editor.shapeKind, editor.color, editor.penWidth) {
            detectDragGestures(
                onDragStart = { o -> val p = o.norm(size.width.toFloat(), size.height.toFloat()); dragA = p; dragB = p },
                onDrag = { c, _ -> dragB = c.position.norm(size.width.toFloat(), size.height.toFloat()) },
                onDragEnd = {
                    val a = dragA; val b = dragB
                    if (a != null && b != null && (abs(a.x - b.x) > 0.005f || abs(a.y - b.y) > 0.003f)) {
                        if (tool == Tool.Mark) {
                            val color = if (editor.markKind == MarkKind.Highlight) 0xFFFFEB3B.toInt() else editor.color
                            editor.add(MarkAnn(pageIndex, editor.markKind, min(a.x, b.x), min(a.y, b.y), max(a.x, b.x), max(a.y, b.y), color))
                        } else editor.add(ShapeAnn(pageIndex, editor.shapeKind, a, b, editor.color, max(editor.penWidth, 0.003f)))
                    }
                    dragA = null; dragB = null
                },
                onDragCancel = { dragA = null; dragB = null },
            )
        }
        Tool.Eraser -> Modifier.pointerInput(tool) {
            fun hit(o: Offset) {
                val p = o.norm(size.width.toFloat(), size.height.toFloat())
                val victims = editor.anns.filter { it.page == pageIndex && hits(it, p, size.width.toFloat(), size.height.toFloat(), editor) }
                if (victims.isNotEmpty()) editor.commit(editor.anns - victims.toSet())
            }
            detectDragGestures(onDragStart = { hit(it) }, onDrag = { c, _ -> hit(c.position) })
        }.pointerInput("eraser-tap") {
            detectTapGestures { o ->
                val p = o.norm(size.width.toFloat(), size.height.toFloat())
                val victims = editor.anns.filter { it.page == pageIndex && hits(it, p, size.width.toFloat(), size.height.toFloat(), editor) }
                if (victims.isNotEmpty()) editor.commit(editor.anns - victims.toSet())
            }
        }
        Tool.Text, Tool.Note -> Modifier.pointerInput(tool) {
            detectTapGestures { o ->
                val p = o.norm(size.width.toFloat(), size.height.toFloat())
                editor.textRequest = TextRequest(pageIndex, p.x, p.y, tool == Tool.Note)
            }
        }
        Tool.Signature, Tool.Image -> Modifier.pointerInput(tool, editor.pendingImageId, editor.imageWidth) {
            detectTapGestures { o ->
                val id = editor.pendingImageId ?: return@detectTapGestures
                val p = o.norm(size.width.toFloat(), size.height.toFloat())
                editor.add(ImageAnn(pageIndex, id, p.x, p.y, editor.imageWidth))
            }
        }
    }

    Canvas(modifier.fillMaxSize().then(gesture)) {
        val w = size.width; val h = size.height
        for (a in editor.anns) if (a.page == pageIndex) drawAnn(a, w, h, editor)
        if (live.size >= 2) {
            val hl = tool == Tool.Highlighter
            drawInk(live, Color(editor.color), (if (hl) editor.penWidth * 4f else editor.penWidth) * w, if (hl) 0.38f else 1f, w, h)
        }
        val a = dragA; val b = dragB
        if (a != null && b != null) {
            if (tool == Tool.Mark) {
                val c = if (editor.markKind == MarkKind.Highlight) Color(0xFFFFEB3B) else Color(editor.color)
                drawMark(MarkAnn(pageIndex, editor.markKind, min(a.x, b.x), min(a.y, b.y), max(a.x, b.x), max(a.y, b.y), editor.color), w, h, c)
            } else drawShape(ShapeAnn(pageIndex, editor.shapeKind, a, b, editor.color, max(editor.penWidth, 0.003f)), w, h)
        }
    }
}

private fun topLeft(a: Ann): Pair<Float, Float> = when (a) {
    is TextAnn -> a.x to a.y
    is NoteAnn -> a.x to a.y
    else -> 0f to 0f
}

private fun widthN(a: Ann, bmp: Bitmap): Float =
    if (a is NoteAnn) AnnRaster.NOTE_W_N else bmp.width / AnnRaster.REF_WIDTH

private fun hits(a: Ann, p: P, w: Float, h: Float, editor: EditorState): Boolean {
    val r = 0.025f // eraser radius, as a fraction of page width
    fun d(q: P) = hypot((q.x - p.x) * w, (q.y - p.y) * h) / w
    return when (a) {
        is InkAnn -> a.points.any { d(it) < r + a.widthN }
        is MarkAnn -> p.x in (a.l - 0.01f)..(a.r + 0.01f) && p.y in (a.t - 0.01f)..(a.b + 0.01f)
        is ShapeAnn -> {
            val l = min(a.a.x, a.b.x); val rr = max(a.a.x, a.b.x); val t = min(a.a.y, a.b.y); val b = max(a.a.y, a.b.y)
            p.x in (l - 0.02f)..(rr + 0.02f) && p.y in (t - 0.02f)..(b + 0.02f)
        }
        is TextAnn, is NoteAnn -> editor.rasterOf(a)?.let { bmp ->
            val (x, y) = topLeft(a)
            val wn = widthN(a, bmp)
            val hn = bmp.height / AnnRaster.REF_WIDTH * w / h
            p.x in x..(x + wn) && p.y in y..(y + hn)
        } ?: false
        is ImageAnn -> editor.rasterOf(a)?.let { bmp ->
            val hn = a.wN * bmp.height / bmp.width * w / h
            abs(p.x - a.cx) <= a.wN / 2 && abs(p.y - a.cy) <= hn / 2
        } ?: false
    }
}

fun DrawScope.drawAnn(a: Ann, w: Float, h: Float, editor: EditorState) {
    when (a) {
        is InkAnn -> drawInk(a.points, Color(a.color), a.widthN * w, a.alpha, w, h)
        is MarkAnn -> drawMark(a, w, h, Color(a.color))
        is ShapeAnn -> drawShape(a, w, h)
        is TextAnn, is NoteAnn -> {
            val bmp = editor.rasterOf(a) ?: return
            val (x, y) = topLeft(a)
            val dw = widthN(a, bmp) * w
            val dh = dw * bmp.height / bmp.width
            drawImage(bmp.asImageBitmap(), IntOffset.Zero, IntSize(bmp.width, bmp.height), IntOffset((x * w).toInt(), (y * h).toInt()), IntSize(dw.toInt().coerceAtLeast(1), dh.toInt().coerceAtLeast(1)))
        }
        is ImageAnn -> {
            val bmp = editor.rasterOf(a) ?: return
            val dw = a.wN * w
            val dh = dw * bmp.height / bmp.width
            drawImage(bmp.asImageBitmap(), IntOffset.Zero, IntSize(bmp.width, bmp.height), IntOffset((a.cx * w - dw / 2).toInt(), (a.cy * h - dh / 2).toInt()), IntSize(dw.toInt().coerceAtLeast(1), dh.toInt().coerceAtLeast(1)))
        }
    }
}

private fun DrawScope.drawInk(points: List<P>, color: Color, widthPx: Float, alpha: Float, w: Float, h: Float) {
    if (points.isEmpty()) return
    val path = Path()
    path.moveTo(points[0].x * w, points[0].y * h)
    for (i in 1 until points.size) path.lineTo(points[i].x * w, points[i].y * h)
    drawPath(path, color.copy(alpha = alpha), style = Stroke(width = max(1f, widthPx), cap = StrokeCap.Round, join = StrokeJoin.Round))
}

private fun DrawScope.drawMark(a: MarkAnn, w: Float, h: Float, color: Color) {
    val l = a.l * w; val t = a.t * h; val r = a.r * w; val b = a.b * h
    when (a.kind) {
        MarkKind.Highlight -> drawRect(color.copy(alpha = 0.38f), Offset(l, t), Size(r - l, b - t))
        MarkKind.Underline -> drawLine(color, Offset(l, b), Offset(r, b), strokeWidth = max(1.5f, 0.0028f * w), cap = StrokeCap.Round)
        MarkKind.Strike -> drawLine(color, Offset(l, (t + b) / 2), Offset(r, (t + b) / 2), strokeWidth = max(1.5f, 0.0028f * w), cap = StrokeCap.Round)
    }
}

private fun DrawScope.drawShape(a: ShapeAnn, w: Float, h: Float) {
    val c = Color(a.color)
    val sw = max(1.5f, a.widthN * w)
    val x1 = min(a.a.x, a.b.x) * w; val x2 = max(a.a.x, a.b.x) * w
    val y1 = min(a.a.y, a.b.y) * h; val y2 = max(a.a.y, a.b.y) * h
    val stroke = Stroke(width = sw, cap = StrokeCap.Round, join = StrokeJoin.Round)
    when (a.kind) {
        ShapeKind.Rect -> drawRect(c, Offset(x1, y1), Size(x2 - x1, y2 - y1), style = stroke)
        ShapeKind.Ellipse -> drawOval(c, Offset(x1, y1), Size(x2 - x1, y2 - y1), style = stroke)
        ShapeKind.Line, ShapeKind.Arrow -> {
            val s = Offset(a.a.x * w, a.a.y * h); val e = Offset(a.b.x * w, a.b.y * h)
            drawLine(c, s, e, strokeWidth = sw, cap = StrokeCap.Round)
            if (a.kind == ShapeKind.Arrow) {
                val ang = atan2(e.y - s.y, e.x - s.x)
                val len = max(14f, sw * 5f)
                for (side in listOf(-1, 1)) {
                    val ha = ang + Math.PI.toFloat() + side * 0.5f
                    drawLine(c, e, Offset(e.x + cos(ha) * len, e.y + sin(ha) * len), strokeWidth = sw, cap = StrokeCap.Round)
                }
            }
        }
    }
}
