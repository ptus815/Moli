package com.ljyh.mei.ui.screen.main.library.component

import com.ljyh.mei.ui.component.MeiloXProgressIndicator
import com.ljyh.mei.ui.component.item.TrackMenuAnchorState
import io.github.neoruaa.glasmio.scaffold.glasmioHorizontalEdgeToEdge
import io.github.neoruaa.glasmio.scaffold.glasmioHorizontalContentPadding
import androidx.compose.ui.geometry.Rect

import android.text.format.DateUtils
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.paging.compose.itemKey
import coil3.compose.AsyncImage
import com.kyant.capsule.ContinuousRoundedRectangle
import com.ljyh.mei.ui.component.utils.rememberDeviceInfo
import com.ljyh.mei.utils.TimeUtils.formatDuration
import com.ljyh.mei.ui.component.item.LandscapeMediaRow
import com.ljyh.mei.ui.component.home.LikedPlaylistArtwork
import com.ljyh.mei.constants.LibraryPlaylistArtworkSize
import com.ljyh.mei.ui.component.home.PlaylistArtwork
import com.ljyh.mei.R
import com.ljyh.mei.data.model.MediaMetadata
import com.ljyh.mei.data.model.room.Playlist
import com.ljyh.mei.data.model.toMediaItem
import com.ljyh.mei.playback.PlayerConnection
import com.ljyh.mei.playback.queue.ListQueue
import com.ljyh.mei.ui.component.AutomaticPagination
import io.github.neoruaa.glasmio.ui.GlasmioGroupedList
import io.github.neoruaa.glasmio.ui.GlasmioListRow
import com.ljyh.mei.ui.component.item.GroupedSongRow
import io.github.neoruaa.glasmio.core.IosTypography
import io.github.neoruaa.glasmio.core.LocalGlassColors
import io.github.neoruaa.glasmio.core.LocalGroupedListBackgroundAlpha
import io.github.neoruaa.glasmio.core.LocalGroupedListIconColor
import io.github.neoruaa.glasmio.icons.SfIcon
import io.github.neoruaa.glasmio.icons.SfSymbol
import com.ljyh.mei.source.shared.OnlinePodcast
import com.ljyh.mei.ui.navigation.MeiNavigator
import com.ljyh.mei.ui.screen.main.library.LibraryCollectionState
import com.ljyh.mei.ui.screen.cloud.CloudMusicViewModel
import com.ljyh.mei.ui.screen.cloud.CloudMusicUiState
import com.ljyh.mei.ui.screen.cloud.matchesCloudQuery
import com.ljyh.mei.ui.screen.cloud.CloudMusicPaginationFooter
import com.ljyh.mei.ui.screen.history.HistoryUiState
import com.ljyh.mei.ui.component.item.FramedMediaArtwork
import com.ljyh.mei.ui.component.item.framedMediaItems
import com.ljyh.mei.ui.screen.podcast.PodcastViewModel
import com.ljyh.mei.ui.screen.podcast.PodcastUiState
import com.ljyh.mei.ui.screen.podcast.CreatedPodcastFooter
import com.ljyh.mei.ui.screen.podcast.hasCreatedPodcastFooter
import com.ljyh.mei.ui.screen.podcast.navigateToPodcastDetail
import com.ljyh.mei.ui.screen.podcast.personalPodcastSubtitle
import io.github.neoruaa.glasmio.scaffold.GlasmioPullToRefreshBox

/**
 * Adds rows directly to the parent lazy list while retaining the visual treatment of
 * [GlasmioGroupedList]. The original component owns a ColumnScope, so putting a large dynamic list
 * inside it eagerly composes every row. Each row gets the corresponding edge shape here and can
 * therefore be composed and disposed independently by the parent LazyColumn.
 */
internal fun <T> LazyListScope.groupedLazyItems(
    items: List<T>,
    key: ((T) -> Any)? = null,
    contentType: Any? = "grouped-row",
    firstItemTopPadding: Dp = 0.dp,
    horizontalPadding: Dp = 0.dp,
    itemContent: @Composable (item: T, index: Int) -> Unit,
) {
    itemsIndexed(
        items = items,
        key = key?.let { itemKey -> { _, item -> itemKey(item) } },
        contentType = { _, _ -> contentType },
    ) { index, item ->
        GroupedLazyListRow(
            index = index,
            itemCount = items.size,
            modifier = Modifier.padding(
                start = horizontalPadding,
                top = if (index == 0) firstItemTopPadding else 0.dp,
                end = horizontalPadding,
            ),
        ) {
            itemContent(item, index)
        }
    }
}

