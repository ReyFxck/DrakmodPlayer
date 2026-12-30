package com.lossydragon.modplayer.ui.screens.player

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.*
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.interaction.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.*
import androidx.compose.material.icons.*
import androidx.compose.material.icons.automirrored.filled.*
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.material3.SheetValue.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.*
import androidx.compose.ui.*
import androidx.compose.ui.graphics.vector.*
import androidx.compose.ui.platform.*
import androidx.compose.ui.res.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.*
import androidx.compose.ui.text.style.*
import androidx.compose.ui.tooling.preview.*
import androidx.compose.ui.unit.*
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.Player
import com.lossydragon.modplayer.R
import com.lossydragon.modplayer.player.AudioExportFormat
import com.lossydragon.modplayer.player.PlaybackStatus
import com.lossydragon.modplayer.player.PlayerUiState
import com.lossydragon.modplayer.player.PlayerView
import com.lossydragon.modplayer.player.PlayerViewModel
import com.lossydragon.modplayer.player.model.PatternData
import com.lossydragon.modplayer.ui.activityViewModel
import com.lossydragon.modplayer.ui.components.AppSnackbarHostState
import com.lossydragon.modplayer.ui.components.BackButton
import com.lossydragon.modplayer.ui.components.PlayerErrorEffect
import com.lossydragon.modplayer.ui.components.previewModules
import com.lossydragon.modplayer.ui.screens.player.components.ChipList
import com.lossydragon.modplayer.ui.screens.player.components.DurationsSheet
import com.lossydragon.modplayer.ui.screens.player.components.PatternInfoRow
import com.lossydragon.modplayer.ui.screens.player.components.PlaybackProgress
import com.lossydragon.modplayer.ui.screens.player.components.QueueSheet
import com.lossydragon.modplayer.ui.screens.player.components.TransportRow
import com.lossydragon.modplayer.ui.screens.player.components.views.ChannelMixerView
import com.lossydragon.modplayer.ui.screens.player.components.views.ChannelView
import com.lossydragon.modplayer.ui.screens.player.components.views.DebugView
import com.lossydragon.modplayer.ui.screens.player.components.views.NoteDotsView
import com.lossydragon.modplayer.ui.screens.player.components.views.NoteSpaceView
import com.lossydragon.modplayer.ui.screens.player.components.views.PatternInspectionView
import com.lossydragon.modplayer.ui.screens.player.components.views.PatternView
import com.lossydragon.modplayer.ui.screens.player.components.views.PianoRollView
import com.lossydragon.modplayer.ui.screens.player.components.views.SongMapView
import com.lossydragon.modplayer.ui.screens.player.components.views.SpectrumView
import com.lossydragon.modplayer.ui.theme.AppTheme
import com.lossydragon.renderer.model.AudioStats
import com.lossydragon.renderer.model.FrameInfo
import com.lossydragon.renderer.model.ModVars
import com.lossydragon.renderer.model.Sequence
import kotlin.time.Duration.Companion.seconds
import kotlinx.collections.immutable.toPersistentList
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private sealed class PlayerAction {
    data class OnExportAudio(val format: AudioExportFormat) : PlayerAction()
    data class OnDurationClick(val int: Int) : PlayerAction()
    data class OnDurationSheet(val open: Boolean) : PlayerAction()
    data class OnQueueClick(val int: Int) : PlayerAction()
    data class OnQueueSheet(val open: Boolean) : PlayerAction()
    data class OnSeek(val seek: Long) : PlayerAction()
    data object OnAllSequences : PlayerAction()
    data object OnAudioInfo : PlayerAction()
    data object OnBack : PlayerAction()
    data object OnInstruments : PlayerAction()
    data object OnLoop : PlayerAction()
    data object OnTrackDetails : PlayerAction()
    data object OnTools : PlayerAction()
    data object OnModInfo : PlayerAction()
    data object OnNext : PlayerAction()
    data object OnPlayPause : PlayerAction()
    data class OnPlayerView(val view: PlayerView) : PlayerAction()
    data object OnPrevious : PlayerAction()
    data object OnShuffle : PlayerAction()
    data object OnSongMessage : PlayerAction()
    data object OnStop : PlayerAction()
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PlayerScreen(
    modifier: Modifier = Modifier,
    snackbarHostState: SnackbarHostState = AppSnackbarHostState,
    onBack: () -> Unit
) {
    val scope = rememberCoroutineScope()
    val resource = LocalResources.current

    val viewModel = activityViewModel<PlayerViewModel>()
    val state by viewModel.state.collectAsStateWithLifecycle()
    val exportState by viewModel.audioExport.collectAsStateWithLifecycle()
    val focusedChannel by viewModel.focusedChannel.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val view = LocalView.current
    DisposableEffect(view) {
        val previous = view.keepScreenOn
        view.keepScreenOn = true
        onDispose { view.keepScreenOn = previous }
    }
    var pendingExportPath by rememberSaveable { mutableStateOf<String?>(null) }
    var pendingChannelCount by rememberSaveable { mutableIntStateOf(0) }
    val wavLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("audio/wav"),
    ) { uri ->
        val path = pendingExportPath
        pendingExportPath = null
        if (uri != null &&
            path != null
        ) {
            viewModel.exportAudio(context, path, uri, AudioExportFormat.WAV)
        }
    }
    val flacLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("audio/flac"),
    ) { uri ->
        val path = pendingExportPath
        pendingExportPath = null
        if (uri != null &&
            path != null
        ) {
            viewModel.exportAudio(context, path, uri, AudioExportFormat.FLAC)
        }
    }
    val stemsLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/zip"),
    ) { uri ->
        val path = pendingExportPath
        val channels = pendingChannelCount
        pendingExportPath = null
        pendingChannelCount = 0
        if (uri != null && path != null && channels > 0) {
            viewModel.exportAudio(context, path, uri, AudioExportFormat.STEMS, channels)
        }
    }
    LaunchedEffect(exportState.result) {
        exportState.result?.let { success ->
            snackbarHostState.showSnackbar(
                resource.getString(
                    if (success) R.string.player_export_done else R.string.player_export_failed
                ),
            )
            viewModel.clearAudioExportMessage()
        }
    }
    val queueSheetState = rememberBottomSheetState(
        initialValue = Hidden,
        enabledValues = setOf(Hidden, Expanded)
    )
    val durationsSheetState = rememberBottomSheetState(
        initialValue = Hidden,
        enabledValues = setOf(Hidden, Expanded)
    )

    // The booleans are the single source of truth; ModalBottomSheet animates in on its own.
    var showQueue by remember { mutableStateOf(false) }
    var showDurations by remember { mutableStateOf(false) }
    var hasLoadedOnce by remember { mutableStateOf(false) }
    var showAudioInfo by remember { mutableStateOf(false) }
    var audioStats by remember { mutableStateOf<AudioStats?>(null) }
    var showInstruments by remember { mutableStateOf(false) }
    var showModInfo by remember { mutableStateOf(false) }
    var showDetails by rememberSaveable { mutableStateOf(false) }
    var showTools by rememberSaveable { mutableStateOf(false) }
    if (showDetails && state.currentModule != null) {
        key(state.currentModule?.filePath) {
            CurrentTrackDetails(state, onDismiss = { showDetails = false })
        }
    }
    if (showTools && state.currentModule != null) {
        PlaybackToolsDialog(state, viewModel, onDismiss = { showTools = false })
    }
    val observedPositions by viewModel.observedOrderPositions.collectAsStateWithLifecycle()
    var showCommentInfo by remember { mutableStateOf(false) }

    var presentation by rememberSaveable { mutableStateOf(false) }
    BackHandler(enabled = presentation) { presentation = false }
    val hideNavigation = state.currentModule != null && state.status == PlaybackStatus.PLAYING &&
        !showQueue && !showDurations && !showAudioInfo && !showInstruments &&
        !showModInfo && !showCommentInfo && !showDetails && !showTools
    PlayerNavigationBars(
        immersive = presentation,
        enabled = presentation || hideNavigation,
    )

    // Only the pattern index is needed here; deriving it keeps the 50 Hz flow out of this scope.
    val frame = viewModel.frameInfo.collectAsStateWithLifecycle()
    val patternIndex by remember(frame) { derivedStateOf { frame.value.pattern } }

    // Pattern data is fetched over JNI (one call per row) and cached in the engine. Resolve it
    // off the composition path so a cache miss never blocks a frame; keyed on the module too,
    // since the same pattern index means something else after a queue change.
    val channels = state.modVars.chn
    val modulePath = state.currentModule?.filePath
    val patternLoading = state.status == PlaybackStatus.LOADING
    val snapshot by produceState<Pair<String?, PatternData>>(
        null to PatternData(),
        patternIndex,
        channels,
        modulePath,
        patternLoading,
    ) {
        if (patternLoading || patternIndex < 0 || channels == 0 || modulePath == null) {
            value = modulePath to PatternData()
        } else {
            // Keep the last valid pattern of this song during a short decoder transition,
            // but never display the pattern cached for a different song.
            repeat(8) {
                val data = withContext(Dispatchers.Default) {
                    viewModel.getPatternData(patternIndex)
                }
                if (data.numRows > 0) {
                    value = modulePath to data
                    return@produceState
                }
                delay(25)
            }
        }
    }
    val patternData = if (snapshot.first == modulePath) snapshot.second else PatternData()

    LaunchedEffect(state.currentModule) {
        if (state.currentModule != null) hasLoadedOnce = true
        if (hasLoadedOnce && state.currentModule == null) onBack()
    }

    PlayerErrorEffect(state.errorMessage, snackbarHostState)

    LaunchedEffect(showAudioInfo) {
        while (isActive && showAudioInfo) {
            audioStats = viewModel.getAudioStats()
            delay(3.seconds)
        }
    }

    fun closeSheet(sheet: SheetState, onHidden: () -> Unit) {
        scope.launch { sheet.hide() }.invokeOnCompletion { onHidden() }
    }

    if (showModInfo) {
        PlayerAlertDialog(
            onDismissRequest = { showModInfo = false },
            icon = Icons.Default.MusicNote,
            title = stringResource(R.string.dialog_title_mod_info),
            content = {
                Text(
                    text = stringResource(
                        R.string.player_module_info,
                        state.modVars.chn,
                        state.modVars.ins,
                        state.modVars.pat,
                        state.modVars.smp,
                        state.modVars.miNumSequences,
                    )
                )
            },
        )
    }

    if (showAudioInfo) {
        PlayerAlertDialog(
            onDismissRequest = { showAudioInfo = false },
            icon = Icons.Default.Info,
            title = stringResource(R.string.dialog_title_audio_info),
            content = { audioStats?.let { Text(text = it.asText()) } },
        )
    }

    if (showInstruments && state.instruments.isNotEmpty()) {
        PlayerAlertDialog(
            onDismissRequest = { showInstruments = false },
            icon = Icons.AutoMirrored.Filled.List,
            title = stringResource(R.string.dialog_title_song_instruments),
            content = {
                val listState = rememberLazyListState()
                LazyColumn(
                    state = listState,
                    content = {
                        items(
                            items = state.instruments,
                            itemContent = { Text(text = it) }
                        )
                    }
                )
            },
        )
    }

    if (showCommentInfo) {
        PlayerAlertDialog(
            onDismissRequest = { showCommentInfo = false },
            icon = Icons.AutoMirrored.Filled.Message,
            title = stringResource(R.string.dialog_title_song_message),
            content = {
                val scrollState = rememberScrollState()
                Column(
                    modifier = Modifier.verticalScroll(scrollState),
                    content = { Text(text = state.modVars.miComment) }
                )
            },
        )
    }

    PlayerScreenContent(
        presentation = presentation,
        onPresentation = { presentation = it },
        focusedChannel = focusedChannel,
        onFocus = { channel ->
            state.currentModule?.filePath?.let {
                viewModel.focusChannel(it, channel, state.modVars.chn)
            }
        },
        modifier = modifier,
        snackBarHostState = snackbarHostState,
        state = state,
        frameInfo = viewModel.frameInfo,
        patternData = patternData,
        queueSheetState = queueSheetState,
        durationsSheetState = durationsSheetState,
        showQueue = showQueue,
        showDurations = showDurations,
        exportingAudio = exportState.busy,
        observedPositions = observedPositions,
        loadPattern = { index ->
            withContext(Dispatchers.Default) { viewModel.getPatternData(index) }
        },
        onAction = { action ->
            when (action) {
                is PlayerAction.OnExportAudio -> {
                    val module = state.currentModule
                    if (module != null && !exportState.busy) {
                        pendingExportPath = module.filePath
                        val name = module.filename.substringBeforeLast('.').ifBlank { "Track" }
                        when (action.format) {
                            AudioExportFormat.WAV -> wavLauncher.launch("$name.wav")

                            AudioExportFormat.FLAC -> flacLauncher.launch("$name.flac")

                            AudioExportFormat.STEMS -> {
                                pendingChannelCount = state.modVars.chn
                                stemsLauncher.launch("$name-stems.zip")
                            }
                        }
                    }
                }

                PlayerAction.OnBack -> onBack()

                PlayerAction.OnPlayPause -> viewModel.togglePlayPause()

                PlayerAction.OnStop -> viewModel.stop()

                PlayerAction.OnPrevious -> viewModel.previous()

                PlayerAction.OnNext -> viewModel.next()

                PlayerAction.OnShuffle -> viewModel.toggleShuffle()

                PlayerAction.OnLoop -> viewModel.toggleLoop()

                PlayerAction.OnAllSequences -> viewModel.toggleAllSequences()

                PlayerAction.OnInstruments -> {
                    if (state.instruments.isEmpty()) {
                        scope.launch {
                            val text = resource.getString(R.string.snack_no_instruments)
                            snackbarHostState.showSnackbar(message = text)
                        }
                    } else {
                        showInstruments = true
                    }
                }

                PlayerAction.OnTrackDetails -> showDetails = true

                PlayerAction.OnTools -> showTools = true

                PlayerAction.OnModInfo -> showModInfo = true

                PlayerAction.OnAudioInfo -> showAudioInfo = true

                PlayerAction.OnSongMessage -> {
                    if (state.modVars.miComment.isEmpty()) {
                        scope.launch {
                            val text = resource.getString(R.string.snack_no_song_message)
                            snackbarHostState.showSnackbar(message = text)
                        }
                    } else {
                        showCommentInfo = true
                    }
                }

                is PlayerAction.OnPlayerView -> viewModel.selectPlayerView(action.view)

                is PlayerAction.OnSeek -> viewModel.seek(action.seek)

                is PlayerAction.OnQueueClick -> viewModel.playAtIndex(action.int)

                is PlayerAction.OnQueueSheet -> {
                    if (action.open) {
                        showQueue = true
                    } else {
                        closeSheet(queueSheetState) { showQueue = false }
                    }
                }

                is PlayerAction.OnDurationClick -> {
                    viewModel.setSequence(action.int)
                    closeSheet(durationsSheetState) { showDurations = false }
                }

                is PlayerAction.OnDurationSheet -> {
                    if (action.open) {
                        showDurations = true
                    } else {
                        closeSheet(durationsSheetState) { showDurations = false }
                    }
                }
            }
        }
    )
}

