package com.example.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.drawable.BitmapDrawable
import android.widget.RemoteViews
import coil.ImageLoader
import coil.request.ImageRequest
import coil.request.SuccessResult
import com.example.MainActivity
import com.example.QingYinApplication
import com.example.R
import com.example.data.model.MusicSourceType
import com.example.player.PlayerState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class WidgetPlaybackSnapshot(
    val trackId: String = "",
    val title: String = "",
    val artist: String = "",
    val artworkUrl: String? = null,
    val sourceLabel: String = "",
    val isPlaying: Boolean = false,
    val isLiveStream: Boolean = false,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L
) {
    val hasTrack: Boolean
        get() = title.isNotBlank()
}

/**
 * Coordinates Apple Music minimalist home-screen widget updates with smart throttling,
 * rounded album artwork caching, and zero-overhead skipping when no widgets are pinned.
 */
object MusicWidgetUpdater {

    private const val PREFS_NAME = "qingyin_music_widget_prefs"
    private const val KEY_TRACK_ID = "track_id"
    private const val KEY_TITLE = "title"
    private const val KEY_ARTIST = "artist"
    private const val KEY_ARTWORK_URL = "artwork_url"
    private const val KEY_SOURCE_LABEL = "source_label"
    private const val KEY_IS_PLAYING = "is_playing"
    private const val KEY_IS_LIVE = "is_live"
    private const val KEY_POSITION_MS = "position_ms"
    private const val KEY_DURATION_MS = "duration_ms"

    private const val PROGRESS_UPDATE_MIN_INTERVAL_MS = 900L

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    @Volatile
    private var lastSyncedTrackId: String? = null

    @Volatile
    private var lastSyncedPlaying: Boolean? = null

    @Volatile
    private var lastProgressPushAtMs: Long = 0L

    @Volatile
    private var cachedArtworkKey: String? = null

    @Volatile
    private var cachedRoundedArtwork: Bitmap? = null

    fun syncFromPlayerState(context: Context, state: PlayerState, force: Boolean = false) {
        val appContext = context.applicationContext
        val track = state.currentTrack
        val snapshot = if (track != null) {
            WidgetPlaybackSnapshot(
                trackId = track.id,
                title = track.title,
                artist = track.artist,
                artworkUrl = track.artworkUrl,
                sourceLabel = MusicSourceType.fromId(track.sourceType).shortName,
                isPlaying = state.isPlaying,
                isLiveStream = track.isLiveStream,
                positionMs = state.positionMs.coerceAtLeast(0L),
                durationMs = state.durationMs.coerceAtLeast(track.durationMs).coerceAtLeast(0L)
            )
        } else {
            WidgetPlaybackSnapshot()
        }

        val now = System.currentTimeMillis()
        val metadataChanged = snapshot.trackId != lastSyncedTrackId || snapshot.isPlaying != lastSyncedPlaying
        if (!force && !metadataChanged && (now - lastProgressPushAtMs) < PROGRESS_UPDATE_MIN_INTERVAL_MS) {
            return
        }

        lastSyncedTrackId = snapshot.trackId
        lastSyncedPlaying = snapshot.isPlaying
        lastProgressPushAtMs = now

        saveSnapshot(appContext, snapshot)

        val manager = AppWidgetManager.getInstance(appContext)
        val widgetIds = manager.getAppWidgetIds(
            ComponentName(appContext, QingYinMusicWidgetProvider::class.java)
        )
        if (widgetIds.isEmpty()) return

        scope.launch {
            pushToWidgets(appContext, manager, widgetIds, snapshot)
        }
    }

