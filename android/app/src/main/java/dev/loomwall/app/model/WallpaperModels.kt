package dev.loomwall.app.model

import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.Locale

data class ComboOption(
    val label: String,
    val value: String,
)

sealed class WallpaperProp(
    val key: String,
    val label: String,
    val order: Int,
) {
    class SliderProp(
        key: String,
        label: String,
        order: Int,
        val defaultValue: Float,
        val min: Float,
        val max: Float,
        val isFraction: Boolean,
    ) : WallpaperProp(key, label, order)

    class BoolProp(
        key: String,
        label: String,
        order: Int,
        val defaultValue: Boolean,
    ) : WallpaperProp(key, label, order)

    class ComboProp(
        key: String,
        label: String,
        order: Int,
        val defaultValue: String,
        val options: List<ComboOption>,
    ) : WallpaperProp(key, label, order)

    class TextProp(
        key: String,
        label: String,
        order: Int,
        val defaultValue: String,
    ) : WallpaperProp(key, label, order)
}

data class WallpaperItem(
    val id: String,
    val title: String,
    val entryFile: String,
    val previewFile: String?,
    val dirPath: String,
    val sizeBytes: Long,
    val addedAt: Long,
    val source: String,
    val propsCount: Int,
) {
    val dir: File get() = File(dirPath)
    val virtualHost: String get() = "$id.loomwall.local"
}

object ProjectParser {

    fun parseProps(projectJsonFile: File): List<WallpaperProp> {
        if (!projectJsonFile.isFile) return emptyList()
        return try {
            val root = JSONObject(projectJsonFile.readText(Charsets.UTF_8))
            val general = root.optJSONObject("general") ?: return emptyList()
            val properties = general.optJSONObject("properties") ?: return emptyList()
            val localization = pickLocalizationMap(general.optJSONObject("localization"))
            val result = mutableListOf<WallpaperProp>()

            val keys = properties.keys()
            while (keys.hasNext()) {
                val key = keys.next()
                val obj = properties.optJSONObject(key) ?: continue
                if (obj.has("editable") && !obj.optBoolean("editable", true)) continue
                val type = obj.optString("type").lowercase(Locale.ROOT)
                val rawText = obj.optString("text", key)
                val label = resolveText(rawText, localization)
                val order = obj.optInt("order", obj.optInt("index", 999))

                when (type) {
                    "slider" -> {
                        val min = obj.optDouble("min", 0.0).toFloat()
                        val max = obj.optDouble("max", 100.0).toFloat().coerceAtLeast(min + 1f)
                        val def = obj.optDouble("value", min.toDouble()).toFloat().coerceIn(min, max)
                        val frac = obj.optBoolean("fraction", false)
                        result.add(WallpaperProp.SliderProp(key, label, order, def, min, max, frac))
                    }
                    "bool" -> {
                        result.add(WallpaperProp.BoolProp(key, label, order, obj.optBoolean("value", false)))
                    }
                    "combo" -> {
                        val arr = obj.optJSONArray("options") ?: JSONArray()
                        val opts = mutableListOf<ComboOption>()
                        for (i in 0 until arr.length()) {
                            val item = arr.optJSONObject(i) ?: continue
                            val optLabel = resolveText(item.optString("label"), localization)
                            val optValue = item.optString("value")
                            opts.add(ComboOption(optLabel.ifBlank { optValue }, optValue))
                        }
                        if (opts.isNotEmpty()) {
                            val def = obj.optString("value", opts.first().value)
                            result.add(WallpaperProp.ComboProp(key, label, order, def, opts))
                        }
                    }
                    "textinput", "text" -> {
                        result.add(WallpaperProp.TextProp(key, label, order, obj.optString("value", "")))
                    }
                }
            }
            result.sortedBy { it.order }
        } catch (_: Throwable) {
            emptyList()
        }
    }

    private fun pickLocalizationMap(loc: JSONObject?): Map<String, String> {
        if (loc == null) return emptyMap()
        val lang = Locale.getDefault().language.lowercase(Locale.ROOT)
        val country = Locale.getDefault().country.lowercase(Locale.ROOT)
        val candidates = when {
            lang == "zh" && (country == "tw" || country == "hk") -> listOf("zh-cht", "zh-chs", "en-us")
            lang == "zh" -> listOf("zh-chs", "zh-cht", "en-us")
            else -> listOf("$lang-$country", lang, "en-us")
        }
        val picked = candidates.firstNotNullOfOrNull { loc.optJSONObject(it) } ?: return emptyMap()
        val map = mutableMapOf<String, String>()
        val keys = picked.keys()
        while (keys.hasNext()) {
            val k = keys.next()
            map[k] = picked.optString(k, "")
        }
        return map
    }

    private fun resolveText(raw: String, loc: Map<String, String>): String {
        val hit = loc[raw]
        return if (!hit.isNullOrBlank()) hit else raw
    }

    fun buildUserPropertiesPayload(
        props: List<WallpaperProp>,
        overrides: JSONObject,
    ): JSONObject {
        val out = JSONObject()
        for (prop in props) {
            val entry = JSONObject()
            when (prop) {
                is WallpaperProp.SliderProp -> {
                    val v = if (overrides.has(prop.key)) {
                        overrides.optDouble(prop.key, prop.defaultValue.toDouble())
                    } else {
                        prop.defaultValue.toDouble()
                    }
                    entry.put("value", if (prop.isFraction) v else v.toInt())
                }
                is WallpaperProp.BoolProp -> {
                    val v = if (overrides.has(prop.key)) {
                        overrides.optBoolean(prop.key, prop.defaultValue)
                    } else {
                        prop.defaultValue
                    }
                    entry.put("value", v)
                }
                is WallpaperProp.ComboProp -> {
                    val v = if (overrides.has(prop.key)) {
                        overrides.optString(prop.key, prop.defaultValue)
                    } else {
                        prop.defaultValue
                    }
                    entry.put("value", v)
                }
                is WallpaperProp.TextProp -> {
                    val v = if (overrides.has(prop.key)) {
                        overrides.optString(prop.key, prop.defaultValue)
                    } else {
                        prop.defaultValue
                    }
                    entry.put("value", v)
                }
            }
            out.put(prop.key, entry)
        }
        return out
    }
}
