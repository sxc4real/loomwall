package dev.loomwall.app.ui.screens

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Wallpaper
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.loomwall.app.ui.theme.LoomColors
import kotlinx.coroutines.launch

private data class OnboardingStep(
    val icon: ImageVector,
    val stepLabel: String,
    val title: String,
    val body: String,
    val note: String,
)

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun OnboardingScreen(
    onFinish: () -> Unit,
) {
    val p = LoomColors
    val steps = listOf(
        OnboardingStep(
            icon = Icons.Rounded.Wifi,
            stepLabel = "第一步",
            title = "同一 Wi-Fi 直连",
            body = "手机和电脑连在同一个 Wi-Fi 下，切到「配对」页即可看到本机直传网址和 6 位配对码。",
            note = "无需安装电脑端软件，也不经过任何云端服务器。",
        ),
        OnboardingStep(
            icon = Icons.Rounded.FolderOpen,
            stepLabel = "第二步",
            title = "拖入网页壁纸文件夹",
            body = "用电脑浏览器打开手机显示的网址，输入配对码，直接拖入壁纸文件夹或 ZIP 压缩包即可离线打包传输。",
            note = "仅支持 Wallpaper Engine 的 web 网页壁纸（不支持 scene / video 类型）。",
        ),
        OnboardingStep(
            icon = Icons.Rounded.Wallpaper,
            stepLabel = "第三步",
            title = "高刷预览与桌面应用",
            body = "支持 10%–100% 渲染分辨率调节、120 Hz 流畅预览、拖动滑块实时透视调参、点击互动以及定时轮播。",
            note = "设为系统动态壁纸后，关掉本软件也不影响桌面正常播放；仅传壁纸时需要打开。",
        ),
    )
    val pagerState = rememberPagerState(pageCount = { steps.size })
    val scope = rememberCoroutineScope()
    val isLast = pagerState.currentPage == steps.lastIndex

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(p.bg)
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(horizontal = 24.dp, vertical = 16.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "织影壁纸",
                color = p.textSecondary,
                fontSize = 13.5.sp,
                fontWeight = FontWeight.Medium,
                letterSpacing = 0.5.sp,
            )
            if (!isLast) {
                TextButton(onClick = onFinish) {
                    Text("跳过", color = p.textSecondary, fontSize = 13.5.sp)
                }
            } else {
                Spacer(Modifier.height(40.dp))
            }
        }

        HorizontalPager(
            state = pagerState,
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f),
        ) { page ->
            val step = steps[page]
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 8.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                Box(
                    modifier = Modifier
                        .size(88.dp)
                        .clip(RoundedCornerShape(26.dp))
                        .background(p.surfaceHigh),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = step.icon,
                        contentDescription = null,
                        tint = p.accent,
                        modifier = Modifier.size(40.dp),
                    )
                }
                Spacer(Modifier.height(28.dp))
                Text(
                    text = step.stepLabel,
                    color = p.textTertiary,
                    fontSize = 12.sp,
                    letterSpacing = 2.sp,
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    text = step.title,
                    color = p.textPrimary,
                    fontSize = 26.sp,
                    fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.Center,
                    letterSpacing = (-0.4).sp,
                )
                Spacer(Modifier.height(14.dp))
                Text(
                    text = step.body,
                    color = p.textSecondary,
                    fontSize = 14.5.sp,
                    lineHeight = 22.sp,
                    textAlign = TextAlign.Center,
                )
                Spacer(Modifier.height(22.dp))
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .background(p.surface)
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                ) {
                    Text(
                        text = step.note,
                        color = p.textTertiary,
                        fontSize = 12.5.sp,
                        lineHeight = 18.5.sp,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 24.dp),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            steps.indices.forEach { idx ->
                val active = idx == pagerState.currentPage
                val dotColor by animateColorAsState(
                    targetValue = if (active) p.accent else p.surfaceHigh,
                    animationSpec = tween(200),
                    label = "dotColor",
                )
                Box(
                    modifier = Modifier
                        .padding(horizontal = 4.dp)
                        .height(6.dp)
                        .width(if (active) 22.dp else 6.dp)
                        .clip(CircleShape)
                        .background(dotColor),
                )
            }
        }

        Button(
            onClick = {
                if (isLast) {
                    onFinish()
                } else {
                    scope.launch {
                        pagerState.animateScrollToPage(pagerState.currentPage + 1)
                    }
                }
            },
            shape = RoundedCornerShape(999.dp),
            colors = ButtonDefaults.buttonColors(
                containerColor = p.accent,
                contentColor = p.onAccent,
            ),
            contentPadding = PaddingValues(vertical = 15.dp),
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 10.dp),
        ) {
            Text(
                text = if (isLast) "开始使用" else "下一步",
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold,
            )
        }
    }
}
