package com.example.ui.screens

import android.os.Build
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.FileOpen
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.MyLocation
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.data.model.LyricLine
import com.example.ui.components.LyricScrollState
import com.example.ui.components.rememberLyricScrollState
import com.example.viewmodel.LyricsUiState
import kotlin.math.abs

@Composable
fun LyricsOverlay(
    lyricsState: LyricsUiState,
    positionMs: Long,
    onSeekTo: (Long) -> Unit,
    onRefreshLyrics: () -> Unit,
    onImportLrcClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val parsed = lyricsState.parsed
    val lyricScrollState = rememberLyricScrollState(
        parsedLyrics = parsed,
        positionMs = positionMs
    )

    Column(
        modifier = modifier
            .fillMaxSize()
            .testTag("lyrics_overlay")
    ) {
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .onSizeChanged { size ->
                    lyricScrollState.updateViewportHeight(size.height)
                }
        ) {
            when {
                lyricsState.isLoading -> {
                    Column(
                        modifier = Modifier.align(Alignment.Center),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        CircularProgressIndicator(
                            color = Color.White,
                            strokeWidth = 2.5.dp,
                            modifier = Modifier.size(30.dp)
                        )
                        Spacer(modifier = Modifier.height(14.dp))
                        Text(
                            text = stringResource(R.string.lyrics_loading),
                            style = MaterialTheme.typography.bodyMedium,
                            color = Color.White.copy(alpha = 0.78f)
                        )
                    }
                }

                parsed.isInstrumental -> {
                    Column(
                        modifier = Modifier
                            .align(Alignment.Center)
                            .padding(horizontal = 32.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.MusicNote,
                            contentDescription = null,
                            tint = Color.White.copy(alpha = 0.72f),
                            modifier = Modifier.size(44.dp)
                        )
                        Spacer(modifier = Modifier.height(12.dp))
                        Text(
                            text = stringResource(R.string.lyrics_instrumental),
                            style = MaterialTheme.typography.headlineSmall,
                            color = Color.White,
                            textAlign = TextAlign.Center
                        )
                    }
                }

                parsed.lines.isEmpty() -> {
                    Column(
                        modifier = Modifier
                            .align(Alignment.Center)
                            .padding(horizontal = 32.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text(
                            text = stringResource(R.string.lyrics_empty),
                            style = MaterialTheme.typography.titleMedium,
                            color = Color.White.copy(alpha = 0.78f),
                            textAlign = TextAlign.Center
                        )
                    }
                }

                else -> {
                    AppleMusicLyricsList(
                        lyricScrollState = lyricScrollState,
                        onSeekTo = onSeekTo
                    )

                    // Floating "回到当前" pill when user manually browses lyrics
                    androidx.compose.animation.AnimatedVisibility(
                        visible = lyricScrollState.isUserScrolling && lyricScrollState.isSynced,
                        enter = fadeIn(),
                        exit = fadeOut(),
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .padding(end = 22.dp, bottom = 14.dp)
                    ) {
                        Surface(
                            onClick = { lyricScrollState.resumeAutoScrollNow() },
                            color = Color.White.copy(alpha = 0.22f),
                            shape = RoundedCornerShape(999.dp),
                            modifier = Modifier.testTag("lyrics_resume_sync_button")
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.MyLocation,
                                    contentDescription = "回到当前歌词",
                                    tint = Color.White,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = "回到当前",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = Color.White
                                )
                            }
                        }
                    }
                }
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = parsed.sourceLabel.ifBlank { "LRCLIB 开源歌词" },
                style = MaterialTheme.typography.labelMedium,
                color = Color.White.copy(alpha = 0.6f)
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                LyricsActionPill(
                    icon = Icons.Rounded.FileOpen,
                    label = "导入 LRC",
                    onClick = onImportLrcClick
                )
                LyricsActionPill(
                    icon = Icons.Rounded.Refresh,
                    label = "重新匹配",
                    onClick = onRefreshLyrics
                )
            }
        }
    }
}

@Composable
private fun AppleMusicLyricsList(
    lyricScrollState: LyricScrollState,
    onSeekTo: (Long) -> Unit
) {
    val activeIdx = lyricScrollState.activeLineIndex
    val isSynced = lyricScrollState.isSynced
    val isUserScrolling = lyricScrollState.isUserScrolling

    val verticalEdgeFade = Brush.verticalGradient(
        0.00f to Color.Transparent,
        0.10f to Color.Black,
        0.86f to Color.Black,
        1.00f to Color.Transparent
    )

    LazyColumn(
        state = lyricScrollState.listState,
        contentPadding = PaddingValues(top = 84.dp, bottom = 220.dp, start = 24.dp, end = 24.dp),
        verticalArrangement = Arrangement.spacedBy(24.dp),
        modifier = Modifier
            .fillMaxSize()
            .graphicsLayer(compositingStrategy = CompositingStrategy.Offscreen)
            .drawWithContent {
                drawContent()
                drawRect(brush = verticalEdgeFade, blendMode = BlendMode.DstIn)
            }
            .testTag("apple_music_lyrics_list")
    ) {
        if (lyricScrollState.isInIntroGap) {
            item(key = "intro_interlude_dots") {
                IntroBreathingDots()
            }
        }

        itemsIndexed(
            items = lyricScrollState.lines,
            key = { index, line -> "${line.timeMs}_$index" }
        ) { index, line ->
            val isActive = isSynced && index == activeIdx
            val distance = if (activeIdx >= 0) abs(index - activeIdx) else 1

            AppleMusicLyricRow(
                line = line,
                isSynced = isSynced,
                isActive = isActive,
                isPast = isSynced && activeIdx >= 0 && index < activeIdx,
                distance = distance,
                isUserScrolling = isUserScrolling,
                activeProgress = if (isActive) lyricScrollState.activeLineProgress else 0f,
                onClick = { lyricScrollState.seekToLine(index, onSeekTo) }
            )
        }
    }
}

