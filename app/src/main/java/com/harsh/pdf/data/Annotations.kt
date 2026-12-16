package com.harsh.pdf.data

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min

/**
 * Annotations are stored in coordinates normalised to the *displayed* page (0..1, origin top-left), and sizes
 * relative to the displayed page width, so the exact same data is drawn on screen and burned into the saved PDF.
 */
data class P(val x: Float, val y: Float)

enum class MarkKind { Highlight, Underline, Strike }
enum class ShapeKind { Rect, Ellipse, Line, Arrow }

sealed interface Ann { val page: Int }

data class InkAnn(
    override val page: Int, val points: List<P>, val color: Int, val widthN: Float, val alpha: Float,
) : Ann

data class MarkAnn(
    override val page: Int, val kind: MarkKind, val l: Float, val t: Float, val r: Float, val b: Float, val color: Int,
) : Ann

data class ShapeAnn(
    override val page: Int, val kind: ShapeKind, val a: P, val b: P, val color: Int, val widthN: Float,
) : Ann

/** Free text. (x, y) is the top-left corner; [sizeN] is the font height relative to page width. */
data class TextAnn(
    override val page: Int, val text: String, val x: Float, val y: Float, val sizeN: Float, val color: Int,
) : Ann

/** Sticky note: yellow card with text; (x, y) is the top-left corner. */
data class NoteAnn(
    override val page: Int, val text: String, val x: Float, val y: Float,
) : Ann

/** Image or signature, centred at (cx, cy); [wN] is its width relative to page width. */
data class ImageAnn(
    override val page: Int, val imageId: Int, val cx: Float, val cy: Float, val wN: Float,
) : Ann

/** Bitmaps referenced by [ImageAnn]. */
class ImageRegistry {
    private val map = HashMap<Int, Bitmap>()
    private var next = 1
    fun put(bmp: Bitmap): Int { val id = next++; map[id] = bmp; return id }
    operator fun get(id: Int): Bitmap? = map[id]
    fun snapshot(): Map<Int, Bitmap> = HashMap(map)
}

object AnnRaster {
    /** Reference page width (px) that text/notes are rasterised against. */
    const val REF_WIDTH = 1600f

    fun textBitmap(text: String, sizeN: Float, color: Int): Bitmap {
        val paint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            this.color = color
            textSize = max(8f, sizeN * REF_WIDTH)
        }
        val lines = text.split('\n')
        val widest = lines.maxOf { Layout.getDesiredWidth(it.ifEmpty { " " }, paint) }
        val w = min(ceil(widest).toInt() + 4, (REF_WIDTH * 0.9f).toInt()).coerceAtLeast(8)
        val layout = StaticLayout.Builder.obtain(text, 0, text.length, paint, w).build()
        val bmp = Bitmap.createBitmap(w, layout.height.coerceAtLeast(8), Bitmap.Config.ARGB_8888)
        layout.draw(Canvas(bmp))
        return bmp
    }

    /** Width of the note card relative to page width. */
    const val NOTE_W_N = 0.34f

    fun noteBitmap(text: String): Bitmap {
        val w = (REF_WIDTH * NOTE_W_N).toInt()
        val pad = 22f
        val paint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#3A2E00"); textSize = 34f }
        val layout = StaticLayout.Builder.obtain(text, 0, text.length, paint, (w - 2 * pad).toInt()).build()
        val h = (layout.height + 2 * pad + 34f).toInt().coerceAtLeast(110)
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val bg = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#FFE066") }
        c.drawRoundRect(RectF(0f, 0f, w.toFloat(), h.toFloat()), 18f, 18f, bg)
        val bar = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#F2C200") }
        c.drawRoundRect(RectF(0f, 0f, w.toFloat(), 30f), 18f, 18f, bar)
        c.save(); c.translate(pad, pad + 24f); layout.draw(c); c.restore()
        return bmp
    }
}
