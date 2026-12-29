package dev.loomwall.app.service

import android.content.SharedPreferences
import android.os.Handler
import android.os.Looper
import android.service.wallpaper.WallpaperService
import android.view.MotionEvent
import android.view.SurfaceHolder
import dev.loomwall.app.LoomWallApp
import dev.loomwall.app.data.PrefsStore
import dev.loomwall.app.render.WebWallpaperRenderer
import kotlin.random.Random

class LoomWallpaperService : WallpaperService() {

    override fun onCreateEngine(): Engine = LoomEngine()

    private inner class LoomEngine : Engine(), SharedPreferences.OnSharedPreferenceChangeListener {
        private val app get() = application as LoomWallApp
        private val renderer = WebWallpaperRenderer(this@LoomWallpaperService, app.prefs)
        private val mainHandler = Handler(Looper.getMainLooper())
        private val slideshowRunnable = Runnable { maybeAdvanceSlideshow(scheduleNext = true) }
        private var currentHolder: SurfaceHolder? = null
        private var width = 0
        private var height = 0
        private var engineVisible = false

        override fun onCreate(surfaceHolder: SurfaceHolder) {
            super.onCreate(surfaceHolder)
            setTouchEventsEnabled(true)
            app.prefs.registerListener(this)
        }

        override fun onSurfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
            super.onSurfaceChanged(holder, format, width, height)
            currentHolder = holder
            this.width = width
            this.height = height
            loadActiveWallpaper()
        }

        override fun onVisibilityChanged(visible: Boolean) {
            super.onVisibilityChanged(visible)
            engineVisible = visible
            renderer.setPaused(!visible)
            if (visible) {
                maybeAdvanceSlideshow(scheduleNext = true)
            } else {
                mainHandler.removeCallbacks(slideshowRunnable)
            }
        }

        override fun onTouchEvent(event: MotionEvent?) {
            super.onTouchEvent(event)
            if (event != null) {
                renderer.dispatchTouchEvent(event)
            }
        }

        override fun onSurfaceDestroyed(holder: SurfaceHolder) {
            super.onSurfaceDestroyed(holder)
            mainHandler.removeCallbacks(slideshowRunnable)
            currentHolder = null
            renderer.release()
        }

        override fun onDestroy() {
            mainHandler.removeCallbacks(slideshowRunnable)
            app.prefs.unregisterListener(this)
            renderer.release()
            super.onDestroy()
        }

        override fun onSharedPreferenceChanged(sharedPreferences: SharedPreferences?, key: String?) {
            if (key == null) return
            when {
                key == PrefsStore.KEY_ACTIVE_ID ||
                    key == PrefsStore.KEY_TARGET_FPS ||
                    key == PrefsStore.KEY_RENDER_SCALE -> loadActiveWallpaper()
                key == PrefsStore.KEY_SLIDESHOW_INTERVAL ||
                    key == PrefsStore.KEY_SLIDESHOW_SHUFFLE ||
                    key == PrefsStore.KEY_SLIDESHOW_SCOPE ||
                    key == PrefsStore.KEY_SLIDESHOW_PLAYLIST -> {
                    mainHandler.removeCallbacks(slideshowRunnable)
                    if (engineVisible) maybeAdvanceSlideshow(scheduleNext = true)
                }
                key == PrefsStore.KEY_AUDIO_ENABLED -> renderer.updateAudioSetting(app.prefs.audioEnabled)
                key.startsWith(PrefsStore.KEY_TRANSFORM_PREFIX) -> renderer.applyTransform()
                key.startsWith(PrefsStore.KEY_PROPS_PREFIX) -> renderer.pushProperties()
            }
        }

        private fun maybeAdvanceSlideshow(scheduleNext: Boolean) {
            mainHandler.removeCallbacks(slideshowRunnable)
            val intervalMin = app.prefs.slideshowIntervalMin
            if (intervalMin <= 0) return
            val all = app.repo.listAll()
            val pool = if (app.prefs.slideshowScope == "custom") {
                val allowed = app.prefs.slideshowPlaylistIds
                all.filter { it.id in allowed }
            } else {
                all
            }
            if (pool.size < 2) return

            val intervalMs = intervalMin.toLong() * 60_000L
            val now = System.currentTimeMillis()
            val last = app.prefs.lastSlideshowSwitchAt
            if (last <= 0L) {
                app.prefs.lastSlideshowSwitchAt = now
                if (scheduleNext && engineVisible) {
                    mainHandler.postDelayed(slideshowRunnable, intervalMs)
                }
                return
            }
            val elapsed = now - last
            if (elapsed >= intervalMs) {
                val curId = app.prefs.activeWallpaperId
                val nextItem = if (app.prefs.slideshowShuffle) {
                    val others = pool.filterNot { it.id == curId }
                    others[Random.nextInt(others.size)]
                } else {
                    val idx = pool.indexOfFirst { it.id == curId }
                    pool[(idx + 1).mod(pool.size)]
                }
                app.prefs.lastSlideshowSwitchAt = now
                app.prefs.activeWallpaperId = nextItem.id
                app.notifyLibraryChanged()
                if (scheduleNext && engineVisible) {
                    mainHandler.postDelayed(slideshowRunnable, intervalMs)
                }
            } else if (scheduleNext && engineVisible) {
                mainHandler.postDelayed(slideshowRunnable, (intervalMs - elapsed).coerceAtLeast(15_000L))
            }
        }

        private fun loadActiveWallpaper() {
            val holder = currentHolder ?: return
            val surface = holder.surface ?: return
            if (!surface.isValid || width <= 0 || height <= 0) return
            val item = app.repo.getById(app.prefs.activeWallpaperId) ?: app.repo.listAll().firstOrNull() ?: return
            renderer.attach(surface, width, height, item)
        }
    }
}
