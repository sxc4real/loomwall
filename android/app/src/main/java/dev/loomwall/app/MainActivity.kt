package dev.loomwall.app

import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.os.Bundle
import android.util.LruCache
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.Phonelink
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.loomwall.app.model.WallpaperItem
import dev.loomwall.app.ui.components.AmbientBackdrop
import dev.loomwall.app.ui.screens.ConnectScreen
import dev.loomwall.app.ui.screens.LibraryScreen
import dev.loomwall.app.ui.screens.OnboardingScreen
import dev.loomwall.app.ui.screens.SettingsScreen
import dev.loomwall.app.ui.theme.AmbientColor
import dev.loomwall.app.ui.theme.LoomColors
import dev.loomwall.app.ui.theme.LoomTheme
import dev.loomwall.app.ui.theme.LoomThemes
import dev.loomwall.app.ui.theme.requestMaxRefreshRate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream

private data class PendingZipImport(
    val tempFile: File,
    val title: String,
    val existingId: String,
)

private enum class LoomTab(val label: String, val icon: ImageVector) {
    Library("画廊", Icons.Rounded.GridView),
    Connect("配对", Icons.Rounded.Phonelink),
    Settings("设置", Icons.Rounded.Tune),
}

class MainActivity : ComponentActivity() {
    private val app: LoomWallApp get() = application as LoomWallApp

    @OptIn(ExperimentalMaterial3Api::class)
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        requestMaxRefreshRate()

        handleIncomingZip(intent)

        setContent {
            var themeId by remember { mutableStateOf(app.prefs.themeId) }
            val palette = LoomThemes.byId(themeId)
            val coverCache = remember {
                val maxKb = (Runtime.getRuntime().maxMemory() / 1024L).toInt()
                val cacheKb = (maxKb / 6).coerceIn(16 * 1024, 64 * 1024)
                object : LruCache<String, Bitmap>(cacheKb) {
                    override fun sizeOf(key: String, value: Bitmap): Int =
                        (value.byteCount / 1024).coerceAtLeast(1)
                }
            }
            val scope = rememberCoroutineScope()

            var tab by remember { mutableStateOf(LoomTab.Library) }
            var items by remember { mutableStateOf(app.repo.listAll()) }
            var activeId by remember { mutableStateOf(app.prefs.activeWallpaperId) }
            var pairCode by remember { mutableStateOf(app.prefs.pairCode) }
            var sortOrder by remember { mutableStateOf(app.prefs.librarySort) }
            var serverRunning by remember { mutableStateOf(app.serverRunning) }
            var serverPort by remember { mutableIntStateOf(app.serverPort) }
            var transferTitle by remember { mutableStateOf<String?>(null) }
            var transferPercent by remember { mutableIntStateOf(0) }
            var pendingImport by remember { mutableStateOf<PendingZipImport?>(null) }

            // Only show onboarding on genuinely fresh installs with an empty library
            var showOnboarding by remember {
                val shouldShow = !app.prefs.onboardingDone && items.isEmpty()
                if (!app.prefs.onboardingDone && items.isNotEmpty()) {
                    app.prefs.onboardingDone = true
                }
                mutableStateOf(shouldShow)
            }

            val featured = remember(items, activeId) {
                items.firstOrNull { it.id == activeId } ?: items.firstOrNull()
            }
            var ambientTint by remember(palette.id) { mutableStateOf(palette.ambientDefault) }

            LaunchedEffect(featured?.id, featured?.previewFile, palette.id) {
                if (featured != null) {
                    ambientTint = withContext(Dispatchers.IO) {
                        val bmp = coverCache.get(featured.id) ?: app.repo.decodeCover(featured, 200)
                        AmbientColor.extract(bmp, palette.ambientDefault)
                    }
                } else {
                    ambientTint = palette.ambientDefault
                }
            }

            DisposableEffect(Unit) {
                val listener = object : LoomWallApp.UiEventListener {
                    override fun onLibraryChanged() {
                        items = app.repo.listAll()
                        activeId = app.prefs.activeWallpaperId
                    }

                    override fun onServerStateChanged(running: Boolean, port: Int, error: String?) {
                        serverRunning = running
                        serverPort = port
                    }

                    override fun onTransferProgress(title: String, percent: Int) {
                        transferTitle = if (percent >= 100) null else title
                        transferPercent = percent
                    }

                    override fun onTransferFinished(item: WallpaperItem) {
                        transferTitle = null
                        coverCache.remove(item.id)
                        Toast.makeText(this@MainActivity, "已接收：${item.title}", Toast.LENGTH_SHORT).show()
                    }

                    override fun onTransferError(message: String) {
                        transferTitle = null
                        Toast.makeText(this@MainActivity, "传输失败：$message", Toast.LENGTH_LONG).show()
                    }
                }
                app.addUiListener(listener)
                onDispose { app.removeUiListener(listener) }
            }

            val pickZip = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
                if (uri != null) {
                    scope.launch {
                        val dup = prepareZipImport(uri)
                        if (dup != null) pendingImport = dup
                    }
                }
            }

