package com.harsh.pdf.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.ImageDecoder
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor
import com.tom_roush.pdfbox.io.MemoryUsageSetting
import com.tom_roush.pdfbox.multipdf.PDFMergerUtility
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle
import com.tom_roush.pdfbox.pdmodel.encryption.AccessPermission
import com.tom_roush.pdfbox.pdmodel.encryption.InvalidPasswordException
import com.tom_roush.pdfbox.pdmodel.encryption.StandardProtectionPolicy
import com.tom_roush.pdfbox.pdmodel.font.PDType1Font
import com.tom_roush.pdfbox.pdmodel.graphics.image.JPEGFactory
import com.tom_roush.pdfbox.pdmodel.graphics.image.LosslessFactory
import com.tom_roush.pdfbox.pdmodel.graphics.image.PDImageXObject
import com.tom_roush.pdfbox.pdmodel.graphics.state.PDExtendedGraphicsState
import com.tom_roush.pdfbox.text.PDFTextStripper
import com.tom_roush.pdfbox.util.Matrix
import java.io.File
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/** One entry of a page-editing session: keep source page [src], rotated by [rotate] degrees (multiple of 90). */
data class PageEdit(val src: Int, val rotate: Int)

data class SearchHit(val page: Int, val snippet: String)

enum class NumberPos(val label: String) {
    BottomCenter("Bottom centre"), BottomRight("Bottom right"), BottomLeft("Bottom left"),
    TopCenter("Top centre"), TopRight("Top right"), TopLeft("Top left")
}

/** All PDF-structure operations. Everything here is blocking: call from Dispatchers.IO. Output is always a NEW file. */
object PdfOps {

    private fun load(file: File, password: String? = null): PDDocument =
        PDDocument.load(file, password ?: "", MemoryUsageSetting.setupTempFileOnly())

    fun friendly(e: Throwable): String = when (e) {
        is InvalidPasswordException -> "This PDF is password protected. Unlock it first (Tools → Unlock PDF)."
        is OutOfMemoryError -> "Not enough memory for this file."
        else -> e.message?.takeIf { it.isNotBlank() } ?: "The operation failed."
    }

    // ---------------------------------------------------------------- basic structure

    fun pageCount(file: File, password: String? = null): Int = load(file, password).use { it.numberOfPages }

    fun merge(inputs: List<File>, out: File) {
        val merger = PDFMergerUtility()
        merger.destinationFileName = out.absolutePath
        inputs.forEach { merger.addSource(it) }
        merger.mergeDocuments(MemoryUsageSetting.setupTempFileOnly())
    }

    /** Keeps only [keep] (0-based, in source order) and writes the result. */
    fun extract(input: File, keep: Set<Int>, out: File) {
        load(input).use { doc ->
            for (i in doc.numberOfPages - 1 downTo 0) if (i !in keep) doc.removePage(i)
            require(doc.numberOfPages > 0) { "No pages selected." }
            doc.save(out)
        }
    }

    /** Split into one file per range (1-based, inclusive). Returns the created files. */
    fun split(context: Context, input: File, ranges: List<IntRange>): List<File> {
        val base = input.name.removeSuffix(".pdf").removeSuffix(".PDF")
        val parent = input.parentFile?.takeIf { it.canWrite() && PdfScanner.hasAllFilesAccess() } ?: FileOps.defaultOutputDir(context)
        var folder = File(parent, "${base}_split")
        var n = 2
        while (folder.exists()) { folder = File(parent, "${base}_split ($n)"); n++ }
        folder.mkdirs()
        val files = ArrayList<File>()
        for (r in ranges) {
            val out = FileOps.uniqueFile(folder, "${base}_${r.first}-${r.last}", "pdf")
            extract(input, r.map { it - 1 }.toSet(), out)
            files.add(out)
        }
        return files
    }

    fun rebuild(input: File, edits: List<PageEdit>, out: File) {
        require(edits.isNotEmpty()) { "No pages left." }
        load(input).use { doc ->
            val pages = (0 until doc.numberOfPages).map { doc.getPage(it) }
            // Materialise inherited attributes so pages survive being re-parented.
            pages.forEach { p ->
                p.mediaBox = p.mediaBox
                p.cropBox = p.cropBox
                p.resources?.let { r -> p.resources = r }
                p.rotation = p.rotation
            }
            while (doc.numberOfPages > 0) doc.removePage(0)
            edits.forEach { e ->
                val p = pages[e.src]
                if (e.rotate != 0) p.rotation = (((p.rotation + e.rotate) % 360) + 360) % 360
                doc.addPage(p)
            }
            doc.save(out)
        }
    }

