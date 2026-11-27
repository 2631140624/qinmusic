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
    val supportsOfflineCache: Boolean,
    val isChineseSource: Boolean = false
) {
    LOCAL(
        id = "local",
        displayName = "本地曲库",
        shortName = "本地",
        description = "设备本地导入的无损与常规音频",
        supportsOfflineCache = false,
        isChineseSource = true
    ),
    NETEASE_PROXY(
        id = "netease_proxy",
        displayName = "网易云开源代理",
        shortName = "网易云",
        description = "MIT 开源社区协议（支持 Meting / NeteaseCloudMusicApi / GD 反向代理与扫码登录）",
        supportsOfflineCache = true,
        isChineseSource = true
    ),
    QQ_PROXY(
        id = "qq_proxy",
        displayName = "QQ 音乐开源代理",
        shortName = "QQ音乐",
        description = "MIT 开源社区协议（支持 QQMusicApi / Meting / GD 反向代理与扫码登录）",
        supportsOfflineCache = true,
        isChineseSource = true
    ),
    KUGOU_PROXY(
        id = "kugou_proxy",
        displayName = "酷狗开源代理",
        shortName = "酷狗",
        description = "MIT 开源社区协议（支持 KuGouMusicApi / Meting / GD 反向代理与扫码登录）",
        supportsOfflineCache = true,
        isChineseSource = true
    ),
    KUWO_PROXY(
        id = "kuwo_proxy",
        displayName = "酷我开源代理",
        shortName = "酷我",
        description = "GD / Meting 聚合开源反代，华语完整版曲目覆盖广、支持 320k 与无损",
        supportsOfflineCache = true,
        isChineseSource = true
    ),
    MIGU_PROXY(
        id = "migu_proxy",
        displayName = "咪咕开源代理",
        shortName = "咪咕",
        description = "GD / Meting 聚合开源反代，华语流行与经典完整曲库丰富",
        supportsOfflineCache = true,
        isChineseSource = true
    ),
    CHINESE_RADIO(
        id = "cn_radio",
        displayName = "华语开源电台",
        shortName = "华语电台",
        description = "Radio Browser 全球华语、粤语、台湾与内地 24 小时免费音乐电台",
        supportsOfflineCache = false,
        isChineseSource = true
    ),
    CHINESE_ARCHIVE(
        id = "cn_archive",
        displayName = "民乐与华语档案",
        shortName = "民乐档案",
        description = "Internet Archive 完整免费古筝、古琴、二胡与华语公版音频馆",
        supportsOfflineCache = true,
        isChineseSource = true
    ),
    CHINESE_CATALOG(
        id = "cn_catalog",
        displayName = "华语精选曲库",
        shortName = "华语精选",
        description = "华语流行、粤语经典、民谣与国风公开试听库（自动匹配中文同步歌词）",
        supportsOfflineCache = true,
        isChineseSource = true
    ),
    AUDIUS(
        id = "audius",
        displayName = "Audius 独立音乐",
        shortName = "Audius",
        description = "GitHub 开源去中心化独立音乐流媒体协议",
        supportsOfflineCache = true,
        isChineseSource = false
    ),
    INTERNET_ARCHIVE(
        id = "archive",
        displayName = "Internet Archive",
        shortName = "Archive",
        description = "国际开源公益音频档案库（含 FLAC / MP3）",
        supportsOfflineCache = true,
        isChineseSource = false
    ),
    RADIO_BROWSER(
        id = "radio",
        displayName = "全球开源电台",
        shortName = "全球电台",
        description = "Radio Browser 全球社区开源音乐频道",
        supportsOfflineCache = false,
        isChineseSource = false
    ),
    OPENSUBSONIC(
        id = "subsonic",
        displayName = "Navidrome / 自建",
        shortName = "自建源",
        description = "OpenSubsonic / Navidrome 个人开源音乐服务器",
        supportsOfflineCache = true,
        isChineseSource = true
    );

    val supportedAudioQualities: List<AudioQuality>
        get() = when (this) {
            NETEASE_PROXY,
            QQ_PROXY,
            KUWO_PROXY,
            MIGU_PROXY,
            KUGOU_PROXY,
            CHINESE_ARCHIVE,
            INTERNET_ARCHIVE,
            OPENSUBSONIC -> listOf(AudioQuality.STANDARD, AudioQuality.HIGH, AudioQuality.LOSSLESS)
            else -> emptyList()
        }

    val supportsQualitySwitching: Boolean
        get() = supportedAudioQualities.isNotEmpty()

    val qualityCapabilitySummary: String
        get() = when (this) {
            NETEASE_PROXY, QQ_PROXY, KUWO_PROXY, MIGU_PROXY, KUGOU_PROXY ->
                "支持标准 / 高音质 / 无损按需解析（曲目无无损时自动平滑降级）"
            CHINESE_ARCHIVE, INTERNET_ARCHIVE ->
                "支持优先选择无损 FLAC 原档或高音质 / 标准 MP3 流媒体"
            OPENSUBSONIC ->
                "支持服务端转码（128k / 320k）或无损原盘直出（raw）"
            CHINESE_RADIO, RADIO_BROWSER ->
                "电台直播流由电台服务器固定码率推送，不支持手动切换"
            CHINESE_CATALOG, AUDIUS ->
                "当前接口采用平台固定码率流媒体，设置将在支持切换的音源中自动生效"
            LOCAL ->
                "本地文件始终以原始音频质量播放"
        }

    companion object {
        fun fromId(id: String): MusicSourceType =
            entries.firstOrNull { it.id == id } ?: NETEASE_PROXY

        val onlineSources: List<MusicSourceType> = listOf(
            NETEASE_PROXY,
            QQ_PROXY,
            KUWO_PROXY,
            MIGU_PROXY,
            KUGOU_PROXY,
            CHINESE_RADIO,
            CHINESE_ARCHIVE,
            CHINESE_CATALOG,
            AUDIUS,
            INTERNET_ARCHIVE,
            RADIO_BROWSER,
            OPENSUBSONIC
        )

        val chineseOnlineSources: List<MusicSourceType> =
            onlineSources.filter { it.isChineseSource && it != OPENSUBSONIC }
    }
}

