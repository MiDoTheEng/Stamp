package com.midotheeng.stamp

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RectF
import android.net.Uri
import android.os.Build
import android.util.LruCache
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.exifinterface.media.ExifInterface
import java.io.File
import kotlin.math.max
import kotlin.math.roundToInt

/** Width / height of one stamp: 45 x 50 mm, the same as the printed frames. */
const val ASPECT = 0.9f
const val OUT_W = 900
const val OUT_H = 1000

object Perf {
    /** Stamp outline: a rectangle with round perforation bites along every edge. */
    fun path(left: Float, top: Float, w: Float, h: Float): Path {
        val p = Path().apply { addRect(left, top, left + w, top + h, Path.Direction.CW) }
        val holes = Path()
        val nx = 14
        val ny = max(2, (nx * h / w).roundToInt())
        val r = w / nx * 0.36f
        for (i in 0..nx) {
            val x = left + w * i / nx
            holes.addCircle(x, top, r, Path.Direction.CW)
            holes.addCircle(x, top + h, r, Path.Direction.CW)
        }
        for (j in 1 until ny) {
            val y = top + h * j / ny
            holes.addCircle(left, y, r, Path.Direction.CW)
            holes.addCircle(left + w, y, r, Path.Direction.CW)
        }
        p.op(holes, Path.Op.DIFFERENCE)
        return p
    }

    /** Where the stamp window sits on a camera / crop screen of this size. */
    fun frame(w: Float, h: Float): RectF {
        var fw = w * 0.8f
        var fh = fw / ASPECT
        if (fh > h * 0.62f) {
            fh = h * 0.62f
            fw = fh * ASPECT
        }
        val l = (w - fw) / 2
        val t = (h - fh) / 2 - h * 0.04f
        return RectF(l, t, l + fw, t + fh)
    }
}

object Images {
    /** Decode a photo no larger than [maxSide], turned the right way up. */
    fun load(ctx: Context, uri: Uri, maxSide: Int = 2400): Bitmap? = try {
        val cr = ctx.contentResolver
        val b = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        cr.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, b) }
        var sample = 1
        while (max(b.outWidth, b.outHeight) / (sample * 2) >= maxSide) sample *= 2
        val opts = BitmapFactory.Options().apply { inSampleSize = sample }
        val bmp = cr.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts) }
        val rot = cr.openInputStream(uri)?.use {
            when (ExifInterface(it).getAttributeInt(ExifInterface.TAG_ORIENTATION, 1)) {
                ExifInterface.ORIENTATION_ROTATE_90 -> 90f
                ExifInterface.ORIENTATION_ROTATE_180 -> 180f
                ExifInterface.ORIENTATION_ROTATE_270 -> 270f
                else -> 0f
            }
        } ?: 0f
        if (bmp != null && rot != 0f) rotate(bmp, rot) else bmp
    } catch (_: Exception) {
        null
    }

    fun rotate(src: Bitmap, deg: Float): Bitmap {
        val m = Matrix().apply { postRotate(deg) }
        val out = Bitmap.createBitmap(src, 0, 0, src.width, src.height, m, true)
        if (out != src) src.recycle()
        return out
    }

    /**
     * Cut the stamp: [frame] is the stamp window on screen, the photo is drawn at
     * [scale] with its top-left corner at ([tx], [ty]) in the same screen coordinates.
     */
    fun cutStamp(src: Bitmap, frame: RectF, scale: Float, tx: Float, ty: Float, out: File) {
        val bmp = Bitmap.createBitmap(OUT_W, OUT_H, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val shape = Perf.path(0f, 0f, OUT_W.toFloat(), OUT_H.toFloat())
        c.drawPath(shape, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.BLACK })
        c.drawColor(Color.WHITE, PorterDuff.Mode.SRC_ATOP)
        val k = OUT_W / frame.width()
        c.save()
        c.scale(k, k)
        c.translate(-frame.left, -frame.top)
        c.translate(tx, ty)
        c.scale(scale, scale)
        c.drawBitmap(src, 0f, 0f, Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG).apply {
            xfermode = PorterDuffXfermode(PorterDuff.Mode.SRC_ATOP)
        })
        c.restore()
        out.parentFile?.mkdirs()
        val fmt = if (Build.VERSION.SDK_INT >= 30) Bitmap.CompressFormat.WEBP_LOSSY
        else @Suppress("DEPRECATION") Bitmap.CompressFormat.WEBP
        out.outputStream().use { bmp.compress(fmt, 90, it) }
        bmp.recycle()
    }

    fun decodeFile(f: File, sample: Int): Bitmap? =
        if (!f.exists()) null
        else BitmapFactory.decodeFile(f.path, BitmapFactory.Options().apply { inSampleSize = sample })
}

/** Small cached previews for the notebook grid (225 x 250 px). */
object Thumbs {
    val cache = LruCache<String, ImageBitmap>(80)

    fun get(f: File, version: Long): ImageBitmap? {
        val key = "${f.path}#$version"
        cache.get(key)?.let { return it }
        val b = Images.decodeFile(f, 4) ?: return null
        return b.asImageBitmap().also { cache.put(key, it) }
    }
}
