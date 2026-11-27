package com.example.data.repository

import android.net.Uri
import com.example.data.local.LocalAudioImporter
import com.example.data.local.MusicDao
import com.example.data.local.OfflineCacheManager
import com.example.data.local.PlayerPreferences
import com.example.data.local.PreferencesRepository
import com.example.data.model.MusicSourceType
import com.example.data.model.ParsedLyrics
import com.example.data.model.PlaylistEntity
import com.example.data.model.PlaylistTrackCrossRef
import com.example.data.model.PlaylistWithCount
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
import com.example.data.remote.OpenSubsonicSourceProvider
import com.example.data.remote.RadioBrowserSourceProvider
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map

class MusicRepository(
    private val musicDao: MusicDao,
    private val preferencesRepository: PreferencesRepository,
    private val localAudioImporter: LocalAudioImporter,
    private val offlineCacheManager: OfflineCacheManager,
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
        MusicSourceType.CHINESE_CATALOG to chineseCatalogProvider,
        MusicSourceType.CHINESE_RADIO to chineseRadioProvider,
        MusicSourceType.CHINESE_ARCHIVE to chineseArchiveProvider,
        MusicSourceType.AUDIUS to audiusProvider,
        MusicSourceType.INTERNET_ARCHIVE to archiveProvider,
        MusicSourceType.RADIO_BROWSER to radioProvider,
        MusicSourceType.OPENSUBSONIC to subsonicProvider
    )

    // Reactive Library Flows
    val preferencesFlow: Flow<PlayerPreferences> = preferencesRepository.preferencesFlow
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

    fun observePlaylist(playlistId: Long): Flow<PlaylistEntity?> = musicDao.observePlaylist(playlistId)
    fun observePlaylistTracks(playlistId: Long): Flow<List<TrackEntity>> = musicDao.observeTracksForPlaylist(playlistId)

    suspend fun getStoredTrack(trackId: String): TrackEntity? = musicDao.getTrackById(trackId)

    // --- Source Preferences & Discovery ---
    suspend fun setActiveSource(source: MusicSourceType) = preferencesRepository.setActiveSource(source)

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
        val localDeferred = async { musicDao.searchLocalLibrary(clean) }
        val cnCatalogDeferred = async { chineseCatalogProvider.search(clean).getOrDefault(emptyList()).take(14) }
        val cnRadioDeferred = async { chineseRadioProvider.search(clean).getOrDefault(emptyList()).take(6) }
        val cnArchiveDeferred = async { chineseArchiveProvider.search(clean).getOrDefault(emptyList()).take(6) }
        val audiusDeferred = async { audiusProvider.search(clean).getOrDefault(emptyList()).take(8) }
        val archiveDeferred = async { archiveProvider.search(clean).getOrDefault(emptyList()).take(6) }
        val radioDeferred = async { radioProvider.search(clean).getOrDefault(emptyList()).take(6) }
        val subsonicDeferred = async { subsonicProvider.search(clean).getOrDefault(emptyList()).take(8) }

        val combined = listOf(
            localDeferred,
            cnCatalogDeferred,
            cnRadioDeferred,
            cnArchiveDeferred,
            audiusDeferred,
            archiveDeferred,
            radioDeferred,
            subsonicDeferred
        ).awaitAll().flatten()
        enrichWithLocalFlags(combined)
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

    suspend fun cacheTrackOffline(track: TrackEntity): Result<String> = offlineCacheManager.cacheTrackOffline(track)

    suspend fun removeOfflineCache(trackId: String) = offlineCacheManager.removeOfflineCache(trackId)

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

    // --- Lyrics ---
    suspend fun loadLyricsForTrack(track: TrackEntity, forceRefresh: Boolean = false): ParsedLyrics {
        if (!forceRefresh) {
            val stored = musicDao.getTrackById(track.id)?.lyricsText ?: track.lyricsText
            if (!stored.isNullOrBlank()) {
                val parsed = LrcParser.parse(stored, sourceLabel = "本地已缓存歌词")
                if (parsed.lines.isNotEmpty()) return parsed
            }
        }
        val (parsed, raw) = lrcLibClient.fetchLyrics(track)
        if (!raw.isNullOrBlank()) {
            val existing = musicDao.getTrackById(track.id)
            if (existing != null) {
                musicDao.updateLyrics(track.id, raw)
            } else {
                musicDao.upsertTrack(track.copy(lyricsText = raw))
            }
        }
        return parsed
    }

    suspend fun importLocalLrcForTrack(track: TrackEntity, lrcUri: Uri): ParsedLyrics {
        val raw = localAudioImporter.readLyricsFile(lrcUri) ?: return ParsedLyrics()
        val existing = musicDao.getTrackById(track.id)
        if (existing != null) {
            musicDao.updateLyrics(track.id, raw)
        } else {
            musicDao.upsertTrack(track.copy(lyricsText = raw))
        }
        return LrcParser.parse(raw, sourceLabel = "手动导入 LRC")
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
}
