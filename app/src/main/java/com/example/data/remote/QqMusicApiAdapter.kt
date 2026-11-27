package com.example.data.remote

import android.util.Base64
import com.example.data.model.MusicSourceType
import com.example.data.model.OpenProxyProtocol
import com.example.data.model.ParsedLyrics
import com.example.data.model.TrackEntity
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder

/**
 * Protocol adapter for MIT-licensed QQMusicApi instances (`jsososo/QQMusicApi`, `Rain120/qq-music-api`).
 * Supports search (`/search`), playback URL resolution (`/song/url` & `/song/urls`), and lyrics (`/lyric`)
 * with automatic Cookie injection for full-length VIP stream playback.
 */
internal object QqMusicApiAdapter {

    fun search(
        baseUrl: String,
        query: String,
        cookie: String,
        executeGet: (url: String, cookie: String?) -> String
    ): List<TrackEntity> {
        val cleanBase = baseUrl.trimEnd('/')
        val encoded = URLEncoder.encode(query, "UTF-8")
        val body = executeGet("$cleanBase/search?key=$encoded&t=0&pageSize=25", cookie)
        val root = JSONObject(body)
        val data = root.optJSONObject("data") ?: root
        val list = data.optJSONArray("list")
            ?: data.optJSONObject("song")?.optJSONArray("list")
            ?: return emptyList()
        return parseSongArray(cleanBase, list)
    }

    fun resolvePlayableUrl(
        baseUrl: String,
        songMid: String,
        bitrate: Int,
        cookie: String,
        executeGet: (url: String, cookie: String?) -> String
    ): String? {
        val cleanBase = baseUrl.trimEnd('/')
        val typeCandidates = when {
            bitrate >= 740 -> listOf("flac", "320", "128")
            bitrate >= 256 -> listOf("320", "128")
            else -> listOf("128")
        }
        val encodedMid = URLEncoder.encode(songMid, "UTF-8")

        // 1. Primary jsososo/QQMusicApi & Rain120 endpoint with graceful downgrade: /song/url?id=<mid>&type=<type>
        for (typeParam in typeCandidates) {
            runCatching {
                val root = JSONObject(executeGet("$cleanBase/song/url?id=$encodedMid&type=$typeParam", cookie))
                extractUrlFromResponse(root, songMid)?.let { return it }
            }
        }

        // 2. Fallback /song/urls?id=<mid>
        return runCatching {
            val root = JSONObject(executeGet("$cleanBase/song/urls?id=$encodedMid", cookie))
            extractUrlFromResponse(root, songMid)
        }.getOrNull()
    }

    fun fetchLyrics(
        baseUrl: String,
        songMid: String,
        cookie: String,
        executeGet: (url: String, cookie: String?) -> String
    ): Pair<ParsedLyrics, String?>? {
        val cleanBase = baseUrl.trimEnd('/')
        val encodedMid = URLEncoder.encode(songMid, "UTF-8")
        return runCatching {
            val root = JSONObject(executeGet("$cleanBase/lyric?songmid=$encodedMid", cookie))
            val data = root.optJSONObject("data") ?: root
            val rawLyric = decodeMaybeBase64(data.optString("lyric")).takeIf { it.isNotBlank() }
            val rawTrans = decodeMaybeBase64(data.optString("trans").ifBlank { data.optString("tlyric") })
                .takeIf { it.isNotBlank() }
            val encoded = LrcParser.encodeBilingualRaw(rawLyric, rawTrans) ?: return@runCatching null
            val label = if (rawTrans != null) "QQ音乐双语同步歌词" else "QQ音乐开源代理歌词"
            LrcParser.parseBilingual(rawLyric, rawTrans, sourceLabel = label) to encoded
        }.getOrNull()
    }

    private fun parseSongArray(cleanBase: String, list: JSONArray): List<TrackEntity> {
        val encodedBase = URLEncoder.encode(cleanBase, "UTF-8")
        val results = mutableListOf<TrackEntity>()
        for (i in 0 until list.length()) {
            val item = list.optJSONObject(i) ?: continue
            val mid = item.optString("songmid")
                .ifBlank { item.optString("mid") }
                .takeIf { it.isNotBlank() } ?: continue
            val title = item.optString("songname")
                .ifBlank { item.optString("name") }
                .takeIf { it.isNotBlank() } ?: continue

            val singers = item.optJSONArray("singer")
            val artist = buildString {
                if (singers != null) {
                    for (j in 0 until singers.length()) {
                        val name = singers.optJSONObject(j)?.optString("name")
                        if (!name.isNullOrBlank()) {
                            if (isNotEmpty()) append(" / ")
                            append(name)
                        }
                    }
                }
            }.ifBlank { "QQ音乐人" }

            val albumObj = item.optJSONObject("album")
            val albumName = item.optString("albumname")
                .ifBlank { albumObj?.optString("name").orEmpty() }
                .ifBlank { "QQ 音乐" }
            val albumMid = item.optString("albummid")
                .ifBlank { albumObj?.optString("mid").orEmpty() }
            val artworkUrl = if (albumMid.isNotBlank()) {
                "https://y.gtimg.cn/music/photo_new/T002R300x300M000$albumMid.jpg"
            } else {
                null
            }
            val intervalSec = item.optLong("interval", 0L)
            val durationMs = if (intervalSec > 10_000L) intervalSec else intervalSec * 1000L

            results.add(
                TrackEntity(
                    id = "qq_api_$mid",
                    title = title,
                    artist = artist,
                    album = albumName,
                    durationMs = durationMs,
                    artworkUrl = artworkUrl,
                    streamUrl = "${OpenProxyMusicSourceProvider.PROXY_SCHEME}${OpenProxyProtocol.QQ_MUSIC_API.id}/tencent/$mid?base=$encodedBase",
                    sourceType = MusicSourceType.QQ_PROXY.id,
                    audioFormat = "HQ",
                    inLibrary = false
                )
            )
        }
        return results
    }

    private fun extractUrlFromResponse(root: JSONObject, songMid: String): String? {
        val dataObj = root.optJSONObject("data")
        val fromMap = dataObj?.optString(songMid)?.takeIf { it.startsWith("http") }
        if (fromMap != null) return fromMap

        val fromDirectData = root.optString("data").takeIf { it.startsWith("http") }
        if (fromDirectData != null) return fromDirectData

        val fromUrlField = dataObj?.optString("url")?.takeIf { it.startsWith("http") }
            ?: root.optString("url").takeIf { it.startsWith("http") }
        return fromUrlField
    }

    private fun decodeMaybeBase64(raw: String): String {
        val trimmed = raw.trim()
        if (trimmed.isBlank() || trimmed == "null") return ""
        if (trimmed.contains("[0") || trimmed.contains("[ti:") || trimmed.contains("\n")) {
            return trimmed
        }
        return runCatching {
            val decoded = String(Base64.decode(trimmed, Base64.DEFAULT), Charsets.UTF_8)
            if (decoded.contains("[") || decoded.any { it.code > 127 }) decoded else trimmed
        }.getOrDefault(trimmed)
    }
}
