package com.example

import android.app.Application
import com.example.data.local.AppDatabase
import com.example.data.local.LocalAudioImporter
import com.example.data.local.MusicSourceConfigManager
import com.example.data.local.OfflineCacheManager
import com.example.data.local.PreferencesRepository
import com.example.data.model.MusicSourceType
import com.example.data.remote.AudiusSourceProvider
import com.example.data.remote.ChineseArchiveSourceProvider
import com.example.data.remote.ChineseCatalogSourceProvider
import com.example.data.remote.ChineseRadioSourceProvider
import com.example.data.remote.InternetArchiveSourceProvider
import com.example.data.remote.LrcLibClient
import com.example.data.remote.OpenProxyMusicSourceProvider
import com.example.data.remote.OpenSubsonicSourceProvider
import com.example.data.remote.ProxyAuthClient
import com.example.data.remote.ProxyAutoProber
import com.example.data.remote.RadioBrowserSourceProvider
import com.example.data.remote.SourceHealthChecker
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
    val sourceConfigManager = MusicSourceConfigManager(application)
    private val proxyAuthClient = ProxyAuthClient(okHttpClient)
    private val proxyAutoProber = ProxyAutoProber(okHttpClient)
    private val localAudioImporter = LocalAudioImporter(application)
    private val offlineCacheManager = OfflineCacheManager(application, okHttpClient, musicDao)

    private val neteaseProxyProvider = OpenProxyMusicSourceProvider(
        sourceType = MusicSourceType.NETEASE_PROXY,
        okHttpClient = okHttpClient,
        configManager = sourceConfigManager,
        proxyAutoProber = proxyAutoProber
    )
    private val qqProxyProvider = OpenProxyMusicSourceProvider(
        sourceType = MusicSourceType.QQ_PROXY,
        okHttpClient = okHttpClient,
        configManager = sourceConfigManager,
        proxyAutoProber = proxyAutoProber
    )
    private val kuwoProxyProvider = OpenProxyMusicSourceProvider(
        sourceType = MusicSourceType.KUWO_PROXY,
        okHttpClient = okHttpClient,
        configManager = sourceConfigManager,
        proxyAutoProber = proxyAutoProber
    )
    private val miguProxyProvider = OpenProxyMusicSourceProvider(
        sourceType = MusicSourceType.MIGU_PROXY,
        okHttpClient = okHttpClient,
        configManager = sourceConfigManager,
        proxyAutoProber = proxyAutoProber
    )
    private val kugouProxyProvider = OpenProxyMusicSourceProvider(
        sourceType = MusicSourceType.KUGOU_PROXY,
        okHttpClient = okHttpClient,
        configManager = sourceConfigManager,
        proxyAutoProber = proxyAutoProber
    )
    private val chineseCatalogProvider = ChineseCatalogSourceProvider(okHttpClient)
    private val chineseRadioProvider = ChineseRadioSourceProvider(okHttpClient)
    private val chineseArchiveProvider = ChineseArchiveSourceProvider(okHttpClient, sourceConfigManager)
    private val audiusProvider = AudiusSourceProvider(okHttpClient)
    private val archiveProvider = InternetArchiveSourceProvider(okHttpClient, sourceConfigManager)
    private val radioProvider = RadioBrowserSourceProvider(okHttpClient)
    private val subsonicProvider = OpenSubsonicSourceProvider(okHttpClient, musicDao, sourceConfigManager)
    private val lrcLibClient = LrcLibClient(okHttpClient)

    private val sourceHealthChecker = SourceHealthChecker(
        baseClient = okHttpClient,
        sourceConfigManager = sourceConfigManager,
        proxyAutoProber = proxyAutoProber,
        musicDao = musicDao,
        subsonicProvider = subsonicProvider
    )

    val musicRepository: MusicRepository = MusicRepository(
        musicDao = musicDao,
        preferencesRepository = preferencesRepository,
        sourceConfigManager = sourceConfigManager,
        proxyAuthClient = proxyAuthClient,
        proxyAutoProber = proxyAutoProber,
        sourceHealthChecker = sourceHealthChecker,
        localAudioImporter = localAudioImporter,
        offlineCacheManager = offlineCacheManager,
        neteaseProxyProvider = neteaseProxyProvider,
        qqProxyProvider = qqProxyProvider,
        kuwoProxyProvider = kuwoProxyProvider,
        miguProxyProvider = miguProxyProvider,
        kugouProxyProvider = kugouProxyProvider,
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
