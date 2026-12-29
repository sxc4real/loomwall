package dev.loomwall.app.data

import android.content.Context
import android.content.SharedPreferences
import org.json.JSONObject
import java.security.SecureRandom

class PrefsStore(context: Context) {

    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    var activeWallpaperId: String?
        get() = prefs.getString(KEY_ACTIVE_ID, null)
        set(value) = prefs.edit().putString(KEY_ACTIVE_ID, value).apply()

    var targetFps: Int
        get() = prefs.getInt(KEY_TARGET_FPS, 60).coerceIn(15, 120)
        set(value) = prefs.edit().putInt(KEY_TARGET_FPS, value.coerceIn(15, 120)).apply()

    var renderScalePct: Int
        get() = prefs.getInt(KEY_RENDER_SCALE, 100).coerceIn(10, 100)
        set(value) = prefs.edit().putInt(KEY_RENDER_SCALE, value.coerceIn(10, 100)).apply()

    var audioEnabled: Boolean
        get() = prefs.getBoolean(KEY_AUDIO_ENABLED, true)
        set(value) = prefs.edit().putBoolean(KEY_AUDIO_ENABLED, value).apply()

    var themeId: String
        get() = prefs.getString(KEY_THEME_ID, "obsidian") ?: "obsidian"
        set(value) = prefs.edit().putString(KEY_THEME_ID, value).apply()

    var librarySort: String
        get() = prefs.getString(KEY_LIBRARY_SORT, "time_desc") ?: "time_desc"
        set(value) = prefs.edit().putString(KEY_LIBRARY_SORT, value).apply()

    var onboardingDone: Boolean
        get() = prefs.getBoolean(KEY_ONBOARDING_DONE, false)
        set(value) = prefs.edit().putBoolean(KEY_ONBOARDING_DONE, value).apply()

    var slideshowIntervalMin: Int
        get() = prefs.getInt(KEY_SLIDESHOW_INTERVAL, 0)
        set(value) = prefs.edit().putInt(KEY_SLIDESHOW_INTERVAL, value.coerceAtLeast(0)).apply()

    var slideshowShuffle: Boolean
        get() = prefs.getBoolean(KEY_SLIDESHOW_SHUFFLE, false)
        set(value) = prefs.edit().putBoolean(KEY_SLIDESHOW_SHUFFLE, value).apply()

    var lastSlideshowSwitchAt: Long
        get() = prefs.getLong(KEY_SLIDESHOW_LAST_AT, 0L)
        set(value) = prefs.edit().putLong(KEY_SLIDESHOW_LAST_AT, value).apply()

    var slideshowScope: String
        get() = prefs.getString(KEY_SLIDESHOW_SCOPE, "all") ?: "all"
        set(value) = prefs.edit().putString(KEY_SLIDESHOW_SCOPE, if (value == "custom") "custom" else "all").apply()

    var slideshowPlaylistIds: Set<String>
        get() = prefs.getStringSet(KEY_SLIDESHOW_PLAYLIST, emptySet())?.toSet() ?: emptySet()
        set(value) = prefs.edit().putStringSet(KEY_SLIDESHOW_PLAYLIST, value.toSet()).apply()

    var pairCode: String
        get() {
            val saved = prefs.getString(KEY_PAIR_CODE, null)
            if (!saved.isNullOrBlank() && saved.length == 6) return saved
            return rotatePairCode()
        }
        set(value) = prefs.edit().putString(KEY_PAIR_CODE, value).apply()

    fun rotatePairCode(): String {
        val random = SecureRandom()
        val code = (100000 + random.nextInt(900000)).toString()
        prefs.edit().putString(KEY_PAIR_CODE, code).apply()
        return code
    }

    fun getWallpaperProps(wallpaperId: String): JSONObject {
        val raw = prefs.getString(KEY_PROPS_PREFIX + wallpaperId, null) ?: return JSONObject()
        return try {
            JSONObject(raw)
        } catch (_: Throwable) {
            JSONObject()
        }
    }

    fun setWallpaperProps(wallpaperId: String, json: JSONObject) {
        prefs.edit().putString(KEY_PROPS_PREFIX + wallpaperId, json.toString()).apply()
    }

