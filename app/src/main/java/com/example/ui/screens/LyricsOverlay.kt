package com.example.ui.screens

import android.os.Build
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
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
import androidx.compose.material.icons.rounded.Translate
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.data.model.LyricLine
import com.example.ui.components.AmbientPalette
import com.example.ui.components.LyricScrollState
import com.example.ui.components.rememberLyricScrollState
import com.example.viewmodel.LyricsUiState
import kotlin.math.abs

@Composable
fun LyricsOverlay(
    lyricsState: LyricsUiState,
    positionMs: Long,
    isPlaying: Boolean,
    ambientPalette: AmbientPalette,
    showTranslation: Boolean,
    onToggleTranslation: () -> Unit,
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

    // Re-center active line smoothly when bilingual translation rows expand or collapse
    LaunchedEffect(showTranslation) {
        if (lyricScrollState.isSynced &&
            lyricScrollState.activeLineIndex >= 0 &&
            !lyricScrollState.isUserScrolling
        ) {
            lyricScrollState.scrollToActiveLine()
        }
    }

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
                        isPlaying = isPlaying,
                        ambientPalette = ambientPalette,
                        showTranslation = showTranslation,
                        onSeekTo = onSeekTo
                    )
                }
            }

            // Apple Music-style floating bottom overlay strip:
            // Left = "显示翻译" frosted toggle pill; Right = "回到当前" re-sync pill
            if (!lyricsState.isLoading && !parsed.isInstrumental) {
                Row(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    AppleMusicTranslationTogglePill(
                        showTranslation = showTranslation,
                        hasTranslation = parsed.hasTranslation,
                        onClick = onToggleTranslation
                    )

                    AnimatedVisibility(
                        visible = lyricScrollState.isUserScrolling && lyricScrollState.isSynced,
                        enter = fadeIn(tween(200)),
                        exit = fadeOut(tween(180))
                    ) {
                        Surface(
                            onClick = { lyricScrollState.resumeAutoScrollNow() },
                            color = Color.White.copy(alpha = 0.22f),
                            shape = RoundedCornerShape(999.dp),
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("lyrics_resume_sync_button")
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 9.dp),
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

        // Source attribution & quick LRC actions footer
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                modifier = Modifier
                    .weight(1f)
                    .padding(end = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    text = parsed.sourceLabel.ifBlank { "LRCLIB 开源歌词" },
                    style = MaterialTheme.typography.labelMedium,
                    color = Color.White.copy(alpha = 0.62f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false)
                )
                if (parsed.hasTranslation) {
                    Surface(
                        color = Color.White.copy(alpha = 0.16f),
                        shape = RoundedCornerShape(6.dp)
                    ) {
                        Text(
                            text = stringResource(R.string.lyrics_bilingual_badge),
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = Color.White.copy(alpha = 0.9f),
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                    }
                } else if (!lyricsState.isLoading && parsed.lines.isNotEmpty() && showTranslation) {
                    Text(
                        text = "· ${stringResource(R.string.lyrics_no_translation_available)}",
                        style = MaterialTheme.typography.labelSmall,
                        color = Color.White.copy(alpha = 0.45f),
                        maxLines = 1
                    )
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                LyricsActionPill(
                    icon = Icons.Rounded.FileOpen,
                    label = "导入 LRC",
                    onClick = onImportLrcClick,
                    testTag = "lyrics_import_button"
                )
                LyricsActionPill(
                    icon = Icons.Rounded.Refresh,
                    label = "重新匹配",
                    onClick = onRefreshLyrics,
                    testTag = "lyrics_refresh_button"
                )
            }
        }
    }
}

@Composable
private fun AppleMusicTranslationTogglePill(
    showTranslation: Boolean,
    hasTranslation: Boolean,
    onClick: () -> Unit
) {
    val targetContainerColor = when {
        showTranslation && hasTranslation -> Color.White.copy(alpha = 0.94f)
        showTranslation -> Color.White.copy(alpha = 0.78f)
        else -> Color.White.copy(alpha = 0.16f)
    }
    val targetContentColor = if (showTranslation) {
        Color(0xFF111114)
    } else {
        Color.White.copy(alpha = 0.92f)
    }

    val containerColor by animateColorAsState(
        targetValue = targetContainerColor,
        animationSpec = tween(durationMillis = 220),
        label = "translationPillBg"
    )
    val contentColor by animateColorAsState(
        targetValue = targetContentColor,
        animationSpec = tween(durationMillis = 220),
        label = "translationPillContent"
    )

    Surface(
        onClick = onClick,
        color = containerColor,
        shape = RoundedCornerShape(999.dp),
        modifier = Modifier
            .minimumInteractiveComponentSize()
            .testTag("lyrics_translation_toggle")
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = Icons.Rounded.Translate,
                contentDescription = stringResource(R.string.cd_toggle_lyrics_translation),
                tint = contentColor,
                modifier = Modifier.size(16.dp)
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text(
                text = stringResource(R.string.lyrics_show_translation),
                style = MaterialTheme.typography.labelLarge,
                fontWeight = if (showTranslation) FontWeight.SemiBold else FontWeight.Medium,
                color = contentColor
            )
        }
    }
}

