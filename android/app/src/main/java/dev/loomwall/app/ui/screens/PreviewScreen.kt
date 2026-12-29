package dev.loomwall.app.ui.screens

import android.annotation.SuppressLint
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.ViewConfiguration
import android.webkit.WebView
import android.widget.FrameLayout
import androidx.activity.compose.BackHandler
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sin
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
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
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowBackIosNew
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import dev.loomwall.app.data.PrefsStore
import dev.loomwall.app.data.ViewportTransform
import dev.loomwall.app.model.ProjectParser
import dev.loomwall.app.model.WallpaperItem
import dev.loomwall.app.model.WallpaperProp
import dev.loomwall.app.render.WebWallpaperRenderer
import dev.loomwall.app.ui.components.BouncyPressBox
import dev.loomwall.app.ui.theme.LoomColors
import org.json.JSONObject
import java.io.File
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PreviewScreen(
    item: WallpaperItem,
    prefs: PrefsStore,
    isServiceActive: Boolean,
    onBack: () -> Unit,
    onQuickUpdate: () -> Unit,
    onOpenSystemPicker: () -> Unit,
) {
    val p = LoomColors
    val ctx = LocalContext.current
    var chromeVisible by remember { mutableStateOf(true) }
    var sheetOpen by remember { mutableStateOf(false) }
    var applySheetOpen by remember { mutableStateOf(false) }
    val props = remember(item.id) { ProjectParser.parseProps(File(item.dir, "project.json")) }
    val propBinding = remember(props) { resolveLayoutPropBinding(props) }
    var webViewRef by remember { mutableStateOf<WebView?>(null) }
    var gestureContainerRef by remember { mutableStateOf<TransformGestureLayout?>(null) }
    var overrideVersion by remember { mutableStateOf(0) }
    var consoleError by remember { mutableStateOf<String?>(null) }
    var viewTransform by remember(item.id) {
        val loaded = prefs.getWallpaperTransform(item.id)
        // If this wallpaper supports native character offset/scale props, drop any stray
        // canvas translation left over from v2.3.3 so the background stays edge-to-edge.
        val cleaned = if (propBinding.hasOffset && (abs(loaded.offsetX) > 0.001f || abs(loaded.offsetY) > 0.001f)) {
            loaded.copy(offsetX = 0f, offsetY = 0f).also { prefs.setWallpaperTransform(item.id, it) }
        } else if (!propBinding.hasOffset && !propBinding.hasScale) {
            // For plain third-party web wallpapers, clamp any out-of-bounds transform on load
            // so stale black borders disappear immediately.
            val dm = ctx.resources.displayMetrics
            clampNoBlackEdges(loaded, dm.widthPixels, dm.heightPixels).also {
                if (it != loaded) prefs.setWallpaperTransform(item.id, it)
            }
        } else {
            loaded
        }
        mutableStateOf(cleaned)
    }
    var gestureHudText by remember { mutableStateOf<String?>(null) }
    var gestureHudSnapped by remember { mutableStateOf(false) }

    fun pushProps() {
        val wv = webViewRef ?: return
        val payload = ProjectParser.buildUserPropertiesPayload(props, prefs.getWallpaperProps(item.id))
        wv.evaluateJavascript(
            "if(window.wallpaperPropertyListener&&typeof window.wallpaperPropertyListener.applyUserProperties==='function'){window.wallpaperPropertyListener.applyUserProperties($payload);}",
            null,
        )
    }

    // Coalesced, throttled incremental JS push for smooth 120Hz slider dragging without
    // flooding WebView's JS thread or writing SharedPreferences on every frame.
    val throttleHandler = remember { Handler(Looper.getMainLooper()) }
    val pendingUpdates = remember { LinkedHashMap<String, Any>() }
    val lastPushMs = remember { longArrayOf(0L) }
    val flushScheduled = remember { booleanArrayOf(false) }

    fun flushPendingProps() {
        flushScheduled[0] = false
        val wv = webViewRef ?: return
        if (pendingUpdates.isEmpty()) return
        val delta = JSONObject()
        for ((k, v) in pendingUpdates) {
            delta.put(k, JSONObject().put("value", v))
        }
        pendingUpdates.clear()
        lastPushMs[0] = SystemClock.uptimeMillis()
        wv.evaluateJavascript(
            "if(window.wallpaperPropertyListener&&typeof window.wallpaperPropertyListener.applyUserProperties==='function'){window.wallpaperPropertyListener.applyUserProperties($delta);}",
            null,
        )
    }

    val flushRunnable = remember { Runnable { flushPendingProps() } }

    fun schedulePropPush(key: String, value: Any, immediate: Boolean = false) {
        pendingUpdates[key] = value
        if (immediate) {
            throttleHandler.removeCallbacks(flushRunnable)
            flushPendingProps()
            return
        }
        val elapsed = SystemClock.uptimeMillis() - lastPushMs[0]
        if (elapsed >= 16L) {
            throttleHandler.removeCallbacks(flushRunnable)
            flushPendingProps()
        } else if (!flushScheduled[0]) {
            flushScheduled[0] = true
            throttleHandler.postDelayed(flushRunnable, (16L - elapsed).coerceAtLeast(6L))
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            throttleHandler.removeCallbacks(flushRunnable)
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black),
    ) {
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { context ->
                TransformGestureLayout(context).also { container ->
                    gestureContainerRef = container
                    val wv = WebView(context)
                    wv.layoutParams = FrameLayout.LayoutParams(
                        android.view.ViewGroup.LayoutParams.MATCH_PARENT,
                        android.view.ViewGroup.LayoutParams.MATCH_PARENT,
                    )
                    container.attachWebView(wv, viewTransform)
                    container.layoutBinding = propBinding
                    container.readPropValue = { prop ->
                        val ov = prefs.getWallpaperProps(item.id)
                        if (ov.has(prop.key)) ov.optDouble(prop.key, prop.defaultValue.toDouble()).toFloat()
                        else prop.defaultValue
                    }
                    container.onPropPreview = { key, value ->
                        schedulePropPush(key, value, immediate = false)
                    }
                    container.onPropsCommit = { updates ->
                        val ov = prefs.getWallpaperProps(item.id)
                        for ((k, v) in updates) {
                            ov.put(k, v)
                        }
                        prefs.setWallpaperProps(item.id, ov)
                        throttleHandler.removeCallbacks(flushRunnable)
                        for ((k, v) in updates) {
                            pendingUpdates[k] = v
                        }
                        flushPendingProps()
                        overrideVersion++
                    }
                    container.onHudChange = { text, snapped ->
                        gestureHudText = text
                        gestureHudSnapped = snapped
                    }
                    container.onTransformCommit = { tf ->
                        viewTransform = tf
                        prefs.setWallpaperTransform(item.id, tf)
                    }
                    val dm = context.resources.displayMetrics
                    val scaleFactor = prefs.renderScalePct.coerceIn(10, 100) / 100f
                    val renderW = (dm.widthPixels * scaleFactor).toInt().coerceAtLeast(120)
                    val renderH = (dm.heightPixels * scaleFactor).toInt().coerceAtLeast(120)
                    val viewScale = scaleFactor * dm.density
                    webViewRef = wv
                    WebWallpaperRenderer.configureWebView(
                        wv = wv,
                        item = item,
                        targetFps = prefs.targetFps,
                        audioEnabled = prefs.audioEnabled,
                        renderWidthPx = renderW,
                        renderHeightPx = renderH,
                        viewportScaleDensity = viewScale,
                        onReady = { pushProps() },
                        onRendererGone = { wv.reload() },
                        onConsoleError = { err ->
                            wv.post { consoleError = err }
                        },
                    )
                    wv.loadUrl("https://${item.virtualHost}/${item.entryFile}")
                }
            },
            update = { container ->
                container.gesturesEnabled = !sheetOpen && !applySheetOpen
            },
        )

        // Subtle live gesture HUD (zoom / rotation / drag indicator)
        AnimatedVisibility(
            visible = gestureHudText != null,
            enter = fadeIn(tween(90)),
            exit = fadeOut(tween(180)),
            modifier = Modifier
                .align(Alignment.TopCenter)
                .statusBarsPadding()
                .padding(top = 68.dp),
        ) {
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(999.dp))
                    .background(
                        if (gestureHudSnapped) Color(0xD8FFFFFF)
                        else Color.Black.copy(alpha = 0.62f)
                    )
                    .padding(horizontal = 16.dp, vertical = 7.dp),
            ) {
                Text(
                    text = gestureHudText.orEmpty(),
                    color = if (gestureHudSnapped) Color(0xFF0A0A0C) else Color.White,
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.SemiBold,
                )
            }
        }

        // Subtle diagnostic badge only shown when a WebView JS/resource error occurs
        if (consoleError != null && chromeVisible) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .statusBarsPadding()
                    .padding(top = 66.dp, start = 16.dp, end = 16.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(Color(0xCCE5484D))
                    .clickable { consoleError = null }
                    .padding(horizontal = 12.dp, vertical = 7.dp),
            ) {
                Text(
                    text = "渲染提示：${consoleError.orEmpty()}",
                    color = Color.White,
                    fontSize = 11.5.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }

        DisposableEffect(Unit) {
            onDispose {
                webViewRef?.apply {
                    evaluateJavascript("if(window.__loomwallSetPaused)window.__loomwallSetPaused(true);", null)
                    stopLoading()
                    loadUrl("about:blank")
                    destroy()
                }
                webViewRef = null
            }
        }

        // Top floating bar (tap screen to toggle immersion)
        AnimatedVisibility(
            visible = chromeVisible,
            enter = fadeIn() + slideInVertically { -it / 2 },
            exit = fadeOut() + slideOutVertically { -it / 2 },
            modifier = Modifier.align(Alignment.TopCenter),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.65f), Color.Transparent)))
                    .statusBarsPadding()
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                BouncyPressBox(
                    onClick = onBack,
                    modifier = Modifier
                        .size(38.dp)
                        .clip(CircleShape)
                        .background(Color.Black.copy(alpha = 0.44f)),
                ) {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Rounded.ArrowBackIosNew,
                            contentDescription = "返回",
                            tint = Color.White,
                            modifier = Modifier.size(16.dp),
                        )
                    }
                }
                Spacer(Modifier.width(12.dp))
                Text(
                    text = item.title,
                    color = Color.White,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Spacer(Modifier.width(10.dp))
                BouncyPressBox(
                    onClick = { chromeVisible = false },
                    modifier = Modifier
                        .size(38.dp)
                        .clip(CircleShape)
                        .background(Color.Black.copy(alpha = 0.44f)),
                ) {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Rounded.VisibilityOff,
                            contentDescription = "隐藏界面",
                            tint = Color.White,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
            }
        }

        // Minimal restore button when chrome is hidden so WebView receives 100% of taps
        AnimatedVisibility(
            visible = !chromeVisible,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier
                .align(Alignment.TopEnd)
                .statusBarsPadding()
                .padding(top = 14.dp, end = 16.dp),
        ) {
            BouncyPressBox(
                onClick = { chromeVisible = true },
                modifier = Modifier
                    .size(38.dp)
                    .clip(CircleShape)
                    .background(Color.Black.copy(alpha = 0.36f)),
            ) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.Rounded.Visibility,
                        contentDescription = "显示界面",
                        tint = Color.White.copy(alpha = 0.88f),
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
        }

        // Bottom floating dock
        AnimatedVisibility(
            visible = chromeVisible,
            enter = fadeIn() + slideInVertically { it / 2 },
            exit = fadeOut() + slideOutVertically { it / 2 },
            modifier = Modifier.align(Alignment.BottomCenter),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.68f))))
                    .navigationBarsPadding()
                    .padding(horizontal = 18.dp, vertical = 20.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                BouncyPressBox(
                    onClick = { sheetOpen = true },
                    modifier = Modifier
                        .height(48.dp)
                        .clip(RoundedCornerShape(999.dp))
                        .background(Color.Black.copy(alpha = 0.56f))
                        .padding(horizontal = 20.dp),
                ) {
                    Row(
                        modifier = Modifier.height(48.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Tune,
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(Modifier.width(6.dp))
                        Text("参数", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                    }
                }

                Button(
                    onClick = {
                        if (isServiceActive) applySheetOpen = true
                        else onOpenSystemPicker()
                    },
                    shape = RoundedCornerShape(999.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = Color.White,
                        contentColor = Color(0xFF0A0A0C),
                    ),
                    contentPadding = PaddingValues(vertical = 13.dp),
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp),
                ) {
                    Text("设为桌面", fontSize = 14.5.sp, fontWeight = FontWeight.Bold)
                }
            }
        }
        // In-window props overlay drawer: avoids ModalBottomSheet's separate Dialog Window,
        // eliminating cross-window SurfaceFlinger alpha-blending overhead over WebView.
        BackHandler(enabled = sheetOpen) {
            sheetOpen = false
        }
        var activeSliderKey by remember { mutableStateOf<String?>(null) }
        LaunchedEffect(sheetOpen) {
            if (!sheetOpen) activeSliderKey = null
        }
        val isAdjusting = sheetOpen && activeSliderKey != null
        val sheetBgAlpha = if (isAdjusting) 0.08f else 0.96f
        val scrimAlpha = if (isAdjusting) 0f else 0.24f
        val inactiveAlpha = if (isAdjusting) 0.14f else 1f

        if (sheetOpen) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = scrimAlpha))
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = {
                            activeSliderKey = null
                            sheetOpen = false
                        },
                    ),
            )
        }

        AnimatedVisibility(
            visible = sheetOpen,
            enter = fadeIn(tween(150)) + slideInVertically(tween(200)) { it / 2 },
            exit = fadeOut(tween(120)) + slideOutVertically(tween(160)) { it / 2 },
            modifier = Modifier.align(Alignment.BottomCenter),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 520.dp)
                    .clip(RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp))
                    .background(p.surface.copy(alpha = sheetBgAlpha))
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = {},
                    )
                    .navigationBarsPadding(),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Box(
                    modifier = Modifier
                        .padding(top = 12.dp, bottom = 8.dp)
                        .width(36.dp)
                        .height(4.dp)
                        .clip(RoundedCornerShape(999.dp))
                        .background(p.textTertiary.copy(alpha = 0.65f * inactiveAlpha)),
                )
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 20.dp)
                        .padding(bottom = 22.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text("壁纸参数", fontSize = 18.sp, fontWeight = FontWeight.Bold, color = p.textPrimary.copy(alpha = inactiveAlpha))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            if (props.isNotEmpty()) {
                                TextButton(onClick = {
                                    prefs.clearWallpaperProps(item.id)
                                    overrideVersion++
                                    pushProps()
                                }) { Text("重置", color = p.textSecondary.copy(alpha = inactiveAlpha)) }
                            }
                            TextButton(onClick = {
                                activeSliderKey = null
                                sheetOpen = false
                            }) { Text("完成", color = p.accent.copy(alpha = inactiveAlpha), fontWeight = FontWeight.SemiBold) }
                        }
                    }
                    Spacer(Modifier.height(6.dp))
                    // Gesture viewport transform summary + reset
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(p.surfaceHigh.copy(alpha = inactiveAlpha))
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "画面手势变换",
                                color = p.textPrimary.copy(alpha = inactiveAlpha),
                                fontSize = 13.5.sp,
                                fontWeight = FontWeight.Medium,
                            )
                            Spacer(Modifier.height(2.dp))
                            Text(
                                text = if (viewTransform.isIdentity) {
                                    if (propBinding.hasOffset || propBinding.hasScale) {
                                        "双指缩放人物 / 旋转画面 · 长按拖动人物"
                                    } else {
                                        "双指缩放 / 旋转 · 长按拖动位置"
                                    }
                                } else {
                                    String.format(
                                        Locale.US,
                                        "画布 %.2f× · %d° · 偏移 (%d%%, %d%%)",
                                        viewTransform.scale,
                                        viewTransform.rotation.roundToInt(),
                                        (viewTransform.offsetX * 100f).roundToInt(),
                                        (viewTransform.offsetY * 100f).roundToInt(),
                                    )
                                },
                                color = p.textTertiary.copy(alpha = inactiveAlpha),
                                fontSize = 11.5.sp,
                            )
                        }
                        if (!viewTransform.isIdentity) {
                            TextButton(
                                onClick = {
                                    val identity = ViewportTransform()
                                    viewTransform = identity
                                    prefs.clearWallpaperTransform(item.id)
                                    gestureContainerRef?.setTransformImmediate(identity)
                                },
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                            ) {
                                Text("复位", color = p.accent.copy(alpha = inactiveAlpha), fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                            }
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                    if (props.isEmpty()) {
                        Text(
                            "该壁纸未定义可调参数。",
                            color = p.textSecondary,
                            fontSize = 13.5.sp,
                            modifier = Modifier.padding(vertical = 18.dp),
                        )
                    } else {
                        val overrides = remember(overrideVersion) { prefs.getWallpaperProps(item.id) }
                        props.forEach { prop ->
                            val isThisActive = activeSliderKey == prop.key
                            PropControlRow(
                                prop = prop,
                                overrides = overrides,
                                overrideVersion = overrideVersion,
                                isThisActive = isThisActive,
                                dimAlpha = if (isAdjusting && !isThisActive) inactiveAlpha else 1f,
                                onActiveChange = { active ->
                                    activeSliderKey = if (active) prop.key
                                    else if (activeSliderKey == prop.key) null
                                    else activeSliderKey
                                },
                                onPreviewDelta = { key, value ->
                                    schedulePropPush(key, value, immediate = false)
                                },
                                onCommit = { key, value ->
                                    prefs.setWallpaperProps(item.id, overrides)
                                    schedulePropPush(key, value, immediate = true)
                                },
                            )
                            Spacer(Modifier.height(10.dp))
                        }
                    }
                }
            }
        }
    }

    if (applySheetOpen) {
        val applySheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = { applySheetOpen = false },
            sheetState = applySheetState,
            containerColor = p.surface,
            contentColor = p.textPrimary,
            shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(start = 22.dp, end = 22.dp, top = 4.dp, bottom = 26.dp),
            ) {
                Text(
                    text = "设为壁纸",
                    color = p.textPrimary,
                    fontSize = 20.sp,
                    fontWeight = FontWeight.Bold,
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    text = "打开系统设置可重新选择仅设为主屏幕，或同时应用到主屏幕与锁屏。",
                    color = p.textSecondary,
                    fontSize = 13.sp,
                    lineHeight = 19.sp,
                )
                Spacer(Modifier.height(22.dp))
                Button(
                    onClick = {
                        applySheetOpen = false
                        onOpenSystemPicker()
                    },
                    shape = RoundedCornerShape(999.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = p.accent,
                        contentColor = p.onAccent,
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(50.dp),
                ) {
                    Text("选择主屏 / 锁屏并应用", fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                }
                Spacer(Modifier.height(10.dp))
                BouncyPressBox(
                    onClick = {
                        applySheetOpen = false
                        onQuickUpdate()
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(50.dp)
                        .clip(RoundedCornerShape(999.dp))
                        .background(p.surfaceHigh),
                ) {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Text(
                            text = "仅更新当前桌面画面",
                            color = p.textPrimary,
                            fontSize = 14.5.sp,
                            fontWeight = FontWeight.Medium,
                        )
                    }
                }
            }
        }
    }

}

