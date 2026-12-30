package com.lossydragon.modplayer.ui.screens.downloads.screen

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.interaction.*
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.*
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.*
import androidx.compose.ui.*
import androidx.compose.ui.graphics.vector.*
import androidx.compose.ui.platform.*
import androidx.compose.ui.res.*
import androidx.compose.ui.text.style.*
import androidx.compose.ui.tooling.preview.*
import androidx.compose.ui.unit.*
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.lossydragon.modplayer.R
import com.lossydragon.modplayer.data.CatalogueFilter
import com.lossydragon.modplayer.db.entity.ModuleEntity
import com.lossydragon.modplayer.model.DiscoveryArtist
import com.lossydragon.modplayer.model.Module
import com.lossydragon.modplayer.model.ModuleResult
import com.lossydragon.modplayer.model.discoveryArtist
import com.lossydragon.modplayer.model.discoveryKey
import com.lossydragon.modplayer.ui.components.BackButton
import com.lossydragon.modplayer.ui.components.ConfirmDialog
import com.lossydragon.modplayer.ui.components.MessageBox
import com.lossydragon.modplayer.ui.screens.downloads.DownloadStatus
import com.lossydragon.modplayer.ui.screens.downloads.DownloadsEvent
import com.lossydragon.modplayer.ui.screens.downloads.DownloadsViewModel
import com.lossydragon.modplayer.ui.screens.downloads.ModuleResultState
import com.lossydragon.modplayer.ui.screens.downloads.SearchType
import com.lossydragon.modplayer.ui.screens.downloads.components.ModuleDetailLayout
import com.lossydragon.modplayer.ui.theme.AppTheme
import com.lossydragon.modplayer.util.asString
import com.lossydragon.modplayer.util.shareLink
import java.util.UUID
import kotlinx.coroutines.launch

