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
    private var cachedHost: String? = null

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
            val host = resolveHealthyHost()
            val urlBuilder = "$host/v1/tracks/trending".toHttpUrl().newBuilder()
                .addQueryParameter("app_name", APP_NAME)
                .addQueryParameter("limit", "30")
            if (!genre.isNullOrBlank() && genre != "全部") {
                urlBuilder.addQueryParameter("genre", genre)
            }
            executeTrackQuery(host, urlBuilder.build().toString())
        }
    }

    override suspend fun search(query: String): Result<List<TrackEntity>> = withContext(Dispatchers.IO) {
        runCatching {
            val host = resolveHealthyHost()
            val url = "$host/v1/tracks/search".toHttpUrl().newBuilder()
                .addQueryParameter("query", query)
                .addQueryParameter("app_name", APP_NAME)
                .addQueryParameter("limit", "30")
                .build()
                .toString()
            executeTrackQuery(host, url)
        }
    }

    private fun resolveHealthyHost(): String {
        cachedHost?.let { return it }
        // Try primary official gateway first; fallback to Audius discovery node registry
        val discovered = runCatching {
            val req = Request.Builder()
                .url("https://api.audius.co")
                .header("Accept", "application/json")
                .header("User-Agent", "QingYinPlayer/1.0")
                .build()
            okHttpClient.newCall(req).execute().use { resp ->
                if (resp.isSuccessful) {
                    val data = JSONObject(resp.body?.string().orEmpty()).optJSONArray("data")
                    if (data != null && data.length() > 0) {
                        data.optString(0).trimEnd('/')
                    } else null
                } else null
            }
        }.getOrNull()

        val chosen = discovered?.takeIf { it.startsWith("https://") } ?: PRIMARY_HOST
        cachedHost = chosen
        return chosen
    }

    private fun executeTrackQuery(host: String, url: String): List<TrackEntity> {
        val request = Request.Builder()
            .url(url)
            .header("Accept", "application/json")
            .header("User-Agent", "QingYinPlayer/1.0")
            .build()

        okHttpClient.newCall(request).execute().use { response ->
            if (!response.isSuccessful) {
                cachedHost = null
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
        private const val APP_NAME = "QingYinMusicPlayer"
    }
}