    fun refreshWidgetsFromStorage(context: Context, appWidgetIds: IntArray? = null) {
        val appContext = context.applicationContext
        val manager = AppWidgetManager.getInstance(appContext)
        val targetIds = appWidgetIds ?: manager.getAppWidgetIds(
            ComponentName(appContext, QingYinMusicWidgetProvider::class.java)
        )
        if (targetIds.isEmpty()) return

        val liveState = (appContext as? QingYinApplication)?.container?.playbackManager?.playerState?.value
        val snapshot = if (liveState?.currentTrack != null) {
            val t = liveState.currentTrack!!
            WidgetPlaybackSnapshot(
                trackId = t.id,
                title = t.title,
                artist = t.artist,
                artworkUrl = t.artworkUrl,
                sourceLabel = MusicSourceType.fromId(t.sourceType).shortName,
                isPlaying = liveState.isPlaying,
                isLiveStream = t.isLiveStream,
                positionMs = liveState.positionMs.coerceAtLeast(0L),
                durationMs = liveState.durationMs.coerceAtLeast(t.durationMs).coerceAtLeast(0L)
            )
        } else {
            loadSnapshot(appContext)
        }

        scope.launch {
            pushToWidgets(appContext, manager, targetIds, snapshot)
        }
    }

    private suspend fun pushToWidgets(
        context: Context,
        manager: AppWidgetManager,
        widgetIds: IntArray,
        snapshot: WidgetPlaybackSnapshot
    ) {
        val artworkBitmap = resolveRoundedArtwork(context, snapshot.artworkUrl)
        val views = buildRemoteViews(context, snapshot, artworkBitmap)
        withContext(Dispatchers.Main) {
            widgetIds.forEach { id ->
                runCatching { manager.updateAppWidget(id, views) }
            }
        }
    }

    private fun buildRemoteViews(
        context: Context,
        snapshot: WidgetPlaybackSnapshot,
        artworkBitmap: Bitmap?
    ): RemoteViews {
        val views = RemoteViews(context.packageName, R.layout.widget_music_player)

        val statusText = when {
            !snapshot.hasTrack -> context.getString(R.string.widget_status_idle)
            snapshot.isPlaying && snapshot.sourceLabel.isNotBlank() ->
                "${context.getString(R.string.widget_status_playing)} · ${snapshot.sourceLabel}"
            snapshot.isPlaying -> context.getString(R.string.widget_status_playing)
            snapshot.sourceLabel.isNotBlank() ->
                "${context.getString(R.string.widget_status_paused)} · ${snapshot.sourceLabel}"
            else -> context.getString(R.string.widget_status_paused)
        }
        views.setTextViewText(R.id.widget_status_badge, statusText)
        views.setTextViewText(
            R.id.widget_title,
            if (snapshot.hasTrack) snapshot.title else context.getString(R.string.widget_empty_title)
        )
        views.setTextViewText(
            R.id.widget_artist,
            if (snapshot.hasTrack) snapshot.artist else context.getString(R.string.widget_empty_artist)
        )

        if (artworkBitmap != null) {
            views.setImageViewBitmap(R.id.widget_artwork, artworkBitmap)
        } else {
            views.setImageViewResource(R.id.widget_artwork, R.drawable.img_default_artwork_1795796997676)
        }

        if (snapshot.isLiveStream) {
            views.setProgressBar(R.id.widget_progress, 1000, 1000, false)
            views.setTextViewText(R.id.widget_time_current, "LIVE")
            views.setTextViewText(R.id.widget_time_total, context.getString(R.string.player_live))
        } else {
            val progressPermille = if (snapshot.durationMs > 0L) {
                ((snapshot.positionMs * 1000L) / snapshot.durationMs).toInt().coerceIn(0, 1000)
            } else {
                0
            }
            views.setProgressBar(R.id.widget_progress, 1000, progressPermille, false)
            views.setTextViewText(R.id.widget_time_current, formatTime(snapshot.positionMs))
            views.setTextViewText(R.id.widget_time_total, formatTime(snapshot.durationMs))
        }

        views.setImageViewResource(
            R.id.widget_btn_play_pause,
            if (snapshot.isPlaying) R.drawable.ic_widget_pause else R.drawable.ic_widget_play
        )
        views.setContentDescription(
            R.id.widget_btn_play_pause,
            context.getString(if (snapshot.isPlaying) R.string.cd_pause else R.string.cd_play)
        )

        val openAppIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(MainActivity.EXTRA_OPEN_NOW_PLAYING, snapshot.hasTrack)
        }
        val openAppPendingIntent = PendingIntent.getActivity(
            context,
            REQ_OPEN_APP,
            openAppIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        views.setOnClickPendingIntent(R.id.widget_root, openAppPendingIntent)
        views.setOnClickPendingIntent(R.id.widget_header_area, openAppPendingIntent)

        views.setOnClickPendingIntent(
            R.id.widget_btn_prev,
            createControlPendingIntent(context, QingYinMusicWidgetProvider.ACTION_SKIP_PREVIOUS, REQ_PREV)
        )
        views.setOnClickPendingIntent(
            R.id.widget_btn_play_pause,
            createControlPendingIntent(context, QingYinMusicWidgetProvider.ACTION_PLAY_PAUSE, REQ_PLAY_PAUSE)
        )
        views.setOnClickPendingIntent(
            R.id.widget_btn_next,
            createControlPendingIntent(context, QingYinMusicWidgetProvider.ACTION_SKIP_NEXT, REQ_NEXT)
        )

        return views
    }