@Composable
private fun GroupedLazyListRow(
    index: Int,
    itemCount: Int,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    val colors = LocalGlassColors.current
    val background = colors.elevatedBackground.copy(
        alpha = LocalGroupedListBackgroundAlpha.current.coerceIn(0f, 1f),
    )
    val shape = when {
        itemCount == 1 -> ContinuousRoundedRectangle(26.dp)
        index == 0 -> ContinuousRoundedRectangle(topStart = 26.dp, topEnd = 26.dp)
        index == itemCount - 1 -> ContinuousRoundedRectangle(bottomStart = 26.dp, bottomEnd = 26.dp)
        else -> RectangleShape
    }
    Box(
        modifier
            .fillMaxWidth()
            .clip(shape)
            .background(background, shape),
    ) {
        CompositionLocalProvider(
            LocalGroupedListIconColor provides colors.accent,
            LocalContentColor provides colors.content,
        ) {
            content()
        }
    }
}

@Composable
internal fun LibraryCollectionRefresh(
    enabled: Boolean,
    isRefreshing: Boolean,
    topPadding: Dp,
    onRefresh: () -> Unit,
    content: @Composable () -> Unit,
) {
    val modifier = Modifier.fillMaxSize().glasmioHorizontalEdgeToEdge()
    if (enabled) {
        GlasmioPullToRefreshBox(
            modifier = modifier,
            isRefreshing = isRefreshing,
            onRefresh = onRefresh,
            indicatorPadding = glasmioHorizontalContentPadding(PaddingValues(top = topPadding)),
        ) { content() }
    } else {
        Box(modifier) { content() }
    }
}

@Composable
internal fun LibraryCollectionHeading(title: String) {
    Text(
        title,
        style = IosTypography.title2,
        color = LocalGlassColors.current.content,
        modifier = Modifier.padding(top = 8.dp).semantics { heading() },
    )
}

private fun LazyListScope.collectionPagingFooter(
    key: String,
    state: LibraryCollectionState<*>,
    onRefresh: () -> Unit,
    onLoadMore: () -> Unit,
) {
    val loading = state.isLoading || state.isLoadingMore
    if (loading || state.error != null || state.hasMore) {
        item(key) {
            if (!loading && state.error == null && state.hasMore) {
                AutomaticPagination(state.nextOffset, onLoadMore)
            }
            CollectionFooter(
                loading = loading || state.error == null,
                onRetry = if (state.items.isEmpty() || state.retryFromStart) onRefresh else onLoadMore,
            )
        }
    }
}

@Composable
private fun CollectionFooter(loading: Boolean, onRetry: () -> Unit) {
    if (loading) {
        Box(Modifier.fillMaxWidth().height(88.dp), contentAlignment = Alignment.Center) {
            MeiloXProgressIndicator(color = LocalGlassColors.current.accent)
        }
    } else {
        GlasmioGroupedList {
            GlasmioListRow(
                title = stringResource(R.string.retry),
                subtitle = stringResource(R.string.library_collection_load_failed),
                systemName = "arrow.clockwise",
                showTopSeparator = false,
                onClick = onRetry,
            )
        }
    }
}

/** Columns follow the available list width, including sidebar and split-window resizing. */
@Composable
internal fun LibraryLandscapeSongRow(
    song: MediaMetadata,
    onClick: () -> Unit,
    onMoreClick: (Rect) -> Unit,
    showDivider: Boolean = true,
) {
    LandscapeMediaRow(
        landscape = true,
        image = song.coverUrl,
        title = song.title,
        trackRef = song.trackRef,
        hasAlternateVersion = song.hasAlternateVersion,
        artist = song.artists.joinToString(" / ") { it.name },
        detail = formatDuration(song.duration),
        onClick = onClick,
        album = song.album.title,
        favorite = true,
        fullWidthTrackPress = true,
        showDivider = showDivider,
        onMore = onMoreClick,
    )
}

@Composable
private fun LibrarySongRow(
    song: MediaMetadata,
    onClick: () -> Unit,
    onMoreClick: (Rect) -> Unit,
    menuAnchorState: TrackMenuAnchorState,
    showDivider: Boolean = true,
) {
    LandscapeMediaRow(
        modifier = Modifier.padding(horizontal = if (rememberDeviceInfo().usesWideLayout) 0.dp else 4.dp),
        image = song.coverUrl,
        title = song.title,
        trackRef = song.trackRef,
        hasAlternateVersion = song.hasAlternateVersion,
        artist = song.artists.joinToString(" / ") { it.name },
        detail = if (rememberDeviceInfo().usesWideLayout) formatDuration(song.duration) else "",
        onClick = onClick,
        album = song.album.title,
        favorite = true,
        fullWidthTrackPress = true,
        showDivider = showDivider,
        onMore = onMoreClick,
        menuAnchorState = menuAnchorState,
    )
}

