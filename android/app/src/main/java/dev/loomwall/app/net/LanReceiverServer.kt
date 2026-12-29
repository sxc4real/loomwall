package dev.loomwall.app.net

import android.content.Context
import android.os.Build
import dev.loomwall.app.data.PrefsStore
import dev.loomwall.app.data.WallpaperRepository
import dev.loomwall.app.model.WallpaperItem
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.OutputStream
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketTimeoutException
import java.net.URLDecoder
import java.util.Locale
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Lightweight embedded LAN HTTP/1.1 receiver on port 38470.
 * Endpoints:
 *   GET  /api/ping                  -> device info (no pairing code leaked)
 *   POST /api/upload?code=123456&title=... -> raw ZIP body (application/zip or octet-stream)
 */
class LanReceiverServer(
    private val context: Context,
    private val prefs: PrefsStore,
    private val repo: WallpaperRepository,
    private val listener: Listener,
) {
    interface Listener {
        fun onServerStateChanged(running: Boolean, port: Int, error: String?)
        fun onTransferProgress(title: String, percent: Int)
        fun onWallpaperReceived(item: WallpaperItem)
        fun onTransferError(message: String)
    }

    private val running = AtomicBoolean(false)
    private var serverSocket: ServerSocket? = null
    private val executor = Executors.newCachedThreadPool()
    @Volatile
    var port: Int = DEFAULT_PORT
        private set

    fun isRunning(): Boolean = running.get()

    fun start() {
        if (!running.compareAndSet(false, true)) return
        Thread({
            try {
                val ss = ServerSocket().apply {
                    reuseAddress = true
                    bind(InetSocketAddress(DEFAULT_PORT))
                }
                serverSocket = ss
                port = ss.localPort
                listener.onServerStateChanged(true, port, null)

                while (running.get()) {
                    val client = ss.accept()
                    executor.execute { handleClient(client) }
                }
            } catch (t: Throwable) {
                if (running.get()) {
                    listener.onServerStateChanged(false, port, t.message ?: "启动失败")
                }
            } finally {
                running.set(false)
                try { serverSocket?.close() } catch (_: Throwable) {}
                serverSocket = null
            }
        }, "LoomWall-LanServer").apply {
            isDaemon = true
            start()
        }
    }

    fun stop() {
        running.set(false)
        try { serverSocket?.close() } catch (_: Throwable) {}
        serverSocket = null
    }

    private fun handleClient(socket: Socket) {
        try {
            socket.use { s ->
                s.soTimeout = 60_000
                val input = BufferedInputStream(s.getInputStream())
                val output = s.getOutputStream()

                val headerBytes = readHeaders(input) ?: return
            val headerText = String(headerBytes, Charsets.ISO_8859_1)
            val lines = headerText.split("\r\n")
            if (lines.isEmpty()) return

            val reqParts = lines[0].split(" ")
            if (reqParts.size < 2) {
                sendJson(output, 400, JSONObject().put("ok", false).put("error", "Bad Request"))
                return
            }
            val method = reqParts[0].uppercase(Locale.ROOT)
            val fullTarget = reqParts[1]
            val path = fullTarget.substringBefore('?')
            val query = parseQuery(fullTarget.substringAfter('?', ""))

            val headers = mutableMapOf<String, String>()
            for (i in 1 until lines.size) {
                val line = lines[i]
                val colon = line.indexOf(':')
                if (colon > 0) {
                    headers[line.substring(0, colon).trim().lowercase(Locale.ROOT)] =
                        line.substring(colon + 1).trim()
                }
            }

            if (method == "OPTIONS") {
                sendCorsEmpty(output)
                return
            }

            if (method == "GET" && (path == "/" || path == "/index.html")) {
                val deviceName = "${Build.MANUFACTURER} ${Build.MODEL}".trim()
                sendHtml(output, 200, WebUploadPage.render(deviceName, appVersion()))
                return
            }

            if (method == "GET" && path == "/api/check-title") {
                val queryTitle = query["title"]?.trim().orEmpty()
                val hit = repo.findByTitle(queryTitle)
                val info = JSONObject()
                    .put("ok", true)
                    .put("exists", hit != null)
                if (hit != null) {
                    info.put("title", hit.title)
                }
                sendJson(output, 200, info)
                return
            }

            if (method == "GET" && path == "/api/ping") {
                val info = JSONObject()
                    .put("ok", true)
                    .put("service", "loomwall")
                    .put("version", appVersion())
                    .put("name", "${Build.MANUFACTURER} ${Build.MODEL}".trim())
                    .put("host", NetworkUtils.getLocalIpv4(context))
                    .put("port", port)
                sendJson(output, 200, info)
                return
            }

            if (method == "POST" && path == "/api/upload") {
                val code = headers["x-pairing-code"] ?: query["code"] ?: ""
                if (code != prefs.pairCode) {
                    listener.onTransferError("收到未授权推送（配对码不匹配）")
                    sendJson(output, 403, JSONObject().put("ok", false).put("error", "配对码错误"))
                    return
                }
                val contentLength = headers["content-length"]?.toLongOrNull() ?: -1L
                if (contentLength <= 0L || contentLength > MAX_UPLOAD_BYTES) {
                    sendJson(output, 400, JSONObject().put("ok", false).put("error", "无效的文件大小"))
                    return
                }
                val title = headers["x-wallpaper-title"]?.let { safeDecode(it) }
                    ?: query["title"]
                    ?: "电脑推送壁纸"
                val replaceFlag = headers["x-replace-existing"]?.equals("true", true) == true ||
                    query["replace"] == "1"

                val tmpZip = File(context.cacheDir, "recv_${System.currentTimeMillis()}.zip")
                try {
                    listener.onTransferProgress(title, 1)
                    var received = 0L
                    var lastPct = 1
                    FileOutputStream(tmpZip).use { fos ->
                        val buf = ByteArray(32 * 1024)
                        while (received < contentLength) {
                            val remain = (contentLength - received).coerceAtMost(buf.size.toLong()).toInt()
                            val n = input.read(buf, 0, remain)
                            if (n <= 0) break
                            fos.write(buf, 0, n)
                            received += n
                            val pct = ((received * 100L) / contentLength).toInt().coerceIn(1, 99)
                            if (pct >= lastPct + 3 || pct == 99) {
                                lastPct = pct
                                listener.onTransferProgress(title, pct)
                            }
                        }
                    }
                    if (received < contentLength) {
                        throw IllegalStateException("传输中断（收到 $received / $contentLength 字节）")
                    }
                    val replaceId = if (replaceFlag) {
                        val guessedTitle = repo.peekZipTitle(tmpZip, fallbackTitle = title)
                        repo.findByTitle(guessedTitle)?.id ?: repo.findByTitle(title)?.id
                    } else null
                    val item = repo.importFromZipFile(
                        tmpZip,
                        source = "lan",
                        fallbackTitle = title,
                        replaceExistingId = replaceId,
                    )
                    listener.onTransferProgress(item.title, 100)
                    listener.onWallpaperReceived(item)
                    sendJson(
                        output,
                        200,
                        JSONObject()
                            .put("ok", true)
                            .put("id", item.id)
                            .put("title", item.title)
                            .put("replaced", replaceId != null)
                            .put("sizeBytes", item.sizeBytes)
                    )
                } catch (t: Throwable) {
                    val msg = t.message ?: "导入失败"
                    listener.onTransferError(msg)
                    sendJson(output, 500, JSONObject().put("ok", false).put("error", msg))
                } finally {
                    tmpZip.delete()
                }
                return
            }

            sendJson(output, 404, JSONObject().put("ok", false).put("error", "Not Found"))
            }
        } catch (_: SocketTimeoutException) {
            // Browsers routinely open idle speculative/keep-alive sockets; ignore timeouts cleanly.
        } catch (_: IOException) {
            // Client disconnected early.
        } catch (_: Throwable) {
            // Prevent any stray malformed request from crashing the app process.
        }
    }

    private fun readHeaders(input: BufferedInputStream): ByteArray? {
        val out = ByteArrayOutputStream()
        var state = 0
        while (out.size() < 16384) {
            val b = input.read()
            if (b < 0) return null
            out.write(b)
            state = when {
                state == 0 && b == '\r'.code -> 1
                state == 1 && b == '\n'.code -> 2
                state == 2 && b == '\r'.code -> 3
                state == 3 && b == '\n'.code -> return out.toByteArray()
                b == '\r'.code -> 1
                else -> 0
            }
        }
        return null
    }

    private fun parseQuery(q: String): Map<String, String> {
        if (q.isBlank()) return emptyMap()
        val map = mutableMapOf<String, String>()
        for (pair in q.split('&')) {
            val eq = pair.indexOf('=')
            if (eq > 0) {
                val k = safeDecode(pair.substring(0, eq))
                val v = safeDecode(pair.substring(eq + 1))
                map[k] = v
            }
        }
        return map
    }

    private fun safeDecode(raw: String): String =
        try { URLDecoder.decode(raw, "UTF-8") } catch (_: Throwable) { raw }

    private fun sendCorsEmpty(output: OutputStream) {
        val resp = "HTTP/1.1 204 No Content\r\n" +
            "Access-Control-Allow-Origin: *\r\n" +
            "Access-Control-Allow-Methods: GET, POST, OPTIONS\r\n" +
            "Access-Control-Allow-Headers: Content-Type, X-Pairing-Code, X-Wallpaper-Title, X-Replace-Existing\r\n" +
            "Connection: close\r\n\r\n"
        output.write(resp.toByteArray(Charsets.ISO_8859_1))
        output.flush()
    }

    private fun sendHtml(output: OutputStream, status: Int, html: String) {
        val text = if (status == 200) "OK" else "Error"
        val bytes = html.toByteArray(Charsets.UTF_8)
        val header = "HTTP/1.1 $status $text\r\n" +
            "Content-Type: text/html; charset=utf-8\r\n" +
            "Cache-Control: no-store\r\n" +
            "Content-Length: ${bytes.size}\r\n" +
            "Connection: close\r\n\r\n"
        output.write(header.toByteArray(Charsets.ISO_8859_1))
        output.write(bytes)
        output.flush()
    }

    private fun sendJson(output: OutputStream, status: Int, body: JSONObject) {
        val text = when (status) {
            200 -> "OK"
            400 -> "Bad Request"
            403 -> "Forbidden"
            404 -> "Not Found"
            else -> "Internal Server Error"
        }
        val bytes = body.toString().toByteArray(Charsets.UTF_8)
        val header = "HTTP/1.1 $status $text\r\n" +
            "Content-Type: application/json; charset=utf-8\r\n" +
            "Access-Control-Allow-Origin: *\r\n" +
            "Content-Length: ${bytes.size}\r\n" +
            "Connection: close\r\n\r\n"
        output.write(header.toByteArray(Charsets.ISO_8859_1))
        output.write(bytes)
        output.flush()
    }

    private fun appVersion(): String = try {
        context.packageManager.getPackageInfo(context.packageName, 0).versionName ?: "unknown"
    } catch (_: Throwable) {
        "unknown"
    }

    companion object {
        const val DEFAULT_PORT = 38470
        private const val MAX_UPLOAD_BYTES = 250L * 1024L * 1024L
    }
}
