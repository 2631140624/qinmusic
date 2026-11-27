package com.example.data.remote

import com.example.data.local.MusicDao
import com.example.data.local.MusicSourceConfigManager
import com.example.data.model.AudioQuality
import com.example.data.model.MusicSourceType
import com.example.data.model.SubsonicServerEntity
import com.example.data.model.TrackEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.security.MessageDigest
import java.util.UUID

class OpenSubsonicSourceProvider(
    private val okHttpClient: OkHttpClient,
    private val musicDao: MusicDao,
    private val configManager: MusicSourceConfigManager
) : MusicSourceProvider {

    override val sourceType: MusicSourceType = MusicSourceType.OPENSUBSONIC

    override fun getGenres(): List<String> = listOf("随机推荐", "最新入库", "热门歌曲")

    override suspend fun getFeatured(genre: String?): Result<List<TrackEntity>> = withContext(Dispatchers.IO) {
        runCatching {
            val server = musicDao.getActiveSubsonicServer()
                ?: throw IllegalStateException("尚未配置 Navidrome / OpenSubsonic 服务器，请点击右上角「自建音源」添加。")

            val quality = configManager.currentConfig().proxySettings.audioQuality
            val url = buildSubsonicUrl(server, "getRandomSongs", mapOf("size" to "30"))
            val root = executeSubsonicJson(url)
            val songs = root.optJSONObject("randomSongs")?.optJSONArray("song") ?: return@runCatching emptyList()
            parseSongsArray(server, songs, quality)
        }
    }

    override suspend fun search(query: String): Result<List<TrackEntity>> = withContext(Dispatchers.IO) {
        runCatching {
            val server = musicDao.getActiveSubsonicServer()
                ?: throw IllegalStateException("尚未配置自建开源音源服务器")

            val quality = configManager.currentConfig().proxySettings.audioQuality
            val url = buildSubsonicUrl(
                server,
                "search3",
                mapOf("query" to query, "songCount" to "30", "albumCount" to "0", "artistCount" to "0")
            )
            val root = executeSubsonicJson(url)
            val songs = root.optJSONObject("searchResult3")?.optJSONArray("song") ?: return@runCatching emptyList()
            parseSongsArray(server, songs, quality)
        }
    }

    suspend fun testConnection(server: SubsonicServerEntity): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val url = buildSubsonicUrl(server, "ping", emptyMap())
            val root = executeSubsonicJson(url)
            val version = root.optString("version", "1.16.1")
            val serverType = root.optString("type", "OpenSubsonic")
            "连接成功 ($serverType v$version)"
        }
    }

    private fun parseSongsArray(
        server: SubsonicServerEntity,
        songs: org.json.JSONArray,
        quality: AudioQuality
    ): List<TrackEntity> {
        val list = mutableListOf<TrackEntity>()
        for (i in 0 until songs.length()) {
            val song = songs.optJSONObject(i) ?: continue
            val id = song.optString("id").takeIf { it.isNotBlank() } ?: continue
            val title = song.optString("title").takeIf { it.isNotBlank() } ?: "未知曲目"
            val artist = song.optString("artist").takeIf { it.isNotBlank() } ?: "未知艺人"
            val album = song.optString("album").takeIf { it.isNotBlank() } ?: server.name
            val durationSec = song.optLong("duration", 0L)
            val suffix = song.optString("suffix", "mp3").uppercase()
            val coverArtId = song.optString("coverArt").takeIf { it.isNotBlank() }

            val streamParams = when (quality) {
                AudioQuality.LOSSLESS -> mapOf("id" to id, "format" to "raw")
                AudioQuality.HIGH -> mapOf("id" to id, "maxBitRate" to "320", "format" to "mp3")
                AudioQuality.STANDARD -> mapOf("id" to id, "maxBitRate" to "128", "format" to "mp3")
            }
            val streamUrl = buildSubsonicUrl(server, "stream", streamParams)
            val artworkUrl = coverArtId?.let {
                buildSubsonicUrl(server, "getCoverArt", mapOf("id" to it, "size" to "512"))
            }
            val effectiveFormat = when (quality) {
                AudioQuality.LOSSLESS -> suffix.ifBlank { "FLAC" }
                AudioQuality.HIGH -> "HQ"
                AudioQuality.STANDARD -> "128K"
            }

            list.add(
                TrackEntity(
                    id = "subsonic_${server.id}_$id",
                    title = title,
                    artist = artist,
                    album = album,
                    durationMs = durationSec * 1000L,
                    artworkUrl = artworkUrl,
                    streamUrl = streamUrl,
                    sourceType = MusicSourceType.OPENSUBSONIC.id,
                    audioFormat = effectiveFormat,
                    inLibrary = false
                )
            )
        }
        return list
    }

    private fun executeSubsonicJson(url: String): JSONObject {
        val req = Request.Builder()
            .url(url)
            .header("User-Agent", "QingYinPlayer/1.0")
            .build()
        okHttpClient.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) throw IllegalStateException("服务器连接失败 (HTTP ${resp.code})")
            val root = JSONObject(resp.body?.string().orEmpty())
                .optJSONObject("subsonic-response")
                ?: throw IllegalStateException("无效的 OpenSubsonic 响应")
            if (root.optString("status") != "ok") {
                val msg = root.optJSONObject("error")?.optString("message") ?: "认证失败或接口错误"
                throw IllegalStateException(msg)
            }
            return root
        }
    }

    private fun buildSubsonicUrl(
        server: SubsonicServerEntity,
        endpoint: String,
        extraParams: Map<String, String>
    ): String {
        val normalizedBase = server.baseUrl.trim().trimEnd('/')
        val fullBase = if (normalizedBase.startsWith("http://") || normalizedBase.startsWith("https://")) {
            normalizedBase
        } else {
            "https://$normalizedBase"
        }
        val salt = UUID.randomUUID().toString().replace("-", "").take(12)
        val token = md5Hex(server.password + salt)
        val parsed = "$fullBase/rest/$endpoint".toHttpUrlOrNull()
            ?: throw IllegalArgumentException("服务器地址格式不正确")
        val builder = parsed.newBuilder()
            .addQueryParameter("u", server.username)
            .addQueryParameter("t", token)
            .addQueryParameter("s", salt)
            .addQueryParameter("v", "1.16.1")
            .addQueryParameter("c", "QingYinPlayer")
            .addQueryParameter("f", "json")
        extraParams.forEach { (k, v) -> builder.addQueryParameter(k, v) }
        return builder.build().toString()
    }

    private fun md5Hex(input: String): String {
        val bytes = MessageDigest.getInstance("MD5").digest(input.toByteArray())
        return bytes.joinToString("") { "%02x".format(it) }
    }
}
