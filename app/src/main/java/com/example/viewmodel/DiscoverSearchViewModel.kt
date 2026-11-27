package com.example.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.data.model.MusicSourceType
import com.example.data.model.SubsonicServerEntity
import com.example.data.model.TrackEntity
import com.example.data.repository.MusicRepository
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

sealed interface TrackFeedUiState {
    data object Loading : TrackFeedUiState
    data class Success(val tracks: List<TrackEntity>) : TrackFeedUiState
    data class Error(val message: String) : TrackFeedUiState
}

enum class SearchScope(val label: String, val sourceType: MusicSourceType?) {
    ALL("全部音源", null),
    CHINESE_CATALOG("华语精选", MusicSourceType.CHINESE_CATALOG),
    CHINESE_RADIO("华语电台", MusicSourceType.CHINESE_RADIO),
    CHINESE_ARCHIVE("民乐档案", MusicSourceType.CHINESE_ARCHIVE),
    LOCAL("本地", MusicSourceType.LOCAL),
    AUDIUS("Audius", MusicSourceType.AUDIUS),
    ARCHIVE("Archive", MusicSourceType.INTERNET_ARCHIVE),
    RADIO("全球电台", MusicSourceType.RADIO_BROWSER),
    SUBSONIC("自建源", MusicSourceType.OPENSUBSONIC)
}

data class DiscoverUiState(
    val activeSource: MusicSourceType = MusicSourceType.CHINESE_CATALOG,
    val genres: List<String> = emptyList(),
    val selectedGenre: String = "",
    val feedState: TrackFeedUiState = TrackFeedUiState.Loading
)

data class SearchUiState(
    val query: String = "",
    val scope: SearchScope = SearchScope.ALL,
    val isSearching: Boolean = false,
    val hasSearched: Boolean = false,
    val results: List<TrackEntity> = emptyList(),
    val error: String? = null
)

