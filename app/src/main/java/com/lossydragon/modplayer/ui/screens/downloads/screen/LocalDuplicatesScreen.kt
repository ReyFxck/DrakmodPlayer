package com.lossydragon.modplayer.ui.screens.downloads.screen

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.lossydragon.modplayer.R
import com.lossydragon.modplayer.db.entity.ModuleEntity
import com.lossydragon.modplayer.ui.components.BackButton
import com.lossydragon.modplayer.ui.screens.downloads.DownloadsViewModel
import kotlinx.coroutines.CancellationException

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun LocalDuplicatesScreen(
    viewModel: DownloadsViewModel,
    onBack: () -> Unit,
    onPlay: (ModuleEntity) -> Unit,
    modifier: Modifier = Modifier
) {
    var result by remember { mutableStateOf<Result<List<List<ModuleEntity>>>?>(null) }
    var refresh by remember { mutableIntStateOf(0) }
    LaunchedEffect(refresh) {
        result = null
        result = try {
            Result.success(viewModel.scanLocalDuplicates())
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }
    Scaffold(
        modifier = modifier,
        topBar = {
            CenterAlignedTopAppBar(
                title = { Text(stringResource(R.string.discovery_local_duplicates)) },
                navigationIcon = { BackButton(onBack = onBack) },
                actions = {
                    TextButton(onClick = { refresh++ }, enabled = result != null) {
                        Text(stringResource(R.string.retry))
                    }
                },
            )
        },
    ) { padding ->
        val scan = result
        val groups = scan?.getOrNull()
        if (groups == null || groups.isEmpty()) {
            Column(
                Modifier.padding(padding).fillMaxSize().padding(20.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                if (scan == null) {
                    CircularProgressIndicator()
                } else {
                    Text(
                        stringResource(
                            if (scan.isFailure) {
                                R.string.download_error_failed
                            } else {
                                R.string.discovery_no_local_duplicates
                            }
                        )
                    )
                }
            }
        } else {
            LazyColumn(Modifier.padding(padding).fillMaxSize()) {
                groups.forEach { group ->
                    item {
                        Text(
                            stringResource(R.string.discovery_duplicate_group, group.size),
                            modifier = Modifier.padding(16.dp),
                            style = MaterialTheme.typography.titleMedium,
                        )
                    }
                    items(group, key = { it.filePath }) { file ->
                        ListItem(
                            headlineContent = { Text(file.name) },
                            supportingContent = {
                                Text(file.filename + " · " + file.uri.lastPathSegment.orEmpty())
                            },
                            trailingContent = {
                                TextButton(onClick = { onPlay(file) }) {
                                    Text(stringResource(R.string.discovery_play_track))
                                }
                            },
                        )
                    }
                    item { HorizontalDivider() }
                }
            }
        }
    }
}