@Composable
internal fun DownloadModuleScreen(
    viewModel: DownloadsViewModel,
    snackbarHostState: SnackbarHostState,
    moduleId: Int,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    onPlay: (ModuleEntity) -> Unit,
    publicModule: Module? = null,
    randomType: SearchType? = null,
    randomYear: Int? = null,
    randomFilter: CatalogueFilter = CatalogueFilter(),
    onMoreArtist: (Module) -> Unit = {},
    onArtistRadio: (Module) -> Unit = {},
    onOnlineSimilar: (Module) -> Unit = {},
    onSimilar: (Module) -> Unit = {}
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val state by viewModel.moduleResultState.collectAsStateWithLifecycle()
    val favorites by viewModel.favorites.collectAsStateWithLifecycle()
    val favoriteArtists by viewModel.favoriteArtists.collectAsStateWithLifecycle()
    val artist = state.result?.module?.discoveryArtist()

    var showDeleteDialog by remember { mutableStateOf(false) }
    val folderPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocumentTree(),
        viewModel::onDownloadFolderPicked,
    )

    // Once per entry (the ViewModel is shared, so its result may be another entry's),
    // and again if the result was lost with the process.
    val detailKey = rememberSaveable { UUID.randomUUID().toString() }
    LaunchedEffect(moduleId, publicModule, randomType, randomYear, randomFilter) {
        if (viewModel.claimDetail(detailKey) || state.result == null) {
            when {
                publicModule != null -> viewModel.showPublicModule(
                    publicModule,
                    randomYear,
                    randomFilter,
                )

                randomType != null -> viewModel.getRandomModule(
                    randomType,
                    randomYear,
                    randomFilter,
                )

                else -> viewModel.getModuleById(moduleId)
            }
        }
    }

    LaunchedEffect(viewModel) {
        viewModel.events.collect { event ->
            when (event) {
                is DownloadsEvent.Error -> snackbarHostState.showSnackbar(
                    event.message.asString(context)
                )

                DownloadsEvent.PickDownloadFolder -> folderPicker.launch(null)
            }
        }
    }

    if (showDeleteDialog) {
        val name = state.result?.module?.filename
            .orEmpty()
            .ifEmpty { stringResource(R.string.untitled) }
        ConfirmDialog(
            icon = Icons.Default.Delete,
            title = stringResource(R.string.dialog_title_delete_module),
            text = stringResource(R.string.dialog_message_delete_module, name),
            confirmLabel = stringResource(R.string.delete),
            onConfirm = { state.result?.module?.let { viewModel.deleteModule(it) } },
            onDismiss = { showDeleteDialog = false },
        )
    }

    DownloadModuleContent(
        modifier = modifier,
        state = state,
        onBack = onBack,
        onShowDialog = { showDeleteDialog = it },
        onPlay = { module ->
            scope.launch { viewModel.preparePlayback(module)?.let(onPlay) }
        },
        onDownloadModule = viewModel::downloadModule,
        onRandomModule = viewModel::randomFromCurrentSource,
        allowRandom = publicModule?.downloadRoot != "TheModArchive",
        onMoreArtist = onMoreArtist,
        onArtistRadio = onArtistRadio,
        isFavorite = state.result?.module?.let { module ->
            favorites.any { it.discoveryKey == module.discoveryKey }
        } ?: false,
        onFavorite = viewModel::toggleFavorite,
        onSimilar = onSimilar,
        onOnlineSimilar = onOnlineSimilar,
        isFavoriteArtist = artist?.let { a -> favoriteArtists.any { it.key == a.key } } ?: false,
        onFavoriteArtist = viewModel::toggleFavoriteArtist,
    )
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun DownloadModuleContent(
    state: ModuleResultState,
    onBack: () -> Unit,
    onShowDialog: (Boolean) -> Unit,
    onDownloadModule: (Module) -> Unit,
    onRandomModule: () -> Unit,
    modifier: Modifier = Modifier,
    onPlay: (Module) -> Unit,
    allowRandom: Boolean = true,
    onMoreArtist: (Module) -> Unit = {},
    onArtistRadio: (Module) -> Unit = {},
    isFavorite: Boolean = false,
    onFavorite: (Module) -> Unit = {},
    onOnlineSimilar: (Module) -> Unit = {},
    onSimilar: (Module) -> Unit = {},
    isFavoriteArtist: Boolean = false,
    onFavoriteArtist: (DiscoveryArtist) -> Unit = {}
) {
    val resource = LocalResources.current
    Scaffold(
        modifier = modifier,
        topBar = {
            CenterAlignedTopAppBar(
                title = {
                    Text(
                        text = if (state.isRandom) {
                            stringResource(R.string.title_download_random)
                        } else {
                            stringResource(R.string.title_download_module)
                        },
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                },
                navigationIcon = { BackButton(onBack = onBack) },
                actions = {
                    state.result?.module?.let { module ->
                        IconButton(onClick = { onFavorite(module) }) {
                            Icon(
                                if (isFavorite) {
                                    Icons.Default.Favorite
                                } else {
                                    Icons.Default.FavoriteBorder
                                },
                                contentDescription = stringResource(
                                    if (isFavorite) {
                                        R.string.discovery_unfavorite
                                    } else {
                                        R.string.discovery_favorite
                                    },
                                ),
                                tint = if (isFavorite) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    LocalContentColor.current
                                },
                            )
                        }
                    }
                    if (state.moduleExists) {
                        IconButton(
                            onClick = { onShowDialog(true) },
                            content = {
                                Icon(
                                    imageVector = Icons.Default.Delete,
                                    contentDescription = stringResource(R.string.delete)
                                )
                            }
                        )
                    }
                    state.result?.module?.infopage?.let { url ->
                        val context = LocalContext.current
                        if (url.isNotBlank()) {
                            IconButton(
                                onClick = {
                                    val module = state.result.module
                                    fun Module.shareText() = resource.getString(
                                        R.string.module_download_share,
                                        songtitle.ifBlank { filename },
                                        artist,
                                        infopage
                                    )
                                    context.shareLink(message = module.shareText())
                                },
                                content = {
                                    Icon(
                                        imageVector = Icons.Default.Share,
                                        contentDescription = stringResource(R.string.desc_share)
                                    )
                                }
                            )
                        }
                    }
                }
            )
        },
        bottomBar = {
            Surface(color = BottomAppBarDefaults.containerColor) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .windowInsetsPadding(BottomAppBarDefaults.windowInsets)
                        .padding(top = 4.dp, bottom = 12.dp)
                ) {
                    val progressModifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp)
                    when (val status = state.downloadStatus) {
                        is DownloadStatus.Progress -> LinearWavyProgressIndicator(
                            progress = { status.percent / 100f },
                            modifier = progressModifier,
                        )

                        is DownloadStatus.Loading -> LinearWavyProgressIndicator(
                            modifier = progressModifier,
                        )

                        else -> if (state.isPreviewing) {
                            LinearWavyProgressIndicator(modifier = progressModifier)
                        } else {
                            Spacer(
                                modifier = Modifier.height(
                                    WavyProgressIndicatorDefaults.LinearContainerHeight,
                                ),
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(4.dp))

                    val module = state.result?.module
                    val isDownloading = state.downloadStatus is DownloadStatus.Loading ||
                        state.downloadStatus is DownloadStatus.Progress
                    val busy = state.isLoading || isDownloading || state.isPreviewing
                    val buttonLabel = if (state.isPreviewing || state.isLoading) {
                        stringResource(R.string.loading)
                    } else {
                        stringResource(R.string.discovery_listen)
                    }
                    val buttonShape = ButtonDefaults.shapesFor(ActionButtonHeight).shape

                    Button(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp)
                            .heightIn(min = ActionButtonHeight),
                        shape = buttonShape,
                        enabled = !busy && module != null,
                        onClick = { module?.let(onPlay) },
                    ) {
                        ActionButtonContent(Icons.Default.PlayArrow, buttonLabel)
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        if (!state.moduleExists) {
                            val downloadLabel = when (val status = state.downloadStatus) {
                                is DownloadStatus.Progress ->
                                    stringResource(R.string.value_percent, status.percent.toInt())

                                is DownloadStatus.Loading -> stringResource(R.string.downloading)

                                else -> stringResource(R.string.download)
                            }
                            FilledTonalButton(
                                modifier = Modifier.weight(1f),
                                enabled = !busy && module != null,
                                onClick = { module?.let(onDownloadModule) },
                            ) {
                                ActionButtonContent(Icons.Default.Download, downloadLabel)
                            }
                        }
                        if (allowRandom) {
                            OutlinedButton(
                                modifier = Modifier.weight(1f),
                                enabled = !busy,
                                onClick = onRandomModule,
                            ) {
                                ActionButtonContent(
                                    Icons.Default.Shuffle,
                                    stringResource(R.string.random),
                                )
                            }
                        }
                    }
                }
            }
        },
        content = { padding ->
            Box(
                Modifier
                    .padding(padding)
                    .fillMaxSize(),
                contentAlignment = Alignment.Center,
                content = {
                    val result = state.result
                    when {
                        state.isLoading -> ContainedLoadingIndicator(
                            modifier = Modifier.size(72.dp)
                        )

                        state.softError != null -> MessageBox(
                            icon = Icons.Default.ErrorOutline,
                            text = state.softError,
                            onBack = onBack,
                        )

                        result != null -> ModuleDetailLayout(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(horizontal = 16.dp),
                            moduleResult = result,
                            isDownloaded = state.moduleExists,
                            onMoreArtist = onMoreArtist,
                            onArtistRadio = onArtistRadio,
                            isFavoriteArtist = isFavoriteArtist,
                            onFavoriteArtist = onFavoriteArtist,
                            onSimilar = onSimilar,
                            onOnlineSimilar = onOnlineSimilar,
                        )
                    }
                }
            )
        }
    )
}

