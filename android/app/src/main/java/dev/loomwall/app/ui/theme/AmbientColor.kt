package dev.loomwall.app.ui.theme

import android.graphics.Bitmap
import android.graphics.Color as AndroidColor
import androidx.compose.ui.graphics.Color

/**
 * Extracts a muted, tasteful ambient tint from a wallpaper cover bitmap so the
 * gallery and connect headers subtly reflect the currently featured artwork
 * without harsh neon gradients.
 */
object AmbientColor {
    fun extract(bitmap: Bitmap?, fallback: Color): Color {
        if (bitmap == null || bitmap.isRecycled) return fallback
        return try {
            val scaled = Bitmap.createScaledBitmap(bitmap, 24, 24, true)
            var rSum = 0L
            var gSum = 0L
            var bSum = 0L
            var count = 0L
            val hsv = FloatArray(3)
            for (y in 0 until 24 step 2) {
                for (x in 0 until 24 step 2) {
                    val px = scaled.getPixel(x, y)
                    val r = AndroidColor.red(px)
                    val g = AndroidColor.green(px)
                    val b = AndroidColor.blue(px)
                    AndroidColor.RGBToHSV(r, g, b, hsv)
                    // Skip near-black and near-white pixels for a cleaner tint
                    if (hsv[2] < 0.14f || hsv[2] > 0.96f) continue
                    val weight = if (hsv[1] > 0.18f) 2L else 1L
                    rSum += r * weight
                    gSum += g * weight
                    bSum += b * weight
                    count += weight
                }
            }
            if (scaled !== bitmap) scaled.recycle()
            if (count == 0L) return fallback
            val avgR = (rSum / count).toInt().coerceIn(0, 255)
            val avgG = (gSum / count).toInt().coerceIn(0, 255)
            val avgB = (bSum / count).toInt().coerceIn(0, 255)
            AndroidColor.RGBToHSV(avgR, avgG, avgB, hsv)
            // Keep saturation refined and calm
            hsv[1] = hsv[1].coerceAtMost(0.48f)
            hsv[2] = hsv[2].coerceIn(0.42f, 0.72f)
            Color(AndroidColor.HSVToColor(hsv))
        } catch (_: Throwable) {
            fallback
        }
    }
}
