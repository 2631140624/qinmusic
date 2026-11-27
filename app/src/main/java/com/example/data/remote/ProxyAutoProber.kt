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
 * verifying that each node genuinely returns playable JSON track data (not empty/HTML/error)
 * and selecting the lowest-latency working endpoint for each platform.
 */
class ProxyAutoProber(
    baseClient: OkHttpClient
) {
    private val probeClient: OkHttpClient = baseClient.newBuilder()
        .connectTimeout(4, TimeUnit.SECONDS)
        .readTimeout(5, TimeUnit.SECONDS)
        .callTimeout(6, TimeUnit.SECONDS)
        .build()

    fun candidatesFor(platform: ProxyPlatform): List<ProxyCandidate> = when (platform) {
        ProxyPlatform.NETEASE -> listOf(
            ProxyCandidate(OpenProxyProtocol.GDSTUDIO, "https://music-api.gdstudio.xyz/api.php", "GDStudio 聚合"),
            ProxyCandidate(OpenProxyProtocol.METING, "https://api.injahow.cn/meting/", "Injahow Meting"),
            ProxyCandidate(OpenProxyProtocol.METING, "https://meting.qjqq.cn/", "QJQQ Meting"),
            ProxyCandidate(OpenProxyProtocol.METING, "https://api.qijieya.cn/meting/", "Qijieya Meting"),
            ProxyCandidate(OpenProxyProtocol.METING, "https://api.i-meto.com/meting/api", "i-Meto Meting"),
            ProxyCandidate(OpenProxyProtocol.NETEASE_ENHANCED, "https://netease-cloud-music-api.vercel.app", "NeteaseApi Vercel")
        )

        ProxyPlatform.QQ -> listOf(
            ProxyCandidate(OpenProxyProtocol.GDSTUDIO, "https://music-api.gdstudio.xyz/api.php", "GDStudio 聚合"),
            ProxyCandidate(OpenProxyProtocol.METING, "https://api.injahow.cn/meting/", "Injahow Meting"),
            ProxyCandidate(OpenProxyProtocol.METING, "https://meting.qjqq.cn/", "QJQQ Meting"),
            ProxyCandidate(OpenProxyProtocol.METING, "https://api.qijieya.cn/meting/", "Qijieya Meting"),
            ProxyCandidate(OpenProxyProtocol.QQ_MUSIC_API, "https://qq-music-api.vercel.app", "QQMusicApi Vercel")
        )

        ProxyPlatform.KUGOU -> listOf(
            ProxyCandidate(OpenProxyProtocol.GDSTUDIO, "https://music-api.gdstudio.xyz/api.php", "GDStudio 聚合"),
            ProxyCandidate(OpenProxyProtocol.METING, "https://api.injahow.cn/meting/", "Injahow Meting"),
            ProxyCandidate(OpenProxyProtocol.METING, "https://meting.qjqq.cn/", "QJQQ Meting"),
            ProxyCandidate(OpenProxyProtocol.METING, "https://api.qijieya.cn/meting/", "Qijieya Meting"),
            ProxyCandidate(OpenProxyProtocol.KUGOU_API, "https://kugou-music-api.vercel.app", "KuGouApi Vercel")
        )

        ProxyPlatform.KUWO, ProxyPlatform.MIGU -> listOf(
            ProxyCandidate(OpenProxyProtocol.GDSTUDIO, "https://music-api.gdstudio.xyz/api.php", "GDStudio 聚合"),
            ProxyCandidate(OpenProxyProtocol.METING, "https://api.injahow.cn/meting/", "Injahow Meting"),
            ProxyCandidate(OpenProxyProtocol.METING, "https://meting.qjqq.cn/", "QJQQ Meting"),
            ProxyCandidate(OpenProxyProtocol.METING, "https://api.qijieya.cn/meting/", "Qijieya Meting")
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
     * Concurrently probes all candidate nodes for [platform] and returns the genuinely working
     * endpoint with the lowest round-trip latency in milliseconds, or null if none succeeded.
     */
    suspend fun findFastestWorkingNode(platform: ProxyPlatform): ProxyProbeSuccess? = withContext(Dispatchers.IO) {
        val candidates = candidatesFor(platform)
        coroutineScope {
            candidates.map { candidate ->
                async { probeSingle(platform, candidate) }
            }.awaitAll()
                .filterNotNull()
                .minByOrNull { it.latencyMs }
        }
    }

    private fun probeSingle(platform: ProxyPlatform, candidate: ProxyCandidate): ProxyProbeSuccess? {
        val probeUrl = buildProbeUrl(platform, candidate) ?: return null
        val start = System.currentTimeMillis()
        return runCatching {
            val request = Request.Builder()
                .url(probeUrl)
                .header("User-Agent", "Mozilla/5.0 (Linux; Android 14) QingYinPlayer/1.0")
                .header("Accept", "application/json, text/plain, */*")
                .build()
            probeClient.newCall(request).execute().use { resp ->
                if (!resp.isSuccessful) return@runCatching null
                val body = resp.body?.string().orEmpty().trim()
                val elapsed = (System.currentTimeMillis() - start).coerceAtLeast(1L)
                if (isPayloadGenuinelyValid(candidate.protocol, body)) {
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
        val encodedKeyword = URLEncoder.encode("周杰伦", "UTF-8")
        return when (candidate.protocol) {
            OpenProxyProtocol.GDSTUDIO -> candidate.baseUrl.toHttpUrlOrNull()?.newBuilder()
                ?.addQueryParameter("types", "search")
                ?.addQueryParameter("source", platform.id)
                ?.addQueryParameter("name", "周杰伦")
                ?.addQueryParameter("count", "2")
                ?.addQueryParameter("pages", "1")
                ?.build()?.toString()

            OpenProxyProtocol.METING -> {
                val builder = candidate.baseUrl.toHttpUrlOrNull()?.newBuilder()
                    ?.addQueryParameter("server", platform.id)
                if (platform == ProxyPlatform.NETEASE) {
                    builder?.addQueryParameter("type", "playlist")
                        ?.addQueryParameter("id", "3778678")
                } else {
                    builder?.addQueryParameter("type", "search")
                        ?.addQueryParameter("id", "周杰伦")
                }
                builder?.build()?.toString()
            }

            OpenProxyProtocol.NETEASE_ENHANCED -> "$cleanBase/cloudsearch?keywords=$encodedKeyword&type=1&limit=2"
            OpenProxyProtocol.QQ_MUSIC_API -> "$cleanBase/search?key=$encodedKeyword&t=0&pageSize=2"
            OpenProxyProtocol.KUGOU_API -> "$cleanBase/search?keywords=$encodedKeyword&pagesize=2"
        }
    }

    private fun isPayloadGenuinelyValid(protocol: OpenProxyProtocol, body: String): Boolean {
        if (body.isBlank() || body.startsWith("<")) return false
        return runCatching {
            when (protocol) {
                OpenProxyProtocol.GDSTUDIO -> {
                    if (!body.startsWith("[")) return false
                    val arr = JSONArray(body)
                    if (arr.length() == 0) return false
                    val first = arr.optJSONObject(0) ?: return false
                    first.optString("id").isNotBlank() && first.optString("name").isNotBlank()
                }

                OpenProxyProtocol.METING -> {
                    if (!body.startsWith("[")) return false
                    val arr = JSONArray(body)
                    if (arr.length() == 0) return false
                    val first = arr.optJSONObject(0) ?: return false
                    first.optString("url").startsWith("http") &&
                        (first.optString("name").isNotBlank() || first.optString("title").isNotBlank())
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
}
