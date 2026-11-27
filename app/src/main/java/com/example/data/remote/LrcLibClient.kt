package com.example.data.remote

import com.example.data.model.ParsedLyrics
import com.example.data.model.TrackEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.abs

class LrcLibClient(private val okHttpClient: OkHttpClient) {

    suspend fun fetchLyrics(track: TrackEntity): Pair<ParsedLyrics, String?> = withContext(Dispatchers.IO) {
        if (track.isLiveStream) {
            return@withContext ParsedLyrics(sourceLabel = "电台直播") to null
        }

        val cleanTitle = cleanQuery(track.title)
        val cleanArtist = cleanQuery(track.artist)
        val durationSec = if (track.durationMs > 45_000L) track.durationMs / 1000L else 0L

        // 1. Exact match via /api/get when full track duration is known
        if (durationSec > 0L && cleanTitle.isNotBlank() && cleanArtist.isNotBlank()) {
            runCatching {
                val urlBuilder = "https://lrclib.net/api/get".toHttpUrl().newBuilder()
                    .addQueryParameter("track_name", cleanTitle)
                    .addQueryParameter("artist_name", cleanArtist)
                    .addQueryParameter("duration", durationSec.toString())
                if (track.album.isNotBlank() && track.album != "本地曲库") {
                    urlBuilder.addQueryParameter("album_name", cleanQuery(track.album))
                }
                executeSingleGet(urlBuilder.build().toString())?.let { return@withContext it }
            }
        }

        // 2. Structured search via /api/search?track_name=...&artist_name=...
        if (cleanTitle.isNotBlank() && cleanArtist.isNotBlank() &&
            cleanArtist != "本地音乐人" && cleanArtist != "未知艺人"
        ) {
            runCatching {
                val url = "https://lrclib.net/api/search".toHttpUrl().newBuilder()
                    .addQueryParameter("track_name", cleanTitle)
                    .addQueryParameter("artist_name", cleanArtist)
                    .build()
                    .toString()
                executeSearchAndPickBest(url, durationSec)?.let { return@withContext it }
            }
        }

        // 3. Free-text fallback via /api/search?q=...
        runCatching {
            val query = listOf(cleanTitle, cleanArtist)
                .filter { it.isNotBlank() && it != "本地音乐人" && it != "未知艺人" }
                .joinToString(" ")
            if (query.isBlank()) return@withContext ParsedLyrics() to null
            val url = "https://lrclib.net/api/search".toHttpUrl().newBuilder()
                .addQueryParameter("q", query)
                .build()
                .toString()
            executeSearchAndPickBest(url, durationSec)?.let { return@withContext it }
        }

        // 4. Title-only fallback (helpful when artist string has English/Chinese alias mismatch)
        if (cleanTitle.isNotBlank()) {
            runCatching {
                val url = "https://lrclib.net/api/search".toHttpUrl().newBuilder()
                    .addQueryParameter("track_name", cleanTitle)
                    .build()
                    .toString()
                executeSearchAndPickBest(url, durationSec)?.let { return@withContext it }
            }
        }

        ParsedLyrics() to null
    }

    private fun executeSingleGet(url: String): Pair<ParsedLyrics, String?>? {
        val req = Request.Builder()
            .url(url)
            .header("User-Agent", USER_AGENT)
            .build()
        okHttpClient.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) return null
            val body = resp.body?.string().orEmpty()
            if (body.isBlank()) return null
            return parseLrcLibObject(JSONObject(body))
        }
    }

    private fun executeSearchAndPickBest(url: String, targetDurationSec: Long): Pair<ParsedLyrics, String?>? {
        val req = Request.Builder()
            .url(url)
            .header("User-Agent", USER_AGENT)
            .build()
        okHttpClient.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) return null
            val body = resp.body?.string().orEmpty()
            if (!body.startsWith("[")) return null
            val arr = JSONArray(body)
            if (arr.length() == 0) return null

            var bestSynced: Pair<Double, Pair<ParsedLyrics, String?>>? = null
            var fallbackPlain: Pair<ParsedLyrics, String?>? = null

            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val parsed = parseLrcLibObject(obj) ?: continue
                if (parsed.first.isSynced) {
                    val itemDuration = obj.optDouble("duration", 0.0)
                    val score = if (targetDurationSec > 0L && itemDuration > 0.0) {
                        abs(itemDuration - targetDurationSec.toDouble())
                    } else {
                        i.toDouble()
                    }
                    if (bestSynced == null || score < bestSynced.first) {
                        bestSynced = score to parsed
                    }
                } else if (fallbackPlain == null) {
                    fallbackPlain = parsed
                }
            }
            return bestSynced?.second ?: fallbackPlain
        }
    }

    private fun parseLrcLibObject(obj: JSONObject): Pair<ParsedLyrics, String?>? {
        val instrumental = obj.optBoolean("instrumental", false)
        val synced = obj.optString("syncedLyrics", "").takeIf { it.isNotBlank() && it != "null" }
        val plain = obj.optString("plainLyrics", "").takeIf { it.isNotBlank() && it != "null" }
        return when {
            synced != null -> LrcParser.parse(synced, sourceLabel = "LRCLIB 同步歌词") to synced
            plain != null -> LrcParser.parse(plain, sourceLabel = "LRCLIB 歌词") to plain
            instrumental -> ParsedLyrics(isInstrumental = true, sourceLabel = "LRCLIB") to null
            else -> null
        }
    }

    private fun cleanQuery(raw: String): String {
        return raw
            .replace(Regex("""\s*\([^)]*\)"""), "")
            .replace(Regex("""\s*（[^）]*）"""), "")
            .replace(Regex("""\s*\[[^]]*]"""), "")
            .replace(Regex("""\s*【[^】]*】"""), "")
            .replace(Regex("""(?i)\s*-\s*(single|ep|live|remaster.*|伴奏)$"""), "")
            .replace(Regex("""(?i)\b(feat\.?|ft\.?|official|audio|remix|hq|flac)\b.*"""), "")
            .trim()
            .ifBlank { raw.trim() }
    }

    companion object {
        private const val USER_AGENT = "QingYinPlayer/1.0 (https://github.com/qingyin-player)"
    }
}
