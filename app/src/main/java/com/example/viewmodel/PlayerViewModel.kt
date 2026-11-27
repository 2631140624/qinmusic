package com.example.viewmodel

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.data.model.ParsedLyrics
import com.example.data.model.TrackEntity
import com.example.data.repository.MusicRepository
import com.example.player.EqualizerState
import com.example.player.PlaybackManager
import com.example.player.PlayerState
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class LyricsUiState(
    val trackId: String? = null,
    val isLoading: Boolean = false,
    val parsed: ParsedLyrics = ParsedLyrics()
)

class PlayerViewModel(
    private val repository: MusicRepository,
    val playbackManager: PlaybackManager
) : ViewModel() {

    val playerState: StateFlow<PlayerState> = playbackManager.playerState
    val equalizerState: StateFlow<EqualizerState> = playbackManager.equalizerController.state
    val equalizerPresets = playbackManager.equalizerController.presets

    val favoriteIds: StateFlow<Set<String>> = repository.favoriteTrackIds.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = emptySet()
    )

    val cachedIds: StateFlow<Set<String>> = repository.cachedTrackIds.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = emptySet()
    )

    val downloadProgress: StateFlow<Map<String, Float>> = repository.downloadProgress

    private val _lyricsState = MutableStateFlow(LyricsUiState())
    val lyricsState: StateFlow<LyricsUiState> = _lyricsState.asStateFlow()

    private val _isPlayerExpanded = MutableStateFlow(false)
    val isPlayerExpanded: StateFlow<Boolean> = _isPlayerExpanded.asStateFlow()

    private val _toastMessage = MutableSharedFlow<String>(extraBufferCapacity = 4)
    val toastMessage: SharedFlow<String> = _toastMessage.asSharedFlow()

    init {
        viewModelScope.launch {
            playerState
                .map { it.currentTrack }
                .distinctUntilChanged { old, new -> old?.id == new?.id }
                .collect { track ->
                    if (track == null) {
                        _lyricsState.value = LyricsUiState()
                    } else {
                        fetchLyrics(track, forceRefresh = false)
                    }
                }
        }
    }

    fun expandPlayer() {
        if (playerState.value.currentTrack != null) {
            _isPlayerExpanded.value = true
        }
    }

    fun collapsePlayer() {
        _isPlayerExpanded.value = false
    }

    fun playTracks(tracks: List<TrackEntity>, startIndex: Int = 0) {
        playbackManager.playQueue(tracks, startIndex)
    }

    fun playNext(track: TrackEntity) {
        playbackManager.playNext(track)
        _toastMessage.tryEmit("已将「${track.title}」设为下一首播放")
    }

    fun addToQueue(track: TrackEntity) {
        playbackManager.addToQueue(track)
        _toastMessage.tryEmit("已将「${track.title}」加入待播列表")
    }

    fun toggleFavorite(track: TrackEntity) {
        viewModelScope.launch {
            val nowFav = repository.toggleFavorite(track)
            playbackManager.updateTrackInQueue(track.copy(isFavorite = nowFav))
            _toastMessage.tryEmit(if (nowFav) "已加入喜爱歌曲" else "已取消喜爱")
        }
    }

    fun cacheTrackOffline(track: TrackEntity) {
        viewModelScope.launch {
            val result = repository.cacheTrackOffline(track)
            result.onSuccess { path ->
                playbackManager.updateTrackInQueue(track.copy(cachedFilePath = path))
                _toastMessage.tryEmit("「${track.title}」离线缓存完成")
            }.onFailure { err ->
                _toastMessage.tryEmit(err.message ?: "离线缓存失败")
            }
        }
    }

    fun removeOfflineCache(track: TrackEntity) {
        viewModelScope.launch {
            repository.removeOfflineCache(track.id)
            playbackManager.updateTrackInQueue(track.copy(cachedFilePath = null))
            _toastMessage.tryEmit("已清除「${track.title}」的离线缓存")
        }
    }

    fun fetchLyrics(track: TrackEntity, forceRefresh: Boolean = true) {
        viewModelScope.launch {
            _lyricsState.value = LyricsUiState(trackId = track.id, isLoading = true)
            val parsed = repository.loadLyricsForTrack(track, forceRefresh = forceRefresh)
            _lyricsState.value = LyricsUiState(trackId = track.id, isLoading = false, parsed = parsed)
        }
    }

    fun importLocalLrc(track: TrackEntity, uri: Uri) {
        viewModelScope.launch {
            val parsed = repository.importLocalLrcForTrack(track, uri)
            if (parsed.lines.isNotEmpty()) {
                _lyricsState.value = LyricsUiState(trackId = track.id, isLoading = false, parsed = parsed)
                _toastMessage.tryEmit("已成功导入 LRC 歌词")
            } else {
                _toastMessage.tryEmit("未能解析该歌词文件")
            }
        }
    }

    // Equalizer
    fun setEqualizerEnabled(enabled: Boolean) {
        playbackManager.equalizerController.setEnabled(enabled)
        persistEq()
    }

    fun selectEqualizerPreset(index: Int) {
        playbackManager.equalizerController.selectPreset(index)
        persistEq()
    }

    fun setEqualizerBand(bandIndex: Int, levelMb: Int) {
        playbackManager.equalizerController.setBandLevel(bandIndex, levelMb)
        persistEq()
    }

    private fun persistEq() {
        val state = playbackManager.equalizerController.state.value
        viewModelScope.launch {
            repository.saveEqualizerState(state.enabled, state.selectedPresetIndex, state.bandsMb)
        }
    }

    // Sleep Timer
    fun setSleepTimerMinutes(minutes: Int) {
        playbackManager.startSleepTimerMinutes(minutes)
        _toastMessage.tryEmit("睡眠定时已开启：${minutes} 分钟后停止播放")
    }

    fun setSleepAfterCurrentTrack() {
        playbackManager.setSleepAfterCurrentTrack()
        _toastMessage.tryEmit("将在当前曲目播完后停止播放")
    }

    fun cancelSleepTimer() {
        playbackManager.cancelSleepTimer()
        _toastMessage.tryEmit("已取消睡眠定时")
    }

    class Factory(
        private val repository: MusicRepository,
        private val playbackManager: PlaybackManager
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return PlayerViewModel(repository, playbackManager) as T
        }
    }
}
