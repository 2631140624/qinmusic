package com.example.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AudioFile
import androidx.compose.material.icons.rounded.CloudDone
import androidx.compose.material.icons.rounded.CreateNewFolder
import androidx.compose.material.icons.rounded.Explore
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.Storage
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.model.PlaylistWithCount
import com.example.data.model.TrackEntity
import com.example.ui.components.ArtworkImage
import com.example.ui.components.TrackRowItem

enum class BuiltInCollectionType(val title: String, val subtitle: String) {
    LOCAL("本地音乐", "已导入的设备音频文件"),
    OFFLINE_CACHE("离线缓存", "已缓存至本机，无网络畅听"),
    FAVORITES("喜爱歌曲", "你收藏的心动曲目"),
    RECENTLY_PLAYED("最近播放", "近期聆听足迹")
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LibraryScreen(
    localCount: Int,
    cachedCount: Int,
    cachedSizeLabel: String,
    favoriteCount: Int,
    recentCount: Int,
    playlists: List<PlaylistWithCount>,
    recentTracks: List<TrackEntity>,
    currentTrackId: String?,
    isPlaying: Boolean,
    cachedIds: Set<String>,
    downloadProgress: Map<String, Float>,
    isImporting: Boolean,
    bottomPadding: Dp,
    onImportFilesClick: () -> Unit,
    onImportFolderClick: () -> Unit,
    onCreatePlaylistClick: () -> Unit,
    onOpenBuiltInCollection: (BuiltInCollectionType) -> Unit,
    onOpenPlaylist: (Long) -> Unit,
    onNavigateDiscover: () -> Unit,
    onOpenSourceSettings: () -> Unit,
    onPlayTrackList: (List<TrackEntity>, Int) -> Unit,
    onTrackMoreClick: (TrackEntity) -> Unit,
    onTrackCacheClick: (TrackEntity) -> Unit
) {
    var showImportSheet by remember { mutableStateOf(false) }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .testTag("library_screen"),
        contentPadding = PaddingValues(bottom = bottomPadding + 24.dp)
    ) {
        // Apple Music Large Editorial Header
        item {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 20.dp, end = 16.dp, top = 16.dp, bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = stringResource(R.string.library_title),
                    style = MaterialTheme.typography.displaySmall,
                    color = MaterialTheme.colorScheme.onBackground
                )

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    IconButton(
                        onClick = onOpenSourceSettings,
                        modifier = Modifier.testTag("library_source_settings_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Tune,
                            contentDescription = stringResource(R.string.action_source_settings),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Surface(
                        onClick = { showImportSheet = true },
                        color = MaterialTheme.colorScheme.primaryContainer,
                        shape = RoundedCornerShape(999.dp),
                        modifier = Modifier.testTag("library_import_button")
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Add,
                                contentDescription = stringResource(R.string.action_import),
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(
                                text = stringResource(R.string.action_import),
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                }
            }
        }

        if (isImporting) {
            item {
                Column(modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp)) {
                    Text(
                        text = "正在解析音频标签与专辑封面…",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    LinearProgressIndicator(
                        modifier = Modifier.fillMaxWidth(),
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            }
        }

        // Apple Music Clean Category Rows
        item {
            Column(modifier = Modifier.padding(top = 6.dp)) {
                LibraryCategoryRow(
                    icon = Icons.Rounded.LibraryMusic,
                    title = stringResource(R.string.category_local_music),
                    trailingLabel = "$localCount",
                    onClick = { onOpenBuiltInCollection(BuiltInCollectionType.LOCAL) },
                    testTag = "category_local"
                )
                LibraryCategoryRow(
                    icon = Icons.Rounded.CloudDone,
                    title = stringResource(R.string.category_offline_cache),
                    trailingLabel = if (cachedCount > 0) "$cachedCount 首 · $cachedSizeLabel" else "空间管理",
                    onClick = { onOpenBuiltInCollection(BuiltInCollectionType.OFFLINE_CACHE) },
                    testTag = "category_offline"
                )
                LibraryCategoryRow(
                    icon = Icons.Rounded.Favorite,
                    title = stringResource(R.string.category_favorites),
                    trailingLabel = "$favoriteCount",
                    onClick = { onOpenBuiltInCollection(BuiltInCollectionType.FAVORITES) },
                    testTag = "category_favorites"
                )
                LibraryCategoryRow(
                    icon = Icons.Rounded.History,
                    title = stringResource(R.string.category_recently_played),
                    trailingLabel = "$recentCount",
                    showDivider = false,
                    onClick = { onOpenBuiltInCollection(BuiltInCollectionType.RECENTLY_PLAYED) },
                    testTag = "category_recent"
                )
            }
        }

        // My Playlists Section
        item {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 20.dp, end = 12.dp, top = 26.dp, bottom = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = stringResource(R.string.section_playlists),
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onBackground
                )
                Surface(
                    onClick = onCreatePlaylistClick,
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    shape = RoundedCornerShape(999.dp),
                    modifier = Modifier.testTag("create_playlist_chip")
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Add,
                            contentDescription = stringResource(R.string.action_new_playlist),
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(3.dp))
                        Text(
                            text = "新建",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }
            }
        }

        item {
            LazyRow(
                contentPadding = PaddingValues(horizontal = 20.dp),
                horizontalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                items(playlists, key = { it.id }) { playlist ->
                    Column(
                        modifier = Modifier
                            .width(148.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .clickable { onOpenPlaylist(playlist.id) }
                            .testTag("playlist_card_${playlist.id}")
                    ) {
                        ArtworkImage(
                            artworkUrl = playlist.coverUri ?: playlist.fallbackArtwork,
                            cornerRadius = 12.dp,
                            modifier = Modifier
                                .fillMaxWidth()
                                .aspectRatio(1f)
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            text = playlist.name,
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "${playlist.trackCount} 首曲目",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                // Always offer a crisp New Playlist card at the end
                item {
                    Column(
                        modifier = Modifier
                            .width(148.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .clickable(onClick = onCreatePlaylistClick)
                            .testTag("new_playlist_card")
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .aspectRatio(1f)
                                .clip(RoundedCornerShape(12.dp))
                                .background(MaterialTheme.colorScheme.surfaceContainer),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Add,
                                contentDescription = stringResource(R.string.action_new_playlist),
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(40.dp)
                            )
                        }
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            text = stringResource(R.string.action_new_playlist),
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                        Text(
                            text = "自定义封面与顺序",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }

        // Recently Added Tracks or Inviting Empty State
        item {
            Text(
                text = stringResource(R.string.section_recent_tracks),
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onBackground,
                modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 28.dp, bottom = 8.dp)
            )
        }

        if (recentTracks.isEmpty()) {
            item {
                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    shape = RoundedCornerShape(18.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp)
                ) {
                    Column(
                        modifier = Modifier.padding(22.dp),
                        horizontalAlignment = Alignment.Start
                    ) {
                        Text(
                            text = stringResource(R.string.empty_library_title),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = stringResource(R.string.empty_library_subtitle),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(modifier = Modifier.height(16.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Button(
                                onClick = onImportFilesClick,
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = MaterialTheme.colorScheme.primary
                                ),
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.testTag("empty_import_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.AudioFile,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("导入本地音频")
                            }
                            OutlinedButton(
                                onClick = onNavigateDiscover,
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.testTag("empty_discover_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Explore,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("发现音源")
                            }
                        }
                    }
                }
            }
        } else {
            itemsIndexed(recentTracks.take(25), key = { _, t -> t.id }) { index, track ->
                TrackRowItem(
                    track = track,
                    isCurrentTrack = track.id == currentTrackId,
                    isPlaying = isPlaying,
                    isCached = track.id in cachedIds || track.isCachedOffline,
                    downloadProgress = downloadProgress[track.id],
                    onClick = { onPlayTrackList(recentTracks, index) },
                    onMoreClick = { onTrackMoreClick(track) },
                    onCacheClick = { onTrackCacheClick(track) },
                    showSourceBadge = !track.isLocalFile
                )
            }
        }
    }

    if (showImportSheet) {
        ModalBottomSheet(
            onDismissRequest = { showImportSheet = false },
            containerColor = MaterialTheme.colorScheme.surfaceContainer,
            shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(bottom = 20.dp)
            ) {
                Text(
                    text = "导入与管理",
                    style = MaterialTheme.typography.titleLarge,
                    modifier = Modifier.padding(horizontal = 22.dp, vertical = 10.dp)
                )
                ImportSheetOption(
                    icon = Icons.Rounded.AudioFile,
                    title = stringResource(R.string.action_import_files),
                    subtitle = "支持 MP3、FLAC、WAV、AAC、M4A、OGG、OPUS 多选导入",
                    onClick = {
                        showImportSheet = false
                        onImportFilesClick()
                    },
                    testTag = "sheet_import_files"
                )
                ImportSheetOption(
                    icon = Icons.Rounded.FolderOpen,
                    title = stringResource(R.string.action_import_folder),
                    subtitle = "零权限安全扫描整个音乐目录，并自动关联同名 .lrc 歌词",
                    onClick = {
                        showImportSheet = false
                        onImportFolderClick()
                    },
                    testTag = "sheet_import_folder"
                )
                ImportSheetOption(
                    icon = Icons.Rounded.CreateNewFolder,
                    title = stringResource(R.string.action_new_playlist),
                    subtitle = "创建个人歌单并自由整理本地与在线曲目",
                    onClick = {
                        showImportSheet = false
                        onCreatePlaylistClick()
                    },
                    testTag = "sheet_new_playlist"
                )
                ImportSheetOption(
                    icon = Icons.Rounded.Storage,
                    title = stringResource(R.string.cache_manager_title),
                    subtitle = if (cachedCount > 0) {
                        "当前已缓存 $cachedCount 首（占用 $cachedSizeLabel），支持单曲与批量释放空间"
                    } else {
                        "查看离线音频存储统计仪表板并管理本机缓存空间"
                    },
                    onClick = {
                        showImportSheet = false
                        onOpenBuiltInCollection(BuiltInCollectionType.OFFLINE_CACHE)
                    },
                    testTag = "sheet_offline_cache_manager"
                )
            }
        }
    }
}

@Composable
private fun LibraryCategoryRow(
    icon: ImageVector,
    title: String,
    trailingLabel: String,
    showDivider: Boolean = true,
    onClick: () -> Unit,
    testTag: String
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(onClick = onClick)
                .padding(horizontal = 20.dp, vertical = 14.dp)
                .testTag(testTag),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(24.dp)
            )
            Spacer(modifier = Modifier.width(16.dp))
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f)
            )
            Text(
                text = trailingLabel,
                style = MaterialTheme.typography.bodyMedium.copy(fontFeatureSettings = "tnum"),
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(modifier = Modifier.width(6.dp))
            Icon(
                imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
                modifier = Modifier.size(20.dp)
            )
        }
        if (showDivider) {
            HorizontalDivider(
                modifier = Modifier.padding(start = 60.dp, end = 20.dp),
                thickness = 0.5.dp,
                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f)
            )
        }
    }
}

@Composable
private fun ImportSheetOption(
    icon: ImageVector,
    title: String,
    subtitle: String,
    onClick: () -> Unit,
    testTag: String
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 22.dp, vertical = 14.dp)
            .testTag(testTag),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(42.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(MaterialTheme.colorScheme.primaryContainer),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(22.dp)
            )
        }
        Spacer(modifier = Modifier.width(14.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(text = title, style = MaterialTheme.typography.titleMedium)
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}
