package com.example.data.local

import android.content.Context
import android.net.Uri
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
                .header("User-Agent", "QingYinPlayer/1.0")
                .build()

            val response = okHttpClient.newCall(request).execute()
            if (!response.isSuccessful) {
                throw IllegalStateException("下载失败 (HTTP ${response.code})")
            }

            val body = response.body ?: throw IllegalStateException("音频流响应为空")
            val contentLength = body.contentLength()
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
            Result.success(cachedUri)
        } catch (e: Exception) {
            Result.failure(e)
        } finally {
            _downloadProgress.update { it - track.id }
        }
    }

    suspend fun removeOfflineCache(trackId: String) = withContext(Dispatchers.IO) {
        val existing = musicDao.getTrackById(trackId) ?: return@withContext
        existing.cachedFilePath?.let { path ->
            runCatching {
                val parsed = Uri.parse(path)
                val file = if (parsed.scheme == "file") File(parsed.path.orEmpty()) else File(path)
                if (file.exists()) file.delete()
            }
        }
        musicDao.setCachedFilePath(trackId, null)
    }

    fun getTotalCacheSizeBytes(): Long {
        return cacheDir.listFiles()?.sumOf { it.length() } ?: 0L
    }
}