    // ---------------------------------------------------------------- security

    fun protect(input: File, password: String, out: File) {
        load(input).use { doc ->
            val policy = StandardProtectionPolicy(password + "_owner_" + System.nanoTime(), password, AccessPermission())
            policy.encryptionKeyLength = 128
            policy.isPreferAES = true
            doc.protect(policy)
            doc.save(out)
        }
    }

    /** Needs the user's password (or none, for files that only restrict editing). No password cracking. */
    fun unlock(input: File, password: String, out: File) {
        load(input, password).use { doc ->
            doc.isAllSecurityToBeRemoved = true
            doc.save(out)
        }
    }

    // ---------------------------------------------------------------- stamping

    private class Geo(page: PDPage) {
        val box: PDRectangle = page.cropBox
        val ox = box.lowerLeftX
        val oy = box.lowerLeftY
        val w = box.width
        val h = box.height
        val rot = (((page.rotation % 360) + 360) % 360)
        val dispW = if (rot == 90 || rot == 270) h else w
        val dispH = if (rot == 90 || rot == 270) w else h
        fun x(u: Float, v: Float): Float = when (rot) { 90 -> ox + v * w; 180 -> ox + w - u * w; 270 -> ox + w - v * w; else -> ox + u * w }
        fun y(u: Float, v: Float): Float = when (rot) { 90 -> oy + u * h; 180 -> oy + v * h; 270 -> oy + h - u * h; else -> oy + h - v * h }
    }

    fun watermark(input: File, text: String, opacity: Float, color: Int, diagonal: Boolean, out: File) {
        load(input).use { doc ->
            val bmp = AnnRaster.textBitmap(text, 0.10f, color)
            val img = LosslessFactory.createFromImage(doc, bmp)
            for (page in doc.pages) {
                val g = Geo(page)
                val wPt = g.dispW * min(0.85f, bmp.width / AnnRaster.REF_WIDTH * (if (diagonal) 1.3f else 1.0f))
                val hPt = wPt * bmp.height / bmp.width
                val px = g.x(0.5f, 0.5f)
                val py = g.y(0.5f, 0.5f)
                val angle = Math.toRadians(((if (diagonal) 45 else 0) + g.rot).toDouble())
                PDPageContentStream(doc, page, PDPageContentStream.AppendMode.APPEND, true, true).use { cs ->
                    cs.setGraphicsStateParameters(PDExtendedGraphicsState().apply {
                        nonStrokingAlphaConstant = opacity; strokingAlphaConstant = opacity
                    })
                    cs.saveGraphicsState()
                    cs.transform(Matrix.getRotateInstance(angle, px, py))
                    cs.drawImage(img, -wPt / 2, -hPt / 2, wPt, hPt)
                    cs.restoreGraphicsState()
                }
            }
            doc.save(out)
        }
    }

    fun pageNumbers(input: File, pos: NumberPos, format: Int, startAt: Int, out: File) {
        load(input).use { doc ->
            val total = doc.numberOfPages
            val font = PDType1Font.HELVETICA
            val size = 11f
            for (i in 0 until total) {
                val page = doc.getPage(i)
                val g = Geo(page)
                val n = startAt + i
                val label = when (format) {
                    1 -> "Page $n"
                    2 -> "$n / ${startAt + total - 1}"
                    3 -> "Page $n of ${startAt + total - 1}"
                    else -> "$n"
                }
                val textW = font.getStringWidth(label) / 1000f * size
                val u = when (pos) { NumberPos.BottomCenter, NumberPos.TopCenter -> 0.5f; NumberPos.BottomRight, NumberPos.TopRight -> 0.93f; else -> 0.07f }
                val v = when (pos) { NumberPos.TopCenter, NumberPos.TopRight, NumberPos.TopLeft -> 0.035f; else -> 0.965f }
                val px = g.x(u, v)
                val py = g.y(u, v)
                val shift = when (pos) { NumberPos.BottomCenter, NumberPos.TopCenter -> -textW / 2; NumberPos.BottomRight, NumberPos.TopRight -> -textW; else -> 0f }
                PDPageContentStream(doc, page, PDPageContentStream.AppendMode.APPEND, true, true).use { cs ->
                    cs.setNonStrokingColor(60, 60, 60)
                    cs.beginText()
                    cs.setFont(font, size)
                    cs.setTextMatrix(Matrix.getRotateInstance(Math.toRadians(g.rot.toDouble()), px, py))
                    cs.newLineAtOffset(shift, 0f)
                    cs.showText(label)
                    cs.endText()
                }
            }
            doc.save(out)
        }
    }

