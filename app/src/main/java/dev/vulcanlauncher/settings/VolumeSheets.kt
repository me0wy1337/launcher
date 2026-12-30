package dev.vulcanlauncher.settings

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.drawable.GradientDrawable
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import dev.vulcanlauncher.ActionService
import dev.vulcanlauncher.R
import dev.vulcanlauncher.SettingsActivity
import dev.vulcanlauncher.applyChoice
import dev.vulcanlauncher.icons.blurBitmap
import dev.vulcanlauncher.model.Choice
import dev.vulcanlauncher.model.choiceName
import dev.vulcanlauncher.model.choiceOf
import dev.vulcanlauncher.panel
import dev.vulcanlauncher.ui.listItem
import dev.vulcanlauncher.ui.text
import dev.vulcanlauncher.volume.VOLUME_BELL
import dev.vulcanlauncher.volume.VOLUME_GAP
import dev.vulcanlauncher.volume.VOLUME_HEIGHT
import dev.vulcanlauncher.volume.VOLUME_WIDTH
import dev.vulcanlauncher.volume.VolumeStyle
import dev.vulcanlauncher.volume.VolumeView
import dev.vulcanlauncher.volume.volumeAccent
import dev.vulcanlauncher.volume.volumeOutline
import dev.vulcanlauncher.volume.volumeStyle
import kotlin.math.roundToInt

/** A stand-in wallpaper with the panel on it; "background" blur frosts what lies under the panel. */
private class VolumeStage(context: Context, style: VolumeStyle, accent: Int, private val left: Boolean) :
    ViewGroup(context) {
    private val d = resources.displayMetrics.density
    private val radius = style.backdropRadius()
    private val shape = style.shape
    private val corner = style.corner(VOLUME_WIDTH * d)
    private val bell = VolumeView(context, true, style, accent)
    private val bar = VolumeView(context, false, style, accent)
    private var sharp: Bitmap? = null
    private var frosted: Bitmap? = null

    init {
        setWillNotDraw(false)
        addView(bell)
        addView(bar)
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val any = MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED)
        bell.measure(any, any)
        bar.measure(any, any)
        setMeasuredDimension(
            MeasureSpec.getSize(widthMeasureSpec),
            ((VOLUME_BELL + VOLUME_GAP + VOLUME_HEIGHT + 32) * d).toInt(),
        )
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        val x = if (left) (24 * d).toInt() else width - (24 * d).toInt() - bar.measuredWidth
        var y = (16 * d).toInt()
        bell.layout(x, y, x + bell.measuredWidth, y + bell.measuredHeight)
        y += bell.measuredHeight + (VOLUME_GAP * d).toInt()
        bar.layout(x, y, x + bar.measuredWidth, y + bar.measuredHeight)
    }

    private fun wallpaper(): Bitmap {
        val bmp = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        canvas.drawColor(0xFF2A3340.toInt())
        val colors = intArrayOf(0xFFE8721C.toInt(), 0xFF3B82F6.toInt(), 0xFFEC4899.toInt(), 0xFF84CC16.toInt())
        for (row in 0 until 8) for (col in 0 until 9) {
            p.color = colors[(row + col * 3) % colors.size]
            canvas.drawCircle(
                width * (col + 0.5f * (row % 2)) / 8f,
                height * (row + 0.5f) / 8f,
                13 * d,
                p,
            )
        }
        return bmp
    }

    override fun onDraw(canvas: Canvas) {
        if (width == 0 || height == 0) return
        val bg = sharp?.takeIf { it.width == width } ?: wallpaper().also {
            sharp = it
            frosted = null
        }
        val whole = RectF(0f, 0f, width.toFloat(), height.toFloat())
        val clip = Path().apply { addRoundRect(whole, 18 * d, 18 * d, Path.Direction.CW) }
        canvas.clipPath(clip)
        canvas.drawBitmap(bg, 0f, 0f, null)
        if (radius <= 0f) return
        val soft = frosted ?: blurBitmap(bg, (radius * d * 0.5f).toInt()).also { frosted = it }
        for (view in listOf(bell, bar)) {
            canvas.save()
            val r = RectF(view.left.toFloat(), view.top.toFloat(), view.right.toFloat(), view.bottom.toFloat())
            canvas.clipPath(volumeOutline(shape, r, corner))
            canvas.drawBitmap(soft, 0f, 0f, null)
            canvas.restore()
        }
    }

    override fun onInterceptTouchEvent(ev: android.view.MotionEvent) = true

    @android.annotation.SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: android.view.MotionEvent) = false
}

