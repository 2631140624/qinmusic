package com.example.ui.screens

import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.DownloadForOffline
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Lyrics
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.RepeatOne
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.example.R
import com.example.data.local.CacheStorageStats
import com.example.data.model.TrackEntity
import com.example.player.EqPreset
import com.example.player.EqualizerState
import com.example.player.PlayerState
import com.example.player.RepeatModeOption
import com.example.ui.components.ArtworkImage
import com.example.ui.components.BufferProgressIndicator
import com.example.ui.components.EqualizerBottomSheet
import com.example.ui.components.SleepTimerBottomSheet
import com.example.ui.components.formatDuration
import com.example.ui.components.rememberAnimatedAmbientPalette
import com.example.ui.theme.OfflineEmerald
import com.example.viewmodel.LyricsUiState

private enum class NowPlayingViewMode {
    COVER, LYRICS, QUEUE
}

@Composable
fun NowPlayingSheet(
    playerState: PlayerState,
    lyricsState: LyricsUiState,
    showLyricsTranslation: Boolean,
    equalizerState: EqualizerState,
    equalizerPresets: List<EqPreset>,
    isFavorite: Boolean,
    isCached: Boolean,
    cachedIds: Set<String>,
    cacheStorageStats: CacheStorageStats,
    downloadProgress: Float?,
    onCollapse: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onSkipNext: () -> Unit,
    onSkipPrevious: () -> Unit,
    onSeekTo: (Long) -> Unit,
    onToggleShuffle: () -> Unit,
    onCycleRepeat: () -> Unit,
    onToggleFavorite: (TrackEntity) -> Unit,
    onCacheOrRemoveOffline: (TrackEntity) -> Unit,
    onClearSingleCache: (TrackEntity) -> Unit,
    onClearBatchCache: (Set<String>) -> Unit,
    onOpenCacheManager: () -> Unit,
    onAddToPlaylist: (TrackEntity) -> Unit,
    onPlayQueueIndex: (Int) -> Unit,
    onMoveQueueItem: (Int, Int) -> Unit,
    onRemoveQueueItem: (Int) -> Unit,
    onClearQueue: () -> Unit,
    onToggleLyricsTranslation: () -> Unit,
    onRefreshLyrics: (TrackEntity) -> Unit,
    onImportLocalLrc: (TrackEntity, android.net.Uri) -> Unit,
    onToggleEq: (Boolean) -> Unit,
    onSelectEqPreset: (Int) -> Unit,
    onChangeEqBand: (Int, Int) -> Unit,
    onSetSleepTimerMinutes: (Int) -> Unit,
    onSetSleepAfterTrack: () -> Unit,
    onCancelSleepTimer: () -> Unit
) {
    val track = playerState.currentTrack ?: return
    var viewMode by remember { mutableStateOf(NowPlayingViewMode.COVER) }
    var showEqSheet by remember { mutableStateOf(false) }
    var showSleepSheet by remember { mutableStateOf(false) }

    BackHandler {
        if (viewMode != NowPlayingViewMode.COVER) {
            viewMode = NowPlayingViewMode.COVER
        } else {
            onCollapse()
        }
    }

    val lrcPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) onImportLocalLrc(track, uri)
    }

    val ambient = rememberAnimatedAmbientPalette(track.artworkUrl)
    val context = LocalContext.current

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFF0D0D10))
            .testTag("now_playing_sheet")
    ) {
        // 1. Dynamic Apple Music Ambient Artwork Blur Layer
        if (!track.artworkUrl.isNullOrBlank() && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            AsyncImage(
                model = ImageRequest.Builder(context)
                    .data(track.artworkUrl)
                    .crossfade(true)
                    .build(),
                placeholder = painterResource(id = R.drawable.img_default_artwork_1795796997676),
                error = painterResource(id = R.drawable.img_default_artwork_1795796997676),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .fillMaxSize()
                    .blur(72.dp)
                    .graphicsLayer { alpha = 0.58f }
            )
        }
        // Rich radial/vertical Palette aura (ensures silky Apple Music glow on ALL API levels)
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.radialGradient(
                        colors = listOf(
                            ambient.primary.copy(alpha = 0.78f),
                            ambient.secondary.copy(alpha = 0.65f),
                            Color(0xFF0A0A0E).copy(alpha = 0.92f)
                        ),
                        center = Offset(300f, 380f),
                        radius = 1600f
                    )
                )
        )
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        colors = listOf(
                            Color.Black.copy(alpha = 0.25f),
                            Color.Black.copy(alpha = 0.38f),
                            Color.Black.copy(alpha = 0.78f)
                        )
                    )
                )
        )

        // 2. Main Foreground Content
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding(),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            // Top Handle & Header
            Box(
                modifier = Modifier
                    .padding(top = 8.dp)
                    .width(40.dp)
                    .height(4.5.dp)
                    .clip(CircleShape)
                    .background(Color.White.copy(alpha = 0.32f))
                    .clickable(onClick = onCollapse)
            )

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                IconButton(
                    onClick = onCollapse,
                    modifier = Modifier.testTag("now_playing_collapse")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.KeyboardArrowDown,
                        contentDescription = stringResource(R.string.cd_collapse),
                        tint = Color.White,
                        modifier = Modifier.size(30.dp)
                    )
                }

                if (viewMode != NowPlayingViewMode.COVER) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .weight(1f)
                            .padding(horizontal = 8.dp)
                            .clickable { viewMode = NowPlayingViewMode.COVER }
                    ) {
                        ArtworkImage(
                            artworkUrl = track.artworkUrl,
                            cornerRadius = 6.dp,
                            modifier = Modifier.size(38.dp)
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        Column {
                            Text(
                                text = track.title,
                                style = MaterialTheme.typography.titleSmall,
                                color = Color.White,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = track.artist,
                                style = MaterialTheme.typography.bodySmall,
                                color = Color.White.copy(alpha = 0.7f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                } else {
                    Surface(
                        color = Color.White.copy(alpha = 0.14f),
                        shape = RoundedCornerShape(999.dp)
                    ) {
                        Text(
                            text = buildString {
                                append(track.source.shortName)
                                append(" · ")
                                append(if (isCached || track.isCachedOffline) "离线已缓存" else track.audioFormat)
                            },
                            style = MaterialTheme.typography.labelMedium,
                            color = Color.White.copy(alpha = 0.92f),
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp)
                        )
                    }
                }

                IconButton(
                    onClick = { onAddToPlaylist(track) },
                    modifier = Modifier.testTag("now_playing_add_to_playlist")
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.PlaylistAdd,
                        contentDescription = "添加到歌单",
                        tint = Color.White,
                        modifier = Modifier.size(26.dp)
                    )
                }
            }

            // Center Dynamic Content (Cover / Synced Lyrics / Reorderable Queue)
            AnimatedContent(
                targetState = viewMode,
                transitionSpec = { fadeIn() togetherWith fadeOut() },
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .widthIn(max = 560.dp),
                label = "nowPlayingCenter"
            ) { mode ->
                when (mode) {
                    NowPlayingViewMode.COVER -> {
                        CoverPlayerContent(
                            track = track,
                            playerState = playerState,
                            isFavorite = isFavorite,
                            isCached = isCached,
                            downloadProgress = downloadProgress,
                            onToggleFavorite = { onToggleFavorite(track) },
                            onSeekTo = onSeekTo,
                            onTogglePlayPause = onTogglePlayPause,
                            onSkipPrevious = onSkipPrevious,
                            onSkipNext = onSkipNext,
                            onToggleShuffle = onToggleShuffle,
                            onCycleRepeat = onCycleRepeat
                        )
                    }

                    NowPlayingViewMode.LYRICS -> {
                        LyricsOverlay(
                            lyricsState = lyricsState,
                            positionMs = playerState.positionMs,
                            isPlaying = playerState.isPlaying,
                            ambientPalette = ambient,
                            showTranslation = showLyricsTranslation,
                            onToggleTranslation = onToggleLyricsTranslation,
                            onSeekTo = onSeekTo,
                            onRefreshLyrics = { onRefreshLyrics(track) },
                            onImportLrcClick = {
                                lrcPickerLauncher.launch(arrayOf("text/*", "application/octet-stream", "*/*"))
                            }
                        )
                    }

                    NowPlayingViewMode.QUEUE -> {
                        QueueOverlay(
                            queue = playerState.queue,
                            currentIndex = playerState.currentIndex,
                            isPlaying = playerState.isPlaying,
                            cachedIds = cachedIds,
                            cacheStorageStats = cacheStorageStats,
                            onPlayAtIndex = onPlayQueueIndex,
                            onMoveItem = onMoveQueueItem,
                            onRemoveItem = onRemoveQueueItem,
                            onClearQueue = onClearQueue,
                            onClearSingleCache = onClearSingleCache,
                            onClearBatchCache = onClearBatchCache,
                            onOpenCacheManager = onOpenCacheManager
                        )
                    }
                }
            }

            // Compact Play/Pause strip when in Lyrics or Queue mode
            if (viewMode != NowPlayingViewMode.COVER) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 32.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceEvenly
                ) {
                    IconButton(onClick = onSkipPrevious) {
                        Icon(
                            imageVector = Icons.Rounded.SkipPrevious,
                            contentDescription = stringResource(R.string.cd_previous),
                            tint = Color.White,
                            modifier = Modifier.size(34.dp)
                        )
                    }
                    Surface(
                        onClick = onTogglePlayPause,
                        shape = CircleShape,
                        color = Color.White,
                        modifier = Modifier.size(54.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = if (playerState.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                contentDescription = stringResource(if (playerState.isPlaying) R.string.cd_pause else R.string.cd_play),
                                tint = Color.Black,
                                modifier = Modifier.size(30.dp)
                            )
                        }
                    }
                    IconButton(onClick = onSkipNext) {
                        Icon(
                            imageVector = Icons.Rounded.SkipNext,
                            contentDescription = stringResource(R.string.cd_next),
                            tint = Color.White,
                            modifier = Modifier.size(34.dp)
                        )
                    }
                }
            }

            // Bottom Apple Music Utility Dock (Lyrics / Offline Cache / Equalizer / Sleep Timer / Queue)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 520.dp)
                    .padding(horizontal = 18.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.SpaceAround,
                verticalAlignment = Alignment.CenterVertically
            ) {
                PlayerDockButton(
                    icon = Icons.Rounded.Lyrics,
                    label = "歌词",
                    active = viewMode == NowPlayingViewMode.LYRICS,
                    onClick = {
                        viewMode = if (viewMode == NowPlayingViewMode.LYRICS) {
                            NowPlayingViewMode.COVER
                        } else {
                            NowPlayingViewMode.LYRICS
                        }
                    },
                    testTag = "dock_lyrics_button"
                )

                if (track.source.supportsOfflineCache && !track.isLiveStream) {
                    if (downloadProgress != null) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            CircularProgressIndicator(
                                progress = { downloadProgress },
                                color = Color.White,
                                strokeWidth = 2.dp,
                                modifier = Modifier.size(22.dp)
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = "${(downloadProgress * 100).toInt()}%",
                                style = MaterialTheme.typography.labelSmall,
                                color = Color.White.copy(alpha = 0.85f)
                            )
                        }
                    } else {
                        PlayerDockButton(
                            icon = if (isCached || track.isCachedOffline) Icons.Rounded.CheckCircle else Icons.Rounded.DownloadForOffline,
                            label = if (isCached || track.isCachedOffline) "已缓存" else "缓存",
                            active = isCached || track.isCachedOffline,
                            activeTint = OfflineEmerald,
                            onClick = { onCacheOrRemoveOffline(track) },
                            testTag = "dock_cache_button"
                        )
                    }
                }

                PlayerDockButton(
                    icon = Icons.Rounded.GraphicEq,
                    label = "音效",
                    active = equalizerState.enabled,
                    onClick = { showEqSheet = true },
                    testTag = "dock_eq_button"
                )

                val timerBadge = when {
                    playerState.sleepAfterCurrentTrack -> "本曲末"
                    playerState.sleepTimerRemainingSec != null -> {
                        val m = playerState.sleepTimerRemainingSec / 60
                        val s = playerState.sleepTimerRemainingSec % 60
                        "%02d:%02d".format(m, s)
                    }
                    else -> "定时"
                }
                PlayerDockButton(
                    icon = Icons.Rounded.Bedtime,
                    label = timerBadge,
                    active = playerState.sleepTimerRemainingSec != null || playerState.sleepAfterCurrentTrack,
                    onClick = { showSleepSheet = true },
                    testTag = "dock_sleep_button"
                )

                PlayerDockButton(
                    icon = Icons.AutoMirrored.Rounded.QueueMusic,
                    label = "队列",
                    active = viewMode == NowPlayingViewMode.QUEUE,
                    onClick = {
                        viewMode = if (viewMode == NowPlayingViewMode.QUEUE) {
                            NowPlayingViewMode.COVER
                        } else {
                            NowPlayingViewMode.QUEUE
                        }
                    },
                    testTag = "dock_queue_button"
                )
            }
        }
    }

    if (showEqSheet) {
        EqualizerBottomSheet(
            state = equalizerState,
            presets = equalizerPresets,
            onDismiss = { showEqSheet = false },
            onToggleEnabled = onToggleEq,
            onSelectPreset = onSelectEqPreset,
            onBandChange = onChangeEqBand
        )
    }

    if (showSleepSheet) {
        SleepTimerBottomSheet(
            remainingSeconds = playerState.sleepTimerRemainingSec,
            sleepAfterCurrentTrack = playerState.sleepAfterCurrentTrack,
            onDismiss = { showSleepSheet = false },
            onSelectMinutes = onSetSleepTimerMinutes,
            onSelectAfterTrack = onSetSleepAfterTrack,
            onCancelTimer = onCancelSleepTimer
        )
    }
}

