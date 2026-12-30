package dev.vulcanlauncher.volume

import android.accessibilityservice.AccessibilityService
import android.app.Dialog
import android.content.Intent
import android.graphics.drawable.GradientDrawable
import android.media.AudioManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.provider.Settings
import android.view.ContextThemeWrapper
import android.view.Gravity
import android.view.KeyEvent
import android.view.Window
import android.view.WindowManager
import dev.vulcanlauncher.model.Looks

private const val HIDE_AFTER = 2500L
private const val REPEAT_DELAY = 400L
private const val REPEAT_EVERY = 70L
private const val STREAM = AudioManager.STREAM_MUSIC

class VolumeOverlay(private val service: AccessibilityService) {
    private val main = Handler(Looper.getMainLooper())
    private val audio = service.getSystemService(AudioManager::class.java)
    private val power = service.getSystemService(PowerManager::class.java)
    private var windows: List<Dialog> = emptyList()
    private var slider: VolumeView? = null
    private var held = 0
    private val consumed = HashSet<Int>()
    private val hideLater = Runnable { hide() }
    private val repeat =
        object : Runnable {
            override fun run() {
                if (held == 0) return
                step(held)
                main.postDelayed(this, REPEAT_EVERY)
            }
        }

    fun onKey(event: KeyEvent): Boolean {
        val code = event.keyCode
        if (code != KeyEvent.KEYCODE_VOLUME_UP && code != KeyEvent.KEYCODE_VOLUME_DOWN) return false
        if (event.action == KeyEvent.ACTION_UP) {
            release()
            return consumed.remove(code)
        }
        if (event.repeatCount > 0) return code in consumed
        if (!Looks(service).on("volumeSlider") || !power.isInteractive || audio.mode != AudioManager.MODE_NORMAL)
            return false
        consumed += code
        release()
        held = if (code == KeyEvent.KEYCODE_VOLUME_UP) AudioManager.ADJUST_RAISE else AudioManager.ADJUST_LOWER
        step(held)
        main.postDelayed(repeat, REPEAT_DELAY)
        return true
    }

    private fun release() {
        held = 0
        main.removeCallbacks(repeat)
    }

    private fun step(direction: Int) {
        runCatching { audio.adjustStreamVolume(STREAM, direction, 0) }
        runCatching { show() }
            .onFailure {
                android.util.Log.w("Vulcan", "volume slider not shown", it)
                runCatching { audio.adjustStreamVolume(STREAM, AudioManager.ADJUST_SAME, AudioManager.FLAG_SHOW_UI) }
            }
    }

    private fun current() = audio.getStreamVolume(STREAM).toFloat() / audio.getStreamMaxVolume(STREAM).coerceAtLeast(1)

    private fun ringing() = audio.ringerMode == AudioManager.RINGER_MODE_NORMAL

    private fun keepOpen() {
        main.removeCallbacks(hideLater)
        main.postDelayed(hideLater, HIDE_AFTER)
    }

    private fun show() {
        if (windows.isEmpty()) build()
        slider?.level = current()
        keepOpen()
    }

    private fun build() {
        val looks = Looks(service)
        val style = looks.volumeStyle()
        val accent = volumeAccent(service, looks)
        val context = ContextThemeWrapper(service, android.R.style.Theme_DeviceDefault_Dialog)
        val d = service.resources.displayMetrics.density
        val side = if (looks.str("volumeSide") == "left") Gravity.LEFT else Gravity.RIGHT

        val bell = VolumeView(context, true, style, accent)
        bell.ringerOn = ringing()
        bell.onTouched = ::keepOpen
        bell.onTap = {
            runCatching {
                audio.ringerMode =
                    if (ringing()) AudioManager.RINGER_MODE_VIBRATE else AudioManager.RINGER_MODE_NORMAL
            }
            bell.ringerOn = ringing()
        }

        val bar = VolumeView(context, false, style, accent)
        bar.onTouched = ::keepOpen
        bar.onLevel = { level ->
            val max = audio.getStreamMaxVolume(STREAM)
            runCatching { audio.setStreamVolume(STREAM, (level * max + 0.5f).toInt(), 0) }
        }
        bar.onSettings = {
            hide()
            val action =
                if (Build.VERSION.SDK_INT >= 29) Settings.Panel.ACTION_VOLUME else Settings.ACTION_SOUND_SETTINGS
            runCatching { service.startActivity(Intent(action).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
        }
        slider = bar

        val total = VOLUME_BELL + VOLUME_GAP + VOLUME_HEIGHT
        windows =
            listOf(
                bell to (-(total - VOLUME_BELL) / 2f),
                bar to ((total - VOLUME_HEIGHT) / 2f),
            )
                .map { (view, offset) ->
                    Dialog(context, android.R.style.Theme_DeviceDefault_Dialog).apply {
                        requestWindowFeature(Window.FEATURE_NO_TITLE)
                        setContentView(view)
                        window!!.apply {
                            setType(WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY)
                            clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
                            addFlags(
                                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                                    WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
                            )
                            setBackgroundDrawable(
                                GradientDrawable().apply {
                                    setColor(0)
                                    cornerRadius = style.corner(VOLUME_WIDTH * d)
                                },
                            )
                            decorView.setPadding(0, 0, 0, 0)
                            setElevation(0f)
                            attributes =
                                attributes.apply {
                                    gravity = side or Gravity.CENTER_VERTICAL
                                    x = (10 * d).toInt()
                                    y = (offset * d).toInt()
                                    width = (VOLUME_WIDTH * d).toInt()
                                    height = WindowManager.LayoutParams.WRAP_CONTENT
                                }
                            if (Build.VERSION.SDK_INT >= 31)
                                setBackgroundBlurRadius((style.backdropRadius() * d).toInt())
                        }
                        show()
                    }
                }
    }

    fun hide() {
        main.removeCallbacks(hideLater)
        windows.forEach { runCatching { it.dismiss() } }
        windows = emptyList()
        slider = null
    }

    fun destroy() {
        release()
        consumed.clear()
        hide()
    }
}
