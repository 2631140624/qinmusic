package com.example.player

import android.content.ComponentName
import android.content.Context
import android.net.Uri
import androidx.core.content.ContextCompat
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.example.data.model.TrackEntity
import com.example.data.repository.MusicRepository
import com.example.widget.MusicWidgetUpdater
import com.google.common.util.concurrent.ListenableFuture
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

enum class RepeatModeOption(val playerRepeatMode: Int, val label: String) {
    OFF(Player.REPEAT_MODE_OFF, "列表顺序"),
    ALL(Player.REPEAT_MODE_ALL, "列表循环"),
    ONE(Player.REPEAT_MODE_ONE, "单曲循环");

    fun next(): RepeatModeOption = when (this) {
        OFF -> ALL
        ALL -> ONE
        ONE -> OFF
    }

    companion object {
        fun fromOrdinal(ordinal: Int): RepeatModeOption =
            entries.getOrElse(ordinal) { OFF }
    }
}

data class PlayerState(
    val queue: List<TrackEntity> = emptyList(),
    val currentIndex: Int = -1,
    val isPlaying: Boolean = false,
    val isBuffering: Boolean = false,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val bufferedPositionMs: Long = 0L,
    val bufferedFraction: Float = 0f,
    val bufferedSegments: List<Pair<Float, Float>> = emptyList(),
    val repeatMode: RepeatModeOption = RepeatModeOption.OFF,
    val shuffleEnabled: Boolean = false,
    val sleepTimerRemainingSec: Int? = null,
    val sleepAfterCurrentTrack: Boolean = false,
    val playbackError: String? = null
) {
    val currentTrack: TrackEntity?
        get() = queue.getOrNull(currentIndex)
}

