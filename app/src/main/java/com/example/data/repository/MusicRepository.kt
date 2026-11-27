package com.example.data.repository

import android.net.Uri
import com.example.data.local.CacheClearResult
import com.example.data.local.CacheStorageStats
import com.example.data.local.LocalAudioImporter
import com.example.data.local.MusicDao
import com.example.data.local.MusicSourceConfigManager
import com.example.data.local.OfflineCacheManager
import com.example.data.local.PlayerPreferences
import com.example.data.local.PreferencesRepository
import com.example.data.local.SourceManagerConfig
import com.example.data.model.MusicSourceType
import com.example.data.model.OpenProxyProtocol
import com.example.data.model.ParsedLyrics
import com.example.data.model.PlaylistEntity
import com.example.data.model.PlaylistTrackCrossRef
import com.example.data.model.PlaylistWithCount
import com.example.data.model.ProxyPlatform
import com.example.data.model.SubsonicServerEntity
import com.example.data.model.TrackEntity
import com.example.data.remote.AudiusSourceProvider
import com.example.data.remote.ChineseArchiveSourceProvider
import com.example.data.remote.ChineseCatalogSourceProvider
import com.example.data.remote.ChineseRadioSourceProvider
import com.example.data.remote.InternetArchiveSourceProvider
import com.example.data.remote.LrcLibClient
import com.example.data.remote.LrcParser
import com.example.data.remote.MusicSourceProvider
import com.example.data.remote.OpenProxyMusicSourceProvider
import com.example.data.remote.OpenSubsonicSourceProvider
import com.example.data.remote.ProxyAuthClient
import com.example.data.remote.ProxyAutoProber
import com.example.data.remote.ProxyProbeSuccess
import com.example.data.remote.RadioBrowserSourceProvider
import com.example.data.remote.SourceHealthChecker
import com.example.data.remote.SourceHealthSummary
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map

