package com.example.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import com.example.data.model.PlaylistEntity
import com.example.data.model.PlaylistTrackCrossRef
import com.example.data.model.PlaylistWithCount
import com.example.data.model.SubsonicServerEntity
import com.example.data.model.TrackEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface MusicDao {
    // --- Tracks ---
    @Query("SELECT * FROM tracks WHERE inLibrary = 1 ORDER BY addedAt DESC")
    fun observeLibraryTracks(): Flow<List<TrackEntity>>

    @Query("SELECT * FROM tracks WHERE sourceType = 'local' AND inLibrary = 1 ORDER BY addedAt DESC")
    fun observeLocalTracks(): Flow<List<TrackEntity>>

    @Query("SELECT * FROM tracks WHERE cachedFilePath IS NOT NULL AND cachedFilePath != '' ORDER BY addedAt DESC")
    fun observeCachedTracks(): Flow<List<TrackEntity>>

    @Query("SELECT * FROM tracks WHERE isFavorite = 1 ORDER BY addedAt DESC")
    fun observeFavoriteTracks(): Flow<List<TrackEntity>>

    @Query("SELECT * FROM tracks WHERE lastPlayedAt > 0 ORDER BY lastPlayedAt DESC LIMIT 60")
    fun observeRecentlyPlayedTracks(): Flow<List<TrackEntity>>

    @Query("SELECT * FROM tracks WHERE id = :trackId LIMIT 1")
    suspend fun getTrackById(trackId: String): TrackEntity?

    @Query("SELECT id FROM tracks WHERE isFavorite = 1")
    fun observeFavoriteIds(): Flow<List<String>>

    @Query("SELECT id FROM tracks WHERE cachedFilePath IS NOT NULL AND cachedFilePath != ''")
    fun observeCachedIds(): Flow<List<String>>

    @Query(
        "SELECT * FROM tracks WHERE inLibrary = 1 AND " +
            "(title LIKE '%' || :query || '%' OR artist LIKE '%' || :query || '%' OR album LIKE '%' || :query || '%') " +
            "ORDER BY addedAt DESC"
    )
    suspend fun searchLocalLibrary(query: String): List<TrackEntity>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertTrackIgnore(track: TrackEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertTrack(track: TrackEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertTracks(tracks: List<TrackEntity>)

    @Query("UPDATE tracks SET isFavorite = :isFavorite, inLibrary = CASE WHEN :isFavorite = 1 THEN 1 ELSE inLibrary END WHERE id = :trackId")
    suspend fun setFavorite(trackId: String, isFavorite: Boolean)

    @Query("UPDATE tracks SET cachedFilePath = :cachedPath, inLibrary = CASE WHEN :cachedPath IS NOT NULL THEN 1 ELSE inLibrary END WHERE id = :trackId")
    suspend fun setCachedFilePath(trackId: String, cachedPath: String?)

    @Query("SELECT * FROM tracks WHERE cachedFilePath IS NOT NULL AND cachedFilePath != '' ORDER BY addedAt DESC")
    suspend fun getCachedTracksOnce(): List<TrackEntity>

    @Query("UPDATE tracks SET cachedFilePath = NULL WHERE id IN (:trackIds)")
    suspend fun clearCachedFilePaths(trackIds: List<String>)

    @Query("UPDATE tracks SET cachedFilePath = NULL WHERE cachedFilePath IS NOT NULL")
    suspend fun clearAllCachedFilePaths()

    @Query("UPDATE tracks SET lyricsText = :lyrics WHERE id = :trackId")
    suspend fun updateLyrics(trackId: String, lyrics: String?)

    @Query("UPDATE tracks SET lastPlayedAt = :timestamp, playCount = playCount + 1 WHERE id = :trackId")
    suspend fun markTrackPlayed(trackId: String, timestamp: Long)

    @Query("DELETE FROM tracks WHERE id = :trackId")
    suspend fun deleteTrackById(trackId: String)

    // --- Playlists ---
    @Query(
        """
        SELECT p.id, p.name, p.description, p.coverUri, p.createdAt,
               COUNT(pt.trackId) AS trackCount,
               (SELECT t.artworkUrl FROM tracks t
                INNER JOIN playlist_tracks pt2 ON t.id = pt2.trackId
                WHERE pt2.playlistId = p.id AND t.artworkUrl IS NOT NULL
                ORDER BY pt2.sortOrder ASC LIMIT 1) AS fallbackArtwork
        FROM playlists p
        LEFT JOIN playlist_tracks pt ON p.id = pt.playlistId
        GROUP BY p.id
        ORDER BY p.createdAt DESC
        """
    )
    fun observePlaylistsWithCount(): Flow<List<PlaylistWithCount>>

    @Query("SELECT * FROM playlists WHERE id = :playlistId LIMIT 1")
    fun observePlaylist(playlistId: Long): Flow<PlaylistEntity?>

    @Query(
        """
        SELECT t.* FROM tracks t
        INNER JOIN playlist_tracks pt ON t.id = pt.trackId
        WHERE pt.playlistId = :playlistId
        ORDER BY pt.sortOrder ASC, pt.addedAt DESC
        """
    )
    fun observeTracksForPlaylist(playlistId: Long): Flow<List<TrackEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertPlaylist(playlist: PlaylistEntity): Long

    @Update
    suspend fun updatePlaylist(playlist: PlaylistEntity)

    @Query("DELETE FROM playlists WHERE id = :playlistId")
    suspend fun deletePlaylist(playlistId: Long)

    @Query("SELECT COALESCE(MAX(sortOrder), -1) FROM playlist_tracks WHERE playlistId = :playlistId")
    suspend fun getMaxSortOrder(playlistId: Long): Int

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertPlaylistTrackCrossRef(crossRef: PlaylistTrackCrossRef)

    @Query("DELETE FROM playlist_tracks WHERE playlistId = :playlistId AND trackId = :trackId")
    suspend fun removeTrackFromPlaylist(playlistId: Long, trackId: String)

    @Query("UPDATE playlist_tracks SET sortOrder = :sortOrder WHERE playlistId = :playlistId AND trackId = :trackId")
    suspend fun updatePlaylistTrackOrder(playlistId: Long, trackId: String, sortOrder: Int)

    @Transaction
    suspend fun reorderPlaylistTracks(playlistId: Long, orderedTrackIds: List<String>) {
        orderedTrackIds.forEachIndexed { index, trackId ->
            updatePlaylistTrackOrder(playlistId, trackId, index)
        }
    }

    // --- OpenSubsonic / Navidrome Servers ---
    @Query("SELECT * FROM subsonic_servers ORDER BY createdAt DESC")
    fun observeSubsonicServers(): Flow<List<SubsonicServerEntity>>

    @Query("SELECT * FROM subsonic_servers WHERE isActive = 1 LIMIT 1")
    suspend fun getActiveSubsonicServer(): SubsonicServerEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertSubsonicServer(server: SubsonicServerEntity): Long

    @Query("UPDATE subsonic_servers SET isActive = CASE WHEN id = :serverId THEN 1 ELSE 0 END")
    suspend fun setActiveSubsonicServer(serverId: Long)

    @Query("DELETE FROM subsonic_servers WHERE id = :serverId")
    suspend fun deleteSubsonicServer(serverId: Long)
}