enum class AudioQuality(
    val bitrateKbps: Int,
    val displayName: String,
    val shortLabel: String,
    val badgeLabel: String,
    val specSummary: String,
    val detailDescription: String
) {
    STANDARD(
        bitrateKbps = 128,
        displayName = "标准音质",
        shortLabel = "标准",
        badgeLabel = "128K",
        specSummary = "128 kbps · 省流量低延迟",
        detailDescription = "适合移动网络与快速起播，流畅不卡顿"
    ),
    HIGH(
        bitrateKbps = 320,
        displayName = "高音质",
        shortLabel = "高音质",
        badgeLabel = "HQ",
        specSummary = "320 kbps · 极高码率",
        detailDescription = "接近 CD 听感的高清流媒体，细节更丰满"
    ),
    LOSSLESS(
        bitrateKbps = 999,
        displayName = "无损音质",
        shortLabel = "无损",
        badgeLabel = "FLAC",
        specSummary = "FLAC / Hi-Res · 原生无损",
        detailDescription = "优先请求无损流媒体，接口或曲目不支持时自动降级至高音质"
    );

    companion object {
        fun fromBitrate(bitrateKbps: Int): AudioQuality = when {
            bitrateKbps >= 740 -> LOSSLESS
            bitrateKbps >= 256 -> HIGH
            else -> STANDARD
        }
    }
}