    fun clearWallpaperProps(wallpaperId: String) {
        prefs.edit().remove(KEY_PROPS_PREFIX + wallpaperId).apply()
    }

    fun getWallpaperTransform(wallpaperId: String): ViewportTransform {
        val raw = prefs.getString(KEY_TRANSFORM_PREFIX + wallpaperId, null) ?: return ViewportTransform()
        return try {
            val j = JSONObject(raw)
            ViewportTransform(
                scale = j.optDouble("s", 1.0).toFloat().coerceIn(0.25f, 6.0f),
                offsetX = j.optDouble("x", 0.0).toFloat().coerceIn(-1.5f, 1.5f),
                offsetY = j.optDouble("y", 0.0).toFloat().coerceIn(-1.5f, 1.5f),
                rotation = normalizeRotation(j.optDouble("r", 0.0).toFloat()),
            )
        } catch (_: Throwable) {
            ViewportTransform()
        }
    }

    fun setWallpaperTransform(wallpaperId: String, transform: ViewportTransform) {
        val clean = transform.sanitized()
        if (clean.isIdentity) {
            clearWallpaperTransform(wallpaperId)
            return
        }
        val j = JSONObject()
            .put("s", clean.scale.toDouble())
            .put("x", clean.offsetX.toDouble())
            .put("y", clean.offsetY.toDouble())
            .put("r", clean.rotation.toDouble())
        prefs.edit().putString(KEY_TRANSFORM_PREFIX + wallpaperId, j.toString()).apply()
    }

    fun clearWallpaperTransform(wallpaperId: String) {
        prefs.edit().remove(KEY_TRANSFORM_PREFIX + wallpaperId).apply()
    }

    fun registerListener(listener: SharedPreferences.OnSharedPreferenceChangeListener) {
        prefs.registerOnSharedPreferenceChangeListener(listener)
    }

    fun unregisterListener(listener: SharedPreferences.OnSharedPreferenceChangeListener) {
        prefs.unregisterOnSharedPreferenceChangeListener(listener)
    }

    companion object {
        const val PREFS_NAME = "loomwall_prefs"
        const val KEY_ACTIVE_ID = "active_wallpaper_id"
        const val KEY_TARGET_FPS = "target_fps"
        const val KEY_RENDER_SCALE = "render_scale_pct"
        const val KEY_AUDIO_ENABLED = "audio_enabled"
        const val KEY_THEME_ID = "theme_id"
        const val KEY_LIBRARY_SORT = "library_sort"
        const val KEY_ONBOARDING_DONE = "onboarding_done"
        const val KEY_SLIDESHOW_INTERVAL = "slideshow_interval_min"
        const val KEY_SLIDESHOW_SHUFFLE = "slideshow_shuffle"
        const val KEY_SLIDESHOW_LAST_AT = "slideshow_last_switch_at"
        const val KEY_SLIDESHOW_SCOPE = "slideshow_scope"
        const val KEY_SLIDESHOW_PLAYLIST = "slideshow_playlist_ids"
        const val KEY_PAIR_CODE = "pair_code"
        const val KEY_PROPS_PREFIX = "wp_props_"
        const val KEY_TRANSFORM_PREFIX = "wp_transform_"

        fun normalizeRotation(deg: Float): Float {
            var r = deg % 360f
            if (r > 180f) r -= 360f
            if (r < -180f) r += 360f
            return r
        }
    }
}

data class ViewportTransform(
    val scale: Float = 1f,
    val offsetX: Float = 0f,
    val offsetY: Float = 0f,
    val rotation: Float = 0f,
) {
    val isIdentity: Boolean
        get() = kotlin.math.abs(scale - 1f) < 0.005f &&
            kotlin.math.abs(offsetX) < 0.001f &&
            kotlin.math.abs(offsetY) < 0.001f &&
            kotlin.math.abs(rotation) < 0.25f

    fun sanitized(): ViewportTransform = ViewportTransform(
        scale = scale.coerceIn(0.25f, 6.0f),
        offsetX = offsetX.coerceIn(-1.5f, 1.5f),
        offsetY = offsetY.coerceIn(-1.5f, 1.5f),
        rotation = PrefsStore.normalizeRotation(rotation),
    )
}
