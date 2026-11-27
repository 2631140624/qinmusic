package com.example.viewmodel

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.data.local.CacheStorageStats
import com.example.data.local.formatStorageSize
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
    val cacheStorageStats: StateFlow<CacheStorageStats> = repository.cacheStorageStats

    private val _lyricsState = MutableStateFlow(LyricsUiState())
    val lyricsState: StateFlow<LyricsUiState> = _lyricsState.asStateFlow()

    val showLyricsTranslation: StateFlow<Boolean> = repository.preferencesFlow
        .map { it.showLyricsTranslation }
        .distinctUntilChanged()
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = true
        )

    private val _isPlayerExpanded = MutableStateFlow(false)
    val isPlayerExpanded: StateFlow<Boolean> = _isPlayerExpanded.asStateFlow()

    private val _toastMessage = MutableSharedFlow<String>(extraBufferCapacity = 4)
    val toastMessage: SharedFlow<String> = _toastMessage.asSharedFlow()

    init {
        viewModelScope.launch {
            repository.refreshCacheStorageStats()
        }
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
            val result = repository.removeOfflineCache(track.id)
            playbackManager.updateTrackInQueue(track.copy(cachedFilePath = null))
            val freed = if (result.freedBytes > 0L) "（释放 ${formatStorageSize(result.freedBytes)}）" else ""
            _toastMessage.tryEmit("已清除「${track.title}」离线缓存$freed")
        }
    }

    fun removeOfflineCaches(trackIds: Collection<String>) {
        val idSet = trackIds.toSet()
        if (idSet.isEmpty()) return
        viewModelScope.launch {
            val result = repository.removeOfflineCaches(idSet)
            playbackManager.clearCachedPathsInQueue(idSet)
            if (result.clearedCount > 0) {
                _toastMessage.tryEmit(
                    "已批量清除 ${result.clearedCount} 首离线缓存，释放 ${formatStorageSize(result.freedBytes)}"
                )
            } else {
                _toastMessage.tryEmit("所选曲目暂无可清除的离线缓存")
            }
        }
    }

    fun clearAllOfflineCaches() {
        viewModelScope.launch {
            val result = repository.clearAllOfflineCaches()
            playbackManager.clearAllCachedPathsInQueue()
            if (result.clearedCount > 0 || result.freedBytes > 0L) {
                _toastMessage.tryEmit(
                    "已清空全部离线缓存（${result.clearedCount} 首），释放 ${formatStorageSize(result.freedBytes)}"
                )
            } else {
                _toastMessage.tryEmit("当前没有可清理的离线缓存文件")
            }
        }
    }

    fun cleanOrphanCacheFiles() {
        viewModelScope.launch {
            val result = repository.cleanOrphanCacheFiles()
            if (result.clearedCount > 0 || result.freedBytes > 0L) {
                _toastMessage.tryEmit(
                    "已清理 ${result.clearedCount} 个冗余缓存碎片，释放 ${formatStorageSize(result.freedBytes)}"
                )
            } else {
                _toastMessage.tryEmit("未发现冗余缓存碎片")
            }
        }
    }

    fun refreshCacheStorageStats() {
        viewModelScope.launch {
            repository.refreshCacheStorageStats()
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
                _toastMessage.tryEmit(if (parsed.hasTranslation) "已成功导入双语 LRC 歌词" else "已成功导入 LRC 歌词")
            } else {
                _toastMessage.tryEmit("未能解析该歌词文件")
            }
        }
    }

    fun toggleLyricsTranslation() {
        val next = !showLyricsTranslation.value
        viewModelScope.launch {
            repository.saveShowLyricsTranslation(next)
            val state = _lyricsState.value
            if (next && !state.isLoading && state.parsed.lines.isNotEmpty() && !state.parsed.hasTranslation) {
                _toastMessage.tryEmit("已开启显示翻译（当前曲目暂未匹配到双语译文）")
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
