package com.example.data.local

import android.content.Context
import android.net.Uri
import android.os.StatFs
import com.example.data.model.MusicSourceType
import com.example.data.model.TrackEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream

data class CacheSourceBreakdown(
    val source: MusicSourceType,
    val trackCount: Int,
    val totalBytes: Long
)

data class CacheStorageStats(
    val totalCacheBytes: Long = 0L,
    val cachedTrackCount: Int = 0,
    val orphanFileCount: Int = 0,
    val orphanBytes: Long = 0L,
    val deviceFreeBytes: Long = 0L,
    val deviceTotalBytes: Long = 0L,
    val trackSizeMap: Map<String, Long> = emptyMap(),
    val sourceBreakdown: List<CacheSourceBreakdown> = emptyList(),
    val formatBreakdown: Map<String, Long> = emptyMap()
)

data class CacheClearResult(
    val clearedCount: Int,
    val freedBytes: Long
)

fun formatStorageSize(bytes: Long): String {
    val safe = bytes.coerceAtLeast(0L)
    return when {
        safe < 1024L -> "$safe B"
        safe < 1024L * 1024L -> "${safe / 1024L} KB"
        safe < 1024L * 1024L * 1024L -> "%.1f MB".format(safe / (1024.0 * 1024.0))
        else -> "%.2f GB".format(safe / (1024.0 * 1024.0 * 1024.0))
    }
}

