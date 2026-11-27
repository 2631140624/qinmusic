package com.example.data.local

import android.content.Context
import android.content.Intent
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.OpenableColumns
import androidx.documentfile.provider.DocumentFile
import com.example.data.model.MusicSourceType
import com.example.data.model.TrackEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.security.MessageDigest

class LocalAudioImporter(private val context: Context) {

    private val supportedExtensions = setOf(
        "mp3", "flac", "wav", "aac", "m4a", "ogg", "opus", "wma", "aiff", "alac", "webm"
    )

    private val artworkDir: File by lazy {
        File(context.filesDir, "local_artwork").apply { mkdirs() }
    }

    private val playlistCoversDir: File by lazy {
        File(context.filesDir, "playlist_covers").apply { mkdirs() }
    }

    suspend fun importAudioUris(uris: List<Uri>): List<TrackEntity> = withContext(Dispatchers.IO) {
        val imported = mutableListOf<TrackEntity>()
        for (uri in uris) {
            takePersistableReadPermission(uri)
            extractTrackFromUri(uri, sidecarLyrics = null)?.let { imported.add(it) }
        }
        imported
    }

    suspend fun importAudioFolder(treeUri: Uri): List<TrackEntity> = withContext(Dispatchers.IO) {
        takePersistableReadPermission(treeUri)
        val root = DocumentFile.fromTreeUri(context, treeUri) ?: return@withContext emptyList()
        val audioFiles = mutableListOf<DocumentFile>()
        val lrcMap = mutableMapOf<String, DocumentFile>()

        collectAudioAndLyrics(root, audioFiles, lrcMap, depth = 0)

        val imported = mutableListOf<TrackEntity>()
        for (doc in audioFiles) {
            val baseName = doc.name?.substringBeforeLast('.')?.lowercase()
            val lyrics = baseName?.let { lrcMap[it] }?.let { readTextSafely(it.uri) }
            extractTrackFromUri(doc.uri, sidecarLyrics = lyrics)?.let { imported.add(it) }
        }
        imported
    }

    suspend fun persistPickedCoverImage(sourceUri: Uri): String? = withContext(Dispatchers.IO) {
        runCatching {
            val file = File(playlistCoversDir, "cover_${System.currentTimeMillis()}.jpg")
            context.contentResolver.openInputStream(sourceUri)?.use { input ->
                file.outputStream().use { output -> input.copyTo(output) }
            }
            Uri.fromFile(file).toString()
        }.getOrNull()
    }

    suspend fun readLyricsFile(uri: Uri): String? = withContext(Dispatchers.IO) {
        readTextSafely(uri)
    }

    private fun collectAudioAndLyrics(
        dir: DocumentFile,
        audioOut: MutableList<DocumentFile>,
        lrcOut: MutableMap<String, DocumentFile>,
        depth: Int
    ) {
        if (depth > 5 || audioOut.size >= 500) return
        val children = runCatching { dir.listFiles() }.getOrDefault(emptyArray())
        for (child in children) {
            if (child.isDirectory) {
                collectAudioAndLyrics(child, audioOut, lrcOut, depth + 1)
            } else if (child.isFile) {
                val name = child.name ?: continue
                val ext = name.substringAfterLast('.', "").lowercase()
                when {
                    ext == "lrc" -> lrcOut[name.substringBeforeLast('.').lowercase()] = child
                    ext in supportedExtensions || child.type?.startsWith("audio/") == true -> {
                        audioOut.add(child)
                    }
                }
            }
        }
    }

    private fun extractTrackFromUri(uri: Uri, sidecarLyrics: String?): TrackEntity? {
        val displayName = queryDisplayName(uri) ?: uri.lastPathSegment ?: "未知曲目"
        val fallbackTitle = displayName.substringBeforeLast('.').ifBlank { displayName }
        val ext = displayName.substringAfterLast('.', "").uppercase()

        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(context, uri)
            val title = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE)
                ?.takeIf { it.isNotBlank() } ?: fallbackTitle
            val artist = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST)
                ?.takeIf { it.isNotBlank() }
                ?: retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUMARTIST)
                    ?.takeIf { it.isNotBlank() }
                ?: "本地音乐人"
            val album = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUM)
                ?.takeIf { it.isNotBlank() } ?: "本地曲库"
            val durationMs = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                ?.toLongOrNull() ?: 0L
            val mimeType = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_MIMETYPE)
                ?: context.contentResolver.getType(uri)

            val trackId = "local_${sha256Short(uri.toString())}"
            val artworkPath = retriever.embeddedPicture?.let { bytes ->
                val artFile = File(artworkDir, "$trackId.jpg")
                runCatching { artFile.writeBytes(bytes) }
                Uri.fromFile(artFile).toString()
            }

            TrackEntity(
                id = trackId,
                title = title,
                artist = artist,
                album = album,
                durationMs = durationMs,
                artworkUrl = artworkPath,
                streamUrl = uri.toString(),
                sourceType = MusicSourceType.LOCAL.id,
                audioFormat = detectAudioFormat(ext, mimeType),
                cachedFilePath = null,
                isFavorite = false,
                inLibrary = true,
                lyricsText = sidecarLyrics,
                addedAt = System.currentTimeMillis()
            )
        } catch (_: Exception) {
            val trackId = "local_${sha256Short(uri.toString())}"
            TrackEntity(
                id = trackId,
                title = fallbackTitle,
                artist = "本地音乐人",
                album = "本地曲库",
                durationMs = 0L,
                artworkUrl = null,
                streamUrl = uri.toString(),
                sourceType = MusicSourceType.LOCAL.id,
                audioFormat = detectAudioFormat(ext, context.contentResolver.getType(uri)),
                inLibrary = true,
                lyricsText = sidecarLyrics,
                addedAt = System.currentTimeMillis()
            )
        } finally {
            runCatching { retriever.release() }
        }
    }

    private fun detectAudioFormat(ext: String, mimeType: String?): String {
        val cleanExt = ext.uppercase()
        if (cleanExt in setOf("FLAC", "WAV", "ALAC", "AIFF", "MP3", "AAC", "M4A", "OGG", "OPUS")) {
            return cleanExt
        }
        val mime = mimeType?.lowercase().orEmpty()
        return when {
            "flac" in mime -> "FLAC"
            "wav" in mime || "wave" in mime -> "WAV"
            "mp4" in mime || "m4a" in mime || "aac" in mime -> "AAC"
            "opus" in mime -> "OPUS"
            "ogg" in mime -> "OGG"
            else -> "MP3"
        }
    }

    private fun takePersistableReadPermission(uri: Uri) {
        runCatching {
            context.contentResolver.takePersistableUriPermission(
                uri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION
            )
        }
    }

    private fun queryDisplayName(uri: Uri): String? {
        return runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                ?.use { cursor ->
                    if (cursor.moveToFirst()) cursor.getString(0) else null
                }
        }.getOrNull()
    }

    private fun readTextSafely(uri: Uri): String? {
        return runCatching {
            context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
        }.getOrNull()
    }

    private fun sha256Short(input: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(input.toByteArray())
        return digest.take(10).joinToString("") { "%02x".format(it) }
    }
}
