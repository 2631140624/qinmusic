package com.example.ui

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Explore
import androidx.compose.material.icons.outlined.LibraryMusic
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.rounded.Explore
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.data.local.formatStorageSize
import com.example.data.model.PlaylistEntity
import com.example.data.model.TrackEntity
import com.example.ui.components.MiniPlayerBar
import com.example.ui.components.PlaylistEditorDialog
import com.example.ui.components.PlaylistPickerSheet
import com.example.ui.components.ProxyLoginSheet
import com.example.ui.components.ServerConfigSheet
import com.example.ui.components.SourceSettingsSheet
import com.example.ui.components.TrackOptionsBottomSheet
import com.example.ui.screens.BuiltInCollectionType
import com.example.ui.screens.CollectionDetailScreen
import com.example.ui.screens.DiscoverScreen
import com.example.ui.screens.LibraryScreen
import com.example.ui.screens.NowPlayingSheet
import com.example.ui.screens.OfflineCacheManagerScreen
import com.example.ui.screens.SearchScreen
import com.example.viewmodel.DiscoverSearchViewModel
import com.example.viewmodel.LibraryViewModel
import com.example.viewmodel.PlayerViewModel
import kotlinx.coroutines.flow.merge

private enum class MainTab(
    val labelRes: Int,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
    val tag: String
) {
    LIBRARY(R.string.nav_library, Icons.Rounded.LibraryMusic, Icons.Outlined.LibraryMusic, "tab_library"),
    DISCOVER(R.string.nav_discover, Icons.Rounded.Explore, Icons.Outlined.Explore, "tab_discover"),
    SEARCH(R.string.nav_search, Icons.Rounded.Search, Icons.Outlined.Search, "tab_search")
}

private sealed interface LibraryDestination {
    data object Root : LibraryDestination
    data class BuiltIn(val type: BuiltInCollectionType) : LibraryDestination
    data class CustomPlaylist(val playlistId: Long) : LibraryDestination
}