    private fun createControlPendingIntent(context: Context, action: String, requestCode: Int): PendingIntent {
        val intent = Intent(context, QingYinMusicWidgetProvider::class.java).apply {
            this.action = action
        }
        return PendingIntent.getBroadcast(
            context,
            requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private suspend fun resolveRoundedArtwork(context: Context, artworkUrl: String?): Bitmap? {
        val cacheKey = artworkUrl?.takeIf { it.isNotBlank() } ?: DEFAULT_ARTWORK_KEY
        if (cacheKey == cachedArtworkKey && cachedRoundedArtwork?.isRecycled == false) {
            return cachedRoundedArtwork
        }

        val targetPx = (68 * context.resources.displayMetrics.density).toInt().coerceIn(136, 260)
        val cornerPx = 14f * context.resources.displayMetrics.density

        val rawBitmap: Bitmap? = if (!artworkUrl.isNullOrBlank()) {
            runCatching {
                val loader = ImageLoader(context)
                val request = ImageRequest.Builder(context)
                    .data(artworkUrl)
                    .size(targetPx, targetPx)
                    .allowHardware(false)
                    .build()
                val result = loader.execute(request)
                (result as? SuccessResult)?.drawable?.let { drawable ->
                    (drawable as? BitmapDrawable)?.bitmap
                }
            }.getOrNull()
        } else {
            null
        } ?: runCatching {
            BitmapFactory.decodeResource(context.resources, R.drawable.img_default_artwork_1795796997676)
        }.getOrNull()

        val rounded = rawBitmap?.let { createCenterCroppedRoundedBitmap(it, targetPx, cornerPx) }
        if (rounded != null) {
            cachedArtworkKey = cacheKey
            cachedRoundedArtwork = rounded
        }
        return rounded
    }

    private fun createCenterCroppedRoundedBitmap(source: Bitmap, sizePx: Int, cornerRadiusPx: Float): Bitmap {
        val output = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(output)
        val shader = BitmapShader(source, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)

        val scale = maxOf(
            sizePx.toFloat() / source.width.coerceAtLeast(1),
            sizePx.toFloat() / source.height.coerceAtLeast(1)
        )
        val dx = (sizePx - source.width * scale) * 0.5f
        val dy = (sizePx - source.height * scale) * 0.5f
        val matrix = Matrix().apply {
            setScale(scale, scale)
            postTranslate(dx, dy)
        }
        shader.setLocalMatrix(matrix)

        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
            this.shader = shader
        }
        canvas.drawRoundRect(
            RectF(0f, 0f, sizePx.toFloat(), sizePx.toFloat()),
            cornerRadiusPx,
            cornerRadiusPx,
            paint
        )
        return output
    }

    private fun saveSnapshot(context: Context, snapshot: WidgetPlaybackSnapshot) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit()
            .putString(KEY_TRACK_ID, snapshot.trackId)
            .putString(KEY_TITLE, snapshot.title)
            .putString(KEY_ARTIST, snapshot.artist)
            .putString(KEY_ARTWORK_URL, snapshot.artworkUrl)
            .putString(KEY_SOURCE_LABEL, snapshot.sourceLabel)
            .putBoolean(KEY_IS_PLAYING, snapshot.isPlaying)
            .putBoolean(KEY_IS_LIVE, snapshot.isLiveStream)
            .putLong(KEY_POSITION_MS, snapshot.positionMs)
            .putLong(KEY_DURATION_MS, snapshot.durationMs)
            .apply()
    }