private fun SettingsActivity.volumeShapeDrawable(shape: String) =
    canvasDrawable(30f, 56f) { canvas, w, h ->
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        val r = RectF(3 * dp, 2 * dp, w - 3 * dp, h - 2 * dp)
        val style = looks.volumeStyle().copy(shape = shape)
        p.color = withAlpha(m3.onSurfaceVariant, 0x55)
        canvas.drawPath(volumeOutline(shape, r, style.corner(r.width())), p)
        p.color = volumeAccent(this, looks)
        canvas.drawRoundRect(w / 2 - 2 * dp, h * 0.38f, w / 2 + 2 * dp, h * 0.82f, 2 * dp, 2 * dp, p)
    }

/** Settings → Volume slider: live preview, switch, shape, side, colours and blur. */
fun SettingsActivity.volumePage(list: LinearLayout) {
    val enabled = choiceOf("volumeSlider")!!
    val shapeChoice = choiceOf("volumeShape")!!
    val sideChoice = choiceOf("volumeSide")!!
    val modeChoice = choiceOf("volumeColorMode")!!
    val blurChoice = choiceOf("volumeBlur")!!
    val amountChoice = choiceOf("volumeBlurAmount")!!
    val style = looks.volumeStyle()
    val pad = (16 * dp).roundToInt()

    fun set(c: Choice, value: String) {
        applyChoice(c, value)
        if (c.key == "volumeSlider") ActionService.instance?.syncVolume()
        changed(c.reload)
    }

    val stage = FrameLayout(this).apply { tag = "volumeStage" }
    fun preview(shown: VolumeStyle) {
        stage.removeAllViews()
        stage.addView(
            VolumeStage(this, shown, volumeAccent(this, looks), looks[sideChoice] == "left"),
            FrameLayout.LayoutParams(-1, -2),
        )
    }
    preview(style)
    list.addView(
        stage,
        LinearLayout.LayoutParams(-1, -2).apply { setMargins(pad, 0, pad, (12 * dp).roundToInt()) },
    )

    val on = looks.on("volumeSlider")
    val main =
        mutableListOf<View>(
            sheetToggle(getString(enabled.title), getString(enabled.info), checked = on) { checked ->
                    set(enabled, if (checked) "on" else "off")
                }
                .apply { tag = enabled.key },
        )
    if (on && ActionService.instance == null)
        main +=
            listItem(null, getString(R.string.volume_service_needed), getString(R.string.volume_service_needed_info)) {
                dialog()
                    .setTitle(R.string.volume_service_needed)
                    .setMessage(R.string.volume_service_text)
                    .setPositiveButton(R.string.agree_open_settings) { _, _ ->
                        startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
                    }
                    .setNegativeButton(R.string.cancel, null)
                    .show()
            }
    panel(list, null, main)

    val shapes = shapeChoice.values
    val cards = shapes.mapIndexed { i, id -> VisualCardItem(choiceName(shapeChoice, i), volumeShapeDrawable(id)) }
    list.addView(
        visualCardGrid(cards, shapes.indexOf(style.shape), columns = 4) { i -> set(shapeChoice, shapes[i]) }
            .apply { tag = shapeChoice.key },
        LinearLayout.LayoutParams(-1, -2).apply { setMargins(pad, 0, pad, (12 * dp).roundToInt()) },
    )

    fun segments(c: Choice) =
        segmentedRow(
                getString(c.title),
                c.values.indices.map { choiceName(c, it) },
                c.values.indexOf(looks[c]).coerceAtLeast(0),
            ) { i ->
                set(c, c.values[i])
            }
            .apply { tag = c.key }

    val rows = mutableListOf(segments(sideChoice), segments(modeChoice))
    if (style.mode == "custom")
        for (key in listOf("volumeBgColor", "volumeTint", "volumeOverlay")) {
            val c = choiceOf(key)!!
            rows += colorLinkRow(c, looks[c]) { set(c, it) }.apply { tag = key }
        }
    rows += segments(blurChoice)
    if (style.blur != "off")
        rows +=
            sheetSlider(
                    getString(amountChoice.title),
                    "${style.amount}%",
                    amountChoice.values.lastIndex,
                    amountChoice.values.indexOf(style.amount.toString()).coerceAtLeast(0),
                ) { i, valView ->
                    val value = amountChoice.values[i]
                    applyChoice(amountChoice, value)
                    valView.text = "$value%"
                    preview(looks.volumeStyle())
                }
                .apply { tag = amountChoice.key }
    panel(list, null, rows)
}
