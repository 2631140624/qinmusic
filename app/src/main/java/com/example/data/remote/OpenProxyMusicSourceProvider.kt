package com.example.data.remote

import android.net.Uri
import com.example.data.local.MusicSourceConfigManager
import com.example.data.model.MusicSourceType
import com.example.data.model.OpenProxyProtocol
import com.example.data.model.ParsedLyrics
import com.example.data.model.ProxyPlatform
import com.example.data.model.TrackEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder

/**
 * Native Kotlin client for MIT-licensed open-source Chinese music reverse-proxy APIs:
 * - GDStudio Open Proxy (`types=search|url|pic|lyric`, supports netease / tencent / kugou)
 * - Meting API (`metowolf/Meting` / `injahow/meting-api` — MIT License)
 * - NeteaseCloudMusicApiEnhanced (`NeteaseCloudMusicApiEnhanced/api-enhanced` — MIT License)
 * - QQMusicApi (`jsososo/QQMusicApi` / `Rain120/qq-music-api` — MIT License)
 * - KuGouMusicApi (`MakcRe/KuGouMusicApi` — MIT License)
 *
 * Automatically injects persisted platform Cookies so logged-in accounts unlock full tracks.
 */
class OpenProxyMusicSourceProvider(
    override val sourceType: MusicSourceType,
    private val okHttpClient: OkHttpClient,
    private val configManager: MusicSourceConfigManager
) : MusicSourceProvider {

    private val platform: ProxyPlatform
        get() = when (sourceType) {
            MusicSourceType.QQ_PROXY -> ProxyPlatform.QQ
            MusicSourceType.KUGOU_PROXY -> ProxyPlatform.KUGOU
            MusicSourceType.KUWO_PROXY -> ProxyPlatform.KUWO
            MusicSourceType.MIGU_PROXY -> ProxyPlatform.MIGU
            else -> ProxyPlatform.NETEASE
        }

    private val platformKey: String
        get() = platform.id // "netease", "tencent", "kugou", "kuwo", "migu"

    override fun getGenres(): List<String> = when (sourceType) {
        MusicSourceType.NETEASE_PROXY -> listOf("热歌榜", "新歌榜", "华语精选", "粤语经典", "民谣独立", "国风古韵", "轻音乐")
        MusicSourceType.QQ_PROXY -> listOf("QQ热歌", "华语流行", "粤语经典", "说唱R&B", "国风古韵", "影视金曲", "轻音乐")
        MusicSourceType.KUWO_PROXY -> listOf("酷我热歌", "华语流行", "粤语经典", "民谣独立", "国风古韵", "经典老歌", "轻音乐")
        MusicSourceType.MIGU_PROXY -> listOf("咪咕热歌", "华语精选", "粤语金曲", "影视金曲", "国风古韵", "经典老歌")
        else -> listOf("酷狗热歌", "华语流行", "粤语金曲", "古风国潮", "经典老歌", "纯音乐")
    }

    override suspend fun getFeatured(genre: String?): Result<List<TrackEntity>> = withContext(Dispatchers.IO) {
        val cfg = configManager.currentConfig().proxySettings
        val protocol = cfg.protocolFor(platform)
        val baseUrl = cfg.baseUrlFor(platform)
        val cookie = cfg.accountFor(platform).cookie

        val primaryResult = runCatching {
            fetchFeaturedByProtocol(protocol, baseUrl, genre, cookie)
        }
        if (primaryResult.isSuccess && primaryResult.getOrNull()?.isNotEmpty() == true) {
            return@withContext primaryResult
        }

        // Graceful fallback between open-source community proxies when using default public endpoints
        if (protocol == OpenProxyProtocol.GDSTUDIO && baseUrl == OpenProxyProtocol.GDSTUDIO.defaultEndpoint) {
            val metingFallback = runCatching {
                fetchFeaturedByProtocol(OpenProxyProtocol.METING, OpenProxyProtocol.METING.defaultEndpoint, genre, cookie)
            }
            if (metingFallback.isSuccess && metingFallback.getOrNull()?.isNotEmpty() == true) {
                return@withContext metingFallback
            }
        } else if (protocol == OpenProxyProtocol.METING && baseUrl == OpenProxyProtocol.METING.defaultEndpoint) {
            val gdFallback = runCatching {
                fetchFeaturedByProtocol(OpenProxyProtocol.GDSTUDIO, OpenProxyProtocol.GDSTUDIO.defaultEndpoint, genre, cookie)
            }
            if (gdFallback.isSuccess && gdFallback.getOrNull()?.isNotEmpty() == true) {
                return@withContext gdFallback
            }
        }

        primaryResult
    }

    override suspend fun search(query: String): Result<List<TrackEntity>> = withContext(Dispatchers.IO) {
        val clean = query.trim()
        if (clean.isBlank()) return@withContext Result.success(emptyList())

        val cfg = configManager.currentConfig().proxySettings
        val protocol = cfg.protocolFor(platform)
        val baseUrl = cfg.baseUrlFor(platform)
        val cookie = cfg.accountFor(platform).cookie

        val primaryResult = runCatching {
            searchByProtocol(protocol, baseUrl, clean, cookie)
        }
        if (primaryResult.isSuccess && primaryResult.getOrNull()?.isNotEmpty() == true) {
            return@withContext primaryResult
        }

        if (protocol == OpenProxyProtocol.GDSTUDIO && baseUrl == OpenProxyProtocol.GDSTUDIO.defaultEndpoint) {
            val fallback = runCatching {
                searchByProtocol(OpenProxyProtocol.METING, OpenProxyProtocol.METING.defaultEndpoint, clean, cookie)
            }
            if (fallback.isSuccess && fallback.getOrNull()?.isNotEmpty() == true) {
                return@withContext fallback
            }
        }
        primaryResult
    }

    /**
     * Resolves lazy `qingyin-proxy://` URIs into a fresh playable HTTP/HTTPS audio stream URL.
     */
    suspend fun resolvePlayableUrl(track: TrackEntity): String? = withContext(Dispatchers.IO) {
        if (!track.streamUrl.startsWith(PROXY_SCHEME)) {
            return@withContext track.streamUrl
        }
        val uri = Uri.parse(track.streamUrl)
        val protoId = uri.host.orEmpty()
        val uriPlatform = uri.pathSegments.getOrNull(0).orEmpty()
        val songId = uri.pathSegments.getOrNull(1).orEmpty()
        val explicitBase = uri.getQueryParameter("base")
        val cfg = configManager.currentConfig().proxySettings
        val bitrate = cfg.preferredBitrate
        val cookie = cfg.accountFor(platform).cookie

        when (protoId) {
            OpenProxyProtocol.GDSTUDIO.id -> {
                val base = explicitBase ?: cfg.baseUrlFor(platform)
                resolveGdStudioUrl(base, uriPlatform, songId, bitrate)
            }

            OpenProxyProtocol.NETEASE_ENHANCED.id -> {
                val base = explicitBase ?: cfg.neteaseBaseUrl
                resolveNeteaseEnhancedUrl(base, songId, bitrate, cfg.neteaseAccount.cookie)
            }

            OpenProxyProtocol.QQ_MUSIC_API.id -> {
                val base = explicitBase ?: cfg.qqBaseUrl
                QqMusicApiAdapter.resolvePlayableUrl(base, songId, bitrate, cfg.qqAccount.cookie, ::executeGet)
            }

            OpenProxyProtocol.KUGOU_API.id -> {
                val base = explicitBase ?: cfg.kugouBaseUrl
                resolveKugouApiUrl(base, songId, cfg.kugouAccount.cookie.ifBlank { cookie })
            }

            else -> null
        }
    }

    /**
     * Fetches synchronized Chinese lyrics (with bilingual translation when available)
     * directly from the open-source proxy before falling back to LRCLIB.
     */
    suspend fun fetchProxyLyrics(track: TrackEntity): Pair<ParsedLyrics, String?>? = withContext(Dispatchers.IO) {
        if (!track.streamUrl.startsWith(PROXY_SCHEME)) return@withContext null
        val uri = Uri.parse(track.streamUrl)
        val protoId = uri.host.orEmpty()
        val uriPlatform = uri.pathSegments.getOrNull(0).orEmpty()
        val songId = uri.pathSegments.getOrNull(1).orEmpty()
        val lyricId = uri.getQueryParameter("lyric")?.takeIf { it.isNotBlank() } ?: songId
        val explicitBase = uri.getQueryParameter("base")
        val cfg = configManager.currentConfig().proxySettings

        runCatching {
            when (protoId) {
                OpenProxyProtocol.GDSTUDIO.id -> {
                    val base = explicitBase ?: cfg.baseUrlFor(platform)
                    val url = base.toHttpUrlOrNull()?.newBuilder()
                        ?.addQueryParameter("types", "lyric")
                        ?.addQueryParameter("source", uriPlatform)
                        ?.addQueryParameter("id", lyricId)
                        ?.build() ?: return@runCatching null
                    val obj = JSONObject(executeGet(url.toString()))
                    val rawLrc = obj.optString("lyric").takeIf { it.isNotBlank() && it != "null" }
                    val tLrc = obj.optString("tlyric").takeIf { it.isNotBlank() && it != "null" }
                    val mergedRaw = mergeOriginalAndTranslation(rawLrc, tLrc) ?: return@runCatching null
                    LrcParser.parse(mergedRaw, sourceLabel = "${sourceType.shortName}开源同步歌词") to mergedRaw
                }

                OpenProxyProtocol.NETEASE_ENHANCED.id -> {
                    val base = (explicitBase ?: cfg.neteaseBaseUrl).trimEnd('/')
                    val obj = JSONObject(executeGet("$base/lyric?id=$songId", cfg.neteaseAccount.cookie))
                    val rawLrc = obj.optJSONObject("lrc")?.optString("lyric")
                        ?.takeIf { it.isNotBlank() && it != "null" }
                    val tLrc = obj.optJSONObject("tlyric")?.optString("lyric")
                        ?.takeIf { it.isNotBlank() && it != "null" }
                    val mergedRaw = mergeOriginalAndTranslation(rawLrc, tLrc) ?: return@runCatching null
                    LrcParser.parse(mergedRaw, sourceLabel = "网易云开源代理歌词") to mergedRaw
                }

                OpenProxyProtocol.QQ_MUSIC_API.id -> {
                    val base = explicitBase ?: cfg.qqBaseUrl
                    QqMusicApiAdapter.fetchLyrics(base, songId, cfg.qqAccount.cookie, ::executeGet)
                }

                OpenProxyProtocol.KUGOU_API.id -> {
                    val base = (explicitBase ?: cfg.kugouBaseUrl).trimEnd('/')
                    val obj = JSONObject(executeGet("$base/search/lyric?hash=$songId", cfg.kugouAccount.cookie))
                    val candidates = obj.optJSONArray("candidates") ?: return@runCatching null
                    val first = candidates.optJSONObject(0) ?: return@runCatching null
                    val id = first.optString("id")
                    val key = first.optString("accesskey")
                    if (id.isBlank() || key.isBlank()) return@runCatching null
                    val lrcObj = JSONObject(
                        executeGet("$base/lyric?id=$id&accesskey=$key&fmt=lrc&decode=true", cfg.kugouAccount.cookie)
                    )
                    val decoded = lrcObj.optString("decodeContent").takeIf { it.isNotBlank() } ?: return@runCatching null
                    LrcParser.parse(decoded, sourceLabel = "酷狗开源代理歌词") to decoded
                }

                else -> null
            }
        }.getOrNull()
    }

    /**
     * Health-check helper for the Source Configuration Manager UI.
     */
    suspend fun pingProxyEndpoint(
        protocol: OpenProxyProtocol,
        baseUrl: String
    ): Result<Pair<Long, String>> = withContext(Dispatchers.IO) {
        runCatching {
            val cleanBase = normalizeBaseUrl(baseUrl)
            val start = System.currentTimeMillis()
            val probeUrl = when (protocol) {
                OpenProxyProtocol.GDSTUDIO -> cleanBase.toHttpUrlOrNull()?.newBuilder()
                    ?.addQueryParameter("types", "search")
                    ?.addQueryParameter("source", platformKey)
                    ?.addQueryParameter("name", "周杰伦")
                    ?.addQueryParameter("count", "2")
                    ?.addQueryParameter("pages", "1")
                    ?.build()?.toString()

                OpenProxyProtocol.METING -> cleanBase.toHttpUrlOrNull()?.newBuilder()
                    ?.addQueryParameter("server", platformKey)
                    ?.addQueryParameter("type", "search")
                    ?.addQueryParameter("id", "周杰伦")
                    ?.build()?.toString()

                OpenProxyProtocol.NETEASE_ENHANCED -> "${cleanBase.trimEnd('/')}/search/hot"
                OpenProxyProtocol.QQ_MUSIC_API -> "${cleanBase.trimEnd('/')}/search?key=${URLEncoder.encode("周杰伦", "UTF-8")}&t=0&pageSize=1"
                OpenProxyProtocol.KUGOU_API -> "${cleanBase.trimEnd('/')}/top/song"
            } ?: throw IllegalArgumentException("代理地址格式不正确，请以 https:// 或 http:// 开头")

            val body = executeGet(probeUrl)
            val elapsed = (System.currentTimeMillis() - start).coerceAtLeast(1L)
            if (body.isBlank()) throw IllegalStateException("返回内容为空")
            elapsed to "连接正常 (${elapsed}ms · ${protocol.displayName})"
        }
    }

    // --- Protocol Dispatch ---
    private fun fetchFeaturedByProtocol(
        protocol: OpenProxyProtocol,
        baseUrl: String,
        genre: String?,
        cookie: String
    ): List<TrackEntity> {
        val cleanBase = normalizeBaseUrl(baseUrl)
        return when (protocol) {
            OpenProxyProtocol.GDSTUDIO -> searchGdStudio(cleanBase, platformKey, genreToChineseQuery(genre))
            OpenProxyProtocol.METING -> {
                if (platform == ProxyPlatform.NETEASE) {
                    fetchMetingPlaylist(cleanBase, "netease", genreToNeteasePlaylistId(genre))
                } else {
                    searchMeting(cleanBase, platformKey, genreToChineseQuery(genre))
                }
            }
            OpenProxyProtocol.NETEASE_ENHANCED -> fetchNeteaseEnhancedPlaylist(cleanBase, genreToNeteasePlaylistId(genre), cookie)
            OpenProxyProtocol.QQ_MUSIC_API -> QqMusicApiAdapter.search(cleanBase, genreToChineseQuery(genre), cookie, ::executeGet)
            OpenProxyProtocol.KUGOU_API -> {
                if (genre.isNullOrBlank() || genre == "酷狗热歌") {
                    fetchKugouApiTopSongs(cleanBase, cookie)
                } else {
                    searchKugouApi(cleanBase, genreToChineseQuery(genre), cookie)
                }
            }
        }
    }

    private fun searchByProtocol(
        protocol: OpenProxyProtocol,
        baseUrl: String,
        query: String,
        cookie: String
    ): List<TrackEntity> {
        val cleanBase = normalizeBaseUrl(baseUrl)
        return when (protocol) {
            OpenProxyProtocol.GDSTUDIO -> searchGdStudio(cleanBase, platformKey, query)
            OpenProxyProtocol.METING -> searchMeting(cleanBase, platformKey, query)
            OpenProxyProtocol.NETEASE_ENHANCED -> searchNeteaseEnhanced(cleanBase, query, cookie)
            OpenProxyProtocol.QQ_MUSIC_API -> QqMusicApiAdapter.search(cleanBase, query, cookie, ::executeGet)
            OpenProxyProtocol.KUGOU_API -> searchKugouApi(cleanBase, query, cookie)
        }
    }

    // --- 1. GDStudio Protocol ---
    private fun searchGdStudio(baseUrl: String, source: String, query: String): List<TrackEntity> {
        val url = baseUrl.toHttpUrlOrNull()?.newBuilder()
            ?.addQueryParameter("types", "search")
            ?.addQueryParameter("source", source)
            ?.addQueryParameter("name", query)
            ?.addQueryParameter("count", "25")
            ?.addQueryParameter("pages", "1")
            ?.build() ?: throw IllegalArgumentException("无效的代理地址：$baseUrl")

        val array = JSONArray(executeGet(url.toString()))
        val encodedBase = URLEncoder.encode(baseUrl, "UTF-8")
        val results = mutableListOf<TrackEntity>()
        for (i in 0 until array.length()) {
            val obj = array.optJSONObject(i) ?: continue
            val id = obj.optString("id").takeIf { it.isNotBlank() } ?: continue
            val title = obj.optString("name").takeIf { it.isNotBlank() } ?: continue
            val artist = parseArtistsField(obj.opt("artist")).ifBlank { "华语音乐人" }
            val album = obj.optString("album").takeIf { it.isNotBlank() } ?: sourceType.displayName
            val picId = obj.optString("pic_id")
            val lyricId = obj.optString("lyric_id").ifBlank { id }
            val lazyStreamUri = "$PROXY_SCHEME${OpenProxyProtocol.GDSTUDIO.id}/$source/$id?lyric=$lyricId&base=$encodedBase"

            results.add(
                TrackEntity(
                    id = "${sourceType.id}_gd_${source}_$id",
                    title = title,
                    artist = artist,
                    album = album,
                    durationMs = 0L,
                    artworkUrl = picId.takeIf { it.startsWith("http") },
                    streamUrl = lazyStreamUri,
                    sourceType = sourceType.id,
                    audioFormat = "HQ",
                    inLibrary = false
                )
            )
        }
        return results
    }

    private fun resolveGdStudioUrl(baseUrl: String, source: String, id: String, bitrate: Int): String? {
        val url = baseUrl.toHttpUrlOrNull()?.newBuilder()
            ?.addQueryParameter("types", "url")
            ?.addQueryParameter("source", source)
            ?.addQueryParameter("id", id)
            ?.addQueryParameter("br", bitrate.toString())
            ?.build() ?: return null
        val obj = JSONObject(executeGet(url.toString()))
        return obj.optString("url").takeIf { it.startsWith("http") }
    }

    // --- 2. Meting API (MIT License) ---
    private fun fetchMetingPlaylist(baseUrl: String, server: String, playlistId: String): List<TrackEntity> {
        val url = baseUrl.toHttpUrlOrNull()?.newBuilder()
            ?.addQueryParameter("server", server)
            ?.addQueryParameter("type", "playlist")
            ?.addQueryParameter("id", playlistId)
            ?.build() ?: throw IllegalArgumentException("无效的 Meting 地址：$baseUrl")
        return parseMetingTrackArray(executeGet(url.toString()), server)
    }

    private fun searchMeting(baseUrl: String, server: String, query: String): List<TrackEntity> {
        val url = baseUrl.toHttpUrlOrNull()?.newBuilder()
            ?.addQueryParameter("server", server)
            ?.addQueryParameter("type", "search")
            ?.addQueryParameter("id", query)
            ?.build() ?: throw IllegalArgumentException("无效的 Meting 地址：$baseUrl")
        return parseMetingTrackArray(executeGet(url.toString()), server)
    }

    private fun parseMetingTrackArray(body: String, server: String): List<TrackEntity> {
        val trimmed = body.trim()
        if (!trimmed.startsWith("[")) throw IllegalStateException("Meting 代理未返回有效曲目列表")
        val array = JSONArray(trimmed)
        val results = mutableListOf<TrackEntity>()
        for (i in 0 until minOf(array.length(), 30)) {
            val obj = array.optJSONObject(i) ?: continue
            val title = obj.optString("name").ifBlank { obj.optString("title") }.takeIf { it.isNotBlank() } ?: continue
            val artist = obj.optString("artist").ifBlank { obj.optString("author") }.ifBlank { "华语音乐人" }
            val streamUrl = obj.optString("url").takeIf { it.startsWith("http") } ?: continue
            val picUrl = obj.optString("pic").takeIf { it.startsWith("http") }
            val stableHash = "${server}_${title}_${artist}".hashCode()

            results.add(
                TrackEntity(
                    id = "${sourceType.id}_mt_$stableHash",
                    title = title,
                    artist = artist,
                    album = sourceType.displayName,
                    durationMs = 0L,
                    artworkUrl = picUrl,
                    streamUrl = streamUrl,
                    sourceType = sourceType.id,
                    audioFormat = "MP3",
                    inLibrary = false
                )
            )
        }
        return results
    }

    // --- 3. NeteaseCloudMusicApiEnhanced (MIT License) ---
    private fun fetchNeteaseEnhancedPlaylist(baseUrl: String, playlistId: String, cookie: String): List<TrackEntity> {
        val root = JSONObject(executeGet("${baseUrl.trimEnd('/')}/playlist/track/all?id=$playlistId&limit=30", cookie))
        val songs = root.optJSONArray("songs") ?: return emptyList()
        return parseNeteaseSongs(baseUrl, songs)
    }

    private fun searchNeteaseEnhanced(baseUrl: String, query: String, cookie: String): List<TrackEntity> {
        val encoded = URLEncoder.encode(query, "UTF-8")
        val root = JSONObject(executeGet("${baseUrl.trimEnd('/')}/cloudsearch?keywords=$encoded&type=1&limit=25", cookie))
        val songs = root.optJSONObject("result")?.optJSONArray("songs") ?: return emptyList()
        return parseNeteaseSongs(baseUrl, songs)
    }

    private fun parseNeteaseSongs(baseUrl: String, songs: JSONArray): List<TrackEntity> {
        val encodedBase = URLEncoder.encode(baseUrl, "UTF-8")
        val results = mutableListOf<TrackEntity>()
        for (i in 0 until songs.length()) {
            val song = songs.optJSONObject(i) ?: continue
            val id = song.optLong("id", 0L).takeIf { it > 0L }?.toString() ?: continue
            val title = song.optString("name").takeIf { it.isNotBlank() } ?: continue
            val arArray = song.optJSONArray("ar")
            val artist = buildString {
                if (arArray != null) {
                    for (j in 0 until arArray.length()) {
                        val name = arArray.optJSONObject(j)?.optString("name")
                        if (!name.isNullOrBlank()) {
                            if (isNotEmpty()) append(" / ")
                            append(name)
                        }
                    }
                }
            }.ifBlank { "网易云音乐人" }
            val alObj = song.optJSONObject("al")
            val album = alObj?.optString("name")?.takeIf { it.isNotBlank() } ?: "网易云音乐"
            val picUrl = alObj?.optString("picUrl")?.takeIf { it.startsWith("http") }
                ?.replace("http://", "https://")
            val durationMs = song.optLong("dt", 0L)

            results.add(
                TrackEntity(
                    id = "netease_api_$id",
                    title = title,
                    artist = artist,
                    album = album,
                    durationMs = durationMs,
                    artworkUrl = picUrl,
                    streamUrl = "$PROXY_SCHEME${OpenProxyProtocol.NETEASE_ENHANCED.id}/netease/$id?base=$encodedBase",
                    sourceType = MusicSourceType.NETEASE_PROXY.id,
                    audioFormat = "HQ",
                    inLibrary = false
                )
            )
        }
        return results
    }

    private fun resolveNeteaseEnhancedUrl(baseUrl: String, songId: String, bitrate: Int, cookie: String): String? {
        val cleanBase = baseUrl.trimEnd('/')
        val level = when {
            bitrate >= 999 -> "hires"
            bitrate >= 740 -> "lossless"
            bitrate >= 320 -> "exhigh"
            else -> "standard"
        }
        val cookieQuery = if (cookie.isNotBlank()) "&cookie=${URLEncoder.encode(cookie, "UTF-8")}" else ""
        runCatching {
            val obj = JSONObject(executeGet("$cleanBase/song/url/v1?id=$songId&level=$level$cookieQuery", cookie))
            val url = obj.optJSONArray("data")?.optJSONObject(0)?.optString("url")
            if (!url.isNullOrBlank() && url.startsWith("http")) return url.replace("http://", "https://")
        }
        return runCatching {
            val obj = JSONObject(executeGet("$cleanBase/song/url?id=$songId&br=${bitrate * 1000}$cookieQuery", cookie))
            obj.optJSONArray("data")?.optJSONObject(0)?.optString("url")
                ?.takeIf { it.startsWith("http") }
                ?.replace("http://", "https://")
        }.getOrNull()
    }

    // --- 4. KuGouMusicApi (MIT License) ---
    private fun fetchKugouApiTopSongs(baseUrl: String, cookie: String): List<TrackEntity> {
        val root = JSONObject(executeGet("${baseUrl.trimEnd('/')}/top/song", cookie))
        val lists = root.optJSONArray("data") ?: return emptyList()
        return parseKugouList(baseUrl, lists)
    }

    private fun searchKugouApi(baseUrl: String, query: String, cookie: String): List<TrackEntity> {
        val encoded = URLEncoder.encode(query, "UTF-8")
        val root = JSONObject(executeGet("${baseUrl.trimEnd('/')}/search?keywords=$encoded&pagesize=25", cookie))
        val lists = root.optJSONObject("data")?.optJSONArray("lists") ?: return emptyList()
        return parseKugouList(baseUrl, lists)
    }

    private fun parseKugouList(baseUrl: String, lists: JSONArray): List<TrackEntity> {
        val encodedBase = URLEncoder.encode(baseUrl, "UTF-8")
        val results = mutableListOf<TrackEntity>()
        for (i in 0 until lists.length()) {
            val item = lists.optJSONObject(i) ?: continue
            val hash = item.optString("FileHash").ifBlank { item.optString("hash") }
                .takeIf { it.isNotBlank() } ?: continue
            val title = item.optString("SongName").ifBlank { item.optString("songname") }
                .replace("<em>", "").replace("</em>", "")
                .takeIf { it.isNotBlank() } ?: continue
            val artist = item.optString("SingerName").ifBlank { item.optString("author_name") }
                .replace("<em>", "").replace("</em>", "")
                .ifBlank { "酷狗音乐人" }
            val album = item.optString("AlbumName").ifBlank { item.optString("album_name") }
                .ifBlank { "酷狗音乐" }
            val durationSec = item.optLong("Duration", item.optLong("timelength", 0L))
            val durationMs = if (durationSec > 10_000L) durationSec else durationSec * 1000L
            val img = item.optString("Image").ifBlank { item.optString("sizable_cover") }
                .replace("{size}", "400")
                .takeIf { it.startsWith("http") }

            results.add(
                TrackEntity(
                    id = "kugou_api_$hash",
                    title = title,
                    artist = artist,
                    album = album,
                    durationMs = durationMs,
                    artworkUrl = img,
                    streamUrl = "$PROXY_SCHEME${OpenProxyProtocol.KUGOU_API.id}/kugou/$hash?base=$encodedBase",
                    sourceType = MusicSourceType.KUGOU_PROXY.id,
                    audioFormat = "HQ",
                    inLibrary = false
                )
            )
        }
        return results
    }

    private fun resolveKugouApiUrl(baseUrl: String, hash: String, cookie: String): String? {
        val cookieSuffix = if (cookie.isNotBlank()) "&cookie=${URLEncoder.encode(cookie, "UTF-8")}" else ""
        val root = JSONObject(executeGet("${baseUrl.trimEnd('/')}/song/url?hash=$hash$cookieSuffix", cookie))
        val directUrl = root.optJSONArray("url")?.optString(0)
            ?: root.optJSONObject("data")?.optString("play_url")
            ?: root.optString("url")
        return directUrl?.takeIf { it.startsWith("http") }
    }

    // --- Helpers ---
    private fun executeGet(url: String, cookie: String? = null): String {
        val builder = Request.Builder()
            .url(url)
            .header("User-Agent", "Mozilla/5.0 (Linux; Android 14) QingYinPlayer/1.0")
            .header("Accept", "application/json, text/plain, */*")
        if (!cookie.isNullOrBlank()) {
            builder.header("Cookie", cookie)
        }
        okHttpClient.newCall(builder.build()).execute().use { resp ->
            if (!resp.isSuccessful) {
                throw IllegalStateException("${sourceType.displayName}请求失败 (HTTP ${resp.code})，可在右上角「音源设置」切换协议或自建反代地址")
            }
            return resp.body?.string().orEmpty()
        }
    }

    private fun parseArtistsField(raw: Any?): String = when (raw) {
        is JSONArray -> (0 until raw.length()).mapNotNull { raw.optString(it).takeIf(String::isNotBlank) }
            .joinToString(" / ")
        is String -> raw
        else -> ""
    }

    private fun normalizeBaseUrl(raw: String): String {
        val trimmed = raw.trim()
        return if (trimmed.startsWith("http://") || trimmed.startsWith("https://")) trimmed else "https://$trimmed"
    }

    private fun genreToChineseQuery(genre: String?): String = when (genre) {
        "新歌榜" -> "2025 华语新歌"
        "华语精选", "华语流行" -> "周杰伦 林俊杰 邓紫棋"
        "粤语经典", "粤语金曲" -> "陈奕迅 张国荣 粤语"
        "说唱R&B" -> "陶喆 方大同 华语R&B"
        "民谣独立" -> "毛不易 房东的猫 赵雷"
        "国风古韵", "古风国潮" -> "国风 许嵩 银临"
        "影视金曲" -> "华语 电影 主题曲"
        "轻音乐", "纯音乐" -> "钢琴 轻音乐 纯音乐"
        "经典老歌" -> "华语 经典老歌"
        else -> "热门 华语流行"
    }

    private fun genreToNeteasePlaylistId(genre: String?): String = when (genre) {
        "新歌榜" -> "3779629"
        "粤语经典" -> "2884035"
        "民谣独立" -> "19723756"
        "国风古韵" -> "5059642708"
        "轻音乐" -> "71385702"
        else -> "3778678"
    }

    private fun mergeOriginalAndTranslation(original: String?, translation: String?): String? {
        if (original.isNullOrBlank()) return translation
        if (translation.isNullOrBlank()) return original
        return "$original\n$translation"
    }

    companion object {
        const val PROXY_SCHEME = "qingyin-proxy://"
    }
}
