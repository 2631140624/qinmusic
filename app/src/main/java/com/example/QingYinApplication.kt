package com.example

import android.app.Application
import com.example.data.local.AppDatabase
import com.example.data.local.LocalAudioImporter
import com.example.data.local.OfflineCacheManager
import com.example.data.local.PreferencesRepository
import com.example.data.remote.AudiusSourceProvider
import com.example.data.remote.ChineseArchiveSourceProvider
import com.example.data.remote.ChineseCatalogSourceProvider
import com.example.data.remote.ChineseRadioSourceProvider
import com.example.data.remote.InternetArchiveSourceProvider
import com.example.data.remote.LrcLibClient
import com.example.data.remote.OpenSubsonicSourceProvider
import com.example.data.remote.RadioBrowserSourceProvider
import com.example.data.repository.MusicRepository
import com.example.player.EqualizerController
import com.example.player.PlaybackManager
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit

class AppContainer(application: Application) {
    private val okHttpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(25, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .build()

    private val database: AppDatabase = AppDatabase.getInstance(application)
    private val musicDao = database.musicDao()
    private val preferencesRepository = PreferencesRepository(application)
    private val localAudioImporter = LocalAudioImporter(application)
    private val offlineCacheManager = OfflineCacheManager(application, okHttpClient, musicDao)

    private val chineseCatalogProvider = ChineseCatalogSourceProvider(okHttpClient)
    private val chineseRadioProvider = ChineseRadioSourceProvider(okHttpClient)
    private val chineseArchiveProvider = ChineseArchiveSourceProvider(okHttpClient)
    private val audiusProvider = AudiusSourceProvider(okHttpClient)
    private val archiveProvider = InternetArchiveSourceProvider(okHttpClient)
    private val radioProvider = RadioBrowserSourceProvider(okHttpClient)
    private val subsonicProvider = OpenSubsonicSourceProvider(okHttpClient, musicDao)
    private val lrcLibClient = LrcLibClient(okHttpClient)

    val musicRepository: MusicRepository = MusicRepository(
        musicDao = musicDao,
        preferencesRepository = preferencesRepository,
        localAudioImporter = localAudioImporter,
        offlineCacheManager = offlineCacheManager,
        chineseCatalogProvider = chineseCatalogProvider,
        chineseRadioProvider = chineseRadioProvider,
        chineseArchiveProvider = chineseArchiveProvider,
        audiusProvider = audiusProvider,
        archiveProvider = archiveProvider,
        radioProvider = radioProvider,
        subsonicProvider = subsonicProvider,
        lrcLibClient = lrcLibClient
    )

    val equalizerController: EqualizerController = EqualizerController()

    val playbackManager: PlaybackManager = PlaybackManager(
        context = application,
        repository = musicRepository,
        equalizerController = equalizerController
    )
}

class QingYinApplication : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
    }
}
