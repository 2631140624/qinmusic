package com.example.data.remote

import com.example.data.model.MusicSourceType
import com.example.data.model.TrackEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray

class RadioBrowserSourceProvider(
    private val okHttpClient: OkHttpClient
) : MusicSourceProvider {

    override val sourceType: MusicSourceType = MusicSourceType.RADIO_BROWSER

    private val mirrors = listOf(
        "https://de1.api.radio-browser.info",
        "https://de2.api.radio-browser.info",
        "https://fi1.api.radio-browser.info",
        "https://at1.api.radio-browser.info",
        "https://all.api.radio-browser.info"
    )

    override fun getGenres(): List<String> = listOf(
        "热门电台",
        "jazz",
        "classical",
        "lofi",
        "ambient",
        "chillout",
        "pop",
        "rock",
        "chinese"
    )

    override suspend fun getFeatured(genre: String?): Result<List<TrackEntity>> = withContext(Dispatchers.IO) {
        runCatching {
            val tag = genre?.takeIf { it.isNotBlank() && it != "热门电台" }
            queryWithMirrors(nameQuery = null, tag = tag)
        }
    }

    override suspend fun search(query: String): Result<List<TrackEntity>> = withContext(Dispatchers.IO) {
        runCatching {
            queryWithMirrors(nameQuery = query.trim(), tag = null)
        }
    }

    /**
     * If a live radio URL actually points to a text playlist (`.pls` / `.m3u`) or redirects to one,
     * extracts the first embedded `http(s)://` direct audio stream URL for ExoPlayer recovery.
     */
    suspend fun resolveDirectRadioStreamIfPlaylist(url: String): String? = withContext(Dispatchers.IO) {
        if (!url.startsWith("http")) return@withContext null
        runCatching {
            val req = Request.Builder()
                .url(url)
                .header("User-Agent", ProxyAutoProber.BROWSER_USER_AGENT)
                .header("Range", "bytes=0-4095")
                .build()
            okHttpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@runCatching null
                val ct = resp.header("Content-Type").orEmpty().lowercase()
                val looksLikePlaylist = ct.contains("mpegurl") || ct.contains("scpls") ||
                    ct.contains("x-pls") || ct.contains("text/plain")
                if (!looksLikePlaylist) return@runCatching null
                val body = resp.body?.string().orEmpty()
                // Do not unwrap HLS master/media playlists (.m3u8 with #EXT-X-)
                if (body.contains("#EXT-X-")) return@runCatching null
                val regex = Regex("https?://[^\\s\"'<>]+")
                regex.findAll(body)
                    .map { it.value.trim() }
                    .firstOrNull { candidate ->
                        candidate != url && isExoPlayerFriendlyRadioUrl(candidate)
                    }
            }
        }.getOrNull()
    }

    private fun queryWithMirrors(nameQuery: String?, tag: String?): List<TrackEntity> {
        var lastError: Throwable? = null
        for (mirror in mirrors) {
            try {
                val urlBuilder = "$mirror/json/stations/search".toHttpUrl().newBuilder()
                    .addQueryParameter("order", "votes")
                    .addQueryParameter("reverse", "true")
                    .addQueryParameter("hidebroken", "true")
                    .addQueryParameter("limit", "50")
                if (!nameQuery.isNullOrBlank()) {
                    urlBuilder.addQueryParameter("name", nameQuery)
                }
                if (!tag.isNullOrBlank()) {
                    urlBuilder.addQueryParameter("tag", tag)
                }

                val request = Request.Builder()
                    .url(urlBuilder.build())
                    .header("User-Agent", ProxyAutoProber.BROWSER_USER_AGENT)
                    .header("Accept", "application/json")
                    .build()

                okHttpClient.newCall(request).execute().use { resp ->
                    if (!resp.isSuccessful) throw IllegalStateException("HTTP ${resp.code}")
                    val body = resp.body?.string().orEmpty()
                    val array = JSONArray(body)
                    val candidates = mutableListOf<Pair<Int, TrackEntity>>()
                    val seenUrls = mutableSetOf<String>()
                    for (i in 0 until array.length()) {
                        val obj = array.optJSONObject(i) ?: continue
                        if (obj.optInt("lastcheckok", 0) != 1) continue
                        val uuid = obj.optString("stationuuid").takeIf { it.isNotBlank() } ?: continue
                        val name = obj.optString("name").trim().takeIf { it.isNotBlank() } ?: continue
                        val streamUrl = obj.optString("url_resolved").takeIf { it.startsWith("http") }
                            ?: obj.optString("url").takeIf { it.startsWith("http") }
                            ?: continue
                        if (!isExoPlayerFriendlyRadioUrl(streamUrl)) continue
                        if (!seenUrls.add(streamUrl)) continue

                        val favicon = obj.optString("favicon").takeIf { it.startsWith("http") }
                        val country = obj.optString("country").takeIf { it.isNotBlank() }
                        val tags = obj.optString("tags")
                            .split(",")
                            .map { it.trim() }
                            .filter { it.isNotBlank() }
                            .take(2)
                            .joinToString(" · ")
                        val bitrate = obj.optInt("bitrate", 0)
                        val codec = obj.optString("codec").uppercase().ifBlank { "LIVE" }
                        val isHls = obj.optInt("hls", 0) == 1 || streamUrl.lowercase().contains(".m3u8")
                        val subtitle = listOfNotNull(
                            country,
                            tags.takeIf { it.isNotBlank() },
                            bitrate.takeIf { it > 0 }?.let { "${it}kbps" }
                        ).joinToString(" · ").ifBlank { "全球开源音乐电台" }

                        val priority = (if (!isHls) 2 else 0) + (if (codec in setOf("MP3", "AAC", "AAC+")) 1 else 0)
                        candidates.add(
                            priority to TrackEntity(
                                id = "radio_$uuid",
                                title = name,
                                artist = subtitle,
                                album = "Radio Browser",
                                durationMs = 0L,
                                artworkUrl = favicon,
                                streamUrl = streamUrl,
                                sourceType = MusicSourceType.RADIO_BROWSER.id,
                                audioFormat = if (codec in setOf("MP3", "AAC", "AAC+", "FLAC", "OGG", "OPUS")) codec else "LIVE",
                                inLibrary = false,
                                isLiveStream = true
                            )
                        )
                    }
                    return candidates
                        .sortedByDescending { it.first }
                        .map { it.second }
                        .take(30)
                }
            } catch (e: Exception) {
                lastError = e
            }
        }
        throw lastError ?: IllegalStateException("开源电台节点暂不可用")
    }

    companion object {
        /**
         * Filters out legacy playlist wrappers (`.pls`, `.asx`, `.ram`, `.wvx`, `.xspf`, and plain `.m3u`)
         * and non-HTTP protocols (`mms://`, `rtmp://`) that ExoPlayer cannot play directly,
         * while allowing direct Icecast/Shoutcast audio streams and `.m3u8` HLS streams.
         */
        fun isExoPlayerFriendlyRadioUrl(url: String): Boolean {
            val lower = url.trim().lowercase()
            if (!lower.startsWith("http://") && !lower.startsWith("https://")) return false
            val pathOnly = lower.substringBefore('?').substringBefore('#')
            if (pathOnly.endsWith(".pls") ||
                pathOnly.endsWith(".asx") ||
                pathOnly.endsWith(".ram") ||
                pathOnly.endsWith(".wvx") ||
                pathOnly.endsWith(".xspf") ||
                (pathOnly.endsWith(".m3u") && !pathOnly.endsWith(".m3u8"))
            ) {
                return false
            }
            return true
        }
    }
}
