package com.example.data.remote

import android.net.Uri
import com.example.data.local.MusicSourceConfigManager
import com.example.data.model.AudioQuality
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
 * - GDStudio Open Proxy (`types=search|url|pic|lyric`, supports netease / tencent / kugou / kuwo / migu / joox)
 * - Meting API (`metowolf/Meting` / `injahow/meting-api` — MIT License)
 * - NeteaseCloudMusicApiEnhanced (`NeteaseCloudMusicApiEnhanced/api-enhanced` — MIT License)
 * - QQMusicApi (`jsososo/QQMusicApi` / `Rain120/qq-music-api` — MIT License)
 * - KuGouMusicApi (`MakcRe/KuGouMusicApi` — MIT License)
 *
 * Includes multi-node automatic failover, HTTP Range reachability verification, and cross-source
 * smart matching when a song is VIP-restricted or temporarily unavailable on its original platform.
 */
class OpenProxyMusicSourceProvider(
    override val sourceType: MusicSourceType,
    private val okHttpClient: OkHttpClient,
    private val configManager: MusicSourceConfigManager,
    private val proxyAutoProber: ProxyAutoProber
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

        // Failover across remaining public community nodes for this platform
        for (candidate in proxyAutoProber.candidatesFor(platform)) {
            if (candidate.protocol == protocol && candidate.baseUrl.equals(baseUrl, ignoreCase = true)) {
                continue
            }
            val fallback = runCatching {
                fetchFeaturedByProtocol(candidate.protocol, candidate.baseUrl, genre, cookie)
            }
            if (fallback.isSuccess && fallback.getOrNull()?.isNotEmpty() == true) {
                return@withContext fallback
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

        // Standard Meting nodes often omit type=search; automatically fall back to GDStudio & alternate nodes
        for (candidate in proxyAutoProber.candidatesFor(platform)) {
            if (candidate.protocol == protocol && candidate.baseUrl.equals(baseUrl, ignoreCase = true)) {
                continue
            }
            val fallback = runCatching {
                searchByProtocol(candidate.protocol, candidate.baseUrl, clean, cookie)
            }
            if (fallback.isSuccess && fallback.getOrNull()?.isNotEmpty() == true) {
                return@withContext fallback
            }
        }
        primaryResult
    }

    /**
     * Resolves lazy `qingyin-proxy://` URIs into a verified, reachable HTTP/HTTPS audio stream URL.
     * Automatically falls back across bitrates, alternate Meting mirrors, and cross-platform GDStudio
     * full-track matching if the primary track URL is empty, VIP-blocked, or returns 403/404.
     */
    suspend fun resolvePlayableUrl(
        track: TrackEntity,
        excludeUrl: String? = null
    ): String? = withContext(Dispatchers.IO) {
        val cfg = configManager.currentConfig().proxySettings
        val quality = cfg.audioQuality
        val bitrate = quality.bitrateKbps
        val cookie = cfg.accountFor(platform).cookie

        if (!track.streamUrl.startsWith(PROXY_SCHEME)) {
            val direct = track.streamUrl
            if (direct != excludeUrl && proxyAutoProber.verifyAudioStreamReachable(direct)) {
                return@withContext direct
            }
            // Direct Meting or previously resolved URL failed — fall through to smart cross-node recovery
            return@withContext resolveViaFallbackMirrorsAndCrossSource(
                track = track,
                failedPlatform = platformKey,
                songId = extractSongIdHint(track),
                quality = quality,
                excludeUrl = excludeUrl ?: direct
            )
        }

        val uri = Uri.parse(track.streamUrl)
        val protoId = uri.host.orEmpty()
        val uriPlatform = uri.pathSegments.getOrNull(0).orEmpty().ifBlank { platformKey }
        val songId = uri.pathSegments.getOrNull(1).orEmpty()
        val explicitBase = uri.getQueryParameter("base")

        val primaryUrl = when (protoId) {
            OpenProxyProtocol.GDSTUDIO.id -> {
                val base = explicitBase ?: cfg.baseUrlFor(platform)
                resolveGdStudioUrlVerified(base, uriPlatform, songId, quality, excludeUrl)
            }

            OpenProxyProtocol.NETEASE_ENHANCED.id -> {
                val base = explicitBase ?: cfg.neteaseBaseUrl
                resolveNeteaseEnhancedUrlVerified(base, songId, quality, cfg.neteaseAccount.cookie, excludeUrl)
            }

            OpenProxyProtocol.QQ_MUSIC_API.id -> {
                val base = explicitBase ?: cfg.qqBaseUrl
                val candidate = QqMusicApiAdapter.resolvePlayableUrl(base, songId, bitrate, cfg.qqAccount.cookie, ::executeGet)
                candidate?.takeIf { it != excludeUrl && proxyAutoProber.verifyAudioStreamReachable(it) }
            }

            OpenProxyProtocol.KUGOU_API.id -> {
                val base = explicitBase ?: cfg.kugouBaseUrl
                resolveKugouApiUrlVerified(base, songId, quality, cfg.kugouAccount.cookie.ifBlank { cookie }, excludeUrl)
            }

            else -> null
        }

        if (!primaryUrl.isNullOrBlank()) {
            return@withContext primaryUrl
        }

        // Primary resolution returned empty or an unplayable/403 link -> automatic multi-node + cross-platform fallback
        resolveViaFallbackMirrorsAndCrossSource(
            track = track,
            failedPlatform = uriPlatform,
            songId = songId,
            quality = quality,
            excludeUrl = excludeUrl
        )
    }

    /**
     * Explicit playback-error recovery entry point: bypasses the failed URL and searches
     * alternate Meting mirrors and cross-platform GDStudio sources for a verified full-length stream.
     */
    suspend fun resolveFallbackPlayableUrl(
        track: TrackEntity,
        failedUrl: String?
    ): String? = withContext(Dispatchers.IO) {
        val quality = configManager.currentConfig().proxySettings.audioQuality
        val songId = extractSongIdHint(track)
        resolveViaFallbackMirrorsAndCrossSource(
            track = track,
            failedPlatform = platformKey,
            songId = songId,
            quality = quality,
            excludeUrl = failedUrl
        )
    }

    /**
     * Multi-tier fallback:
     * 1. Try verified Meting mirrors directly by songId (for NetEase/QQ tracks).
     * 2. Search across GDStudio sources (prioritizing `kuwo`, `joox`, `netease`, `tencent`, `migu`, `kugou`)
     *    matching title & artist, and return the first verified reachable audio stream URL.
     */
    private fun resolveViaFallbackMirrorsAndCrossSource(
        track: TrackEntity,
        failedPlatform: String,
        songId: String?,
        quality: AudioQuality,
        excludeUrl: String?
    ): String? {
        // Tier A: If we have a numeric NetEase ID or QQ songmid, test Meting direct URL endpoints
        if (!songId.isNullOrBlank() && (failedPlatform == "netease" || failedPlatform == "tencent")) {
            val metingMirrors = listOf(
                "https://api.qijieya.cn/meting/",
                "https://musicapi.qijieya.cn/meting/",
                "https://api.injahow.cn/meting/",
                "https://meting.qjqq.cn/"
            )
            for (mirror in metingMirrors) {
                val candidateUrl = mirror.toHttpUrlOrNull()?.newBuilder()
                    ?.addQueryParameter("server", failedPlatform)
                    ?.addQueryParameter("type", "url")
                    ?.addQueryParameter("id", songId)
                    ?.build()?.toString() ?: continue
                if (candidateUrl == excludeUrl) continue
                if (proxyAutoProber.verifyAudioStreamReachable(candidateUrl)) {
                    return candidateUrl
                }
            }
        }

        // Tier B: Cross-platform GDStudio full-track smart match (kuwo & joox have the highest non-VIP success rate)
        val cleanTitle = cleanQueryToken(track.title)
        val primaryArtist = cleanQueryToken(track.artist.split("/", "、", ",", "&", "·").firstOrNull().orEmpty())
        val searchQuery = listOf(cleanTitle, primaryArtist).filter { it.isNotBlank() }.joinToString(" ")
        if (searchQuery.isBlank()) return null

        val gdBase = OpenProxyProtocol.GDSTUDIO.defaultEndpoint
        val crossOrder = listOf("kuwo", "joox", "netease", "tencent", "migu", "kugou")
            .filter { it != failedPlatform } + failedPlatform

        for (candidateSource in crossOrder) {
            val matches = runCatching {
                searchGdStudioRaw(gdBase, candidateSource, searchQuery, count = 5)
            }.getOrDefault(emptyList())
            val bestMatches = matches
                .sortedByDescending { scoreTrackMatch(it.title, it.artist, cleanTitle, primaryArtist) }
                .take(2)

            for (match in bestMatches) {
                if (scoreTrackMatch(match.title, match.artist, cleanTitle, primaryArtist) < 2) continue
                val resolved = resolveGdStudioUrlVerified(gdBase, candidateSource, match.id, quality, excludeUrl)
                if (!resolved.isNullOrBlank()) {
                    return resolved
                }
            }
        }
        return null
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
                    val encoded = LrcParser.encodeBilingualRaw(rawLrc, tLrc) ?: return@runCatching null
                    val label = if (!tLrc.isNullOrBlank()) "${sourceType.shortName}双语同步歌词" else "${sourceType.shortName}开源同步歌词"
                    LrcParser.parseBilingualParallel(rawLrc, tLrc, sourceLabel = label) to encoded
                }

                OpenProxyProtocol.NETEASE_ENHANCED.id -> {
                    val base = (explicitBase ?: cfg.neteaseBaseUrl).trimEnd('/')
                    val obj = JSONObject(executeGet("$base/lyric?id=$songId", cfg.neteaseAccount.cookie))
                    val rawLrc = obj.optJSONObject("lrc")?.optString("lyric")
                        ?.takeIf { it.isNotBlank() && it != "null" }
                    val tLrc = obj.optJSONObject("tlyric")?.optString("lyric")
                        ?.takeIf { it.isNotBlank() && it != "null" }
                    val encoded = LrcParser.encodeBilingualRaw(rawLrc, tLrc) ?: return@runCatching null
                    val label = if (!tLrc.isNullOrBlank()) "网易云双语同步歌词" else "网易云开源代理歌词"
                    LrcParser.parseBilingualParallel(rawLrc, tLrc, sourceLabel = label) to encoded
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
            val probe = proxyAutoProber.probeConfiguredEndpoint(
                platform = platform,
                protocol = protocol,
                baseUrl = cleanBase,
                label = protocol.displayName
            )
            if (probe != null) {
                probe.latencyMs to "可正常解析与播放 (${probe.latencyMs}ms · ${protocol.displayName})"
            } else {
                throw IllegalStateException("节点无法返回有效可播音频流，请尝试更换反代地址或协议")
            }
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
                when (platform) {
                    ProxyPlatform.NETEASE -> fetchMetingPlaylist(cleanBase, "netease", genreToNeteasePlaylistId(genre))
                    ProxyPlatform.QQ -> fetchMetingPlaylist(cleanBase, "tencent", genreToQqPlaylistId(genre))
                    else -> searchGdStudio(OpenProxyProtocol.GDSTUDIO.defaultEndpoint, platformKey, genreToChineseQuery(genre))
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
            OpenProxyProtocol.METING -> {
                // Many Meting instances do not expose type=search; try Meting search first, then GDStudio for this platform
                val metingResults = runCatching { searchMeting(cleanBase, platformKey, query) }.getOrNull()
                if (!metingResults.isNullOrEmpty()) {
                    metingResults
                } else {
                    searchGdStudio(OpenProxyProtocol.GDSTUDIO.defaultEndpoint, platformKey, query)
                }
            }
            OpenProxyProtocol.NETEASE_ENHANCED -> searchNeteaseEnhanced(cleanBase, query, cookie)
            OpenProxyProtocol.QQ_MUSIC_API -> QqMusicApiAdapter.search(cleanBase, query, cookie, ::executeGet)
            OpenProxyProtocol.KUGOU_API -> searchKugouApi(cleanBase, query, cookie)
        }
    }

    // --- 1. GDStudio Protocol ---
    private data class GdRawMatch(val id: String, val title: String, val artist: String)

    private fun searchGdStudioRaw(baseUrl: String, source: String, query: String, count: Int): List<GdRawMatch> {
        val url = baseUrl.toHttpUrlOrNull()?.newBuilder()
            ?.addQueryParameter("types", "search")
            ?.addQueryParameter("source", source)
            ?.addQueryParameter("name", query)
            ?.addQueryParameter("count", count.toString())
            ?.addQueryParameter("pages", "1")
            ?.build() ?: return emptyList()
        val body = executeGet(url.toString()).trim()
        if (!body.startsWith("[")) return emptyList()
        val array = JSONArray(body)
        return buildList {
            for (i in 0 until array.length()) {
                val obj = array.optJSONObject(i) ?: continue
                val id = obj.optString("id").takeIf { it.isNotBlank() } ?: continue
                val title = obj.optString("name").takeIf { it.isNotBlank() } ?: continue
                val artist = parseArtistsField(obj.opt("artist"))
                add(GdRawMatch(id = id, title = title, artist = artist))
            }
        }
    }

    private fun searchGdStudio(baseUrl: String, source: String, query: String): List<TrackEntity> {
        val url = baseUrl.toHttpUrlOrNull()?.newBuilder()
            ?.addQueryParameter("types", "search")
            ?.addQueryParameter("source", source)
            ?.addQueryParameter("name", query)
            ?.addQueryParameter("count", "25")
            ?.addQueryParameter("pages", "1")
            ?.build() ?: throw IllegalArgumentException("无效的代理地址：$baseUrl")

        val body = executeGet(url.toString()).trim()
        if (!body.startsWith("[")) throw IllegalStateException("GD 聚合代理未返回有效曲目列表")
        val array = JSONArray(body)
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

    private fun resolveGdStudioUrlVerified(
        baseUrl: String,
        source: String,
        id: String,
        quality: AudioQuality,
        excludeUrl: String?
    ): String? {
        val candidateBitrates = when (quality) {
            AudioQuality.LOSSLESS -> listOf(999, 740, 320, 192, 128)
            AudioQuality.HIGH -> listOf(320, 192, 128)
            AudioQuality.STANDARD -> listOf(128, 192, 320)
        }
        val triedUrls = HashSet<String>()
        if (!excludeUrl.isNullOrBlank()) triedUrls.add(excludeUrl)

        for (br in candidateBitrates) {
            val url = baseUrl.toHttpUrlOrNull()?.newBuilder()
                ?.addQueryParameter("types", "url")
                ?.addQueryParameter("source", source)
                ?.addQueryParameter("id", id)
                ?.addQueryParameter("br", br.toString())
                ?.build() ?: continue
            val resolved = runCatching {
                val obj = JSONObject(executeGet(url.toString()))
                obj.optString("url").takeIf { it.startsWith("http") }
            }.getOrNull() ?: continue

            if (!triedUrls.add(resolved)) continue
            if (proxyAutoProber.verifyAudioStreamReachable(resolved)) {
                return resolved
            }
        }
        return null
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
            val idFromUrl = runCatching { Uri.parse(streamUrl).getQueryParameter("id") }.getOrNull()
            val stableKey = idFromUrl?.takeIf { it.isNotBlank() } ?: "${server}_${title}_${artist}".hashCode().toString()

            results.add(
                TrackEntity(
                    id = "${sourceType.id}_mt_$stableKey",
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

    private fun resolveNeteaseEnhancedUrlVerified(
        baseUrl: String,
        songId: String,
        quality: AudioQuality,
        cookie: String,
        excludeUrl: String?
    ): String? {
        val cleanBase = baseUrl.trimEnd('/')
        val candidateLevels = when (quality) {
            AudioQuality.LOSSLESS -> listOf("lossless", "exhigh", "higher", "standard")
            AudioQuality.HIGH -> listOf("exhigh", "higher", "standard")
            AudioQuality.STANDARD -> listOf("standard")
        }
        val cookieQuery = if (cookie.isNotBlank()) "&cookie=${URLEncoder.encode(cookie, "UTF-8")}" else ""
        val tried = HashSet<String>()
        if (!excludeUrl.isNullOrBlank()) tried.add(excludeUrl)

        for (level in candidateLevels) {
            val resolved = runCatching {
                val obj = JSONObject(executeGet("$cleanBase/song/url/v1?id=$songId&level=$level$cookieQuery", cookie))
                // Preserve original CDN scheme (do not force http->https as some NetEase CDNs fail TLS)
                obj.optJSONArray("data")?.optJSONObject(0)?.optString("url")
                    ?.takeIf { it.startsWith("http") }
            }.getOrNull() ?: continue
            if (!tried.add(resolved)) continue
            if (proxyAutoProber.verifyAudioStreamReachable(resolved)) return resolved
        }

        val fallbackBr = when (quality) {
            AudioQuality.LOSSLESS -> 999000
            AudioQuality.HIGH -> 320000
            AudioQuality.STANDARD -> 128000
        }
        val fallbackUrl = runCatching {
            val obj = JSONObject(executeGet("$cleanBase/song/url?id=$songId&br=$fallbackBr$cookieQuery", cookie))
            obj.optJSONArray("data")?.optJSONObject(0)?.optString("url")
                ?.takeIf { it.startsWith("http") }
        }.getOrNull()
        if (!fallbackUrl.isNullOrBlank() && tried.add(fallbackUrl) && proxyAutoProber.verifyAudioStreamReachable(fallbackUrl)) {
            return fallbackUrl
        }
        return null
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

    private fun resolveKugouApiUrlVerified(
        baseUrl: String,
        hash: String,
        quality: AudioQuality,
        cookie: String,
        excludeUrl: String?
    ): String? {
        val cleanBase = baseUrl.trimEnd('/')
        val cookieSuffix = if (cookie.isNotBlank()) "&cookie=${URLEncoder.encode(cookie, "UTF-8")}" else ""
        val qualityCandidates = when (quality) {
            AudioQuality.LOSSLESS -> listOf("flac", "320", "")
            AudioQuality.HIGH -> listOf("320", "")
            AudioQuality.STANDARD -> listOf("128", "")
        }
        val tried = HashSet<String>()
        if (!excludeUrl.isNullOrBlank()) tried.add(excludeUrl)

        for (q in qualityCandidates) {
            val qSuffix = if (q.isNotBlank()) "&quality=$q" else ""
            val resolved = runCatching {
                val root = JSONObject(executeGet("$cleanBase/song/url?hash=$hash$qSuffix$cookieSuffix", cookie))
                val directUrl = root.optJSONArray("url")?.optString(0)
                    ?: root.optJSONObject("data")?.optString("play_url")
                    ?: root.optString("url")
                directUrl?.takeIf { it.startsWith("http") }
            }.getOrNull() ?: continue
            if (!tried.add(resolved)) continue
            if (proxyAutoProber.verifyAudioStreamReachable(resolved)) return resolved
        }
        return null
    }

    // --- Helpers ---
    private fun executeGet(url: String, cookie: String? = null): String {
        val builder = Request.Builder()
            .url(url)
            .header("User-Agent", ProxyAutoProber.BROWSER_USER_AGENT)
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

    private fun extractSongIdHint(track: TrackEntity): String? {
        if (track.streamUrl.startsWith(PROXY_SCHEME)) {
            return runCatching { Uri.parse(track.streamUrl).pathSegments.getOrNull(1) }.getOrNull()
        }
        runCatching { Uri.parse(track.streamUrl).getQueryParameter("id") }.getOrNull()
            ?.takeIf { it.isNotBlank() }?.let { return it }
        val suffix = track.id.substringAfterLast('_')
        return suffix.takeIf { it.isNotBlank() && !it.startsWith("-") }
    }

    private fun cleanQueryToken(raw: String): String = raw
        .replace(Regex("\\([^)]*\\)|（[^）]*）|\\[[^]]*]|【[^】]*】"), " ")
        .replace(Regex("\\s+"), " ")
        .trim()

    private fun scoreTrackMatch(
        candTitle: String,
        candArtist: String,
        targetTitle: String,
        targetArtist: String
    ): Int {
        val ct = cleanQueryToken(candTitle).lowercase()
        val ca = cleanQueryToken(candArtist).lowercase()
        val tt = targetTitle.lowercase()
        val ta = targetArtist.lowercase()
        var score = 0
        if (ct == tt) score += 5
        else if (ct.contains(tt) || tt.contains(ct)) score += 3
        if (ta.isNotBlank() && (ca.contains(ta) || ta.contains(ca))) score += 3
        // Penalize karaoke / instrumental / DJ remix mismatches unless requested
        if ((ct.contains("伴奏") || ct.contains("dj") || ct.contains("live")) &&
            !tt.contains("伴奏") && !tt.contains("dj") && !tt.contains("live")
        ) {
            score -= 2
        }
        return score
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

    private fun genreToQqPlaylistId(genre: String?): String = when (genre) {
        "粤语经典" -> "71385702"
        else -> "71385702"
    }

    companion object {
        const val PROXY_SCHEME = "qingyin-proxy://"
    }
}