enum class OpenProxyProtocol(
    val id: String,
    val displayName: String,
    val licenseBadge: String,
    val defaultEndpoint: String,
    val hint: String
) {
    GDSTUDIO(
        id = "gdstudio",
        displayName = "GD 聚合代理接口",
        licenseBadge = "社区开源代理",
        defaultEndpoint = "https://music-api.gdstudio.xyz/api.php",
        hint = "支持网易云/酷狗/酷我，支持 320k 与无损解析"
    ),
    METING(
        id = "meting",
        displayName = "Meting API",
        licenseBadge = "MIT License",
        defaultEndpoint = "https://api.injahow.cn/meting/",
        hint = "GitHub metowolf/Meting 标准歌单与直链协议"
    ),
    NETEASE_ENHANCED(
        id = "netease_enhanced",
        displayName = "NeteaseCloudMusicApi",
        licenseBadge = "MIT License",
        defaultEndpoint = "https://netease-cloud-music-api.vercel.app",
        hint = "NeteaseCloudMusicApiEnhanced 自建反代（支持扫码登录解锁完整版）"
    ),
    QQ_MUSIC_API(
        id = "qq_music_api",
        displayName = "QQMusicApi",
        licenseBadge = "MIT License",
        defaultEndpoint = "https://qq-music-api.vercel.app",
        hint = "jsososo/QQMusicApi · Rain120/qq-music-api 自建反代（支持扫码/Cookie登录）"
    ),
    KUGOU_API(
        id = "kugou_api",
        displayName = "KuGouMusicApi",
        licenseBadge = "MIT License",
        defaultEndpoint = "https://kugou-music-api.vercel.app",
        hint = "MakcRe/KuGouMusicApi 自建反代（支持扫码登录解锁完整版）"
    );

    companion object {
        fun fromId(id: String): OpenProxyProtocol =
            entries.firstOrNull { it.id == id } ?: GDSTUDIO

        val neteaseSupported: List<OpenProxyProtocol> = listOf(GDSTUDIO, METING, NETEASE_ENHANCED)
        val qqSupported: List<OpenProxyProtocol> = listOf(GDSTUDIO, METING, QQ_MUSIC_API)
        val kugouSupported: List<OpenProxyProtocol> = listOf(GDSTUDIO, METING, KUGOU_API)
        val kuwoMiguSupported: List<OpenProxyProtocol> = listOf(GDSTUDIO, METING)
    }
}

enum class ProxyPlatform(
    val id: String,
    val displayName: String,
    val shortName: String,
    val sourceType: MusicSourceType,
    val loginProtocol: OpenProxyProtocol,
    val appLaunchUri: String,
    val webLoginUrl: String,
    val cookieExample: String,
    val supportsAccountLogin: Boolean = true
) {
    NETEASE(
        id = "netease",
        displayName = "网易云音乐",
        shortName = "网易云",
        sourceType = MusicSourceType.NETEASE_PROXY,
        loginProtocol = OpenProxyProtocol.NETEASE_ENHANCED,
        appLaunchUri = "orpheus://",
        webLoginUrl = "https://music.163.com/#/login",
        cookieExample = "MUSIC_U=xxxx; __csrf=xxxx",
        supportsAccountLogin = true
    ),
    QQ(
        id = "tencent",
        displayName = "QQ 音乐",
        shortName = "QQ音乐",
        sourceType = MusicSourceType.QQ_PROXY,
        loginProtocol = OpenProxyProtocol.QQ_MUSIC_API,
        appLaunchUri = "qqmusic://",
        webLoginUrl = "https://y.qq.com/",
        cookieExample = "uin=xxxx; qm_keyst=xxxx",
        supportsAccountLogin = true
    ),
    KUGOU(
        id = "kugou",
        displayName = "酷狗音乐",
        shortName = "酷狗",
        sourceType = MusicSourceType.KUGOU_PROXY,
        loginProtocol = OpenProxyProtocol.KUGOU_API,
        appLaunchUri = "kugou://",
        webLoginUrl = "https://www.kugou.com/",
        cookieExample = "token=xxxx; userid=xxxx",
        supportsAccountLogin = true
    ),
    KUWO(
        id = "kuwo",
        displayName = "酷我音乐",
        shortName = "酷我",
        sourceType = MusicSourceType.KUWO_PROXY,
        loginProtocol = OpenProxyProtocol.GDSTUDIO,
        appLaunchUri = "kwplayer://",
        webLoginUrl = "https://www.kuwo.cn/",
        cookieExample = "",
        supportsAccountLogin = false
    ),
    MIGU(
        id = "migu",
        displayName = "咪咕音乐",
        shortName = "咪咕",
        sourceType = MusicSourceType.MIGU_PROXY,
        loginProtocol = OpenProxyProtocol.GDSTUDIO,
        appLaunchUri = "migumusic://",
        webLoginUrl = "https://music.migu.cn/",
        cookieExample = "",
        supportsAccountLogin = false
    );

    companion object {
        val loginSupported: List<ProxyPlatform> = entries.filter { it.supportsAccountLogin }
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
    val sourceLabel: String = "",
    val hasTranslation: Boolean = lines.any { !it.translation.isNullOrBlank() }
)