@Composable
private fun AppleMusicLyricRow(
    line: LyricLine,
    isSynced: Boolean,
    isActive: Boolean,
    isPast: Boolean,
    distance: Int,
    isUserScrolling: Boolean,
    activeProgress: Float,
    onClick: () -> Unit
) {
    val targetAlpha = when {
        !isSynced -> 0.88f
        isActive -> 1.0f
        isUserScrolling -> 0.78f
        isPast -> 0.30f
        distance == 1 -> 0.48f
        else -> 0.34f
    }
    val animatedAlpha by animateFloatAsState(
        targetValue = targetAlpha,
        animationSpec = tween(durationMillis = 320),
        label = "lyricRowAlpha"
    )

    val targetScale = when {
        !isSynced -> 1.0f
        isActive -> 1.04f
        else -> 0.95f
    }
    val animatedScale by animateFloatAsState(
        targetValue = targetScale,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioNoBouncy,
            stiffness = Spring.StiffnessMediumLow
        ),
        label = "lyricRowScale"
    )

    // Apple Music depth-of-field blur for far-away inactive lines (clears immediately on user scroll)
    val targetBlur = when {
        Build.VERSION.SDK_INT < Build.VERSION_CODES.S -> 0.dp
        !isSynced || isActive || isUserScrolling -> 0.dp
        distance == 1 -> 0.8.dp
        distance == 2 -> 1.8.dp
        else -> 2.8.dp
    }
    val animatedBlur by animateDpAsState(
        targetValue = targetBlur,
        animationSpec = tween(durationMillis = 280),
        label = "lyricRowBlur"
    )

    val blurModifier = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && animatedBlur > 0.dp) {
        Modifier.blur(animatedBlur)
    } else {
        Modifier
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .then(blurModifier)
            .graphicsLayer {
                scaleX = animatedScale
                scaleY = animatedScale
                transformOrigin = TransformOrigin(0f, 0.5f)
            }
            .clip(RoundedCornerShape(12.dp))
            .clickable(enabled = isSynced && line.timeMs >= 0L, onClick = onClick)
            .padding(vertical = 4.dp, horizontal = 4.dp)
    ) {
        Text(
            text = line.text,
            fontSize = if (isSynced) 26.sp else 20.sp,
            lineHeight = if (isSynced) 35.sp else 30.sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = (-0.3).sp,
            color = Color.White.copy(alpha = animatedAlpha)
        )

        if (!line.translation.isNullOrBlank()) {
            Spacer(modifier = Modifier.height(5.dp))
            Text(
                text = line.translation,
                fontSize = 16.sp,
                lineHeight = 23.sp,
                fontWeight = FontWeight.Medium,
                color = Color.White.copy(alpha = (animatedAlpha * 0.78f).coerceAtMost(0.86f))
            )
        }

        // Subtle Apple Music active-line progress shimmer underline
        if (isActive && activeProgress > 0.01f) {
            Spacer(modifier = Modifier.height(8.dp))
            Box(
                modifier = Modifier
                    .fillMaxWidth(0.36f)
                    .height(2.5.dp)
                    .clip(CircleShape)
                    .background(Color.White.copy(alpha = 0.16f))
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(activeProgress.coerceIn(0.05f, 1f))
                        .height(2.5.dp)
                        .clip(CircleShape)
                        .background(Color.White.copy(alpha = 0.88f))
                )
            }
        }
    }
}

@Composable
private fun IntroBreathingDots() {
    val transition = rememberInfiniteTransition(label = "introDots")
    val dot1 by transition.animateFloat(
        initialValue = 0.35f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(650), RepeatMode.Reverse),
        label = "d1"
    )
    val dot2 by transition.animateFloat(
        initialValue = 0.35f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(650, delayMillis = 180), RepeatMode.Reverse),
        label = "d2"
    )
    val dot3 by transition.animateFloat(
        initialValue = 0.35f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(650, delayMillis = 360), RepeatMode.Reverse),
        label = "d3"
    )

    Row(
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.padding(vertical = 12.dp, horizontal = 4.dp)
    ) {
        listOf(dot1, dot2, dot3).forEach { alpha ->
            Box(
                modifier = Modifier
                    .size(10.dp)
                    .clip(CircleShape)
                    .background(Color.White.copy(alpha = alpha))
            )
        }
    }
}

@Composable
private fun LyricsActionPill(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    onClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        color = Color.White.copy(alpha = 0.14f),
        shape = RoundedCornerShape(999.dp)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = Color.White,
                modifier = Modifier.size(15.dp)
            )
            Spacer(modifier = Modifier.width(5.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = Color.White
            )
        }
    }
}