            LoomTheme(palette = palette) {
                if (showOnboarding) {
                    OnboardingScreen(
                        onFinish = {
                            app.prefs.onboardingDone = true
                            showOnboarding = false
                        },
                    )
                    return@LoomTheme
                }

                Box(Modifier.fillMaxSize()) {
                    AmbientBackdrop(tint = ambientTint)

                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .statusBarsPadding(),
                    ) {
                        AnimatedContent(
                            targetState = tab,
                            transitionSpec = {
                                (fadeIn(tween(220)) + slideInVertically(tween(220)) { it / 28 }) togetherWith
                                    fadeOut(tween(150))
                            },
                            label = "tabSwitch",
                        ) { currentTab ->
                            when (currentTab) {
                                LoomTab.Library -> LibraryScreen(
                                    items = items,
                                    activeId = activeId,
                                    sortOrder = sortOrder,
                                    onSortChange = { newSort ->
                                        sortOrder = newSort
                                        app.prefs.librarySort = newSort
                                    },
                                    transferTitle = transferTitle,
                                    transferPercent = transferPercent,
                                    repo = app.repo,
                                    coverCache = coverCache,
                                    onOpenPreview = { wp ->
                                        startActivity(
                                            Intent(this@MainActivity, PreviewActivity::class.java)
                                                .putExtra(PreviewActivity.EXTRA_WALLPAPER_ID, wp.id)
                                        )
                                    },
                                    onImportZip = {
                                        pickZip.launch(arrayOf("application/zip", "application/x-zip-compressed", "application/octet-stream"))
                                    },
                                    onGoConnect = { tab = LoomTab.Connect },
                                    onRename = { wp, newTitle ->
                                        app.repo.rename(wp.id, newTitle)
                                        app.notifyLibraryChanged()
                                    },
                                    onDelete = { wp ->
                                        app.repo.delete(wp.id)
                                        coverCache.remove(wp.id)
                                        val pl = app.prefs.slideshowPlaylistIds
                                        if (wp.id in pl) app.prefs.slideshowPlaylistIds = pl - wp.id
                                        if (app.prefs.activeWallpaperId == wp.id) app.prefs.activeWallpaperId = null
                                        app.notifyLibraryChanged()
                                    },
                                    onDeleteBatch = { ids ->
                                        if (ids.isNotEmpty()) {
                                            app.repo.deleteBatch(ids)
                                            ids.forEach { coverCache.remove(it) }
                                            val pl = app.prefs.slideshowPlaylistIds
                                            val pruned = pl - ids.toSet()
                                            if (pruned.size != pl.size) app.prefs.slideshowPlaylistIds = pruned
                                            if (app.prefs.activeWallpaperId in ids) {
                                                app.prefs.activeWallpaperId = null
                                            }
                                            app.notifyLibraryChanged()
                                            Toast.makeText(
                                                this@MainActivity,
                                                "已删除 ${ids.size} 张壁纸",
                                                Toast.LENGTH_SHORT,
                                            ).show()
                                        }
                                    },
                                )

                                LoomTab.Connect -> ConnectScreen(
                                    serverRunning = serverRunning,
                                    serverPort = serverPort,
                                    pairCode = pairCode,
                                    onRotateCode = {
                                        pairCode = app.prefs.rotatePairCode()
                                    },
                                )

                                LoomTab.Settings -> SettingsScreen(
                                    prefs = app.prefs,
                                    items = items,
                                    repo = app.repo,
                                    coverCache = coverCache,
                                    wallpaperCount = items.size,
                                    totalBytes = remember(items) { items.sumOf { it.sizeBytes } },
                                    currentThemeId = themeId,
                                    onThemeChange = { newId ->
                                        themeId = newId
                                        app.prefs.themeId = newId
                                    },
                                    onShowOnboarding = { showOnboarding = true },
                                )
                            }
                        }
                    }

                    // Clean hairline bottom navigation bar
                    BottomBar(
                        current = tab,
                        onSelect = { tab = it },
                        modifier = Modifier.align(Alignment.BottomCenter),
                    )
                }

