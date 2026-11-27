package com.example.data.remote

import com.example.data.model.MusicSourceType
import com.example.data.model.TrackEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject

/**
 * Official zero-key Chinese music catalog powered by Apple iTunes CN/HK/TW Search API.
 * Provides authentic Chinese song metadata, 600x600 artwork, and playable AAC preview streams
 * that pair cleanly with LRCLIB Chinese synchronized lyrics.
 */
class ChineseCatalogSourceProvider(
    private val okHttpClient: OkHttpClient
) : MusicSourceProvider {

    override val sourceType: MusicSourceType = MusicSourceType.CHINESE_CATALOG

    override fun getGenres(): List<String> = listOf(
        "华语热门",
        "华语流行",
        "粤语经典",
        "民谣独立",
        "国风古韵",
        "华语R&B",
        "影视原声",
        "轻音乐"
    )

    override suspend fun getFeatured(genre: String?): Result<List<TrackEntity>> = withContext(Dispatchers.IO) {
        runCatching {
            val (term, country) = when (genre) {
                "华语流行" -> "林俊杰 邓紫棋 毛不易" to "CN"
                "粤语经典" -> "陈奕迅 张国荣 Beyond 粤语" to "HK"
                "民谣独立" -> "房东的猫 告五人 赵雷 民谣" to "CN"
                "国风古韵" -> "古风 国风 银临 许嵩" to "CN"
                "华语R&B" -> "陶喆 方大同 王力宏" to "TW"
                "影视原声" -> "华语 电影 主题曲 原声" to "CN"
                "轻音乐" -> "钢琴 纯音乐 轻音乐 治愈" to "CN"
                else -> "周杰伦 华语经典" to "CN"
            }
            queryCatalog(term = term, country = country, limit = 30)
        }
    }

    override suspend fun search(query: String): Result<List<TrackEntity>> = withContext(Dispatchers.IO) {
        runCatching {
            val resultsCn = queryCatalog(term = query.trim(), country = "CN", limit = 25)
            if (resultsCn.isNotEmpty()) {
                resultsCn
            } else {
                queryCatalog(term = query.trim(), country = "TW", limit = 20)
            }
        }
    }

    private fun queryCatalog(term: String, country: String, limit: Int): List<TrackEntity> {
        val url = "https://itunes.apple.com/search".toHttpUrl().newBuilder()
            .addQueryParameter("term", term)
            .addQueryParameter("country", country)
            .addQueryParameter("lang", "zh_cn")
            .addQueryParameter("media", "music")
            .addQueryParameter("entity", "song")
            .addQueryParameter("limit", limit.toString())
            .build()

        val request = Request.Builder()
            .url(url)
            .header("User-Agent", "QingYinPlayer/1.0")
            .header("Accept", "application/json")
            .build()

        okHttpClient.newCall(request).execute().use { response ->
            if (!response.isSuccessful) {
                throw IllegalStateException("华语曲库请求失败 (${response.code})")
            }
            val root = JSONObject(response.body?.string().orEmpty())
            val array = root.optJSONArray("results") ?: return emptyList()
            val tracks = mutableListOf<TrackEntity>()
            val seen = mutableSetOf<String>()

            for (i in 0 until array.length()) {
                val item = array.optJSONObject(i) ?: continue
                val trackId = item.optLong("trackId", 0L)
                val previewUrl = item.optString("previewUrl").takeIf { it.startsWith("http") } ?: continue
                val title = item.optString("trackName").takeIf { it.isNotBlank() } ?: continue
                val artist = item.optString("artistName").takeIf { it.isNotBlank() } ?: "华语音乐人"
                val album = item.optString("collectionName").takeIf { it.isNotBlank() } ?: "华语精选"

                val dedupKey = "${title.lowercase()}_${artist.lowercase()}"
                if (!seen.add(dedupKey)) continue

                val artwork100 = item.optString("artworkUrl100").takeIf { it.startsWith("http") }
                val highResArtwork = artwork100
                    ?.replace("100x100bb", "600x600bb")
                    ?.replace("100x100-", "600x600-")

                // iTunes previewUrl is an official 30s AAC preview clip; store preview duration cleanly
                tracks.add(
                    TrackEntity(
                        id = "cn_cat_$trackId",
                        title = title,
                        artist = artist,
                        album = album,
                        durationMs = 30_000L,
                        artworkUrl = highResArtwork,
                        streamUrl = previewUrl,
                        sourceType = MusicSourceType.CHINESE_CATALOG.id,
                        audioFormat = "试听",
                        inLibrary = false
                    )
                )
            }
            return tracks
        }
    }
}
