package com.example.ui.components

import android.content.Context
import android.content.Intent
import android.graphics.BitmapFactory
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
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
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.QrCode2
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.local.SourceManagerConfig
import com.example.data.model.OpenProxyProtocol
import com.example.data.model.ProxyPlatform
import com.example.ui.theme.OfflineEmerald
import com.example.viewmodel.ProxyLoginUiState

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProxyLoginSheet(
    config: SourceManagerConfig,
    loginState: ProxyLoginUiState,
    onDismiss: () -> Unit,
    onSelectPlatform: (ProxyPlatform) -> Unit,
    onStartQrLogin: (ProxyPlatform, String) -> Unit,
    onStopQrLogin: () -> Unit,
    onSaveManualCookie: (ProxyPlatform, String, String) -> Unit,
    onLogout: (ProxyPlatform) -> Unit
) {
    val context = LocalContext.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val platform = loginState.platform
    val account = config.proxySettings.accountFor(platform)

    val savedPlatformUrl = config.proxySettings.baseUrlFor(platform).trim()
    val savedProtocol = config.proxySettings.protocolFor(platform)
    val isUserSaved = config.proxySettings.isUserConfigured(platform)

    val defaultApiEndpoint = remember(platform, savedPlatformUrl, savedProtocol, isUserSaved, loginState.initialBaseUrl) {
        when {
            !loginState.initialBaseUrl.isNullOrBlank() -> loginState.initialBaseUrl
            isUserSaved && savedPlatformUrl.isNotBlank() -> savedPlatformUrl
            savedProtocol == platform.loginProtocol && savedPlatformUrl.isNotBlank() -> savedPlatformUrl
            else -> platform.loginProtocol.defaultEndpoint
        }
    }

    var apiBaseUrl by remember(platform, defaultApiEndpoint) { mutableStateOf(defaultApiEndpoint) }
    var manualCookie by remember(platform) { mutableStateOf("") }

    val qrBitmap = remember(loginState.qrImageBytes) {
        loginState.qrImageBytes?.let { bytes ->
            runCatching { BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap() }.getOrNull()
        }
    }

    DisposableEffect(Unit) {
        onDispose { onStopQrLogin() }
    }

    ModalBottomSheet(
        onDismissRequest = {
            onStopQrLogin()
            onDismiss()
        },
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
        shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp)
                .testTag("proxy_login_sheet"),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // Header
            Row(verticalAlignment = Alignment.CenterVertically) {
                Surface(
                    color = MaterialTheme.colorScheme.primaryContainer,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.size(42.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.QrCode2,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(10.dp)
                    )
                }
                Spacer(modifier = Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "反代账号登录中心",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "支持扫码登录、唤起官方 App 授权与 Cookie 同步，解锁完整曲目",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            // 3-Platform Segmented Selector (NetEase / QQ / KuGou)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                ProxyPlatform.loginSupported.forEach { item ->
                    val selected = item == platform
                    val itemLoggedIn = config.proxySettings.accountFor(item).isLoggedIn
                    Surface(
                        onClick = { onSelectPlatform(item) },
                        color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainerHigh,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("login_tab_${item.id}")
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.Center,
                            modifier = Modifier.padding(horizontal = 8.dp)
                        ) {
                            if (itemLoggedIn) {
                                Box(
                                    modifier = Modifier
                                        .size(7.dp)
                                        .clip(CircleShape)
                                        .background(if (selected) Color.White else OfflineEmerald)
                                )
                                Spacer(modifier = Modifier.width(5.dp))
                            }
                            Text(
                                text = item.shortName,
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                color = if (selected) Color.White else MaterialTheme.colorScheme.onSurface,
                                maxLines = 1
                            )
                        }
                    }
                }
            }

            // Active Logged-In Account Card
            if (account.isLoggedIn) {
                Surface(
                    color = OfflineEmerald.copy(alpha = 0.12f),
                    border = BorderStroke(1.dp, OfflineEmerald.copy(alpha = 0.45f)),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.CheckCircle,
                            contentDescription = "已登录",
                            tint = OfflineEmerald,
                            modifier = Modifier.size(22.dp)
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = account.nickname.ifBlank { "${platform.displayName}已登录" },
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = "本地凭证已自动注入 ${platform.loginProtocol.displayName} 请求头",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        TextButton(
                            onClick = { onLogout(platform) },
                            modifier = Modifier.testTag("proxy_logout_button")
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.Logout,
                                contentDescription = "退出登录",
                                tint = MaterialTheme.colorScheme.error,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("退出", color = MaterialTheme.colorScheme.error)
                        }
                    }
                }
            }

            // Reverse-Proxy Auth Server URL Input
            OutlinedTextField(
                value = apiBaseUrl,
                onValueChange = { apiBaseUrl = it },
                label = { Text("${platform.loginProtocol.displayName} 反代服务地址") },
                supportingText = {
                    Text("扫码登录需指向支持登录接口的 ${platform.loginProtocol.displayName} 服务（支持自建部署）")
                },
                singleLine = true,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("login_proxy_url_input")
            )

            // Section A: QR Scan & Direct App Launch
            Surface(
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                shape = RoundedCornerShape(18.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text(
                        text = "${platform.displayName} 扫码 / 唤端登录",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )

                    // Crisp White QR Code Frame
                    Surface(
                        color = Color.White,
                        shape = RoundedCornerShape(16.dp),
                        shadowElevation = 2.dp,
                        modifier = Modifier.size(196.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            when {
                                loginState.isLoadingQr -> {
                                    CircularProgressIndicator(
                                        color = MaterialTheme.colorScheme.primary,
                                        strokeWidth = 2.5.dp
                                    )
                                }
                                qrBitmap != null -> {
                                    Image(
                                        bitmap = qrBitmap,
                                        contentDescription = "${platform.displayName} 登录二维码",
                                        contentScale = ContentScale.Fit,
                                        modifier = Modifier
                                            .size(176.dp)
                                            .padding(4.dp)
                                    )
                                }
                                else -> {
                                    Column(
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                        modifier = Modifier.padding(16.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.QrCode2,
                                            contentDescription = null,
                                            tint = Color(0xFF8E8E93),
                                            modifier = Modifier.size(52.dp)
                                        )
                                        Spacer(modifier = Modifier.height(6.dp))
                                        Text(
                                            text = "点击下方按钮\n生成登录二维码",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = Color(0xFF636366),
                                            textAlign = TextAlign.Center
                                        )
                                    }
                                }
                            }
                        }
                    }

                    // Live Status Line
                    Text(
                        text = loginState.statusText,
                        style = MaterialTheme.typography.bodySmall,
                        color = when {
                            loginState.authorizedJustNow -> OfflineEmerald
                            loginState.isError -> MaterialTheme.colorScheme.error
                            else -> MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        textAlign = TextAlign.Center
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Button(
                            onClick = { onStartQrLogin(platform, apiBaseUrl) },
                            enabled = !loginState.isLoadingQr,
                            shape = RoundedCornerShape(12.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary),
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("fetch_qr_button")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Refresh,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(if (qrBitmap != null) "刷新二维码" else "获取二维码")
                        }

                        OutlinedButton(
                            onClick = { launchPlatformAppOrWeb(context, platform, loginState.qrUrl) },
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("launch_app_login_button")
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.OpenInNew,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("直接唤端")
                        }
                    }
                }
            }

            // Section B: Manual Cookie Import & Server Sync (especially handy for QQMusicApi)
            Surface(
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Rounded.Key,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = "手动导入 / 同步 Cookie 凭证",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold
                        )
                    }
                    Text(
                        text = "若公共节点限制扫码，也可从浏览器网页版复制 Cookie 粘贴至此（保存后仅存本机，并自动同步至反代服务）。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    OutlinedTextField(
                        value = manualCookie,
                        onValueChange = { manualCookie = it },
                        label = { Text("粘贴 ${platform.shortName} Cookie") },
                        placeholder = { Text(platform.cookieExample) },
                        minLines = 2,
                        maxLines = 3,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("manual_cookie_input")
                    )
                    Button(
                        onClick = { onSaveManualCookie(platform, apiBaseUrl, manualCookie) },
                        enabled = !loginState.isSyncingCookie && manualCookie.isNotBlank(),
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("save_cookie_button")
                    ) {
                        Text(if (loginState.isSyncingCookie) "正在同步凭证…" else "保存并同步 Cookie")
                    }
                }
            }
        }
    }
}

private fun launchPlatformAppOrWeb(context: Context, platform: ProxyPlatform, qrUrl: String?) {
    // 1. If we already have a live QR authorization URL, open it so the installed App/Browser can handle auth directly
    if (!qrUrl.isNullOrBlank()) {
        val qrIntent = Intent(Intent.ACTION_VIEW, Uri.parse(qrUrl)).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        if (runCatching { context.startActivity(qrIntent) }.isSuccess) return
    }

    // 2. Try launching the native official music app directly via URI scheme
    val appIntent = Intent(Intent.ACTION_VIEW, Uri.parse(platform.appLaunchUri)).apply {
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
    if (runCatching { context.startActivity(appIntent) }.isSuccess) return

    // 3. Fallback to official web login page cleanly
    val webIntent = Intent(Intent.ACTION_VIEW, Uri.parse(platform.webLoginUrl)).apply {
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
    val openedWeb = runCatching { context.startActivity(webIntent) }.isSuccess
    if (!openedWeb) {
        Toast.makeText(context, "未检测到 ${platform.displayName} 客户端或浏览器", Toast.LENGTH_SHORT).show()
    }
}