    // ---------------------------------------------------------------- image based tools

    /** Re-renders every page as a JPEG page. Smaller files, but text is no longer selectable/searchable. */
    fun compress(input: File, out: File, targetWidthPx: Int, jpegQuality: Int, onProgress: (Int, Int) -> Unit) {
        ParcelFileDescriptor.open(input, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
            PdfRenderer(pfd).use { renderer ->
                PDDocument(MemoryUsageSetting.setupTempFileOnly()).use { doc ->
                    val n = renderer.pageCount
                    for (i in 0 until n) {
                        onProgress(i, n)
                        renderer.openPage(i).use { p ->
                            val wPt = p.width.toFloat()
                            val hPt = p.height.toFloat()
                            val px = min(targetWidthPx, (wPt * 4).toInt()).coerceAtLeast(200)
                            val bmp = Bitmap.createBitmap(px, (hPt * px / wPt).toInt().coerceAtLeast(1), Bitmap.Config.ARGB_8888)
                            bmp.eraseColor(Color.WHITE)
                            p.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_PRINT)
                            val page = PDPage(PDRectangle(wPt, hPt))
                            doc.addPage(page)
                            val img = JPEGFactory.createFromImage(doc, bmp, jpegQuality / 100f)
                            PDPageContentStream(doc, page).use { cs -> cs.drawImage(img, 0f, 0f, wPt, hPt) }
                            bmp.recycle()
                        }
                    }
                    onProgress(n, n)
                    doc.save(out)
                }
            }
        }
    }

    /**
     * Renders pages (0-based) as JPG files at [widthPx] wide into [outDir]. Uses the system PdfRenderer, so the
     * result matches what the viewer shows. Returns the created files.
     */
    fun exportJpgs(
        input: File, pages: List<Int>, widthPx: Int, jpegQuality: Int, outDir: File, baseName: String,
        onProgress: (Int, Int) -> Unit,
    ): List<File> {
        val out = ArrayList<File>()
        outDir.mkdirs()
        ParcelFileDescriptor.open(input, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
            PdfRenderer(pfd).use { renderer ->
                val digits = renderer.pageCount.toString().length.coerceAtLeast(2)
                pages.forEachIndexed { i, p ->
                    onProgress(i, pages.size)
                    require(p in 0 until renderer.pageCount) { "Page ${p + 1} does not exist." }
                    renderer.openPage(p).use { page ->
                        var w = widthPx
                        var h = (page.height.toFloat() * w / page.width).toInt().coerceAtLeast(1)
                        if (h > 7000) { w = (w * 7000f / h).toInt().coerceAtLeast(1); h = 7000 }
                        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                        bmp.eraseColor(Color.WHITE)
                        page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_PRINT)
                        val f = FileOps.uniqueFile(outDir, "${baseName}_page_${(p + 1).toString().padStart(digits, '0')}", "jpg")
                        java.io.FileOutputStream(f).use { bmp.compress(Bitmap.CompressFormat.JPEG, jpegQuality, it) }
                        bmp.recycle()
                        out.add(f)
                    }
                }
                onProgress(pages.size, pages.size)
            }
        }
        return out
    }

    fun imagesToPdf(context: Context, uris: List<Uri>, out: File, onProgress: (Int, Int) -> Unit) {
        PDDocument(MemoryUsageSetting.setupTempFileOnly()).use { doc ->
            uris.forEachIndexed { i, uri ->
                onProgress(i, uris.size)
                val src = ImageDecoder.createSource(context.contentResolver, uri)
                val bmp = ImageDecoder.decodeBitmap(src) { decoder, info, _ ->
                    decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                    val longest = max(info.size.width, info.size.height)
                    if (longest > 2600) {
                        val s = 2600f / longest
                        decoder.setTargetSize((info.size.width * s).toInt().coerceAtLeast(1), (info.size.height * s).toInt().coerceAtLeast(1))
                    }
                }
                val wPt = 595f
                val hPt = wPt * bmp.height / bmp.width
                val page = PDPage(PDRectangle(wPt, hPt))
                doc.addPage(page)
                val flat = if (bmp.hasAlpha()) {
                    Bitmap.createBitmap(bmp.width, bmp.height, Bitmap.Config.ARGB_8888).also {
                        it.eraseColor(Color.WHITE); android.graphics.Canvas(it).drawBitmap(bmp, 0f, 0f, null)
                    }
                } else bmp
                val img = JPEGFactory.createFromImage(doc, flat, 0.9f)
                PDPageContentStream(doc, page).use { cs -> cs.drawImage(img, 0f, 0f, wPt, hPt) }
                if (flat !== bmp) flat.recycle()
                bmp.recycle()
            }
            onProgress(uris.size, uris.size)
            doc.save(out)
        }
    }

    // ---------------------------------------------------------------- metadata & text search

    fun metadata(file: File): String = try {
        PDDocument.load(file).use { doc ->
            val i = doc.documentInformation
            listOfNotNull(i.title, i.author, i.subject, i.keywords).joinToString(" ")
        }
    } catch (_: Throwable) { "" }

    /** Human-readable document info for the details sheet. */
    fun details(file: File): List<Pair<String, String>> = try {
        load(file).use { doc ->
            val i = doc.documentInformation
            buildList {
                add("Pages" to doc.numberOfPages.toString())
                add("PDF version" to doc.version.toString())
                fun put(label: String, v: String?) { if (!v.isNullOrBlank()) add(label to v) }
                put("Title", i.title); put("Author", i.author); put("Subject", i.subject)
                put("Keywords", i.keywords); put("Creator", i.creator); put("Producer", i.producer)
            }
        }
    } catch (_: InvalidPasswordException) {
        listOf("Protection" to "Password protected")
    } catch (e: Throwable) {
        listOf("Status" to "Could not read this PDF (it may be damaged)")
    }

    fun searchText(file: File, query: String, limit: Int, isActive: () -> Boolean, onProgress: (Int, Int) -> Unit): List<SearchHit> {
        val hits = ArrayList<SearchHit>()
        val q = query.trim()
        if (q.isEmpty()) return hits
        load(file).use { doc ->
            val n = doc.numberOfPages
            val stripper = PDFTextStripper()
            for (p in 1..n) {
                if (!isActive() || hits.size >= limit) break
                onProgress(p, n)
                stripper.startPage = p
                stripper.endPage = p
                val text = try { stripper.getText(doc) } catch (_: Exception) { "" }
                var from = 0
                var perPage = 0
                while (perPage < 3) {
                    val idx = text.indexOf(q, from, ignoreCase = true)
                    if (idx < 0) break
                    val s = max(0, idx - 36)
                    val e = min(text.length, idx + q.length + 60)
                    hits.add(SearchHit(p - 1, text.substring(s, e).replace(Regex("\\s+"), " ").trim()))
                    perPage++
                    from = idx + q.length
                }
            }
        }
        return hits
    }

    // ---------------------------------------------------------------- annotation burn-in

    private const val K = 0.5522847498f

    /** Burns annotations into a copy of [input]. The original is never modified. */
    fun flatten(input: File, anns: List<Ann>, images: Map<Int, Bitmap>, out: File) {
        load(input).use { doc ->
            val byPage = anns.groupBy { it.page }
            for ((pageIndex, list) in byPage) {
                if (pageIndex !in 0 until doc.numberOfPages) continue
                val page = doc.getPage(pageIndex)
                val g = Geo(page)
                // Raster annotations first (needs the document, not the content stream).
                val rasters = HashMap<Ann, PDImageXObject>()
                list.forEach { a ->
                    when (a) {
                        is TextAnn -> rasters[a] = LosslessFactory.createFromImage(doc, AnnRaster.textBitmap(a.text, a.sizeN, a.color))
                        is NoteAnn -> rasters[a] = LosslessFactory.createFromImage(doc, AnnRaster.noteBitmap(a.text))
                        is ImageAnn -> images[a.imageId]?.let { rasters[a] = LosslessFactory.createFromImage(doc, it) }
                        else -> {}
                    }
                }
                PDPageContentStream(doc, page, PDPageContentStream.AppendMode.APPEND, true, true).use { cs ->
                    for (a in list) {
                        when (a) {
                            is InkAnn -> drawInk(cs, g, a)
                            is MarkAnn -> drawMark(cs, g, a)
                            is ShapeAnn -> drawShape(cs, g, a)
                            is TextAnn -> rasters[a]?.let { drawRaster(cs, g, it, a.x, a.y, true, it.width / AnnRaster.REF_WIDTH) }
                            is NoteAnn -> rasters[a]?.let { drawRaster(cs, g, it, a.x, a.y, true, AnnRaster.NOTE_W_N) }
                            is ImageAnn -> rasters[a]?.let { drawRaster(cs, g, it, a.cx, a.cy, false, a.wN) }
                        }
                    }
                }
            }
            doc.save(out)
        }
    }

    private fun alpha(cs: PDPageContentStream, a: Float) {
        cs.setGraphicsStateParameters(PDExtendedGraphicsState().apply { strokingAlphaConstant = a; nonStrokingAlphaConstant = a })
    }

    private fun stroke(cs: PDPageContentStream, color: Int) =
        cs.setStrokingColor(Color.red(color), Color.green(color), Color.blue(color))

    private fun fill(cs: PDPageContentStream, color: Int) =
        cs.setNonStrokingColor(Color.red(color), Color.green(color), Color.blue(color))

    private fun drawInk(cs: PDPageContentStream, g: Geo, a: InkAnn) {
        if (a.points.isEmpty()) return
        cs.saveGraphicsState()
        alpha(cs, a.alpha)
        stroke(cs, a.color)
        cs.setLineWidth(max(0.3f, a.widthN * g.dispW))
        cs.setLineCapStyle(1); cs.setLineJoinStyle(1)
        val first = a.points.first()
        if (a.points.size == 1) {
            // a dot
            cs.moveTo(g.x(first.x, first.y), g.y(first.x, first.y))
            cs.lineTo(g.x(first.x, first.y) + 0.01f, g.y(first.x, first.y))
        } else {
            cs.moveTo(g.x(first.x, first.y), g.y(first.x, first.y))
            for (i in 1 until a.points.size) { val p = a.points[i]; cs.lineTo(g.x(p.x, p.y), g.y(p.x, p.y)) }
        }
        cs.stroke()
        cs.restoreGraphicsState()
    }

    private fun drawMark(cs: PDPageContentStream, g: Geo, a: MarkAnn) {
        cs.saveGraphicsState()
        when (a.kind) {
            MarkKind.Highlight -> {
                alpha(cs, 0.38f); fill(cs, a.color)
                cs.moveTo(g.x(a.l, a.t), g.y(a.l, a.t)); cs.lineTo(g.x(a.r, a.t), g.y(a.r, a.t))
                cs.lineTo(g.x(a.r, a.b), g.y(a.r, a.b)); cs.lineTo(g.x(a.l, a.b), g.y(a.l, a.b))
                cs.closePath(); cs.fill()
            }
            else -> {
                stroke(cs, a.color); cs.setLineWidth(max(0.6f, 0.0028f * g.dispW)); cs.setLineCapStyle(1)
                val v = if (a.kind == MarkKind.Underline) a.b else (a.t + a.b) / 2f
                cs.moveTo(g.x(a.l, v), g.y(a.l, v)); cs.lineTo(g.x(a.r, v), g.y(a.r, v)); cs.stroke()
            }
        }
        cs.restoreGraphicsState()
    }

    private fun drawShape(cs: PDPageContentStream, g: Geo, a: ShapeAnn) {
        cs.saveGraphicsState()
        stroke(cs, a.color)
        cs.setLineWidth(max(0.4f, a.widthN * g.dispW))
        cs.setLineCapStyle(1); cs.setLineJoinStyle(1)
        val x1 = min(a.a.x, a.b.x); val x2 = max(a.a.x, a.b.x)
        val y1 = min(a.a.y, a.b.y); val y2 = max(a.a.y, a.b.y)
        when (a.kind) {
            ShapeKind.Rect -> {
                cs.moveTo(g.x(x1, y1), g.y(x1, y1)); cs.lineTo(g.x(x2, y1), g.y(x2, y1))
                cs.lineTo(g.x(x2, y2), g.y(x2, y2)); cs.lineTo(g.x(x1, y2), g.y(x1, y2)); cs.closePath(); cs.stroke()
            }
            ShapeKind.Ellipse -> {
                val cx = (x1 + x2) / 2; val cy = (y1 + y2) / 2
                val rx = (x2 - x1) / 2; val ry = (y2 - y1) / 2
                fun mx(u: Float, v: Float) = g.x(u, v)
                fun my(u: Float, v: Float) = g.y(u, v)
                cs.moveTo(mx(cx + rx, cy), my(cx + rx, cy))
                cs.curveTo(mx(cx + rx, cy + K * ry), my(cx + rx, cy + K * ry), mx(cx + K * rx, cy + ry), my(cx + K * rx, cy + ry), mx(cx, cy + ry), my(cx, cy + ry))
                cs.curveTo(mx(cx - K * rx, cy + ry), my(cx - K * rx, cy + ry), mx(cx - rx, cy + K * ry), my(cx - rx, cy + K * ry), mx(cx - rx, cy), my(cx - rx, cy))
                cs.curveTo(mx(cx - rx, cy - K * ry), my(cx - rx, cy - K * ry), mx(cx - K * rx, cy - ry), my(cx - K * rx, cy - ry), mx(cx, cy - ry), my(cx, cy - ry))
                cs.curveTo(mx(cx + K * rx, cy - ry), my(cx + K * rx, cy - ry), mx(cx + rx, cy - K * ry), my(cx + rx, cy - K * ry), mx(cx + rx, cy), my(cx + rx, cy))
                cs.closePath(); cs.stroke()
            }
            ShapeKind.Line, ShapeKind.Arrow -> {
                cs.moveTo(g.x(a.a.x, a.a.y), g.y(a.a.x, a.a.y)); cs.lineTo(g.x(a.b.x, a.b.y), g.y(a.b.x, a.b.y)); cs.stroke()
                if (a.kind == ShapeKind.Arrow) {
                    // arrow head computed in displayed point space, then mapped back
                    val dx = (a.b.x - a.a.x) * g.dispW
                    val dy = (a.b.y - a.a.y) * g.dispH
                    val ang = atan2(dy, dx)
                    val len = max(8f, a.widthN * g.dispW * 5f)
                    for (s in listOf(-1, 1)) {
                        val ha = ang + Math.PI.toFloat() + s * 0.5f
                        val ex = a.b.x + cos(ha) * len / g.dispW
                        val ey = a.b.y + sin(ha) * len / g.dispH
                        cs.moveTo(g.x(a.b.x, a.b.y), g.y(a.b.x, a.b.y)); cs.lineTo(g.x(ex, ey), g.y(ex, ey)); cs.stroke()
                    }
                }
            }
        }
        cs.restoreGraphicsState()
    }

    /**
     * Draws a rasterised annotation upright in the displayed page orientation.
     * [topLeft] anchors (x, y) at the bitmap's top-left corner; otherwise (x, y) is its centre. [wN] is width / page width.
     */
    private fun drawRaster(
        cs: PDPageContentStream, g: Geo, img: PDImageXObject, x: Float, y: Float, topLeft: Boolean, wN: Float,
    ) {
        val wPt = wN * g.dispW
        val hPt = wPt * img.height / img.width
        val cuPt = if (topLeft) x * g.dispW + wPt / 2 else x * g.dispW
        val cvPt = if (topLeft) y * g.dispH + hPt / 2 else y * g.dispH
        val px = g.x(cuPt / g.dispW, cvPt / g.dispH)
        val py = g.y(cuPt / g.dispW, cvPt / g.dispH)
        cs.saveGraphicsState()
        cs.transform(Matrix.getRotateInstance(Math.toRadians(g.rot.toDouble()), px, py))
        cs.drawImage(img, -wPt / 2, -hPt / 2, wPt, hPt)
        cs.restoreGraphicsState()
    }
}
