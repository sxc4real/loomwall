package dev.loomwall.app.render

import android.net.Uri
import android.webkit.WebResourceResponse
import dev.loomwall.app.model.WallpaperItem
import java.io.ByteArrayInputStream
import java.io.File
import java.io.FileInputStream
import java.net.URLDecoder
import java.util.Locale

class WebAssetInterceptor(
    private val item: WallpaperItem,
    private val targetFps: Int,
    private val audioEnabled: Boolean,
    private val renderWidthPx: Int = 0,
    private val renderHeightPx: Int = 0,
    private val density: Float = 1f,
) {
    private val canonicalRoot: String = item.dir.canonicalPath + File.separator

    fun intercept(uri: Uri?): WebResourceResponse? {
        if (uri == null) return null
        val host = uri.host ?: return null
        if (!host.equals(item.virtualHost, ignoreCase = true)) return null

        val encodedPath = uri.encodedPath ?: "/"
        val decoded = try {
            URLDecoder.decode(encodedPath, "UTF-8")
        } catch (_: Throwable) {
            encodedPath
        }.trimStart('/')

        val rel = if (decoded.isBlank()) item.entryFile else decoded
        if (rel.contains("..")) return notFound()

        val file = File(item.dir, rel)
        return try {
            if (!file.canonicalPath.startsWith(canonicalRoot) || !file.isFile) {
                return notFound()
            }
            val mime = guessMime(file.name)
            val headers = mapOf(
                "Access-Control-Allow-Origin" to "*",
                "Cache-Control" to "no-store",
            )
            if (rel.equals(item.entryFile, ignoreCase = true) && mime == "text/html") {
                val html = file.readText(Charsets.UTF_8)
                val injected = MediaGuard.injectIntoHtml(
                    rawHtml = html,
                    scriptBlock = MediaGuard.buildBootstrapScript(targetFps, audioEnabled),
                    targetWidthPx = renderWidthPx,
                    targetHeightPx = renderHeightPx,
                    density = density,
                )
                WebResourceResponse(
                    "text/html",
                    "UTF-8",
                    200,
                    "OK",
                    headers,
                    ByteArrayInputStream(injected.toByteArray(Charsets.UTF_8))
                )
            } else {
                WebResourceResponse(
                    mime,
                    if (isTextMime(mime)) "UTF-8" else null,
                    200,
                    "OK",
                    headers,
                    FileInputStream(file)
                )
            }
        } catch (_: Throwable) {
            notFound()
        }
    }

    private fun notFound(): WebResourceResponse =
        WebResourceResponse("text/plain", "UTF-8", 404, "Not Found", emptyMap(), ByteArrayInputStream(ByteArray(0)))

    private fun isTextMime(mime: String): Boolean =
        mime.startsWith("text/") || mime == "application/javascript" || mime == "application/json"

    private fun guessMime(name: String): String {
        val ext = name.substringAfterLast('.', "").lowercase(Locale.ROOT)
        return when (ext) {
            "html", "htm" -> "text/html"
            "js", "mjs" -> "application/javascript"
            "css" -> "text/css"
            "json" -> "application/json"
            "png" -> "image/png"
            "jpg", "jpeg" -> "image/jpeg"
            "webp" -> "image/webp"
            "gif" -> "image/gif"
            "svg" -> "image/svg+xml"
            "wasm" -> "application/wasm"
            "wav" -> "audio/wav"
            "mp3" -> "audio/mpeg"
            "ogg" -> "audio/ogg"
            "m4a" -> "audio/mp4"
            "mp4" -> "video/mp4"
            "webm" -> "video/webm"
            "atlas", "txt", "moc3" -> "text/plain"
            "skel", "bin" -> "application/octet-stream"
            "ttf" -> "font/ttf"
            "woff2" -> "font/woff2"
            else -> "application/octet-stream"
        }
    }
}
