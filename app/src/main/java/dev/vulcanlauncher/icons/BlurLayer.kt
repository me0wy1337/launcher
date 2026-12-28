package dev.vulcanlauncher.icons

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.drawable.Drawable

class BlurredLayer(source: Drawable, private val radius: Int) : Drawable() {
    private val inner = source.constantState?.newDrawable()?.mutate() ?: source
    private var cache: Bitmap? = null

    override fun onBoundsChange(bounds: Rect) {
        cache = null
    }

    override fun draw(canvas: Canvas) {
        val b = bounds
        if (b.isEmpty) return
        val bmp = cache ?: render(b.width(), b.height()).also { cache = it }
        canvas.drawBitmap(bmp, b.left.toFloat(), b.top.toFloat(), null)
    }

    private fun render(w: Int, h: Int): Bitmap {
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        inner.setBounds(0, 0, w, h)
        inner.draw(Canvas(bmp))
        return blurBitmap(bmp, radius)
    }

    override fun getIntrinsicWidth() = inner.intrinsicWidth

    override fun getIntrinsicHeight() = inner.intrinsicHeight

    override fun setAlpha(alpha: Int) {
        inner.alpha = alpha
        cache = null
    }

    override fun setColorFilter(filter: ColorFilter?) {
        inner.colorFilter = filter
        cache = null
    }

    @Deprecated("Required override") override fun getOpacity() = PixelFormat.TRANSLUCENT
}

fun blurBitmap(src: Bitmap, radius: Int): Bitmap {
    if (radius < 1) return src
    val w = src.width
    val h = src.height
    val n = w * h
    val px = IntArray(n)
    src.getPixels(px, 0, w, 0, 0, w, h)
    val a = IntArray(n)
    val r = IntArray(n)
    val g = IntArray(n)
    val b = IntArray(n)
    for (i in 0 until n) {
        val c = px[i]
        val al = c ushr 24
        a[i] = al
        r[i] = ((c shr 16) and 0xFF) * al / 255
        g[i] = ((c shr 8) and 0xFF) * al / 255
        b[i] = (c and 0xFF) * al / 255
    }
    val line = IntArray(maxOf(w, h))
    for (channel in arrayOf(a, r, g, b)) repeat(2) { boxBlur(channel, w, h, radius, line) }
    for (i in 0 until n) {
        val al = a[i]
        px[i] =
            if (al == 0) 0
            else
                (al shl 24) or
                    (minOf(255, r[i] * 255 / al) shl 16) or
                    (minOf(255, g[i] * 255 / al) shl 8) or
                    minOf(255, b[i] * 255 / al)
    }
    val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
    out.setPixels(px, 0, w, 0, 0, w, h)
    return out
}

private fun boxBlur(ch: IntArray, w: Int, h: Int, r: Int, line: IntArray) {
    val div = 2 * r + 1
    for (y in 0 until h) {
        val o = y * w
        var sum = 0
        for (x in 0..minOf(r, w - 1)) sum += ch[o + x]
        for (x in 0 until w) {
            line[x] = sum / div
            val out = x - r
            val inn = x + r + 1
            if (out >= 0) sum -= ch[o + out]
            if (inn < w) sum += ch[o + inn]
        }
        for (x in 0 until w) ch[o + x] = line[x]
    }
    for (x in 0 until w) {
        var sum = 0
        for (y in 0..minOf(r, h - 1)) sum += ch[y * w + x]
        for (y in 0 until h) {
            line[y] = sum / div
            val out = y - r
            val inn = y + r + 1
            if (out >= 0) sum -= ch[out * w + x]
            if (inn < h) sum += ch[inn * w + x]
        }
        for (y in 0 until h) ch[y * w + x] = line[y]
    }
}