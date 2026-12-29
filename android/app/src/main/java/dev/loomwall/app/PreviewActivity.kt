package dev.loomwall.app

import android.app.WallpaperManager
import android.content.ComponentName
import android.content.Intent
import android.os.Bundle
import android.os.SystemClock
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.loomwall.app.service.LoomWallpaperService
import dev.loomwall.app.ui.screens.PreviewScreen
import dev.loomwall.app.ui.theme.LoomTheme
import dev.loomwall.app.ui.theme.LoomThemes
import dev.loomwall.app.ui.theme.requestMaxRefreshRate

class PreviewActivity : ComponentActivity() {
    private val app: LoomWallApp get() = application as LoomWallApp
    private var changeLaunchTimeMs: Long = 0L
    private var isServiceActive by mutableStateOf(false)

    private val changeWallpaperLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            val elapsed = SystemClock.elapsedRealtime() - changeLaunchTimeMs
            isServiceActive = isLoomWallpaperActive()
            if (result.resultCode == RESULT_OK) {
                Toast.makeText(this, "已应用到系统壁纸", Toast.LENGTH_SHORT).show()
                return@registerForActivityResult
            }
            // Some OEM ROMs (e.g. HyperOS) immediately dismiss LiveWallpaperChange without UI.
            if (result.resultCode == RESULT_CANCELED && elapsed < 500L) {
                openLiveWallpaperChooserFallback()
            }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        requestMaxRefreshRate()
        isServiceActive = isLoomWallpaperActive()

        val id = intent.getStringExtra(EXTRA_WALLPAPER_ID)
        val item = app.repo.getById(id)
        if (item == null) {
            Toast.makeText(this, "找不到该壁纸", Toast.LENGTH_SHORT).show()
            finish()
            return
        }

        setContent {
            LoomTheme(palette = LoomThemes.byId(app.prefs.themeId)) {
                PreviewScreen(
                    item = item,
                    prefs = app.prefs,
                    isServiceActive = isServiceActive,
                    onBack = { finish() },
                    onQuickUpdate = {
                        app.prefs.activeWallpaperId = item.id
                        app.notifyLibraryChanged()
                        Toast.makeText(this@PreviewActivity, "已更新当前桌面", Toast.LENGTH_SHORT).show()
                    },
                    onOpenSystemPicker = {
                        app.prefs.activeWallpaperId = item.id
                        app.notifyLibraryChanged()
                        launchSystemLiveWallpaperPicker()
                    },
                )
            }
        }
    }

    override fun onResume() {
        super.onResume()
        requestMaxRefreshRate()
        isServiceActive = isLoomWallpaperActive()
    }

    private fun isLoomWallpaperActive(): Boolean {
        return try {
            val info = WallpaperManager.getInstance(this).wallpaperInfo
            info?.packageName == packageName &&
                info.serviceName == LoomWallpaperService::class.java.name
        } catch (_: Throwable) {
            false
        }
    }

    private fun launchSystemLiveWallpaperPicker() {
        try {
            val intent = Intent(WallpaperManager.ACTION_CHANGE_LIVE_WALLPAPER).apply {
                putExtra(
                    WallpaperManager.EXTRA_LIVE_WALLPAPER_COMPONENT,
                    ComponentName(this@PreviewActivity, LoomWallpaperService::class.java),
                )
            }
            changeLaunchTimeMs = SystemClock.elapsedRealtime()
            changeWallpaperLauncher.launch(intent)
        } catch (_: Throwable) {
            openLiveWallpaperChooserFallback()
        }
    }

    private fun openLiveWallpaperChooserFallback() {
        try {
            Toast.makeText(this, "请选择「织影网页壁纸」并点击设置壁纸", Toast.LENGTH_LONG).show()
            startActivity(Intent(WallpaperManager.ACTION_LIVE_WALLPAPER_CHOOSER))
        } catch (t: Throwable) {
            Toast.makeText(this, "无法打开系统壁纸设置：${t.message}", Toast.LENGTH_LONG).show()
        }
    }

    companion object {
        const val EXTRA_WALLPAPER_ID = "wallpaper_id"
    }
}