class OfflineCacheManager(
    private val context: Context,
    private val okHttpClient: OkHttpClient,
    private val musicDao: MusicDao
) {
    private val cacheDir: File by lazy {
        File(context.filesDir, "offline_audio").apply { mkdirs() }
    }

    private val _downloadProgress = MutableStateFlow<Map<String, Float>>(emptyMap())
    val downloadProgress: StateFlow<Map<String, Float>> = _downloadProgress.asStateFlow()

    private val _storageStats = MutableStateFlow(CacheStorageStats())
    val storageStats: StateFlow<CacheStorageStats> = _storageStats.asStateFlow()

    suspend fun cacheTrackOffline(
        track: TrackEntity,
        resolvedStreamUrl: String? = null
    ): Result<String> = withContext(Dispatchers.IO) {
        if (track.isLiveStream) {
            return@withContext Result.failure(IllegalArgumentException("直播电台不支持离线缓存"))
        }
        if (track.isLocalFile) {
            return@withContext Result.failure(IllegalArgumentException("本地文件已在设备中"))
        }
        if (_downloadProgress.value.containsKey(track.id)) {
            return@withContext Result.failure(IllegalStateException("正在缓存中"))
        }

        val targetUrl = resolvedStreamUrl?.takeIf { it.startsWith("http") } ?: track.streamUrl
        if (!targetUrl.startsWith("http")) {
            return@withContext Result.failure(IllegalStateException("无法解析该曲目的下载直链，请检查音源设置"))
        }

        _downloadProgress.update { it + (track.id to 0.02f) }
        try {
            val request = Request.Builder()
                .url(targetUrl)
                .header(
                    "User-Agent",
                    "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"
                )
                .header("Accept", "*/*")
                .build()

            val safeName = track.id.replace(Regex("[^a-zA-Z0-9._-]"), "_")
            val ext = when (track.audioFormat.uppercase()) {
                "FLAC" -> "flac"
                "WAV" -> "wav"
                "OGG" -> "ogg"
                "OPUS" -> "opus"
                "AAC", "M4A" -> "m4a"
                else -> "mp3"
            }
            val tempFile = File(cacheDir, "$safeName.$ext.part")
            val finalFile = File(cacheDir, "$safeName.$ext")

            okHttpClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    throw IllegalStateException("下载失败 (HTTP ${response.code})")
                }
                val contentType = response.header("Content-Type").orEmpty().lowercase()
                if (contentType.startsWith("text/html") || contentType.startsWith("application/json")) {
                    throw IllegalStateException("音源返回了无效页面而非音频流")
                }

                val body = response.body ?: throw IllegalStateException("音频流响应为空")
                val contentLength = body.contentLength()

                body.byteStream().use { input ->
                    FileOutputStream(tempFile).use { output ->
                        val buffer = ByteArray(16 * 1024)
                        var totalRead = 0L
                        var read: Int
                        var lastReportTime = 0L
                        while (input.read(buffer).also { read = it } != -1) {
                            output.write(buffer, 0, read)
                            totalRead += read
                            val now = System.currentTimeMillis()
                            if (now - lastReportTime >= 120L) {
                                lastReportTime = now
                                val progress = if (contentLength > 0L) {
                                    (totalRead.toFloat() / contentLength.toFloat()).coerceIn(0.02f, 0.99f)
                                } else {
                                    ((totalRead % (3 * 1024 * 1024)).toFloat() / (3 * 1024 * 1024).toFloat())
                                        .coerceIn(0.1f, 0.95f)
                                }
                                _downloadProgress.update { it + (track.id to progress) }
                            }
                        }
                        output.flush()
                    }
                }
            }

            if (tempFile.length() < 4096L) {
                tempFile.delete()
                throw IllegalStateException("下载的音频文件过小或已损坏")
            }

            if (finalFile.exists()) finalFile.delete()
            if (!tempFile.renameTo(finalFile)) {
                tempFile.copyTo(finalFile, overwrite = true)
                tempFile.delete()
            }

            val cachedUri = Uri.fromFile(finalFile).toString()
            val existing = musicDao.getTrackById(track.id)
            if (existing == null) {
                musicDao.upsertTrack(
                    track.copy(
                        cachedFilePath = cachedUri,
                        inLibrary = true,
                        addedAt = System.currentTimeMillis()
                    )
                )
            } else {
                musicDao.setCachedFilePath(track.id, cachedUri)
            }
            refreshStorageStatsInternal()
            Result.success(cachedUri)
        } catch (e: Exception) {
            Result.failure(e)
        } finally {
            _downloadProgress.update { it - track.id }
        }
    }

    suspend fun removeOfflineCache(trackId: String): CacheClearResult = withContext(Dispatchers.IO) {
        val existing = musicDao.getTrackById(trackId)
        var freed = 0L
        var cleared = 0
        existing?.cachedFilePath?.let { path ->
            runCatching {
                val file = resolveCachedFile(path)
                if (file.exists()) {
                    freed += file.length()
                    file.delete()
                }
            }
            musicDao.setCachedFilePath(trackId, null)
            cleared = 1
        }
        refreshStorageStatsInternal()
        CacheClearResult(clearedCount = cleared, freedBytes = freed)
    }

    suspend fun removeOfflineCaches(trackIds: Collection<String>): CacheClearResult = withContext(Dispatchers.IO) {
        val uniqueIds = trackIds.distinct()
        if (uniqueIds.isEmpty()) {
            return@withContext CacheClearResult(clearedCount = 0, freedBytes = 0L)
        }
        var freed = 0L
        val clearedIds = mutableListOf<String>()
        for (id in uniqueIds) {
            val track = musicDao.getTrackById(id) ?: continue
            val path = track.cachedFilePath
            if (!path.isNullOrBlank()) {
                runCatching {
                    val file = resolveCachedFile(path)
                    if (file.exists()) {
                        freed += file.length()
                        file.delete()
                    }
                }
                clearedIds.add(id)
            }
        }
        if (clearedIds.isNotEmpty()) {
            clearedIds.chunked(200).forEach { batch ->
                musicDao.clearCachedFilePaths(batch)
            }
        }
        refreshStorageStatsInternal()
        CacheClearResult(clearedCount = clearedIds.size, freedBytes = freed)
    }

    suspend fun clearAllOfflineCaches(): CacheClearResult = withContext(Dispatchers.IO) {
        val cachedTracks = musicDao.getCachedTracksOnce()
        var freed = 0L
        val deletedPaths = HashSet<String>()

        for (track in cachedTracks) {
            track.cachedFilePath?.let { path ->
                runCatching {
                    val file = resolveCachedFile(path)
                    if (file.exists()) {
                        freed += file.length()
                        deletedPaths.add(file.absolutePath)
                        file.delete()
                    }
                }
            }
        }

        // Also purge any orphan or incomplete .part files inside offline_audio directory
        cacheDir.listFiles()?.forEach { file ->
            if (file.isFile && file.absolutePath !in deletedPaths) {
                freed += file.length()
                file.delete()
            }
        }

        musicDao.clearAllCachedFilePaths()
        refreshStorageStatsInternal()
        CacheClearResult(clearedCount = cachedTracks.size, freedBytes = freed)
    }

    suspend fun cleanOrphanCacheFiles(): CacheClearResult = withContext(Dispatchers.IO) {
        val cachedTracks = musicDao.getCachedTracksOnce()
        val referencedPaths = cachedTracks.mapNotNull { track ->
            track.cachedFilePath?.let { runCatching { resolveCachedFile(it).absolutePath }.getOrNull() }
        }.toHashSet()

        var freed = 0L
        var removed = 0
        cacheDir.listFiles()?.forEach { file ->
            if (file.isFile && file.absolutePath !in referencedPaths) {
                freed += file.length()
                if (file.delete()) removed++
            }
        }
        refreshStorageStatsInternal()
        CacheClearResult(clearedCount = removed, freedBytes = freed)
    }

    suspend fun refreshStorageStats(): CacheStorageStats = withContext(Dispatchers.IO) {
        refreshStorageStatsInternal()
    }

    fun getTotalCacheSizeBytes(): Long {
        return cacheDir.listFiles()?.sumOf { it.length() } ?: 0L
    }

    private suspend fun refreshStorageStatsInternal(): CacheStorageStats {
        val cachedTracks = musicDao.getCachedTracksOnce()
        val trackSizes = LinkedHashMap<String, Long>(cachedTracks.size)
        val referencedPaths = HashSet<String>(cachedTracks.size)
        val sourceAccumulator = LinkedHashMap<MusicSourceType, Pair<Int, Long>>()
        val formatAccumulator = LinkedHashMap<String, Long>()
        var trackedBytes = 0L

        for (track in cachedTracks) {
            val path = track.cachedFilePath ?: continue
            val file = runCatching { resolveCachedFile(path) }.getOrNull()
            val size = if (file != null && file.exists()) {
                referencedPaths.add(file.absolutePath)
                file.length()
            } else {
                0L
            }
            trackSizes[track.id] = size
            trackedBytes += size

            val prev = sourceAccumulator[track.source] ?: (0 to 0L)
            sourceAccumulator[track.source] = (prev.first + 1) to (prev.second + size)

            val fmt = track.audioFormat.uppercase().ifBlank { "MP3" }
            formatAccumulator[fmt] = (formatAccumulator[fmt] ?: 0L) + size
        }

        var orphanCount = 0
        var orphanBytes = 0L
        cacheDir.listFiles()?.forEach { file ->
            if (file.isFile && file.absolutePath !in referencedPaths) {
                orphanCount++
                orphanBytes += file.length()
            }
        }

        val (freeBytes, totalBytes) = runCatching {
            val stat = StatFs(cacheDir.absolutePath)
            stat.availableBytes to stat.totalBytes
        }.getOrDefault(0L to 0L)

        val breakdown = sourceAccumulator.entries
            .map { (source, pair) ->
                CacheSourceBreakdown(
                    source = source,
                    trackCount = pair.first,
                    totalBytes = pair.second
                )
            }
            .sortedByDescending { it.totalBytes }

        val snapshot = CacheStorageStats(
            totalCacheBytes = trackedBytes + orphanBytes,
            cachedTrackCount = cachedTracks.size,
            orphanFileCount = orphanCount,
            orphanBytes = orphanBytes,
            deviceFreeBytes = freeBytes,
            deviceTotalBytes = totalBytes,
            trackSizeMap = trackSizes,
            sourceBreakdown = breakdown,
            formatBreakdown = formatAccumulator
        )
        _storageStats.value = snapshot
        return snapshot
    }

    private fun resolveCachedFile(path: String): File {
        val parsed = Uri.parse(path)
        return if (parsed.scheme == "file") File(parsed.path.orEmpty()) else File(path)
    }
}
