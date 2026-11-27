package com.example.data.remote

import com.example.data.local.MusicDao
import com.example.data.local.MusicSourceConfigManager
import com.example.data.model.MusicSourceType
import com.example.data.model.ProxyPlatform
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

enum class SourceHealthStatus {
    CHECKING,
    HEALTHY,
    DEGRADED,
    UNREACHABLE,
    UNCONFIGURED
}

data class SourceHealthResult(
    val source: MusicSourceType,
    val status: SourceHealthStatus,
    val latencyMs: Long? = null,
    val endpointLabel: String = "",
    val detail: String = "",
    val isUserConfiguredProxy: Boolean = false,
    val checkedAt: Long = System.currentTimeMillis()
) {
    val isAvailable: Boolean
        get() = status == SourceHealthStatus.HEALTHY || status == SourceHealthStatus.DEGRADED

    val sortRank: Int
        get() = when (status) {
            SourceHealthStatus.HEALTHY -> 0
            SourceHealthStatus.DEGRADED -> 1
            SourceHealthStatus.CHECKING -> 2
            SourceHealthStatus.UNREACHABLE -> 3
            SourceHealthStatus.UNCONFIGURED -> 4
        }
}

data class SourceHealthSummary(
    val isChecking: Boolean = false,
    val checkedCount: Int = 0,
    val totalCount: Int = 0,
    val results: Map<MusicSourceType, SourceHealthResult> = emptyMap(),
    val sortedSources: List<MusicSourceType> = MusicSourceType.onlineSources,
    val fastestSource: MusicSourceType? = null,
    val lastCheckedAt: Long = 0L,
    val summaryText: String? = null
) {
    val availableCount: Int
        get() = results.values.count { it.isAvailable }
}

/**
 * Comprehensive connection health checker for all configured open-source music sources.
 * Concurrently probes every enabled source on startup (or on demand), measures round-trip
 * latency against real lightweight API endpoints, verifies valid JSON payloads, ranks all
 * sources by ascending latency, and identifies the fastest healthy source as default.
 */
