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
        "https://at1.api.radio-browser.info",
        "https://nl1.api.radio-browser.info"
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

    private fun queryWithMirrors(nameQuery: String?, tag: String?): List<TrackEntity> {
        var lastError: Throwable? = null
        for (mirror in mirrors) {
            try {
                val urlBuilder = "$mirror/json/stations/search".toHttpUrl().newBuilder()
                    .addQueryParameter("order", "votes")
                    .addQueryParameter("reverse", "true")
                    .addQueryParameter("hidebroken", "true")
                    .addQueryParameter("limit", "30")
                if (!nameQuery.isNullOrBlank()) {
                    urlBuilder.addQueryParameter("name", nameQuery)
                }
                if (!tag.isNullOrBlank()) {
                    urlBuilder.addQueryParameter("tag", tag)
                }

                val request = Request.Builder()
                    .url(urlBuilder.build())
                    .header("User-Agent", "QingYinPlayer/1.0 (https://github.com/qingyin-player)")
                    .header("Accept", "application/json")
                    .build()

                okHttpClient.newCall(request).execute().use { resp ->
                    if (!resp.isSuccessful) throw IllegalStateException("HTTP ${resp.code}")
                    val body = resp.body?.string().orEmpty()
                    val array = JSONArray(body)
                    val stations = mutableListOf<TrackEntity>()
                    for (i in 0 until array.length()) {
                        val obj = array.optJSONObject(i) ?: continue
                        val uuid = obj.optString("stationuuid").takeIf { it.isNotBlank() } ?: continue
                        val name = obj.optString("name").trim().takeIf { it.isNotBlank() } ?: continue
                        val streamUrl = obj.optString("url_resolved").takeIf { it.startsWith("http") }
                            ?: obj.optString("url").takeIf { it.startsWith("http") }
                            ?: continue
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
                        val subtitle = listOfNotNull(
                            country,
                            tags.takeIf { it.isNotBlank() },
                            bitrate.takeIf { it > 0 }?.let { "${it}kbps" }
                        ).joinToString(" · ").ifBlank { "全球开源音乐电台" }

                        stations.add(
                            TrackEntity(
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
                    return stations
                }
            } catch (e: Exception) {
                lastError = e
            }
        }
        throw lastError ?: IllegalStateException("开源电台节点暂不可用")
    }
}