    private fun loadSnapshot(context: Context): WidgetPlaybackSnapshot {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return WidgetPlaybackSnapshot(
            trackId = prefs.getString(KEY_TRACK_ID, "").orEmpty(),
            title = prefs.getString(KEY_TITLE, "").orEmpty(),
            artist = prefs.getString(KEY_ARTIST, "").orEmpty(),
            artworkUrl = prefs.getString(KEY_ARTWORK_URL, null),
            sourceLabel = prefs.getString(KEY_SOURCE_LABEL, "").orEmpty(),
            isPlaying = prefs.getBoolean(KEY_IS_PLAYING, false),
            isLiveStream = prefs.getBoolean(KEY_IS_LIVE, false),
            positionMs = prefs.getLong(KEY_POSITION_MS, 0L),
            durationMs = prefs.getLong(KEY_DURATION_MS, 0L)
        )
    }

    private fun formatTime(ms: Long): String {
        val totalSec = (ms / 1000L).coerceAtLeast(0L)
        val minutes = totalSec / 60L
        val seconds = totalSec % 60L
        return "%d:%02d".format(minutes, seconds)
    }

    private const val DEFAULT_ARTWORK_KEY = "__default_artwork__"
    private const val REQ_OPEN_APP = 1001
    private const val REQ_PREV = 1002
    private const val REQ_PLAY_PAUSE = 1003
    private const val REQ_NEXT = 1004
}

class QingYinMusicWidgetProvider : AppWidgetProvider() {

    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray
    ) {
        MusicWidgetUpdater.refreshWidgetsFromStorage(context, appWidgetIds)
    }

    override fun onEnabled(context: Context) {
        super.onEnabled(context)
        MusicWidgetUpdater.refreshWidgetsFromStorage(context)
    }

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        val action = intent.action ?: return
        if (action !in setOf(ACTION_PLAY_PAUSE, ACTION_SKIP_NEXT, ACTION_SKIP_PREVIOUS)) return

        val pendingResult = goAsync()
        val app = context.applicationContext as? QingYinApplication
        if (app == null) {
            pendingResult.finish()
            return
        }

        CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate).launch {
            try {
                val container = app.container
                val playbackManager = container.playbackManager
                val hasActiveQueue = playbackManager.playerState.value.queue.isNotEmpty()

                if (hasActiveQueue) {
                    when (action) {
                        ACTION_PLAY_PAUSE -> playbackManager.togglePlayPause()
                        ACTION_SKIP_NEXT -> playbackManager.skipNext()
                        ACTION_SKIP_PREVIOUS -> playbackManager.skipPrevious()
                    }
                    MusicWidgetUpdater.syncFromPlayerState(
                        context = app,
                        state = playbackManager.playerState.value,
                        force = true
                    )
                } else {
                    // Cold-launch playback directly from recent history or local library
                    val recent = withContext(Dispatchers.IO) {
                        container.musicRepository.recentlyPlayedTracks.first()
                            .ifEmpty { container.musicRepository.libraryTracks.first() }
                    }
                    if (recent.isNotEmpty()) {
                        val startIndex = when (action) {
                            ACTION_SKIP_NEXT -> if (recent.size > 1) 1 else 0
                            ACTION_SKIP_PREVIOUS -> recent.lastIndex
                            else -> 0
                        }
                        playbackManager.playQueue(recent, startIndex)
                    } else {
                        val launchIntent = Intent(app, MainActivity::class.java).apply {
                            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
                        }
                        app.startActivity(launchIntent)
                    }
                }
            } finally {
                pendingResult.finish()
            }
        }
    }

    companion object {
        const val ACTION_PLAY_PAUSE = "com.aistudio.qingyin.widget.ACTION_PLAY_PAUSE"
        const val ACTION_SKIP_NEXT = "com.aistudio.qingyin.widget.ACTION_SKIP_NEXT"
        const val ACTION_SKIP_PREVIOUS = "com.aistudio.qingyin.widget.ACTION_SKIP_PREVIOUS"
    }
}
