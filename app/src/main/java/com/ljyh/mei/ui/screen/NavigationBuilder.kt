package com.ljyh.mei.ui.screen

import com.ljyh.mei.source.api.*
import com.ljyh.mei.ui.screen.source.SourceArtistCatalogScreen
import com.ljyh.mei.ui.screen.source.SourceContentScreen
import com.ljyh.mei.ui.screen.source.SourceAccountScreen
import com.ljyh.mei.ui.screen.source.SourcePlaylistEditorScreen
import com.ljyh.mei.ui.screen.source.SourcePlaylistPickerScreen

import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.runtime.Composable
import androidx.compose.material3.TopAppBarScrollBehavior
import androidx.compose.ui.res.stringResource
import java.net.URLDecoder
import com.ljyh.mei.ui.screen.about.AboutScreen
import com.ljyh.mei.ui.screen.history.HistoryScreen
import com.ljyh.mei.ui.screen.local.LocalMusicScreen
import com.ljyh.mei.ui.screen.local.LocalSongListScreen
import com.ljyh.mei.ui.screen.main.home.HomeHubScreen
import com.ljyh.mei.ui.navigation.LibraryPage
import com.ljyh.mei.ui.screen.main.library.LibraryScreen
import com.ljyh.mei.ui.screen.playlist.EveryDay
import com.ljyh.mei.ui.screen.search.SearchResultScreen
import com.ljyh.mei.ui.screen.setting.AppearanceSettings
import com.ljyh.mei.ui.screen.setting.LiquidGlassSettings
import com.ljyh.mei.ui.screen.artist.ArtistInfoScreen
import com.ljyh.mei.ui.screen.main.findmusic.FindMusicScreen
import com.ljyh.mei.ui.screen.setting.ContentsSetting
import com.ljyh.mei.ui.screen.setting.DownloadManageScreen
import com.ljyh.mei.ui.screen.setting.DownloadSetting
import com.ljyh.mei.ui.screen.setting.StorageManagementScreen
import com.ljyh.mei.ui.screen.setting.WidgetSettingsScreen
import com.ljyh.mei.ui.screen.setting.GeneralSettings
import com.ljyh.mei.ui.screen.setting.LocalMcpSettings
import com.ljyh.mei.ui.screen.setting.PlaySetting
import com.ljyh.mei.ui.screen.setting.EqualizerSettings
import com.ljyh.mei.ui.screen.setting.LyricsSettings
import com.ljyh.mei.ui.screen.setting.LyricSourceRulesSettings
import com.ljyh.mei.ui.screen.setting.SettingScreen
import com.ljyh.mei.ui.screen.log.LogScreen
import com.ljyh.mei.ui.screen.comment.CommentTarget
import com.ljyh.mei.ui.screen.comment.commentRouteType
import com.ljyh.mei.ui.screen.comment.CommentScreen
import com.ljyh.mei.ui.screen.cloud.CloudMusicScreen
import com.ljyh.mei.ui.screen.podcast.PodcastDetailScreen
import com.ljyh.mei.ui.screen.podcast.PodcastScreen
import com.ljyh.mei.ui.screen.search.SearchLandingScreen
import com.ljyh.mei.ui.screen.social.ConversationScreen
import com.ljyh.mei.ui.screen.social.ConversationsScreen
import com.ljyh.mei.ui.screen.social.MessageContactsScreen
import com.ljyh.mei.ui.screen.listentogether.ListenTogetherScreen
import com.ljyh.mei.ui.screen.recognition.SongRecognitionScreen
import com.ljyh.mei.ui.screen.account.NeteaseLoginScreen
import com.ljyh.mei.ui.screen.account.NeteaseWebLoginScreen
import com.ljyh.mei.ui.screen.account.PcQrLoginScreen
import com.ljyh.mei.ui.screen.account.ListeningStatsScreen
import com.ljyh.mei.ui.screen.account.AccountHomeScreen
import com.ljyh.mei.ui.screen.account.OfficialNeteasePage
import com.ljyh.mei.ui.screen.account.OfficialNeteasePageScreen
import com.ljyh.mei.ui.screen.account.AccountSecurityScreen
import com.ljyh.mei.ui.screen.account.MusicianAccountScreen
import com.ljyh.mei.ui.screen.account.AccountBindingsScreen
import com.ljyh.mei.ui.screen.account.AccountDevicesScreen
import com.ljyh.mei.ui.screen.account.AccountDeviceTab
import com.ljyh.mei.ui.screen.account.AccountConnectionsScreen
import com.ljyh.mei.data.model.melox.AccountConnectionType
import com.ljyh.mei.ui.screen.account.ListeningRankScreen
import com.ljyh.mei.ui.screen.song.SongWikiScreen

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun navigationEntry(
    route: String,
    scrollBehavior: TopAppBarScrollBehavior,
    isNavigationTab: Boolean = false,
) {
    val path = route.substringBefore('?')
    when {
        path == Screen.Home.route -> HomeHubScreen()
        path == Screen.Library.route -> LibraryScreen(
            isNavigationTab = isNavigationTab,
        )
        path.startsWith("${Screen.LibraryCategory.route}/") -> {
            LibraryPage.entries.firstOrNull {
                it.name == path.substringAfter("${Screen.LibraryCategory.route}/")
            }?.let {
                val arguments = android.net.Uri.parse("meilox://feature/$route")
                LibraryScreen(
                    category = it,
                    openCreatedPlaylists = arguments.getQueryParameter("filter") == "created",
                    initialProviderId = arguments.getQueryParameter("providerId"),
                )
            }
        }
        path == Screen.FindMusic.route -> FindMusicScreen(isNavigationTab = isNavigationTab, providerId = sourceFeatureRouteProvider(route))
        path.startsWith("${Screen.PlaylistCategory.route}/") -> {
            val arguments = path.substringAfter("${Screen.PlaylistCategory.route}/")
                .split('/', limit = 2)
            if (arguments.size == 2) {
                val category = URLDecoder.decode(arguments[0], "UTF-8")
                val title = URLDecoder.decode(arguments[1], "UTF-8")
                FindMusicScreen(initialCategory = category, titleOverride = title, providerId = sourceFeatureRouteProvider(route))
            }
        }
        path == Screen.Podcasts.route -> PodcastScreen(isNavigationTab = isNavigationTab)
        path == Screen.CloudMusic.route -> CloudMusicScreen(isNavigationTab = isNavigationTab)
        path == Screen.Search.route -> {
            val navigator = com.ljyh.mei.ui.local.LocalNavController.current
            SearchLandingScreen(onNavigateBack = if (isNavigationTab) null else ({ navigator.navigateUp() }))
        }
        path.substringBefore('?') == Screen.PrivateMessages.route -> ConversationsScreen(providerId = sourceFeatureRouteProvider(route))
        path.substringBefore('?') == Screen.OfficialMessages.route -> ConversationsScreen(officialMessages = true, providerId = sourceFeatureRouteProvider(route))
        path.substringBefore('?') == Screen.MessageContacts.route -> MessageContactsScreen(providerId = sourceFeatureRouteProvider(route))
        path.substringBefore('?') == Screen.ListenTogether.route -> ListenTogetherScreen(providerId = sourceFeatureRouteProvider(route))
        path.substringBefore('?') == Screen.SongRecognition.route -> SongRecognitionScreen(providerId = sourceFeatureRouteProvider(route))
        path == Screen.NeteaseLogin.route -> NeteaseLoginScreen()
        path == Screen.NeteaseWebLogin.route -> NeteaseWebLoginScreen()
        path == Screen.PcQrLogin.route -> PcQrLoginScreen()
        path == Screen.AccountHome.route -> AccountHomeScreen()
        path == Screen.NeteaseMusician.route -> MusicianAccountScreen()
        path == Screen.AccountSecurity.route -> AccountSecurityScreen()
        path == Screen.AccountBindings.route -> AccountBindingsScreen()
        path == Screen.AccountDevices.route -> AccountDevicesScreen()
        path == Screen.AccountAuthorizations.route -> AccountDevicesScreen(initialTab = AccountDeviceTab.Authorizations)
        path.startsWith("${Screen.AccountWeb.route}/") -> {
            OfficialNeteasePage.entries.firstOrNull {
                it.name == path.substringAfter("${Screen.AccountWeb.route}/")
            }?.let { OfficialNeteasePageScreen(it) }
        }
        path == Screen.ListeningStats.route -> ListeningStatsScreen()
        path == Screen.Setting.route -> SettingScreen()
        path == Screen.AppearanceSettings.route -> AppearanceSettings()
        path == Screen.LiquidGlassSettings.route -> LiquidGlassSettings()
        path == Screen.GeneralSettings.route -> GeneralSettings()
        path == Screen.LocalMcpSettings.route -> LocalMcpSettings()
        path == Screen.LyricsSettings.route -> LyricsSettings()
        path.startsWith("${Screen.LyricSourceRulesSettings.route}/") ->
            LyricSourceRulesSettings(android.net.Uri.decode(path.substringAfterLast('/')))
        path == Screen.ContentSettings.route -> ContentsSetting()
        path == Screen.PlaySettings.route -> PlaySetting()
        path == Screen.EqualizerSettings.route -> EqualizerSettings()
        path == Screen.DownloadSettings.route -> DownloadSetting()
        path == Screen.StorageManagement.route -> StorageManagementScreen()
        path == Screen.Widgets.route -> WidgetSettingsScreen()
        path == Screen.SourceManagement.route -> com.ljyh.mei.ui.screen.source.SourceManagementScreen()
        path == Screen.SourceMarket.route -> com.ljyh.mei.ui.screen.source.SourceManagementScreen(market = true)
        path.startsWith("${Screen.SourcePluginSettings.route}/") -> {
            com.ljyh.mei.ui.screen.source.SourceManagementScreen(
                pluginId = android.net.Uri.decode(path.substringAfter("${Screen.SourcePluginSettings.route}/")),
            )
        }
        path.startsWith("${Screen.SourceContent.route}/") -> {
            val parts = path.substringAfter("${Screen.SourceContent.route}/").split('/')
            val ref = if (parts.size == 3) sourceContentRef(android.net.Uri.decode(parts[0]), parts[1], android.net.Uri.decode(parts[2])) else null
            if (ref != null) SourceContentScreen(ref) else MissingSourceContentPage()
        }
        path.startsWith("${Screen.SourceArtistSongs.route}/") || path.startsWith("${Screen.SourceArtistAlbums.route}/") -> {
            val albums = path.startsWith("${Screen.SourceArtistAlbums.route}/")
            val prefix = if (albums) Screen.SourceArtistAlbums.route else Screen.SourceArtistSongs.route
            val parts = path.substringAfter("$prefix/").split('/')
            val ref = if (parts.size == 2) sourceContentRef(android.net.Uri.decode(parts[0]), "artist",
                android.net.Uri.decode(parts[1])) as? ArtistRef else null
            if (ref != null) SourceArtistCatalogScreen(ref, albums) else MissingSourceContentPage()
        }
        path.startsWith("${Screen.SourceAccount.route}/") -> SourceAccountScreen(android.net.Uri.decode(path.substringAfter("${Screen.SourceAccount.route}/")))
        path.startsWith("${Screen.SourcePlaylistCreate.route}/") -> SourcePlaylistEditorScreen(android.net.Uri.decode(path.substringAfter("${Screen.SourcePlaylistCreate.route}/")))
        path.startsWith("${Screen.SourcePlaylistEdit.route}/") -> {
            val parts = path.substringAfter("${Screen.SourcePlaylistEdit.route}/").split('/')
            if (parts.size == 2) SourcePlaylistEditorScreen(android.net.Uri.decode(parts[0]), android.net.Uri.decode(parts[1])) else MissingSourceContentPage()
        }
        path.startsWith("${Screen.SourcePlaylistPicker.route}/") -> {
            val ref = TrackRefCodec.decode(android.net.Uri.decode(path.substringAfter("${Screen.SourcePlaylistPicker.route}/")))
            if (ref != null) SourcePlaylistPickerScreen(ref) else MissingSourceContentPage()
        }
        path == Screen.DownloadManage.route -> DownloadManageScreen(isNavigationTab = isNavigationTab)
        path == Screen.LocalMusic.route -> LocalMusicScreen(scrollBehavior)
        path == Screen.EveryDay.route -> EveryDay()
        path == Screen.About.route -> AboutScreen()
        path == Screen.Log.route -> LogScreen()
        path == Screen.History.route -> HistoryScreen(isNavigationTab = isNavigationTab)
        path.startsWith("${Screen.PrivateConversation.route}/") -> {
            android.net.Uri.decode(path.substringBefore('?').substringAfter("${Screen.PrivateConversation.route}/"))
                .takeIf(String::isNotBlank)?.let { userId -> ConversationScreen(userId, providerId = sourceFeatureRouteProvider(route)) }
        }
        path.startsWith("${Screen.AccountListeningRank.route}/") -> {
            path.substringAfter("${Screen.AccountListeningRank.route}/").let(android.net.Uri::decode)
                .let { userId -> ListeningRankScreen(userId) }
        }
        path.startsWith("${Screen.AccountConnections.route}/") -> {
            val arguments = path.substringAfter("${Screen.AccountConnections.route}/").split('/', limit = 2)
            val userId = arguments.firstOrNull()?.let(android.net.Uri::decode)?.takeIf(String::isNotBlank)
            val type = AccountConnectionType.entries.firstOrNull { it.name == arguments.getOrNull(1) }
            if (userId != null && type != null) AccountConnectionsScreen(userId, type)
        }
        path.startsWith("${Screen.PodcastDetail.route}/") -> {
            path.substringAfter("${Screen.PodcastDetail.route}/").let(android.net.Uri::decode)
                .let { id -> PodcastDetailScreen(id) }
        }
        path.startsWith("${Screen.LocalSongList.route}/") -> {
            val args = path.substringAfter("${Screen.LocalSongList.route}/").split('/', limit = 2)
            if (args.size == 2) {
                val type = args[0]
                val name = args[1]
                val filterValue: String
                val title: String
                when (type) {
                    "folder" -> {
                        filterValue = URLDecoder.decode(name, "UTF-8")
                        title = filterValue.substringAfterLast('/').ifEmpty {
                            filterValue.substringAfterLast(":")
                        }
                    }
                    "imported_playlist" -> {
                        filterValue = android.net.Uri.decode(name)
                        title = ""
                    }
                    "artist", "album" -> {
                        val decoded = android.net.Uri.decode(name)
                        filterValue = decoded
                        title = decoded
                    }
                    else -> {
                        filterValue = name
                        title = stringResource(com.ljyh.mei.R.string.local_music_all_songs)
                    }
                }
                LocalSongListScreen(
                    filterType = if (type == "folder") "folder" else type,
                    filterValue = filterValue,
                    title = title,
                    scrollBehavior = scrollBehavior,
                )
            }
        }
        path.startsWith("${Screen.SearchResult.route}/") -> {
            val args = path.substringAfter("${Screen.SearchResult.route}/").split('/', limit = 2)
            if (args.size == 2) {
                SearchResultScreen(
                    query = android.net.Uri.decode(args[0]),
                    type = args[1].toIntOrNull() ?: 1,
                )
            }
        }
        path.startsWith("${Screen.PlayList.route}/") -> {
            path.substringAfter("${Screen.PlayList.route}/").toLongOrNull()
                ?.let { SourceContentScreen(PlaylistRef(ProviderIds.NETEASE, it.toString())) }
        }
        path.startsWith("${Screen.Album.route}/") -> {
            path.substringAfter("${Screen.Album.route}/").toLongOrNull()
                ?.let { SourceContentScreen(AlbumRef(ProviderIds.NETEASE, it.toString())) }
        }
        path.startsWith("${Screen.ArtistInfo.route}/") -> {
            ArtistInfoScreen(id = URLDecoder.decode(path.substringAfter("${Screen.ArtistInfo.route}/"), "UTF-8"),
                providerId = sourceFeatureRouteProvider(route) ?: ProviderIds.NETEASE)
        }
        path.startsWith("${Screen.ArtistSongs.route}/") -> {
            SourceArtistCatalogScreen(ArtistRef(ProviderIds.NETEASE, path.substringAfter("${Screen.ArtistSongs.route}/")), albums = false)
        }
        path.startsWith("${Screen.ArtistAlbums.route}/") -> {
            SourceArtistCatalogScreen(ArtistRef(ProviderIds.NETEASE, path.substringAfter("${Screen.ArtistAlbums.route}/")), albums = true)
        }
        path.startsWith("${Screen.Artist.route}/") -> {
            path.substringAfter("${Screen.Artist.route}/")
                .let { SourceContentScreen(ArtistRef(ProviderIds.NETEASE, it)) }
        }
        path.startsWith("${Screen.Comment.route}/") -> {
            val id = android.net.Uri.decode(path.substringAfter("${Screen.Comment.route}/"))
            CommentPage(id, android.net.Uri.parse("meilox://feature/$route").getQueryParameter("contentType"))
        }
        path.startsWith("${Screen.SongWiki.route}/") -> {
            path.substringAfter("${Screen.SongWiki.route}/").let(android.net.Uri::decode)
                .let { SongWikiScreen(songId = it) }
        }
        else -> error("Unknown Mei navigation path: $path")
    }
}

