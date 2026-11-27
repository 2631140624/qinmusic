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

    private val playerListener = object : Player.Listener {
        override fun onIsPlayingChanged(isPlaying: Boolean) {
            _playerState.update { it.copy(isPlaying = isPlaying, playbackError = null) }
            if (isPlaying) startPositionTicker() else stopPositionTicker()
        }

        override fun onPlaybackStateChanged(playbackState: Int) {
            val controller = mediaController
            val buffering = playbackState == Player.STATE_BUFFERING
            val duration = controller?.duration?.takeIf { it > 0L }
                ?: _playerState.value.currentTrack?.durationMs ?: 0L
            _playerState.update {
                it.copy(
                    isBuffering = buffering,
                    durationMs = duration,
                    positionMs = controller?.currentPosition?.coerceAtLeast(0L) ?: it.positionMs
                )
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

            _playerState.update { state ->
                val track = state.queue.getOrNull(newIndex)
                state.copy(
                    currentIndex = newIndex,
                    positionMs = 0L,
                    durationMs = controller.duration.takeIf { it > 0L } ?: track?.durationMs ?: 0L,
                    playbackError = null
                )
            }
            _playerState.value.queue.getOrNull(newIndex)?.let { track ->
                scope.launch { repository.recordPlay(track) }
            }
        }

        override fun onPlayerError(error: PlaybackException) {
            val trackTitle = _playerState.value.currentTrack?.title ?: "当前曲目"
            _playerState.update {
                it.copy(
                    isPlaying = false,
                    isBuffering = false,
                    playbackError = "无法播放「$trackTitle」：${error.localizedMessage ?: "音源暂不可用"}"
                )
            }
        }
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
            val resolvedTracks = tracks.map { track ->
                val stored = repository.getStoredTrack(track.id)
                if (stored != null && !stored.cachedFilePath.isNullOrBlank()) {
                    track.copy(
                        cachedFilePath = stored.cachedFilePath,
                        isFavorite = stored.isFavorite,
                        lyricsText = stored.lyricsText ?: track.lyricsText
                    )
                } else if (stored != null) {
                    track.copy(
                        isFavorite = stored.isFavorite,
                        lyricsText = stored.lyricsText ?: track.lyricsText
                    )
                } else {
                    track
                }
            }

            val action = {
                val controller = mediaController
                if (controller != null) {
                    controller.volume = 1f
                    val items = resolvedTracks.map { it.toMediaItem() }
                    _playerState.update {
                        it.copy(
                            queue = resolvedTracks,
                            currentIndex = safeIndex,
                            positionMs = 0L,
                            durationMs = resolvedTracks[safeIndex].durationMs,
                            isBuffering = true,
                            playbackError = null
                        )
                    }
                    controller.setMediaItems(items, safeIndex, 0L)
                    controller.prepare()
                    controller.play()
                    scope.launch { repository.recordPlay(resolvedTracks[safeIndex]) }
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
        if (index !in _playerState.value.queue.indices) return
        controller.seekTo(index, 0L)
        controller.play()
        _playerState.update { it.copy(currentIndex = index, playbackError = null) }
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
        _playerState.update {
            it.copy(
                queue = emptyList(),
                currentIndex = -1,
                isPlaying = false,
                isBuffering = false,
                positionMs = 0L,
                durationMs = 0L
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
            state.copy(
                queue = state.queue.map { if (it.id == updated.id) updated else it }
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
                if (controller != null && controller.isPlaying) {
                    val pos = controller.currentPosition.coerceAtLeast(0L)
                    val dur = controller.duration.takeIf { it > 0L }
                        ?: _playerState.value.currentTrack?.durationMs ?: 0L
                    _playerState.update { it.copy(positionMs = pos, durationMs = dur) }
                }
                delay(200L)
            }
        }
    }

    private fun stopPositionTicker() {
        positionTickerJob?.cancel()
        positionTickerJob = null
    }

    private suspend fun resolveTrack(track: TrackEntity): TrackEntity {
        val stored = repository.getStoredTrack(track.id) ?: return track
        return track.copy(
            cachedFilePath = stored.cachedFilePath,
            isFavorite = stored.isFavorite,
            lyricsText = stored.lyricsText ?: track.lyricsText
        )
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
