package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Checklist
import androidx.compose.material.icons.rounded.CleaningServices
import androidx.compose.material.icons.rounded.CloudDone
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.Explore
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.Storage
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.local.CacheStorageStats
import com.example.data.local.formatStorageSize
import com.example.data.model.TrackEntity
import com.example.ui.components.ArtworkImage
import com.example.ui.components.PlayingEqualizerBars
import com.example.ui.theme.OfflineEmerald

private enum class CacheSortMode(val label: String) {
    SIZE_DESC("按占用大小"),
    RECENT("按缓存时间")
}

private val SegmentPalette = listOf(
    Color(0xFFFA2D48), // Apple Music Crimson
    Color(0xFF3B82F6), // Sapphire Blue
    Color(0xFF10B981), // Emerald
    Color(0xFFF59E0B), // Warm Amber
    Color(0xFF8B5CF6), // Indigo Violet
    Color(0xFF64748B)  // Cool Slate
)

@Composable
fun OfflineCacheManagerScreen(
    cachedTracks: List<TrackEntity>,
    storageStats: CacheStorageStats,
    currentTrackId: String?,
    isPlaying: Boolean,
    bottomPadding: Dp,
    onBack: () -> Unit,
    onRefreshStats: () -> Unit,
    onPlayTracks: (List<TrackEntity>, Int) -> Unit,
    onClearSingleCache: (TrackEntity) -> Unit,
    onClearBatchCaches: (Set<String>) -> Unit,
    onClearAllCaches: () -> Unit,
    onCleanOrphanFiles: () -> Unit,
    onNavigateDiscover: () -> Unit
) {
    var isSelectionMode by remember { mutableStateOf(false) }
    var selectedIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    var sortMode by remember { mutableStateOf(CacheSortMode.SIZE_DESC) }
    var showClearAllConfirm by remember { mutableStateOf(false) }
    var showClearSelectedConfirm by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        onRefreshStats()
    }

    // Keep selection set pruned if items are removed externally
    LaunchedEffect(cachedTracks) {
        val validIds = cachedTracks.mapTo(HashSet()) { it.id }
        selectedIds = selectedIds.intersect(validIds)
        if (cachedTracks.isEmpty()) {
            isSelectionMode = false
        }
    }

    BackHandler {
        if (isSelectionMode) {
            isSelectionMode = false
            selectedIds = emptySet()
        } else {
            onBack()
        }
    }

    val sortedTracks = remember(cachedTracks, storageStats.trackSizeMap, sortMode) {
        when (sortMode) {
            CacheSortMode.SIZE_DESC -> cachedTracks.sortedByDescending {
                storageStats.trackSizeMap[it.id] ?: 0L
            }
            CacheSortMode.RECENT -> cachedTracks.sortedByDescending { it.addedAt }
        }
    }

    val selectedBytes = remember(selectedIds, storageStats.trackSizeMap) {
        selectedIds.sumOf { storageStats.trackSizeMap[it] ?: 0L }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .testTag("offline_cache_manager_screen")
    ) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                bottom = bottomPadding + if (isSelectionMode) 104.dp else 28.dp
            )
        ) {
            // Minimalist Top Navigation Bar
            item {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 8.dp, end = 16.dp, top = 6.dp, bottom = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(
                            onClick = {
                                if (isSelectionMode) {
                                    isSelectionMode = false
                                    selectedIds = emptySet()
                                } else {
                                    onBack()
                                }
                            },
                            modifier = Modifier.testTag("cache_manager_back_button")
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                                contentDescription = stringResource(R.string.cd_back),
                                tint = MaterialTheme.colorScheme.primary
                            )
                        }
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = stringResource(R.string.cache_manager_title),
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onBackground
                        )
                    }

                    if (cachedTracks.isNotEmpty()) {
                        if (isSelectionMode) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                val allSelected = selectedIds.size == cachedTracks.size
                                TextButton(
                                    onClick = {
                                        selectedIds = if (allSelected) {
                                            emptySet()
                                        } else {
                                            cachedTracks.mapTo(HashSet()) { it.id }
                                        }
                                    },
                                    modifier = Modifier.testTag("cache_manager_select_all")
                                ) {
                                    Text(if (allSelected) "取消全选" else "全选")
                                }
                                TextButton(
                                    onClick = {
                                        isSelectionMode = false
                                        selectedIds = emptySet()
                                    }
                                ) {
                                    Text("完成", fontWeight = FontWeight.SemiBold)
                                }
                            }
                        } else {
                            Surface(
                                onClick = {
                                    isSelectionMode = true
                                    selectedIds = emptySet()
                                },
                                color = MaterialTheme.colorScheme.primaryContainer,
                                shape = RoundedCornerShape(999.dp),
                                modifier = Modifier.testTag("cache_manager_batch_toggle")
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Checklist,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Spacer(modifier = Modifier.width(5.dp))
                                    Text(
                                        text = stringResource(R.string.cache_action_batch_manage),
                                        style = MaterialTheme.typography.labelLarge,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Storage Space Statistics Dashboard
            item {
                StorageDashboardCard(
                    stats = storageStats,
                    hasTracks = cachedTracks.isNotEmpty(),
                    onPlayAll = { if (sortedTracks.isNotEmpty()) onPlayTracks(sortedTracks, 0) },
                    onShufflePlay = {
                        if (sortedTracks.isNotEmpty()) {
                            onPlayTracks(sortedTracks.shuffled(), 0)
                        }
                    },
                    onClearAllClick = { showClearAllConfirm = true },
                    onCleanOrphansClick = onCleanOrphanFiles,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
                )
            }

            // Section Header & Sort Controls
            if (sortedTracks.isNotEmpty()) {
                item {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 20.dp, end = 16.dp, top = 16.dp, bottom = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = "已缓存曲目 (${sortedTracks.size})",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onBackground
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            CacheSortMode.entries.forEach { mode ->
                                val selected = sortMode == mode
                                Surface(
                                    onClick = { sortMode = mode },
                                    color = if (selected) {
                                        MaterialTheme.colorScheme.primaryContainer
                                    } else {
                                        MaterialTheme.colorScheme.surfaceContainer
                                    },
                                    shape = RoundedCornerShape(999.dp)
                                ) {
                                    Text(
                                        text = mode.label,
                                        style = MaterialTheme.typography.labelMedium,
                                        color = if (selected) {
                                            MaterialTheme.colorScheme.primary
                                        } else {
                                            MaterialTheme.colorScheme.onSurfaceVariant
                                        },
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                                    )
                                }
                            }
                        }
                    }
                }

                itemsIndexed(sortedTracks, key = { _, track -> track.id }) { index, track ->
                    val fileSize = storageStats.trackSizeMap[track.id] ?: 0L
                    val isSelected = track.id in selectedIds
                    CachedTrackManagerRow(
                        track = track,
                        fileSizeBytes = fileSize,
                        isCurrentTrack = track.id == currentTrackId,
                        isPlaying = isPlaying,
                        isSelectionMode = isSelectionMode,
                        isSelected = isSelected,
                        onRowClick = {
                            if (isSelectionMode) {
                                selectedIds = if (isSelected) selectedIds - track.id else selectedIds + track.id
                            } else {
                                onPlayTracks(sortedTracks, index)
                            }
                        },
                        onClearSingleClick = { onClearSingleCache(track) }
                    )
                }
            } else {
                // Clean Empty State
                item {
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        shape = RoundedCornerShape(20.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 14.dp)
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 24.dp, vertical = 32.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(56.dp)
                                    .clip(CircleShape)
                                    .background(MaterialTheme.colorScheme.primaryContainer),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.CloudDone,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(28.dp)
                                )
                            }
                            Spacer(modifier = Modifier.height(14.dp))
                            Text(
                                text = stringResource(R.string.cache_empty_title),
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold
                            )
                            Spacer(modifier = Modifier.height(6.dp))
                            Text(
                                text = stringResource(R.string.cache_empty_subtitle),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                textAlign = TextAlign.Center
                            )
                            Spacer(modifier = Modifier.height(18.dp))
                            Button(
                                onClick = onNavigateDiscover,
                                shape = RoundedCornerShape(12.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = MaterialTheme.colorScheme.primary
                                )
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Explore,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("前往发现音源")
                            }
                        }
                    }
                }
            }
        }

        // Floating Bottom Batch Clear Action Bar
        AnimatedVisibility(
            visible = isSelectionMode,
            enter = fadeIn() + slideInVertically(initialOffsetY = { it }),
            exit = fadeOut() + slideOutVertically(targetOffsetY = { it }),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(horizontal = 16.dp, vertical = bottomPadding + 10.dp)
        ) {
            Surface(
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                tonalElevation = 6.dp,
                shadowElevation = 10.dp,
                shape = RoundedCornerShape(20.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("cache_manager_batch_bar")
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "已选 ${selectedIds.size} 首曲目",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = if (selectedIds.isNotEmpty()) {
                                "可释放 ${formatStorageSize(selectedBytes)} 空间"
                            } else {
                                "轻触曲目勾选要清除的缓存"
                            },
                            style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Button(
                        onClick = { showClearSelectedConfirm = true },
                        enabled = selectedIds.isNotEmpty(),
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.error,
                            contentColor = MaterialTheme.colorScheme.onError
                        ),
                        modifier = Modifier.testTag("cache_manager_clear_selected")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.DeleteSweep,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("清除 (${selectedIds.size})", fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }
    }

    if (showClearSelectedConfirm) {
        AlertDialog(
            onDismissRequest = { showClearSelectedConfirm = false },
            title = { Text("批量清除离线缓存") },
            text = {
                Text(
                    "确定要删除已选中的 ${selectedIds.size} 首离线音频缓存文件吗？预计释放 ${formatStorageSize(selectedBytes)} 存储空间。歌单与曲目信息仍会保留。"
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val toClear = selectedIds
                        showClearSelectedConfirm = false
                        isSelectionMode = false
                        selectedIds = emptySet()
                        onClearBatchCaches(toClear)
                    }
                ) {
                    Text("确认清除", color = MaterialTheme.colorScheme.error, fontWeight = FontWeight.SemiBold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showClearSelectedConfirm = false }) {
                    Text("取消")
                }
            }
        )
    }

    if (showClearAllConfirm) {
        AlertDialog(
            onDismissRequest = { showClearAllConfirm = false },
            title = { Text("清空全部离线缓存") },
            text = {
                Text(
                    "将删除全部 ${storageStats.cachedTrackCount} 首离线缓存音频及临时碎片，释放 ${formatStorageSize(storageStats.totalCacheBytes)} 存储空间。不会删除你的歌单记录与本地导入文件。"
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showClearAllConfirm = false
                        isSelectionMode = false
                        selectedIds = emptySet()
                        onClearAllCaches()
                    }
                ) {
                    Text("清空全部", color = MaterialTheme.colorScheme.error, fontWeight = FontWeight.SemiBold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showClearAllConfirm = false }) {
                    Text("取消")
                }
            }
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun StorageDashboardCard(
    stats: CacheStorageStats,
    hasTracks: Boolean,
    onPlayAll: () -> Unit,
    onShufflePlay: () -> Unit,
    onClearAllClick: () -> Unit,
    onCleanOrphansClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        shape = RoundedCornerShape(22.dp),
        tonalElevation = 1.dp,
        modifier = modifier
            .fillMaxWidth()
            .testTag("cache_storage_dashboard")
    ) {
        Column(modifier = Modifier.padding(18.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        modifier = Modifier
                            .size(44.dp)
                            .clip(RoundedCornerShape(13.dp))
                            .background(MaterialTheme.colorScheme.primaryContainer),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Storage,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(23.dp)
                        )
                    }
                    Spacer(modifier = Modifier.width(12.dp))
                    Column {
                        Text(
                            text = stringResource(R.string.cache_dashboard_used_label),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            text = formatStorageSize(stats.totalCacheBytes),
                            style = MaterialTheme.typography.headlineMedium.copy(
                                fontWeight = FontWeight.Bold,
                                fontFeatureSettings = "tnum"
                            ),
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.testTag("cache_dashboard_total_size")
                        )
                    }
                }

                Column(horizontalAlignment = Alignment.End) {
                    Surface(
                        color = OfflineEmerald.copy(alpha = 0.14f),
                        shape = RoundedCornerShape(999.dp)
                    ) {
                        Text(
                            text = "${stats.cachedTrackCount} 首已就绪",
                            style = MaterialTheme.typography.labelMedium.copy(
                                fontWeight = FontWeight.SemiBold,
                                fontFeatureSettings = "tnum"
                            ),
                            color = OfflineEmerald,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                        )
                    }
                    if (stats.deviceFreeBytes > 0L) {
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = "本机可用 ${formatStorageSize(stats.deviceFreeBytes)}",
                            style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(16.dp))

            // Multi-segment storage allocation bar (Source breakdown + Orphan fragments)
            val segments = remember(stats.sourceBreakdown, stats.orphanBytes, stats.totalCacheBytes) {
                val total = stats.totalCacheBytes.coerceAtLeast(1L).toFloat()
                buildList {
                    stats.sourceBreakdown.forEachIndexed { idx, item ->
                        if (item.totalBytes > 0L) {
                            add(
                                Triple(
                                    item.source.shortName,
                                    item.totalBytes / total,
                                    SegmentPalette[idx % SegmentPalette.size]
                                )
                            )
                        }
                    }
                    if (stats.orphanBytes > 0L) {
                        add(
                            Triple(
                                "冗余碎片",
                                stats.orphanBytes / total,
                                Color(0xFF94A3B8)
                            )
                        )
                    }
                }
            }

            val emptyTrackColor = MaterialTheme.colorScheme.surfaceContainerHighest
            Canvas(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(10.dp)
                    .clip(RoundedCornerShape(999.dp))
                    .testTag("cache_dashboard_storage_bar")
            ) {
                val radius = CornerRadius(size.height / 2f, size.height / 2f)
                drawRoundRect(
                    color = emptyTrackColor,
                    topLeft = Offset.Zero,
                    size = size,
                    cornerRadius = radius
                )
                if (segments.isNotEmpty()) {
                    val gapPx = 2.5.dp.toPx()
                    val totalGaps = gapPx * (segments.size - 1).coerceAtLeast(0)
                    val usableWidth = (size.width - totalGaps).coerceAtLeast(1f)
                    var cursorX = 0f
                    segments.forEach { (_, fraction, color) ->
                        val segW = (usableWidth * fraction).coerceAtLeast(size.height)
                            .coerceAtMost((size.width - cursorX).coerceAtLeast(0f))
                        if (segW > 0f) {
                            drawRoundRect(
                                color = color,
                                topLeft = Offset(cursorX, 0f),
                                size = Size(segW, size.height),
                                cornerRadius = radius
                            )
                            cursorX += segW + gapPx
                        }
                    }
                }
            }

            if (stats.sourceBreakdown.isNotEmpty()) {
                Spacer(modifier = Modifier.height(12.dp))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    stats.sourceBreakdown.forEachIndexed { idx, item ->
                        val dotColor = SegmentPalette[idx % SegmentPalette.size]
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(
                                modifier = Modifier
                                    .size(8.dp)
                                    .clip(CircleShape)
                                    .background(dotColor)
                            )
                            Spacer(modifier = Modifier.width(5.dp))
                            Text(
                                text = "${item.source.shortName} · ${item.trackCount}首 (${formatStorageSize(item.totalBytes)})",
                                style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }

            if (stats.formatBreakdown.isNotEmpty()) {
                Spacer(modifier = Modifier.height(10.dp))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    stats.formatBreakdown.entries
                        .sortedByDescending { it.value }
                        .forEach { (fmt, bytes) ->
                            Surface(
                                color = MaterialTheme.colorScheme.surfaceContainer,
                                shape = RoundedCornerShape(8.dp)
                            ) {
                                Text(
                                    text = "$fmt · ${formatStorageSize(bytes)}",
                                    style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                                )
                            }
                        }
                }
            }

            if (stats.orphanFileCount > 0) {
                Spacer(modifier = Modifier.height(12.dp))
                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.CleaningServices,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = "发现 ${stats.orphanFileCount} 个未关联碎片 (${formatStorageSize(stats.orphanBytes)})",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        TextButton(
                            onClick = onCleanOrphansClick,
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp)
                        ) {
                            Text("清理碎片", style = MaterialTheme.typography.labelMedium)
                        }
                    }
                }
            }

            if (hasTracks || stats.orphanFileCount > 0) {
                Spacer(modifier = Modifier.height(16.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (hasTracks) {
                        Button(
                            onClick = onPlayAll,
                            shape = RoundedCornerShape(12.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.primary
                            ),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                            modifier = Modifier
                                .weight(1f)
                                .height(44.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.PlayArrow,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("播放", fontWeight = FontWeight.SemiBold)
                        }

                        FilledTonalButton(
                            onClick = onShufflePlay,
                            shape = RoundedCornerShape(12.dp),
                            colors = ButtonDefaults.filledTonalButtonColors(
                                containerColor = MaterialTheme.colorScheme.primaryContainer,
                                contentColor = MaterialTheme.colorScheme.primary
                            ),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                            modifier = Modifier
                                .weight(1f)
                                .height(44.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Shuffle,
                                contentDescription = null,
                                modifier = Modifier.size(17.dp)
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("随机", fontWeight = FontWeight.SemiBold)
                        }
                    }

                    OutlinedButton(
                        onClick = onClearAllClick,
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.outlinedButtonColors(
                            contentColor = MaterialTheme.colorScheme.error
                        ),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                        modifier = Modifier
                            .weight(1.1f)
                            .height(44.dp)
                            .testTag("cache_manager_clear_all")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.DeleteSweep,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("清空全部", fontWeight = FontWeight.SemiBold, maxLines = 1)
                    }
                }
            }
        }
    }
}

@Composable
private fun CachedTrackManagerRow(
    track: TrackEntity,
    fileSizeBytes: Long,
    isCurrentTrack: Boolean,
    isPlaying: Boolean,
    isSelectionMode: Boolean,
    isSelected: Boolean,
    onRowClick: () -> Unit,
    onClearSingleClick: () -> Unit
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(
                    if (isSelectionMode && isSelected) {
                        MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f)
                    } else {
                        Color.Transparent
                    }
                )
                .clickable(onClick = onRowClick)
                .padding(horizontal = 16.dp, vertical = 10.dp)
                .testTag("cached_track_row_${track.id}"),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (isSelectionMode) {
                Icon(
                    imageVector = if (isSelected) Icons.Rounded.CheckCircle else Icons.Rounded.RadioButtonUnchecked,
                    contentDescription = if (isSelected) "已选中" else "未选中",
                    tint = if (isSelected) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f)
                    },
                    modifier = Modifier.size(24.dp)
                )
                Spacer(modifier = Modifier.width(12.dp))
            }

            Box(modifier = Modifier.size(48.dp)) {
                ArtworkImage(
                    artworkUrl = track.artworkUrl,
                    cornerRadius = 9.dp,
                    modifier = Modifier.size(48.dp)
                )
                if (isCurrentTrack) {
                    Box(
                        modifier = Modifier
                            .matchParentSize()
                            .clip(RoundedCornerShape(9.dp))
                            .background(Color.Black.copy(alpha = 0.45f)),
                        contentAlignment = Alignment.Center
                    ) {
                        PlayingEqualizerBars(isPlaying = isPlaying)
                    }
                }
            }

            Spacer(modifier = Modifier.width(12.dp))

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = track.title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = if (isCurrentTrack) FontWeight.Bold else FontWeight.Medium,
                    color = if (isCurrentTrack) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.onSurface
                    },
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(modifier = Modifier.height(3.dp))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = track.artist,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceContainer,
                        shape = RoundedCornerShape(6.dp)
                    ) {
                        Text(
                            text = "${track.source.shortName} · ${track.audioFormat.uppercase()}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.width(8.dp))

            Surface(
                color = MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.7f),
                shape = RoundedCornerShape(8.dp)
            ) {
                Text(
                    text = formatStorageSize(fileSizeBytes),
                    style = MaterialTheme.typography.labelMedium.copy(
                        fontWeight = FontWeight.SemiBold,
                        fontFeatureSettings = "tnum"
                    ),
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                )
            }

            if (!isSelectionMode) {
                Spacer(modifier = Modifier.width(4.dp))
                IconButton(
                    onClick = onClearSingleClick,
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("cache_clear_single_${track.id}")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.DeleteOutline,
                        contentDescription = stringResource(R.string.cache_action_clear_single),
                        tint = MaterialTheme.colorScheme.error.copy(alpha = 0.85f),
                        modifier = Modifier.size(21.dp)
                    )
                }
            }
        }

        HorizontalDivider(
            modifier = Modifier.padding(start = if (isSelectionMode) 108.dp else 76.dp, end = 16.dp),
            thickness = 0.5.dp,
            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)
        )
    }
}