@Composable
private fun AudioStats.asText(): String = stringResource(
    R.string.audio_stats_text,
    audioApi,
    sharingMode,
    perfMode,
    audioFormat,
    sampleRate,
    framesPerBurst,
    bufferSize,
    bufferCapacity,
    xrunCount,
    underrunCount,
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PlayerScreenContent(
    snackBarHostState: SnackbarHostState,
    state: PlayerUiState,
    frameInfo: StateFlow<FrameInfo>,
    patternData: PatternData,
    queueSheetState: SheetState,
    durationsSheetState: SheetState,
    showQueue: Boolean,
    showDurations: Boolean,
    modifier: Modifier = Modifier,
    exportingAudio: Boolean = false,
    presentation: Boolean = false,
    onPresentation: (Boolean) -> Unit = {},
    focusedChannel: Int = -1,
    onFocus: (Int) -> Unit = {},
    observedPositions: Map<Int, Long> = emptyMap(),
    loadPattern: suspend (Int) -> PatternData = { PatternData() },
    onAction: (PlayerAction) -> Unit
) {
    if (state.currentModule == null) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background)
        )
        return
    }

    // Not delegated: read only inside PatternView's draw lambda, and only redrawn per row.
    val frame = frameInfo.collectAsStateWithLifecycle()
    // Retain the last matching row until the new pattern is available.
    val row = remember(patternData.patternIndex, patternData.numRows) {
        mutableIntStateOf(
            if (frame.value.pattern == patternData.patternIndex) {
                frame.value.row.coerceIn(0, (patternData.numRows - 1).coerceAtLeast(0))
            } else {
                0
            }
        )
    }
    LaunchedEffect(frame, patternData.patternIndex, patternData.numRows) {
        snapshotFlow { frame.value }.collect { fi ->
            if (fi.pattern == patternData.patternIndex) {
                row.intValue = fi.row.coerceIn(0, (patternData.numRows - 1).coerceAtLeast(0))
            }
        }
    }

    var controlsCollapsed by rememberSaveable { mutableStateOf(false) }
    var fitChannels by rememberSaveable { mutableStateOf(false) }
    var fitDetails by rememberSaveable { mutableStateOf(true) }
    val configuration = LocalConfiguration.current
    val landscape = configuration.screenWidthDp > configuration.screenHeightDp
    var controlsDrag by remember { mutableFloatStateOf(0f) }
    val dragThreshold = with(LocalDensity.current) { 20.dp.toPx() }

    Scaffold(
        modifier = modifier,
        snackbarHost = { SnackbarHost(hostState = snackBarHostState) },
        topBar = topBar@{
            if (presentation) return@topBar
            CenterAlignedTopAppBar(
                title = {
                    Column(
                        verticalArrangement = Arrangement.Top,
                        horizontalAlignment = Alignment.CenterHorizontally,
                        content = {
                            Text(
                                text = state.modVars.modName.ifBlank {
                                    state.currentModule.name
                                },
                                style = MaterialTheme.typography.headlineSmall.copy(
                                    fontWeight = FontWeight.Bold,
                                ),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )

                            Text(
                                text = state.modVars.modType,
                                style = MaterialTheme.typography.labelLarge.copy(
                                    fontWeight = FontWeight.Bold,
                                ),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    )
                },
                navigationIcon = { BackButton(onBack = { onAction(PlayerAction.OnBack) }) },
                actions = {
                    if (landscape && state.playerView == PlayerView.PATTERN &&
                        patternData.numChannels > 0
                    ) {
                        val description = stringResource(
                            if (fitChannels) {
                                R.string.desc_full_pattern
                            } else {
                                R.string.desc_fit_channels
                            },
                        )
                        FilterChip(
                            selected = fitChannels,
                            onClick = { fitChannels = !fitChannels },
                            label = { Text("${patternData.numChannels} CH") },
                            modifier = Modifier.semantics { contentDescription = description },
                        )
                        if (fitChannels) {
                            val detailsDescription = stringResource(
                                if (fitDetails) {
                                    R.string.desc_fit_notes
                                } else {
                                    R.string.desc_fit_details
                                },
                            )
                            FilterChip(
                                selected = fitDetails,
                                onClick = { fitDetails = !fitDetails },
                                label = { Text("INS/FX") },
                                modifier = Modifier.semantics {
                                    contentDescription =
                                        detailsDescription
                                },
                            )
                        }
                    }
                    IconButton(onClick = { onAction(PlayerAction.OnTrackDetails) }) {
                        Icon(Icons.Default.Info, "Track details")
                    }
                    Box {
                        var showViews by remember { mutableStateOf(false) }
                        IconButton(onClick = { showViews = true }) {
                            Icon(
                                Icons.Default.ViewCarousel,
                                stringResource(R.string.desc_player_view)
                            )
                        }
                        DropdownMenu(expanded = showViews, onDismissRequest = {
                            showViews = false
                        }) {
                            DropdownMenuItem(text = { Text("Playback tools") }, onClick = {
                                showViews = false
                                onAction(PlayerAction.OnTools)
                            })
                            DropdownMenuItem(
                                text = { Text("Presentation mode") },
                                onClick = {
                                    showViews = false
                                    onPresentation(true)
                                }
                            )
                            HorizontalDivider()
                            PlayerView.entries.forEach { view ->
                                val label = when (view) {
                                    PlayerView.PATTERN -> R.string.player_view_patterns
                                    PlayerView.CHANNELS -> R.string.player_view_channels
                                    PlayerView.DEBUG -> R.string.player_view_debug
                                    PlayerView.SPECTRUM -> R.string.discovery_spectrum
                                    PlayerView.MIXER -> R.string.player_channel_mixer
                                    PlayerView.INSPECTOR -> R.string.player_pattern_inspector
                                    PlayerView.DOTS -> R.string.player_note_dots
                                    PlayerView.PIANO_ROLL -> R.string.player_piano_roll
                                    PlayerView.SONG_MAP -> R.string.player_song_map
                                    PlayerView.NOTE_SPACE -> R.string.player_note_space
                                }
                                DropdownMenuItem(
                                    text = { Text(stringResource(label)) },
                                    trailingIcon = if (view == state.playerView) {
                                        { Icon(Icons.Default.Check, null) }
                                    } else {
                                        null
                                    },
                                    onClick = {
                                        showViews = false
                                        onAction(PlayerAction.OnPlayerView(view))
                                    },
                                )
                            }
                        }
                    }
                }
            )
        },
        bottomBar = bottomBar@{
            if (presentation) return@bottomBar
            // Height-less BottomAppBar
            Surface(
                color = BottomAppBarDefaults.containerColor,
                tonalElevation = BottomAppBarDefaults.ContainerElevation,
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .windowInsetsPadding(BottomAppBarDefaults.windowInsets)
                        .padding(bottom = 8.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    // The centered handle is both a tap target and a vertical drag target.
                    val handleDescription = stringResource(
                        if (controlsCollapsed) {
                            R.string.desc_expand_player_controls
                        } else {
                            R.string.desc_collapse_player_controls
                        },
                    )
                    val handleInteraction = remember { MutableInteractionSource() }
                    val handlePressed by handleInteraction.collectIsPressedAsState()
                    val handleDragging by handleInteraction.collectIsDraggedAsState()
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(32.dp)
                            .semantics { contentDescription = handleDescription }
                            .clickable(
                                interactionSource = handleInteraction,
                                indication = null,
                                role = Role.Button,
                            ) {
                                controlsCollapsed = !controlsCollapsed
                            }
                            .draggable(
                                state = rememberDraggableState { delta -> controlsDrag += delta },
                                orientation = Orientation.Vertical,
                                interactionSource = handleInteraction,
                                onDragStarted = { controlsDrag = 0f },
                                onDragStopped = {
                                    if (controlsDrag >= dragThreshold) controlsCollapsed = true
                                    if (controlsDrag <= -dragThreshold) controlsCollapsed = false
                                    controlsDrag = 0f
                                },
                            ),
                        contentAlignment = Alignment.Center,
                    ) {
                        Box(
                            modifier = Modifier
                                .size(width = 64.dp, height = 4.dp)
                                .background(
                                    if (handlePressed || handleDragging) {
                                        MaterialTheme.colorScheme.primary
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    },
                                    RoundedCornerShape(50),
                                ),
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        PatternInfoRow(frameInfo = frameInfo, modifier = Modifier.weight(1f))
                        if (controlsCollapsed) {
                            val playing = state.status == PlaybackStatus.PLAYING
                            IconButton(onClick = { onAction(PlayerAction.OnPlayPause) }) {
                                Icon(
                                    imageVector = if (playing) {
                                        Icons.Default.Pause
                                    } else {
                                        Icons.Default.PlayArrow
                                    },
                                    contentDescription = stringResource(
                                        if (playing) R.string.desc_pause else R.string.play
                                    ),
                                )
                            }
                        }
                    }
                    AnimatedVisibility(
                        visible = !controlsCollapsed,
                        enter = expandVertically(expandFrom = Alignment.Bottom) + fadeIn(),
                        exit = shrinkVertically(shrinkTowards = Alignment.Bottom) + fadeOut(),
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            PlaybackProgress(
                                frameInfo = frameInfo,
                                onSeek = { onAction(PlayerAction.OnSeek(it)) },
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                            ChipList(
                                isShuffle = state.isShuffle,
                                repeatMode = state.repeatMode,
                                isSubSongs = state.playAllSequences,
                                onShuffle = { onAction(PlayerAction.OnShuffle) },
                                onLoop = { onAction(PlayerAction.OnLoop) },
                                onModInfo = { onAction(PlayerAction.OnModInfo) },
                                onShowSongMessage = { onAction(PlayerAction.OnSongMessage) },
                                onShowSongInstruments = { onAction(PlayerAction.OnInstruments) },
                                onPlaySubSongs = { onAction(PlayerAction.OnAllSequences) },
                                onShowDurations = { onAction(PlayerAction.OnDurationSheet(true)) },
                                onAudioInfo = { onAction(PlayerAction.OnAudioInfo) }
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                            TransportRow(
                                status = state.status,
                                hasNext = state.hasNext,
                                hasPrev = state.hasPrevious,
                                onStop = { onAction(PlayerAction.OnStop) },
                                onPrev = { onAction(PlayerAction.OnPrevious) },
                                onPlayPause = { onAction(PlayerAction.OnPlayPause) },
                                onNext = { onAction(PlayerAction.OnNext) },
                                onQueueSheet = { onAction(PlayerAction.OnQueueSheet(true)) }
                            )
                            Spacer(modifier = Modifier.height(12.dp))
                        }
                    }
                }
            }
        },
        content = { contentPadding ->
            val isPlaying = state.status == PlaybackStatus.PLAYING &&
                !queueSheetState.isVisible && !durationsSheetState.isVisible

            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(contentPadding)
            ) {
                when (state.playerView) {
                    PlayerView.PATTERN -> PatternView(
                        modifier = Modifier.fillMaxSize(),
                        module = state.currentModule,
                        pattern = patternData,
                        currentRow = { row.value },
                        showRowNumbers = state.showRowNumbers,
                        fitChannels = fitChannels,
                        fitDetails = fitDetails,
                    )

                    PlayerView.CHANNELS -> ChannelView(
                        modifier = Modifier.fillMaxSize(),
                        numChannels = state.modVars.chn.coerceIn(0, 64),
                        instrumentNames = state.instruments,
                        isPlaying = isPlaying,
                    )

                    PlayerView.SPECTRUM -> SpectrumView(
                        modifier = Modifier.fillMaxSize(),
                        isPlaying = isPlaying,
                        modulePath = state.currentModule.filePath,
                    )

                    PlayerView.MIXER -> ChannelMixerView(
                        modifier = Modifier.fillMaxSize(),
                        modulePath = state.currentModule.filePath,
                        channels = state.modVars.chn,
                        instruments = state.instruments,
                        ready = state.status in setOf(
                            PlaybackStatus.PLAYING,
                            PlaybackStatus.PAUSED
                        ),
                        isPlaying = isPlaying,
                        exportingAudio = exportingAudio,
                        focusedChannel = focusedChannel,
                        onFocus = onFocus,
                        onExport = { onAction(PlayerAction.OnExportAudio(it)) },
                    )

                    PlayerView.INSPECTOR -> PatternInspectionView(
                        modifier = Modifier.fillMaxSize(),
                        modulePath = state.currentModule.filePath,
                        patternCount = state.modVars.pat,
                        livePattern = patternData,
                        currentRow = { row.value },
                        loadPattern = loadPattern,
                    )

                    PlayerView.DOTS -> NoteDotsView(
                        modifier = Modifier.fillMaxSize(),
                        numChannels = state.modVars.chn.coerceIn(0, 64),
                        isPlaying = isPlaying,
                        pattern = patternData,
                        currentRow = { row.value },
                        modulePath = state.currentModule.filePath,
                    )

                    PlayerView.PIANO_ROLL -> PianoRollView(
                        patternData,
                        { row.value },
                        Modifier.fillMaxSize()
                    )

                    PlayerView.SONG_MAP -> SongMapView(
                        state.currentModule,
                        frameInfo,
                        observedPositions,
                        loadPattern,
                        { onAction(PlayerAction.OnSeek(it)) },
                        Modifier.fillMaxSize()
                    )

                    PlayerView.NOTE_SPACE -> NoteSpaceView(
                        patternData,
                        { row.value },
                        Modifier.fillMaxSize()
                    )

                    PlayerView.DEBUG -> DebugView(
                        modifier = Modifier.fillMaxSize(),
                        state = state,
                        frameInfo = frameInfo,
                        isPlaying = isPlaying,
                    )
                }
            }

            if (presentation) {
                Box(Modifier.fillMaxSize().padding(contentPadding)) {
                    FilledTonalIconButton(
                        modifier = Modifier.align(Alignment.TopEnd).padding(8.dp),
                        onClick = { onPresentation(false) }
                    ) { Icon(Icons.Default.FullscreenExit, "Exit presentation") }
                }
            }

            if (showDurations) {
                DurationsSheet(
                    sheetState = durationsSheetState,
                    seqData = state.sequences,
                    currentSequence = state.currentSequence,
                    onItemClick = { onAction(PlayerAction.OnDurationClick(it)) },
                    onDismiss = { onAction(PlayerAction.OnDurationSheet(false)) },
                )
            }

            if (showQueue) {
                QueueSheet(
                    sheetState = queueSheetState,
                    queue = state.queue,
                    currentIndex = state.currentQueueIndex,
                    onItemClick = { onAction(PlayerAction.OnQueueClick(it)) },
                    onDismiss = { onAction(PlayerAction.OnQueueSheet(false)) },
                )
            }
        }
    )
}

@Composable
private fun PlayerAlertDialog(
    onDismissRequest: () -> Unit,
    icon: ImageVector,
    title: String,
    content: @Composable (() -> Unit)
) {
    AlertDialog(
        onDismissRequest = onDismissRequest,
        icon = { Icon(imageVector = icon, contentDescription = null) },
        title = { Text(text = title) },
        text = content,
        confirmButton = {
            TextButton(
                onClick = onDismissRequest,
                content = { Text(text = stringResource(R.string.close)) }
            )
        }
    )
}

/***********
 * Preview *
 ***********/

private val previewQueue = previewModules

private val previewSequences = List(3) { Sequence(entryPoint = 0, duration = 237_000) }
    .toPersistentList()

private val previewPlayerState = PlayerUiState(
    status = PlaybackStatus.PLAYING,
    currentModule = previewQueue[1],
    queue = previewQueue,
    currentQueueIndex = 1,
    repeatMode = Player.REPEAT_MODE_ALL,
    currentSequence = 2,
    hasNext = true,
    hasPrevious = true,
    modVars = ModVars(
        name = "Beneath the Fallen Stars",
        type = "Impulse Tracker",
        seqData = previewSequences.toTypedArray(),
        instruments = Array(12) { "Instrument ${it + 1}" },
    ),
    instruments = List(12) { "Instrument ${it + 1}" }.toPersistentList(),
    sequences = previewSequences,
)

private val previewFrameInfo = FrameInfo(
    pos = 3,
    pattern = 5,
    row = 14,
    numRows = 64,
    speed = 6,
    bpm = 125,
    time = 47_000,
    totalTime = 237_000,
)

private class PlayerPreviewParameter :
    PreviewParameterProvider<Triple<PlayerUiState, Boolean, Boolean>> {
    override val values = sequenceOf(
        Triple(previewPlayerState, false, false),
        Triple(previewPlayerState, true, false), // queue sheet
        Triple(previewPlayerState, false, true), // durations sheet
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Preview
@Composable
private fun Preview(
    @PreviewParameter(PlayerPreviewParameter::class) params: Triple<PlayerUiState, Boolean, Boolean>
) {
    val (state, showQueue, showDurations) = params
    val queueSheetState = SheetState(
        enabledValues = setOf(Hidden, Expanded),
        initialValue = if (showQueue) Expanded else Hidden,
        positionalThreshold = { 1f },
        velocityThreshold = { 1f },
    )
    val durationsSheetState = SheetState(
        enabledValues = setOf(Hidden, Expanded),
        initialValue = if (showDurations) Expanded else Hidden,
        positionalThreshold = { 1f },
        velocityThreshold = { 1f },
    )
    AppTheme {
        PlayerScreenContent(
            state = state,
            frameInfo = MutableStateFlow(previewFrameInfo),
            snackBarHostState = SnackbarHostState(),
            patternData = PatternData(),
            queueSheetState = queueSheetState,
            durationsSheetState = durationsSheetState,
            showQueue = showQueue,
            showDurations = showDurations,
            onAction = {},
        )
    }
}
