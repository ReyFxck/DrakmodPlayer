package com.lossydragon.modplayer.ui.screens.downloads.screen

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.material.icons.*
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.res.*
import androidx.compose.ui.text.style.*
import androidx.compose.ui.tooling.preview.*
import androidx.compose.ui.unit.*
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.paging.LoadState
import androidx.paging.PagingData
import androidx.paging.compose.LazyPagingItems
import androidx.paging.compose.collectAsLazyPagingItems
import com.lossydragon.modplayer.R
import com.lossydragon.modplayer.model.Item
import com.lossydragon.modplayer.model.Module
import com.lossydragon.modplayer.model.ResultItem
import com.lossydragon.modplayer.ui.components.BackButton
import com.lossydragon.modplayer.ui.components.MessageBox
import com.lossydragon.modplayer.ui.components.SegmentedListSpacing
import com.lossydragon.modplayer.ui.screens.downloads.DiscoveryStation
import com.lossydragon.modplayer.ui.screens.downloads.DownloadSearchState
import com.lossydragon.modplayer.ui.screens.downloads.DownloadsViewModel
import com.lossydragon.modplayer.ui.screens.downloads.ResultRequest
import com.lossydragon.modplayer.ui.screens.downloads.SearchResultType
import com.lossydragon.modplayer.ui.screens.downloads.components.DownloadListItem
import com.lossydragon.modplayer.ui.theme.AppTheme
import com.lossydragon.modplayer.util.UiText
import com.lossydragon.modplayer.util.asString
import com.lossydragon.modplayer.util.sizeKb
import kotlinx.coroutines.flow.flowOf

