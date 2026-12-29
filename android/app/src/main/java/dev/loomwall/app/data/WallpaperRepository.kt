package dev.loomwall.app.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import dev.loomwall.app.model.ProjectParser
import dev.loomwall.app.model.WallpaperItem
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.InputStream
import java.security.MessageDigest
import java.util.Locale
import java.util.UUID
import java.util.zip.ZipInputStream

class WallpaperRepository(private val context: Context) {

    private val wallpapersRoot: File = File(context.filesDir, "wallpapers").apply { mkdirs() }
    private val indexFile: File = File(context.filesDir, "library_index.json")

    @Synchronized
    fun listAll(): List<WallpaperItem> {
        if (!indexFile.isFile) return emptyList()
        return try {
            val arr = JSONArray(indexFile.readText(Charsets.UTF_8))
            val out = mutableListOf<WallpaperItem>()
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val id = obj.optString("id")
                val dir = File(wallpapersRoot, id)
                if (!dir.isDirectory) continue
                out.add(
                    WallpaperItem(
                        id = id,
                        title = obj.optString("title", id),
                        entryFile = obj.optString("entryFile", "index.html"),
                        previewFile = obj.optString("previewFile").takeIf { it.isNotBlank() },
                        dirPath = dir.absolutePath,
                        sizeBytes = obj.optLong("sizeBytes", 0L),
                        addedAt = obj.optLong("addedAt", System.currentTimeMillis()),
                        source = obj.optString("source", "local"),
                        propsCount = obj.optInt("propsCount", 0),
                    )
                )
            }
            out.sortedByDescending { it.addedAt }
        } catch (_: Throwable) {
            emptyList()
        }
    }

    fun getById(id: String?): WallpaperItem? {
        if (id.isNullOrBlank()) return null
        return listAll().firstOrNull { it.id == id }
    }

    fun findByTitle(title: String?): WallpaperItem? {
        val clean = title?.trim().orEmpty()
        if (clean.isEmpty()) return null
        return listAll().firstOrNull { it.title.trim().equals(clean, ignoreCase = true) }
    }

    /**
     * Reads only the title declared in project.json inside a ZIP file without extracting all assets,
     * used for duplicate-name detection before importing.
     */
    fun peekZipTitle(zipFile: File, fallbackTitle: String? = null): String {
        try {
            FileInputStream(zipFile).use { fis ->
                ZipInputStream(BufferedInputStream(fis)).use { zis ->
                    val buf = ByteArray(4096)
                    while (true) {
                        val entry = zis.nextEntry ?: break
                        val norm = entry.name.replace('\\', '/').trimStart('/')
                        if (!entry.isDirectory && norm.substringAfterLast('/').equals("project.json", true)) {
                            val parts = norm.split('/').filter { it.isNotBlank() && it != "__MACOSX" }
                            if (parts.size <= 2) {
                                val out = java.io.ByteArrayOutputStream()
                                var total = 0
                                while (total < 128 * 1024) {
                                    val n = zis.read(buf)
                                    if (n <= 0) break
                                    out.write(buf, 0, n)
                                    total += n
                                }
                                val raw = out.toString("UTF-8").removePrefix("\uFEFF")
                                val title = JSONObject(raw).optString("title").trim()
                                if (title.isNotEmpty()) return title
                            }
                        }
                        zis.closeEntry()
                    }
                }
            }
        } catch (_: Throwable) {
        }
        return fallbackTitle?.trim()?.takeIf { it.isNotEmpty() } ?: zipFile.nameWithoutExtension
    }

    fun totalStorageBytes(): Long = listAll().sumOf { it.sizeBytes }

    @Synchronized
    fun importFromZipStream(
        input: InputStream,
        source: String,
        fallbackTitle: String? = null,
        replaceExistingId: String? = null,
    ): WallpaperItem {
        val tempId = "lw_" + UUID.randomUUID().toString().replace("-", "").take(12)
        val staging = File(wallpapersRoot, "_tmp_$tempId").apply { mkdirs() }
        val replacingItem = if (!replaceExistingId.isNullOrBlank()) getById(replaceExistingId) else null
        val finalId = replacingItem?.id ?: tempId
        val finalDir = File(wallpapersRoot, finalId)
        val backupDir = File(wallpapersRoot, "_bak_$tempId")

        var fileCount = 0
        var totalBytes = 0L

        try {
            val canonicalRoot = staging.canonicalPath + File.separator
            ZipInputStream(BufferedInputStream(input)).use { zis ->
                val buf = ByteArray(16 * 1024)
                while (true) {
                    val entry = zis.nextEntry ?: break
                    val rawName = entry.name.replace('\\', '/')
                    if (rawName.isBlank() || rawName.startsWith("/") || rawName.contains("..")) {
                        zis.closeEntry()
                        continue
                    }
                    if (entry.isDirectory) {
                        File(staging, rawName).mkdirs()
                        zis.closeEntry()
                        continue
                    }
                    fileCount++
                    if (fileCount > MAX_FILES) {
                        throw IllegalStateException("ZIP 文件数量超过限制（>$MAX_FILES）")
                    }
                    val target = File(staging, rawName)
                    if (!target.canonicalPath.startsWith(canonicalRoot)) {
                        throw IllegalStateException("ZIP 包含非法路径：$rawName")
                    }
                    target.parentFile?.mkdirs()
                    FileOutputStream(target).use { fos ->
                        while (true) {
                            val n = zis.read(buf)
                            if (n <= 0) break
                            totalBytes += n
                            if (totalBytes > MAX_UNCOMPRESSED_BYTES) {
                                throw IllegalStateException("ZIP 解压体积超过限制（>300 MB）")
                            }
                            fos.write(buf, 0, n)
                        }
                    }
                    zis.closeEntry()
                }
            }

            // Support ZIP wrapped in a single top-level directory
            val projectRoot = findProjectRoot(staging)
                ?: throw IllegalStateException("ZIP 中找不到 index.html 或 project.json")

            val projectJsonFile = File(projectRoot, "project.json")
            var title = fallbackTitle?.takeIf { it.isNotBlank() } ?: "网页壁纸"
            var entryFile = "index.html"
            var previewName: String? = null

            if (projectJsonFile.isFile) {
                val pj = JSONObject(projectJsonFile.readText(Charsets.UTF_8).removePrefix("\uFEFF"))
                val type = pj.optString("type", "web").lowercase(Locale.ROOT)
                if (type.isNotBlank() && type != "web") {
                    throw IllegalStateException("暂不支持 $type 类型壁纸（如 scene / video），请导入 web 网页壁纸")
                }
                pj.optString("title").takeIf { it.isNotBlank() }?.let { title = it }
                pj.optString("file").takeIf { it.isNotBlank() && !it.contains("..") }?.let { entryFile = it }
                pj.optString("preview").takeIf { it.isNotBlank() && !it.contains("..") }?.let {
                    if (File(projectRoot, it).isFile) previewName = it
                }
            }

            if (!File(projectRoot, entryFile).isFile) {
                throw IllegalStateException("入口文件不存在：$entryFile")
            }

            if (previewName == null) {
                previewName = PREVIEW_CANDIDATES.firstOrNull { File(projectRoot, it).isFile }
            }

            // If replacing an existing wallpaper, move old dir aside first for safe rollback
            val hadExisting = replacingItem != null && finalDir.exists()
            if (hadExisting) {
                backupDir.deleteRecursively()
                if (!finalDir.renameTo(backupDir)) {
                    finalDir.deleteRecursively()
                }
            }

            // Move project root contents to finalDir
            if (projectRoot == staging) {
                if (!staging.renameTo(finalDir)) {
                    staging.copyRecursively(finalDir, overwrite = true)
                    staging.deleteRecursively()
                }
            } else {
                projectRoot.copyRecursively(finalDir, overwrite = true)
                staging.deleteRecursively()
            }

            // Auto-generate fallback gradient cover if ZIP lacked preview image
            if (previewName == null) {
                val gen = File(finalDir, "preview.jpg")
                generateFallbackCover(gen, title)
                previewName = gen.name
            }

            val propsCount = ProjectParser.parseProps(File(finalDir, "project.json")).size
            val item = WallpaperItem(
                id = finalId,
                title = title,
                entryFile = entryFile,
                previewFile = previewName,
                dirPath = finalDir.absolutePath,
                sizeBytes = totalBytes,
                addedAt = System.currentTimeMillis(),
                source = source,
                propsCount = propsCount,
            )

            val all = listAll().filterNot { it.id == finalId }.toMutableList()
            all.add(0, item)
            saveIndex(all)
            if (backupDir.exists()) backupDir.deleteRecursively()
            return item
        } catch (t: Throwable) {
            staging.deleteRecursively()
            if (backupDir.exists()) {
                finalDir.deleteRecursively()
                backupDir.renameTo(finalDir)
            } else if (replacingItem == null) {
                finalDir.deleteRecursively()
            }
            throw t
        }
    }

    @Synchronized
    fun importFromZipFile(
        zipFile: File,
        source: String,
        fallbackTitle: String? = null,
        replaceExistingId: String? = null,
    ): WallpaperItem {
        return FileInputStream(zipFile).use { fis ->
            importFromZipStream(
                fis,
                source,
                fallbackTitle ?: zipFile.nameWithoutExtension,
                replaceExistingId = replaceExistingId,
            )
        }
    }

    @Synchronized
    fun rename(id: String, newTitle: String) {
        val clean = newTitle.trim()
        if (clean.isEmpty()) return
        val updated = listAll().map { if (it.id == id) it.copy(title = clean) else it }
        saveIndex(updated)
    }

    @Synchronized
    fun delete(id: String) {
        val target = File(wallpapersRoot, id)
        if (target.exists()) target.deleteRecursively()
        val updated = listAll().filterNot { it.id == id }
        saveIndex(updated)
    }

    @Synchronized
    fun deleteBatch(ids: Collection<String>) {
        if (ids.isEmpty()) return
        val idSet = ids.toSet()
        for (id in idSet) {
            val target = File(wallpapersRoot, id)
            if (target.exists()) target.deleteRecursively()
        }
        val updated = listAll().filterNot { it.id in idSet }
        saveIndex(updated)
    }

    /**
     * Removes any orphaned temporary transfer/extraction files left behind if the
     * process was forcefully killed mid-import.
     */
    fun cleanupOrphanTempFiles() {
        try {
            wallpapersRoot.listFiles()?.forEach { f ->
                if (f.name.startsWith("_tmp_") || f.name.startsWith("_bak_")) {
                    f.deleteRecursively()
                }
            }
            context.cacheDir.listFiles()?.forEach { f ->
                if ((f.name.startsWith("recv_") || f.name.startsWith("pick_")) && f.name.endsWith(".zip")) {
                    f.delete()
                }
            }
        } catch (_: Throwable) {
        }
    }

    fun decodeCover(item: WallpaperItem, maxWidth: Int = 560): Bitmap? {
        val name = item.previewFile ?: return null
        val file = File(item.dir, name)
        if (!file.isFile) return null
        return try {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(file.absolutePath, bounds)
            var sample = 1
            while (bounds.outWidth / (sample * 2) >= maxWidth) sample *= 2
            val isOpaqueJpeg = name.endsWith(".jpg", true) || name.endsWith(".jpeg", true)
            val opts = BitmapFactory.Options().apply {
                inSampleSize = sample
                inPreferredConfig = if (isOpaqueJpeg) Bitmap.Config.RGB_565 else Bitmap.Config.ARGB_8888
            }
            BitmapFactory.decodeFile(file.absolutePath, opts)?.also { bmp ->
                try { bmp.prepareToDraw() } catch (_: Throwable) {}
            }
        } catch (_: Throwable) {
            null
        }
    }

    private fun findProjectRoot(root: File): File? {
        if (File(root, "index.html").isFile || File(root, "project.json").isFile) return root
        val children = root.listFiles()?.filter { it.isDirectory && !it.name.startsWith("__MACOSX") }
            ?: return null
        if (children.size == 1) {
            val sub = children.first()
            if (File(sub, "index.html").isFile || File(sub, "project.json").isFile) return sub
        }
        return null
    }

    private fun saveIndex(items: List<WallpaperItem>) {
        val arr = JSONArray()
        for (it in items) {
            arr.put(
                JSONObject()
                    .put("id", it.id)
                    .put("title", it.title)
                    .put("entryFile", it.entryFile)
                    .put("previewFile", it.previewFile ?: "")
                    .put("sizeBytes", it.sizeBytes)
                    .put("addedAt", it.addedAt)
                    .put("source", it.source)
                    .put("propsCount", it.propsCount)
            )
        }
        indexFile.writeText(arr.toString(2), Charsets.UTF_8)
    }

    private fun generateFallbackCover(dest: File, title: String) {
        val w = 720
        val h = 960
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val hash = MessageDigest.getInstance("MD5").digest(title.toByteArray(Charsets.UTF_8))
        val c1 = Color.HSVToColor(floatArrayOf(((hash[0].toInt() and 0xFF) * 360f / 255f), 0.55f, 0.42f))
        val c2 = Color.HSVToColor(floatArrayOf(((hash[1].toInt() and 0xFF) * 360f / 255f), 0.62f, 0.20f))

        val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(0f, 0f, w.toFloat(), h.toFloat(), c1, c2, Shader.TileMode.CLAMP)
        }
        canvas.drawRect(0f, 0f, w.toFloat(), h.toFloat(), bgPaint)

        val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = 46f
            textAlign = Paint.Align.CENTER
            isFakeBoldText = true
        }
        val label = if (title.length > 14) title.take(14) + "…" else title
        canvas.drawText(label, w / 2f, h / 2f, textPaint)

        FileOutputStream(dest).use { fos ->
            bmp.compress(Bitmap.CompressFormat.JPEG, 88, fos)
        }
        bmp.recycle()
    }

    companion object {
        private const val MAX_FILES = 4000
        private const val MAX_UNCOMPRESSED_BYTES = 300L * 1024L * 1024L
        private val PREVIEW_CANDIDATES = listOf(
            "preview.jpg", "preview.jpeg", "preview.png",
            "preview.webp", "preview.gif", "default.webp"
        )
    }
}
