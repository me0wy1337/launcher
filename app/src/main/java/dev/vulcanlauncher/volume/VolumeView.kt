package dev.vulcanlauncher.volume

import android.content.Context
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.view.MotionEvent
import android.view.View
import dev.vulcanlauncher.model.Looks
import dev.vulcanlauncher.ui.palette

const val VOLUME_WIDTH = 56f
const val VOLUME_BELL = 56f
const val VOLUME_GAP = 10f
const val VOLUME_HEIGHT = 260f

private const val DEFAULT_PLATE = 0xE6333333.toInt()
private const val TRACK_TOP = 20f
private const val TRACK_BOTTOM = 180f

data class VolumeStyle(
    val shape: String,
    val mode: String,
    val bg: String,
    val tint: String,
    val overlay: String,
    val blur: String,
    val amount: Int,
) {
    private val custom
        get() = mode == "custom"

    private fun parsed(v: String): Int? =
        if (custom && v != "none") runCatching { Color.parseColor(v) }.getOrNull() else null

    fun plate(): Int {
        val base = parsed(bg) ?: DEFAULT_PLATE
        if (blur != "background") return base
        val alpha = (Color.alpha(base) * (1f - amount / 100f * 0.55f)).toInt()
        return (base and 0xFFFFFF) or (alpha shl 24)
    }

    fun accent(fallback: Int) = parsed(tint) ?: fallback

    fun veil() = parsed(overlay)

    fun backdropRadius() = if (blur == "background") amount * 0.6f else 0f

    fun softness() = if (blur == "tint") amount * 0.04f else 0f

    fun corner(width: Float) =
        when (shape) {
            "capsule" -> width / 2f
            "square" -> width * 0.08f
            else -> width * 0.28f
        }
}

fun Looks.volumeStyle() =
    VolumeStyle(
        str("volumeShape"),
        str("volumeColorMode"),
        str("volumeBgColor"),
        str("volumeTint"),
        str("volumeOverlay"),
        str("volumeBlur"),
        int("volumeBlurAmount"),
    )

fun volumeAccent(context: Context, looks: Looks) = palette(context, true, looks.str("accent")).primary

fun volumeOutline(shape: String, r: RectF, corner: Float) =
    Path().apply {
        if (shape == "cut") {
            val c = r.width() * 0.24f
            moveTo(r.left + c, r.top)
            lineTo(r.right - c, r.top)
            lineTo(r.right, r.top + c)
            lineTo(r.right, r.bottom - c)
            lineTo(r.right - c, r.bottom)
            lineTo(r.left + c, r.bottom)
            lineTo(r.left, r.bottom - c)
            lineTo(r.left, r.top + c)
            close()
        } else {
            addRoundRect(r, corner, corner, Path.Direction.CW)
        }
    }

class VolumeView(
    context: Context,
    private val bell: Boolean,
    private var style: VolumeStyle,
    private val accent: Int,
) : View(context) {
    var level = 0.6f
        set(value) {
            field = value.coerceIn(0f, 1f)
            invalidate()
        }

    var ringerOn = true
        set(value) {
            field = value
            invalidate()
        }

    var onLevel: (Float) -> Unit = {}
    var onTap: () -> Unit = {}
    var onSettings: () -> Unit = {}
    var onTouched: () -> Unit = {}

    private var dragging = false
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)

    private val unit
        get() = width / VOLUME_WIDTH

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val d = resources.displayMetrics.density
        setMeasuredDimension(
            (VOLUME_WIDTH * d).toInt(),
            ((if (bell) VOLUME_BELL else VOLUME_HEIGHT) * d).toInt(),
        )
    }

    override fun onDraw(canvas: Canvas) {
        val u = unit
        val bounds = RectF(0f, 0f, width.toFloat(), height.toFloat())
        val outline = volumeOutline(style.shape, bounds, style.corner(width.toFloat()))
        paint.reset()
        paint.isAntiAlias = true
        paint.color = style.plate()
        canvas.drawPath(outline, paint)
        style.veil()?.let {
            paint.color = it
            canvas.drawPath(outline, paint)
        }
        val ink = style.accent(accent)
        val soft = style.softness() * u
        if (soft > 0f) paint.maskFilter = BlurMaskFilter(soft, BlurMaskFilter.Blur.NORMAL)
        if (bell) drawBell(canvas, u, ink) else drawSlider(canvas, u, ink)
    }

    private fun stroke(color: Int, u: Float) {
        paint.color = color
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 2f * u
        paint.strokeCap = Paint.Cap.ROUND
        paint.strokeJoin = Paint.Join.ROUND
    }

    private fun drawBell(canvas: Canvas, u: Float, ink: Int) {
        stroke(ink, u)
        canvas.drawPath(
            Path().apply {
                moveTo(18f * u, 35f * u)
                lineTo(21f * u, 32f * u)
                lineTo(21f * u, 26f * u)
                cubicTo(21f * u, 16.5f * u, 35f * u, 16.5f * u, 35f * u, 26f * u)
                lineTo(35f * u, 32f * u)
                lineTo(38f * u, 35f * u)
                close()
                moveTo(25f * u, 39f * u)
                quadTo(28f * u, 41.5f * u, 31f * u, 39f * u)
            },
            paint,
        )
        if (!ringerOn) canvas.drawLine(18f * u, 18f * u, 38f * u, 40f * u, paint)
    }

    private fun drawSlider(canvas: Canvas, u: Float, ink: Int) {
        val mid = width / 2f
        val half = 5f * u
        val track = RectF(mid - half, TRACK_TOP * u, mid + half, TRACK_BOTTOM * u)
        val round = if (style.shape == "square" || style.shape == "cut") 1.5f * u else half
        paint.style = Paint.Style.FILL
        paint.color = 0x40FFFFFF
        canvas.drawRoundRect(track, round, round, paint)
        if (level > 0f) {
            paint.color = ink
            val top = track.bottom - track.height() * level
            canvas.drawRoundRect(RectF(track.left, top, track.right, track.bottom), round, round, paint)
        }

        stroke(ink, u)
        canvas.drawOval(RectF(21f * u, 209f * u, 29f * u, 216f * u), paint)
        canvas.drawLine(29f * u, 212f * u, 29f * u, 196f * u, paint)
        canvas.drawPath(
            Path().apply {
                moveTo(29f * u, 196f * u)
                quadTo(36f * u, 198f * u, 35f * u, 204f * u)
            },
            paint,
        )

        val gear = Path()
        for (i in 0 until 6) {
            val a = Math.toRadians(i * 60.0 - 90.0)
            val x = mid + 10f * u * kotlin.math.cos(a).toFloat()
            val y = 238f * u + 10f * u * kotlin.math.sin(a).toFloat()
            if (i == 0) gear.moveTo(x, y) else gear.lineTo(x, y)
        }
        gear.close()
        canvas.drawPath(gear, paint)
        canvas.drawCircle(mid, 238f * u, 2.5f * u, paint)
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        onTouched()
        val y = event.y / unit
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                dragging = !bell && y < TRACK_BOTTOM + 10f
                if (dragging) drag(y)
            }
            MotionEvent.ACTION_MOVE -> if (dragging) drag(y)
            MotionEvent.ACTION_UP ->
                if (bell) onTap() else if (!dragging && y > 222f) onSettings()
        }
        return true
    }

    private fun drag(y: Float) {
        level = (TRACK_BOTTOM - y) / (TRACK_BOTTOM - TRACK_TOP)
        onLevel(level)
    }
}
