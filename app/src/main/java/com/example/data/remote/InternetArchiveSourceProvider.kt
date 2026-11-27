package com.example.data.remote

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

class InternetArchiveSourceProvider(
    private val okHttpClient: OkHttpClient
) : MusicSourceProvider {

    override val sourceType: MusicSourceType = MusicSourceType.INTERNET_ARCHIVE

    override fun getGenres(): List<String> = listOf(
        "精选音乐",
        "古典钢琴",
        "爵士现场",
        "环境纯音",
        "民谣木吉他",
        "电子实验"
    )

    override suspend fun getFeatured(genre: String?): Result<List<TrackEntity>> = withContext(Dispatchers.IO) {
        runCatching {
            val luceneQuery = when (genre) {
                "古典钢琴" -> "mediatype:audio AND (subject:classical OR subject:piano) AND format:\"VBR MP3\""
                "爵士现场" -> "mediatype:audio AND subject:jazz AND format:\"VBR MP3\""
                "环境纯音" -> "mediatype:audio AND (subject:ambient OR subject:instrumental) AND format:\"VBR MP3\""
                "民谣木吉他" -> "mediatype:audio AND (subject:acoustic OR subject:folk) AND format:\"VBR MP3\""
                "电子实验" -> "mediatype:audio AND subject:electronic AND format:\"VBR MP3\""
                else -> "mediatype:audio AND collection:opensource_audio AND format:\"VBR MP3\""
            }
            searchAndResolve(luceneQuery, sort = "downloads desc")
        }
    }

    override suspend fun search(query: String): Result<List<TrackEntity>> = withContext(Dispatchers.IO) {
        runCatching {
            val escaped = query.trim().replace("\"", "")
            val luceneQuery = "mediatype:audio AND ($escaped) AND (format:\"VBR MP3\" OR format:FLAC)"
            searchAndResolve(luceneQuery, sort = "downloads desc")
        }
    }

    private suspend fun searchAndResolve(luceneQuery: String, sort: String): List<TrackEntity> = coroutineScope {
        val searchUrl = "https://archive.org/advancedsearch.php".toHttpUrl().newBuilder()
            .addQueryParameter("q", luceneQuery)
            .addQueryParameter("fl[]", "identifier")
            .addQueryParameter("fl[]", "title")
            .addQueryParameter("fl[]", "creator")
            .addQueryParameter("sort[]", sort)
            .addQueryParameter("rows", "14")
            .addQueryParameter("page", "1")
            .addQueryParameter("output", "json")
            .build()

        val searchReq = Request.Builder()
            .url(searchUrl)
            .header("User-Agent", "QingYinPlayer/1.0")
            .build()

        val identifiers = okHttpClient.newCall(searchReq).execute().use { resp ->
            if (!resp.isSuccessful) throw IllegalStateException("Internet Archive 请求失败 (${resp.code})")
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
                    }?.takeIf { it.isNotBlank() } ?: "Internet Archive"
                    add(Triple(id, title, creator))
                }
            }
        }

        // Resolve playable audio files in parallel (limit to first 10 items for snappy loading)
        identifiers.take(10).map { (identifier, itemTitle, itemCreator) ->
            async(Dispatchers.IO) {
                resolveTracksFromItem(identifier, itemTitle, itemCreator)
            }
        }.awaitAll().flatten().take(30)
    }

    private fun resolveTracksFromItem(
        identifier: String,
        itemTitle: String,
        itemCreator: String
    ): List<TrackEntity> {
        return runCatching {
            val req = Request.Builder()
                .url("https://archive.org/metadata/$identifier")
                .header("User-Agent", "QingYinPlayer/1.0")
                .build()

            okHttpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return emptyList()
                val root = JSONObject(resp.body?.string().orEmpty())
                val files = root.optJSONArray("files") ?: return emptyList()

                val flacFiles = mutableListOf<JSONObject>()
                val mp3Files = mutableListOf<JSONObject>()

                for (i in 0 until files.length()) {
                    val f = files.optJSONObject(i) ?: continue
                    val name = f.optString("name")
                    if (name.isBlank() || name.contains("_64kb")) continue
                    val lower = name.lowercase()
                    when {
                        lower.endsWith(".mp3") -> mp3Files.add(f)
                        lower.endsWith(".flac") -> flacFiles.add(f)
                    }
                }

                // Prefer MP3 for fast streaming, or FLAC if available (tag format accurately)
                val chosenFiles = if (mp3Files.isNotEmpty()) {
                    mp3Files.take(3)
                } else {
                    flacFiles.take(2)
                }

                val artworkUrl = "https://archive.org/services/img/$identifier"
                chosenFiles.mapNotNull { fileObj ->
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
                        id = "archive_${identifier}_${fileName.hashCode()}",
                        title = trackTitle,
                        artist = artist,
                        album = itemTitle,
                        durationMs = lengthSec * 1000L,
                        artworkUrl = artworkUrl,
                        streamUrl = streamUrl,
                        sourceType = MusicSourceType.INTERNET_ARCHIVE.id,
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
