package com.example.data.remote

import com.example.data.model.MusicSourceType
import com.example.data.model.TrackEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray

/**
 * Dedicated Chinese-language & Mandopop/Cantopop open-source live music radio provider
 * backed by Radio Browser's community API (no API key required).
 */
class ChineseRadioSourceProvider(
    private val okHttpClient: OkHttpClient
) : MusicSourceProvider {

    override val sourceType: MusicSourceType = MusicSourceType.CHINESE_RADIO

    private val mirrors = listOf(
        "https://de1.api.radio-browser.info",
        "https://at1.api.radio-browser.info",
        "https://nl1.api.radio-browser.info"
    )

    override fun getGenres(): List<String> = listOf(
        "华语精选",
        "华语流行",
        "粤语经典",
        "台湾音乐台",
        "内地音乐台",
        "新马华语"
    )

    override suspend fun getFeatured(genre: String?): Result<List<TrackEntity>> = withContext(Dispatchers.IO) {
        runCatching {
            val params = when (genre) {
                "华语流行" -> mapOf("tag" to "mandopop")
                "粤语经典" -> mapOf("tag" to "cantopop")
                "台湾音乐台" -> mapOf("countrycode" to "TW", "tag" to "music")
                "内地音乐台" -> mapOf("countrycode" to "CN", "tag" to "music")
                "新马华语" -> mapOf("countrycode" to "SG")
                else -> mapOf("language" to "chinese")
            }
            val stations = queryWithMirrors(params)
            if (stations.isNotEmpty()) {
                stations
            } else {
                // Fallback to broader Chinese tag query if a narrow filter returns empty
                queryWithMirrors(mapOf("tag" to "chinese"))
            }
        }
    }

    override suspend fun search(query: String): Result<List<TrackEntity>> = withContext(Dispatchers.IO) {
        runCatching {
            val byName = queryWithMirrors(mapOf("name" to query.trim(), "language" to "chinese"))
            if (byName.isNotEmpty()) {
                byName
            } else {
                queryWithMirrors(mapOf("name" to query.trim()))
            }
        }
    }

    private fun queryWithMirrors(extraParams: Map<String, String>): List<TrackEntity> {
        var lastError: Throwable? = null
        for (mirror in mirrors) {
            try {
                val urlBuilder = "$mirror/json/stations/search".toHttpUrl().newBuilder()
                    .addQueryParameter("order", "votes")
                    .addQueryParameter("reverse", "true")
                    .addQueryParameter("hidebroken", "true")
                    .addQueryParameter("limit", "30")
                extraParams.forEach { (k, v) ->
                    if (v.isNotBlank()) urlBuilder.addQueryParameter(k, v)
                }

                val request = Request.Builder()
                    .url(urlBuilder.build())
                    .header("User-Agent", "QingYinPlayer/1.0 (https://github.com/qingyin-player)")
                    .header("Accept", "application/json")
                    .build()

                okHttpClient.newCall(request).execute().use { resp ->
                    if (!resp.isSuccessful) throw IllegalStateException("HTTP ${resp.code}")
                    val array = JSONArray(resp.body?.string().orEmpty())
                    val results = mutableListOf<TrackEntity>()
                    val seenUrls = mutableSetOf<String>()
                    for (i in 0 until array.length()) {
                        val obj = array.optJSONObject(i) ?: continue
                        val uuid = obj.optString("stationuuid").takeIf { it.isNotBlank() } ?: continue
                        val name = obj.optString("name").trim().takeIf { it.isNotBlank() } ?: continue
                        val streamUrl = obj.optString("url_resolved").takeIf { it.startsWith("http") }
                            ?: obj.optString("url").takeIf { it.startsWith("http") }
                            ?: continue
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

                        val subtitle = listOfNotNull(
                            country,
                            tags.takeIf { it.isNotBlank() },
                            bitrate.takeIf { it > 0 }?.let { "${it}kbps" }
                        ).joinToString(" · ").ifBlank { "华语音乐直播电台" }

                        results.add(
                            TrackEntity(
                                id = "cn_radio_$uuid",
                                title = name,
                                artist = subtitle,
                                album = "华语开源电台",
                                durationMs = 0L,
                                artworkUrl = favicon,
                                streamUrl = streamUrl,
                                sourceType = MusicSourceType.CHINESE_RADIO.id,
                                audioFormat = if (codec in setOf("MP3", "AAC", "AAC+", "FLAC", "OGG", "OPUS")) codec else "LIVE",
                                inLibrary = false,
                                isLiveStream = true
                            )
                        )
                    }
                    return results
                }
            } catch (e: Exception) {
                lastError = e
            }
        }
        throw lastError ?: IllegalStateException("华语开源电台节点暂不可用")
    }
}