@Composable
internal fun DownloadResultScreen(
    viewModel: DownloadsViewModel,
    request: ResultRequest,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    onModuleClick: (Module) -> Unit,
    onArtistClick: (Int, String) -> Unit,
    onPlayLoaded: (List<Module>) -> Unit = {}
) {
    val state by viewModel.searchState.collectAsStateWithLifecycle()
    val pagingItems = viewModel.pagingData.collectAsLazyPagingItems()

    // The ViewModel ignores a repeat of its current command, so re-entry keeps the loaded pages.
    LaunchedEffect(request) { viewModel.search(request) }

    DownloadScreenContent(
        modifier = modifier,
        state = state,
        pagingItems = pagingItems,
        onBack = onBack,
        onModuleClick = onModuleClick,
        onArtistClick = onArtistClick,
        chart = (request as? ResultRequest.Station)?.station,
        onPlayLoaded = onPlayLoaded,
    )
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun DownloadScreenContent(
    state: DownloadSearchState,
    pagingItems: LazyPagingItems<ResultItem>,
    onBack: () -> Unit,
    onModuleClick: (Module) -> Unit,
    modifier: Modifier = Modifier,
    onArtistClick: (Int, String) -> Unit,
    chart: DiscoveryStation? = null,
    onPlayLoaded: (List<Module>) -> Unit = {}
) {
    val noResultsText = when (state.activeType) {
        SearchResultType.ARTISTS -> stringResource(R.string.message_no_artists)
        else -> stringResource(R.string.message_no_modules)
    }

    Scaffold(
        modifier = modifier,
        topBar = {
            CenterAlignedTopAppBar(
                title = {
                    Text(
                        text = state.title?.asString() ?: stringResource(R.string.results),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                },
                navigationIcon = { BackButton(onBack = onBack) },
                actions = {
                    val modules = pagingItems.itemSnapshotList.items.filterIsInstance<Module>()
                    if (modules.isNotEmpty()) {
                        IconButton(onClick = { onPlayLoaded(modules) }) {
                            Icon(
                                Icons.Default.PlayArrow,
                                stringResource(R.string.discovery_play_loaded)
                            )
                        }
                    }
                },
            )
        }
    ) { padding ->
        Box(
            modifier = Modifier
                .padding(padding)
                .fillMaxSize(),
        ) {
            val refresh = pagingItems.loadState.refresh
            when {
                refresh is LoadState.Loading -> ContainedLoadingIndicator(
                    modifier = Modifier
                        .align(Alignment.Center)
                        .size(72.dp)
                )

                refresh is LoadState.Error -> MessageBox(
                    icon = Icons.Default.CloudOff,
                    text = refresh.error.message ?: noResultsText,
                    actions = {
                        TextButton(
                            onClick = onBack,
                            content = { Text(text = stringResource(R.string.desc_back_button)) }
                        )
                        TextButton(
                            onClick = pagingItems::retry,
                            content = { Text(text = stringResource(R.string.retry)) }
                        )
                    }
                )

                pagingItems.itemCount == 0 && state.activeType != SearchResultType.NONE ->
                    MessageBox(
                        icon = Icons.Default.SearchOff,
                        text = noResultsText,
                        onBack = onBack,
                    )

                else -> {
                    // More pages may still arrive, so only the true end of the list gets the
                    // rounded bottom corners; otherwise they would flip on every page load.
                    val itemCount = pagingItems.itemCount
                    val segmentCount = if (pagingItems.loadState.append.endOfPaginationReached) {
                        itemCount
                    } else {
                        itemCount + 1
                    }
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = SegmentedListSpacing.Padding,
                    ) {
                        items(
                            // A URL can appear in different catalogues or on multiple pages.
                            // Positional keys are unique while pages append, avoiding duplicate-key crashes.
                            count = itemCount,
                        ) { idx ->
                            val itemModifier = Modifier
                                .animateItem()
                                .padding(bottom = ListItemDefaults.SegmentedGap)
                            val shapes = ListItemDefaults.segmentedShapes(idx, segmentCount)
                            when (val item = pagingItems[idx]) {
                                is Module -> DownloadListItem(
                                    modifier = itemModifier,
                                    text = item.songtitle,
                                    supportingText = "${item.artist} · ${item.downloadRoot}",
                                    leadingText = item.format,
                                    trailingText = when {
                                        item.localStarts > 0 ->
                                            stringResource(
                                                R.string.discovery_play_count,
                                                item.localStarts,
                                            )

                                        chart == DiscoveryStation.POPULAR_RATED ->
                                            stringResource(
                                                R.string.discovery_download_count,
                                                item.hits
                                            )

                                        chart == DiscoveryStation.FAVORITED_RATED ->
                                            stringResource(
                                                R.string.discovery_favorite_count,
                                                item.favourites.favoured
                                            )

                                        chart == DiscoveryStation.COMMUNITY_RATED &&
                                            item.overallRatings.comment_total > 0 ->
                                            stringResource(
                                                R.string.discovery_rating_count,
                                                item.overallRatings.comment_rating,
                                                item.overallRatings.comment_total,
                                            )

                                        chart == DiscoveryStation.REVIEWER_RATED &&
                                            item.overallRatings.review_total > 0 ->
                                            stringResource(
                                                R.string.discovery_rating_count,
                                                item.overallRatings.review_rating.toDouble(),
                                                item.overallRatings.review_total,
                                            )

                                        item.bytes > 0 ->
                                            stringResource(R.string.size_kb, item.sizeKb)

                                        else -> null
                                    },
                                    segmentedShapes = shapes,
                                    onClick = { onModuleClick(item) }
                                )

                                is Item -> DownloadListItem(
                                    modifier = itemModifier,
                                    text = item.alias,
                                    leadingIcon = Icons.Default.Person,
                                    segmentedShapes = shapes,
                                    onClick = { onArtistClick(item.id, item.alias) }
                                )
                            }
                        }
                        if (pagingItems.loadState.append is LoadState.Loading) {
                            item {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(16.dp),
                                    contentAlignment = Alignment.Center,
                                    content = { LoadingIndicator() }
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Preview
@Composable
private fun PreviewModules() {
    val items = flowOf(PagingData.from<ResultItem>(Array(10) { Module(id = it) }.toList()))
    AppTheme {
        DownloadScreenContent(
            state = DownloadSearchState(
                title = UiText.Raw("Results: foo"),
                activeType = SearchResultType.MODULES
            ),
            pagingItems = items.collectAsLazyPagingItems(),
            onBack = {},
            onModuleClick = {},
            onArtistClick = { _, _ -> },
        )
    }
}

@Preview
@Composable
private fun PreviewArtists() {
    val items = flowOf(PagingData.from<ResultItem>(Array(10) { Item(id = it) }.toList()))
    AppTheme {
        DownloadScreenContent(
            state = DownloadSearchState(
                title = UiText.Raw("Artists: foo"),
                activeType = SearchResultType.ARTISTS
            ),
            pagingItems = items.collectAsLazyPagingItems(),
            onBack = {},
            onModuleClick = {},
            onArtistClick = { _, _ -> },
        )
    }
}
