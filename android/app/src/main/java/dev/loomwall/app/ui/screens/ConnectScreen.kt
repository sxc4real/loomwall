package dev.loomwall.app.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Bitmap
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.os.Build
import android.widget.Toast
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.HelpOutline
import androidx.compose.material.icons.rounded.QrCode2
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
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
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.loomwall.app.net.NetworkUtils
import dev.loomwall.app.net.QrCodeGenerator
import dev.loomwall.app.ui.components.BouncyPressBox
import dev.loomwall.app.ui.components.InsetGroupCard
import dev.loomwall.app.ui.components.PairingPulseRings
import dev.loomwall.app.ui.theme.LoomColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ConnectScreen(
    serverRunning: Boolean,
    serverPort: Int,
    pairCode: String,
    onRotateCode: () -> Unit,
) {
    val p = LoomColors
    val ctx = LocalContext.current
    var ip by remember(serverRunning, serverPort) { mutableStateOf(NetworkUtils.getLocalIpv4(ctx)) }
    val webUrl = remember(ip, serverPort) { "http://$ip:$serverPort" }
    val deviceName = remember { "${Build.MANUFACTURER} ${Build.MODEL}".trim() }
    val groupedCode = if (pairCode.length == 6) "${pairCode.substring(0, 3)} · ${pairCode.substring(3)}" else pairCode

    var showQrSheet by remember { mutableStateOf(false) }
    var showHelpSheet by remember { mutableStateOf(false) }
    var qrBitmap by remember { mutableStateOf<Bitmap?>(null) }

    // Auto-refresh displayed LAN IP whenever Wi-Fi/hotspot switches
    DisposableEffect(ctx) {
        val cm = ctx.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                ip = NetworkUtils.getLocalIpv4(ctx)
            }
            override fun onLost(network: Network) {
                ip = NetworkUtils.getLocalIpv4(ctx)
            }
            override fun onCapabilitiesChanged(network: Network, networkCapabilities: NetworkCapabilities) {
                ip = NetworkUtils.getLocalIpv4(ctx)
            }
        }
        val req = NetworkRequest.Builder()
            .addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
            .addTransportType(NetworkCapabilities.TRANSPORT_ETHERNET)
            .build()
        try { cm.registerNetworkCallback(req, callback) } catch (_: Throwable) {}
        onDispose {
            try { cm.unregisterNetworkCallback(callback) } catch (_: Throwable) {}
        }
    }

    LaunchedEffect(showQrSheet, webUrl) {
        if (showQrSheet) {
            qrBitmap = withContext(Dispatchers.IO) { QrCodeGenerator.generate(webUrl, 560) }
        }
    }

    fun copyText(label: String, text: String, toast: String) {
        val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        cm.setPrimaryClip(ClipData.newPlainText(label, text))
        Toast.makeText(ctx, toast, Toast.LENGTH_SHORT).show()
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(start = 20.dp, end = 20.dp, top = 18.dp, bottom = 108.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            text = "配对",
            color = p.textPrimary,
            fontSize = 30.sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = (-0.5).sp,
            modifier = Modifier.fillMaxWidth(),
        )
        Text(
            text = if (serverRunning) "同一 Wi-Fi 下，电脑端可自动发现本机" else "等待局域网就绪",
            color = p.textSecondary,
            fontSize = 13.sp,
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 4.dp),
        )

        Spacer(Modifier.height(22.dp))

        // AirDrop-style pulsing rings framing the 6-digit pairing code directly
        Box(
            modifier = Modifier.size(260.dp),
            contentAlignment = Alignment.Center,
        ) {
            PairingPulseRings(
                active = serverRunning,
                color = p.accent,
                modifier = Modifier.fillMaxSize(),
            )
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    text = "配对码",
                    color = p.textTertiary,
                    fontSize = 12.sp,
                    letterSpacing = 2.5.sp,
                )
                Spacer(Modifier.height(8.dp))
                AnimatedContent(
                    targetState = groupedCode,
                    transitionSpec = { (fadeIn() + scaleIn(initialScale = 0.92f)) togetherWith fadeOut() },
                    label = "pairCode",
                ) { codeText ->
                    Text(
                        text = codeText,
                        color = p.textPrimary,
                        fontSize = 42.sp,
                        fontWeight = FontWeight.Bold,
                        fontFamily = FontFamily.Monospace,
                        letterSpacing = 2.sp,
                    )
                }
                Spacer(Modifier.height(14.dp))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .clip(RoundedCornerShape(999.dp))
                        .background(p.surface)
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(7.dp)
                            .clip(CircleShape)
                            .background(if (serverRunning) Color(0xFF34D399) else p.textTertiary),
                    )
                    Spacer(Modifier.width(7.dp))
                    Text(
                        text = if (serverRunning) "$deviceName · 在线" else "未就绪",
                        color = p.textSecondary,
                        fontSize = 12.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }

        Spacer(Modifier.height(18.dp))

        // Browser direct-upload card
        InsetGroupCard(
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(18.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "网页直传",
                            color = p.textPrimary,
                            fontSize = 15.5.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(
                            text = "电脑浏览器打开即可拖入文件夹或 ZIP",
                            color = p.textTertiary,
                            fontSize = 12.sp,
                            modifier = Modifier.padding(top = 2.dp),
                        )
                    }
                    BouncyPressBox(
                        onClick = { showQrSheet = true },
                    ) {
                        Box(
                            modifier = Modifier
                                .size(38.dp)
                                .clip(CircleShape)
                                .background(p.surfaceHigh),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.QrCode2,
                                contentDescription = "显示网页直传二维码",
                                tint = p.textPrimary,
                                modifier = Modifier.size(20.dp),
                            )
                        }
                    }
                }

                Spacer(Modifier.height(14.dp))

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(p.surfaceHigh)
                        .clickable { copyText("LoomWall URL", webUrl, "已复制直传网址") }
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = webUrl,
                        color = p.textPrimary,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold,
                        fontFamily = FontFamily.Monospace,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    Spacer(Modifier.width(8.dp))
                    Icon(
                        imageVector = Icons.Rounded.ContentCopy,
                        contentDescription = "复制网址",
                        tint = p.textSecondary,
                        modifier = Modifier.size(16.dp),
                    )
                }

                Text(
                    text = "无需安装电脑端软件，打开网址并输入配对码即可直接拖入壁纸文件夹；右上角二维码方便平板或另一部手机扫码打开。",
                    color = p.textSecondary,
                    fontSize = 12.sp,
                    lineHeight = 17.5.sp,
                    modifier = Modifier.padding(top = 12.dp),
                )
            }
        }

        Spacer(Modifier.height(22.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Button(
                onClick = {
                    copyText("LoomWall", "$webUrl  配对码：$pairCode", "已复制连接信息")
                },
                shape = RoundedCornerShape(999.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = p.accent,
                    contentColor = p.onAccent,
                ),
                contentPadding = PaddingValues(vertical = 13.dp),
                modifier = Modifier.weight(1f),
            ) {
                Text("复制连接信息", fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
            }
            OutlinedButton(
                onClick = {
                    onRotateCode()
                    Toast.makeText(ctx, "已更换配对码", Toast.LENGTH_SHORT).show()
                },
                shape = RoundedCornerShape(999.dp),
                contentPadding = PaddingValues(vertical = 13.dp),
                modifier = Modifier.weight(1f),
            ) {
                Text("更换配对码", color = p.textPrimary, fontWeight = FontWeight.Medium, fontSize = 14.sp)
            }
        }

        Spacer(Modifier.height(14.dp))

        Row(
            modifier = Modifier
                .clip(RoundedCornerShape(999.dp))
                .clickable { showHelpSheet = true }
                .padding(horizontal = 14.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = Icons.Rounded.HelpOutline,
                contentDescription = null,
                tint = p.textTertiary,
                modifier = Modifier.size(16.dp),
            )
            Spacer(Modifier.width(6.dp))
            Text(
                text = "连不上？查看排查建议",
                color = p.textSecondary,
                fontSize = 12.5.sp,
            )
        }
    }

    if (showHelpSheet) {
        ModalBottomSheet(
            onDismissRequest = { showHelpSheet = false },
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
                Text("连接排查", color = p.textPrimary, fontSize = 19.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(14.dp))
                Text(
                    text = "1. 确认手机和电脑连的是同一个 Wi-Fi，且手机停留在织影壁纸前台。\n\n" +
                        "2. 如果电脑开了 VPN / 代理，请临时关闭或将局域网 IP 加入直连规则。\n\n" +
                        "3. 部分公共/校园网 Wi-Fi 开启了 AP 隔离，可改用手机开热点给电脑连接。\n\n" +
                        "4. 目前仅支持 Wallpaper Engine 的 web 网页壁纸（不支持 scene / video 类型）。",
                    color = p.textSecondary,
                    fontSize = 13.5.sp,
                    lineHeight = 20.5.sp,
                )
                Spacer(Modifier.height(20.dp))
                Button(
                    onClick = { showHelpSheet = false },
                    shape = RoundedCornerShape(999.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = p.accent, contentColor = p.onAccent),
                    modifier = Modifier.fillMaxWidth().height(48.dp),
                ) {
                    Text("知道了", fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }

    if (showQrSheet) {
        ModalBottomSheet(
            onDismissRequest = { showQrSheet = false },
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
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    text = "扫码打开网页直传",
                    color = p.textPrimary,
                    fontSize = 19.sp,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    text = "供平板或另一部手机扫码打开上传页",
                    color = p.textSecondary,
                    fontSize = 13.sp,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(top = 6.dp),
                )
                Spacer(Modifier.height(22.dp))
                Box(
                    modifier = Modifier
                        .size(204.dp)
                        .shadow(16.dp, RoundedCornerShape(24.dp), ambientColor = Color.Black.copy(alpha = 0.25f))
                        .clip(RoundedCornerShape(24.dp))
                        .background(Color.White)
                        .padding(16.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    qrBitmap?.let { bmp ->
                        Image(
                            bitmap = bmp.asImageBitmap(),
                            contentDescription = "网页直传二维码",
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                }
                Spacer(Modifier.height(16.dp))
                Text(
                    text = webUrl,
                    color = p.textSecondary,
                    fontSize = 13.5.sp,
                    fontFamily = FontFamily.Monospace,
                )
                Spacer(Modifier.height(20.dp))
                Button(
                    onClick = {
                        copyText("LoomWall URL", webUrl, "已复制直传网址")
                        showQrSheet = false
                    },
                    shape = RoundedCornerShape(999.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = p.accent,
                        contentColor = p.onAccent,
                    ),
                    contentPadding = PaddingValues(vertical = 13.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text("复制网址", fontWeight = FontWeight.SemiBold, fontSize = 14.5.sp)
                }
            }
        }
    }
}