@Composable
private fun PropControlRow(
    prop: WallpaperProp,
    overrides: JSONObject,
    overrideVersion: Int,
    isThisActive: Boolean,
    dimAlpha: Float,
    onActiveChange: (Boolean) -> Unit,
    onPreviewDelta: (String, Any) -> Unit,
    onCommit: (String, Any) -> Unit,
) {
    val p = LoomColors
    when (prop) {
        is WallpaperProp.SliderProp -> {
            var v by remember(prop.key, overrideVersion) {
                mutableStateOf(
                    (if (overrides.has(prop.key)) overrides.optDouble(prop.key, prop.defaultValue.toDouble()).toFloat()
                    else prop.defaultValue).coerceIn(prop.min, prop.max)
                )
            }
            var lastSentToken by remember(prop.key, overrideVersion) {
                mutableStateOf(if (prop.isFraction) (v * 100f).roundToInt() else v.roundToInt())
            }
            val interactionSource = remember { MutableInteractionSource() }
            val dragged by interactionSource.collectIsDraggedAsState()
            val pressed by interactionSource.collectIsPressedAsState()
            val interacting = dragged || pressed
            LaunchedEffect(interacting) { onActiveChange(interacting) }
            DisposableEffect(prop.key) { onDispose { onActiveChange(false) } }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(if (isThisActive) Color.Black.copy(alpha = 0.42f) else Color.Transparent)
                    .padding(horizontal = 12.dp, vertical = 4.dp),
            ) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(
                        prop.label,
                        color = if (isThisActive) Color.White else p.textPrimary.copy(alpha = dimAlpha),
                        fontSize = 14.sp,
                        fontWeight = if (isThisActive) FontWeight.SemiBold else FontWeight.Normal,
                    )
                    val label = if (prop.isFraction) String.format(Locale.US, "%.2f", v) else v.roundToInt().toString()
                    Text(
                        label,
                        color = if (isThisActive) Color.White.copy(alpha = 0.92f) else p.textSecondary.copy(alpha = dimAlpha),
                        fontSize = 13.sp,
                    )
                }
                Slider(
                    value = v,
                    interactionSource = interactionSource,
                    onValueChange = { raw ->
                        v = raw
                        val token = if (prop.isFraction) (raw * 100f).roundToInt() else raw.roundToInt()
                        if (token != lastSentToken) {
                            lastSentToken = token
                            val outVal: Any = if (prop.isFraction) token / 100.0 else token
                            overrides.put(prop.key, outVal)
                            onPreviewDelta(prop.key, outVal)
                        }
                    },
                    onValueChangeFinished = {
                        onActiveChange(false)
                        val token = if (prop.isFraction) (v * 100f).roundToInt() else v.roundToInt()
                        val outVal: Any = if (prop.isFraction) token / 100.0 else token
                        overrides.put(prop.key, outVal)
                        onCommit(prop.key, outVal)
                    },
                    valueRange = prop.min..prop.max,
                    colors = SliderDefaults.colors(
                        thumbColor = if (isThisActive) Color.White else p.accent.copy(alpha = dimAlpha),
                        activeTrackColor = if (isThisActive) Color.White else p.accent.copy(alpha = dimAlpha),
                        inactiveTrackColor = if (isThisActive) Color.White.copy(alpha = 0.30f) else p.surfaceHigh.copy(alpha = dimAlpha),
                    ),
                )
            }
        }
        is WallpaperProp.BoolProp -> {
            var checked by remember(prop.key, overrideVersion) {
                mutableStateOf(
                    if (overrides.has(prop.key)) overrides.optBoolean(prop.key, prop.defaultValue)
                    else prop.defaultValue
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(prop.label, color = p.textPrimary.copy(alpha = dimAlpha), fontSize = 14.sp)
                Switch(
                    checked = checked,
                    onCheckedChange = {
                        checked = it
                        overrides.put(prop.key, it)
                        onCommit(prop.key, it)
                    },
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = p.onAccent.copy(alpha = dimAlpha),
                        checkedTrackColor = p.accent.copy(alpha = dimAlpha),
                        uncheckedThumbColor = p.textTertiary.copy(alpha = dimAlpha),
                        uncheckedTrackColor = p.surfaceHigh.copy(alpha = dimAlpha),
                    ),
                )
            }
        }
        is WallpaperProp.ComboProp -> {
            var expanded by remember { mutableStateOf(false) }
            var selectedVal by remember(prop.key, overrideVersion) {
                mutableStateOf(
                    if (overrides.has(prop.key)) overrides.optString(prop.key, prop.defaultValue)
                    else prop.defaultValue
                )
            }
            val selectedLabel = prop.options.firstOrNull { it.value == selectedVal }?.label ?: selectedVal
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(p.surfaceHigh.copy(alpha = dimAlpha))
                    .clickable { expanded = true }
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(prop.label, color = p.textPrimary.copy(alpha = dimAlpha), fontSize = 14.sp)
                Box {
                    Text("$selectedLabel ▾", color = p.textSecondary.copy(alpha = dimAlpha), fontSize = 13.5.sp)
                    DropdownMenu(
                        expanded = expanded,
                        onDismissRequest = { expanded = false },
                        containerColor = p.surface,
                    ) {
                        prop.options.forEach { opt ->
                            DropdownMenuItem(
                                text = { Text(opt.label, color = p.textPrimary) },
                                onClick = {
                                    expanded = false
                                    selectedVal = opt.value
                                    overrides.put(prop.key, opt.value)
                                    onCommit(prop.key, opt.value)
                                },
                            )
                        }
                    }
                }
            }
        }
        is WallpaperProp.TextProp -> {
            var text by remember(prop.key, overrideVersion) {
                mutableStateOf(
                    if (overrides.has(prop.key)) overrides.optString(prop.key, prop.defaultValue)
                    else prop.defaultValue
                )
            }
            OutlinedTextField(
                value = text,
                onValueChange = {
                    text = it
                    overrides.put(prop.key, it)
                    onCommit(prop.key, it)
                },
                label = { Text(prop.label, color = p.textSecondary.copy(alpha = dimAlpha)) },
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

private fun minCoverScale(rotationDeg: Float, viewW: Int, viewH: Int): Float {
    if (viewW <= 0 || viewH <= 0) return 1f
    val rad = Math.toRadians(rotationDeg.toDouble())
    val c = abs(cos(rad)).toFloat()
    val s = abs(sin(rad)).toFloat()
    val w = viewW.toFloat()
    val h = viewH.toFloat()
    val reqForW = c + s * (h / w)
    val reqForH = c + s * (w / h)
    return maxOf(1f, reqForW, reqForH)
}

/**
 * Clamps canvas scale and translation so the rotated WebView always covers the entire viewport
 * with zero black borders. When scale == minCoverScale, translation stays locked at (0, 0);
 * once zoomed in, panning works freely inside the image edges.
 */
private fun clampNoBlackEdges(tf: ViewportTransform, viewW: Int, viewH: Int): ViewportTransform {
    val clean = tf.sanitized()
    if (viewW <= 0 || viewH <= 0) return clean
    val minS = minCoverScale(clean.rotation, viewW, viewH)
    val scale = clean.scale.coerceIn(minS, 6.0f)

    val rad = Math.toRadians(clean.rotation.toDouble())
    val c = abs(cos(rad)).toFloat()
    val s = abs(sin(rad)).toFloat()
    val w = viewW.toFloat()
    val h = viewH.toFloat()

    // Compute exact half-extents allowed along screen X/Y for cardinal rotations,
    // and safe inner-box bounds for arbitrary angles.
    val maxTxPx: Float
    val maxTyPx: Float
    if (s < 0.01f) {
        maxTxPx = ((scale - 1f) * w * 0.5f).coerceAtLeast(0f)
        maxTyPx = ((scale - 1f) * h * 0.5f).coerceAtLeast(0f)
    } else if (c < 0.01f) {
        maxTxPx = ((scale * h - w) * 0.5f).coerceAtLeast(0f)
        maxTyPx = ((scale * w - h) * 0.5f).coerceAtLeast(0f)
    } else {
        // Project rotated rectangle half-extents conservatively
        val slackW = (scale * w - (c * w + s * h)) * 0.5f
        val slackH = (scale * h - (s * w + c * h)) * 0.5f
        val safe = maxOf(0f, minOf(slackW, slackH))
        maxTxPx = safe
        maxTyPx = safe
    }

    val ox = (clean.offsetX * w).coerceIn(-maxTxPx, maxTxPx) / w
    val oy = (clean.offsetY * h).coerceIn(-maxTyPx, maxTyPx) / h
    return ViewportTransform(scale = scale, offsetX = ox, offsetY = oy, rotation = clean.rotation).sanitized()
}

/**
 * Detected project.json slider keys for native character positioning & scaling so gestures
 * move/scale the character inside the wallpaper frame with zero black borders.
 */
private data class LayoutPropBinding(
    val offsetX: WallpaperProp.SliderProp? = null,
    val offsetY: WallpaperProp.SliderProp? = null,
    val scale: WallpaperProp.SliderProp? = null,
) {
    val hasOffset: Boolean get() = offsetX != null && offsetY != null
    val hasScale: Boolean get() = scale != null
}

private fun resolveLayoutPropBinding(props: List<WallpaperProp>): LayoutPropBinding {
    val sliders = props.filterIsInstance<WallpaperProp.SliderProp>()
    fun pick(keys: Set<String>, labelHints: List<String>): WallpaperProp.SliderProp? {
        sliders.firstOrNull { it.key.lowercase(Locale.ROOT) in keys }?.let { return it }
        return sliders.firstOrNull { s ->
            val lbl = s.label.lowercase(Locale.ROOT)
            labelHints.any { lbl.contains(it) }
        }
    }
    return LayoutPropBinding(
        offsetX = pick(
            setOf("offsetx", "offset_x", "posx", "pos_x", "positionx", "char_x"),
            listOf("水平偏移", "横移", "x偏移", "左右偏移"),
        ),
        offsetY = pick(
            setOf("offsety", "offset_y", "posy", "pos_y", "positiony", "char_y"),
            listOf("垂直偏移", "竖移", "y偏移", "上下偏移"),
        ),
        scale = pick(
            setOf("scalectrl", "scale", "zoom", "char_scale", "model_scale"),
            listOf("缩放"),
        ),
    )
}

/**
 * Native FrameLayout wrapping WebView for 120Hz gestures:
 * - When project.json exposes offsetx/offsety/scalectrl (Nikke, Aoqi, CrossCore, PTN, etc.),
 *   long-press drag and pinch-zoom drive those wallpaper properties directly so the character
 *   moves/scales cleanly inside the full-bleed background with NO black edges.
 * - Two-finger rotation still rotates the canvas smoothly (with magnetic snap to 0°/±90°/±180°),
 *   and drag vectors are inverse-rotated so the character always follows your finger direction.
 * - Plain web wallpapers without layout sliders fall back to GPU canvas pan/zoom/rotate.
 */
@SuppressLint("ViewConstructor")
private class TransformGestureLayout(context: Context) : FrameLayout(context) {
    private enum class Mode { IDLE, PENDING, PASSTHROUGH_MOVE, LONG_PRESS_DRAG, TWO_FINGER_TRANSFORM, WAIT_ALL_UP }

    private val touchSlop = (ViewConfiguration.get(context).scaledTouchSlop * 1.6f).coerceAtLeast(36f)
    private val longPressTimeoutMs = 380L
    private val handler = Handler(Looper.getMainLooper())

    private var webView: WebView? = null
    private var transform = ViewportTransform()
    private var mode = Mode.IDLE
    private var downX = 0f
    private var downY = 0f
    private var downTime = 0L
    private var lastTouchRawX = 0f
    private var lastTouchRawY = 0f

    private var baseTransform = ViewportTransform()
    private var baseSpan = 1f
    private var baseAngle = 0f
    private var baseFocusX = 0f
    private var baseFocusY = 0f
    private var wasAngleSnapped = false
    private var lastTransformDirty = false

    // Native wallpaper-property state during gesture
    private var basePropOffsetX = 0f
    private var basePropOffsetY = 0f
    private var basePropScale = 100f
    private var curPropOffsetX = 0f
    private var curPropOffsetY = 0f
    private var curPropScale = 100f
    private var lastPropDirty = false

    var layoutBinding: LayoutPropBinding = LayoutPropBinding()
    var readPropValue: ((WallpaperProp.SliderProp) -> Float)? = null
    var onPropPreview: ((String, Any) -> Unit)? = null
    var onPropsCommit: ((Map<String, Any>) -> Unit)? = null

    var gesturesEnabled: Boolean = true
    var onHudChange: ((String?, Boolean) -> Unit)? = null
    var onTransformCommit: ((ViewportTransform) -> Unit)? = null

    private val longPressRunnable = Runnable {
        if (mode == Mode.PENDING && gesturesEnabled && width > 0 && height > 0) {
            mode = Mode.LONG_PRESS_DRAG
            baseTransform = transform
            downX = lastTouchRawX
            downY = lastTouchRawY
            lastTransformDirty = false
            lastPropDirty = false
            captureBaseProps()
            performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
            sendCancelToChild()
            onHudChange?.invoke(if (layoutBinding.hasOffset) "移动人物" else "移动画面", false)
        }
    }

    init {
        setBackgroundColor(android.graphics.Color.BLACK)
        clipChildren = true
    }

    private fun captureBaseProps() {
        layoutBinding.offsetX?.let {
            val v = readPropValue?.invoke(it) ?: it.defaultValue
            basePropOffsetX = v
            curPropOffsetX = v
        }
        layoutBinding.offsetY?.let {
            val v = readPropValue?.invoke(it) ?: it.defaultValue
            basePropOffsetY = v
            curPropOffsetY = v
        }
        layoutBinding.scale?.let {
            val v = readPropValue?.invoke(it) ?: it.defaultValue
            basePropScale = v
            curPropScale = v
        }
    }

    private fun toPropOutput(prop: WallpaperProp.SliderProp, value: Float): Any =
        if (prop.isFraction) (value * 100f).roundToInt() / 100.0 else value.roundToInt()

    private fun commitAllPending() {
        if (lastPropDirty) {
            val updates = LinkedHashMap<String, Any>()
            layoutBinding.offsetX?.let { updates[it.key] = toPropOutput(it, curPropOffsetX) }
            layoutBinding.offsetY?.let { updates[it.key] = toPropOutput(it, curPropOffsetY) }
            layoutBinding.scale?.let { updates[it.key] = toPropOutput(it, curPropScale) }
            if (updates.isNotEmpty()) {
                onPropsCommit?.invoke(updates)
            }
            lastPropDirty = false
        }
        if (lastTransformDirty) {
            onTransformCommit?.invoke(transform)
            lastTransformDirty = false
        }
    }

    fun attachWebView(wv: WebView, initialTransform: ViewportTransform) {
        removeAllViews()
        webView = wv
        transform = initialTransform.sanitized()
        addView(wv)
        if (width > 0 && height > 0) {
            WebWallpaperRenderer.applyViewTransform(wv, width, height, transform)
        }
    }

    fun setTransformImmediate(tf: ViewportTransform) {
        transform = tf.sanitized()
        webView?.let { WebWallpaperRenderer.applyViewTransform(it, width, height, transform) }
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        webView?.let { WebWallpaperRenderer.applyViewTransform(it, w, h, transform) }
    }

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        val wv = webView ?: return super.dispatchTouchEvent(ev)
        if (!gesturesEnabled) {
            cancelDragLongPress()
            return super.dispatchTouchEvent(ev)
        }

        val action = ev.actionMasked
        when (action) {
            MotionEvent.ACTION_DOWN -> {
                cancelDragLongPress()
                mode = Mode.PENDING
                downX = ev.x
                downY = ev.y
                lastTouchRawX = ev.x
                lastTouchRawY = ev.y
                downTime = ev.downTime
                lastTransformDirty = false
                lastPropDirty = false
                wasAngleSnapped = false
                handler.postDelayed(longPressRunnable, longPressTimeoutMs)
                super.dispatchTouchEvent(ev)
                return true
            }
            MotionEvent.ACTION_POINTER_DOWN -> {
                if (ev.pointerCount >= 2 && mode != Mode.TWO_FINGER_TRANSFORM) {
                    cancelDragLongPress()
                    sendCancelToChild()
                    mode = Mode.TWO_FINGER_TRANSFORM
                    baseTransform = transform
                    baseSpan = pointerSpan(ev).coerceAtLeast(16f)
                    baseAngle = pointerAngleDeg(ev)
                    baseFocusX = pointerFocusX(ev)
                    baseFocusY = pointerFocusY(ev)
                    wasAngleSnapped = false
                    lastTransformDirty = false
                    lastPropDirty = false
                    captureBaseProps()
                    emitTransformHud(snapped = false)
                }
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                lastTouchRawX = ev.x
                lastTouchRawY = ev.y
                when (mode) {
                    Mode.PENDING -> {
                        if (hypot(ev.x - downX, ev.y - downY) > touchSlop) {
                            cancelDragLongPress()
                            mode = Mode.PASSTHROUGH_MOVE
                            super.dispatchTouchEvent(ev)
                        }
                        return true
                    }
                    Mode.PASSTHROUGH_MOVE -> {
                        super.dispatchTouchEvent(ev)
                        return true
                    }
                    Mode.LONG_PRESS_DRAG -> {
                        if (width > 0 && height > 0) {
                            val dx = ev.x - downX
                            val dy = ev.y - downY
                            val pxProp = layoutBinding.offsetX
                            val pyProp = layoutBinding.offsetY
                            if (pxProp != null && pyProp != null) {
                                // Map screen-space drag back into rotated WebView coordinate space
                                // so the character always follows the finger direction accurately.
                                val rad = Math.toRadians((-transform.rotation).toDouble())
                                val c = cos(rad).toFloat()
                                val s = sin(rad).toFloat()
                                val effScale = transform.scale.coerceAtLeast(0.1f)
                                val localDx = (dx * c - dy * s) / effScale
                                val localDy = (dx * s + dy * c) / effScale

                                val nx = (basePropOffsetX + (localDx / width.toFloat()) * 100f).coerceIn(pxProp.min, pxProp.max)
                                val ny = (basePropOffsetY + (localDy / height.toFloat()) * 100f).coerceIn(pyProp.min, pyProp.max)
                                curPropOffsetX = nx
                                curPropOffsetY = ny
                                lastPropDirty = true
                                onPropPreview?.invoke(pxProp.key, toPropOutput(pxProp, nx))
                                onPropPreview?.invoke(pyProp.key, toPropOutput(pyProp, ny))
                                onHudChange?.invoke(
                                    String.format(Locale.US, "人物偏移 · (%d, %d)", nx.roundToInt(), ny.roundToInt()),
                                    false,
                                )
                            } else {
                                val nx = baseTransform.offsetX + dx / width.toFloat()
                                val ny = baseTransform.offsetY + dy / height.toFloat()
                                val clamped = clampNoBlackEdges(
                                    baseTransform.copy(offsetX = nx, offsetY = ny),
                                    width,
                                    height,
                                )
                                transform = clamped
                                WebWallpaperRenderer.applyViewTransform(wv, width, height, transform)
                                lastTransformDirty = true
                                val lockedEdge = clamped.scale <= minCoverScale(clamped.rotation, width, height) + 0.005f &&
                                    abs(clamped.offsetX) < 0.002f && abs(clamped.offsetY) < 0.002f
                                onHudChange?.invoke(
                                    if (lockedEdge) "双指放大后可拖动画面"
                                    else String.format(
                                        Locale.US,
                                        "移动 · (%d%%, %d%%)",
                                        (transform.offsetX * 100f).roundToInt(),
                                        (transform.offsetY * 100f).roundToInt(),
                                    ),
                                    false,
                                )
                            }
                        }
                        return true
                    }
                    Mode.TWO_FINGER_TRANSFORM -> {
                        if (ev.pointerCount >= 2 && width > 0 && height > 0) {
                            val span = pointerSpan(ev).coerceAtLeast(16f)
                            val angle = pointerAngleDeg(ev)
                            val fx = pointerFocusX(ev)
                            val fy = pointerFocusY(ev)
                            val ratio = span / baseSpan

                            val rawRot = PrefsStore.normalizeRotation(baseTransform.rotation + (angle - baseAngle))
                            val snappedRot = snapAngle(rawRot)
                            val isSnapped = snappedRot != null
                            if (isSnapped && !wasAngleSnapped) {
                                performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                            }
                            wasAngleSnapped = isSnapped
                            val finalRot = snappedRot ?: rawRot

                            val scaleProp = layoutBinding.scale
                            val pxProp = layoutBinding.offsetX
                            val pyProp = layoutBinding.offsetY

                            if (scaleProp != null) {
                                val nextScale = (basePropScale * ratio).coerceIn(scaleProp.min, scaleProp.max)
                                curPropScale = nextScale
                                lastPropDirty = true
                                onPropPreview?.invoke(scaleProp.key, toPropOutput(scaleProp, nextScale))
                                if (pxProp != null && pyProp != null) {
                                    val rad = Math.toRadians((-finalRot).toDouble())
                                    val c = cos(rad).toFloat()
                                    val s = sin(rad).toFloat()
                                    val effScale = baseTransform.scale.coerceAtLeast(0.1f)
                                    val dx = fx - baseFocusX
                                    val dy = fy - baseFocusY
                                    val localDx = (dx * c - dy * s) / effScale
                                    val localDy = (dx * s + dy * c) / effScale
                                    val nx = (basePropOffsetX + (localDx / width.toFloat()) * 100f).coerceIn(pxProp.min, pxProp.max)
                                    val ny = (basePropOffsetY + (localDy / height.toFloat()) * 100f).coerceIn(pyProp.min, pyProp.max)
                                    curPropOffsetX = nx
                                    curPropOffsetY = ny
                                    onPropPreview?.invoke(pxProp.key, toPropOutput(pxProp, nx))
                                    onPropPreview?.invoke(pyProp.key, toPropOutput(pyProp, ny))
                                }
                                // Only update canvas rotation when wallpaper exposes native scale slider
                                if (abs(finalRot - transform.rotation) > 0.05f) {
                                    transform = baseTransform.copy(rotation = finalRot).sanitized()
                                    WebWallpaperRenderer.applyViewTransform(wv, width, height, transform)
                                    lastTransformDirty = true
                                }
                            } else {
                                val newScale = (baseTransform.scale * ratio).coerceIn(0.25f, 6.0f)
                                val nx = baseTransform.offsetX + (fx - baseFocusX) / width.toFloat()
                                val ny = baseTransform.offsetY + (fy - baseFocusY) / height.toFloat()
                                transform = clampNoBlackEdges(
                                    ViewportTransform(newScale, nx, ny, finalRot),
                                    width,
                                    height,
                                )
                                WebWallpaperRenderer.applyViewTransform(wv, width, height, transform)
                                lastTransformDirty = true
                            }
                            emitTransformHud(isSnapped)
                        }
                        return true
                    }
                    Mode.WAIT_ALL_UP, Mode.IDLE -> return true
                }
            }
            MotionEvent.ACTION_POINTER_UP -> {
                if (mode == Mode.TWO_FINGER_TRANSFORM) {
                    commitAllPending()
                    onHudChange?.invoke(null, false)
                    mode = Mode.WAIT_ALL_UP
                }
                return true
            }
            MotionEvent.ACTION_UP -> {
                cancelDragLongPress()
                when (mode) {
                    Mode.PENDING -> {
                        val snapped = MotionEvent.obtain(
                            ev.downTime,
                            ev.eventTime,
                            MotionEvent.ACTION_UP,
                            downX,
                            downY,
                            ev.metaState,
                        )
                        try {
                            super.dispatchTouchEvent(snapped)
                        } finally {
                            snapped.recycle()
                        }
                    }
                    Mode.PASSTHROUGH_MOVE -> super.dispatchTouchEvent(ev)
                    Mode.LONG_PRESS_DRAG, Mode.TWO_FINGER_TRANSFORM -> {
                        commitAllPending()
                        onHudChange?.invoke(null, false)
                    }
                    Mode.WAIT_ALL_UP, Mode.IDLE -> Unit
                }
                mode = Mode.IDLE
                return true
            }
            MotionEvent.ACTION_CANCEL -> {
                cancelDragLongPress()
                if (mode == Mode.LONG_PRESS_DRAG || mode == Mode.TWO_FINGER_TRANSFORM) {
                    commitAllPending()
                    onHudChange?.invoke(null, false)
                } else {
                    super.dispatchTouchEvent(ev)
                }
                mode = Mode.IDLE
                return true
            }
        }
        return super.dispatchTouchEvent(ev)
    }

    override fun onDetachedFromWindow() {
        cancelDragLongPress()
        super.onDetachedFromWindow()
    }

    private fun cancelDragLongPress() {
        handler.removeCallbacks(longPressRunnable)
    }

    private fun sendCancelToChild() {
        val now = SystemClock.uptimeMillis()
        val cancel = MotionEvent.obtain(downTime, now, MotionEvent.ACTION_CANCEL, downX, downY, 0)
        try {
            super.dispatchTouchEvent(cancel)
        } finally {
            cancel.recycle()
        }
    }

    private fun emitTransformHud(snapped: Boolean) {
        val label = if (layoutBinding.hasScale) {
            String.format(Locale.US, "人物 %d%% · %d°", curPropScale.roundToInt(), transform.rotation.roundToInt())
        } else {
            String.format(Locale.US, "%.2f× · %d°", transform.scale, transform.rotation.roundToInt())
        }
        onHudChange?.invoke(label, snapped)
    }

    private fun pointerSpan(ev: MotionEvent): Float =
        hypot(ev.getX(1) - ev.getX(0), ev.getY(1) - ev.getY(0))

    private fun pointerAngleDeg(ev: MotionEvent): Float =
        Math.toDegrees(atan2((ev.getY(1) - ev.getY(0)).toDouble(), (ev.getX(1) - ev.getX(0)).toDouble())).toFloat()

    private fun pointerFocusX(ev: MotionEvent): Float = (ev.getX(0) + ev.getX(1)) * 0.5f
    private fun pointerFocusY(ev: MotionEvent): Float = (ev.getY(0) + ev.getY(1)) * 0.5f

    private fun snapAngle(deg: Float): Float? {
        val targets = floatArrayOf(0f, 90f, -90f, 180f, -180f)
        for (t in targets) {
            if (abs(deg - t) <= 4.5f) return if (t == -180f) 180f else t
        }
        return null
    }
}
