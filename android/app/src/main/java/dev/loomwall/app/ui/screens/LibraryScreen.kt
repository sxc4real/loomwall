package dev.loomwall.app.ui.screens

import android.graphics.Bitmap
import android.util.LruCache
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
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
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.rounded.Phonelink
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SwapVert
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.loomwall.app.data.WallpaperRepository
import dev.loomwall.app.model.WallpaperItem
import dev.loomwall.app.ui.components.BouncyPressBox
import dev.loomwall.app.ui.theme.LoomColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.text.Collator
import java.util.Locale

private val DangerRed = Color(0xFFE5484D)

private enum class LibrarySortOption(val key: String, val label: String, val shortLabel: String) {
    TimeDesc("time_desc", "最新添加", "时间↓"),
    TimeAsc("time_asc", "最早添加", "时间↑"),
    NameAsc("name_asc", "名称 A→Z", "名称↑"),
    NameDesc("name_desc", "名称 Z→A", "名称↓");

    companion object {
        fun fromKey(key: String?): LibrarySortOption =
            entries.firstOrNull { it.key == key } ?: TimeDesc
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LibraryScreen(
    items: List<WallpaperItem>,
    activeId: String?,
    sortOrder: String,
    onSortChange: (String) -> Unit,
    transferTitle: String?,
    transferPercent: Int,
    repo: WallpaperRepository,
    coverCache: LruCache<String, Bitmap>,
    onOpenPreview: (WallpaperItem) -> Unit,
    onImportZip: () -> Unit,
    onGoConnect: () -> Unit,
    onRename: (WallpaperItem, String) -> Unit,
    onDelete: (WallpaperItem) -> Unit,
    onDeleteBatch: (List<String>) -> Unit,
) {
    val p = LoomColors
    val focusManager = LocalFocusManager.current
    var renameTarget by remember { mutableStateOf<WallpaperItem?>(null) }
    var deleteTarget by remember { mutableStateOf<WallpaperItem?>(null) }
    var showBatchDeleteSheet by remember { mutableStateOf(false) }
    var renameText by remember { mutableStateOf("") }

    var searchQuery by remember { mutableStateOf("") }
    var sortMenuOpen by remember { mutableStateOf(false) }
    var selectionMode by remember { mutableStateOf(false) }
    var selectedIds by remember { mutableStateOf(setOf<String>()) }

    val currentSort = LibrarySortOption.fromKey(sortOrder)
    val collator = remember { Collator.getInstance(Locale.CHINA) }

    val displayItems = remember(items, searchQuery, currentSort) {
        val q = searchQuery.trim().lowercase(Locale.ROOT)
        val filtered = if (q.isEmpty()) items
        else items.filter { it.title.lowercase(Locale.ROOT).contains(q) }

        when (currentSort) {
            LibrarySortOption.TimeDesc -> filtered.sortedByDescending { it.addedAt }
            LibrarySortOption.TimeAsc -> filtered.sortedBy { it.addedAt }
            LibrarySortOption.NameAsc -> filtered.sortedWith { a, b -> collator.compare(a.title, b.title) }
            LibrarySortOption.NameDesc -> filtered.sortedWith { a, b -> collator.compare(b.title, a.title) }
        }
    }

    // Keep selection consistent if library mutates externally
    LaunchedEffect(items) {
        val valid = items.map { it.id }.toSet()
        val pruned = selectedIds.intersect(valid)
        if (pruned != selectedIds) selectedIds = pruned
        if (items.isEmpty() && selectionMode) {
            selectionMode = false
            selectedIds = emptySet()
        }
    }

    BackHandler(enabled = selectionMode) {
        selectionMode = false
        selectedIds = emptySet()
    }

    fun enterSelection(id: String) {
        focusManager.clearFocus()
        selectionMode = true
        selectedIds = selectedIds + id
    }

    fun toggleSelection(id: String) {
        selectedIds = if (id in selectedIds) selectedIds - id else selectedIds + id
    }

    fun exitSelection() {
        selectionMode = false
        selectedIds = emptySet()
    }

    val allVisibleSelected = displayItems.isNotEmpty() && displayItems.all { it.id in selectedIds }
    val selectedBytes = remember(items, selectedIds) {
        items.filter { it.id in selectedIds }.sumOf { it.sizeBytes }
    }

    Box(Modifier.fillMaxSize()) {
        LazyVerticalGrid(
            columns = GridCells.Fixed(2),
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                start = 16.dp,
                end = 16.dp,
                top = 12.dp,
                bottom = if (selectionMode) 172.dp else 104.dp,
            ),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            // Header transitions smoothly between normal and multi-select mode
            item(span = { GridItemSpan(2) }) {
                AnimatedContent(
                    targetState = selectionMode,
                    transitionSpec = { fadeIn() togetherWith fadeOut() },
                    label = "headerMode",
                ) { inSelection ->
                    if (inSelection) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 6.dp, bottom = 2.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "已选 ${selectedIds.size} 项",
                                    color = p.textPrimary,
                                    fontSize = 26.sp,
                                    fontWeight = FontWeight.Bold,
                                    letterSpacing = (-0.4).sp,
                                )
                                Text(
                                    text = "点击卡片切换选择，按返回退出",
                                    color = p.textSecondary,
                                    fontSize = 12.sp,
                                )
                            }
                            TextButton(
                                onClick = {
                                    val visibleIds = displayItems.map { it.id }.toSet()
                                    selectedIds = if (allVisibleSelected) selectedIds - visibleIds
                                    else selectedIds + visibleIds
                                },
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                            ) {
                                Text(
                                    text = if (allVisibleSelected) "取消全选" else "全选",
                                    color = p.textPrimary,
                                    fontSize = 13.5.sp,
                                    fontWeight = FontWeight.Medium,
                                )
                            }
                            Spacer(Modifier.width(4.dp))
                            BouncyPressBox(
                                onClick = { exitSelection() },
                                modifier = Modifier
                                    .clip(RoundedCornerShape(999.dp))
                                    .background(p.surfaceHigh),
                            ) {
                                Text(
                                    text = "完成",
                                    color = p.textPrimary,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier.padding(horizontal = 15.dp, vertical = 8.dp),
                                )
                            }
                        }
                    } else {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 6.dp, bottom = 2.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "织影",
                                    color = p.textPrimary,
                                    fontSize = 30.sp,
                                    fontWeight = FontWeight.Bold,
                                    letterSpacing = (-0.5).sp,
                                )
                                if (items.isNotEmpty()) {
                                    val countText = if (searchQuery.isNotBlank()) {
                                        "找到 ${displayItems.size} / ${items.size} 张"
                                    } else {
                                        "${items.size} 张动态壁纸 · 长按可多选"
                                    }
                                    Text(
                                        text = countText,
                                        color = p.textSecondary,
                                        fontSize = 12.sp,
                                    )
                                }
                            }
                            BouncyPressBox(
                                onClick = onGoConnect,
                                modifier = Modifier
                                    .size(40.dp)
                                    .clip(CircleShape)
                                    .background(p.surfaceHigh.copy(alpha = 0.85f)),
                            ) {
                                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                    Icon(
                                        imageVector = Icons.Rounded.Phonelink,
                                        contentDescription = "配对电脑",
                                        tint = p.textPrimary,
                                        modifier = Modifier.size(19.dp),
                                    )
                                }
                            }
                            Spacer(Modifier.width(10.dp))
                            BouncyPressBox(
                                onClick = onImportZip,
                                modifier = Modifier
                                    .size(40.dp)
                                    .clip(CircleShape)
                                    .background(p.accent),
                            ) {
                                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                    Icon(
                                        imageVector = Icons.Rounded.Add,
                                        contentDescription = "导入 ZIP",
                                        tint = p.onAccent,
                                        modifier = Modifier.size(21.dp),
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Search + Sort toolbar (hidden during multi-select or when library is empty)
            if (items.isNotEmpty() && !selectionMode) {
                item(span = { GridItemSpan(2) }) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Row(
                            modifier = Modifier
                                .weight(1f)
                                .height(42.dp)
                                .clip(RoundedCornerShape(999.dp))
                                .background(p.surface)
                                .padding(horizontal = 14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Search,
                                contentDescription = null,
                                tint = p.textTertiary,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(Modifier.width(8.dp))
                            Box(
                                modifier = Modifier.weight(1f),
                                contentAlignment = Alignment.CenterStart,
                            ) {
                                if (searchQuery.isEmpty()) {
                                    Text(
                                        text = "搜索壁纸名称",
                                        color = p.textTertiary,
                                        fontSize = 13.5.sp,
                                    )
                                }
                                BasicTextField(
                                    value = searchQuery,
                                    onValueChange = { searchQuery = it },
                                    singleLine = true,
                                    textStyle = TextStyle(
                                        color = p.textPrimary,
                                        fontSize = 13.5.sp,
                                    ),
                                    cursorBrush = SolidColor(p.accent),
                                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                                    keyboardActions = KeyboardActions(onSearch = { focusManager.clearFocus() }),
                                    modifier = Modifier.fillMaxWidth(),
                                )
                            }
                            if (searchQuery.isNotEmpty()) {
                                Box(
                                    modifier = Modifier
                                        .size(24.dp)
                                        .clip(CircleShape)
                                        .clickable { searchQuery = "" },
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Close,
                                        contentDescription = "清除搜索",
                                        tint = p.textSecondary,
                                        modifier = Modifier.size(15.dp),
                                    )
                                }
                            }
                        }

                        Box {
                            Row(
                                modifier = Modifier
                                    .height(42.dp)
                                    .clip(RoundedCornerShape(999.dp))
                                    .background(p.surface)
                                    .clickable { sortMenuOpen = true }
                                    .padding(horizontal = 13.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.SwapVert,
                                    contentDescription = "排序",
                                    tint = p.textPrimary,
                                    modifier = Modifier.size(17.dp),
                                )
                                Spacer(Modifier.width(4.dp))
                                Text(
                                    text = currentSort.shortLabel,
                                    color = p.textPrimary,
                                    fontSize = 12.5.sp,
                                    fontWeight = FontWeight.Medium,
                                )
                            }
                            DropdownMenu(
                                expanded = sortMenuOpen,
                                onDismissRequest = { sortMenuOpen = false },
                                containerColor = p.surface,
                            ) {
                                LibrarySortOption.entries.forEach { opt ->
                                    val selected = opt == currentSort
                                    DropdownMenuItem(
                                        text = {
                                            Row(
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                            ) {
                                                Text(
                                                    text = opt.label,
                                                    color = if (selected) p.accent else p.textPrimary,
                                                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                                    fontSize = 13.5.sp,
                                                )
                                            }
                                        },
                                        onClick = {
                                            sortMenuOpen = false
                                            onSortChange(opt.key)
                                        },
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Animated live transfer banner
            item(span = { GridItemSpan(2) }) {
                AnimatedVisibility(
                    visible = transferTitle != null && transferPercent in 1..99,
                    enter = fadeIn() + expandVertically(),
                    exit = fadeOut() + shrinkVertically(),
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(18.dp))
                            .background(p.surface)
                            .padding(16.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text(
                                text = "正在接收 ${transferTitle.orEmpty()}",
                                color = p.textPrimary,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Medium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                            Spacer(Modifier.width(10.dp))
                            Text(
                                text = "$transferPercent%",
                                color = p.textSecondary,
                                fontSize = 12.sp,
                            )
                        }
                        Spacer(Modifier.height(10.dp))
                        LinearProgressIndicator(
                            progress = { transferPercent / 100f },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(4.dp)
                                .clip(RoundedCornerShape(99.dp)),
                            color = p.accent,
                            trackColor = p.surfaceHigh,
                        )
                    }
                }
            }

            if (items.isEmpty()) {
                item(span = { GridItemSpan(2) }) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 72.dp, start = 12.dp, end = 12.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Text(
                            text = "空空如也",
                            color = p.textPrimary,
                            fontSize = 20.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Spacer(Modifier.height(8.dp))
                        Text(
                            text = "从电脑端一键推送过来，\n或导入任意网页壁纸 ZIP 包。",
                            color = p.textSecondary,
                            fontSize = 13.5.sp,
                            lineHeight = 21.sp,
                            textAlign = TextAlign.Center,
                        )
                        Spacer(Modifier.height(26.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            Button(
                                onClick = onGoConnect,
                                shape = RoundedCornerShape(999.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = p.accent,
                                    contentColor = p.onAccent,
                                ),
                                contentPadding = PaddingValues(horizontal = 24.dp, vertical = 12.dp),
                            ) {
                                Text("连接电脑", fontWeight = FontWeight.SemiBold)
                            }
                            OutlinedButton(
                                onClick = onImportZip,
                                shape = RoundedCornerShape(999.dp),
                                contentPadding = PaddingValues(horizontal = 24.dp, vertical = 12.dp),
                            ) {
                                Text("导入 ZIP", color = p.textPrimary, fontWeight = FontWeight.Medium)
                            }
                        }
                    }
                }
            } else if (displayItems.isEmpty()) {
                item(span = { GridItemSpan(2) }) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 64.dp, start = 12.dp, end = 12.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Text(
                            text = "未找到匹配壁纸",
                            color = p.textPrimary,
                            fontSize = 17.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = "没有名称包含「${searchQuery.trim()}」的壁纸",
                            color = p.textSecondary,
                            fontSize = 13.sp,
                            textAlign = TextAlign.Center,
                        )
                        Spacer(Modifier.height(18.dp))
                        OutlinedButton(
                            onClick = { searchQuery = "" },
                            shape = RoundedCornerShape(999.dp),
                            contentPadding = PaddingValues(horizontal = 22.dp, vertical = 10.dp),
                        ) {
                            Text("清除搜索", color = p.textPrimary, fontWeight = FontWeight.Medium)
                        }
                    }
                }
            } else {
                items(
                    items = displayItems,
                    key = { it.id },
                    contentType = { "wallpaper_card" },
                ) { wp ->
                    GalleryWallpaperCard(
                        item = wp,
                        isActive = wp.id == activeId,
                        selectionMode = selectionMode,
                        selected = wp.id in selectedIds,
                        repo = repo,
                        cache = coverCache,
                        onClick = {
                            focusManager.clearFocus()
                            if (selectionMode) toggleSelection(wp.id)
                            else onOpenPreview(wp)
                        },
                        onLongClick = { enterSelection(wp.id) },
                        onRenameClick = {
                            renameTarget = wp
                            renameText = wp.title
                        },
                        onMultiSelectClick = { enterSelection(wp.id) },
                        onDeleteClick = { deleteTarget = wp },
                    )
                }
            }
        }

        // Floating batch-delete bar above bottom navigation
        AnimatedVisibility(
            visible = selectionMode,
            enter = fadeIn() + slideInVertically { it / 2 },
            exit = fadeOut() + slideOutVertically { it / 2 },
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(start = 18.dp, end = 18.dp, bottom = 74.dp),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .shadow(18.dp, RoundedCornerShape(22.dp), ambientColor = Color.Black.copy(alpha = 0.35f))
                    .clip(RoundedCornerShape(22.dp))
                    .background(p.surfaceHigh)
                    .border(0.7.dp, p.divider, RoundedCornerShape(22.dp))
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = if (selectedIds.isEmpty()) "请选择要删除的壁纸"
                        else "已选 ${selectedIds.size} 张",
                        color = p.textPrimary,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                    if (selectedIds.isNotEmpty()) {
                        Text(
                            text = "共释放 ${formatSizeMb(selectedBytes)}",
                            color = p.textSecondary,
                            fontSize = 11.5.sp,
                        )
                    }
                }
                Spacer(Modifier.width(12.dp))
                Button(
                    onClick = { showBatchDeleteSheet = true },
                    enabled = selectedIds.isNotEmpty(),
                    shape = RoundedCornerShape(999.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = DangerRed,
                        contentColor = Color.White,
                        disabledContainerColor = DangerRed.copy(alpha = 0.30f),
                        disabledContentColor = Color.White.copy(alpha = 0.55f),
                    ),
                    contentPadding = PaddingValues(horizontal = 18.dp, vertical = 10.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.DeleteOutline,
                        contentDescription = null,
                        modifier = Modifier.size(17.dp),
                    )
                    Spacer(Modifier.width(6.dp))
                    Text("删除", fontWeight = FontWeight.SemiBold, fontSize = 13.5.sp)
                }
            }
        }
    }

    renameTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { renameTarget = null },
            containerColor = p.surface,
            title = { Text("重命名", color = p.textPrimary) },
            text = {
                OutlinedTextField(
                    value = renameText,
                    onValueChange = { renameText = it },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    onRename(target, renameText)
                    renameTarget = null
                }) { Text("保存", color = p.accent, fontWeight = FontWeight.SemiBold) }
            },
            dismissButton = {
                TextButton(onClick = { renameTarget = null }) {
                    Text("取消", color = p.textSecondary)
                }
            },
        )
    }

    deleteTarget?.let { target ->
        DeleteConfirmSheet(
            title = "删除壁纸",
            subtitle = "确定要删除「${target.title}」（${formatSizeMb(target.sizeBytes)}）吗？此操作无法撤销。",
            confirmLabel = "删除",
            onConfirm = {
                onDelete(target)
                deleteTarget = null
            },
            onDismiss = { deleteTarget = null },
        )
    }

    if (showBatchDeleteSheet && selectedIds.isNotEmpty()) {
        val count = selectedIds.size
        DeleteConfirmSheet(
            title = "删除 $count 张壁纸",
            subtitle = "将从手机本地彻底移除这 $count 张壁纸，共释放 ${formatSizeMb(selectedBytes)} 空间。",
            confirmLabel = "确认删除（$count）",
            onConfirm = {
                val ids = selectedIds.toList()
                showBatchDeleteSheet = false
                exitSelection()
                onDeleteBatch(ids)
            },
            onDismiss = { showBatchDeleteSheet = false },
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DeleteConfirmSheet(
    title: String,
    subtitle: String,
    confirmLabel: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    val p = LoomColors
    ModalBottomSheet(
        onDismissRequest = onDismiss,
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
            Text(
                text = title,
                color = p.textPrimary,
                fontSize = 20.sp,
                fontWeight = FontWeight.Bold,
            )
            Text(
                text = subtitle,
                color = p.textSecondary,
                fontSize = 13.5.sp,
                lineHeight = 20.sp,
                modifier = Modifier.padding(top = 8.dp),
            )
            Spacer(Modifier.height(22.dp))
            Button(
                onClick = onConfirm,
                shape = RoundedCornerShape(999.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = DangerRed,
                    contentColor = Color.White,
                ),
                contentPadding = PaddingValues(vertical = 14.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(confirmLabel, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
            }
            Spacer(Modifier.height(10.dp))
            Button(
                onClick = onDismiss,
                shape = RoundedCornerShape(999.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = p.surfaceHigh,
                    contentColor = p.textPrimary,
                ),
                contentPadding = PaddingValues(vertical = 14.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text("取消", fontWeight = FontWeight.Medium, fontSize = 15.sp)
            }
        }
    }
}

@Composable
private fun SelectionBadge(
    selected: Boolean,
    modifier: Modifier = Modifier,
) {
    val p = LoomColors
    Box(
        modifier = modifier
            .size(24.dp)
            .clip(CircleShape)
            .background(if (selected) p.accent else Color.Black.copy(alpha = 0.42f))
            .border(
                width = 1.6.dp,
                color = if (selected) p.accent else Color.White.copy(alpha = 0.85f),
                shape = CircleShape,
            ),
        contentAlignment = Alignment.Center,
    ) {
        if (selected) {
            Icon(
                imageVector = Icons.Rounded.Check,
                contentDescription = "已选中",
                tint = p.onAccent,
                modifier = Modifier.size(15.dp),
            )
        }
    }
}

@Composable
private fun GalleryWallpaperCard(
    item: WallpaperItem,
    isActive: Boolean,
    selectionMode: Boolean,
    selected: Boolean,
    repo: WallpaperRepository,
    cache: LruCache<String, Bitmap>,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    onRenameClick: () -> Unit,
    onMultiSelectClick: () -> Unit,
    onDeleteClick: () -> Unit,
) {
    val p = LoomColors
    val bmp = rememberCoverBitmap(item, repo, cache, 560)
    var menuOpen by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(16.dp)

    Column(modifier = Modifier.fillMaxWidth()) {
        BouncyPressBox(
            onClick = onClick,
            onLongClick = onLongClick,
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(3f / 4f)
                .clip(shape)
                .background(p.surface)
                .then(
                    if (selected) Modifier.border(2.2.dp, p.accent, shape)
                    else Modifier
                ),
        ) {
            if (bmp != null) {
                Image(
                    bitmap = bmp.asImageBitmap(),
                    contentDescription = item.title,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            }
            if (selected) {
                Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.24f)))
            }
            if (isActive) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(8.dp)
                        .clip(RoundedCornerShape(999.dp))
                        .background(Color.Black.copy(alpha = 0.56f))
                        .padding(horizontal = 8.dp, vertical = 3.dp),
                ) {
                    Text("使用中", color = Color.White, fontSize = 10.sp, fontWeight = FontWeight.Medium)
                }
            }
            if (selectionMode) {
                SelectionBadge(
                    selected = selected,
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(8.dp),
                )
            } else {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(6.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(28.dp)
                            .clip(CircleShape)
                            .background(Color.Black.copy(alpha = 0.44f))
                            .clickable { menuOpen = true },
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.MoreHoriz,
                            contentDescription = "更多",
                            tint = Color.White,
                            modifier = Modifier.size(16.dp),
                        )
                    }
                    if (menuOpen) {
                        DropdownMenu(
                            expanded = true,
                            onDismissRequest = { menuOpen = false },
                            containerColor = p.surface,
                        ) {
                            DropdownMenuItem(
                                text = { Text("预览", color = p.textPrimary) },
                                onClick = { menuOpen = false; onClick() },
                            )
                            DropdownMenuItem(
                                text = { Text("多选", color = p.textPrimary) },
                                onClick = { menuOpen = false; onMultiSelectClick() },
                            )
                            DropdownMenuItem(
                                text = { Text("重命名", color = p.textPrimary) },
                                onClick = { menuOpen = false; onRenameClick() },
                            )
                            DropdownMenuItem(
                                text = { Text("删除", color = DangerRed) },
                                onClick = { menuOpen = false; onDeleteClick() },
                            )
                        }
                    }
                }
            }
        }
        Spacer(Modifier.height(7.dp))
        Text(
            text = item.title,
            color = p.textPrimary,
            fontSize = 13.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            text = if (item.propsCount > 0) "${formatSizeMb(item.sizeBytes)} · ${item.propsCount} 项参数"
            else formatSizeMb(item.sizeBytes),
            color = p.textTertiary,
            fontSize = 11.sp,
            maxLines = 1,
        )
    }
}

@Composable
private fun rememberCoverBitmap(
    item: WallpaperItem,
    repo: WallpaperRepository,
    cache: LruCache<String, Bitmap>,
    maxW: Int,
): Bitmap? {
    val cached = remember(item.id) { cache.get(item.id)?.takeUnless { it.isRecycled } }
    var bmp by remember(item.id) { mutableStateOf(cached) }
    if (bmp == null) {
        LaunchedEffect(item.id, item.previewFile) {
            val loaded = withContext(Dispatchers.IO) { repo.decodeCover(item, maxW) }
            if (loaded != null) {
                cache.put(item.id, loaded)
                bmp = loaded
            }
        }
    }
    return bmp
}

private fun formatSizeMb(bytes: Long): String =
    String.format(Locale.US, "%.1f MB", bytes / (1024f * 1024f))
