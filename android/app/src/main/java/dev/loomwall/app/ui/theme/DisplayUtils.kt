package dev.loomwall.app.ui.theme

import android.app.Activity
import android.os.Build

/**
 * Requests the display's highest available refresh rate at the current physical
 * resolution (e.g. 120 Hz on Redmi K80) so Compose transitions and WebView
 * previews run silky smooth instead of dropping to the OEM default 60 Hz mode.
 */
fun Activity.requestMaxRefreshRate() {
    try {
        val currentDisplay = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            display
        } else {
            @Suppress("DEPRECATION")
            windowManager.defaultDisplay
        } ?: return

        val modes = currentDisplay.supportedModes
        if (modes.isEmpty()) return
        val cur = currentDisplay.mode
        val best = modes
            .filter { it.physicalWidth == cur.physicalWidth && it.physicalHeight == cur.physicalHeight }
            .maxByOrNull { it.refreshRate }
            ?: modes.maxByOrNull { it.refreshRate }
            ?: return

        val lp = window.attributes
        lp.preferredDisplayModeId = best.modeId
        lp.preferredRefreshRate = best.refreshRate
        window.attributes = lp
    } catch (_: Throwable) {
    }
}