@Composable
fun QingYinApp(
    playerViewModel: PlayerViewModel,
    libraryViewModel: LibraryViewModel,
    discoverSearchViewModel: DiscoverSearchViewModel
) {
    val playerState by playerViewModel.playerState.collectAsStateWithLifecycle()
    val lyricsState by playerViewModel.lyricsState.collectAsStateWithLifecycle()
    val showLyricsTranslation by playerViewModel.showLyricsTranslation.collectAsStateWithLifecycle()
    val equalizerState by playerViewModel.equalizerState.collectAsStateWithLifecycle()
    val isPlayerExpanded by playerViewModel.isPlayerExpanded.collectAsStateWithLifecycle()
    val favoriteIds by playerViewModel.favoriteIds.collectAsStateWithLifecycle()
    val cachedIds by playerViewModel.cachedIds.collectAsStateWithLifecycle()
    val downloadProgress by playerViewModel.downloadProgress.collectAsStateWithLifecycle()
    val cacheStorageStats by playerViewModel.cacheStorageStats.collectAsStateWithLifecycle()

    val libraryTracks by libraryViewModel.libraryTracks.collectAsStateWithLifecycle()
    val localTracks by libraryViewModel.localTracks.collectAsStateWithLifecycle()
    val cachedTracks by libraryViewModel.cachedTracks.collectAsStateWithLifecycle()
    val favoriteTracks by libraryViewModel.favoriteTracks.collectAsStateWithLifecycle()
    val recentlyPlayedTracks by libraryViewModel.recentlyPlayedTracks.collectAsStateWithLifecycle()
    val playlists by libraryViewModel.playlists.collectAsStateWithLifecycle()
    val isImporting by libraryViewModel.isImporting.collectAsStateWithLifecycle()

    val discoverState by discoverSearchViewModel.discoverState.collectAsStateWithLifecycle()
    val searchState by discoverSearchViewModel.searchState.collectAsStateWithLifecycle()
    val sourceConfig by discoverSearchViewModel.sourceConfig.collectAsStateWithLifecycle()
    val neteasePingStatus by discoverSearchViewModel.neteasePingStatus.collectAsStateWithLifecycle()
    val qqPingStatus by discoverSearchViewModel.qqPingStatus.collectAsStateWithLifecycle()
    val kugouPingStatus by discoverSearchViewModel.kugouPingStatus.collectAsStateWithLifecycle()
    val proxyLoginState by discoverSearchViewModel.proxyLoginState.collectAsStateWithLifecycle()
    val sourceHealth by discoverSearchViewModel.sourceHealthState.collectAsStateWithLifecycle()
    val subsonicServers by discoverSearchViewModel.subsonicServers.collectAsStateWithLifecycle()
    val serverTestStatus by discoverSearchViewModel.serverTestStatus.collectAsStateWithLifecycle()

    var currentTab by remember { mutableStateOf(MainTab.LIBRARY) }
    var libraryDestination by remember { mutableStateOf<LibraryDestination>(LibraryDestination.Root) }

    // Shared Modal States
    var optionsTargetTrack by remember { mutableStateOf<TrackEntity?>(null) }
    var optionsPlaylistContextId by remember { mutableStateOf<Long?>(null) }
    var playlistPickerTargetTrack by remember { mutableStateOf<TrackEntity?>(null) }
    var showPlaylistEditorDialog by remember { mutableStateOf(false) }
    var editingPlaylist by remember { mutableStateOf<PlaylistEntity?>(null) }
    var pendingTrackAfterPlaylistCreate by remember { mutableStateOf<TrackEntity?>(null) }
    var showServerConfigSheet by remember { mutableStateOf(false) }
    var showSourceSettingsSheet by remember { mutableStateOf(false) }
    var showProxyLoginSheet by remember { mutableStateOf(false) }

    val snackbarHostState = remember { SnackbarHostState() }

    // Graceful runtime POST_NOTIFICATIONS request for Media3 background controls on Android 13+
    val notificationPermLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { /* Media playback continues regardless of notification permission */ }
    var hasRequestedNotifPerm by remember { mutableStateOf(false) }

    fun ensureNotificationPermissionIfNeeded() {
        if (!hasRequestedNotifPerm && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            hasRequestedNotifPerm = true
            notificationPermLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    // Zero-permission SAF Local Audio File & Folder Launchers
    val importFilesLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments()
    ) { uris ->
        if (uris.isNotEmpty()) libraryViewModel.importAudioFiles(uris)
    }

    val importFolderLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree()
    ) { treeUri ->
        if (treeUri != null) libraryViewModel.importAudioFolder(treeUri)
    }

    // Collect toast messages & playback errors
    LaunchedEffect(Unit) {
        merge(
            playerViewModel.toastMessage,
            libraryViewModel.message,
            discoverSearchViewModel.message
        ).collect { msg ->
            snackbarHostState.showSnackbar(msg)
        }
    }

    LaunchedEffect(playerState.playbackError) {
        playerState.playbackError?.let { err ->
            snackbarHostState.showSnackbar(err)
            playerViewModel.playbackManager.clearError()
        }
    }

    val playTracksWithNotifCheck: (List<TrackEntity>, Int) -> Unit = { tracks, index ->
        ensureNotificationPermissionIfNeeded()
        playerViewModel.playTracks(tracks, index)
    }

    val handleCacheToggle: (TrackEntity) -> Unit = { track ->
        if (track.id in cachedIds || track.isCachedOffline) {
            playerViewModel.removeOfflineCache(track)
        } else {
            playerViewModel.cacheTrackOffline(track)
        }
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val isExpandedWidth = maxWidth >= 720.dp
        val hasMiniPlayer = playerState.currentTrack != null
        val listBottomPadding = if (hasMiniPlayer) 86.dp else 12.dp

        Scaffold(
            snackbarHost = {
                SnackbarHost(
                    hostState = snackbarHostState,
                    modifier = Modifier.padding(bottom = if (hasMiniPlayer) 78.dp else 8.dp)
                )
            },
            contentWindowInsets = WindowInsets(0, 0, 0, 0),
            containerColor = MaterialTheme.colorScheme.background,
            bottomBar = {
                if (!isExpandedWidth) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(Color.Transparent)
                    ) {
                        if (hasMiniPlayer) {
                            MiniPlayerBar(
                                playerState = playerState,
                                onExpand = { playerViewModel.expandPlayer() },
                                onTogglePlayPause = { playerViewModel.playbackManager.togglePlayPause() },
                                onSkipNext = { playerViewModel.playbackManager.skipNext() }
                            )
                        }
                        HorizontalDivider(
                            thickness = 0.5.dp,
                            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f)
                        )
                        NavigationBar(
                            containerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.96f),
                            tonalElevation = 0.dp
                        ) {
                            MainTab.entries.forEach { tab ->
                                val selected = currentTab == tab
                                NavigationBarItem(
                                    selected = selected,
                                    onClick = {
                                        if (tab == MainTab.LIBRARY && currentTab == MainTab.LIBRARY) {
                                            libraryDestination = LibraryDestination.Root
                                        }
                                        currentTab = tab
                                    },
                                    icon = {
                                        Icon(
                                            imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                                            contentDescription = stringResource(tab.labelRes)
                                        )
                                    },
                                    label = { Text(stringResource(tab.labelRes)) },
                                    colors = NavigationBarItemDefaults.colors(
                                        selectedIconColor = MaterialTheme.colorScheme.primary,
                                        selectedTextColor = MaterialTheme.colorScheme.primary,
                                        indicatorColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.75f),
                                        unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                        unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant
                                    ),
                                    modifier = Modifier.testTag(tab.tag)
                                )
                            }
                        }
                    }
                }
            }
        ) { innerPadding ->
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                    .statusBarsPadding()
            ) {
                if (isExpandedWidth) {
                    NavigationRail(
                        containerColor = MaterialTheme.colorScheme.surface,
                        modifier = Modifier
                            .fillMaxHeight()
                            .navigationBarsPadding()
                    ) {
                        MainTab.entries.forEach { tab ->
                            val selected = currentTab == tab
                            NavigationRailItem(
                                selected = selected,
                                onClick = {
                                    if (tab == MainTab.LIBRARY && currentTab == MainTab.LIBRARY) {
                                        libraryDestination = LibraryDestination.Root
                                    }
                                    currentTab = tab
                                },
                                icon = {
                                    Icon(
                                        imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                                        contentDescription = stringResource(tab.labelRes)
                                    )
                                },
                                label = { Text(stringResource(tab.labelRes)) },
                                colors = NavigationRailItemDefaults.colors(
                                    selectedIconColor = MaterialTheme.colorScheme.primary,
                                    selectedTextColor = MaterialTheme.colorScheme.primary,
                                    indicatorColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.75f)
                                ),
                                modifier = Modifier.testTag(tab.tag)
                            )
                        }
                    }
                }

                Box(modifier = Modifier.weight(1f).fillMaxHeight()) {
                    when (currentTab) {
                        MainTab.LIBRARY -> {
                            when (val dest = libraryDestination) {
                                LibraryDestination.Root -> {
                                    LibraryScreen(
                                        localCount = localTracks.size,
                                        cachedCount = cachedTracks.size,
                                        cachedSizeLabel = formatStorageSize(cacheStorageStats.totalCacheBytes),
                                        favoriteCount = favoriteTracks.size,
                                        recentCount = recentlyPlayedTracks.size,
                                        playlists = playlists,
                                        recentTracks = libraryTracks,
                                        currentTrackId = playerState.currentTrack?.id,
                                        isPlaying = playerState.isPlaying,
                                        cachedIds = cachedIds,
                                        downloadProgress = downloadProgress,
                                        isImporting = isImporting,
                                        bottomPadding = listBottomPadding,
                                        onImportFilesClick = { importFilesLauncher.launch(arrayOf("audio/*")) },
                                        onImportFolderClick = { importFolderLauncher.launch(null) },
                                        onCreatePlaylistClick = {
                                            editingPlaylist = null
                                            pendingTrackAfterPlaylistCreate = null
                                            showPlaylistEditorDialog = true
                                        },
                                        onOpenBuiltInCollection = { type ->
                                            libraryDestination = LibraryDestination.BuiltIn(type)
                                        },
                                        onOpenPlaylist = { playlistId ->
                                            libraryDestination = LibraryDestination.CustomPlaylist(playlistId)
                                        },
                                        onNavigateDiscover = { currentTab = MainTab.DISCOVER },
                                        onOpenSourceSettings = { showSourceSettingsSheet = true },
                                        onPlayTrackList = playTracksWithNotifCheck,
                                        onTrackMoreClick = { track ->
                                            optionsPlaylistContextId = null
                                            optionsTargetTrack = track
                                        },
                                        onTrackCacheClick = handleCacheToggle
                                    )
                                }

                                is LibraryDestination.BuiltIn -> {
                                    if (dest.type == BuiltInCollectionType.OFFLINE_CACHE) {
                                        OfflineCacheManagerScreen(
                                            cachedTracks = cachedTracks,
                                            storageStats = cacheStorageStats,
                                            currentTrackId = playerState.currentTrack?.id,
                                            isPlaying = playerState.isPlaying,
                                            bottomPadding = listBottomPadding,
                                            onBack = { libraryDestination = LibraryDestination.Root },
                                            onRefreshStats = { playerViewModel.refreshCacheStorageStats() },
                                            onPlayTracks = playTracksWithNotifCheck,
                                            onClearSingleCache = { playerViewModel.removeOfflineCache(it) },
                                            onClearBatchCaches = { playerViewModel.removeOfflineCaches(it) },
                                            onClearAllCaches = { playerViewModel.clearAllOfflineCaches() },
                                            onCleanOrphanFiles = { playerViewModel.cleanOrphanCacheFiles() },
                                            onNavigateDiscover = {
                                                libraryDestination = LibraryDestination.Root
                                                currentTab = MainTab.DISCOVER
                                            }
                                        )
                                    } else {
                                        val tracks = when (dest.type) {
                                            BuiltInCollectionType.LOCAL -> localTracks
                                            BuiltInCollectionType.OFFLINE_CACHE -> cachedTracks
                                            BuiltInCollectionType.FAVORITES -> favoriteTracks
                                            BuiltInCollectionType.RECENTLY_PLAYED -> recentlyPlayedTracks
                                        }
                                        CollectionDetailScreen(
                                            title = dest.type.title,
                                            subtitle = dest.type.subtitle,
                                            coverArtworkUrl = null,
                                            tracks = tracks,
                                            currentTrackId = playerState.currentTrack?.id,
                                            isPlaying = playerState.isPlaying,
                                            cachedIds = cachedIds,
                                            downloadProgress = downloadProgress,
                                            bottomPadding = listBottomPadding,
                                            showImportButton = dest.type == BuiltInCollectionType.LOCAL,
                                            onBack = { libraryDestination = LibraryDestination.Root },
                                            onPlayAll = { playTracksWithNotifCheck(tracks, 0) },
                                            onShufflePlay = {
                                                if (tracks.isNotEmpty()) {
                                                    playTracksWithNotifCheck(tracks.shuffled(), 0)
                                                }
                                            },
                                            onPlayTrackAt = { idx -> playTracksWithNotifCheck(tracks, idx) },
                                            onTrackMoreClick = { track ->
                                                optionsPlaylistContextId = null
                                                optionsTargetTrack = track
                                            },
                                            onTrackCacheClick = handleCacheToggle,
                                            onImportLocalClick = { importFilesLauncher.launch(arrayOf("audio/*")) }
                                        )
                                    }
                                }

                                is LibraryDestination.CustomPlaylist -> {
                                    val playlist by remember(dest.playlistId) {
                                        libraryViewModel.observePlaylist(dest.playlistId)
                                    }.collectAsStateWithLifecycle(initialValue = null)
                                    val playlistTracks by remember(dest.playlistId) {
                                        libraryViewModel.observePlaylistTracks(dest.playlistId)
                                    }.collectAsStateWithLifecycle(initialValue = emptyList())

                                    CollectionDetailScreen(
                                        title = playlist?.name ?: "歌单",
                                        subtitle = playlist?.description.orEmpty(),
                                        coverArtworkUrl = playlist?.coverUri,
                                        tracks = playlistTracks,
                                        currentTrackId = playerState.currentTrack?.id,
                                        isPlaying = playerState.isPlaying,
                                        cachedIds = cachedIds,
                                        downloadProgress = downloadProgress,
                                        bottomPadding = listBottomPadding,
                                        isEditablePlaylist = playlist != null,
                                        onBack = { libraryDestination = LibraryDestination.Root },
                                        onPlayAll = { playTracksWithNotifCheck(playlistTracks, 0) },
                                        onShufflePlay = {
                                            if (playlistTracks.isNotEmpty()) {
                                                playTracksWithNotifCheck(playlistTracks.shuffled(), 0)
                                            }
                                        },
                                        onPlayTrackAt = { idx -> playTracksWithNotifCheck(playlistTracks, idx) },
                                        onTrackMoreClick = { track ->
                                            optionsPlaylistContextId = dest.playlistId
                                            optionsTargetTrack = track
                                        },
                                        onTrackCacheClick = handleCacheToggle,
                                        onEditPlaylistClick = {
                                            editingPlaylist = playlist
                                            showPlaylistEditorDialog = true
                                        },
                                        onDeletePlaylistClick = {
                                            playlist?.let {
                                                libraryViewModel.deletePlaylist(it.id, it.name)
                                                libraryDestination = LibraryDestination.Root
                                            }
                                        }
                                    )
                                }
                            }
                        }

                        MainTab.DISCOVER -> {
                            DiscoverScreen(
                                state = discoverState,
                                enabledSources = sourceConfig.enabledSources,
                                sourceHealth = sourceHealth,
                                currentTrackId = playerState.currentTrack?.id,
                                isPlaying = playerState.isPlaying,
                                cachedIds = cachedIds,
                                downloadProgress = downloadProgress,
                                bottomPadding = listBottomPadding,
                                onSelectSource = { discoverSearchViewModel.selectSource(it) },
                                onSelectGenre = { discoverSearchViewModel.selectGenre(it) },
                                onRefresh = { discoverSearchViewModel.refreshDiscover() },
                                onRunHealthCheck = {
                                    discoverSearchViewModel.runSourceHealthCheck(
                                        forceReprobeProxies = false,
                                        applyFastestAsDefault = true,
                                        showToast = true
                                    )
                                },
                                onOpenSourceSettings = { showSourceSettingsSheet = true },
                                onOpenServerConfig = {
                                    discoverSearchViewModel.clearServerTestStatus()
                                    showServerConfigSheet = true
                                },
                                onPlayTracks = playTracksWithNotifCheck,
                                onTrackMoreClick = { track ->
                                    optionsPlaylistContextId = null
                                    optionsTargetTrack = track
                                },
                                onTrackCacheClick = handleCacheToggle
                            )
                        }

                        MainTab.SEARCH -> {
                            SearchScreen(
                                state = searchState,
                                currentTrackId = playerState.currentTrack?.id,
                                isPlaying = playerState.isPlaying,
                                cachedIds = cachedIds,
                                downloadProgress = downloadProgress,
                                bottomPadding = listBottomPadding,
                                onQueryChange = { discoverSearchViewModel.updateSearchQuery(it) },
                                onExecuteSearch = { discoverSearchViewModel.executeSearch(it) },
                                onSelectScope = { discoverSearchViewModel.selectSearchScope(it) },
                                onPlayTracks = playTracksWithNotifCheck,
                                onTrackMoreClick = { track ->
                                    optionsPlaylistContextId = null
                                    optionsTargetTrack = track
                                },
                                onTrackCacheClick = handleCacheToggle
                            )
                        }
                    }

                    // Tablet / Wide-Screen Mini Player floating at bottom of main content pane
                    if (isExpandedWidth && hasMiniPlayer) {
                        MiniPlayerBar(
                            playerState = playerState,
                            onExpand = { playerViewModel.expandPlayer() },
                            onTogglePlayPause = { playerViewModel.playbackManager.togglePlayPause() },
                            onSkipNext = { playerViewModel.playbackManager.skipNext() },
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .navigationBarsPadding()
                        )
                    }
                }
            }
        }

        // Full-Screen Apple Music Now Playing Sheet Overlay
        AnimatedVisibility(
            visible = isPlayerExpanded && playerState.currentTrack != null,
            enter = slideInVertically(initialOffsetY = { it }),
            exit = slideOutVertically(targetOffsetY = { it })
        ) {
            val currentTrack = playerState.currentTrack
            if (currentTrack != null) {
                NowPlayingSheet(
                    playerState = playerState,
                    lyricsState = lyricsState,
                    showLyricsTranslation = showLyricsTranslation,
                    equalizerState = equalizerState,
                    equalizerPresets = playerViewModel.equalizerPresets,
                    isFavorite = currentTrack.id in favoriteIds || currentTrack.isFavorite,
                    isCached = currentTrack.id in cachedIds || currentTrack.isCachedOffline,
                    cachedIds = cachedIds,
                    cacheStorageStats = cacheStorageStats,
                    downloadProgress = downloadProgress[currentTrack.id],
                    onCollapse = { playerViewModel.collapsePlayer() },
                    onTogglePlayPause = { playerViewModel.playbackManager.togglePlayPause() },
                    onSkipNext = { playerViewModel.playbackManager.skipNext() },
                    onSkipPrevious = { playerViewModel.playbackManager.skipPrevious() },
                    onSeekTo = { playerViewModel.playbackManager.seekTo(it) },
                    onToggleShuffle = { playerViewModel.playbackManager.toggleShuffle() },
                    onCycleRepeat = { playerViewModel.playbackManager.cycleRepeatMode() },
                    onToggleFavorite = { playerViewModel.toggleFavorite(it) },
                    onCacheOrRemoveOffline = handleCacheToggle,
                    onClearSingleCache = { playerViewModel.removeOfflineCache(it) },
                    onClearBatchCache = { playerViewModel.removeOfflineCaches(it) },
                    onOpenCacheManager = {
                        playerViewModel.collapsePlayer()
                        currentTab = MainTab.LIBRARY
                        libraryDestination = LibraryDestination.BuiltIn(BuiltInCollectionType.OFFLINE_CACHE)
                    },
                    onAddToPlaylist = { track -> playlistPickerTargetTrack = track },
                    onPlayQueueIndex = { playerViewModel.playbackManager.playAtQueueIndex(it) },
                    onMoveQueueItem = { from, to -> playerViewModel.playbackManager.moveQueueItem(from, to) },
                    onRemoveQueueItem = { playerViewModel.playbackManager.removeQueueItem(it) },
                    onClearQueue = {
                        playerViewModel.playbackManager.clearQueue()
                        playerViewModel.collapsePlayer()
                    },
                    onToggleLyricsTranslation = { playerViewModel.toggleLyricsTranslation() },
                    onRefreshLyrics = { playerViewModel.fetchLyrics(it, forceRefresh = true) },
                    onImportLocalLrc = { track, uri -> playerViewModel.importLocalLrc(track, uri) },
                    onToggleEq = { playerViewModel.setEqualizerEnabled(it) },
                    onSelectEqPreset = { playerViewModel.selectEqualizerPreset(it) },
                    onChangeEqBand = { band, mb -> playerViewModel.setEqualizerBand(band, mb) },
                    onSetSleepTimerMinutes = { playerViewModel.setSleepTimerMinutes(it) },
                    onSetSleepAfterTrack = { playerViewModel.setSleepAfterCurrentTrack() },
                    onCancelSleepTimer = { playerViewModel.cancelSleepTimer() }
                )
            }
        }
    }

    // Track Options Modal
    optionsTargetTrack?.let { target ->
        val playlistId = optionsPlaylistContextId
        TrackOptionsBottomSheet(
            track = target,
            isFavorite = target.id in favoriteIds || target.isFavorite,
            isCached = target.id in cachedIds || target.isCachedOffline,
            onDismiss = { optionsTargetTrack = null },
            onPlayNext = { playerViewModel.playNext(target) },
            onAddToQueue = { playerViewModel.addToQueue(target) },
            onAddToPlaylist = { playlistPickerTargetTrack = target },
            onToggleFavorite = { playerViewModel.toggleFavorite(target) },
            onCacheOrRemoveOffline = { handleCacheToggle(target) },
            onRemoveFromPlaylist = playlistId?.let { pid ->
                { libraryViewModel.removeTrackFromPlaylist(pid, target.id) }
            },
            onDeleteFromLibrary = { libraryViewModel.deleteTrackFromLibrary(target) }
        )
    }

    // Add-to-Playlist Picker Modal
    playlistPickerTargetTrack?.let { target ->
        PlaylistPickerSheet(
            playlists = playlists,
            onDismiss = { playlistPickerTargetTrack = null },
            onSelectPlaylist = { playlist ->
                libraryViewModel.addTrackToPlaylist(playlist.id, playlist.name, target)
            },
            onCreateNewPlaylist = {
                editingPlaylist = null
                pendingTrackAfterPlaylistCreate = target
                showPlaylistEditorDialog = true
            }
        )
    }

    // Create / Edit Playlist Dialog
    if (showPlaylistEditorDialog) {
        PlaylistEditorDialog(
            existingPlaylist = editingPlaylist,
            onDismiss = {
                showPlaylistEditorDialog = false
                editingPlaylist = null
            },
            onConfirm = { name, desc, coverUri ->
                val existing = editingPlaylist
                if (existing != null) {
                    libraryViewModel.updatePlaylist(existing, name, desc, coverUri)
                } else {
                    libraryViewModel.createPlaylist(name, desc, coverUri, pendingTrackAfterPlaylistCreate)
                }
                pendingTrackAfterPlaylistCreate = null
            }
        )
    }

    // OpenSubsonic / Navidrome Server Manager Sheet
    if (showServerConfigSheet) {
        ServerConfigSheet(
            servers = subsonicServers,
            testStatus = serverTestStatus,
            onDismiss = { showServerConfigSheet = false },
            onTestAndSave = { name, url, user, pass ->
                discoverSearchViewModel.testAndSaveSubsonicServer(name, url, user, pass)
            },
            onActivateServer = { discoverSearchViewModel.activateSubsonicServer(it) },
            onDeleteServer = { discoverSearchViewModel.deleteSubsonicServer(it) }
        )
    }

    // Source Configuration Manager Sheet (Quick Chinese Source Switch + MIT Proxy Config)
    if (showSourceSettingsSheet) {
        SourceSettingsSheet(
            config = sourceConfig,
            sourceHealth = sourceHealth,
            neteasePingStatus = neteasePingStatus,
            qqPingStatus = qqPingStatus,
            kugouPingStatus = kugouPingStatus,
            onDismiss = { showSourceSettingsSheet = false },
            onSelectActiveSource = { source ->
                discoverSearchViewModel.selectSource(source)
                currentTab = MainTab.DISCOVER
                showSourceSettingsSheet = false
            },
            onToggleSourceEnabled = { source, enabled ->
                discoverSearchViewModel.toggleSourceEnabled(source, enabled)
            },
            onEnableChineseOnly = { discoverSearchViewModel.enableChineseSourcesOnly() },
            onEnableAllSources = { discoverSearchViewModel.enableAllSources() },
            onSelectAudioQuality = { discoverSearchViewModel.setAudioQuality(it) },
            onRunHealthCheck = { forceReprobe ->
                discoverSearchViewModel.runSourceHealthCheck(
                    forceReprobeProxies = forceReprobe,
                    applyFastestAsDefault = true,
                    showToast = true
                )
            },
            onSaveNeteaseProxy = { protocol, url ->
                discoverSearchViewModel.updateNeteaseProxy(protocol, url)
            },
            onPingNeteaseProxy = { protocol, url ->
                discoverSearchViewModel.pingNeteaseProxy(protocol, url)
            },
            onSaveQqProxy = { protocol, url ->
                discoverSearchViewModel.updateQqProxy(protocol, url)
            },
            onPingQqProxy = { protocol, url ->
                discoverSearchViewModel.pingQqProxy(protocol, url)
            },
            onSaveKugouProxy = { protocol, url ->
                discoverSearchViewModel.updateKugouProxy(protocol, url)
            },
            onPingKugouProxy = { protocol, url ->
                discoverSearchViewModel.pingKugouProxy(protocol, url)
            },
            onOpenProxyLogin = { platform, draftUrl ->
                showSourceSettingsSheet = false
                discoverSearchViewModel.selectLoginPlatform(platform, initialBaseUrl = draftUrl)
                showProxyLoginSheet = true
            },
            onOpenSubsonicConfig = {
                showSourceSettingsSheet = false
                discoverSearchViewModel.clearServerTestStatus()
                showServerConfigSheet = true
            },
            onResetDefaults = { discoverSearchViewModel.resetSourceConfigDefaults() }
        )
    }

    // Reverse-Proxy Account Login Sheet (QR Scan / App Launch / Cookie Sync)
    if (showProxyLoginSheet) {
        ProxyLoginSheet(
            config = sourceConfig,
            loginState = proxyLoginState,
            onDismiss = { showProxyLoginSheet = false },
            onSelectPlatform = { discoverSearchViewModel.selectLoginPlatform(it) },
            onStartQrLogin = { platform, baseUrl ->
                discoverSearchViewModel.startQrLogin(platform, baseUrl)
            },
            onStopQrLogin = { discoverSearchViewModel.stopQrLogin() },
            onSaveManualCookie = { platform, baseUrl, cookie ->
                discoverSearchViewModel.saveManualCookie(platform, baseUrl, cookie)
            },
            onLogout = { discoverSearchViewModel.logoutProxyAccount(it) }
        )
    }
}
