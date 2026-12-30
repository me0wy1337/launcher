package dev.vulcanlauncher.home

import android.graphics.Color
import dev.vulcanlauncher.model.Looks

data class FolderStyle(
    val mode: String = "default",
    val bg: String = "none",
    val overlay: String = "none",
    val blur: String = "off",
    val amount: Int = 0,
) {
    val bgColor: Int?
        get() = parse(bg)

    val overlayColor: Int?
        get() = parse(overlay)

    val active: Boolean
        get() = bgColor != null || overlayColor != null || blurRadius(1000) > 0

    fun blurRadius(size: Int): Int = if (blur == "off") 0 else (amount * size * 0.0012f + 0.5f).toInt()

    private fun parse(value: String): Int? =
        if (mode != "custom" || value == "none") null else runCatching { Color.parseColor(value) }.getOrNull()
}

fun Looks.folderStyle() =
    FolderStyle(
        str("folderColorMode"),
        str("folderBgColor"),
        str("folderOverlay"),
        str("folderBlur"),
        int("folderBlurAmount"),
    )
