package com.example.data.remote

import com.example.data.local.MusicSourceConfigManager
import com.example.data.model.AudioQuality
import com.example.data.model.MusicSourceType
import com.example.data.model.TrackEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.net.URLEncoder

/**
 * Full-length free Chinese traditional & Mandarin/Cantonese audio collections
 * sourced from Internet Archive's open-access library (supports full playback & offline caching).
 */
class ChineseArchiveSourceProvider(
    private val okHttpClient: OkHttpClient,
    private val configManager: MusicSourceConfigManager
) : MusicSourceProvider {

    override val sourceType: MusicSourceType = MusicSourceType.CHINESE_ARCHIVE

    override fun getGenres(): List<String> = listOf(
        "古筝名曲",
        "古琴雅韵",
        "二胡笛子",
        "中国民乐",
        "华语老歌"
    )

    override suspend fun getFeatured(genre: String?): Result<List<TrackEntity>> = withContext(Dispatchers.IO) {
        runCatching {
            val lucene = when (genre) {
                "古琴雅韵" -> "mediatype:audio AND (guqin OR \"古琴\") AND format:\"VBR MP3\""
                "二胡笛子" -> "mediatype:audio AND (erhu OR dizi OR \"二胡\" OR \"笛子\") AND format:\"VBR MP3\""
                "中国民乐" -> "mediatype:audio AND (\"chinese music\" OR \"chinese traditional\" OR \"民乐\") AND format:\"VBR MP3\""
                "华语老歌" -> "mediatype:audio AND (mandarin OR cantonese OR \"华语\" OR \"中文歌曲\") AND format:\"VBR MP3\""
                else -> "mediatype:audio AND (guzheng OR \"古筝\") AND format:\"VBR MP3\""
            }
            searchAndResolve(lucene)
        }
    }

    override suspend fun search(query: String): Result<List<TrackEntity>> = withContext(Dispatchers.IO) {
        runCatching {
            val escaped = query.trim().replace("\"", "")
            val lucene = "mediatype:audio AND ($escaped) AND (format:\"VBR MP3\" OR format:FLAC)"
            searchAndResolve(lucene)
        }
    }

    private suspend fun searchAndResolve(luceneQuery: String): List<TrackEntity> = coroutineScope {
        val searchUrl = "https://archive.org/advancedsearch.php".toHttpUrl().newBuilder()
            .addQueryParameter("q", luceneQuery)
            .addQueryParameter("fl[]", "identifier")
            .addQueryParameter("fl[]", "title")
            .addQueryParameter("fl[]", "creator")
            .addQueryParameter("sort[]", "downloads desc")
            .addQueryParameter("rows", "12")
            .addQueryParameter("page", "1")
            .addQueryParameter("output", "json")
            .build()

        val searchReq = Request.Builder()
            .url(searchUrl)
            .header("User-Agent", ProxyAutoProber.BROWSER_USER_AGENT)
            .build()

        val identifiers = okHttpClient.newCall(searchReq).execute().use { resp ->
            if (!resp.isSuccessful) throw IllegalStateException("民乐档案库请求失败 (${resp.code})")
            val root = JSONObject(resp.body?.string().orEmpty())
            val docs = root.optJSONObject("response")?.optJSONArray("docs") ?: return@coroutineScope emptyList()
            buildList {
                for (i in 0 until docs.length()) {
                    val doc = docs.optJSONObject(i) ?: continue
                    val id = doc.optString("identifier").takeIf { it.isNotBlank() } ?: continue
                    val title = doc.optString("title").takeIf { it.isNotBlank() } ?: id
                    val creator = when (val c = doc.opt("creator")) {
                        is String -> c
                        is org.json.JSONArray -> c.optString(0)
                        else -> null
                    }?.takeIf { it.isNotBlank() } ?: "华语民乐档案"
                    add(Triple(id, title, creator))
                }
            }
        }

        val quality = configManager.currentConfig().proxySettings.audioQuality
        identifiers.take(6).map { (identifier, itemTitle, itemCreator) ->
            async(Dispatchers.IO) {
                resolveTracksFromItem(identifier, itemTitle, itemCreator, quality)
            }
        }.awaitAll().flatten().take(24)
    }

    private fun resolveTracksFromItem(
        identifier: String,
        itemTitle: String,
        itemCreator: String,
        quality: AudioQuality
    ): List<TrackEntity> {
        return runCatching {
            val req = Request.Builder()
                .url("https://archive.org/metadata/$identifier")
                .header("User-Agent", ProxyAutoProber.BROWSER_USER_AGENT)
                .build()

            okHttpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return emptyList()
                val root = JSONObject(resp.body?.string().orEmpty())
                if (root.optBoolean("is_dark", false)) return emptyList()
                val meta = root.optJSONObject("metadata")
                if (meta?.optString("access-restricted-item").equals("true", ignoreCase = true)) {
                    return emptyList()
                }
                val files = root.optJSONArray("files") ?: return emptyList()

                val standardMp3Files = mutableListOf<JSONObject>()
                val highMp3Files = mutableListOf<JSONObject>()
                val flacFiles = mutableListOf<JSONObject>()

                for (i in 0 until files.length()) {
                    val f = files.optJSONObject(i) ?: continue
                    if (f.optString("private").equals("true", ignoreCase = true)) continue
                    if (f.optString("source").equals("metadata", ignoreCase = true)) continue
                    val sizeBytes = f.optString("size").toLongOrNull()
                    if (sizeBytes != null && sizeBytes < 10_000L) continue
                    val name = f.optString("name")
                    if (name.isBlank()) continue
                    val lower = name.lowercase()
                    when {
                        lower.endsWith(".flac") -> flacFiles.add(f)
                        lower.endsWith(".mp3") && lower.contains("_64kb") -> standardMp3Files.add(f)
                        lower.endsWith(".mp3") -> highMp3Files.add(f)
                    }
                }

                val chosen = when (quality) {
                    AudioQuality.LOSSLESS -> when {
                        flacFiles.isNotEmpty() -> flacFiles.take(2)
                        highMp3Files.isNotEmpty() -> highMp3Files.take(3)
                        else -> standardMp3Files.take(3)
                    }
                    AudioQuality.HIGH -> when {
                        highMp3Files.isNotEmpty() -> highMp3Files.take(3)
                        flacFiles.isNotEmpty() -> flacFiles.take(2)
                        else -> standardMp3Files.take(3)
                    }
                    AudioQuality.STANDARD -> when {
                        standardMp3Files.isNotEmpty() -> standardMp3Files.take(3)
                        highMp3Files.isNotEmpty() -> highMp3Files.take(3)
                        else -> flacFiles.take(2)
                    }
                }
                val artworkUrl = "https://archive.org/services/img/$identifier"
                chosen.mapNotNull { fileObj ->
                    val fileName = fileObj.optString("name").takeIf { it.isNotBlank() } ?: return@mapNotNull null
                    val trackTitle = fileObj.optString("title").takeIf { it.isNotBlank() }
                        ?: fileName.substringAfterLast('/').substringBeforeLast('.')
                    val artist = fileObj.optString("creator").takeIf { it.isNotBlank() }
                        ?: fileObj.optString("artist").takeIf { it.isNotBlank() }
                        ?: itemCreator
                    val lengthSec = parseDurationSeconds(fileObj.optString("length"))
                    val encodedPath = fileName.split("/").joinToString("/") { segment ->
                        URLEncoder.encode(segment, "UTF-8").replace("+", "%20")
                    }
                    val streamUrl = "https://archive.org/download/$identifier/$encodedPath"
                    val format = if (fileName.lowercase().endsWith(".flac")) "FLAC" else "MP3"

                    TrackEntity(
                        id = "cn_arc_${identifier}_${fileName.hashCode()}",
                        title = trackTitle,
                        artist = artist,
                        album = itemTitle,
                        durationMs = lengthSec * 1000L,
                        artworkUrl = artworkUrl,
                        streamUrl = streamUrl,
                        sourceType = MusicSourceType.CHINESE_ARCHIVE.id,
                        audioFormat = format,
                        inLibrary = false
                    )
                }
            }
        }.getOrDefault(emptyList())
    }

    private fun parseDurationSeconds(raw: String): Long {
        if (raw.isBlank()) return 0L
        raw.toDoubleOrNull()?.let { return it.toLong() }
        val parts = raw.split(":").mapNotNull { it.toDoubleOrNull()?.toLong() }
        return when (parts.size) {
            2 -> parts[0] * 60L + parts[1]
            3 -> parts[0] * 3600L + parts[1] * 60L + parts[2]
            else -> 0L
        }
    }
}