class SourceHealthChecker(
    baseClient: OkHttpClient,
    private val sourceConfigManager: MusicSourceConfigManager,
    private val proxyAutoProber: ProxyAutoProber,
    private val musicDao: MusicDao,
    private val subsonicProvider: OpenSubsonicSourceProvider
) {
    private val healthClient: OkHttpClient = baseClient.newBuilder()
        .connectTimeout(3500, TimeUnit.MILLISECONDS)
        .readTimeout(4500, TimeUnit.MILLISECONDS)
        .callTimeout(5500, TimeUnit.MILLISECONDS)
        .build()

    private val radioMirrors = listOf(
        "https://de1.api.radio-browser.info" to "DE1 镜像",
        "https://de2.api.radio-browser.info" to "DE2 镜像",
        "https://fi1.api.radio-browser.info" to "FI1 镜像",
        "https://at1.api.radio-browser.info" to "AT1 镜像"
    )

    /**
     * Concurrently checks all [sources], emitting incremental [SourceHealthSummary] snapshots
     * via [onProgress] as each individual source finishes so the UI and startup loader can
     * react immediately to the fastest responding healthy source.
     */
    suspend fun checkAllSources(
        sources: List<MusicSourceType>,
        forceReprobeProxies: Boolean = false,
        onProgress: suspend (SourceHealthSummary) -> Unit = {}
    ): SourceHealthSummary = withContext(Dispatchers.IO) {
        val targets = sources.filter { it != MusicSourceType.LOCAL }.distinct()
            .ifEmpty { MusicSourceType.onlineSources }

        val mutex = Mutex()
        val resultsMap = linkedMapOf<MusicSourceType, SourceHealthResult>()
        targets.forEach { src ->
            resultsMap[src] = SourceHealthResult(
                source = src,
                status = SourceHealthStatus.CHECKING,
                detail = "测速中…"
            )
        }

        val initialSummary = SourceHealthSummary(
            isChecking = true,
            checkedCount = 0,
            totalCount = targets.size,
            results = resultsMap.toMap(),
            sortedSources = targets,
            fastestSource = null,
            summaryText = "正在轮询检测 ${targets.size} 个开源音源连接健康度…"
        )
        onProgress(initialSummary)

        var completedCount = 0

        coroutineScope {
            targets.map { source ->
                async {
                    val result = probeSource(source, forceReprobeProxies)
                    val snapshot = mutex.withLock {
                        resultsMap[source] = result
                        completedCount++
                        val sorted = sortSourcesByHealth(targets, resultsMap)
                        val fastest = sorted.firstOrNull { resultsMap[it]?.isAvailable == true }
                        val fastestMs = fastest?.let { resultsMap[it]?.latencyMs }
                        val progressText = if (fastest != null && fastestMs != null) {
                            "检测中 ($completedCount/${targets.size}) · 当前最快 ${fastest.shortName} ${fastestMs}ms"
                        } else {
                            "正在轮询检测开源音源健康度 ($completedCount/${targets.size})…"
                        }
                        SourceHealthSummary(
                            isChecking = completedCount < targets.size,
                            checkedCount = completedCount,
                            totalCount = targets.size,
                            results = resultsMap.toMap(),
                            sortedSources = sorted,
                            fastestSource = fastest,
                            lastCheckedAt = System.currentTimeMillis(),
                            summaryText = progressText
                        )
                    }
                    onProgress(snapshot)
                }
            }.awaitAll()
        }

        val finalSorted = sortSourcesByHealth(targets, resultsMap)
        val fastest = finalSorted.firstOrNull { resultsMap[it]?.isAvailable == true }
        val availableCount = resultsMap.values.count { it.isAvailable }
        val summaryText = if (fastest != null) {
            val ms = resultsMap[fastest]?.latencyMs
            val msPart = if (ms != null) " (${ms}ms)" else ""
            "共 $availableCount/${targets.size} 个音源可用 · 已按延迟排序，最快默认：${fastest.shortName}$msPart"
        } else {
            "暂未检测到可用在线音源，请检查网络或配置反代节点"
        }

        SourceHealthSummary(
            isChecking = false,
            checkedCount = targets.size,
            totalCount = targets.size,
            results = resultsMap.toMap(),
            sortedSources = finalSorted,
            fastestSource = fastest,
            lastCheckedAt = System.currentTimeMillis(),
            summaryText = summaryText
        )
    }

    private suspend fun probeSource(
        source: MusicSourceType,
        forceReprobeProxies: Boolean
    ): SourceHealthResult {
        return when (source) {
            MusicSourceType.NETEASE_PROXY -> probeProxySource(source, ProxyPlatform.NETEASE, forceReprobeProxies)
            MusicSourceType.QQ_PROXY -> probeProxySource(source, ProxyPlatform.QQ, forceReprobeProxies)
            MusicSourceType.KUWO_PROXY -> probeProxySource(source, ProxyPlatform.KUWO, forceReprobeProxies)
            MusicSourceType.MIGU_PROXY -> probeProxySource(source, ProxyPlatform.MIGU, forceReprobeProxies)
            MusicSourceType.KUGOU_PROXY -> probeProxySource(source, ProxyPlatform.KUGOU, forceReprobeProxies)
            MusicSourceType.CHINESE_RADIO -> probeRadioBrowser(source, chineseOnly = true)
            MusicSourceType.RADIO_BROWSER -> probeRadioBrowser(source, chineseOnly = false)
            MusicSourceType.CHINESE_CATALOG -> probeChineseCatalog(source)
            MusicSourceType.CHINESE_ARCHIVE -> probeInternetArchive(source, chineseQuery = true)
            MusicSourceType.INTERNET_ARCHIVE -> probeInternetArchive(source, chineseQuery = false)
            MusicSourceType.AUDIUS -> probeAudius(source)
            MusicSourceType.OPENSUBSONIC -> probeOpenSubsonic(source)
            MusicSourceType.LOCAL -> SourceHealthResult(
                source = source,
                status = SourceHealthStatus.HEALTHY,
                latencyMs = 1L,
                endpointLabel = "设备本地",
                detail = "离线即刻可用"
            )
        }
    }

    private suspend fun probeProxySource(
        source: MusicSourceType,
        platform: ProxyPlatform,
        forceReprobeProxies: Boolean
    ): SourceHealthResult {
        val settings = sourceConfigManager.currentConfig().proxySettings
        val userConfigured = settings.isUserConfigured(platform)

        if (!forceReprobeProxies && userConfigured) {
            val savedProto = settings.protocolFor(platform)
            val savedUrl = settings.baseUrlFor(platform)
            val probe = proxyAutoProber.probeConfiguredEndpoint(
                platform = platform,
                protocol = savedProto,
                baseUrl = savedUrl,
                label = "自定义 · ${savedProto.displayName}"
            )
            return if (probe != null) {
                SourceHealthResult(
                    source = source,
                    status = statusForLatency(probe.latencyMs),
                    latencyMs = probe.latencyMs,
                    endpointLabel = probe.label,
                    detail = "自定义反代正常 (${probe.latencyMs}ms)",
                    isUserConfiguredProxy = true
                )
            } else {
                SourceHealthResult(
                    source = source,
                    status = SourceHealthStatus.UNREACHABLE,
                    latencyMs = null,
                    endpointLabel = "自定义 · ${savedProto.displayName}",
                    detail = "自定义反代超时或响应异常",
                    isUserConfiguredProxy = true
                )
            }
        }

        val best = proxyAutoProber.findFastestWorkingNode(platform)
        return if (best != null) {
            sourceConfigManager.applyAutoSelectedProxy(
                platform = platform,
                protocol = best.protocol,
                baseUrl = best.baseUrl,
                latencyMs = best.latencyMs,
                forceOverride = forceReprobeProxies
            )
            SourceHealthResult(
                source = source,
                status = statusForLatency(best.latencyMs),
                latencyMs = best.latencyMs,
                endpointLabel = best.label,
                detail = "优选 ${best.label} (${best.latencyMs}ms)",
                isUserConfiguredProxy = false
            )
        } else {
            SourceHealthResult(
                source = source,
                status = SourceHealthStatus.UNREACHABLE,
                latencyMs = null,
                endpointLabel = settings.protocolFor(platform).displayName,
                detail = "公共反代节点暂不可用",
                isUserConfiguredProxy = userConfigured
            )
        }
    }

    private suspend fun probeRadioBrowser(
        source: MusicSourceType,
        chineseOnly: Boolean
    ): SourceHealthResult = coroutineScope {
        val probes = radioMirrors.map { (mirror, label) ->
            async {
                val urlBuilder = "$mirror/json/stations/search".toHttpUrl().newBuilder()
                    .addQueryParameter("order", "votes")
                    .addQueryParameter("reverse", "true")
                    .addQueryParameter("hidebroken", "true")
                    .addQueryParameter("limit", "1")
                if (chineseOnly) {
                    urlBuilder.addQueryParameter("language", "chinese")
                }
                executeProbe(urlBuilder.build().toString(), label) { body ->
                    val arr = JSONArray(body)
                    arr.length() > 0 && arr.optJSONObject(0)?.optString("stationuuid")?.isNotBlank() == true
                }
            }
        }.awaitAll().filterNotNull().minByOrNull { it.first }

        if (probes != null) {
            val (ms, label) = probes
            SourceHealthResult(
                source = source,
                status = statusForLatency(ms),
                latencyMs = ms,
                endpointLabel = "Radio Browser $label",
                detail = "节点响应正常 (${ms}ms)"
            )
        } else {
            SourceHealthResult(
                source = source,
                status = SourceHealthStatus.UNREACHABLE,
                endpointLabel = "Radio Browser",
                detail = "电台镜像连接超时"
            )
        }
    }

    private fun probeChineseCatalog(source: MusicSourceType): SourceHealthResult {
        val url = "https://itunes.apple.com/search".toHttpUrl().newBuilder()
            .addQueryParameter("term", "周杰伦")
            .addQueryParameter("country", "CN")
            .addQueryParameter("media", "music")
            .addQueryParameter("entity", "song")
            .addQueryParameter("limit", "1")
            .build()
            .toString()

        val result = executeProbe(url, "Apple CN Catalog") { body ->
            val arr = JSONObject(body).optJSONArray("results")
            arr != null && arr.length() > 0 && arr.optJSONObject(0)?.optString("previewUrl")?.startsWith("http") == true
        }
        return if (result != null) {
            val (ms, label) = result
            SourceHealthResult(
                source = source,
                status = statusForLatency(ms),
                latencyMs = ms,
                endpointLabel = label,
                detail = "公开曲库响应正常 (${ms}ms)"
            )
        } else {
            SourceHealthResult(
                source = source,
                status = SourceHealthStatus.UNREACHABLE,
                endpointLabel = "Apple CN Catalog",
                detail = "公开曲库请求失败"
            )
        }
    }

    private fun probeInternetArchive(
        source: MusicSourceType,
        chineseQuery: Boolean
    ): SourceHealthResult {
        val q = if (chineseQuery) {
            "mediatype:audio AND guzheng AND format:\"VBR MP3\""
        } else {
            "mediatype:audio AND collection:opensource_audio AND format:\"VBR MP3\""
        }
        val url = "https://archive.org/advancedsearch.php".toHttpUrl().newBuilder()
            .addQueryParameter("q", q)
            .addQueryParameter("fl[]", "identifier")
            .addQueryParameter("rows", "1")
            .addQueryParameter("page", "1")
            .addQueryParameter("output", "json")
            .build()
            .toString()

        val result = executeProbe(url, "archive.org") { body ->
            val docs = JSONObject(body).optJSONObject("response")?.optJSONArray("docs")
            docs != null && docs.length() > 0
        }
        return if (result != null) {
            val (ms, label) = result
            SourceHealthResult(
                source = source,
                status = statusForLatency(ms),
                latencyMs = ms,
                endpointLabel = label,
                detail = "公益档案库连通正常 (${ms}ms)"
            )
        } else {
            SourceHealthResult(
                source = source,
                status = SourceHealthStatus.UNREACHABLE,
                endpointLabel = "archive.org",
                detail = "档案库节点连接超时"
            )
        }
    }

    private fun probeAudius(source: MusicSourceType): SourceHealthResult {
        val url = "https://api.audius.co/v1/tracks/trending?app_name=QingYinMusicPlayer&limit=1"
        val result = executeProbe(url, "api.audius.co") { body ->
            val arr = JSONObject(body).optJSONArray("data")
            arr != null && arr.length() > 0
        }
        return if (result != null) {
            val (ms, label) = result
            SourceHealthResult(
                source = source,
                status = statusForLatency(ms),
                latencyMs = ms,
                endpointLabel = label,
                detail = "去中心化节点正常 (${ms}ms)"
            )
        } else {
            SourceHealthResult(
                source = source,
                status = SourceHealthStatus.UNREACHABLE,
                endpointLabel = "api.audius.co",
                detail = "Audius 节点连接超时"
            )
        }
    }

    private suspend fun probeOpenSubsonic(source: MusicSourceType): SourceHealthResult {
        val server = musicDao.getActiveSubsonicServer()
            ?: return SourceHealthResult(
                source = source,
                status = SourceHealthStatus.UNCONFIGURED,
                latencyMs = null,
                endpointLabel = "未配置服务器",
                detail = "添加 Navidrome / OpenSubsonic 后参与测速"
            )

        val start = System.currentTimeMillis()
        val testResult = subsonicProvider.testConnection(server)
        val elapsed = (System.currentTimeMillis() - start).coerceAtLeast(1L)
        return testResult.fold(
            onSuccess = { info ->
                SourceHealthResult(
                    source = source,
                    status = statusForLatency(elapsed),
                    latencyMs = elapsed,
                    endpointLabel = server.name,
                    detail = "$info (${elapsed}ms)"
                )
            },
            onFailure = { err ->
                SourceHealthResult(
                    source = source,
                    status = SourceHealthStatus.UNREACHABLE,
                    latencyMs = null,
                    endpointLabel = server.name,
                    detail = err.message ?: "自建服务器连接失败"
                )
            }
        )
    }

    private inline fun executeProbe(
        url: String,
        label: String,
        validator: (String) -> Boolean
    ): Pair<Long, String>? {
        val start = System.currentTimeMillis()
        return runCatching {
            val req = Request.Builder()
                .url(url)
                .header("User-Agent", ProxyAutoProber.BROWSER_USER_AGENT)
                .header("Accept", "application/json, text/plain, */*")
                .build()
            healthClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@runCatching null
                val body = resp.body?.string().orEmpty().trim()
                if (body.isBlank() || body.startsWith("<")) return@runCatching null
                val elapsed = (System.currentTimeMillis() - start).coerceAtLeast(1L)
                if (validator(body)) elapsed to label else null
            }
        }.getOrNull()
    }

    private fun statusForLatency(latencyMs: Long): SourceHealthStatus =
        if (latencyMs <= DEGRADED_LATENCY_THRESHOLD_MS) {
            SourceHealthStatus.HEALTHY
        } else {
            SourceHealthStatus.DEGRADED
        }

    companion object {
        const val DEGRADED_LATENCY_THRESHOLD_MS = 1500L

        fun sortSourcesByHealth(
            sources: List<MusicSourceType>,
            results: Map<MusicSourceType, SourceHealthResult>
        ): List<MusicSourceType> {
            val defaultIndex = MusicSourceType.onlineSources.withIndex().associate { it.value to it.index }
            return sources.sortedWith(
                compareBy<MusicSourceType>(
                    { results[it]?.sortRank ?: SourceHealthStatus.CHECKING.ordinal },
                    { results[it]?.latencyMs ?: Long.MAX_VALUE },
                    { defaultIndex[it] ?: Int.MAX_VALUE }
                )
            )
        }
    }
}