                pendingImport?.let { dup ->
                    val p = LoomColors
                    ModalBottomSheet(
                        onDismissRequest = {
                            dup.tempFile.delete()
                            pendingImport = null
                        },
                        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
                        containerColor = p.surface,
                        contentColor = p.textPrimary,
                        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .navigationBarsPadding()
                                .padding(start = 24.dp, end = 24.dp, bottom = 28.dp),
                        ) {
                            Text("已存在同名壁纸", color = p.textPrimary, fontSize = 19.sp, fontWeight = FontWeight.Bold)
                            Spacer(Modifier.height(8.dp))
                            Text(
                                text = "壁纸库中已有「${dup.title}」，选择覆盖更新可保留已调节的参数。",
                                color = p.textSecondary,
                                fontSize = 13.5.sp,
                                lineHeight = 20.sp,
                            )
                            Spacer(Modifier.height(22.dp))
                            Button(
                                onClick = {
                                    pendingImport = null
                                    scope.launch {
                                        finalizeTempZipImport(dup.tempFile, dup.title, dup.existingId, coverCache)
                                    }
                                },
                                shape = RoundedCornerShape(999.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = p.accent, contentColor = p.onAccent),
                                modifier = Modifier.fillMaxWidth().height(48.dp),
                            ) {
                                Text("覆盖更新（保留参数）", fontWeight = FontWeight.SemiBold)
                            }
                            Spacer(Modifier.height(10.dp))
                            Button(
                                onClick = {
                                    pendingImport = null
                                    scope.launch {
                                        finalizeTempZipImport(dup.tempFile, dup.title, null, coverCache)
                                    }
                                },
                                shape = RoundedCornerShape(999.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = p.surfaceHigh, contentColor = p.textPrimary),
                                modifier = Modifier.fillMaxWidth().height(48.dp),
                            ) {
                                Text("另存为新壁纸", fontWeight = FontWeight.Medium)
                            }
                        }
                    }
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        requestMaxRefreshRate()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIncomingZip(intent)
    }

    private fun handleIncomingZip(intent: Intent?) {
        val uri = intent?.data ?: return
        if (intent.action == Intent.ACTION_VIEW) {
            Thread {
                try {
                    contentResolver.openInputStream(uri)?.use { stream ->
                        app.repo.importFromZipStream(stream, source = "local", fallbackTitle = uri.lastPathSegment?.substringBeforeLast('.'))
                    }
                    app.notifyLibraryChanged()
                } catch (_: Throwable) {
                }
            }.start()
        }
    }

    private suspend fun prepareZipImport(uri: Uri): PendingZipImport? {
        val tmp = File(cacheDir, "pick_${System.currentTimeMillis()}.zip")
        return try {
            val fallback = uri.lastPathSegment?.substringBeforeLast('.')
            val dupCheck = withContext(Dispatchers.IO) {
                contentResolver.openInputStream(uri)?.use { input ->
                    FileOutputStream(tmp).use { out -> input.copyTo(out) }
                } ?: throw IllegalStateException("无法读取所选文件")
                val title = app.repo.peekZipTitle(tmp, fallback)
                val existing = app.repo.findByTitle(title)
                Triple(title, existing, fallback)
            }
            val (title, existing, _) = dupCheck
            if (existing != null) {
                PendingZipImport(tmp, existing.title, existing.id)
            } else {
                val item = withContext(Dispatchers.IO) {
                    app.repo.importFromZipFile(tmp, source = "local", fallbackTitle = title)
                }
                tmp.delete()
                app.notifyLibraryChanged()
                Toast.makeText(this, "已导入：${item.title}", Toast.LENGTH_SHORT).show()
                null
            }
        } catch (t: Throwable) {
            tmp.delete()
            Toast.makeText(this, "导入失败：${t.message}", Toast.LENGTH_LONG).show()
            null
        }
    }

    private suspend fun finalizeTempZipImport(
        tmp: File,
        fallbackTitle: String,
        replaceExistingId: String?,
        coverCache: LruCache<String, Bitmap>,
    ) {
        try {
            val item = withContext(Dispatchers.IO) {
                app.repo.importFromZipFile(
                    tmp,
                    source = "local",
                    fallbackTitle = fallbackTitle,
                    replaceExistingId = replaceExistingId,
                )
            }
            coverCache.remove(item.id)
            app.notifyLibraryChanged()
            val prefix = if (replaceExistingId != null) "已覆盖更新：" else "已导入："
            Toast.makeText(this, "$prefix${item.title}", Toast.LENGTH_SHORT).show()
        } catch (t: Throwable) {
            Toast.makeText(this, "导入失败：${t.message}", Toast.LENGTH_LONG).show()
        } finally {
            tmp.delete()
        }
    }
}

@Composable
private fun BottomBar(
    current: LoomTab,
    onSelect: (LoomTab) -> Unit,
    modifier: Modifier = Modifier,
) {
    val p = LoomColors
    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(p.navBg),
    ) {
        HorizontalDivider(color = p.divider, thickness = 0.7.dp)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .height(60.dp),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            LoomTab.entries.forEach { t ->
                val active = t == current
                val color = if (active) p.textPrimary else p.textTertiary
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClick = { onSelect(t) },
                        )
                        .padding(vertical = 6.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Icon(
                        imageVector = t.icon,
                        contentDescription = t.label,
                        tint = color,
                        modifier = Modifier.size(22.dp),
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = t.label,
                        color = color,
                        fontSize = 10.5.sp,
                        fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                    )
                }
            }
        }
    }
}
