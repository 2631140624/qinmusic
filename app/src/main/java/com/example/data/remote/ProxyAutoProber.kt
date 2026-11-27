package com.example.data.remote

import com.example.data.model.OpenProxyProtocol
import com.example.data.model.ProxyPlatform
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

data class ProxyCandidate(
    val protocol: OpenProxyProtocol,
    val baseUrl: String,
    val label: String
)

data class ProxyProbeSuccess(
    val platform: ProxyPlatform,
    val protocol: OpenProxyProtocol,
    val baseUrl: String,
    val latencyMs: Long,
    val label: String
)

/**
 * Probes open-source reverse-proxy candidate nodes concurrently on app startup (or on-demand),
 * verifying BOTH metadata/search JSON AND actual audio stream URL resolution & HTTP reachability,
 * then selecting the lowest-latency genuinely playable endpoint for each platform.
 */
class ProxyAutoProber(
    baseClient: OkHttpClient
) {
    private val probeClient: OkHttpClient = baseClient.newBuilder()
        .connectTimeout(4500, TimeUnit.MILLISECONDS)
        .readTimeout(5500, TimeUnit.MILLISECONDS)
        .callTimeout(7000, TimeUnit.MILLISECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .build()

    private val streamVerifyClient: OkHttpClient = baseClient.newBuilder()
        .connectTimeout(3500, TimeUnit.MILLISECONDS)
        .readTimeout(4500, TimeUnit.MILLISECONDS)
        .callTimeout(5500, TimeUnit.MILLISECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .build()

    fun candidatesFor(platform: ProxyPlatform): List<ProxyCandidate> = when (platform) {
        ProxyPlatform.NETEASE -> listOf(
            ProxyCandidate(OpenProxyProtocol.GDSTUDIO, "https://music-api.gdstudio.xyz/api.php", "GDStudio 聚合"),
            ProxyCandidate(OpenProxyProtocol.METING, "https://api.injahow.cn/meting/", "Injahow Meting"),
            ProxyCandidate(OpenProxyProtocol.METING, "https://meting.qjqq.cn/", "QJQQ Meting"),
            ProxyCandidate(OpenProxyProtocol.METING, "https://api.qijieya.cn/meting/", "Qijieya Meting"),
            ProxyCandidate(OpenProxyProtocol.METING, "https://musicapi.qijieya.cn/meting/", "Qijieya 新节点"),
            ProxyCandidate(OpenProxyProtocol.METING, "https://api.i-meto.com/meting/api", "i-Meto Meting")
        )

        ProxyPlatform.QQ -> listOf(
            ProxyCandidate(OpenProxyProtocol.GDSTUDIO, "https://music-api.gdstudio.xyz/api.php", "GDStudio 聚合"),
            ProxyCandidate(OpenProxyProtocol.METING, "https://api.injahow.cn/meting/", "Injahow Meting"),
            ProxyCandidate(OpenProxyProtocol.METING, "https://meting.qjqq.cn/", "QJQQ Meting"),
            ProxyCandidate(OpenProxyProtocol.METING, "https://api.qijieya.cn/meting/", "Qijieya Meting"),
            ProxyCandidate(OpenProxyProtocol.METING, "https://musicapi.qijieya.cn/meting/", "Qijieya 新节点")
        )

        ProxyPlatform.KUGOU -> listOf(
            ProxyCandidate(OpenProxyProtocol.GDSTUDIO, "https://music-api.gdstudio.xyz/api.php", "GDStudio 聚合")
        )

        ProxyPlatform.KUWO, ProxyPlatform.MIGU -> listOf(
            ProxyCandidate(OpenProxyProtocol.GDSTUDIO, "https://music-api.gdstudio.xyz/api.php", "GDStudio 聚合")
        )
    }

    /**
     * Probes a single user-configured reverse-proxy endpoint without altering saved configuration.
     */
    suspend fun probeConfiguredEndpoint(
        platform: ProxyPlatform,
        protocol: OpenProxyProtocol,
        baseUrl: String,
        label: String = protocol.displayName
    ): ProxyProbeSuccess? = withContext(Dispatchers.IO) {
        val clean = baseUrl.trim().ifBlank { protocol.defaultEndpoint }
        probeSingle(platform, ProxyCandidate(protocol = protocol, baseUrl = clean, label = label))
    }

    /**
     * Concurrently probes all candidate nodes for [platform] and returns all genuinely playable
     * endpoints sorted by ascending latency.
     */
    suspend fun findWorkingNodesRanked(platform: ProxyPlatform): List<ProxyProbeSuccess> = withContext(Dispatchers.IO) {
        val candidates = candidatesFor(platform)
        coroutineScope {
            candidates.map { candidate ->
                async { probeSingle(platform, candidate) }
            }.awaitAll()
                .filterNotNull()
                .sortedBy { it.latencyMs }
        }
    }

    /**
     * Concurrently probes all candidate nodes for [platform] and returns the genuinely working
     * endpoint with the lowest round-trip latency in milliseconds, or null if none succeeded.
     */
    suspend fun findFastestWorkingNode(platform: ProxyPlatform): ProxyProbeSuccess? =
        findWorkingNodesRanked(platform).firstOrNull()

    /**
     * Lightweight audio stream reachability check using a 1 KB byte-range GET.
     * Rejects HTTP 4xx/5xx, HTML error pages, JSON error responses, and tiny stub files
     * so broken/expired/copyright-blocked links are filtered out before handing to ExoPlayer.
     */
    fun verifyAudioStreamReachable(url: String): Boolean {
        if (!url.startsWith("http://") && !url.startsWith("https://")) return false
        return runCatching {
            val request = Request.Builder()
                .url(url)
                .header("User-Agent", BROWSER_USER_AGENT)
                .header("Accept", "*/*")
                .header("Range", "bytes=0-1023")
                .build()
            streamVerifyClient.newCall(request).execute().use { resp ->
                val code = resp.code
                val contentType = resp.header("Content-Type").orEmpty().lowercase()
                // Reject HTML/JSON/XML/plain-text error payloads even if returned with HTTP 200
                if (contentType.startsWith("text/html") ||
                    contentType.startsWith("application/json") ||
                    contentType.startsWith("text/plain") ||
                    contentType.startsWith("application/xml") ||
                    contentType.startsWith("text/xml")
                ) {
                    return@runCatching false
                }
                if (code == 206 || code == 200) {
                    val contentLength = resp.header("Content-Length")?.toLongOrNull()
                    val contentRange = resp.header("Content-Range")
                    // If server returned full response (200) with tiny payload (< 4 KB), it's likely an empty/error stub
                    if (code == 200 && contentRange.isNullOrBlank() && contentLength != null && contentLength in 0L..4095L) {
                        return@runCatching false
                    }
                    true
                } else if (code == 416) {
                    // Range not satisfiable can happen on servers rejecting Range headers on valid audio
                    contentType.startsWith("audio/") || contentType.contains("octet-stream") || contentType.contains("mpeg")
                } else {
                    false
                }
            }
        }.getOrDefault(false)
    }

    private fun probeSingle(platform: ProxyPlatform, candidate: ProxyCandidate): ProxyProbeSuccess? {
        val probeUrl = buildProbeUrl(platform, candidate) ?: return null
        val start = System.currentTimeMillis()
        return runCatching {
            val request = Request.Builder()
                .url(probeUrl)
                .header("User-Agent", BROWSER_USER_AGENT)
                .header("Accept", "application/json, text/plain, */*")
                .build()
            probeClient.newCall(request).execute().use { resp ->
                if (!resp.isSuccessful) return@runCatching null
                val body = resp.body?.string().orEmpty().trim()
                val elapsed = (System.currentTimeMillis() - start).coerceAtLeast(1L)
                if (isPayloadPlayable(platform, candidate, body)) {
                    ProxyProbeSuccess(
                        platform = platform,
                        protocol = candidate.protocol,
                        baseUrl = candidate.baseUrl,
                        latencyMs = elapsed,
                        label = candidate.label
                    )
                } else {
                    null
                }
            }
        }.getOrNull()
    }

    private fun buildProbeUrl(platform: ProxyPlatform, candidate: ProxyCandidate): String? {
        val cleanBase = candidate.baseUrl.trimEnd('/')
        val encodedKeyword = URLEncoder.encode("晴天", "UTF-8")
        return when (candidate.protocol) {
            OpenProxyProtocol.GDSTUDIO -> candidate.baseUrl.toHttpUrlOrNull()?.newBuilder()
                ?.addQueryParameter("types", "search")
                ?.addQueryParameter("source", platform.id)
                ?.addQueryParameter("name", "海阔天空")
                ?.addQueryParameter("count", "3")
                ?.addQueryParameter("pages", "1")
                ?.build()?.toString()

            OpenProxyProtocol.METING -> {
                val builder = candidate.baseUrl.toHttpUrlOrNull()?.newBuilder()
                    ?.addQueryParameter("server", platform.id)
                when (platform) {
                    // Standard Meting APIs reliably support type=playlist / type=song (many do NOT support type=search)
                    ProxyPlatform.NETEASE -> builder
                        ?.addQueryParameter("type", "playlist")
                        ?.addQueryParameter("id", "3778678")

                    ProxyPlatform.QQ -> builder
                        ?.addQueryParameter("type", "song")
                        ?.addQueryParameter("id", "0039MnYb0qxYhV")

                    else -> builder
                        ?.addQueryParameter("type", "search")
                        ?.addQueryParameter("id", "海阔天空")
                }
                builder?.build()?.toString()
            }

            OpenProxyProtocol.NETEASE_ENHANCED -> "$cleanBase/cloudsearch?keywords=$encodedKeyword&type=1&limit=2"
            OpenProxyProtocol.QQ_MUSIC_API -> "$cleanBase/search?key=$encodedKeyword&t=0&pageSize=2"
            OpenProxyProtocol.KUGOU_API -> "$cleanBase/search?keywords=$encodedKeyword&pagesize=2"
        }
    }

    /**
     * Validates not only JSON structure, but also verifies that GDStudio and Meting nodes
     * actually resolve to a reachable audio stream (catching nodes where search works but playback is dead).
     */
    private fun isPayloadPlayable(
        platform: ProxyPlatform,
        candidate: ProxyCandidate,
        body: String
    ): Boolean {
        if (body.isBlank() || body.startsWith("<")) return false
        return runCatching {
            when (candidate.protocol) {
                OpenProxyProtocol.GDSTUDIO -> {
                    if (!body.startsWith("[")) return false
                    val arr = JSONArray(body)
                    if (arr.length() == 0) return false
                    // Verify at least one of the returned songs resolves a real playable URL
                    for (i in 0 until minOf(arr.length(), 3)) {
                        val item = arr.optJSONObject(i) ?: continue
                        val id = item.optString("id").takeIf { it.isNotBlank() } ?: continue
                        val urlReq = candidate.baseUrl.toHttpUrlOrNull()?.newBuilder()
                            ?.addQueryParameter("types", "url")
                            ?.addQueryParameter("source", platform.id)
                            ?.addQueryParameter("id", id)
                            ?.addQueryParameter("br", "320")
                            ?.build()?.toString() ?: continue
                        val resolved = runCatching {
                            val req = Request.Builder()
                                .url(urlReq)
                                .header("User-Agent", BROWSER_USER_AGENT)
                                .header("Accept", "application/json, text/plain, */*")
                                .build()
                            probeClient.newCall(req).execute().use { r ->
                                if (!r.isSuccessful) return@runCatching null
                                JSONObject(r.body?.string().orEmpty()).optString("url")
                                    .takeIf { it.startsWith("http") }
                            }
                        }.getOrNull()
                        if (!resolved.isNullOrBlank() && verifyAudioStreamReachable(resolved)) {
                            return true
                        }
                    }
                    false
                }

                OpenProxyProtocol.METING -> {
                    if (!body.startsWith("[")) return false
                    val arr = JSONArray(body)
                    if (arr.length() == 0) return false
                    for (i in 0 until minOf(arr.length(), 3)) {
                        val item = arr.optJSONObject(i) ?: continue
                        val streamUrl = item.optString("url").takeIf { it.startsWith("http") } ?: continue
                        if (verifyAudioStreamReachable(streamUrl)) {
                            return true
                        }
                    }
                    false
                }

                OpenProxyProtocol.NETEASE_ENHANCED -> {
                    val root = JSONObject(body)
                    val songs = root.optJSONObject("result")?.optJSONArray("songs")
                    songs != null && songs.length() > 0
                }

                OpenProxyProtocol.QQ_MUSIC_API -> {
                    val root = JSONObject(body)
                    val data = root.optJSONObject("data") ?: root
                    val list = data.optJSONArray("list") ?: data.optJSONObject("song")?.optJSONArray("list")
                    list != null && list.length() > 0
                }

                OpenProxyProtocol.KUGOU_API -> {
                    val root = JSONObject(body)
                    val lists = root.optJSONObject("data")?.optJSONArray("lists")
                    lists != null && lists.length() > 0
                }
            }
        }.getOrDefault(false)
    }

    companion object {
        const val BROWSER_USER_AGENT =
            "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"
    }
}