private val ActionButtonHeight = ButtonDefaults.MediumContainerHeight

/** Icon and label sized for an [ActionButtonHeight] button. */
@Composable
private fun ActionButtonContent(icon: ImageVector?, label: String) {
    icon?.let {
        Icon(
            modifier = Modifier.size(ButtonDefaults.iconSizeFor(ActionButtonHeight)),
            imageVector = it,
            contentDescription = null,
        )
        Spacer(modifier = Modifier.width(ButtonDefaults.iconSpacingFor(ActionButtonHeight)))
    }
    Text(
        text = label,
        style = ButtonDefaults.textStyleFor(ActionButtonHeight),
        maxLines = 1,
    )
}

private class DownloadModulePreviewParameter : PreviewParameterProvider<ModuleResultState> {
    private val sampleModule = ModuleResult(
        module = Module(
            filename = "alpharapii.mod",
            songtitle = "alpharapii",
            format = "MOD",
            bytes = 45678,
            infopage = "website"
        )
    )

    override val values = sequenceOf(
        ModuleResultState(isLoading = true),
        ModuleResultState(isRandom = true, result = sampleModule),
        ModuleResultState(result = sampleModule),
        ModuleResultState(result = sampleModule, moduleExists = true),
        ModuleResultState(result = sampleModule, downloadStatus = DownloadStatus.Loading),
        ModuleResultState(result = sampleModule, downloadStatus = DownloadStatus.Progress(66f)),
        ModuleResultState(softError = "Could not fetch module."),
    )
}

@Preview
@Composable
private fun Preview(
    @PreviewParameter(DownloadModulePreviewParameter::class) state: ModuleResultState
) {
    AppTheme {
        DownloadModuleContent(
            state = state,
            onBack = {},
            onShowDialog = {},
            onDownloadModule = {},
            onRandomModule = {},
            onPlay = {},
        )
    }
}
