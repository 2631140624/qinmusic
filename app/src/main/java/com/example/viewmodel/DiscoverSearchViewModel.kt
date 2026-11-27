package com.example.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.data.local.SourceManagerConfig
import com.example.data.model.MusicSourceType
import com.example.data.model.OpenProxyProtocol
import com.example.data.model.ProxyPlatform
import com.example.data.model.SubsonicServerEntity
import com.example.data.model.TrackEntity
import com.example.data.remote.QrPollResult
import com.example.data.repository.MusicRepository
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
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
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

sealed interface TrackFeedUiState {
    data object Loading : TrackFeedUiState
    data class Success(val tracks: List<TrackEntity>) : TrackFeedUiState
    data class Error(val message: String) : TrackFeedUiState
}

enum class SearchScope(val label: String, val sourceType: MusicSourceType?) {
    ALL("全部音源", null),
    NETEASE("网易云", MusicSourceType.NETEASE_PROXY),
    QQ("QQ音乐", MusicSourceType.QQ_PROXY),
    KUGOU("酷狗", MusicSourceType.KUGOU_PROXY),
    CHINESE_RADIO("华语电台", MusicSourceType.CHINESE_RADIO),
    CHINESE_ARCHIVE("民乐档案", MusicSourceType.CHINESE_ARCHIVE),
    CHINESE_CATALOG("华语精选", MusicSourceType.CHINESE_CATALOG),
    LOCAL("本地", MusicSourceType.LOCAL),
    AUDIUS("Audius", MusicSourceType.AUDIUS),
    ARCHIVE("Archive", MusicSourceType.INTERNET_ARCHIVE),
    RADIO("全球电台", MusicSourceType.RADIO_BROWSER),
    SUBSONIC("自建源", MusicSourceType.OPENSUBSONIC)
}