@Composable
private fun AppleMusicLyricsList(
    lyricScrollState: LyricScrollState,
    isPlaying: Boolean,
    ambientPalette: AmbientPalette,
    showTranslation: Boolean,
    onSeekTo: (Long) -> Unit
) {
    val activeIdx = lyricScrollState.activeLineIndex
    val isSynced = lyricScrollState.isSynced
    val isUserScrolling = lyricScrollState.isUserScrolling

    val verticalEdgeFade = Brush.verticalGradient(
        0.00f to Color.Transparent,
        0.10f to Color.Black,
        0.84f to Color.Black,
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
                IntroBreathingDots(accentColor = ambientPalette.lyricGlowPrimary)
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
                isPlaying = isPlaying,
                isPast = isSynced && activeIdx >= 0 && index < activeIdx,
                distance = distance,
                isUserScrolling = isUserScrolling,
                showTranslation = showTranslation,
                ambientPalette = ambientPalette,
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
    isPlaying: Boolean,
    isPast: Boolean,
    distance: Int,
    isUserScrolling: Boolean,
    showTranslation: Boolean,
    ambientPalette: AmbientPalette,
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

    // Smoothly attenuate shimmer & breathing energy when paused so active lyrics feel alive yet calm
    val glowEnergy by animateFloatAsState(
        targetValue = when {
            !isActive -> 0f
            isPlaying -> 1f
            else -> 0.32f
        },
        animationSpec = tween(durationMillis = 480),
        label = "lyricGlowEnergy"
    )

    // Only run the infinite shimmer & breathing clocks on the currently highlighted row
    val shimmerPhase: Float
    val breathePhase: Float
    if (isActive) {
        val glowTransition = rememberInfiniteTransition(label = "activeLyricShimmerBreathe")
        shimmerPhase = glowTransition.animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 3400, easing = FastOutSlowInEasing),
                repeatMode = RepeatMode.Reverse
            ),
            label = "shimmerPhase"
        ).value
        breathePhase = glowTransition.animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 2400, easing = FastOutSlowInEasing),
                repeatMode = RepeatMode.Reverse
            ),
            label = "breathePhase"
        ).value
    } else {
        shimmerPhase = 0.5f
        breathePhase = 0f
    }

    var rowWidthPx by remember { mutableFloatStateOf(0f) }

    // Feather-soft album-palette ambient aura breathing behind the active lyric row
    val auraModifier = if (isActive && glowEnergy > 0.01f) {
        Modifier.drawBehind {
            val w = size.width.coerceAtLeast(1f)
            val h = size.height.coerceAtLeast(1f)
            val centerX = w * (0.20f + 0.55f * shimmerPhase)
            val centerY = h * 0.48f
            val radius = (w * 0.68f).coerceAtLeast(h * 1.4f)
            val auraAlpha = (0.09f + 0.08f * breathePhase) * glowEnergy
            drawRect(
                brush = Brush.radialGradient(
                    colors = listOf(
                        ambientPalette.lyricGlowPrimary.copy(alpha = auraAlpha),
                        ambientPalette.lyricGlowSecondary.copy(alpha = auraAlpha * 0.45f),
                        Color.Transparent
                    ),
                    center = Offset(centerX, centerY),
                    radius = radius
                )
            )
        }
    } else {
        Modifier
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .onSizeChanged { rowWidthPx = it.width.toFloat() }
            .then(blurModifier)
            .graphicsLayer {
                scaleX = animatedScale
                scaleY = animatedScale
                transformOrigin = TransformOrigin(0f, 0.5f)
            }
            .clip(RoundedCornerShape(14.dp))
            .then(auraModifier)
            .clickable(enabled = isSynced && line.timeMs >= 0L, onClick = onClick)
            .padding(vertical = 5.dp, horizontal = 6.dp)
            .let { mod -> if (isActive) mod.testTag("active_lyric_row") else mod }
    ) {
        if (isActive) {
            val width = rowWidthPx.coerceAtLeast(320f)
            val bandWidth = width * 0.68f
            val sweepStart = -bandWidth * 0.35f + (width + bandWidth * 0.7f) * shimmerPhase

            // Subtle pearlescent Apple Music shimmer gradient blended with extracted album Palette swatches
            val edgeTint = lerp(
                Color.White,
                ambientPalette.lyricGlowSecondary,
                (0.14f + 0.08f * breathePhase) * glowEnergy
            ).copy(alpha = 0.94f)
            val pearlCrest = lerp(
                Color.White,
                ambientPalette.lyricGlowPrimary,
                (0.32f + 0.14f * breathePhase) * glowEnergy
            )

            val shimmerBrush = Brush.linearGradient(
                colorStops = arrayOf(
                    0.00f to edgeTint,
                    0.35f to Color.White,
                    0.50f to pearlCrest,
                    0.68f to Color.White,
                    1.00f to edgeTint
                ),
                start = Offset(sweepStart - bandWidth * 0.5f, 0f),
                end = Offset(sweepStart + bandWidth * 0.5f, 48f)
            )

            val breathingGlowShadow = Shadow(
                color = ambientPalette.lyricGlowPrimary.copy(
                    alpha = (0.24f + 0.18f * breathePhase) * glowEnergy
                ),
                offset = Offset.Zero,
                blurRadius = 14f + 10f * breathePhase * glowEnergy
            )

            Text(
                text = line.text,
                style = TextStyle(
                    brush = shimmerBrush,
                    fontSize = 25.sp,
                    lineHeight = 34.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = (-0.3).sp,
                    shadow = breathingGlowShadow
                )
            )
        } else {
            Text(
                text = line.text,
                fontSize = if (isSynced) 25.sp else 20.sp,
                lineHeight = if (isSynced) 34.sp else 30.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = (-0.3).sp,
                color = Color.White.copy(alpha = animatedAlpha)
            )
        }

        AnimatedVisibility(
            visible = showTranslation && !line.translation.isNullOrBlank(),
            enter = fadeIn(animationSpec = tween(220)) + expandVertically(
                animationSpec = spring(
                    dampingRatio = Spring.DampingRatioNoBouncy,
                    stiffness = Spring.StiffnessMediumLow
                )
            ),
            exit = fadeOut(animationSpec = tween(180)) + shrinkVertically(
                animationSpec = spring(
                    dampingRatio = Spring.DampingRatioNoBouncy,
                    stiffness = Spring.StiffnessMedium
                )
            )
        ) {
            val activeTranslationColor = lerp(
                Color.White,
                ambientPalette.lyricGlowPrimary,
                0.20f * glowEnergy
            ).copy(alpha = 0.80f + 0.08f * breathePhase * glowEnergy)

            Column {
                Spacer(modifier = Modifier.height(5.dp))
                Text(
                    text = line.translation.orEmpty(),
                    fontSize = if (isSynced) 16.sp else 15.sp,
                    lineHeight = 23.sp,
                    fontWeight = if (isActive) FontWeight.SemiBold else FontWeight.Medium,
                    letterSpacing = (-0.1).sp,
                    color = if (isActive) {
                        activeTranslationColor
                    } else {
                        Color.White.copy(alpha = (animatedAlpha * 0.72f).coerceAtMost(0.76f))
                    }
                )
            }
        }

        // Subtle Apple Music active-line chromatic progress shimmer underline
        if (isActive && activeProgress > 0.01f) {
            Spacer(modifier = Modifier.height(8.dp))
            Box(
                modifier = Modifier
                    .fillMaxWidth(0.38f)
                    .height(2.5.dp)
                    .clip(CircleShape)
                    .background(Color.White.copy(alpha = 0.15f))
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(activeProgress.coerceIn(0.05f, 1f))
                        .height(2.5.dp)
                        .clip(CircleShape)
                        .background(
                            Brush.horizontalGradient(
                                colors = listOf(
                                    ambientPalette.lyricGlowSecondary.copy(alpha = 0.78f + 0.14f * breathePhase),
                                    ambientPalette.lyricGlowPrimary.copy(alpha = 0.88f + 0.10f * breathePhase),
                                    Color.White.copy(alpha = 0.96f)
                                )
                            )
                        )
                )
            }
        }
    }
}

@Composable
private fun IntroBreathingDots(accentColor: Color) {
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
    val dotTint = lerp(Color.White, accentColor, 0.25f)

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
                    .background(dotTint.copy(alpha = alpha))
            )
        }
    }
}

@Composable
private fun LyricsActionPill(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    onClick: () -> Unit,
    testTag: String
) {
    Surface(
        onClick = onClick,
        color = Color.White.copy(alpha = 0.14f),
        shape = RoundedCornerShape(999.dp),
        modifier = Modifier.testTag(testTag)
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