@Composable
private fun CoverPlayerContent(
    track: TrackEntity,
    playerState: PlayerState,
    isFavorite: Boolean,
    isCached: Boolean,
    downloadProgress: Float?,
    onToggleFavorite: () -> Unit,
    onSeekTo: (Long) -> Unit,
    onTogglePlayPause: () -> Unit,
    onSkipPrevious: () -> Unit,
    onSkipNext: () -> Unit,
    onToggleShuffle: () -> Unit,
    onCycleRepeat: () -> Unit
) {
    val coverScale by animateFloatAsState(
        targetValue = if (playerState.isPlaying) 1f else 0.87f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessLow
        ),
        label = "coverScale"
    )

    var isDraggingSlider by remember { mutableStateOf(false) }
    var sliderDragFraction by remember { mutableFloatStateOf(0f) }

    val duration = playerState.durationMs.coerceAtLeast(1L)
    val currentFraction = if (isDraggingSlider) {
        sliderDragFraction
    } else if (track.isLiveStream) {
        1f
    } else {
        (playerState.positionMs.toFloat() / duration.toFloat()).coerceIn(0f, 1f)
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 28.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.SpaceEvenly
    ) {
        // Elevated Square Album Artwork with Spring Physics
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f, fill = false)
                .padding(vertical = 8.dp),
            contentAlignment = Alignment.Center
        ) {
            ArtworkImage(
                artworkUrl = track.artworkUrl,
                cornerRadius = 18.dp,
                modifier = Modifier
                    .fillMaxWidth(0.88f)
                    .aspectRatio(1f)
                    .graphicsLayer {
                        scaleX = coverScale
                        scaleY = coverScale
                    }
                    .shadow(
                        elevation = if (playerState.isPlaying) 28.dp else 12.dp,
                        shape = RoundedCornerShape(18.dp),
                        ambientColor = Color.Black.copy(alpha = 0.6f),
                        spotColor = Color.Black.copy(alpha = 0.6f)
                    )
            )
        }

        // Title, Artist & Favorite Button
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = track.title,
                    style = MaterialTheme.typography.headlineSmall,
                    color = Color.White,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(modifier = Modifier.height(3.dp))
                Text(
                    text = track.artist,
                    style = MaterialTheme.typography.titleMedium,
                    color = Color.White.copy(alpha = 0.72f),
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            IconButton(
                onClick = onToggleFavorite,
                modifier = Modifier
                    .size(48.dp)
                    .testTag("now_playing_favorite_button")
            ) {
                Icon(
                    imageVector = if (isFavorite) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                    contentDescription = stringResource(R.string.cd_favorite),
                    tint = if (isFavorite) MaterialTheme.colorScheme.primary else Color.White.copy(alpha = 0.85f),
                    modifier = Modifier.size(28.dp)
                )
            }
        }

        // Scrubbable Progress Slider
        Column(modifier = Modifier.fillMaxWidth()) {
            Slider(
                value = currentFraction,
                onValueChange = { frac ->
                    if (!track.isLiveStream) {
                        isDraggingSlider = true
                        sliderDragFraction = frac
                    }
                },
                onValueChangeFinished = {
                    if (!track.isLiveStream && isDraggingSlider) {
                        onSeekTo((sliderDragFraction * duration).toLong())
                        isDraggingSlider = false
                    }
                },
                enabled = !track.isLiveStream,
                colors = SliderDefaults.colors(
                    thumbColor = Color.White,
                    activeTrackColor = Color.White,
                    inactiveTrackColor = Color.White.copy(alpha = 0.25f)
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("now_playing_slider")
            )
            // Segmented light-gray buffer & offline readiness progress bar beneath slider
            BufferProgressIndicator(
                track = track,
                playerState = playerState,
                isCached = isCached,
                downloadProgress = downloadProgress,
                currentFraction = currentFraction,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 6.dp)
            )
            Spacer(modifier = Modifier.height(6.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = if (track.isLiveStream) "LIVE" else formatDuration(
                        if (isDraggingSlider) (sliderDragFraction * duration).toLong() else playerState.positionMs
                    ),
                    style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                    color = Color.White.copy(alpha = 0.65f)
                )
                Text(
                    text = if (track.isLiveStream) "实时音频流" else formatDuration(playerState.durationMs),
                    style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                    color = Color.White.copy(alpha = 0.65f)
                )
            }
        }

        // Primary Transport Controls
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            IconButton(
                onClick = onToggleShuffle,
                modifier = Modifier
                    .size(48.dp)
                    .testTag("now_playing_shuffle")
            ) {
                Icon(
                    imageVector = Icons.Rounded.Shuffle,
                    contentDescription = stringResource(R.string.cd_shuffle),
                    tint = if (playerState.shuffleEnabled) MaterialTheme.colorScheme.primary else Color.White.copy(alpha = 0.6f),
                    modifier = Modifier.size(23.dp)
                )
            }

            IconButton(
                onClick = onSkipPrevious,
                modifier = Modifier
                    .size(56.dp)
                    .testTag("now_playing_prev")
            ) {
                Icon(
                    imageVector = Icons.Rounded.SkipPrevious,
                    contentDescription = stringResource(R.string.cd_previous),
                    tint = Color.White,
                    modifier = Modifier.size(42.dp)
                )
            }

            Surface(
                onClick = onTogglePlayPause,
                shape = CircleShape,
                color = Color.White,
                modifier = Modifier
                    .size(72.dp)
                    .testTag("now_playing_play_pause")
            ) {
                Box(contentAlignment = Alignment.Center) {
                    if (playerState.isBuffering) {
                        CircularProgressIndicator(
                            color = Color.Black,
                            strokeWidth = 3.dp,
                            modifier = Modifier.size(30.dp)
                        )
                    } else {
                        Icon(
                            imageVector = if (playerState.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                            contentDescription = stringResource(if (playerState.isPlaying) R.string.cd_pause else R.string.cd_play),
                            tint = Color.Black,
                            modifier = Modifier.size(40.dp)
                        )
                    }
                }
            }

            IconButton(
                onClick = onSkipNext,
                modifier = Modifier
                    .size(56.dp)
                    .testTag("now_playing_next")
            ) {
                Icon(
                    imageVector = Icons.Rounded.SkipNext,
                    contentDescription = stringResource(R.string.cd_next),
                    tint = Color.White,
                    modifier = Modifier.size(42.dp)
                )
            }

            IconButton(
                onClick = onCycleRepeat,
                modifier = Modifier
                    .size(48.dp)
                    .testTag("now_playing_repeat")
            ) {
                Icon(
                    imageVector = if (playerState.repeatMode == RepeatModeOption.ONE) Icons.Rounded.RepeatOne else Icons.Rounded.Repeat,
                    contentDescription = stringResource(R.string.cd_repeat),
                    tint = if (playerState.repeatMode != RepeatModeOption.OFF) MaterialTheme.colorScheme.primary else Color.White.copy(alpha = 0.6f),
                    modifier = Modifier.size(23.dp)
                )
            }
        }
    }
}

@Composable
private fun PlayerDockButton(
    icon: ImageVector,
    label: String,
    active: Boolean,
    activeTint: Color = Color.White,
    onClick: () -> Unit,
    testTag: String
) {
    Column(
        modifier = Modifier
            .clip(RoundedCornerShape(12.dp))
            .background(if (active) Color.White.copy(alpha = 0.16f) else Color.Transparent)
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 8.dp)
            .testTag(testTag),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Icon(
            imageVector = icon,
            contentDescription = label,
            tint = if (active) activeTint else Color.White.copy(alpha = 0.68f),
            modifier = Modifier.size(22.dp)
        )
        Spacer(modifier = Modifier.height(3.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
            color = if (active) activeTint else Color.White.copy(alpha = 0.68f)
        )
    }
}