@Composable
internal fun LibraryPlaylistRow(
    image: String,
    title: String,
    creator: String,
    trackCount: Int,
    modifier: Modifier,
    showDivider: Boolean,
    onClick: () -> Unit,
    isLikedPlaylist: Boolean = false,
) {
    LandscapeMediaRow(
        modifier = modifier,
        image = image,
        title = title,
        artist = creator,
        detail = stringResource(R.string.playlist_song_count, trackCount),
        onClick = onClick,
        navigationArrow = true,
        fullWidthTrackPress = true,
        showDivider = showDivider,
        artworkSize = LibraryPlaylistArtworkSize,
        artworkSpacing = 16.dp,
        artwork = { coverModifier ->
            if (isLikedPlaylist) LikedPlaylistArtwork(image, coverModifier)
            else PlaylistArtwork(image, coverModifier)
        },
    )
}

internal fun LazyListScope.libraryPodcastItems(
    navController: MeiNavigator,
    state: PodcastUiState,
    viewModel: PodcastViewModel,
    query: String,
    columns: Int,
    rowSpacing: Dp = 0.dp,
) {
    val podcasts = state.personalPodcasts.filterIfSearching(query) { it.matchesLibraryPodcastQuery(query) }
    items(podcasts.chunked(columns), key = { row -> row.first().let { "podcasts-${it.providerId}:${it.id}" } }) { row ->
        Row(Modifier.fillMaxWidth().padding(bottom = rowSpacing), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            row.forEach { podcast ->
                LibraryGridItem(
                    title = podcast.name,
                    subtitle = podcast.personalPodcastSubtitle().orEmpty(),
                    cover = podcast.picUrl.orEmpty(),
                    onClick = { podcast.navigateToPodcastDetail(navController) },
                    modifier = Modifier.weight(1f),
                )
            }
            repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
        }
    }
    if (state.hasCreatedPodcastFooter) item("library-created-podcast-pagination") {
        CreatedPodcastFooter(state, viewModel)
    }
    val loading = state.isSubscriptionsLoading || state.isLoadingMoreSubscriptions ||
        (!state.subscriptionsLoaded && state.subscriptionsError == null)
    val failed = state.subscriptionsError != null || state.subscriptionsLoadMoreError != null
    if (loading || failed || state.hasMoreSubscriptions) {
        item(key = "library-podcast-pagination") {
            if (!loading && !failed && state.hasMoreSubscriptions) {
                AutomaticPagination(viewModel to state.subscriptionOffset, viewModel::loadMoreSubscriptions)
            }
            CollectionFooter(
                loading = loading || !failed,
                onRetry = if (!state.subscriptionsLoaded || state.subscriptionsError != null) {
                    viewModel::refresh
                } else viewModel::loadMoreSubscriptions,
            )
        }
    } else if (podcasts.isEmpty() && !state.hasCreatedPodcastFooter) {
        item(key = "library-podcast-empty") {
            val message = when {
                query.isNotEmpty() -> R.string.no_search_results
                state.supportsCreatedPodcasts -> R.string.podcast_empty_personal
                else -> R.string.podcast_empty_subscriptions
            }
            EmptyState(
                stringResource(message),
                SfSymbol.Microphone,
            )
        }
    }
}

private fun OnlinePodcast.matchesLibraryPodcastQuery(query: String): Boolean =
    name.containsQuery(query) || host?.nickname.containsQuery(query) || category.containsQuery(query) ||
        description.containsQuery(query) || recommendation.containsQuery(query)

