package com.example.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.model.MusicSourceType
import com.example.data.model.TrackEntity
import com.example.data.remote.SourceHealthStatus
import com.example.data.remote.SourceHealthSummary
import com.example.ui.components.ArtworkImage
import com.example.ui.components.TrackRowItem
import com.example.ui.theme.OfflineEmerald
import com.example.ui.theme.WarmAmber
import com.example.viewmodel.DiscoverUiState
import com.example.viewmodel.TrackFeedUiState

@Composable
fun DiscoverScreen(
    state: DiscoverUiState,
    enabledSources: List<MusicSourceType>,
    sourceHealth: SourceHealthSummary,
    currentTrackId: String?,
    isPlaying: Boolean,
    cachedIds: Set<String>,
    downloadProgress: Map<String, Float>,
    bottomPadding: Dp,
    onSelectSource: (MusicSourceType) -> Unit,
    onSelectGenre: (String) -> Unit,
    onRefresh: () -> Unit,
    onRunHealthCheck: () -> Unit,
    onOpenSourceSettings: () -> Unit,
    onOpenServerConfig: () -> Unit,
    onPlayTracks: (List<TrackEntity>, Int) -> Unit,
    onTrackMoreClick: (TrackEntity) -> Unit,
    onTrackCacheClick: (TrackEntity) -> Unit
) {
    val tracks = (state.feedState as? TrackFeedUiState.Success)?.tracks.orEmpty()
    val orderedVisibleSources = if (sourceHealth.results.isNotEmpty()) {
        val enabledSet = enabledSources.ifEmpty { MusicSourceType.onlineSources }.toSet()
        val fromHealth = sourceHealth.sortedSources.filter { it in enabledSet }
        val remainder = enabledSources.filter { it !in fromHealth }
        (fromHealth + remainder).ifEmpty { MusicSourceType.onlineSources }
    } else {
        enabledSources.ifEmpty { MusicSourceType.onlineSources }
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .testTag("discover_screen"),
        contentPadding = PaddingValues(bottom = bottomPadding + 24.dp)
    ) {
        // Editorial Header
        item {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 20.dp, end = 16.dp, top = 16.dp, bottom = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = stringResource(R.string.discover_title),
                    style = MaterialTheme.typography.displaySmall,
                    color = MaterialTheme.colorScheme.onBackground
                )

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Surface(
                        onClick = onRunHealthCheck,
                        enabled = !sourceHealth.isChecking,
                        color = MaterialTheme.colorScheme.surfaceContainer,
                        shape = CircleShape,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("discover_health_check_button")
                    ) {
                        Box(
                            modifier = Modifier.size(38.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            if (sourceHealth.isChecking) {
                                CircularProgressIndicator(
                                    color = MaterialTheme.colorScheme.primary,
                                    strokeWidth = 2.dp,
                                    modifier = Modifier.size(16.dp)
                                )
                            } else {
                                Icon(
                                    imageVector = Icons.Rounded.Speed,
                                    contentDescription = "音源测速与健康检查",
                                    tint = OfflineEmerald,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    }

                    Surface(
                        onClick = onOpenSourceSettings,
                        color = MaterialTheme.colorScheme.surfaceContainer,
                        shape = RoundedCornerShape(999.dp),
                        modifier = Modifier.testTag("source_settings_button")
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Tune,
                                contentDescription = stringResource(R.string.action_source_settings),
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = stringResource(R.string.action_source_settings),
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }
                }
            }
        }

        // Live Startup / Manual Health Check Progress Capsule
        item {
            AnimatedVisibility(
                visible = sourceHealth.isChecking,
                enter = fadeIn() + expandVertically(),
                exit = fadeOut() + shrinkVertically()
            ) {
                Surface(
                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp)
                        .padding(bottom = 10.dp)
                        .testTag("discover_health_progress_banner")
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        CircularProgressIndicator(
                            color = MaterialTheme.colorScheme.primary,
                            strokeWidth = 2.dp,
                            modifier = Modifier.size(14.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = sourceHealth.summaryText
                                ?: "正在轮询检测音源延迟 (${sourceHealth.checkedCount}/${sourceHealth.totalCount})…",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }

        // Open-Source Multi-Source Switcher Strip (Automatically Sorted by Lowest Latency)
        item {
            LazyRow(
                contentPadding = PaddingValues(horizontal = 20.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.padding(bottom = 14.dp)
            ) {
                items(orderedVisibleSources, key = { it.id }) { source ->
                    val selected = source == state.activeSource
                    val health = sourceHealth.results[source]
                    val dotColor = when (health?.status) {
                        SourceHealthStatus.HEALTHY -> if (selected) Color.White else OfflineEmerald
                        SourceHealthStatus.DEGRADED -> if (selected) Color.White.copy(alpha = 0.9f) else WarmAmber
                        SourceHealthStatus.UNREACHABLE -> if (selected) Color.White.copy(alpha = 0.6f) else MaterialTheme.colorScheme.error.copy(alpha = 0.65f)
                        else -> null
                    }
                    Surface(
                        onClick = { onSelectSource(source) },
                        color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainer,
                        shape = RoundedCornerShape(999.dp),
                        modifier = Modifier.testTag("source_pill_${source.id}")
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 9.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            if (dotColor != null) {
                                Box(
                                    modifier = Modifier
                                        .size(6.dp)
                                        .clip(CircleShape)
                                        .background(dotColor)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                            }
                            Text(
                                text = source.shortName,
                                style = MaterialTheme.typography.labelLarge,
                                color = if (selected) Color.White else MaterialTheme.colorScheme.onSurface,
                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
                            )
                            val ms = health?.latencyMs
                            if (ms != null) {
                                Spacer(modifier = Modifier.width(5.dp))
                                Text(
                                    text = "${ms}ms",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (selected) Color.White.copy(alpha = 0.85f) else MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }
        }

        // Bespoke Frosted Acoustic Wave Editorial Hero Banner
        item {
            val activeHealth = sourceHealth.results[state.activeSource]
            val isFastestDefault = sourceHealth.fastestSource == state.activeSource && activeHealth?.isAvailable == true
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp)
                    .height(164.dp)
                    .clip(RoundedCornerShape(18.dp))
                    .clickable(enabled = tracks.isNotEmpty()) {
                        if (tracks.isNotEmpty()) onPlayTracks(tracks, 0)
                    }
            ) {
                Image(
                    painter = painterResource(id = R.drawable.img_discover_hero_1795796997907),
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            Brush.horizontalGradient(
                                colors = listOf(
                                    Color.Black.copy(alpha = 0.78f),
                                    Color.Black.copy(alpha = 0.42f),
                                    Color.Black.copy(alpha = 0.2f)
                                )
                            )
                        )
                )
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(18.dp),
                    verticalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Surface(
                            color = Color.White.copy(alpha = 0.16f),
                            shape = RoundedCornerShape(999.dp)
                        ) {
                            Text(
                                text = "当前音源 · ${state.activeSource.displayName}",
                                style = MaterialTheme.typography.labelSmall,
                                color = Color.White,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                            )
                        }
                        if (activeHealth?.latencyMs != null) {
                            val badgeColor = if (activeHealth.status == SourceHealthStatus.HEALTHY) {
                                OfflineEmerald.copy(alpha = 0.28f)
                            } else {
                                WarmAmber.copy(alpha = 0.28f)
                            }
                            Surface(
                                color = badgeColor,
                                shape = RoundedCornerShape(999.dp)
                            ) {
                                Text(
                                    text = if (isFastestDefault) "最快默认 · ${activeHealth.latencyMs}ms" else "${activeHealth.latencyMs}ms",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = Color.White,
                                    fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp)
                                )
                            }
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.Bottom,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = state.activeSource.displayName,
                                style = MaterialTheme.typography.titleLarge,
                                color = Color.White,
                                fontWeight = FontWeight.Bold
                            )
                            Spacer(modifier = Modifier.height(3.dp))
                            Text(
                                text = state.activeSource.description,
                                style = MaterialTheme.typography.bodySmall,
                                color = Color.White.copy(alpha = 0.82f),
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        if (tracks.isNotEmpty()) {
                            Spacer(modifier = Modifier.width(12.dp))
                            Surface(
                                onClick = { onPlayTracks(tracks, 0) },
                                shape = CircleShape,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier
                                    .size(44.dp)
                                    .testTag("discover_hero_play")
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        imageVector = Icons.Rounded.PlayArrow,
                                        contentDescription = stringResource(R.string.cd_play),
                                        tint = Color.White,
                                        modifier = Modifier.size(26.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        // Source-specific Genre Filter Chips
        if (state.genres.isNotEmpty()) {
            item {
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 20.dp, vertical = 14.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(state.genres, key = { it }) { genre ->
                        val selected = genre == state.selectedGenre
                        FilterChip(
                            selected = selected,
                            onClick = { onSelectGenre(genre) },
                            label = { Text(genre) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                                selectedLabelColor = MaterialTheme.colorScheme.primary
                            )
                        )
                    }
                }
            }
        }

        // Content States
        when (val feed = state.feedState) {
            is TrackFeedUiState.Loading -> {
                item {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 64.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            CircularProgressIndicator(
                                color = MaterialTheme.colorScheme.primary,
                                strokeWidth = 2.5.dp
                            )
                            Spacer(modifier = Modifier.height(12.dp))
                            Text(
                                text = "正在从 ${state.activeSource.shortName} 加载开源曲库…",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }

            is TrackFeedUiState.Error -> {
                item {
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 20.dp, vertical = 16.dp)
                    ) {
                        Column(
                            modifier = Modifier.padding(20.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Text(
                                text = feed.message,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Spacer(modifier = Modifier.height(14.dp))
                            if (state.activeSource == MusicSourceType.OPENSUBSONIC) {
                                Button(
                                    onClick = onOpenServerConfig,
                                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary)
                                ) {
                                    Icon(Icons.Rounded.Dns, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("配置 Navidrome / OpenSubsonic 服务器")
                                }
                            } else {
                                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                    Button(
                                        onClick = onRefresh,
                                        colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary)
                                    ) {
                                        Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text(stringResource(R.string.discover_retry))
                                    }
                                    if (state.activeSource == MusicSourceType.NETEASE_PROXY ||
                                        state.activeSource == MusicSourceType.QQ_PROXY ||
                                        state.activeSource == MusicSourceType.KUWO_PROXY ||
                                        state.activeSource == MusicSourceType.MIGU_PROXY ||
                                        state.activeSource == MusicSourceType.KUGOU_PROXY
                                    ) {
                                        OutlinedButton(onClick = onOpenSourceSettings) {
                                            Icon(Icons.Rounded.Tune, contentDescription = null, modifier = Modifier.size(18.dp))
                                            Spacer(modifier = Modifier.width(6.dp))
                                            Text("切换代理接口")
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            is TrackFeedUiState.Success -> {
                if (feed.tracks.isEmpty()) {
                    item {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 48.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = "该分类下暂无可播放曲目，试试切换其他流派或音源",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                } else {
                    // Featured Horizontal Square Carousel (top 6 tracks)
                    item {
                        Text(
                            text = stringResource(R.string.discover_featured),
                            style = MaterialTheme.typography.titleLarge,
                            modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 4.dp, bottom = 12.dp)
                        )
                    }
                    item {
                        val featured = feed.tracks.take(6)
                        LazyRow(
                            contentPadding = PaddingValues(horizontal = 20.dp),
                            horizontalArrangement = Arrangement.spacedBy(14.dp)
                        ) {
                            itemsIndexed(featured, key = { _, t -> "feat_${t.id}" }) { idx, track ->
                                Column(
                                    modifier = Modifier
                                        .width(156.dp)
                                        .clip(RoundedCornerShape(12.dp))
                                        .clickable { onPlayTracks(feed.tracks, idx) }
                                ) {
                                    ArtworkImage(
                                        artworkUrl = track.artworkUrl,
                                        cornerRadius = 12.dp,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .aspectRatio(1f)
                                    )
                                    Spacer(modifier = Modifier.height(8.dp))
                                    Text(
                                        text = track.title,
                                        style = MaterialTheme.typography.titleSmall,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = track.artist,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                    }

                    // Full Track List
                    item {
                        Text(
                            text = stringResource(R.string.discover_trending),
                            style = MaterialTheme.typography.titleLarge,
                            modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 24.dp, bottom = 6.dp)
                        )
                    }
                    itemsIndexed(feed.tracks, key = { idx, t -> "${t.id}_$idx" }) { index, track ->
                        TrackRowItem(
                            track = track,
                            isCurrentTrack = track.id == currentTrackId,
                            isPlaying = isPlaying,
                            isCached = track.id in cachedIds || track.isCachedOffline,
                            downloadProgress = downloadProgress[track.id],
                            onClick = { onPlayTracks(feed.tracks, index) },
                            onMoreClick = { onTrackMoreClick(track) },
                            onCacheClick = { onTrackCacheClick(track) }
                        )
                    }
                }
            }
        }
    }
}