internal fun sourceContentRef(providerId: String, kind: String, id: String): ContentRef? = runCatching {
    when (kind) {
        "track" -> TrackRef(providerId, id)
        "album" -> AlbumRef(providerId, id)
        "artist" -> ArtistRef(providerId, id)
        "playlist" -> PlaylistRef(providerId, id)
        else -> null
    }
}.getOrNull()

private fun sourceFeatureRouteProvider(route: String): String? = runCatching {
    android.net.Uri.parse("meilox://feature/$route").getQueryParameter("providerId")?.takeIf(String::isNotBlank)
}.getOrNull()

@Composable
private fun CommentPage(id: String?, contentType: String?) {
    val type = commentRouteType(contentType)
    if (id.isNullOrBlank() || type == null) MissingSourceContentPage()
    else CommentScreen(CommentTarget(id, type))
}

@Composable
private fun MissingSourceContentPage() {
    val nav = com.ljyh.mei.ui.local.LocalNavController.current
    com.ljyh.mei.ui.navigation.MeiloXPinnedListPage("内容不可用", onNavigateBack = nav::navigateUp) {
        item { io.github.neoruaa.glasmio.ui.GlasmioGroupedList {
            io.github.neoruaa.glasmio.ui.GlasmioListRow("来源或内容不存在", showDisclosure = false)
        } }
    }
}
