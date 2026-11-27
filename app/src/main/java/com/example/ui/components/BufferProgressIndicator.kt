package com.example.ui.components

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CloudDone
import androidx.compose.material.icons.rounded.Downloading
import androidx.compose.material.icons.rounded.OfflinePin
import androidx.compose.material.icons.rounded.Sensors
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.data.model.TrackEntity
import com.example.player.PlayerState
import com.example.ui.theme.OfflineEmerald

private val BufferLightGray = Color(0xFFD4D6DC)
private val BufferLightGrayBright = Color(0xFFE5E7EB)

/**
 * Minimalist segmented buffer & offline-readiness indicator placed directly beneath the
 * playback progress slider. Highlights cached / buffered audio segments in light gray
 * so offline playback readiness is visible at a glance.
 */
@Composable
fun BufferProgressIndicator(
    track: TrackEntity,
    playerState: PlayerState,
    isCached: Boolean,
    downloadProgress: Float?,
    currentFraction: Float,
    modifier: Modifier = Modifier
) {
    val isOfflineReady = track.isLocalFile || isCached || track.isCachedOffline

    val displaySegments = remember(
        isOfflineReady,
        track.isLiveStream,
        playerState.bufferedSegments,
        playerState.bufferedFraction,
        downloadProgress
    ) {
        when {
            isOfflineReady -> listOf(0f to 1f)
            track.isLiveStream -> emptyList()
            else -> mergeDisplaySegments(
                baseSegments = playerState.bufferedSegments,
                fallbackBufferedFraction = playerState.bufferedFraction,
                downloadProgress = downloadProgress
            )
        }
    }

    val cachedCoverageFraction = remember(isOfflineReady, displaySegments) {
        if (isOfflineReady) {
            1f
        } else {
            displaySegments.sumOf { (it.second - it.first).toDouble() }
                .toFloat()
                .coerceIn(0f, 1f)
        }
    }

    val isFullBuffered = isOfflineReady || (!track.isLiveStream && cachedCoverageFraction >= 0.99f)
    val isActivelyLoading = !isOfflineReady && (playerState.isBuffering || downloadProgress != null || track.isLiveStream)

    val pulseTransition = rememberInfiniteTransition(label = "bufferPulse")
    val pulseAlpha by pulseTransition.animateFloat(
        initialValue = 0.55f,
        targetValue = 0.95f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 900),
            repeatMode = RepeatMode.Reverse
        ),
        label = "bufferPulseAlpha"
    )

    val percentInt = (cachedCoverageFraction * 100f).toInt().coerceIn(0, 100)

    val statusText = when {
        track.isLocalFile -> stringResource(R.string.buffer_offline_ready_local)
        isCached || track.isCachedOffline -> stringResource(R.string.buffer_offline_ready_cached)
        downloadProgress != null -> "${stringResource(R.string.buffer_downloading_offline)} ${(downloadProgress * 100).toInt()}%"
        track.isLiveStream -> stringResource(R.string.buffer_live_stream)
        isFullBuffered -> stringResource(R.string.buffer_offline_ready_full)
        playerState.isBuffering -> "${stringResource(R.string.buffer_streaming_buffering)} · $percentInt%"
        cachedCoverageFraction > 0.01f -> "${stringResource(R.string.buffer_streaming_partial)} · $percentInt%"
        else -> stringResource(R.string.buffer_streaming_idle)
    }

    val statusIcon = when {
        isOfflineReady || isFullBuffered -> Icons.Rounded.OfflinePin
        downloadProgress != null || playerState.isBuffering -> Icons.Rounded.Downloading
        track.isLiveStream -> Icons.Rounded.Sensors
        else -> Icons.Rounded.CloudDone
    }

    val statusIconTint = when {
        isOfflineReady -> OfflineEmerald
        isFullBuffered -> BufferLightGrayBright
        else -> BufferLightGray.copy(alpha = 0.85f)
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .testTag("buffer_progress_indicator")
    ) {
        // Segmented light-gray buffer bar directly aligned beneath the main progress slider
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(4.dp)
                .testTag("buffer_progress_bar")
        ) {
            val trackHeight = size.height
            val corner = CornerRadius(trackHeight / 2f, trackHeight / 2f)

            // Subtle base track
            drawRoundRect(
                color = Color.White.copy(alpha = 0.13f),
                topLeft = Offset.Zero,
                size = size,
                cornerRadius = corner
            )

            if (track.isLiveStream) {
                val liveWidth = (size.width * 0.65f).coerceAtLeast(trackHeight)
                drawRoundRect(
                    color = BufferLightGray.copy(alpha = pulseAlpha * 0.78f),
                    topLeft = Offset.Zero,
                    size = Size(liveWidth, trackHeight),
                    cornerRadius = corner
                )
            } else {
                val segmentColor = when {
                    isFullBuffered -> BufferLightGrayBright.copy(alpha = 0.86f)
                    isActivelyLoading -> BufferLightGray.copy(alpha = pulseAlpha * 0.88f)
                    else -> BufferLightGray.copy(alpha = 0.82f)
                }
                displaySegments.forEach { (startFrac, endFrac) ->
                    val left = (startFrac.coerceIn(0f, 1f) * size.width)
                    val right = (endFrac.coerceIn(0f, 1f) * size.width)
                    val segWidth = (right - left).coerceAtLeast(trackHeight).coerceAtMost(size.width - left)
                    if (segWidth > 0f) {
                        drawRoundRect(
                            color = segmentColor,
                            topLeft = Offset(left, 0f),
                            size = Size(segWidth, trackHeight),
                            cornerRadius = corner
                        )
                    }
                }

                // Crisp current-playhead reference tick so buffered runway ahead is unmistakable
                val playheadWidth = 3.dp.toPx()
                val playheadX = (currentFraction.coerceIn(0f, 1f) * (size.width - playheadWidth))
                drawRoundRect(
                    color = Color.White,
                    topLeft = Offset(playheadX, 0f),
                    size = Size(playheadWidth, trackHeight),
                    cornerRadius = corner
                )
            }
        }

        Spacer(modifier = Modifier.height(6.dp))

        // Concise offline-readiness status strip
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .weight(1f)
                    .padding(end = 8.dp)
            ) {
                Icon(
                    imageVector = statusIcon,
                    contentDescription = statusText,
                    tint = statusIconTint,
                    modifier = Modifier.size(13.dp)
                )
                Spacer(modifier = Modifier.width(5.dp))
                Text(
                    text = statusText,
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontSize = 11.sp,
                        fontFeatureSettings = "tnum"
                    ),
                    color = Color.White.copy(alpha = 0.72f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            if (isFullBuffered) {
                Surface(
                    color = BufferLightGray.copy(alpha = 0.2f),
                    shape = RoundedCornerShape(999.dp)
                ) {
                    Text(
                        text = "100% 就绪",
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontSize = 10.sp,
                            fontWeight = FontWeight.SemiBold,
                            fontFeatureSettings = "tnum"
                        ),
                        color = BufferLightGrayBright,
                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                    )
                }
            } else if (!track.isLiveStream) {
                Text(
                    text = "$percentInt%",
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Medium,
                        fontFeatureSettings = "tnum"
                    ),
                    color = BufferLightGray.copy(alpha = 0.85f)
                )
            }
        }
    }
}

private fun mergeDisplaySegments(
    baseSegments: List<Pair<Float, Float>>,
    fallbackBufferedFraction: Float,
    downloadProgress: Float?
): List<Pair<Float, Float>> {
    val raw = buildList {
        addAll(baseSegments)
        if (isEmpty() && fallbackBufferedFraction > 0.002f) {
            add(0f to fallbackBufferedFraction.coerceIn(0f, 1f))
        }
        if (downloadProgress != null && downloadProgress > 0.002f) {
            add(0f to downloadProgress.coerceIn(0f, 1f))
        }
    }
    if (raw.isEmpty()) return emptyList()

    val sorted = raw
        .map { (s, e) -> s.coerceIn(0f, 1f) to e.coerceIn(0f, 1f) }
        .filter { (s, e) -> e - s >= 0.002f }
        .sortedBy { it.first }

    val merged = mutableListOf<Pair<Float, Float>>()
    for ((curStart, curEnd) in sorted) {
        val last = merged.lastOrNull()
        if (last == null || curStart > last.second + 0.015f) {
            merged.add(curStart to curEnd)
        } else {
            merged[merged.lastIndex] = last.first to maxOf(last.second, curEnd)
        }
    }
    return merged
}
