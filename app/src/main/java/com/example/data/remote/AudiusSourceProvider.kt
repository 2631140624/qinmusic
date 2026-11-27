package com.example.data.remote

import com.example.data.model.MusicSourceType
import com.example.data.model.TrackEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject

class AudiusSourceProvider(
    private val okHttpClient: OkHttpClient
) : MusicSourceProvider {

    override val sourceType: MusicSourceType = MusicSourceType.AUDIUS

    @Volatile
    private var cachedHosts: List<String> = emptyList()

    override fun getGenres(): List<String> = listOf(
        "全部",
        "Electronic",
        "Lo-Fi",
        "Ambient",
        "Jazz",
        "Acoustic",
        "Classical",
        "Pop",
        "Hip-Hop/Rap"
    )

    override suspend fun getFeatured(genre: String?): Result<List<TrackEntity>> = withContext(Dispatchers.IO) {
        runCatching {
            queryWithHostFailover { host ->
                val urlBuilder = "$host/v1/tracks/trending".toHttpUrl().newBuilder()
                    .addQueryParameter("app_name", APP_NAME)
                    .addQueryParameter("limit", "30")
                if (!genre.isNullOrBlank() && genre != "全部") {
                    urlBuilder.addQueryParameter("genre", genre)
                }
                executeTrackQuery(host, urlBuilder.build().toString())
            }
        }
    }

    override suspend fun search(query: String): Result<List<TrackEntity>> = withContext(Dispatchers.IO) {
        runCatching {
            queryWithHostFailover { host ->
                val url = "$host/v1/tracks/search".toHttpUrl().newBuilder()
                    .addQueryParameter("query", query)
                    .addQueryParameter("app_name", APP_NAME)
                    .addQueryParameter("limit", "30")
                    .build()
                    .toString()
                executeTrackQuery(host, url)
            }
        }
    }

    /**
     * Rotates to a different healthy Audius discovery host when the current stream host fails playback.
     */
    suspend fun resolveAlternateStreamUrl(track: TrackEntity, failedUrl: String?): String? = withContext(Dispatchers.IO) {
        val trackId = track.id.removePrefix("audius_").takeIf { it.isNotBlank() } ?: return@withContext null
        val failedHost = failedUrl?.substringBefore("/v1/")?.trimEnd('/')
        val hosts = resolveHealthyHosts(forceRefresh = cachedHosts.size <= 1)
            .filter { !it.equals(failedHost, ignoreCase = true) }
        for (host in hosts.take(4)) {
            val candidate = "$host/v1/tracks/$trackId/stream?app_name=$APP_NAME"
            val reachable = runCatching {
                val req = Request.Builder()
                    .url(candidate)
                    .header("User-Agent", ProxyAutoProber.BROWSER_USER_AGENT)
                    .header("Range", "bytes=0-1023")
                    .build()
                okHttpClient.newCall(req).execute().use { resp ->
                    val ct = resp.header("Content-Type").orEmpty().lowercase()
                    (resp.code == 200 || resp.code == 206) &&
                        !ct.startsWith("text/html") && !ct.startsWith("application/json")
                }
            }.getOrDefault(false)
            if (reachable) return@withContext candidate
        }
        hosts.firstOrNull()?.let { "$it/v1/tracks/$trackId/stream?app_name=$APP_NAME" }
    }

    private fun queryWithHostFailover(block: (host: String) -> List<TrackEntity>): List<TrackEntity> {
        val hosts = resolveHealthyHosts(forceRefresh = false)
        var lastError: Throwable? = null
        for (host in hosts.take(4)) {
            try {
                val tracks = block(host)
                if (tracks.isNotEmpty()) {
                    // Promote working host to head of cache
                    cachedHosts = (listOf(host) + hosts.filterNot { it == host }).distinct()
                    return tracks
                }
            } catch (e: Exception) {
                lastError = e
            }
        }
        cachedHosts = emptyList()
        throw lastError ?: IllegalStateException("Audius 去中心化节点暂不可用")
    }

    private fun resolveHealthyHosts(forceRefresh: Boolean): List<String> {
        if (!forceRefresh && cachedHosts.isNotEmpty()) return cachedHosts
        val discovered = runCatching {
            val req = Request.Builder()
                .url(PRIMARY_HOST)
                .header("Accept", "application/json")
                .header("User-Agent", ProxyAutoProber.BROWSER_USER_AGENT)
                .build()
            okHttpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@runCatching emptyList()
                val data = JSONObject(resp.body?.string().orEmpty()).optJSONArray("data")
                    ?: return@runCatching emptyList()
                buildList {
                    for (i in 0 until data.length()) {
                        val h = data.optString(i).trimEnd('/')
                        if (h.startsWith("https://")) add(h)
                    }
                }.shuffled()
            }
        }.getOrDefault(emptyList())

        val combined = (listOf(PRIMARY_HOST, FALLBACK_DISCOVERY_HOST) + discovered).distinct()
        cachedHosts = combined
        return combined
    }

    private fun executeTrackQuery(host: String, url: String): List<TrackEntity> {
        val request = Request.Builder()
            .url(url)
            .header("Accept", "application/json")
            .header("User-Agent", ProxyAutoProber.BROWSER_USER_AGENT)
            .build()

        okHttpClient.newCall(request).execute().use { response ->
            if (!response.isSuccessful) {
                throw IllegalStateException("Audius 音源请求失败 (${response.code})")
            }
            val body = response.body?.string().orEmpty()
            val root = JSONObject(body)
            val array = root.optJSONArray("data") ?: return emptyList()
            val results = mutableListOf<TrackEntity>()
            for (i in 0 until array.length()) {
                val item = array.optJSONObject(i) ?: continue
                val id = item.optString("id").takeIf { it.isNotBlank() } ?: continue
                val title = item.optString("title").takeIf { it.isNotBlank() } ?: continue
                val isStreamable = item.optBoolean("is_streamable", true)
                if (!isStreamable) continue

                val user = item.optJSONObject("user")
                val artist = user?.optString("name")?.takeIf { it.isNotBlank() } ?: "Audius 音乐人"
                val genre = item.optString("genre").takeIf { it.isNotBlank() } ?: "Audius 精选"
                val durationSec = item.optLong("duration", 0L)
                val artworkObj = item.optJSONObject("artwork")
                val artworkUrl = artworkObj?.optString("480x480")?.takeIf { it.isNotBlank() && it != "null" }
                    ?: artworkObj?.optString("1000x1000")?.takeIf { it.isNotBlank() && it != "null" }
                    ?: artworkObj?.optString("150x150")?.takeIf { it.isNotBlank() && it != "null" }

                val streamUrl = "$host/v1/tracks/$id/stream?app_name=$APP_NAME"
                results.add(
                    TrackEntity(
                        id = "audius_$id",
                        title = title,
                        artist = artist,
                        album = genre,
                        durationMs = durationSec * 1000L,
                        artworkUrl = artworkUrl,
                        streamUrl = streamUrl,
                        sourceType = MusicSourceType.AUDIUS.id,
                        audioFormat = "MP3",
                        inLibrary = false
                    )
                )
            }
            return results
        }
    }

    companion object {
        private const val PRIMARY_HOST = "https://api.audius.co"
        private const val FALLBACK_DISCOVERY_HOST = "https://discoveryprovider.audius.co"
        private const val APP_NAME = "QingYinMusicPlayer"
    }
}
