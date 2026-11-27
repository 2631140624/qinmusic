package com.example.data.model

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

enum class MusicSourceType(
    val id: String,
    val displayName: String,
    val shortName: String,
    val description: String,
    val supportsOfflineCache: Boolean
) {
    LOCAL(
        id = "local",
        displayName = "本地曲库",
        shortName = "本地",
        description = "设备本地导入的无损与常规音频",
        supportsOfflineCache = false
    ),
    CHINESE_CATALOG(
        id = "cn_catalog",
        displayName = "华语精选曲库",
        shortName = "华语精选",
        description = "华语流行、粤语经典、民谣与国风公开试听库（自动匹配中文同步歌词）",
        supportsOfflineCache = true
    ),
    CHINESE_RADIO(
        id = "cn_radio",
        displayName = "华语开源电台",
        shortName = "华语电台",
        description = "Radio Browser 全球华语、粤语、台湾与内地 24 小时免费音乐电台",
        supportsOfflineCache = false
    ),
    CHINESE_ARCHIVE(
        id = "cn_archive",
        displayName = "民乐与华语档案",
        shortName = "民乐档案",
        description = "Internet Archive 完整免费古筝、古琴、二胡与华语公版音频馆",
        supportsOfflineCache = true
    ),
    AUDIUS(
        id = "audius",
        displayName = "Audius 独立音乐",
        shortName = "Audius",
        description = "GitHub 开源去中心化独立音乐流媒体协议",
        supportsOfflineCache = true
    ),
    INTERNET_ARCHIVE(
        id = "archive",
        displayName = "Internet Archive",
        shortName = "Archive",
        description = "国际开源公益音频档案库（含 FLAC / MP3）",
        supportsOfflineCache = true
    ),
    RADIO_BROWSER(
        id = "radio",
        displayName = "全球开源电台",
        shortName = "全球电台",
        description = "Radio Browser 全球社区开源音乐频道",
        supportsOfflineCache = false
    ),
    OPENSUBSONIC(
        id = "subsonic",
        displayName = "Navidrome / 自建",
        shortName = "自建源",
        description = "OpenSubsonic / Navidrome 个人开源音乐服务器",
        supportsOfflineCache = true
    );

    companion object {
        fun fromId(id: String): MusicSourceType =
            entries.firstOrNull { it.id == id } ?: CHINESE_CATALOG

        val onlineSources: List<MusicSourceType> = listOf(
            CHINESE_CATALOG,
            CHINESE_RADIO,
            CHINESE_ARCHIVE,
            AUDIUS,
            INTERNET_ARCHIVE,
            RADIO_BROWSER,
            OPENSUBSONIC
        )
    }
}

@Entity(tableName = "tracks")
data class TrackEntity(
    @PrimaryKey val id: String,
    val title: String,
    val artist: String,
    val album: String = "",
    val durationMs: Long = 0L,
    val artworkUrl: String? = null,
    val streamUrl: String,
    val sourceType: String = MusicSourceType.LOCAL.id,
    val audioFormat: String = "MP3",
    val cachedFilePath: String? = null,
    val isFavorite: Boolean = false,
    val inLibrary: Boolean = false,
    val lyricsText: String? = null,
    val addedAt: Long = System.currentTimeMillis(),
    val lastPlayedAt: Long = 0L,
    val playCount: Int = 0,
    val isLiveStream: Boolean = false
) {
    val source: MusicSourceType
        get() = MusicSourceType.fromId(sourceType)

    val isCachedOffline: Boolean
        get() = !cachedFilePath.isNullOrBlank()

    val isLocalFile: Boolean
        get() = sourceType == MusicSourceType.LOCAL.id

    val playableUri: String
        get() = cachedFilePath?.takeIf { it.isNotBlank() } ?: streamUrl
}

@Entity(tableName = "playlists")
data class PlaylistEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val name: String,
    val description: String = "",
    val coverUri: String? = null,
    val createdAt: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "playlist_tracks",
    primaryKeys = ["playlistId", "trackId"],
    foreignKeys = [
        ForeignKey(
            entity = PlaylistEntity::class,
            parentColumns = ["id"],
            childColumns = ["playlistId"],
            onDelete = ForeignKey.CASCADE
        ),
        ForeignKey(
            entity = TrackEntity::class,
            parentColumns = ["id"],
            childColumns = ["trackId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index("playlistId"), Index("trackId")]
)
data class PlaylistTrackCrossRef(
    val playlistId: Long,
    val trackId: String,
    val sortOrder: Int = 0,
    val addedAt: Long = System.currentTimeMillis()
)

data class PlaylistWithCount(
    val id: Long,
    val name: String,
    val description: String,
    val coverUri: String?,
    val createdAt: Long,
    @ColumnInfo(name = "trackCount") val trackCount: Int,
    @ColumnInfo(name = "fallbackArtwork") val fallbackArtwork: String?
)

@Entity(tableName = "subsonic_servers")
data class SubsonicServerEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val name: String,
    val baseUrl: String,
    val username: String,
    val password: String,
    val isActive: Boolean = true,
    val createdAt: Long = System.currentTimeMillis()
)

data class LyricLine(
    val timeMs: Long,
    val text: String,
    val translation: String? = null
)

data class ParsedLyrics(
    val lines: List<LyricLine> = emptyList(),
    val isSynced: Boolean = false,
    val isInstrumental: Boolean = false,
    val sourceLabel: String = ""
)
