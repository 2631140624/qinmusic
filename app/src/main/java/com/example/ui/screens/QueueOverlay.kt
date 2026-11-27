package com.example.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Checklist
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.DragHandle
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.material.icons.rounded.Storage
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import com.example.R
import com.example.data.local.CacheStorageStats
import com.example.data.local.formatStorageSize
import com.example.data.model.TrackEntity
import com.example.ui.components.ArtworkImage
import com.example.ui.components.PlayingEqualizerBars
import com.example.ui.theme.OfflineEmerald

@Composable
fun QueueOverlay(
    queue: List<TrackEntity>,
    currentIndex: Int,
    isPlaying: Boolean,
    cachedIds: Set<String>,
    cacheStorageStats: CacheStorageStats,
    onPlayAtIndex: (Int) -> Unit,
    onMoveItem: (fromIndex: Int, toIndex: Int) -> Unit,
    onRemoveItem: (Int) -> Unit,
    onClearQueue: () -> Unit,
    onClearSingleCache: (TrackEntity) -> Unit,
    onClearBatchCache: (Set<String>) -> Unit,
    onOpenCacheManager: () -> Unit,
    modifier: Modifier = Modifier
) {
    val density = LocalDensity.current
    val itemHeightPx = with(density) { 68.dp.toPx() }

    var draggingIndex by remember { mutableIntStateOf(-1) }
    var dragOffsetY by remember { mutableFloatStateOf(0f) }

    var isCacheBatchMode by remember { mutableStateOf(false) }
    var selectedCacheIds by remember { mutableStateOf<Set<String>>(emptySet()) }

    val latestQueue by rememberUpdatedState(queue)
    val latestOnMove by rememberUpdatedState(onMoveItem)

    val queueCachedTracks = remember(queue, cachedIds) {
        queue.filter { !it.isLocalFile && (it.id in cachedIds || it.isCachedOffline) }
            .distinctBy { it.id }
    }
    val queueCachedIds = remember(queueCachedTracks) {
        queueCachedTracks.mapTo(HashSet()) { it.id }
    }
    val queueCachedBytes = remember(queueCachedIds, cacheStorageStats.trackSizeMap) {
        queueCachedIds.sumOf { cacheStorageStats.trackSizeMap[it] ?: 0L }
    }
    val selectedCacheBytes = remember(selectedCacheIds, cacheStorageStats.trackSizeMap) {
        selectedCacheIds.sumOf { cacheStorageStats.trackSizeMap[it] ?: 0L }
    }

    LaunchedEffect(queueCachedIds) {
        selectedCacheIds = selectedCacheIds.intersect(queueCachedIds)
        if (queueCachedIds.isEmpty()) {
            isCacheBatchMode = false
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .testTag("queue_overlay")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "待播列表",
                    style = MaterialTheme.typography.titleLarge,
                    color = Color.White
                )
                Text(
                    text = if (isCacheBatchMode) {
                        "勾选队列中已缓存曲目进行批量清理"
                    } else {
                        "共 ${queue.size} 首 · 按住右侧手柄可拖拽排序"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = Color.White.copy(alpha = 0.65f)
                )
            }
            if (queue.isNotEmpty() && !isCacheBatchMode) {
                TextButton(onClick = onClearQueue) {
                    Text(
                        text = "清空",
                        color = Color.White.copy(alpha = 0.85f),
                        fontWeight = FontWeight.SemiBold
                    )
                }
            } else if (isCacheBatchMode) {
                TextButton(
                    onClick = {
                        isCacheBatchMode = false
                        selectedCacheIds = emptySet()
                    }
                ) {
                    Text(
                        text = "完成",
                        color = Color.White,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        }

        // Frosted Queue Cache Storage Mini-Dashboard & Batch Controls
        Surface(
            color = Color.White.copy(alpha = 0.11f),
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 4.dp)
                .testTag("queue_cache_dashboard_strip")
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 9.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .weight(1f)
                        .clickable(onClick = onOpenCacheManager)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Storage,
                        contentDescription = "离线缓存统计",
                        tint = if (queueCachedTracks.isNotEmpty()) OfflineEmerald else Color.White.copy(alpha = 0.72f),
                        modifier = Modifier.size(17.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Column {
                        Text(
                            text = if (queueCachedTracks.isNotEmpty()) {
                                "队列已缓存 ${queueCachedTracks.size} 首 · ${formatStorageSize(queueCachedBytes)}"
                            } else {
                                "本队列暂无离线缓存"
                            },
                            style = MaterialTheme.typography.labelMedium.copy(
                                fontWeight = FontWeight.SemiBold,
                                fontFeatureSettings = "tnum"
                            ),
                            color = Color.White.copy(alpha = 0.92f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "全部缓存 ${cacheStorageStats.cachedTrackCount} 首 (${formatStorageSize(cacheStorageStats.totalCacheBytes)}) · 点击查看仪表板",
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontSize = 10.sp,
                                fontFeatureSettings = "tnum"
                            ),
                            color = Color.White.copy(alpha = 0.62f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                Spacer(modifier = Modifier.width(8.dp))

                if (queueCachedTracks.isNotEmpty()) {
                    Surface(
                        onClick = {
                            if (isCacheBatchMode) {
                                val allSelected = selectedCacheIds.size == queueCachedIds.size
                                selectedCacheIds = if (allSelected) emptySet() else queueCachedIds
                            } else {
                                isCacheBatchMode = true
                                selectedCacheIds = queueCachedIds
                            }
                        },
                        color = if (isCacheBatchMode) Color.White else Color.White.copy(alpha = 0.18f),
                        shape = RoundedCornerShape(999.dp),
                        modifier = Modifier.testTag("queue_cache_batch_toggle")
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Checklist,
                                contentDescription = "批量清理队列缓存",
                                tint = if (isCacheBatchMode) Color(0xFF111114) else Color.White,
                                modifier = Modifier.size(14.dp)
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(
                                text = if (isCacheBatchMode) {
                                    if (selectedCacheIds.size == queueCachedIds.size) "全不选" else "全选"
                                } else {
                                    "批量清缓存"
                                },
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = if (isCacheBatchMode) Color(0xFF111114) else Color.White
                            )
                        }
                    }
                } else {
                    Surface(
                        onClick = onOpenCacheManager,
                        color = Color.White.copy(alpha = 0.16f),
                        shape = RoundedCornerShape(999.dp),
                        modifier = Modifier.testTag("queue_open_cache_manager")
                    ) {
                        Text(
                            text = "空间管理",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Medium,
                            color = Color.White,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                        )
                    }
                }
            }
        }

        if (queue.isEmpty()) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "待播列表为空",
                    style = MaterialTheme.typography.bodyLarge,
                    color = Color.White.copy(alpha = 0.65f)
                )
            }
        } else {
            LazyColumn(
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
            ) {
                itemsIndexed(
                    items = queue,
                    key = { index, item -> "${item.id}_$index" }
                ) { index, track ->
                    val isDragging = draggingIndex == index
                    val isCurrent = index == currentIndex
                    val isTrackCached = !track.isLocalFile && (track.id in cachedIds || track.isCachedOffline)
                    val trackCacheSize = cacheStorageStats.trackSizeMap[track.id] ?: 0L
                    val isCacheSelected = track.id in selectedCacheIds

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(64.dp)
                            .zIndex(if (isDragging) 10f else 0f)
                            .graphicsLayer {
                                translationY = if (isDragging) dragOffsetY else 0f
                                scaleX = if (isDragging) 1.02f else 1f
                                scaleY = if (isDragging) 1.02f else 1f
                            }
                            .clip(RoundedCornerShape(12.dp))
                            .background(
                                when {
                                    isCacheBatchMode && isCacheSelected -> Color.White.copy(alpha = 0.22f)
                                    isDragging -> Color.White.copy(alpha = 0.22f)
                                    isCurrent -> Color.White.copy(alpha = 0.14f)
                                    else -> Color.Transparent
                                }
                            )
                            .clickable {
                                if (isCacheBatchMode) {
                                    if (isTrackCached) {
                                        selectedCacheIds = if (isCacheSelected) {
                                            selectedCacheIds - track.id
                                        } else {
                                            selectedCacheIds + track.id
                                        }
                                    }
                                } else {
                                    onPlayAtIndex(index)
                                }
                            }
                            .padding(horizontal = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (isCacheBatchMode) {
                            Icon(
                                imageVector = if (isCacheSelected) {
                                    Icons.Rounded.CheckCircle
                                } else {
                                    Icons.Rounded.RadioButtonUnchecked
                                },
                                contentDescription = if (isCacheSelected) "已选中缓存" else "未选中",
                                tint = when {
                                    !isTrackCached -> Color.White.copy(alpha = 0.18f)
                                    isCacheSelected -> OfflineEmerald
                                    else -> Color.White.copy(alpha = 0.7f)
                                },
                                modifier = Modifier.size(22.dp)
                            )
                            Spacer(modifier = Modifier.width(10.dp))
                        }

                        Box(modifier = Modifier.size(46.dp)) {
                            ArtworkImage(
                                artworkUrl = track.artworkUrl,
                                cornerRadius = 8.dp,
                                modifier = Modifier.size(46.dp)
                            )
                            if (isCurrent) {
                                Box(
                                    modifier = Modifier
                                        .matchParentSize()
                                        .clip(RoundedCornerShape(8.dp))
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
                                color = if (isCacheBatchMode && !isTrackCached) {
                                    Color.White.copy(alpha = 0.45f)
                                } else if (isCurrent) {
                                    Color.White
                                } else {
                                    Color.White.copy(alpha = 0.92f)
                                },
                                fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.Medium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Spacer(modifier = Modifier.height(2.dp))
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Text(
                                    text = track.artist,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = Color.White.copy(alpha = if (isCacheBatchMode && !isTrackCached) 0.35f else 0.65f),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f, fill = false)
                                )
                                if (isTrackCached) {
                                    Surface(
                                        color = OfflineEmerald.copy(alpha = 0.22f),
                                        shape = RoundedCornerShape(5.dp)
                                    ) {
                                        Text(
                                            text = if (trackCacheSize > 0L) {
                                                "已缓存 ${formatStorageSize(trackCacheSize)}"
                                            } else {
                                                "已缓存"
                                            },
                                            style = MaterialTheme.typography.labelSmall.copy(
                                                fontSize = 10.sp,
                                                fontFeatureSettings = "tnum"
                                            ),
                                            color = Color(0xFFA7F3D0),
                                            modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
                                        )
                                    }
                                }
                            }
                        }

                        if (!isCacheBatchMode) {
                            // Single-track manual cache clear action right inside the playback queue
                            if (isTrackCached) {
                                IconButton(
                                    onClick = { onClearSingleCache(track) },
                                    modifier = Modifier
                                        .size(38.dp)
                                        .testTag("queue_clear_cache_${track.id}")
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.CloudOff,
                                        contentDescription = "清除此曲缓存",
                                        tint = Color(0xFFFCA5A5),
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }

                            IconButton(
                                onClick = { onRemoveItem(index) },
                                modifier = Modifier.size(38.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Close,
                                    contentDescription = "移除",
                                    tint = Color.White.copy(alpha = 0.55f),
                                    modifier = Modifier.size(18.dp)
                                )
                            }

                            // Dedicated drag handle for buttery-smooth vertical reordering
                            Box(
                                modifier = Modifier
                                    .size(44.dp)
                                    .pointerInput(track.id) {
                                        detectDragGestures(
                                            onDragStart = {
                                                val curIdx = latestQueue.indexOfFirst { it.id == track.id }
                                                if (curIdx >= 0) {
                                                    draggingIndex = curIdx
                                                    dragOffsetY = 0f
                                                }
                                            },
                                            onDragEnd = {
                                                draggingIndex = -1
                                                dragOffsetY = 0f
                                            },
                                            onDragCancel = {
                                                draggingIndex = -1
                                                dragOffsetY = 0f
                                            },
                                            onDrag = { change, dragAmount ->
                                                change.consume()
                                                if (draggingIndex < 0) return@detectDragGestures
                                                dragOffsetY += dragAmount.y
                                                val threshold = itemHeightPx * 0.65f
                                                if (dragOffsetY > threshold && draggingIndex < latestQueue.lastIndex) {
                                                    val from = draggingIndex
                                                    val to = from + 1
                                                    latestOnMove(from, to)
                                                    draggingIndex = to
                                                    dragOffsetY -= itemHeightPx
                                                } else if (dragOffsetY < -threshold && draggingIndex > 0) {
                                                    val from = draggingIndex
                                                    val to = from - 1
                                                    latestOnMove(from, to)
                                                    draggingIndex = to
                                                    dragOffsetY += itemHeightPx
                                                }
                                            }
                                        )
                                    }
                                    .testTag("queue_drag_handle_$index"),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.DragHandle,
                                    contentDescription = stringResource(R.string.cd_drag_handle),
                                    tint = Color.White.copy(alpha = 0.72f),
                                    modifier = Modifier.size(22.dp)
                                )
                            }
                        }
                    }
                }
            }
        }

        // Batch Cache Clear Action Strip inside QueueOverlay
        AnimatedVisibility(
            visible = isCacheBatchMode,
            enter = fadeIn(),
            exit = fadeOut()
        ) {
            Surface(
                color = Color.White.copy(alpha = 0.16f),
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 6.dp)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "已选 ${selectedCacheIds.size} 首缓存文件",
                            style = MaterialTheme.typography.labelLarge,
                            color = Color.White,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = "预计释放 ${formatStorageSize(selectedCacheBytes)}（不移出队列）",
                            style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                            color = Color.White.copy(alpha = 0.72f)
                        )
                    }
                    Surface(
                        onClick = {
                            if (selectedCacheIds.isNotEmpty()) {
                                val targets = selectedCacheIds
                                isCacheBatchMode = false
                                selectedCacheIds = emptySet()
                                onClearBatchCache(targets)
                            }
                        },
                        color = if (selectedCacheIds.isNotEmpty()) Color(0xFFEF4444) else Color.White.copy(alpha = 0.2f),
                        shape = RoundedCornerShape(999.dp),
                        modifier = Modifier.testTag("queue_confirm_batch_cache_clear")
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.DeleteSweep,
                                contentDescription = "清除所选缓存",
                                tint = Color.White,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(5.dp))
                            Text(
                                text = "清除缓存 (${selectedCacheIds.size})",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = Color.White
                            )
                        }
                    }
                }
            }
        }
    }
}