class MusicRepository(
    private val musicDao: MusicDao,
    private val preferencesRepository: PreferencesRepository,
    val sourceConfigManager: MusicSourceConfigManager,
    val proxyAuthClient: ProxyAuthClient,
    private val proxyAutoProber: ProxyAutoProber,
    private val sourceHealthChecker: SourceHealthChecker,
    private val localAudioImporter: LocalAudioImporter,
    private val offlineCacheManager: OfflineCacheManager,
    private val neteaseProxyProvider: OpenProxyMusicSourceProvider,
    private val qqProxyProvider: OpenProxyMusicSourceProvider,
    private val kuwoProxyProvider: OpenProxyMusicSourceProvider,
    private val miguProxyProvider: OpenProxyMusicSourceProvider,
    private val kugouProxyProvider: OpenProxyMusicSourceProvider,
    private val chineseCatalogProvider: ChineseCatalogSourceProvider,
    private val chineseRadioProvider: ChineseRadioSourceProvider,
    private val chineseArchiveProvider: ChineseArchiveSourceProvider,
    private val audiusProvider: AudiusSourceProvider,
    private val archiveProvider: InternetArchiveSourceProvider,
    private val radioProvider: RadioBrowserSourceProvider,
    private val subsonicProvider: OpenSubsonicSourceProvider,
    private val lrcLibClient: LrcLibClient
) {
    private val providers: Map<MusicSourceType, MusicSourceProvider> = mapOf(
        MusicSourceType.NETEASE_PROXY to neteaseProxyProvider,
        MusicSourceType.QQ_PROXY to qqProxyProvider,
        MusicSourceType.KUWO_PROXY to kuwoProxyProvider,
        MusicSourceType.MIGU_PROXY to miguProxyProvider,
        MusicSourceType.KUGOU_PROXY to kugouProxyProvider,
        MusicSourceType.CHINESE_CATALOG to chineseCatalogProvider,
        MusicSourceType.CHINESE_RADIO to chineseRadioProvider,
        MusicSourceType.CHINESE_ARCHIVE to chineseArchiveProvider,
        MusicSourceType.AUDIUS to audiusProvider,
        MusicSourceType.INTERNET_ARCHIVE to archiveProvider,
        MusicSourceType.RADIO_BROWSER to radioProvider,
        MusicSourceType.OPENSUBSONIC to subsonicProvider
    )

    // Reactive Library & Config Flows
    val preferencesFlow: Flow<PlayerPreferences> = preferencesRepository.preferencesFlow
    val sourceConfigFlow: Flow<SourceManagerConfig> = sourceConfigManager.configFlow
    val libraryTracks: Flow<List<TrackEntity>> = musicDao.observeLibraryTracks()
    val localTracks: Flow<List<TrackEntity>> = musicDao.observeLocalTracks()
    val cachedTracks: Flow<List<TrackEntity>> = musicDao.observeCachedTracks()
    val favoriteTracks: Flow<List<TrackEntity>> = musicDao.observeFavoriteTracks()
    val recentlyPlayedTracks: Flow<List<TrackEntity>> = musicDao.observeRecentlyPlayedTracks()
    val playlistsWithCount: Flow<List<PlaylistWithCount>> = musicDao.observePlaylistsWithCount()
    val favoriteTrackIds: Flow<Set<String>> = musicDao.observeFavoriteIds().map { it.toSet() }
    val cachedTrackIds: Flow<Set<String>> = musicDao.observeCachedIds().map { it.toSet() }
    val subsonicServers: Flow<List<SubsonicServerEntity>> = musicDao.observeSubsonicServers()
    val downloadProgress: StateFlow<Map<String, Float>> = offlineCacheManager.downloadProgress
    val cacheStorageStats: StateFlow<CacheStorageStats> = offlineCacheManager.storageStats

    fun observePlaylist(playlistId: Long): Flow<PlaylistEntity?> = musicDao.observePlaylist(playlistId)
    fun observePlaylistTracks(playlistId: Long): Flow<List<TrackEntity>> = musicDao.observeTracksForPlaylist(playlistId)

    suspend fun getStoredTrack(trackId: String): TrackEntity? = musicDao.getTrackById(trackId)

    // --- Source Config & Discovery ---
    suspend fun setActiveSource(source: MusicSourceType) {
        sourceConfigManager.setActiveSource(source)
        preferencesRepository.setActiveSource(source)
    }

    suspend fun pingProxyEndpoint(
        sourceType: MusicSourceType,
        protocol: OpenProxyProtocol,
        baseUrl: String
    ): Result<Pair<Long, String>> {
        val provider = proxyProviderFor(sourceType)
        return provider.pingProxyEndpoint(protocol, baseUrl)
    }

    private fun proxyProviderFor(sourceType: MusicSourceType): OpenProxyMusicSourceProvider = when (sourceType) {
        MusicSourceType.QQ_PROXY -> qqProxyProvider
        MusicSourceType.KUWO_PROXY -> kuwoProxyProvider
        MusicSourceType.MIGU_PROXY -> miguProxyProvider
        MusicSourceType.KUGOU_PROXY -> kugouProxyProvider
        else -> neteaseProxyProvider
    }

    /**
     * Probes candidate reverse-proxy endpoints for platforms that the user has NOT manually saved
     * (or all platforms when [forceAll] is true), selecting the genuinely working lowest-ms node.
     * Returns the map of platforms that were updated with their winning probe results.
     */
    suspend fun autoProbeProxies(forceAll: Boolean = false): Map<ProxyPlatform, ProxyProbeSuccess> = coroutineScope {
        val currentSettings = sourceConfigManager.currentConfig().proxySettings
        val targets = ProxyPlatform.entries.filter { platform ->
            forceAll || !currentSettings.isUserConfigured(platform)
        }
        if (targets.isEmpty()) return@coroutineScope emptyMap()

        val winners = targets.map { platform ->
            async {
                val best = proxyAutoProber.findFastestWorkingNode(platform)
                if (best != null) {
                    val applied = sourceConfigManager.applyAutoSelectedProxy(
                        platform = platform,
                        protocol = best.protocol,
                        baseUrl = best.baseUrl,
                        latencyMs = best.latencyMs,
                        forceOverride = forceAll
                    )
                    if (applied) platform to best else null
                } else {
                    null
                }
            }
        }.awaitAll().filterNotNull().toMap()
        winners
    }

    /**
     * Runs a concurrent health & latency check across all enabled open-source music sources,
     * emitting live progress snapshots and returning the final latency-sorted summary.
     */
    suspend fun runSourceHealthCheck(
        forceReprobeProxies: Boolean = false,
        onProgress: suspend (SourceHealthSummary) -> Unit = {}
    ): SourceHealthSummary {
        val enabled = sourceConfigManager.currentConfig().enabledSources
            .ifEmpty { MusicSourceType.onlineSources }
        return sourceHealthChecker.checkAllSources(
            sources = enabled,
            forceReprobeProxies = forceReprobeProxies,
            onProgress = onProgress
        )
    }

    fun getGenresForSource(source: MusicSourceType): List<String> =
        providers[source]?.getGenres().orEmpty()

    suspend fun fetchFeatured(source: MusicSourceType, genre: String? = null): Result<List<TrackEntity>> {
        val provider = providers[source] ?: return Result.success(emptyList())
        return provider.getFeatured(genre).map { tracks -> enrichWithLocalFlags(tracks) }
    }

    suspend fun searchSource(source: MusicSourceType, query: String): Result<List<TrackEntity>> {
        val clean = query.trim()
        if (clean.isBlank()) return Result.success(emptyList())
        if (source == MusicSourceType.LOCAL) {
            return Result.success(musicDao.searchLocalLibrary(clean))
        }
        val provider = providers[source] ?: return Result.success(emptyList())
        return provider.search(clean).map { tracks -> enrichWithLocalFlags(tracks) }
    }

    suspend fun searchAllSources(query: String): List<TrackEntity> = coroutineScope {
        val clean = query.trim()
        if (clean.isBlank()) return@coroutineScope emptyList()
        val orderedEnabled = sourceConfigManager.currentConfig().enabledSources
        val tasks = mutableListOf(async { musicDao.searchLocalLibrary(clean) })

        orderedEnabled.forEach { source ->
            val provider = providers[source] ?: return@forEach
            val limit = when (source) {
                MusicSourceType.NETEASE_PROXY,
                MusicSourceType.QQ_PROXY,
                MusicSourceType.KUWO_PROXY,
                MusicSourceType.MIGU_PROXY,
                MusicSourceType.KUGOU_PROXY,
                MusicSourceType.CHINESE_CATALOG -> 10
                MusicSourceType.OPENSUBSONIC -> 8
                MusicSourceType.AUDIUS -> 6
                else -> 5
            }
            tasks += async { provider.search(clean).getOrDefault(emptyList()).take(limit) }
        }

        enrichWithLocalFlags(tasks.awaitAll().flatten())
    }

    /**
     * Resolves lazy open-proxy URLs (`qingyin-proxy://...`) into fresh playable HTTP/HTTPS links.
     */
    suspend fun resolvePlayableUrl(track: TrackEntity): String? {
        val stored = musicDao.getTrackById(track.id)
        if (stored != null && !stored.cachedFilePath.isNullOrBlank()) {
            return stored.cachedFilePath
        }
        if (!track.streamUrl.startsWith(OpenProxyMusicSourceProvider.PROXY_SCHEME)) {
            return track.playableUri
        }
        return proxyProviderFor(track.source).resolvePlayableUrl(track)
    }

    /**
     * Playback-error recovery: attempts to obtain a verified working alternate stream URL
     * when ExoPlayer encounters a 403/404/timeout/dead-node error on an online track.
     */
    suspend fun resolveFallbackPlayableUrl(track: TrackEntity, failedUrl: String?): String? {
        if (track.isLocalFile || track.isCachedOffline) return null
        return when (track.source) {
            MusicSourceType.NETEASE_PROXY,
            MusicSourceType.QQ_PROXY,
            MusicSourceType.KUWO_PROXY,
            MusicSourceType.MIGU_PROXY,
            MusicSourceType.KUGOU_PROXY -> {
                proxyProviderFor(track.source).resolveFallbackPlayableUrl(track, failedUrl)
            }

            MusicSourceType.AUDIUS -> {
                audiusProvider.resolveAlternateStreamUrl(track, failedUrl)
            }

            MusicSourceType.CHINESE_RADIO,
            MusicSourceType.RADIO_BROWSER -> {
                val target = failedUrl ?: track.streamUrl
                radioProvider.resolveDirectRadioStreamIfPlaylist(target)
            }

            MusicSourceType.CHINESE_CATALOG -> {
                // If an iTunes preview URL fails, try cross-matching full track on open proxy
                kuwoProxyProvider.resolveFallbackPlayableUrl(track, failedUrl)
            }

            else -> null
        }
    }

    private suspend fun enrichWithLocalFlags(tracks: List<TrackEntity>): List<TrackEntity> {
        return tracks.map { track ->
            val stored = musicDao.getTrackById(track.id)
            if (stored != null) {
                track.copy(
                    cachedFilePath = stored.cachedFilePath,
                    isFavorite = stored.isFavorite,
                    inLibrary = stored.inLibrary,
                    lyricsText = stored.lyricsText ?: track.lyricsText
                )
            } else {
                track
            }
        }
    }

    // --- Local Import & Offline Caching ---
    suspend fun importLocalAudioFiles(uris: List<Uri>): Int {
        val imported = localAudioImporter.importAudioUris(uris)
        if (imported.isNotEmpty()) {
            musicDao.upsertTracks(imported)
        }
        return imported.size
    }

    suspend fun importLocalAudioFolder(treeUri: Uri): Int {
        val imported = localAudioImporter.importAudioFolder(treeUri)
        if (imported.isNotEmpty()) {
            musicDao.upsertTracks(imported)
        }
        return imported.size
    }

    suspend fun persistCoverImage(uri: Uri): String? = localAudioImporter.persistPickedCoverImage(uri)

    suspend fun cacheTrackOffline(track: TrackEntity): Result<String> {
        val resolvedUrl = if (track.streamUrl.startsWith(OpenProxyMusicSourceProvider.PROXY_SCHEME)) {
            resolvePlayableUrl(track)
        } else {
            track.streamUrl
        }
        return offlineCacheManager.cacheTrackOffline(track, resolvedStreamUrl = resolvedUrl)
    }

    suspend fun removeOfflineCache(trackId: String): CacheClearResult =
        offlineCacheManager.removeOfflineCache(trackId)

    suspend fun removeOfflineCaches(trackIds: Collection<String>): CacheClearResult =
        offlineCacheManager.removeOfflineCaches(trackIds)

    suspend fun clearAllOfflineCaches(): CacheClearResult =
        offlineCacheManager.clearAllOfflineCaches()

    suspend fun cleanOrphanCacheFiles(): CacheClearResult =
        offlineCacheManager.cleanOrphanCacheFiles()

    suspend fun refreshCacheStorageStats(): CacheStorageStats =
        offlineCacheManager.refreshStorageStats()

    fun getTotalOfflineCacheBytes(): Long = offlineCacheManager.getTotalCacheSizeBytes()

    // --- Favorites, Library & History ---
    suspend fun toggleFavorite(track: TrackEntity): Boolean {
        val existing = musicDao.getTrackById(track.id)
        val targetFav = !(existing?.isFavorite ?: track.isFavorite)
        if (existing == null) {
            musicDao.upsertTrack(
                track.copy(
                    isFavorite = targetFav,
                    inLibrary = true,
                    addedAt = System.currentTimeMillis()
                )
            )
        } else {
            musicDao.setFavorite(track.id, targetFav)
        }
        return targetFav
    }

    suspend fun recordPlay(track: TrackEntity) {
        val existing = musicDao.getTrackById(track.id)
        val now = System.currentTimeMillis()
        if (existing == null) {
            musicDao.upsertTrack(
                track.copy(
                    lastPlayedAt = now,
                    playCount = 1
                )
            )
        } else {
            musicDao.markTrackPlayed(track.id, now)
        }
    }

    suspend fun deleteTrackFromLibrary(trackId: String) {
        offlineCacheManager.removeOfflineCache(trackId)
        musicDao.deleteTrackById(trackId)
    }

    // --- Playlists ---
    suspend fun createPlaylist(name: String, description: String = "", coverUri: String? = null): Long {
        return musicDao.insertPlaylist(
            PlaylistEntity(
                name = name.trim(),
                description = description.trim(),
                coverUri = coverUri,
                createdAt = System.currentTimeMillis()
            )
        )
    }

    suspend fun updatePlaylist(playlist: PlaylistEntity) = musicDao.updatePlaylist(playlist)

    suspend fun deletePlaylist(playlistId: Long) = musicDao.deletePlaylist(playlistId)

    suspend fun addTrackToPlaylist(playlistId: Long, track: TrackEntity) {
        val existing = musicDao.getTrackById(track.id)
        if (existing == null) {
            musicDao.upsertTrack(track.copy(inLibrary = true, addedAt = System.currentTimeMillis()))
        }
        val nextOrder = musicDao.getMaxSortOrder(playlistId) + 1
        musicDao.insertPlaylistTrackCrossRef(
            PlaylistTrackCrossRef(
                playlistId = playlistId,
                trackId = track.id,
                sortOrder = nextOrder
            )
        )
    }

    suspend fun removeTrackFromPlaylist(playlistId: Long, trackId: String) {
        musicDao.removeTrackFromPlaylist(playlistId, trackId)
    }

    suspend fun reorderPlaylistTracks(playlistId: Long, orderedTrackIds: List<String>) {
        musicDao.reorderPlaylistTracks(playlistId, orderedTrackIds)
    }

    // --- Lyrics (Local Cache -> Open Proxy Native Bilingual Lyrics -> LRCLIB Parallel Bilingual Fallback) ---
    suspend fun loadLyricsForTrack(track: TrackEntity, forceRefresh: Boolean = false): ParsedLyrics {
        if (!forceRefresh) {
            val stored = musicDao.getTrackById(track.id)?.lyricsText ?: track.lyricsText
            if (!stored.isNullOrBlank()) {
                val parsed = LrcParser.parse(stored, sourceLabel = "本地已缓存歌词")
                if (parsed.lines.isNotEmpty()) {
                    return if (parsed.hasTranslation) {
                        parsed.copy(sourceLabel = "本地已缓存双语歌词")
                    } else {
                        parsed
                    }
                }
            }
        }

        // Try native open-proxy lyric endpoint first for NetEase / QQ / KuGou tracks
        if (track.streamUrl.startsWith(OpenProxyMusicSourceProvider.PROXY_SCHEME)) {
            val proxyMatch = proxyProviderFor(track.source).fetchProxyLyrics(track)
            if (proxyMatch != null && proxyMatch.first.lines.isNotEmpty()) {
                persistLyrics(track, proxyMatch.second)
                return proxyMatch.first
            }
        }

        // Fallback to LRCLIB parallel bilingual synced lyrics
        val (parsed, raw) = lrcLibClient.fetchLyrics(track)
        if (!raw.isNullOrBlank()) {
            persistLyrics(track, raw)
        }
        return parsed
    }

    private suspend fun persistLyrics(track: TrackEntity, raw: String?) {
        if (raw.isNullOrBlank()) return
        val existing = musicDao.getTrackById(track.id)
        if (existing != null) {
            musicDao.updateLyrics(track.id, raw)
        } else {
            musicDao.upsertTrack(track.copy(lyricsText = raw))
        }
    }

    suspend fun importLocalLrcForTrack(track: TrackEntity, lrcUri: Uri): ParsedLyrics {
        val raw = localAudioImporter.readLyricsFile(lrcUri) ?: return ParsedLyrics()
        persistLyrics(track, raw)
        val parsed = LrcParser.parse(raw, sourceLabel = "手动导入 LRC")
        return if (parsed.hasTranslation) parsed.copy(sourceLabel = "手动导入双语 LRC") else parsed
    }

    // --- OpenSubsonic / Navidrome Servers ---
    suspend fun testSubsonicServer(server: SubsonicServerEntity): Result<String> =
        subsonicProvider.testConnection(server)

    suspend fun saveSubsonicServer(server: SubsonicServerEntity): Long {
        val id = musicDao.insertSubsonicServer(server.copy(isActive = true))
        musicDao.setActiveSubsonicServer(id)
        return id
    }

    suspend fun activateSubsonicServer(serverId: Long) = musicDao.setActiveSubsonicServer(serverId)

    suspend fun deleteSubsonicServer(serverId: Long) = musicDao.deleteSubsonicServer(serverId)

    // --- Equalizer & Mode Persistence ---
    suspend fun saveEqualizerState(enabled: Boolean, presetIndex: Int, customBands: List<Int>) =
        preferencesRepository.setEqualizerState(enabled, presetIndex, customBands)

    suspend fun saveRepeatMode(mode: Int) = preferencesRepository.setRepeatMode(mode)

    suspend fun saveShuffleEnabled(enabled: Boolean) = preferencesRepository.setShuffleEnabled(enabled)

    suspend fun saveShowLyricsTranslation(show: Boolean) = preferencesRepository.setShowLyricsTranslation(show)
}
