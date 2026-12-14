package com.midotheeng.stamp

import android.content.Context
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.os.Bundle
import android.os.CancellationSignal
import android.os.ParcelFileDescriptor
import android.print.PageRange
import android.print.PrintAttributes
import android.print.PrintDocumentAdapter
import android.print.PrintDocumentInfo
import android.print.PrintManager
import androidx.core.content.FileProvider
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream

/** Lays the book out on A4 pages, the same grid as the printable notebook. */
object PrintBook {
    private const val PW = 595   // A4 in points
    private const val PH = 842
    private const val MM = 72f / 25.4f
    private const val COLS = 3
    private const val ROWS = 4
    private val FW = 45 * MM
    private val FH = 50 * MM

    private val ink = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#2B2B2B") }
    private val soft = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#6F6F6F") }
    private val dot = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#9A9A9A") }
    private val img = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)

    fun make(ctx: Context, book: Book, only: Chapter? = null): File {
        val doc = PdfDocument()
        var pageNo = 0
        fun newPage(): PdfDocument.Page {
            pageNo++
            return doc.startPage(PdfDocument.PageInfo.Builder(PW, PH, pageNo).create())
        }

        // Cover
        newPage().also { p ->
            val c = p.canvas
            c.drawColor(Color.parseColor("#F7F4EE"))
            val f = RectF(PW / 2f - 40 * MM, 150f, PW / 2f + 40 * MM, 150f + 90 * MM)
            val first = book.chapters.firstNotNullOfOrNull { ch ->
                ch.stamps.keys.minOrNull()?.let { Store.stampFile(ctx, ch.id, it) }
            }
            val b = first?.let { Images.decodeFile(it, 1) }
            if (b != null) { c.drawBitmap(b, null, f, img); b.recycle() } else dotted(c, f, 4 * MM, 0.8f * MM)
            ink.textSize = 30f; ink.typeface = Typeface.DEFAULT_BOLD; ink.textAlign = Paint.Align.CENTER
            c.drawText(only?.name ?: book.title, PW / 2f, f.bottom + 70f, ink)
            soft.textSize = 13f; soft.typeface = Typeface.DEFAULT; soft.textAlign = Paint.Align.CENTER
            c.drawText("nature is my stationery store", PW / 2f, f.bottom + 95f, soft)
            soft.textSize = 10f
            val n = only?.stamps?.size ?: book.totalStamps()
            c.drawText("$n stamps", PW / 2f, PH - 60f, soft)
            doc.finishPage(p)
        }

        val chapters = if (only != null) listOf(only) else book.chapters
        val marginX = 15 * MM
        val top = 26 * MM
        val cellW = (PW - 2 * marginX) / COLS
        val cellH = (PH - top - 18 * MM) / ROWS
        for (ch in chapters) {
            val startNo = book.firstNumber(ch)
            val per = COLS * ROWS
            var k0 = 0
            while (k0 < ch.words.size) {
                val p = newPage()
                val c = p.canvas
                soft.textAlign = Paint.Align.LEFT; soft.textSize = 9f; soft.typeface = Typeface.DEFAULT
                c.drawText(ch.name, marginX, 14 * MM, soft)
                for (k in 0 until per) {
                    val slot = k0 + k
                    if (slot >= ch.words.size) break
                    val col = k % COLS
                    val row = k / COLS
                    val cx = marginX + col * cellW + cellW / 2
                    val fy = top + row * cellH + 8 * MM
                    val f = RectF(cx - FW / 2, fy, cx + FW / 2, fy + FH)
                    val bmp = if (ch.stamps.containsKey(slot))
                        Images.decodeFile(Store.stampFile(ctx, ch.id, slot), 2) else null
                    if (bmp != null) { c.drawBitmap(bmp, null, f, img); bmp.recycle() }
                    else dotted(c, f, 3.2f * MM, 0.55f * MM)
                    ink.textAlign = Paint.Align.RIGHT; ink.textSize = 13f; ink.typeface = Typeface.DEFAULT
                    c.drawText((startNo + slot).toString(), f.right, f.top - 3 * MM, ink)
                    soft.textAlign = Paint.Align.LEFT; soft.textSize = 11f
                    soft.typeface = Typeface.create(Typeface.DEFAULT, Typeface.ITALIC)
                    c.drawText(ch.words[slot], f.left, f.bottom + 6 * MM, soft)
                }
                dot.textAlign = Paint.Align.CENTER; dot.textSize = 7f
                c.drawText("— ${pageNo - 1} —", PW / 2f, PH - 9 * MM, dot)
                doc.finishPage(p)
                k0 += per
            }
        }

        val out = File(ctx.cacheDir, "Stamp book.pdf")
        FileOutputStream(out).use { doc.writeTo(it) }
        doc.close()
        return out
    }

    private fun dotted(c: Canvas, f: RectF, step: Float, r: Float) {
        val nx = Math.round(f.width() / step)
        val ny = Math.round(f.height() / step)
        for (i in 0..nx) {
            val x = f.left + f.width() * i / nx
            c.drawCircle(x, f.top, r, dot); c.drawCircle(x, f.bottom, r, dot)
        }
        for (j in 1 until ny) {
            val y = f.top + f.height() * j / ny
            c.drawCircle(f.left, y, r, dot); c.drawCircle(f.right, y, r, dot)
        }
    }

    fun print(ctx: Context, pdf: File, name: String) {
        val pm = ctx.getSystemService(Context.PRINT_SERVICE) as PrintManager
        val attrs = PrintAttributes.Builder().setMediaSize(PrintAttributes.MediaSize.ISO_A4).build()
        pm.print(name, object : PrintDocumentAdapter() {
            override fun onLayout(
                old: PrintAttributes?, new: PrintAttributes?, cancel: CancellationSignal?,
                cb: LayoutResultCallback, extras: Bundle?,
            ) {
                if (cancel?.isCanceled == true) { cb.onLayoutCancelled(); return }
                cb.onLayoutFinished(
                    PrintDocumentInfo.Builder("$name.pdf")
                        .setContentType(PrintDocumentInfo.CONTENT_TYPE_DOCUMENT).build(), true,
                )
            }

            override fun onWrite(
                pages: Array<out PageRange>?, dest: ParcelFileDescriptor,
                cancel: CancellationSignal?, cb: WriteResultCallback,
            ) {
                try {
                    FileInputStream(pdf).use { i -> FileOutputStream(dest.fileDescriptor).use { o -> i.copyTo(o) } }
                    cb.onWriteFinished(arrayOf(PageRange.ALL_PAGES))
                } catch (e: Exception) {
                    cb.onWriteFailed(e.message)
                }
            }
        }, attrs)
    }

    /** Saves the PDF into Downloads/Stamp and returns its uri (null on old Android). */
    fun saveToDownloads(ctx: Context, pdf: File, name: String): android.net.Uri? {
        if (android.os.Build.VERSION.SDK_INT < 29) return null
        val safe = name.replace(Regex("[^\\p{L}\\p{N} ._-]"), "").trim().ifBlank { "Stamp book" }
        val stamp = java.text.SimpleDateFormat("yyyy-MM-dd HH-mm", java.util.Locale.US).format(java.util.Date())
        val values = android.content.ContentValues().apply {
            put(android.provider.MediaStore.Downloads.DISPLAY_NAME, "$safe $stamp.pdf")
            put(android.provider.MediaStore.Downloads.MIME_TYPE, "application/pdf")
            put(android.provider.MediaStore.Downloads.RELATIVE_PATH, "Download/Stamp")
            put(android.provider.MediaStore.Downloads.IS_PENDING, 1)
        }
        val cr = ctx.contentResolver
        val uri = cr.insert(android.provider.MediaStore.Downloads.EXTERNAL_CONTENT_URI, values) ?: return null
        cr.openOutputStream(uri)?.use { o -> FileInputStream(pdf).use { it.copyTo(o) } }
        values.clear()
        values.put(android.provider.MediaStore.Downloads.IS_PENDING, 0)
        cr.update(uri, values, null, null)
        return uri
    }

    fun open(ctx: Context, uri: android.net.Uri) {
        try {
            ctx.startActivity(Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, "application/pdf")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            })
        } catch (_: Exception) { /* no PDF viewer installed */ }
    }

    fun share(ctx: Context, pdf: File) {
        val uri = FileProvider.getUriForFile(ctx, "com.midotheeng.stamp.files", pdf)
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "application/pdf"
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        ctx.startActivity(Intent.createChooser(send, "Share stamp book"))
    }
}