internal fun LazyListScope.libraryCloudItems(
    state: CloudMusicUiState,
    playerConnection: PlayerConnection?,
    query: String,
    viewModel: CloudMusicViewModel?,
) {
    val songs = state.page?.songs.orEmpty().filterIfSearching(query) { it.matchesCloudQuery(query) }
    val hasMore = state.page?.hasMore == true
    when {
        state.isLoading && state.page == null -> item(key = "library-cloud-loading") {
            Box(Modifier.fillMaxWidth()) {
                Box(Modifier.fillMaxWidth().height(120.dp), contentAlignment = Alignment.Center) {
                    MeiloXProgressIndicator()
                }
            }
        }
        songs.isEmpty() && !hasMore && !state.isLoadingMore && state.loadMoreError == null -> item(key = "library-cloud-empty") {
            EmptyState(
                if (query.isNotEmpty()) stringResource(R.string.no_search_results)
                else state.error ?: stringResource(if (state.isNetease) R.string.library_empty_songs else R.string.cloud_music_empty),
                SfSymbol.Cloud,
            )
        }
        songs.isNotEmpty() -> groupedLazyItems(
            items = songs,
            key = { "cloud-${it.id}" },
            contentType = "cloud-song",
        ) { song, index ->
            GroupedSongRow(
                title = song.name,
                artist = song.artist,
                subtitle = listOf(song.artist, song.album).filter(String::isNotBlank).joinToString(" · "),
                detail = if (song.trackId == null) stringResource(R.string.playlist_order_unavailable) else null,
                showTopSeparator = index > 0,
                leading = {
                    AsyncImage(
                        song.coverUrl,
                        null,
                        Modifier.size(44.dp).clip(ContinuousRoundedRectangle(10.dp)),
                        contentScale = ContentScale.Crop,
                    )
                },
                onClick = if (song.trackId == null) null else ({
                    viewModel?.playbackQueue("Cloud", song.id, query)?.let { playerConnection?.playQueue(it) }
                }),
            )
        }
    }
    if (hasMore || state.isLoadingMore || state.loadMoreError != null) {
        item(key = "library-cloud-pagination") {
            CloudMusicPaginationFooter(state, { viewModel?.loadMore() }, ownerKey = viewModel)
        }
    }
}

internal fun LazyListScope.libraryHistoryItems(
    state: HistoryUiState,
    playerConnection: PlayerConnection?,
    query: String,
) {
    val visibleHistory = state.items.filterIfSearching(query) { item ->
        item.song.title.containsQuery(query) ||
            item.song.album.title.containsQuery(query) ||
            item.song.artists.any { it.name.containsQuery(query) }
    }
    if (state.isRefreshing && state.items.isEmpty()) {
        item(key = "library-history-loading") {
            Box(Modifier.fillMaxWidth().height(120.dp), contentAlignment = Alignment.Center) {
                MeiloXProgressIndicator()
            }
        }
    } else if (visibleHistory.isEmpty()) {
        item(key = "library-history-empty") {
            EmptyState(
                text = when {
                    query.isNotEmpty() -> stringResource(R.string.no_search_results)
                    state.error != null -> stringResource(R.string.load_failed_message, state.error)
                    else -> stringResource(R.string.no_listening_history)
                },
                symbol = SfSymbol.Clock,
                description = if (query.isEmpty() && state.error == null) {
                    stringResource(state.emptyDescriptionRes)
                } else {
                    null
                },
            )
        }
    } else {
        framedMediaItems(visibleHistory, key = { it.key }, contentType = "history-item") { item, index ->
            GroupedSongRow(
                title = item.song.title,
                artist = item.song.artists.joinToString(" / ") { it.name },
                trackRef = item.song.trackRef,
                hasAlternateVersion = item.song.hasAlternateVersion,
                detail = item.playedAt?.let { DateUtils.getRelativeTimeSpanString(it).toString() },
                detailAsSubheadline = true,
                showTopSeparator = index > 0,
                leading = { FramedMediaArtwork(item.song.coverUrl) },
                onClick = {
                    playerConnection?.playQueue(
                        ListQueue(
                            id = "library-history",
                            title = "History",
                            items = visibleHistory.map { entry -> entry.song.toMediaItem().let { it.mediaId to it } },
                            startIndex = index,
                        ),
                    )
                },
            )
        }
    }
}

private inline fun <T> List<T>.filterIfSearching(
    query: String,
    predicate: (T) -> Boolean,
): List<T> = if (query.isEmpty()) this else filter(predicate)

private fun String?.containsQuery(query: String): Boolean =
    this?.contains(query, ignoreCase = true) == true

private fun Playlist.matchesQuery(query: String): Boolean =
    title.containsQuery(query) ||
        authorName.containsQuery(query) ||
        description.containsQuery(query)

@Composable
internal fun EmptyState(text: String, symbol: SfSymbol, description: String? = null) {
    Column(
        Modifier.fillMaxWidth().padding(vertical = 52.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        SfIcon(symbol, null, size = 38.dp, tint = LocalGlassColors.current.tertiaryContent)
        Text(
            text,
            style = IosTypography.subheadline,
            color = LocalGlassColors.current.secondaryContent,
            modifier = Modifier.padding(top = 10.dp),
        )
        description?.let {
            Text(
                text = it,
                style = IosTypography.caption,
                color = LocalGlassColors.current.tertiaryContent,
                modifier = Modifier.padding(top = 6.dp),
            )
        }
    }
}
