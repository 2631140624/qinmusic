package com.example.viewmodel

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.data.local.CacheStorageStats
import com.example.data.local.formatStorageSize
import com.example.data.model.PlaylistEntity
import com.example.data.model.PlaylistWithCount
import com.example.data.model.TrackEntity
import com.example.data.repository.MusicRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class LibraryViewModel(
    private val repository: MusicRepository
) : ViewModel() {

    val libraryTracks: StateFlow<List<TrackEntity>> = repository.libraryTracks.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = emptyList()
    )

    val localTracks: StateFlow<List<TrackEntity>> = repository.localTracks.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = emptyList()
    )

    val cachedTracks: StateFlow<List<TrackEntity>> = repository.cachedTracks.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = emptyList()
    )

    val favoriteTracks: StateFlow<List<TrackEntity>> = repository.favoriteTracks.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = emptyList()
    )

    val recentlyPlayedTracks: StateFlow<List<TrackEntity>> = repository.recentlyPlayedTracks.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = emptyList()
    )

    val playlists: StateFlow<List<PlaylistWithCount>> = repository.playlistsWithCount.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = emptyList()
    )

    val cacheStorageStats: StateFlow<CacheStorageStats> = repository.cacheStorageStats

    private val _isImporting = MutableStateFlow(false)
    val isImporting: StateFlow<Boolean> = _isImporting.asStateFlow()

    private val _message = MutableSharedFlow<String>(extraBufferCapacity = 4)
    val message: SharedFlow<String> = _message.asSharedFlow()

    init {
        viewModelScope.launch {
            repository.cachedTracks.collect {
                repository.refreshCacheStorageStats()
            }
        }
    }

    fun observePlaylist(playlistId: Long): Flow<PlaylistEntity?> = repository.observePlaylist(playlistId)
    fun observePlaylistTracks(playlistId: Long): Flow<List<TrackEntity>> = repository.observePlaylistTracks(playlistId)

    fun importAudioFiles(uris: List<Uri>) {
        if (uris.isEmpty()) return
        viewModelScope.launch {
            _isImporting.value = true
            val count = runCatching { repository.importLocalAudioFiles(uris) }.getOrDefault(0)
            _isImporting.value = false
            _message.tryEmit(if (count > 0) "已导入 $count 首本地音频" else "未检测到可导入的音频文件")
        }
    }

    fun importAudioFolder(treeUri: Uri) {
        viewModelScope.launch {
            _isImporting.value = true
            val count = runCatching { repository.importLocalAudioFolder(treeUri) }.getOrDefault(0)
            _isImporting.value = false
            _message.tryEmit(if (count > 0) "已从文件夹扫描导入 $count 首音频" else "该文件夹中未找到支持的音频文件")
        }
    }

    fun createPlaylist(
        name: String,
        description: String,
        pickedCoverUri: Uri?,
        initialTrack: TrackEntity? = null
    ) {
        val clean = name.trim()
        if (clean.isEmpty()) return
        viewModelScope.launch {
            val savedCover = pickedCoverUri?.let { repository.persistCoverImage(it) }
            val newId = repository.createPlaylist(clean, description, savedCover)
            if (initialTrack != null) {
                repository.addTrackToPlaylist(newId, initialTrack)
                _message.tryEmit("已创建歌单「$clean」并添加「${initialTrack.title}」")
            } else {
                _message.tryEmit("歌单「$clean」已创建")
            }
        }
    }

    fun updatePlaylist(playlist: PlaylistEntity, newName: String, newDescription: String, newCoverUri: Uri?) {
        val clean = newName.trim()
        if (clean.isEmpty()) return
        viewModelScope.launch {
            val savedCover = if (newCoverUri != null) {
                repository.persistCoverImage(newCoverUri) ?: playlist.coverUri
            } else {
                playlist.coverUri
            }
            repository.updatePlaylist(
                playlist.copy(
                    name = clean,
                    description = newDescription.trim(),
                    coverUri = savedCover
                )
            )
            _message.tryEmit("歌单已更新")
        }
    }

    fun deletePlaylist(playlistId: Long, name: String) {
        viewModelScope.launch {
            repository.deletePlaylist(playlistId)
            _message.tryEmit("已删除歌单「$name」")
        }
    }

    fun addTrackToPlaylist(playlistId: Long, playlistName: String, track: TrackEntity) {
        viewModelScope.launch {
            repository.addTrackToPlaylist(playlistId, track)
            _message.tryEmit("已添加到歌单「$playlistName」")
        }
    }

    fun removeTrackFromPlaylist(playlistId: Long, trackId: String) {
        viewModelScope.launch {
            repository.removeTrackFromPlaylist(playlistId, trackId)
            _message.tryEmit("已从歌单移除")
        }
    }

    fun deleteTrackFromLibrary(track: TrackEntity) {
        viewModelScope.launch {
            repository.deleteTrackFromLibrary(track.id)
            _message.tryEmit("已从资料库移除「${track.title}」")
        }
    }

    fun getTotalOfflineCacheSizeLabel(): String {
        val bytes = cacheStorageStats.value.totalCacheBytes
            .takeIf { it > 0L } ?: repository.getTotalOfflineCacheBytes()
        return formatStorageSize(bytes)
    }

    class Factory(
        private val repository: MusicRepository
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return LibraryViewModel(repository) as T
        }
    }
}