class PlaybackManager(
    private val context: Context,
    private val repository: MusicRepository,
    val equalizerController: EqualizerController
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private var controllerFuture: ListenableFuture<MediaController>? = null
    private var mediaController: MediaController? = null

    private val _playerState = MutableStateFlow(PlayerState())
    val playerState: StateFlow<PlayerState> = _playerState.asStateFlow()

    private var pendingPlayAction: (() -> Unit)? = null
    private var positionTickerJob: Job? = null
    private var sleepTimerJob: Job? = null
    private var lastSeekAnchorFraction: Float = 0f
    private val recoveryAttemptedTrackIds = HashSet<String>()
    private var activeRecoveryJob: Job? = null

    private val playerListener = object : Player.Listener {
        override fun onIsPlayingChanged(isPlaying: Boolean) {
            _playerState.update { it.copy(isPlaying = isPlaying, playbackError = null) }
            if (isPlaying || mediaController?.isLoading == true) {
                startPositionTicker()
            } else {
                stopPositionTicker()
            }
        }

        override fun onIsLoadingChanged(isLoading: Boolean) {
            mediaController?.let { syncBufferAndPosition(it) }
            if (isLoading || mediaController?.isPlaying == true) {
                startPositionTicker()
            } else {
                stopPositionTicker()
            }
        }

        override fun onPlaybackStateChanged(playbackState: Int) {
            val controller = mediaController
            val buffering = playbackState == Player.STATE_BUFFERING
            _playerState.update { it.copy(isBuffering = buffering) }
            if (controller != null) {
                syncBufferAndPosition(controller)
                if (buffering || controller.isPlaying || controller.isLoading) {
                    startPositionTicker()
                } else if (playbackState == Player.STATE_IDLE || playbackState == Player.STATE_ENDED) {
                    stopPositionTicker()
                }
            }
        }

        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            val controller = mediaController ?: return
            val newIndex = controller.currentMediaItemIndex

            if (_playerState.value.sleepAfterCurrentTrack &&
                reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO
            ) {
                controller.pause()
                _playerState.update {
                    it.copy(
                        currentIndex = newIndex,
                        sleepAfterCurrentTrack = false,
                        isPlaying = false
                    )
                }
                return
            }

            activeRecoveryJob?.cancel()
            lastSeekAnchorFraction = 0f
            _playerState.update { state ->
                val track = state.queue.getOrNull(newIndex)
                val dur = controller.duration.takeIf { it > 0L } ?: track?.durationMs ?: 0L
                val offlineReady = track != null && (track.isLocalFile || track.isCachedOffline)
                state.copy(
                    currentIndex = newIndex,
                    positionMs = 0L,
                    durationMs = dur,
                    bufferedPositionMs = if (offlineReady) dur else 0L,
                    bufferedFraction = if (offlineReady) 1f else 0f,
                    bufferedSegments = if (offlineReady) listOf(0f to 1f) else emptyList(),
                    playbackError = null
                )
            }
            _playerState.value.queue.getOrNull(newIndex)?.let { track ->
                scope.launch {
                    repository.recordPlay(track)
                    if (track.playableUri.startsWith("qingyin-proxy://")) {
                        resolveAndHotSwapAt(newIndex)
                    }
                    // Pre-resolve the next track in background for gapless playback
                    preResolveIndexIfProxy(newIndex + 1)
                }
            }
        }

        override fun onPlayerError(error: PlaybackException) {
            val state = _playerState.value
            val failedIndex = state.currentIndex
            val failedTrack = state.currentTrack
            val controller = mediaController

            // Attempt one automatic failover (cross-node / cross-source / alternate mirror)
            // for online tracks before surfacing an error to the user.
            if (controller != null &&
                failedTrack != null &&
                !failedTrack.isLocalFile &&
                !failedTrack.isCachedOffline &&
                failedIndex in state.queue.indices &&
                recoveryAttemptedTrackIds.add(failedTrack.id)
            ) {
                activeRecoveryJob?.cancel()
                _playerState.update { it.copy(isBuffering = true, playbackError = null) }
                activeRecoveryJob = scope.launch {
                    val fallbackUrl = repository.resolveFallbackPlayableUrl(
                        track = failedTrack,
                        failedUrl = failedTrack.streamUrl
                    )
                    val latestState = _playerState.value
                    val stillCurrent = latestState.currentIndex == failedIndex &&
                        latestState.queue.getOrNull(failedIndex)?.id == failedTrack.id
                    if (!fallbackUrl.isNullOrBlank() && stillCurrent) {
                        val recovered = failedTrack.copy(streamUrl = fallbackUrl)
                        val updatedQueue = latestState.queue.toMutableList()
                        updatedQueue[failedIndex] = recovered
                        _playerState.update { it.copy(queue = updatedQueue, isBuffering = true, playbackError = null) }
                        controller.replaceMediaItem(failedIndex, recovered.toMediaItem())
                        controller.seekTo(failedIndex, 0L)
                        controller.prepare()
                        controller.play()
                    } else if (stillCurrent) {
                        _playerState.update {
                            it.copy(
                                isPlaying = false,
                                isBuffering = false,
                                playbackError = formatPlaybackError(failedTrack.title, error)
                            )
                        }
                    }
                }
                return
            }

            val trackTitle = failedTrack?.title ?: "当前曲目"
            _playerState.update {
                it.copy(
                    isPlaying = false,
                    isBuffering = false,
                    playbackError = formatPlaybackError(trackTitle, error)
                )
            }
        }
    }

    private fun formatPlaybackError(trackTitle: String, error: PlaybackException): String {
        val reason = when (error.errorCode) {
            PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED,
            PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT -> "网络连接超时，请检查网络或切换音源"
            PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS -> "音源链接已失效或受版权/防盗链限制"
            PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED,
            PlaybackException.ERROR_CODE_PARSING_CONTAINER_MALFORMED -> "当前音频流格式不受支持"
            else -> error.localizedMessage ?: "当前音源节点暂不可用"
        }
        return "无法播放「$trackTitle」：$reason"
    }

    init {
        connectToService()
        scope.launch {
            AudioSessionHolder.audioSessionId.collect { sessionId ->
                if (sessionId > 0) {
                    equalizerController.attachToAudioSession(sessionId)
                }
            }
        }
        scope.launch {
            repository.preferencesFlow.collect { prefs ->
                equalizerController.hydrateFromPreferences(
                    enabled = prefs.eqEnabled,
                    presetIndex = prefs.eqPresetIndex,
                    customBands = prefs.eqCustomBands
                )
                val repeat = RepeatModeOption.fromOrdinal(prefs.repeatMode)
                _playerState.update {
                    it.copy(repeatMode = repeat, shuffleEnabled = prefs.shuffleEnabled)
                }
                mediaController?.repeatMode = repeat.playerRepeatMode
                mediaController?.shuffleModeEnabled = prefs.shuffleEnabled
            }
        }
        scope.launch {
            _playerState.collect { state ->
                MusicWidgetUpdater.syncFromPlayerState(context, state)
            }
        }
    }

    private fun connectToService() {
        val token = SessionToken(context, ComponentName(context, QingYinPlaybackService::class.java))
        val future = MediaController.Builder(context, token).buildAsync()
        controllerFuture = future
        future.addListener(
            {
                runCatching { future.get() }.onSuccess { controller ->
                    mediaController = controller
                    controller.addListener(playerListener)
                    controller.repeatMode = _playerState.value.repeatMode.playerRepeatMode
                    controller.shuffleModeEnabled = _playerState.value.shuffleEnabled
                    pendingPlayAction?.invoke()
                    pendingPlayAction = null
                }
            },
            ContextCompat.getMainExecutor(context)
        )
    }

    fun playQueue(tracks: List<TrackEntity>, startIndex: Int = 0) {
        if (tracks.isEmpty()) return
        val safeIndex = startIndex.coerceIn(0, tracks.lastIndex)

        scope.launch {
            activeRecoveryJob?.cancel()
            recoveryAttemptedTrackIds.clear()
            _playerState.update { it.copy(isBuffering = true, playbackError = null) }
            val resolvedTracks = tracks.mapIndexed { idx, track ->
                val merged = mergeStoredFlags(track)
                if (idx == safeIndex && merged.playableUri.startsWith("qingyin-proxy://")) {
                    val freshUrl = repository.resolvePlayableUrl(merged)
                    if (freshUrl.isNullOrBlank()) {
                        _playerState.update {
                            it.copy(
                                isBuffering = false,
                                playbackError = "无法解析「${merged.title}」的播放直链，请在音源设置中切换代理或检查网络"
                            )
                        }
                        return@launch
                    }
                    merged.copy(streamUrl = freshUrl)
                } else {
                    merged
                }
            }

            val action = {
                val controller = mediaController
                if (controller != null) {
                    controller.volume = 1f
                    val items = resolvedTracks.map { it.toMediaItem() }
                    val targetTrack = resolvedTracks[safeIndex]
                    val offlineReady = targetTrack.isLocalFile || targetTrack.isCachedOffline
                    lastSeekAnchorFraction = 0f
                    _playerState.update {
                        it.copy(
                            queue = resolvedTracks,
                            currentIndex = safeIndex,
                            positionMs = 0L,
                            durationMs = targetTrack.durationMs,
                            bufferedPositionMs = if (offlineReady) targetTrack.durationMs else 0L,
                            bufferedFraction = if (offlineReady) 1f else 0f,
                            bufferedSegments = if (offlineReady) listOf(0f to 1f) else emptyList(),
                            isBuffering = !offlineReady,
                            playbackError = null
                        )
                    }
                    controller.setMediaItems(items, safeIndex, 0L)
                    controller.prepare()
                    controller.play()
                    scope.launch {
                        repository.recordPlay(resolvedTracks[safeIndex])
                        preResolveIndexIfProxy(safeIndex + 1)
                    }
                }
            }

            if (mediaController != null) {
                action()
            } else {
                pendingPlayAction = action
                if (controllerFuture == null) connectToService()
            }
        }
    }

    fun playNext(track: TrackEntity) {
        val controller = mediaController
        val currentQueue = _playerState.value.queue
        if (controller == null || currentQueue.isEmpty()) {
            playQueue(listOf(track), 0)
            return
        }
        scope.launch {
            val resolved = resolveTrack(track)
            val insertIndex = (_playerState.value.currentIndex + 1).coerceIn(0, currentQueue.size)
            val updatedQueue = currentQueue.toMutableList().apply { add(insertIndex, resolved) }
            controller.addMediaItem(insertIndex, resolved.toMediaItem())
            _playerState.update { it.copy(queue = updatedQueue) }
        }
    }

    fun addToQueue(track: TrackEntity) {
        val controller = mediaController
        val currentQueue = _playerState.value.queue
        if (controller == null || currentQueue.isEmpty()) {
            playQueue(listOf(track), 0)
            return
        }
        scope.launch {
            val resolved = resolveTrack(track)
            val updatedQueue = currentQueue + resolved
            controller.addMediaItem(resolved.toMediaItem())
            _playerState.update { it.copy(queue = updatedQueue) }
        }
    }

    fun playAtQueueIndex(index: Int) {
        val controller = mediaController ?: return
        val track = _playerState.value.queue.getOrNull(index) ?: return
        activeRecoveryJob?.cancel()
        recoveryAttemptedTrackIds.remove(track.id)
        if (track.playableUri.startsWith("qingyin-proxy://")) {
            scope.launch {
                _playerState.update { it.copy(isBuffering = true, playbackError = null) }
                val ok = resolveAndHotSwapAt(index)
                if (ok) {
                    controller.seekTo(index, 0L)
                    controller.play()
                    _playerState.update { it.copy(currentIndex = index, playbackError = null) }
                    preResolveIndexIfProxy(index + 1)
                }
            }
        } else {
            controller.seekTo(index, 0L)
            controller.play()
            _playerState.update { it.copy(currentIndex = index, playbackError = null) }
            scope.launch { preResolveIndexIfProxy(index + 1) }
        }
    }

    fun moveQueueItem(fromIndex: Int, toIndex: Int) {
        val currentQueue = _playerState.value.queue
        if (fromIndex !in currentQueue.indices || toIndex !in currentQueue.indices || fromIndex == toIndex) return

        val mutable = currentQueue.toMutableList()
        val moved = mutable.removeAt(fromIndex)
        mutable.add(toIndex, moved)

        val currentIdx = _playerState.value.currentIndex
        val newCurrentIdx = when {
            currentIdx == fromIndex -> toIndex
            fromIndex < currentIdx && toIndex >= currentIdx -> currentIdx - 1
            fromIndex > currentIdx && toIndex <= currentIdx -> currentIdx + 1
            else -> currentIdx
        }

        mediaController?.moveMediaItem(fromIndex, toIndex)
        _playerState.update { it.copy(queue = mutable, currentIndex = newCurrentIdx) }
    }

    fun removeQueueItem(index: Int) {
        val currentQueue = _playerState.value.queue
        if (index !in currentQueue.indices) return
        val mutable = currentQueue.toMutableList().apply { removeAt(index) }
        mediaController?.removeMediaItem(index)
        val newIndex = when {
            mutable.isEmpty() -> -1
            index < _playerState.value.currentIndex -> _playerState.value.currentIndex - 1
            index == _playerState.value.currentIndex -> index.coerceAtMost(mutable.lastIndex)
            else -> _playerState.value.currentIndex
        }
        _playerState.update {
            it.copy(
                queue = mutable,
                currentIndex = newIndex,
                isPlaying = if (mutable.isEmpty()) false else it.isPlaying
            )
        }
    }

    fun clearQueue() {
        mediaController?.clearMediaItems()
        mediaController?.stop()
        lastSeekAnchorFraction = 0f
        _playerState.update {
            it.copy(
                queue = emptyList(),
                currentIndex = -1,
                isPlaying = false,
                isBuffering = false,
                positionMs = 0L,
                durationMs = 0L,
                bufferedPositionMs = 0L,
                bufferedFraction = 0f,
                bufferedSegments = emptyList()
            )
        }
    }

    fun togglePlayPause() {
        val controller = mediaController ?: return
        if (controller.isPlaying) {
            controller.pause()
        } else {
            controller.volume = 1f
            if (controller.playbackState == Player.STATE_IDLE && _playerState.value.queue.isNotEmpty()) {
                controller.prepare()
            }
            controller.play()
        }
    }

    fun skipNext() {
        val controller = mediaController ?: return
        if (controller.hasNextMediaItem()) {
            controller.seekToNextMediaItem()
            controller.play()
        } else if (_playerState.value.queue.isNotEmpty()) {
            controller.seekTo(0, 0L)
            controller.play()
        }
    }

    fun skipPrevious() {
        val controller = mediaController ?: return
        if (controller.currentPosition > 3500L) {
            controller.seekTo(0L)
        } else if (controller.hasPreviousMediaItem()) {
            controller.seekToPreviousMediaItem()
            controller.play()
        } else {
            controller.seekTo(0L)
        }
    }

    fun seekTo(positionMs: Long) {
        val controller = mediaController ?: return
        val target = positionMs.coerceAtLeast(0L)
        val dur = _playerState.value.durationMs.coerceAtLeast(1L)
        lastSeekAnchorFraction = (target.toFloat() / dur.toFloat()).coerceIn(0f, 1f)
        controller.seekTo(target)
        _playerState.update { it.copy(positionMs = target) }
    }

    fun cycleRepeatMode() {
        val next = _playerState.value.repeatMode.next()
        mediaController?.repeatMode = next.playerRepeatMode
        _playerState.update { it.copy(repeatMode = next) }
        scope.launch { repository.saveRepeatMode(next.ordinal) }
    }

    fun toggleShuffle() {
        val next = !_playerState.value.shuffleEnabled
        mediaController?.shuffleModeEnabled = next
        _playerState.update { it.copy(shuffleEnabled = next) }
        scope.launch { repository.saveShuffleEnabled(next) }
    }

    fun updateTrackInQueue(updated: TrackEntity) {
        _playerState.update { state ->
            val updatedQueue = state.queue.map { if (it.id == updated.id) updated else it }
            val isCurrent = state.currentTrack?.id == updated.id
            val offlineReady = isCurrent && (updated.isLocalFile || updated.isCachedOffline)
            state.copy(
                queue = updatedQueue,
                bufferedPositionMs = if (offlineReady) state.durationMs else state.bufferedPositionMs,
                bufferedFraction = if (offlineReady) 1f else state.bufferedFraction,
                bufferedSegments = if (offlineReady) listOf(0f to 1f) else state.bufferedSegments
            )
        }
    }

    fun clearCachedPathsInQueue(trackIds: Set<String>) {
        if (trackIds.isEmpty()) return
        _playerState.update { state ->
            val updatedQueue = state.queue.map { track ->
                if (track.id in trackIds && track.cachedFilePath != null) {
                    track.copy(cachedFilePath = null)
                } else {
                    track
                }
            }
            state.copy(queue = updatedQueue)
        }
    }

    fun clearAllCachedPathsInQueue() {
        _playerState.update { state ->
            state.copy(
                queue = state.queue.map { track ->
                    if (track.cachedFilePath != null) track.copy(cachedFilePath = null) else track
                }
            )
        }
    }

    fun clearError() {
        _playerState.update { it.copy(playbackError = null) }
    }

    // --- Sleep Timer ---
    fun startSleepTimerMinutes(minutes: Int) {
        sleepTimerJob?.cancel()
        if (minutes <= 0) {
            cancelSleepTimer()
            return
        }
        val totalSeconds = minutes * 60
        _playerState.update {
            it.copy(sleepTimerRemainingSec = totalSeconds, sleepAfterCurrentTrack = false)
        }
        sleepTimerJob = scope.launch {
            var remaining = totalSeconds
            while (remaining > 0 && isActive) {
                delay(1000L)
                remaining -= 1
                _playerState.update { it.copy(sleepTimerRemainingSec = remaining) }
                // Gentle 3-second fade-out before pausing
                if (remaining in 1..3) {
                    mediaController?.volume = remaining / 3f
                }
            }
            if (isActive) {
                mediaController?.pause()
                mediaController?.volume = 1f
                _playerState.update { it.copy(sleepTimerRemainingSec = null) }
            }
        }
    }

    fun setSleepAfterCurrentTrack() {
        sleepTimerJob?.cancel()
        _playerState.update {
            it.copy(sleepTimerRemainingSec = null, sleepAfterCurrentTrack = true)
        }
    }

    fun cancelSleepTimer() {
        sleepTimerJob?.cancel()
        mediaController?.volume = 1f
        _playerState.update {
            it.copy(sleepTimerRemainingSec = null, sleepAfterCurrentTrack = false)
        }
    }

    private fun startPositionTicker() {
        if (positionTickerJob?.isActive == true) return
        positionTickerJob = scope.launch {
            while (isActive) {
                val controller = mediaController
                if (controller != null &&
                    (controller.isPlaying || controller.isLoading || controller.playbackState == Player.STATE_BUFFERING)
                ) {
                    syncBufferAndPosition(controller)
                    delay(if (controller.isPlaying) 200L else 400L)
                } else {
                    break
                }
            }
            positionTickerJob = null
        }
    }

    private fun stopPositionTicker() {
        positionTickerJob?.cancel()
        positionTickerJob = null
    }

    private fun syncBufferAndPosition(controller: MediaController) {
        val currentState = _playerState.value
        val track = currentState.currentTrack
        val pos = controller.currentPosition.coerceAtLeast(0L)
        val dur = controller.duration.takeIf { it > 0L } ?: track?.durationMs ?: 0L

        if (track != null && (track.isLocalFile || track.isCachedOffline)) {
            _playerState.update {
                it.copy(
                    positionMs = pos,
                    durationMs = dur,
                    bufferedPositionMs = dur,
                    bufferedFraction = 1f,
                    bufferedSegments = listOf(0f to 1f)
                )
            }
            return
        }

        val rawBufferedMs = controller.bufferedPosition.coerceAtLeast(pos)
        val clampedBufferedMs = if (dur > 0L) rawBufferedMs.coerceAtMost(dur) else rawBufferedMs
        val bufferedFrac = when {
            dur > 0L -> (clampedBufferedMs.toFloat() / dur.toFloat()).coerceIn(0f, 1f)
            else -> (controller.bufferedPercentage.coerceIn(0, 100) / 100f)
        }
        val posFrac = if (dur > 0L) (pos.toFloat() / dur.toFloat()).coerceIn(0f, 1f) else 0f
        val segStart = minOf(lastSeekAnchorFraction, posFrac).coerceIn(0f, bufferedFrac)
        val mergedSegments = mergeBufferedSegments(currentState.bufferedSegments, segStart, bufferedFrac)

        _playerState.update {
            it.copy(
                positionMs = pos,
                durationMs = dur,
                bufferedPositionMs = clampedBufferedMs,
                bufferedFraction = bufferedFrac,
                bufferedSegments = mergedSegments
            )
        }
    }

    private fun mergeBufferedSegments(
        existing: List<Pair<Float, Float>>,
        start: Float,
        end: Float
    ): List<Pair<Float, Float>> {
        val s = start.coerceIn(0f, 1f)
        val e = end.coerceIn(0f, 1f)
        if (e - s < 0.002f) return existing

        val sorted = (existing + (s to e)).sortedBy { it.first }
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

    private suspend fun mergeStoredFlags(track: TrackEntity): TrackEntity {
        val stored = repository.getStoredTrack(track.id) ?: return track
        return track.copy(
            cachedFilePath = stored.cachedFilePath,
            isFavorite = stored.isFavorite,
            lyricsText = stored.lyricsText ?: track.lyricsText
        )
    }

    private suspend fun resolveTrack(track: TrackEntity): TrackEntity {
        val merged = mergeStoredFlags(track)
        if (!merged.playableUri.startsWith("qingyin-proxy://")) return merged
        val freshUrl = repository.resolvePlayableUrl(merged)
        return if (!freshUrl.isNullOrBlank()) merged.copy(streamUrl = freshUrl) else merged
    }

    private suspend fun resolveAndHotSwapAt(index: Int): Boolean {
        val controller = mediaController ?: return false
        val track = _playerState.value.queue.getOrNull(index) ?: return false
        if (!track.playableUri.startsWith("qingyin-proxy://")) return true
        val freshUrl = repository.resolvePlayableUrl(track)
        if (freshUrl.isNullOrBlank()) {
            _playerState.update {
                it.copy(
                    isBuffering = false,
                    playbackError = "无法解析「${track.title}」的播放直链，请在音源设置中切换代理"
                )
            }
            return false
        }
        val updated = track.copy(streamUrl = freshUrl)
        val mutable = _playerState.value.queue.toMutableList()
        if (index in mutable.indices) {
            mutable[index] = updated
            controller.replaceMediaItem(index, updated.toMediaItem())
            _playerState.update { it.copy(queue = mutable) }
        }
        return true
    }

    private suspend fun preResolveIndexIfProxy(index: Int) {
        val track = _playerState.value.queue.getOrNull(index) ?: return
        if (!track.playableUri.startsWith("qingyin-proxy://")) return
        val freshUrl = repository.resolvePlayableUrl(track) ?: return
        val updated = track.copy(streamUrl = freshUrl)
        val controller = mediaController ?: return
        val mutable = _playerState.value.queue.toMutableList()
        if (index in mutable.indices && mutable[index].id == track.id) {
            mutable[index] = updated
            controller.replaceMediaItem(index, updated.toMediaItem())
            _playerState.update { it.copy(queue = mutable) }
        }
    }

    private fun TrackEntity.toMediaItem(): MediaItem {
        val metadataBuilder = MediaMetadata.Builder()
            .setTitle(title)
            .setArtist(artist)
            .setAlbumTitle(album)
        artworkUrl?.takeIf { it.isNotBlank() }?.let {
            runCatching { metadataBuilder.setArtworkUri(Uri.parse(it)) }
        }
        return MediaItem.Builder()
            .setMediaId(id)
            .setUri(playableUri)
            .setMediaMetadata(metadataBuilder.build())
            .build()
    }
}
