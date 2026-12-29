package dev.loomwall.app.ui.screens

import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.provider.Settings
import android.util.LruCache
import android.webkit.CookieManager
import android.webkit.WebStorage
import android.webkit.WebView
import android.widget.Toast
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.loomwall.app.data.PrefsStore
import dev.loomwall.app.data.WallpaperRepository
import dev.loomwall.app.model.WallpaperItem
import dev.loomwall.app.ui.components.BouncyPressBox
import dev.loomwall.app.ui.components.InsetGroupCard
import dev.loomwall.app.ui.theme.LoomColors
import dev.loomwall.app.ui.theme.LoomThemes
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.Locale

private const val BILIBILI_HOME_URL = "https://space.bilibili.com/306397776"

private data class SlideshowOption(val minutes: Int, val label: String)

private val SlideshowOptions = listOf(
    SlideshowOption(0, "关闭"),
    SlideshowOption(15, "每 15 分钟"),
    SlideshowOption(30, "每 30 分钟"),
    SlideshowOption(60, "每 1 小时"),
    SlideshowOption(1440, "每天"),
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    prefs: PrefsStore,
    items: List<WallpaperItem>,
    repo: WallpaperRepository,
    coverCache: LruCache<String, Bitmap>,
    wallpaperCount: Int,
    totalBytes: Long,
    currentThemeId: String,
    onThemeChange: (String) -> Unit,
    onShowOnboarding: () -> Unit,
) {
    val p = LoomColors
    val ctx = LocalContext.current
    val appVersionLabel = remember(ctx) {
        try {
            "v" + (ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName ?: "unknown")
        } catch (_: Throwable) {
            "v?"
        }
    }
    var fps by remember { mutableFloatStateOf(prefs.targetFps.toFloat()) }
    var scale by remember { mutableFloatStateOf(prefs.renderScalePct.toFloat()) }
    var audio by remember { mutableStateOf(prefs.audioEnabled) }
    var slideshowMin by remember { mutableIntStateOf(prefs.slideshowIntervalMin) }
    var slideshowShuffle by remember { mutableStateOf(prefs.slideshowShuffle) }
    var slideshowScope by remember { mutableStateOf(prefs.slideshowScope) }
    var playlistIds by remember { mutableStateOf(prefs.slideshowPlaylistIds) }
    var slideshowMenuOpen by remember { mutableStateOf(false) }
    var scopeMenuOpen by remember { mutableStateOf(false) }
    var showPlaylistSheet by remember { mutableStateOf(false) }
    var showGuideSheet by remember { mutableStateOf(false) }
    var showAboutSheet by remember { mutableStateOf(false) }

    val validPlaylistCount = remember(items, playlistIds) {
        items.count { it.id in playlistIds }
    }

    fun openAppDetails() {
        try {
            val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                data = Uri.fromParts("package", ctx.packageName, null)
            }
            ctx.startActivity(intent)
        } catch (t: Throwable) {
            Toast.makeText(ctx, "无法打开应用设置：${t.message}", Toast.LENGTH_SHORT).show()
        }
    }

    fun openUrl(url: String) {
        try {
            ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
        } catch (t: Throwable) {
            Toast.makeText(ctx, "无法打开链接：${t.message}", Toast.LENGTH_SHORT).show()
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(start = 18.dp, end = 18.dp, top = 18.dp, bottom = 104.dp),
    ) {
        Text(
            text = "设置",
            color = p.textPrimary,
            fontSize = 30.sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = (-0.5).sp,
        )
        Spacer(Modifier.height(18.dp))

        // Theme selector group
        SectionHeading("外观")
        InsetGroupCard {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 16.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                LoomThemes.All.forEach { t ->
                    val selected = t.id == currentThemeId
                    BouncyPressBox(
                        onClick = { onThemeChange(t.id) },
                        modifier = Modifier.weight(1f),
                    ) {
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(42.dp)
                                    .clip(CircleShape)
                                    .background(t.bg)
                                    .border(
                                        width = if (selected) 2.5.dp else 1.dp,
                                        color = if (selected) p.accent else p.divider,
                                        shape = CircleShape,
                                    ),
                                contentAlignment = Alignment.Center,
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(14.dp)
                                        .clip(CircleShape)
                                        .background(t.accent)
                                )
                            }
                            Spacer(Modifier.height(7.dp))
                            Text(
                                text = t.name,
                                color = if (selected) p.textPrimary else p.textSecondary,
                                fontSize = 12.sp,
                                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                            )
                        }
                    }
                }
            }
        }

        Spacer(Modifier.height(22.dp))
        SectionHeading("渲染")
        InsetGroupCard {
            Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp)) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("帧率上限", color = p.textPrimary, fontSize = 15.sp)
                    Text("${fps.toInt()} FPS", color = p.textSecondary, fontSize = 13.5.sp)
                }
                Slider(
                    value = fps,
                    onValueChange = { fps = it },
                    onValueChangeFinished = { prefs.targetFps = fps.toInt() },
                    valueRange = 15f..120f,
                    steps = 6,
                    colors = SliderDefaults.colors(
                        thumbColor = p.accent,
                        activeTrackColor = p.accent,
                        inactiveTrackColor = p.surfaceHigh,
                    ),
                )
            }
            HorizontalDivider(modifier = Modifier.padding(start = 16.dp), color = p.divider)
            Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp)) {
                val dm = ctx.resources.displayMetrics
                val curW = (dm.widthPixels * (scale.toInt() / 100f)).toInt().coerceAtLeast(120)
                val curH = (dm.heightPixels * (scale.toInt() / 100f)).toInt().coerceAtLeast(120)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("渲染分辨率", color = p.textPrimary, fontSize = 15.sp)
                    Text("${scale.toInt()}% · ${curW}×${curH}", color = p.textSecondary, fontSize = 13.5.sp)
                }
                Slider(
                    value = scale,
                    onValueChange = { scale = it },
                    onValueChangeFinished = { prefs.renderScalePct = scale.toInt() },
                    valueRange = 10f..100f,
                    steps = 8,
                    colors = SliderDefaults.colors(
                        thumbColor = p.accent,
                        activeTrackColor = p.accent,
                        inactiveTrackColor = p.surfaceHigh,
                    ),
                )
            }
            HorizontalDivider(modifier = Modifier.padding(start = 16.dp), color = p.divider)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(Modifier.weight(1f)) {
                    Text("桌面声音", color = p.textPrimary, fontSize = 15.sp)
                    Text("切出桌面或息屏自动静音", color = p.textTertiary, fontSize = 12.sp)
                }
                Switch(
                    checked = audio,
                    onCheckedChange = {
                        audio = it
                        prefs.audioEnabled = it
                    },
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = p.onAccent,
                        checkedTrackColor = p.accent,
                        uncheckedTrackColor = p.surfaceHigh,
                    ),
                )
            }
        }

        Spacer(Modifier.height(22.dp))
        SectionHeading("轮播")
        InsetGroupCard {
            val curLabel = SlideshowOptions.firstOrNull { it.minutes == slideshowMin }?.label ?: "关闭"
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { slideshowMenuOpen = true }
                    .padding(horizontal = 16.dp, vertical = 15.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text("自动切换壁纸", color = p.textPrimary, fontSize = 15.sp)
                    Text("仅在亮屏回到桌面时检查，无后台唤醒", color = p.textTertiary, fontSize = 12.sp)
                }
                Box {
                    Text("$curLabel ▾", color = p.textSecondary, fontSize = 13.5.sp)
                    if (slideshowMenuOpen) {
                        DropdownMenu(
                            expanded = true,
                            onDismissRequest = { slideshowMenuOpen = false },
                            containerColor = p.surface,
                        ) {
                            SlideshowOptions.forEach { opt ->
                                val selected = opt.minutes == slideshowMin
                                DropdownMenuItem(
                                    text = {
                                        Text(
                                            text = opt.label,
                                            color = if (selected) p.accent else p.textPrimary,
                                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                        )
                                    },
                                    onClick = {
                                        slideshowMenuOpen = false
                                        slideshowMin = opt.minutes
                                        prefs.slideshowIntervalMin = opt.minutes
                                        prefs.lastSlideshowSwitchAt = System.currentTimeMillis()
                                    },
                                )
                            }
                        }
                    }
                }
            }
            if (slideshowMin > 0) {
                HorizontalDivider(modifier = Modifier.padding(start = 16.dp), color = p.divider)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { scopeMenuOpen = true }
                        .padding(horizontal = 16.dp, vertical = 15.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text("轮播范围", color = p.textPrimary, fontSize = 15.sp)
                    Box {
                        Text(
                            text = if (slideshowScope == "custom") "自定义列表 ▾" else "全局循环 ▾",
                            color = p.textSecondary,
                            fontSize = 13.5.sp,
                        )
                        if (scopeMenuOpen) {
                            DropdownMenu(
                                expanded = true,
                                onDismissRequest = { scopeMenuOpen = false },
                                containerColor = p.surface,
                            ) {
                                listOf("all" to "全局循环（全部壁纸）", "custom" to "自定义播放列表").forEach { (key, label) ->
                                    val selected = slideshowScope == key
                                    DropdownMenuItem(
                                        text = {
                                            Text(
                                                text = label,
                                                color = if (selected) p.accent else p.textPrimary,
                                                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                            )
                                        },
                                        onClick = {
                                            scopeMenuOpen = false
                                            slideshowScope = key
                                            prefs.slideshowScope = key
                                        },
                                    )
                                }
                            }
                        }
                    }
                }
                if (slideshowScope == "custom") {
                    HorizontalDivider(modifier = Modifier.padding(start = 16.dp), color = p.divider)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { showPlaylistSheet = true }
                            .padding(horizontal = 16.dp, vertical = 15.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text("播放列表", color = p.textPrimary, fontSize = 15.sp)
                            Text(
                                text = if (validPlaylistCount < 2) "请至少勾选 2 张壁纸" else "仅在勾选的壁纸间循环",
                                color = p.textTertiary,
                                fontSize = 12.sp,
                            )
                        }
                        Text("已选 $validPlaylistCount 张 ›", color = p.textSecondary, fontSize = 13.5.sp)
                    }
                }
                HorizontalDivider(modifier = Modifier.padding(start = 16.dp), color = p.divider)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text("随机顺序", color = p.textPrimary, fontSize = 15.sp)
                    Switch(
                        checked = slideshowShuffle,
                        onCheckedChange = {
                            slideshowShuffle = it
                            prefs.slideshowShuffle = it
                        },
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = p.onAccent,
                            checkedTrackColor = p.accent,
                            uncheckedTrackColor = p.surfaceHigh,
                        ),
                    )
                }
            }
        }

        Spacer(Modifier.height(22.dp))
        SectionHeading("帮助")
        InsetGroupCard {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { showGuideSheet = true }
                    .padding(horizontal = 16.dp, vertical = 15.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("动态壁纸设置说明", color = p.textPrimary, fontSize = 15.sp)
                Text("查看 ›", color = p.textSecondary, fontSize = 13.5.sp)
            }
            HorizontalDivider(modifier = Modifier.padding(start = 16.dp), color = p.divider)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { onShowOnboarding() }
                    .padding(horizontal = 16.dp, vertical = 15.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("重新查看使用引导", color = p.textPrimary, fontSize = 15.sp)
                Text("查看 ›", color = p.textSecondary, fontSize = 13.5.sp)
            }
        }

        Spacer(Modifier.height(22.dp))
        SectionHeading("存储")
        InsetGroupCard {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 15.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text("已保存壁纸", color = p.textPrimary, fontSize = 15.sp)
                val mb = String.format(Locale.US, "%.1f MB", totalBytes / (1024f * 1024f))
                Text("$wallpaperCount 张 · $mb", color = p.textSecondary, fontSize = 13.5.sp)
            }
            HorizontalDivider(modifier = Modifier.padding(start = 16.dp), color = p.divider)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable {
                        try {
                            WebView(ctx).apply { clearCache(true); destroy() }
                            CookieManager.getInstance().removeAllCookies(null)
                            WebStorage.getInstance().deleteAllData()
                            Toast.makeText(ctx, "已清除网页缓存", Toast.LENGTH_SHORT).show()
                        } catch (t: Throwable) {
                            Toast.makeText(ctx, "清理失败：${t.message}", Toast.LENGTH_SHORT).show()
                        }
                    }
                    .padding(horizontal = 16.dp, vertical = 15.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text("清除网页缓存", color = p.textPrimary, fontSize = 15.sp)
                Text("清理", color = p.textSecondary, fontSize = 13.5.sp)
            }
        }

        Spacer(Modifier.height(22.dp))
        SectionHeading("关于")
        InsetGroupCard {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { showAboutSheet = true }
                    .padding(horizontal = 16.dp, vertical = 15.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("织影壁纸", color = p.textPrimary, fontSize = 15.sp)
                Text("$appVersionLabel ›", color = p.textSecondary, fontSize = 13.5.sp)
            }
            HorizontalDivider(modifier = Modifier.padding(start = 16.dp), color = p.divider)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { openUrl(BILIBILI_HOME_URL) }
                    .padding(horizontal = 16.dp, vertical = 15.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("作者 B 站主页", color = p.textPrimary, fontSize = 15.sp)
                Text("访问 ›", color = p.textSecondary, fontSize = 13.5.sp)
            }
        }
    }

    if (showPlaylistSheet) {
        ModalBottomSheet(
            onDismissRequest = { showPlaylistSheet = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = p.surface,
            contentColor = p.textPrimary,
            shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
        ) {
            val allSelected = items.isNotEmpty() && items.all { it.id in playlistIds }
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 24.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column {
                        Text("轮播播放列表", color = p.textPrimary, fontSize = 19.sp, fontWeight = FontWeight.Bold)
                        Text(
                            text = "已选 $validPlaylistCount / ${items.size} 张",
                            color = p.textSecondary,
                            fontSize = 12.sp,
                        )
                    }
                    TextButton(
                        onClick = {
                            val next = if (allSelected) emptySet() else items.map { it.id }.toSet()
                            playlistIds = next
                            prefs.slideshowPlaylistIds = next
                        },
                    ) {
                        Text(
                            text = if (allSelected) "清空" else "全选",
                            color = p.accent,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                }
                Spacer(Modifier.height(10.dp))
                if (items.isEmpty()) {
                    Text(
                        text = "壁纸库为空，请先导入壁纸。",
                        color = p.textSecondary,
                        fontSize = 13.5.sp,
                        modifier = Modifier.padding(vertical = 24.dp),
                    )
                } else {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 380.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        contentPadding = PaddingValues(vertical = 4.dp),
                    ) {
                        items(items, key = { it.id }) { wp ->
                            val checked = wp.id in playlistIds
                            PlaylistWallpaperRow(
                                item = wp,
                                checked = checked,
                                repo = repo,
                                coverCache = coverCache,
                                onToggle = {
                                    val next = if (checked) playlistIds - wp.id else playlistIds + wp.id
                                    playlistIds = next
                                    prefs.slideshowPlaylistIds = next
                                },
                            )
                        }
                    }
                }
                Spacer(Modifier.height(16.dp))
                Button(
                    onClick = { showPlaylistSheet = false },
                    shape = RoundedCornerShape(999.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = p.accent, contentColor = p.onAccent),
                    modifier = Modifier.fillMaxWidth().height(48.dp),
                ) {
                    Text("完成", fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }

    if (showGuideSheet) {
        ModalBottomSheet(
            onDismissRequest = { showGuideSheet = false },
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
                Text("动态壁纸设置说明", color = p.textPrimary, fontSize = 19.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(14.dp))
                Text(
                    text = "· 设为系统动态壁纸后，关闭本软件不影响桌面壁纸正常播放；仅在向手机传输新壁纸时需要打开本软件。\n\n" +
                        "· 小米 / 澎湃OS：若点击「设为桌面」进入系统动态壁纸列表，手动选择「织影网页壁纸」应用即可。\n\n" +
                        "· 日常切换新壁纸时，直接点击「仅更新当前桌面画面」即可同步更新。\n\n" +
                        "· 仅支持 Wallpaper Engine 的 web 网页壁纸，scene / video 类型暂不支持。",
                    color = p.textSecondary,
                    fontSize = 13.5.sp,
                    lineHeight = 20.5.sp,
                )
                Spacer(Modifier.height(20.dp))
                Button(
                    onClick = {
                        showGuideSheet = false
                        openAppDetails()
                    },
                    shape = RoundedCornerShape(999.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = p.accent, contentColor = p.onAccent),
                    modifier = Modifier.fillMaxWidth().height(48.dp),
                ) {
                    Text("打开织影壁纸应用信息", fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }

    if (showAboutSheet) {
        ModalBottomSheet(
            onDismissRequest = { showAboutSheet = false },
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
                Text("关于织影壁纸 $appVersionLabel", color = p.textPrimary, fontSize = 19.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(12.dp))
                Text(
                    text = "织影壁纸（LoomWall）是一款纯净、原创的 Android 网页动态壁纸接收与播放工具。\n\n" +
                        "· 隐私承诺：所有传输仅在你的局域网内点对点直传，无云端服务器、无广告、无数据收集。\n\n" +
                        "· 开源组件致谢：Jetpack Compose、Material 3、Kotlin Coroutines、ZXing Core。",
                    color = p.textSecondary,
                    fontSize = 13.5.sp,
                    lineHeight = 20.5.sp,
                )
                Spacer(Modifier.height(20.dp))
                Button(
                    onClick = {
                        showAboutSheet = false
                        openUrl(BILIBILI_HOME_URL)
                    },
                    shape = RoundedCornerShape(999.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = p.accent, contentColor = p.onAccent),
                    modifier = Modifier.fillMaxWidth().height(48.dp),
                ) {
                    Text("前往作者 B 站主页", fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }
}

@Composable
private fun PlaylistWallpaperRow(
    item: WallpaperItem,
    checked: Boolean,
    repo: WallpaperRepository,
    coverCache: LruCache<String, Bitmap>,
    onToggle: () -> Unit,
) {
    val p = LoomColors
    val cached = remember(item.id) { coverCache.get(item.id)?.takeUnless { it.isRecycled } }
    var bmp by remember(item.id) { mutableStateOf(cached) }
    if (bmp == null) {
        LaunchedEffect(item.id, item.previewFile) {
            val loaded = withContext(Dispatchers.IO) { repo.decodeCover(item, 160) }
            if (loaded != null) {
                bmp = loaded
            }
        }
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(if (checked) p.surfaceHigh else p.surfaceHigh.copy(alpha = 0.42f))
            .clickable { onToggle() }
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(width = 40.dp, height = 52.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(p.bg),
        ) {
            bmp?.let {
                Image(
                    bitmap = it.asImageBitmap(),
                    contentDescription = item.title,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = item.title,
                color = p.textPrimary,
                fontSize = 14.sp,
                fontWeight = if (checked) FontWeight.SemiBold else FontWeight.Normal,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = String.format(Locale.US, "%.1f MB", item.sizeBytes / (1024f * 1024f)),
                color = p.textTertiary,
                fontSize = 11.5.sp,
            )
        }
        Spacer(Modifier.width(10.dp))
        Box(
            modifier = Modifier
                .size(22.dp)
                .clip(CircleShape)
                .background(if (checked) p.accent else Color.Transparent)
                .border(
                    width = 1.6.dp,
                    color = if (checked) p.accent else p.textTertiary,
                    shape = CircleShape,
                ),
            contentAlignment = Alignment.Center,
        ) {
            if (checked) {
                Icon(
                    imageVector = Icons.Rounded.Check,
                    contentDescription = "已加入播放列表",
                    tint = p.onAccent,
                    modifier = Modifier.size(14.dp),
                )
            }
        }
    }
}

@Composable
private fun SectionHeading(text: String) {
    Text(
        text = text,
        color = LoomColors.textSecondary,
        fontSize = 12.5.sp,
        fontWeight = FontWeight.Medium,
        modifier = Modifier.padding(start = 6.dp, bottom = 8.dp),
    )
}
