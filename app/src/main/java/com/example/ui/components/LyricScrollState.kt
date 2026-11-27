package com.example.ui.components

import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import com.example.data.model.LyricLine
import com.example.data.model.ParsedLyrics
import com.example.data.remote.LrcParser
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * State holder for Apple Music-style synchronized lyrics scrolling.
 *
 * Manages active-line resolution via binary search, intra-line progress calculation,
 * user manual-scroll pause with timed auto-resume, and upper-third focal viewport centering.
 */
@Stable
class LyricScrollState(
    val listState: LazyListState,
    private val coroutineScope: CoroutineScope,
    val leadTimeMs: Long = 180L
) {
    var lines: List<LyricLine> by mutableStateOf(emptyList())
        internal set

    var isSynced: Boolean by mutableStateOf(false)
        internal set

    var positionMs: Long by mutableLongStateOf(0L)
        internal set

    var viewportHeightPx: Int by mutableIntStateOf(0)
        internal set

    var isUserScrolling: Boolean by mutableStateOf(false)
        internal set

    private var resumeAutoScrollJob: Job? = null

    /**
     * Current active lyric line index derived via O(log n) binary search.
     */
    val activeLineIndex: Int by derivedStateOf {
        if (!isSynced || lines.isEmpty()) -1
        else LrcParser.activeLineIndex(lines, positionMs, leadTimeMs)
    }

    /**
     * Normalized progress [0f..1f] through the active lyric line toward the next timestamp.
     */
    val activeLineProgress: Float by derivedStateOf {
        val idx = activeLineIndex
        if (!isSynced || idx !in lines.indices) return@derivedStateOf 0f
        val start = lines[idx].timeMs
        val end = lines.getOrNull(idx + 1)?.timeMs ?: (start + 4_500L)
        val span = (end - start).coerceAtLeast(500L)
        ((positionMs + leadTimeMs - start).toFloat() / span.toFloat()).coerceIn(0f, 1f)
    }

    /**
     * True while playback is in an intro/instrumental prelude before the first synced line.
     */
    val isInIntroGap: Boolean by derivedStateOf {
        isSynced && lines.isNotEmpty() && activeLineIndex == -1 && lines.first().timeMs > 1_000L
    }

    fun updateViewportHeight(heightPx: Int) {
        if (heightPx > 0 && heightPx != viewportHeightPx) {
            viewportHeightPx = heightPx
        }
    }

    internal fun onUserDragStateChanged(isDragged: Boolean) {
        if (isDragged) {
            resumeAutoScrollJob?.cancel()
            isUserScrolling = true
        } else if (isUserScrolling) {
            scheduleAutoScrollResume()
        }
    }

    private fun scheduleAutoScrollResume() {
        resumeAutoScrollJob?.cancel()
        resumeAutoScrollJob = coroutineScope.launch {
            delay(2_800L)
            isUserScrolling = false
            scrollToActiveLine(force = true)
        }
    }

    /**
     * Smoothly scrolls the active lyric line to Apple Music's upper-third focal anchor (~28% height).
     */
    fun scrollToActiveLine(force: Boolean = false) {
        if (!isSynced || lines.isEmpty()) return
        if (isUserScrolling && !force) return

        val targetIdx = activeLineIndex.coerceAtLeast(0)
        // Offset places the active item in the upper-third focal band of the viewport
        val focalOffsetPx = if (viewportHeightPx > 0) {
            -(viewportHeightPx * 0.28f).toInt()
        } else {
            -160
        }
        coroutineScope.launch {
            runCatching {
                listState.animateScrollToItem(
                    index = targetIdx,
                    scrollOffset = focalOffsetPx
                )
            }
        }
    }

    /**
     * Seeks playback to the tapped lyric line's timestamp and immediately re-engages sync scroll.
     */
    fun seekToLine(index: Int, onSeekTo: (Long) -> Unit) {
        val line = lines.getOrNull(index) ?: return
        if (!isSynced || line.timeMs < 0L) return
        resumeAutoScrollJob?.cancel()
        isUserScrolling = false
        onSeekTo(line.timeMs)
        val focalOffsetPx = if (viewportHeightPx > 0) {
            -(viewportHeightPx * 0.28f).toInt()
        } else {
            -160
        }
        coroutineScope.launch {
            runCatching {
                listState.animateScrollToItem(index = index, scrollOffset = focalOffsetPx)
            }
        }
    }

    /**
     * Immediately exits manual browse mode and re-centers on the current active lyric line.
     */
    fun resumeAutoScrollNow() {
        resumeAutoScrollJob?.cancel()
        isUserScrolling = false
        scrollToActiveLine(force = true)
    }
}

@Composable
fun rememberLyricScrollState(
    parsedLyrics: ParsedLyrics,
    positionMs: Long,
    leadTimeMs: Long = 180L,
    listState: LazyListState = rememberLazyListState()
): LyricScrollState {
    val coroutineScope = rememberCoroutineScope()
    val state = remember(listState, coroutineScope, leadTimeMs) {
        LyricScrollState(
            listState = listState,
            coroutineScope = coroutineScope,
            leadTimeMs = leadTimeMs
        )
    }

    // Keep state synchronized with latest lyrics & playback position
    state.lines = parsedLyrics.lines
    state.isSynced = parsedLyrics.isSynced
    state.positionMs = positionMs

    // Detect manual drag gestures so auto-scroll never fights the user
    val isDragged by listState.interactionSource.collectIsDraggedAsState()
    LaunchedEffect(isDragged) {
        state.onUserDragStateChanged(isDragged)
    }

    // Reset scroll position cleanly when switching tracks/lyrics
    LaunchedEffect(parsedLyrics.lines) {
        state.isUserScrolling = false
        if (parsedLyrics.lines.isNotEmpty()) {
            state.scrollToActiveLine(force = true)
        }
    }

    // Automatically glide to active line whenever it advances
    LaunchedEffect(state.activeLineIndex, state.isSynced, state.viewportHeightPx) {
        if (state.isSynced && state.activeLineIndex >= 0 && !state.isUserScrolling) {
            state.scrollToActiveLine()
        }
    }

    return state
}