class DiscoverSearchViewModel(
    private val repository: MusicRepository
) : ViewModel() {

    private val _discoverState = MutableStateFlow(DiscoverUiState())
    val discoverState: StateFlow<DiscoverUiState> = _discoverState.asStateFlow()

    private val _searchState = MutableStateFlow(SearchUiState())
    val searchState: StateFlow<SearchUiState> = _searchState.asStateFlow()

    val subsonicServers: StateFlow<List<SubsonicServerEntity>> = repository.subsonicServers.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = emptyList()
    )

    private val _serverTestStatus = MutableStateFlow<String?>(null)
    val serverTestStatus: StateFlow<String?> = _serverTestStatus.asStateFlow()

    private val _message = MutableSharedFlow<String>(extraBufferCapacity = 4)
    val message: SharedFlow<String> = _message.asSharedFlow()

    private var discoverJob: Job? = null
    private var searchJob: Job? = null

    init {
        viewModelScope.launch {
            val savedSource = repository.preferencesFlow.first().activeSource
            val validSource = if (savedSource == MusicSourceType.LOCAL) {
                MusicSourceType.CHINESE_CATALOG
            } else {
                savedSource
            }
            selectSource(validSource, persist = false)
        }
    }

    fun selectSource(source: MusicSourceType, persist: Boolean = true) {
        val genres = repository.getGenresForSource(source)
        val firstGenre = genres.firstOrNull().orEmpty()
        _discoverState.value = DiscoverUiState(
            activeSource = source,
            genres = genres,
            selectedGenre = firstGenre,
            feedState = TrackFeedUiState.Loading
        )
        if (persist) {
            viewModelScope.launch { repository.setActiveSource(source) }
        }
        loadDiscoverFeed(source, firstGenre)
    }

    fun selectGenre(genre: String) {
        val current = _discoverState.value
        if (current.selectedGenre == genre && current.feedState is TrackFeedUiState.Success) return
        _discoverState.update { it.copy(selectedGenre = genre, feedState = TrackFeedUiState.Loading) }
        loadDiscoverFeed(current.activeSource, genre)
    }

    fun refreshDiscover() {
        val current = _discoverState.value
        _discoverState.update { it.copy(feedState = TrackFeedUiState.Loading) }
        loadDiscoverFeed(current.activeSource, current.selectedGenre)
    }

    private fun loadDiscoverFeed(source: MusicSourceType, genre: String) {
        discoverJob?.cancel()
        discoverJob = viewModelScope.launch {
            val result = repository.fetchFeatured(source, genre)
            result.onSuccess { tracks ->
                _discoverState.update { it.copy(feedState = TrackFeedUiState.Success(tracks)) }
            }.onFailure { err ->
                _discoverState.update {
                    it.copy(
                        feedState = TrackFeedUiState.Error(
                            err.message ?: "无法连接到 ${source.displayName}，请检查网络或切换其他开源音源。"
                        )
                    )
                }
            }
        }
    }

    // --- Search ---
    fun updateSearchQuery(query: String) {
        _searchState.update { it.copy(query = query) }
        if (query.isBlank()) {
            searchJob?.cancel()
            _searchState.update {
                it.copy(isSearching = false, hasSearched = false, results = emptyList(), error = null)
            }
        }
    }

    fun selectSearchScope(scope: SearchScope) {
        _searchState.update { it.copy(scope = scope) }
        if (_searchState.value.query.isNotBlank()) {
            executeSearch()
        }
    }

    fun executeSearch(explicitQuery: String? = null) {
        val q = (explicitQuery ?: _searchState.value.query).trim()
        if (q.isBlank()) return
        _searchState.update { it.copy(query = q, isSearching = true, hasSearched = true, error = null) }
        searchJob?.cancel()
        searchJob = viewModelScope.launch {
            val scope = _searchState.value.scope
            val sourceType = scope.sourceType
            if (sourceType == null) {
                val tracks = runCatching { repository.searchAllSources(q) }.getOrDefault(emptyList())
                _searchState.update { it.copy(isSearching = false, results = tracks, error = null) }
            } else {
                repository.searchSource(sourceType, q)
                    .onSuccess { tracks ->
                        _searchState.update { it.copy(isSearching = false, results = tracks, error = null) }
                    }
                    .onFailure { err ->
                        _searchState.update {
                            it.copy(
                                isSearching = false,
                                results = emptyList(),
                                error = err.message ?: "搜索失败，请稍后重试"
                            )
                        }
                    }
            }
        }
    }

    // --- OpenSubsonic / Navidrome Servers ---
    fun clearServerTestStatus() {
        _serverTestStatus.value = null
    }

    fun testAndSaveSubsonicServer(name: String, baseUrl: String, username: String, password: String) {
        if (name.isBlank() || baseUrl.isBlank() || username.isBlank()) {
            _serverTestStatus.value = "请完整填写名称、服务器地址和用户名"
            return
        }
        viewModelScope.launch {
            _serverTestStatus.value = "正在测试连接…"
            val candidate = SubsonicServerEntity(
                name = name.trim(),
                baseUrl = baseUrl.trim(),
                username = username.trim(),
                password = password
            )
            repository.testSubsonicServer(candidate)
                .onSuccess { info ->
                    repository.saveSubsonicServer(candidate)
                    _serverTestStatus.value = info
                    _message.tryEmit("自建开源音源「${candidate.name}」已保存并启用")
                    if (_discoverState.value.activeSource == MusicSourceType.OPENSUBSONIC) {
                        refreshDiscover()
                    }
                }
                .onFailure { err ->
                    _serverTestStatus.value = "连接失败：${err.message ?: "请检查地址与凭据"}"
                }
        }
    }

    fun activateSubsonicServer(serverId: Long) {
        viewModelScope.launch {
            repository.activateSubsonicServer(serverId)
            _message.tryEmit("已切换活跃自建音源")
            if (_discoverState.value.activeSource == MusicSourceType.OPENSUBSONIC) {
                refreshDiscover()
            }
        }
    }

    fun deleteSubsonicServer(serverId: Long) {
        viewModelScope.launch {
            repository.deleteSubsonicServer(serverId)
            _message.tryEmit("已移除服务器配置")
        }
    }

    class Factory(
        private val repository: MusicRepository
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return DiscoverSearchViewModel(repository) as T
        }
    }
}