data class DiscoverUiState(
    val activeSource: MusicSourceType = MusicSourceType.NETEASE_PROXY,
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

data class ProxyLoginUiState(
    val platform: ProxyPlatform = ProxyPlatform.NETEASE,
    val initialBaseUrl: String? = null,
    val isLoadingQr: Boolean = false,
    val qrImageBytes: ByteArray? = null,
    val qrUrl: String? = null,
    val statusText: String = "点击下方「获取登录二维码」扫码，或直接唤端/粘贴 Cookie 登录",
    val isError: Boolean = false,
    val isPolling: Boolean = false,
    val isSyncingCookie: Boolean = false,
    val authorizedJustNow: Boolean = false
)

data class AutoProbeUiState(
    val isProbing: Boolean = false,
    val summaryText: String? = null
)

class DiscoverSearchViewModel(
    private val repository: MusicRepository
) : ViewModel() {

    val sourceConfig: StateFlow<SourceManagerConfig> = repository.sourceConfigFlow.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = SourceManagerConfig()
    )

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

    private val _neteasePingStatus = MutableStateFlow<String?>(null)
    val neteasePingStatus: StateFlow<String?> = _neteasePingStatus.asStateFlow()

    private val _qqPingStatus = MutableStateFlow<String?>(null)
    val qqPingStatus: StateFlow<String?> = _qqPingStatus.asStateFlow()

    private val _kugouPingStatus = MutableStateFlow<String?>(null)
    val kugouPingStatus: StateFlow<String?> = _kugouPingStatus.asStateFlow()

    private val _proxyLoginState = MutableStateFlow(ProxyLoginUiState())
    val proxyLoginState: StateFlow<ProxyLoginUiState> = _proxyLoginState.asStateFlow()

    private val _autoProbeState = MutableStateFlow(AutoProbeUiState())
    val autoProbeState: StateFlow<AutoProbeUiState> = _autoProbeState.asStateFlow()

    private val _message = MutableSharedFlow<String>(extraBufferCapacity = 4)
    val message: SharedFlow<String> = _message.asSharedFlow()

    private var discoverJob: Job? = null
    private var searchJob: Job? = null
    private var qrPollJob: Job? = null
    private var autoProbeJob: Job? = null

    init {
        viewModelScope.launch {
            val savedConfig = repository.sourceConfigFlow.first()
            selectSource(savedConfig.activeSourceValid, persist = false)
            // Startup auto-probe: only probes platforms the user has NOT manually saved
            runProxyAutoProbe(forceAll = false, showToast = false)
        }
    }

    fun runProxyAutoProbe(forceAll: Boolean = false, showToast: Boolean = true) {
        autoProbeJob?.cancel()
        autoProbeJob = viewModelScope.launch {
            val beforeConfig = repository.sourceConfigManager.currentConfig()
            val settings = beforeConfig.proxySettings
            val unconfiguredPlatforms = ProxyPlatform.entries.filter { forceAll || !settings.isUserConfigured(it) }
            if (unconfiguredPlatforms.isEmpty()) {
                _autoProbeState.value = AutoProbeUiState(
                    isProbing = false,
                    summaryText = "已优先启用你保存的自定义反代配置"
                )
                if (showToast) {
                    _message.tryEmit("当前均已使用自定义配置；如需重新测速可先「恢复默认」")
                }
                return@launch
            }

            _autoProbeState.value = AutoProbeUiState(
                isProbing = true,
                summaryText = "正在轮询测速 ${unconfiguredPlatforms.joinToString("/") { it.shortName }} 反代节点…"
            )

            val winners = repository.autoProbeProxies(forceAll = forceAll)
            val keptCount = ProxyPlatform.entries.size - unconfiguredPlatforms.size

            val summary = if (winners.isNotEmpty()) {
                val detail = winners.entries.joinToString(" · ") { (plat, res) ->
                    "${plat.shortName} ${res.latencyMs}ms"
                }
                val suffix = if (keptCount > 0) "（其余沿用自定义）" else ""
                "已自动优选最低延迟节点：$detail$suffix"
            } else {
                "未探测到更快的公共节点，保持现有反代配置"
            }

            _autoProbeState.value = AutoProbeUiState(
                isProbing = false,
                summaryText = summary
            )

            if (showToast && winners.isNotEmpty()) {
                _message.tryEmit(summary)
            }

            // Refresh active discover feed if its proxy was upgraded or had failed while waiting
            val activeSource = _discoverState.value.activeSource
            val activeWinner = winners.values.firstOrNull { it.platform.sourceType == activeSource }
            if (activeWinner != null) {
                val prevUrl = settings.baseUrlFor(activeWinner.platform)
                val prevProto = settings.protocolFor(activeWinner.platform)
                val feedFailed = _discoverState.value.feedState is TrackFeedUiState.Error
                if (feedFailed || prevUrl != activeWinner.baseUrl || prevProto != activeWinner.protocol) {
                    refreshDiscover()
                }
            }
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
                            err.message ?: "无法连接到 ${source.displayName}，可在「音源设置」切换协议或中文音源。"
                        )
                    )
                }
            }
        }
    }

    // --- Source Configuration Manager Actions ---
    fun toggleSourceEnabled(source: MusicSourceType, enabled: Boolean) {
        viewModelScope.launch {
            repository.sourceConfigManager.toggleSourceEnabled(source, enabled)
            val updated = repository.sourceConfigManager.currentConfig()
            if (_discoverState.value.activeSource !in updated.enabledSources) {
                selectSource(updated.activeSourceValid, persist = false)
            }
        }
    }

    fun enableChineseSourcesOnly() {
        viewModelScope.launch {
            repository.sourceConfigManager.enableChineseSourcesOnly()
            val updated = repository.sourceConfigManager.currentConfig()
            selectSource(updated.activeSourceValid, persist = false)
            _message.tryEmit("已切换为纯中文音源模式")
        }
    }

    fun enableAllSources() {
        viewModelScope.launch {
            repository.sourceConfigManager.enableAllSources()
            _message.tryEmit("已开启全部中文及国际开源音源")
        }
    }

    fun updateNeteaseProxy(protocol: OpenProxyProtocol, baseUrl: String) {
        viewModelScope.launch {
            repository.sourceConfigManager.updateNeteaseProxy(protocol, baseUrl)
            _neteasePingStatus.value = null
            _message.tryEmit("网易云开源代理已保存 (${protocol.displayName})")
            if (_discoverState.value.activeSource == MusicSourceType.NETEASE_PROXY) refreshDiscover()
        }
    }

    fun updateQqProxy(protocol: OpenProxyProtocol, baseUrl: String) {
        viewModelScope.launch {
            repository.sourceConfigManager.updateQqProxy(protocol, baseUrl)
            _qqPingStatus.value = null
            _message.tryEmit("QQ 音乐开源代理已保存 (${protocol.displayName})")
            if (_discoverState.value.activeSource == MusicSourceType.QQ_PROXY) refreshDiscover()
        }
    }

    fun updateKugouProxy(protocol: OpenProxyProtocol, baseUrl: String) {
        viewModelScope.launch {
            repository.sourceConfigManager.updateKugouProxy(protocol, baseUrl)
            _kugouPingStatus.value = null
            _message.tryEmit("酷狗开源代理已保存 (${protocol.displayName})")
            if (_discoverState.value.activeSource == MusicSourceType.KUGOU_PROXY) refreshDiscover()
        }
    }

    fun pingNeteaseProxy(protocol: OpenProxyProtocol, baseUrl: String) {
        viewModelScope.launch {
            _neteasePingStatus.value = "正在测试连通性…"
            repository.pingProxyEndpoint(MusicSourceType.NETEASE_PROXY, protocol, baseUrl)
                .onSuccess { (_, info) -> _neteasePingStatus.value = info }
                .onFailure { err -> _neteasePingStatus.value = "连接失败：${err.message ?: "请检查反代地址"}" }
        }
    }

    fun pingQqProxy(protocol: OpenProxyProtocol, baseUrl: String) {
        viewModelScope.launch {
            _qqPingStatus.value = "正在测试连通性…"
            repository.pingProxyEndpoint(MusicSourceType.QQ_PROXY, protocol, baseUrl)
                .onSuccess { (_, info) -> _qqPingStatus.value = info }
                .onFailure { err -> _qqPingStatus.value = "连接失败：${err.message ?: "请检查反代地址"}" }
        }
    }

    fun pingKugouProxy(protocol: OpenProxyProtocol, baseUrl: String) {
        viewModelScope.launch {
            _kugouPingStatus.value = "正在测试连通性…"
            repository.pingProxyEndpoint(MusicSourceType.KUGOU_PROXY, protocol, baseUrl)
                .onSuccess { (_, info) -> _kugouPingStatus.value = info }
                .onFailure { err -> _kugouPingStatus.value = "连接失败：${err.message ?: "请检查反代地址"}" }
        }
    }

    fun setPreferredBitrate(bitrate: Int) {
        viewModelScope.launch {
            repository.sourceConfigManager.setPreferredBitrate(bitrate)
            val label = when {
                bitrate >= 999 -> "Hi-Res"
                bitrate >= 740 -> "无损 FLAC"
                bitrate >= 320 -> "极高 320k"
                else -> "标准 128k"
            }
            _message.tryEmit("优先音质已切换为 $label")
        }
    }

    fun resetSourceConfigDefaults() {
        viewModelScope.launch {
            repository.sourceConfigManager.resetDefaults()
            _neteasePingStatus.value = null
            _qqPingStatus.value = null
            _kugouPingStatus.value = null
            selectSource(MusicSourceType.NETEASE_PROXY, persist = false)
            _message.tryEmit("已恢复默认配置，正在重新测速优选反代节点…")
            runProxyAutoProbe(forceAll = false, showToast = false)
        }
    }

    // --- Reverse-Proxy Account Login (QR Scan / App Launch / Cookie Sync) ---
    fun selectLoginPlatform(platform: ProxyPlatform, initialBaseUrl: String? = null) {
        qrPollJob?.cancel()
        val cleanInitial = initialBaseUrl?.trim()?.takeIf {
            it.isNotBlank() &&
                it != OpenProxyProtocol.GDSTUDIO.defaultEndpoint &&
                it != OpenProxyProtocol.METING.defaultEndpoint
        }
        _proxyLoginState.value = ProxyLoginUiState(
            platform = platform,
            initialBaseUrl = cleanInitial
        )
    }

    fun stopQrLogin() {
        qrPollJob?.cancel()
        _proxyLoginState.update { it.copy(isPolling = false, isLoadingQr = false) }
    }

    fun startQrLogin(platform: ProxyPlatform, apiBaseUrl: String) {
        qrPollJob?.cancel()
        val targetBase = apiBaseUrl.trim().ifBlank { platform.loginProtocol.defaultEndpoint }
        _proxyLoginState.value = ProxyLoginUiState(
            platform = platform,
            initialBaseUrl = targetBase,
            isLoadingQr = true,
            statusText = "正在向 ${platform.loginProtocol.displayName} 申请登录二维码…"
        )
        qrPollJob = viewModelScope.launch {
            // Persist user's custom reverse-proxy endpoint immediately so it never reverts
            persistLoginEndpoint(platform, targetBase)

            val sessionResult = repository.proxyAuthClient.createQrSession(platform, targetBase)
            sessionResult.onFailure { err ->
                _proxyLoginState.update {
                    it.copy(
                        isLoadingQr = false,
                        isPolling = false,
                        isError = true,
                        statusText = err.message ?: "获取二维码失败，请确认填写的是自建 ${platform.loginProtocol.displayName} 地址"
                    )
                }
                return@launch
            }

            val session = sessionResult.getOrThrow()
            _proxyLoginState.update {
                it.copy(
                    isLoadingQr = false,
                    qrImageBytes = session.qrImageBytes,
                    qrUrl = session.qrUrl,
                    isError = false,
                    isPolling = true,
                    statusText = "请使用手机 ${platform.displayName} 扫码，或点击下方「直接唤起 App」确认授权"
                )
            }

            var attempts = 0
            while (isActive && attempts < 72) {
                delay(2500L)
                attempts++
                when (val poll = repository.proxyAuthClient.pollQrStatus(session)) {
                    is QrPollResult.WaitingForScan -> Unit
                    is QrPollResult.WaitingForConfirm -> {
                        val who = if (poll.nickname.isNotBlank()) "（${poll.nickname}）" else ""
                        _proxyLoginState.update {
                            it.copy(statusText = "已扫码$who，请在手机端点击确认登录…", isError = false)
                        }
                    }
                    is QrPollResult.Expired -> {
                        _proxyLoginState.update {
                            it.copy(
                                isPolling = false,
                                isError = true,
                                statusText = "二维码已过期，请点击「刷新二维码」重试"
                            )
                        }
                        break
                    }
                    is QrPollResult.Authorized -> {
                        repository.sourceConfigManager.saveProxyAccount(platform, poll.cookie, poll.nickname)
                        if (platform == ProxyPlatform.QQ) {
                            repository.proxyAuthClient.syncCookieWithServer(platform, targetBase, poll.cookie)
                        }
                        val displayNick = poll.nickname.ifBlank { "${platform.shortName}已授权账号" }
                        _proxyLoginState.update {
                            it.copy(
                                isPolling = false,
                                isError = false,
                                authorizedJustNow = true,
                                statusText = "登录成功：$displayNick（凭证已自动注入）"
                            )
                        }
                        _message.tryEmit("${platform.displayName}登录成功，已解锁账号音质权限")
                        if (_discoverState.value.activeSource == platform.sourceType) refreshDiscover()
                        break
                    }
                    is QrPollResult.Error -> {
                        if (attempts > 4) {
                            _proxyLoginState.update {
                                it.copy(
                                    isPolling = false,
                                    isError = true,
                                    statusText = "${poll.message}（可改用下方手动导入 Cookie）"
                                )
                            }
                            break
                        }
                    }
                }
            }
        }
    }

    fun saveManualCookie(platform: ProxyPlatform, apiBaseUrl: String, rawCookie: String) {
        val cleanCookie = rawCookie.trim()
        if (cleanCookie.isBlank()) {
            _proxyLoginState.update { it.copy(isError = true, statusText = "请先粘贴有效的账号 Cookie") }
            return
        }
        val targetBase = apiBaseUrl.trim().ifBlank { platform.loginProtocol.defaultEndpoint }
        viewModelScope.launch {
            _proxyLoginState.update { it.copy(isSyncingCookie = true, isError = false, statusText = "正在校验并同步 Cookie…") }
            persistLoginEndpoint(platform, targetBase)
            val syncResult = repository.proxyAuthClient.syncCookieWithServer(platform, targetBase, cleanCookie)
            val nickname = syncResult.getOrDefault("${platform.shortName}已授权账号")
            repository.sourceConfigManager.saveProxyAccount(platform, cleanCookie, nickname)
            _proxyLoginState.update {
                it.copy(
                    isSyncingCookie = false,
                    authorizedJustNow = true,
                    isError = false,
                    statusText = "凭证已保存并同步：$nickname"
                )
            }
            _message.tryEmit("${platform.displayName} Cookie 已保存并启用")
            if (_discoverState.value.activeSource == platform.sourceType) refreshDiscover()
        }
    }

    fun logoutProxyAccount(platform: ProxyPlatform) {
        viewModelScope.launch {
            repository.sourceConfigManager.clearProxyAccount(platform)
            _proxyLoginState.update {
                it.copy(
                    authorizedJustNow = false,
                    isError = false,
                    statusText = "已退出 ${platform.displayName} 登录并清除本地凭证"
                )
            }
            _message.tryEmit("已退出 ${platform.displayName} 账号")
        }
    }

    private suspend fun persistLoginEndpoint(platform: ProxyPlatform, baseUrl: String) {
        if (baseUrl.contains("gdstudio.xyz") || baseUrl.contains("meting")) return
        when (platform) {
            ProxyPlatform.NETEASE -> repository.sourceConfigManager.updateNeteaseProxy(OpenProxyProtocol.NETEASE_ENHANCED, baseUrl)
            ProxyPlatform.QQ -> repository.sourceConfigManager.updateQqProxy(OpenProxyProtocol.QQ_MUSIC_API, baseUrl)
            ProxyPlatform.KUGOU -> repository.sourceConfigManager.updateKugouProxy(OpenProxyProtocol.KUGOU_API, baseUrl)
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
        if (_searchState.value.query.isNotBlank()) executeSearch()
    }

    fun executeSearch(explicitQuery: String? = null) {
        val q = (explicitQuery ?: _searchState.value.query).trim()
        if (q.isBlank()) return
        _searchState.update { it.copy(query = q, isSearching = true, hasSearched = true, error = null) }
        searchJob?.cancel()
        searchJob = viewModelScope.launch {
            val sourceType = _searchState.value.scope.sourceType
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
                    if (_discoverState.value.activeSource == MusicSourceType.OPENSUBSONIC) refreshDiscover()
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
            if (_discoverState.value.activeSource == MusicSourceType.OPENSUBSONIC) refreshDiscover()
        }
    }

    fun deleteSubsonicServer(serverId: Long) {
        viewModelScope.launch {
            repository.deleteSubsonicServer(serverId)
            _message.tryEmit("已移除服务器配置")
        }
    }

    override fun onCleared() {
        super.onCleared()
        qrPollJob?.cancel()
        autoProbeJob?.cancel()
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
