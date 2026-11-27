package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material.icons.rounded.HighQuality
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.NetworkCheck
import androidx.compose.material.icons.rounded.QrCode2
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.material.icons.rounded.Restore
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.local.SourceManagerConfig
import com.example.data.model.AudioQuality
import com.example.data.model.MusicSourceType
import com.example.data.model.OpenProxyProtocol
import com.example.data.model.ProxyPlatform
import com.example.data.remote.SourceHealthStatus
import com.example.data.remote.SourceHealthSummary
import com.example.ui.theme.OfflineEmerald
import com.example.ui.theme.WarmAmber

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun SourceSettingsSheet(
    config: SourceManagerConfig,
    sourceHealth: SourceHealthSummary,
    neteasePingStatus: String?,
    qqPingStatus: String?,
    kugouPingStatus: String?,
    onDismiss: () -> Unit,
    onSelectActiveSource: (MusicSourceType) -> Unit,
    onToggleSourceEnabled: (MusicSourceType, Boolean) -> Unit,
    onEnableChineseOnly: () -> Unit,
    onEnableAllSources: () -> Unit,
    onSelectAudioQuality: (AudioQuality) -> Unit,
    onRunHealthCheck: (Boolean) -> Unit,
    onSaveNeteaseProxy: (OpenProxyProtocol, String) -> Unit,
    onPingNeteaseProxy: (OpenProxyProtocol, String) -> Unit,
    onSaveQqProxy: (OpenProxyProtocol, String) -> Unit,
    onPingQqProxy: (OpenProxyProtocol, String) -> Unit,
    onSaveKugouProxy: (OpenProxyProtocol, String) -> Unit,
    onPingKugouProxy: (OpenProxyProtocol, String) -> Unit,
    onOpenProxyLogin: (ProxyPlatform, String?) -> Unit,
    onOpenSubsonicConfig: () -> Unit,
    onResetDefaults: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    var neteaseProtocol by remember(config.proxySettings.neteaseProtocol) {
        mutableStateOf(config.proxySettings.neteaseProtocol)
    }
    var neteaseUrl by remember(config.proxySettings.neteaseBaseUrl) {
        mutableStateOf(config.proxySettings.neteaseBaseUrl)
    }
    var qqProtocol by remember(config.proxySettings.qqProtocol) {
        mutableStateOf(config.proxySettings.qqProtocol)
    }
    var qqUrl by remember(config.proxySettings.qqBaseUrl) {
        mutableStateOf(config.proxySettings.qqBaseUrl)
    }
    var kugouProtocol by remember(config.proxySettings.kugouProtocol) {
        mutableStateOf(config.proxySettings.kugouProtocol)
    }
    var kugouUrl by remember(config.proxySettings.kugouBaseUrl) {
        mutableStateOf(config.proxySettings.kugouBaseUrl)
    }

    val loggedInCount = ProxyPlatform.loginSupported.count { config.proxySettings.accountFor(it).isLoggedIn }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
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
                .testTag("source_settings_sheet"),
            verticalArrangement = Arrangement.spacedBy(18.dp)
        ) {
            // Sheet Header
            Row(verticalAlignment = Alignment.CenterVertically) {
                Surface(
                    color = MaterialTheme.colorScheme.primaryContainer,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.size(42.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Tune,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(10.dp)
                    )
                }
                Spacer(modifier = Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "音源与播放设置",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "音频质量、音源健康测速、开源反代与账号授权",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            // Streaming Audio Quality Selector Card (Standard / High / Lossless)
            val selectedQuality = config.proxySettings.audioQuality
            val activeSource = config.activeSourceValid
            Column(
                verticalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.testTag("audio_quality_section")
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Rounded.HighQuality,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = "流媒体音频质量",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                    Surface(
                        color = MaterialTheme.colorScheme.primaryContainer,
                        shape = RoundedCornerShape(999.dp)
                    ) {
                        Text(
                            text = selectedQuality.displayName,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                        )
                    }
                }

                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        AudioQuality.entries.forEachIndexed { index, quality ->
                            val isSelected = selectedQuality == quality
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { onSelectAudioQuality(quality) }
                                    .padding(horizontal = 14.dp, vertical = 12.dp)
                                    .testTag("audio_quality_${quality.name.lowercase()}"),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    imageVector = if (isSelected) {
                                        Icons.Rounded.CheckCircle
                                    } else {
                                        Icons.Rounded.RadioButtonUnchecked
                                    },
                                    contentDescription = quality.displayName,
                                    tint = if (isSelected) {
                                        MaterialTheme.colorScheme.primary
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.65f)
                                    },
                                    modifier = Modifier.size(22.dp)
                                )
                                Spacer(modifier = Modifier.width(12.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Text(
                                            text = quality.displayName,
                                            style = MaterialTheme.typography.titleSmall,
                                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.SemiBold,
                                            color = if (isSelected) {
                                                MaterialTheme.colorScheme.primary
                                            } else {
                                                MaterialTheme.colorScheme.onSurface
                                            }
                                        )
                                        Spacer(modifier = Modifier.width(8.dp))
                                        Surface(
                                            color = if (quality == AudioQuality.LOSSLESS) {
                                                OfflineEmerald.copy(alpha = 0.16f)
                                            } else if (isSelected) {
                                                MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)
                                            } else {
                                                MaterialTheme.colorScheme.surface.copy(alpha = 0.7f)
                                            },
                                            shape = RoundedCornerShape(6.dp)
                                        ) {
                                            Text(
                                                text = quality.badgeLabel,
                                                style = MaterialTheme.typography.labelSmall,
                                                fontWeight = FontWeight.SemiBold,
                                                color = when {
                                                    quality == AudioQuality.LOSSLESS -> OfflineEmerald
                                                    isSelected -> MaterialTheme.colorScheme.primary
                                                    else -> MaterialTheme.colorScheme.onSurfaceVariant
                                                },
                                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                            )
                                        }
                                    }
                                    Spacer(modifier = Modifier.height(2.dp))
                                    Text(
                                        text = "${quality.specSummary} · ${quality.detailDescription}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                            if (index < AudioQuality.entries.lastIndex) {
                                HorizontalDivider(
                                    modifier = Modifier.padding(horizontal = 14.dp),
                                    thickness = 0.5.dp,
                                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f)
                                )
                            }
                        }
                    }
                }

                // Per-source Audio Quality Compatibility Hint
                Surface(
                    color = if (activeSource.supportsQualitySwitching) {
                        OfflineEmerald.copy(alpha = 0.1f)
                    } else {
                        MaterialTheme.colorScheme.surfaceContainerHigh
                    },
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 9.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = if (activeSource.supportsQualitySwitching) {
                                Icons.Rounded.CheckCircle
                            } else {
                                Icons.Rounded.Info
                            },
                            contentDescription = null,
                            tint = if (activeSource.supportsQualitySwitching) {
                                OfflineEmerald
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "当前音源「${activeSource.shortName}」：${activeSource.qualityCapabilitySummary}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            // Prominent Reverse-Proxy Login Entry Card (QR Scan / Direct App Launch)
            val preferredLoginPlatform = when (config.activeSourceValid) {
                MusicSourceType.QQ_PROXY -> ProxyPlatform.QQ
                MusicSourceType.KUGOU_PROXY -> ProxyPlatform.KUGOU
                else -> ProxyPlatform.NETEASE
            }
            val preferredDraftUrl = when (preferredLoginPlatform) {
                ProxyPlatform.QQ -> qqUrl
                ProxyPlatform.KUGOU -> kugouUrl
                else -> neteaseUrl
            }
            Surface(
                onClick = { onOpenProxyLogin(preferredLoginPlatform, preferredDraftUrl) },
                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)),
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("open_proxy_login_center")
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Surface(
                        color = MaterialTheme.colorScheme.primary,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.size(40.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.QrCode2,
                            contentDescription = "反代扫码登录",
                            tint = Color.White,
                            modifier = Modifier.padding(9.dp)
                        )
                    }
                    Spacer(modifier = Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "反代账号登录（扫码 / 直接唤端）",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = if (loggedInCount > 0) {
                                "已授权 $loggedInCount 个平台账号 · 支持网易云 / QQ音乐 / 酷狗"
                            } else {
                                "绑定个人账号凭证解锁完整版歌曲，告别 30 秒试听"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary
                    )
                }
            }

            // Source Connection Health Check Dashboard Card
            Surface(
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("source_health_dashboard_card")
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (sourceHealth.isChecking) {
                            CircularProgressIndicator(
                                color = MaterialTheme.colorScheme.primary,
                                strokeWidth = 2.dp,
                                modifier = Modifier.size(20.dp)
                            )
                        } else {
                            Icon(
                                imageVector = Icons.Rounded.Speed,
                                contentDescription = null,
                                tint = OfflineEmerald,
                                modifier = Modifier.size(22.dp)
                            )
                        }
                        Spacer(modifier = Modifier.width(10.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "音源连接健康度检查（启动自动择优）",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = sourceHealth.summaryText
                                    ?: "启动时自动轮询全部已配置开源音源，按响应延迟排序并将最快可用音源设为默认",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Spacer(modifier = Modifier.width(8.dp))
                        TextButton(
                            onClick = { onRunHealthCheck(false) },
                            enabled = !sourceHealth.isChecking,
                            modifier = Modifier
                                .height(48.dp)
                                .testTag("run_health_check_button")
                        ) {
                            Text(if (sourceHealth.isChecking) "体检中" else "立即体检")
                        }
                    }

                    if (sourceHealth.isChecking && sourceHealth.totalCount > 0) {
                        val progress = (sourceHealth.checkedCount.toFloat() / sourceHealth.totalCount.toFloat())
                            .coerceIn(0f, 1f)
                        LinearProgressIndicator(
                            progress = { progress },
                            color = MaterialTheme.colorScheme.primary,
                            trackColor = MaterialTheme.colorScheme.surfaceVariant,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(4.dp)
                        )
                    }
                }
            }

            // Section 1: Latency-Ranked Source Health Leaderboard & Quick Switcher
            val rankedEnabledSources = remember(config.enabledSources, sourceHealth.sortedSources, sourceHealth.results) {
                val enabledSet = config.enabledSources.toSet()
                val sortedFromHealth = sourceHealth.sortedSources.filter { it in enabledSet }
                val remaining = config.enabledSources.filter { it !in sortedFromHealth }
                (sortedFromHealth + remaining).ifEmpty { config.enabledSources }
            }

            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = "音源延迟排行与切换",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Surface(
                            onClick = onEnableChineseOnly,
                            color = MaterialTheme.colorScheme.primaryContainer,
                            shape = RoundedCornerShape(999.dp),
                            modifier = Modifier.testTag("chinese_only_mode_button")
                        ) {
                            Text(
                                text = "仅中文源",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.primary,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                            )
                        }
                        Surface(
                            onClick = onEnableAllSources,
                            color = MaterialTheme.colorScheme.surfaceContainerHigh,
                            shape = RoundedCornerShape(999.dp),
                            modifier = Modifier.testTag("all_sources_mode_button")
                        ) {
                            Text(
                                text = "全部音源",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                            )
                        }
                    }
                }

                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    rankedEnabledSources.forEachIndexed { index, source ->
                        val isActive = config.activeSourceValid == source
                        val health = sourceHealth.results[source]
                        val isFastest = sourceHealth.fastestSource == source && health?.isAvailable == true
                        val statusBadgeColor = when (health?.status) {
                            SourceHealthStatus.HEALTHY -> OfflineEmerald
                            SourceHealthStatus.DEGRADED -> WarmAmber
                            SourceHealthStatus.UNREACHABLE -> MaterialTheme.colorScheme.error
                            else -> MaterialTheme.colorScheme.onSurfaceVariant
                        }
                        val statusLabel = when (health?.status) {
                            SourceHealthStatus.HEALTHY -> "${health.latencyMs ?: 0}ms"
                            SourceHealthStatus.DEGRADED -> "${health.latencyMs ?: 0}ms · 较慢"
                            SourceHealthStatus.CHECKING -> "测速中"
                            SourceHealthStatus.UNREACHABLE -> "不可用"
                            SourceHealthStatus.UNCONFIGURED -> "未配置"
                            null -> "待检测"
                        }

                        Surface(
                            onClick = { onSelectActiveSource(source) },
                            color = if (isActive) {
                                MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f)
                            } else {
                                MaterialTheme.colorScheme.surfaceContainerHigh
                            },
                            border = if (isActive) {
                                BorderStroke(1.2.dp, MaterialTheme.colorScheme.primary)
                            } else null,
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("quick_switch_${source.id}")
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 14.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                // Latency Rank Indicator
                                Surface(
                                    color = if (isFastest) {
                                        OfflineEmerald.copy(alpha = 0.18f)
                                    } else {
                                        MaterialTheme.colorScheme.surface.copy(alpha = 0.65f)
                                    },
                                    shape = RoundedCornerShape(8.dp)
                                ) {
                                    Text(
                                        text = "#${index + 1}",
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.Bold,
                                        color = if (isFastest) OfflineEmerald else MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 4.dp)
                                    )
                                }
                                Spacer(modifier = Modifier.width(10.dp))

                                Column(modifier = Modifier.weight(1f)) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Text(
                                            text = source.displayName,
                                            style = MaterialTheme.typography.titleSmall,
                                            fontWeight = FontWeight.SemiBold,
                                            color = if (isActive) {
                                                MaterialTheme.colorScheme.primary
                                            } else {
                                                MaterialTheme.colorScheme.onSurface
                                            },
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f, fill = false)
                                        )
                                        if (isFastest) {
                                            Spacer(modifier = Modifier.width(6.dp))
                                            Surface(
                                                color = OfflineEmerald.copy(alpha = 0.16f),
                                                shape = RoundedCornerShape(6.dp)
                                            ) {
                                                Text(
                                                    text = "最快默认",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    fontWeight = FontWeight.SemiBold,
                                                    color = OfflineEmerald,
                                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                                )
                                            }
                                        }
                                    }
                                    Spacer(modifier = Modifier.height(2.dp))
                                    val subInfo = health?.let { h ->
                                        listOf(h.endpointLabel, h.detail)
                                            .filter { it.isNotBlank() }
                                            .distinct()
                                            .joinToString(" · ")
                                    }.orEmpty().ifBlank { source.description }
                                    Text(
                                        text = subInfo,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                Spacer(modifier = Modifier.width(8.dp))

                                // Latency / Status Pill
                                Surface(
                                    color = statusBadgeColor.copy(alpha = 0.14f),
                                    shape = RoundedCornerShape(999.dp)
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        if (health?.status == SourceHealthStatus.CHECKING) {
                                            CircularProgressIndicator(
                                                color = MaterialTheme.colorScheme.primary,
                                                strokeWidth = 1.5.dp,
                                                modifier = Modifier.size(10.dp)
                                            )
                                            Spacer(modifier = Modifier.width(4.dp))
                                        }
                                        Text(
                                            text = statusLabel,
                                            style = MaterialTheme.typography.labelSmall,
                                            fontWeight = FontWeight.SemiBold,
                                            color = statusBadgeColor
                                        )
                                    }
                                }
                                Spacer(modifier = Modifier.width(8.dp))
                                if (isActive) {
                                    Icon(
                                        imageVector = Icons.Rounded.CheckCircle,
                                        contentDescription = "当前音源",
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(20.dp)
                                    )
                                } else {
                                    Text(
                                        text = "切换",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Section 3: NetEase Open Proxy Configuration
            ProxyEndpointConfigCard(
                title = "网易云开源代理接口",
                protocols = OpenProxyProtocol.neteaseSupported,
                selectedProtocol = neteaseProtocol,
                baseUrl = neteaseUrl,
                pingStatus = neteasePingStatus,
                isLoggedIn = config.proxySettings.neteaseAccount.isLoggedIn,
                isUserConfigured = config.proxySettings.neteaseUserConfigured,
                autoLatencyMs = config.proxySettings.neteaseAutoLatencyMs,
                tagPrefix = "netease",
                onSelectProtocol = { proto ->
                    neteaseProtocol = proto
                    neteaseUrl = if (proto == config.proxySettings.neteaseProtocol) {
                        config.proxySettings.neteaseBaseUrl
                    } else {
                        proto.defaultEndpoint
                    }
                },
                onUrlChange = { neteaseUrl = it },
                onPing = { onPingNeteaseProxy(neteaseProtocol, neteaseUrl) },
                onSave = { onSaveNeteaseProxy(neteaseProtocol, neteaseUrl) },
                onOpenLogin = { onOpenProxyLogin(ProxyPlatform.NETEASE, neteaseUrl) }
            )

            // Section 4: QQ Music Open Proxy Configuration
            ProxyEndpointConfigCard(
                title = "QQ 音乐开源代理接口",
                protocols = OpenProxyProtocol.qqSupported,
                selectedProtocol = qqProtocol,
                baseUrl = qqUrl,
                pingStatus = qqPingStatus,
                isLoggedIn = config.proxySettings.qqAccount.isLoggedIn,
                isUserConfigured = config.proxySettings.qqUserConfigured,
                autoLatencyMs = config.proxySettings.qqAutoLatencyMs,
                tagPrefix = "qq",
                onSelectProtocol = { proto ->
                    qqProtocol = proto
                    qqUrl = if (proto == config.proxySettings.qqProtocol) {
                        config.proxySettings.qqBaseUrl
                    } else {
                        proto.defaultEndpoint
                    }
                },
                onUrlChange = { qqUrl = it },
                onPing = { onPingQqProxy(qqProtocol, qqUrl) },
                onSave = { onSaveQqProxy(qqProtocol, qqUrl) },
                onOpenLogin = { onOpenProxyLogin(ProxyPlatform.QQ, qqUrl) }
            )

            // Section 5: KuGou Open Proxy Configuration
            ProxyEndpointConfigCard(
                title = "酷狗开源代理接口",
                protocols = OpenProxyProtocol.kugouSupported,
                selectedProtocol = kugouProtocol,
                baseUrl = kugouUrl,
                pingStatus = kugouPingStatus,
                isLoggedIn = config.proxySettings.kugouAccount.isLoggedIn,
                isUserConfigured = config.proxySettings.kugouUserConfigured,
                autoLatencyMs = config.proxySettings.kugouAutoLatencyMs,
                tagPrefix = "kugou",
                onSelectProtocol = { proto ->
                    kugouProtocol = proto
                    kugouUrl = if (proto == config.proxySettings.kugouProtocol) {
                        config.proxySettings.kugouBaseUrl
                    } else {
                        proto.defaultEndpoint
                    }
                },
                onUrlChange = { kugouUrl = it },
                onPing = { onPingKugouProxy(kugouProtocol, kugouUrl) },
                onSave = { onSaveKugouProxy(kugouProtocol, kugouUrl) },
                onOpenLogin = { onOpenProxyLogin(ProxyPlatform.KUGOU, kugouUrl) }
            )

            // Section 6: Discover Source Strip Visibility Toggles
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "音源栏与聚合搜索开关",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold
                )
                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        MusicSourceType.onlineSources.forEachIndexed { index, source ->
                            val isEnabled = source in config.enabledSources
                            val canDisable = !(isEnabled && config.enabledSources.size <= 1)
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 14.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = source.displayName,
                                        style = MaterialTheme.typography.bodyLarge,
                                        fontWeight = FontWeight.Medium
                                    )
                                    Text(
                                        text = if (source.isChineseSource) "中文优先源" else "国际开源源",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                Switch(
                                    checked = isEnabled,
                                    enabled = canDisable,
                                    onCheckedChange = { checked -> onToggleSourceEnabled(source, checked) },
                                    colors = SwitchDefaults.colors(
                                        checkedThumbColor = Color.White,
                                        checkedTrackColor = MaterialTheme.colorScheme.primary
                                    ),
                                    modifier = Modifier.testTag("toggle_source_${source.id}")
                                )
                            }
                            if (index < MusicSourceType.onlineSources.lastIndex) {
                                HorizontalDivider(
                                    modifier = Modifier.padding(horizontal = 14.dp),
                                    thickness = 0.5.dp,
                                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f)
                                )
                            }
                        }
                    }
                }
            }

            // Section 7: OpenSubsonic / Navidrome & Reset Defaults
            Surface(
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(onClick = onOpenSubsonicConfig)
                    .testTag("open_subsonic_from_settings")
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Dns,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(22.dp)
                    )
                    Spacer(modifier = Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "管理 Navidrome / OpenSubsonic 服务器",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = "连接个人私有无损曲库服务器",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "兼容 MIT 协议 Meting / NeteaseCloudMusicApi / QQMusicApi / KuGouMusicApi，支持自建反代与扫码授权。",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f)
                )
                Spacer(modifier = Modifier.width(8.dp))
                TextButton(
                    onClick = onResetDefaults,
                    modifier = Modifier.testTag("reset_source_defaults_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Restore,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("恢复默认")
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ProxyEndpointConfigCard(
    title: String,
    protocols: List<OpenProxyProtocol>,
    selectedProtocol: OpenProxyProtocol,
    baseUrl: String,
    pingStatus: String?,
    isLoggedIn: Boolean,
    isUserConfigured: Boolean,
    autoLatencyMs: Long?,
    tagPrefix: String,
    onSelectProtocol: (OpenProxyProtocol) -> Unit,
    onUrlChange: (String) -> Unit,
    onPing: () -> Unit,
    onSave: () -> Unit,
    onOpenLogin: () -> Unit
) {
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
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold
                    )
                    val modeTag = when {
                        isUserConfigured -> "已保存自定义配置 · 优先使用"
                        autoLatencyMs != null -> "自动择优生效 · ${autoLatencyMs}ms"
                        else -> "默认节点"
                    }
                    Text(
                        text = modeTag,
                        style = MaterialTheme.typography.labelSmall,
                        color = if (isUserConfigured) MaterialTheme.colorScheme.primary else OfflineEmerald
                    )
                }
                Spacer(modifier = Modifier.width(8.dp))
                Surface(
                    onClick = onOpenLogin,
                    color = if (isLoggedIn) OfflineEmerald.copy(alpha = 0.16f) else MaterialTheme.colorScheme.primaryContainer,
                    shape = RoundedCornerShape(999.dp),
                    modifier = Modifier.testTag("${tagPrefix}_login_pill")
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = if (isLoggedIn) Icons.Rounded.CheckCircle else Icons.Rounded.QrCode2,
                            contentDescription = null,
                            tint = if (isLoggedIn) OfflineEmerald else MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(14.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = if (isLoggedIn) "已登录" else "扫码/唤端登录",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = if (isLoggedIn) OfflineEmerald else MaterialTheme.colorScheme.primary
                        )
                    }
                }
            }

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                protocols.forEach { proto ->
                    val selected = proto == selectedProtocol
                    FilterChip(
                        selected = selected,
                        onClick = { onSelectProtocol(proto) },
                        label = { Text(proto.displayName) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = MaterialTheme.colorScheme.primary,
                            selectedLabelColor = Color.White
                        ),
                        modifier = Modifier.testTag("${tagPrefix}_proto_${proto.id}")
                    )
                }
            }

            Text(
                text = "${selectedProtocol.licenseBadge} · ${selectedProtocol.hint}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            OutlinedTextField(
                value = baseUrl,
                onValueChange = onUrlChange,
                label = { Text("反向代理接口地址 (Base URL)") },
                singleLine = true,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("${tagPrefix}_proxy_url_input")
            )

            if (!pingStatus.isNullOrBlank()) {
                val isSuccess = pingStatus.startsWith("连接正常")
                Text(
                    text = pingStatus,
                    style = MaterialTheme.typography.bodySmall,
                    color = when {
                        isSuccess -> OfflineEmerald
                        pingStatus.startsWith("正在") -> MaterialTheme.colorScheme.onSurfaceVariant
                        else -> MaterialTheme.colorScheme.error
                    }
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedButton(
                    onClick = onPing,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag("${tagPrefix}_ping_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.NetworkCheck,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("测试连通")
                }
                Button(
                    onClick = onSave,
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary),
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag("${tagPrefix}_save_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Save,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("保存配置")
                }
            }
        }
    }
}
