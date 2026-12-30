@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package com.lossydragon.modplayer.ui.screens.player

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.lossydragon.modplayer.data.CatalogueFilter
import com.lossydragon.modplayer.model.Module
import com.lossydragon.modplayer.model.ModuleResult
import com.lossydragon.modplayer.model.discoveryArtist
import com.lossydragon.modplayer.model.discoveryKey
import com.lossydragon.modplayer.player.ModuleFileFingerprint
import com.lossydragon.modplayer.player.PlayerUiState
import com.lossydragon.modplayer.player.PlayerViewModel
import com.lossydragon.modplayer.player.TrackBookmark
import com.lossydragon.modplayer.ui.activityViewModel
import com.lossydragon.modplayer.ui.components.rememberAppPreferences
import com.lossydragon.modplayer.ui.screens.downloads.DiscoveryStation
import com.lossydragon.modplayer.ui.screens.downloads.DownloadsViewModel
import com.lossydragon.modplayer.ui.screens.downloads.components.ModuleDetailLayout
import com.lossydragon.modplayer.util.formatMs
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
internal fun PlaybackToolsDialog(state: PlayerUiState, vm: PlayerViewModel, onDismiss: () -> Unit) {
    val file = state.currentModule ?: return
    val prefs = rememberAppPreferences()
    val bookmarks by prefs.bookmarksFlow().collectAsStateWithLifecycle(emptyList())
    val range by vm.rangeLoop.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    var message by remember { mutableStateOf("") }
    var audioStudio by remember { mutableStateOf(false) }
    var timingStudio by remember { mutableStateOf(false) }
    var appearance by remember { mutableStateOf(false) }
    var analysis by remember { mutableStateOf(false) }
    if (analysis) {
        TrackAnalysisDialog(file, vm) { analysis = false }
        return
    }
    if (appearance) {
        TrackAppearanceDialog(file, vm) { appearance = false }
        return
    }
    if (timingStudio) {
        PlaybackTimingDialog(vm, file.filePath) { timingStudio = false }
        return
    }
    if (audioStudio) {
        AudioStudioDialog(file.fileExtension) { audioStudio = false }
        return
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Playback tools") },
        text = {
            Column(
                Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                FilledTonalButton(
                    onClick = { audioStudio = true },
                    modifier = Modifier.fillMaxWidth()
                ) { Text("Parametric EQ") }
                FilledTonalButton(
                    onClick = { timingStudio = true },
                    modifier = Modifier.fillMaxWidth()
                ) { Text("Speed & pitch") }
                FilledTonalButton(
                    onClick = { appearance = true },
                    modifier = Modifier.fillMaxWidth()
                ) { Text("Cover & notes") }
                FilledTonalButton(
                    onClick = { analysis = true },
                    modifier = Modifier.fillMaxWidth()
                ) { Text("Analysis & comparison") }
                HorizontalDivider()
                Text("A/B loop", style = MaterialTheme.typography.titleMedium)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilledTonalButton(onClick = {
                        vm.markLoopStart()
                        message = ""
                    }, modifier = Modifier.weight(1f)) {
                        Text("A: ${range.startMs?.formatMs() ?: "Set"}")
                    }
                    FilledTonalButton(onClick = {
                        message =
                            if (vm.markLoopEnd()) "" else "Set B at least 250 ms after A."
                    }, enabled = range.startMs != null, modifier = Modifier.weight(1f)) {
                        Text("B: ${range.endMs?.formatMs() ?: "Set"}")
                    }
                }
                TextButton(onClick = {
                    vm.clearLoopRange()
                    message = ""
                }) { Text("Clear loop") }
                if (message.isNotBlank()) Text(message, color = MaterialTheme.colorScheme.error)
                HorizontalDivider()
                Text("Bookmarks", style = MaterialTheme.typography.titleMedium)
                FilledTonalButton(onClick = {
                    val bookmark =
                        TrackBookmark(
                            file.filePath,
                            state.currentSequence,
                            vm.bookmarkPosition(),
                            file.name
                        )
                    scope.launch { prefs.saveBookmark(bookmark) }
                }) { Text("Bookmark current position") }
                bookmarks.filter {
                    it.path == file.filePath && it.sequence == state.currentSequence
                }
                    .sortedBy { it.positionMs }.forEach { bookmark ->
                        ListItem(
                            headlineContent = { Text(bookmark.positionMs.formatMs()) },
                            modifier = Modifier.clickable {
                                vm.seek(bookmark.positionMs)
                                onDismiss()
                            },
                            trailingContent = {
                                IconButton(
                                    onClick = { scope.launch { prefs.removeBookmark(bookmark) } }
                                ) {
                                    Icon(Icons.Default.Delete, "Delete bookmark")
                                }
                            }
                        )
                    }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Done") } }
    )
}

@Composable
internal fun CurrentTrackDetails(state: PlayerUiState, onDismiss: () -> Unit) {
    val file = state.currentModule ?: return
    val vm = activityViewModel<DownloadsViewModel>()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val vars = state.modVars
    val local = remember(file, vars) {
        Module(
            catalogue = "Local", filename = file.filename, songtitle = file.name,
            format = file.fileExtension.uppercase(),
            bytes = file.fileSize.coerceIn(
                0,
                Int.MAX_VALUE.toLong()
            ).toInt(),
            channels = vars.chn, comment = vars.miComment,
            instruments = vars.instruments.joinToString(
                "\n"
            ),
            durationMs = vars.sequenceDuration(state.currentSequence), instrumentCount = vars.ins
        )
    }
    var fingerprint by remember(file.filePath) { mutableStateOf<Pair<String, String>?>(null) }
    var linkedKey by remember(file.filePath) { mutableStateOf<String?>(null) }
    var selected by remember(file.filePath) { mutableStateOf<Module?>(null) }
    var matches by remember(file.filePath) { mutableStateOf<List<Module>?>(null) }
    var heading by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    LaunchedEffect(file.filePath) {
        fingerprint = withContext(Dispatchers.IO) {
            runCatching {
                context.contentResolver.openInputStream(file.uri)?.use(ModuleFileFingerprint::read)
            }.getOrNull()
        }
        val linked =
            vm.currentMetadata(file.filePath)
                ?: fingerprint?.let { vm.metadataByFingerprint(it.first, it.second) }
        if (linked != null) {
            linkedKey = linked.discoveryKey
            selected = linked
            selected = vm.completeMetadata(linked).let { full ->
                full.copy(
                    channels = vars.chn.takeIf { it > 0 } ?: full.channels,
                    comment = full.comment.ifBlank { vars.miComment },
                    instruments = full.instruments.ifBlank { vars.instruments.joinToString("\n") }
                )
            }
        }
    }
    val module = selected ?: local
    val isCurrent = module == local || module.discoveryKey == linkedKey
    val favorites by vm.favorites.collectAsStateWithLifecycle()
    val artists by vm.favoriteArtists.collectAsStateWithLifecycle()
    fun browse(title: String, loader: suspend () -> List<Module>) {
        heading = title
        matches = null
        error = ""
        busy = true
        scope.launch {
            try {
                matches = loader()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                error = e.message ?: "Catalogue unavailable"
                matches = emptyList()
            } finally {
                busy = false
            }
        }
    }
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Scaffold(
            topBar = {
                TopAppBar(
                    title = { Text(if (busy || matches != null) heading else "Track details") },
                    navigationIcon = {
                        IconButton(onClick = {
                            if (!busy && matches != null) matches = null else onDismiss()
                        }) { Icon(Icons.Default.Close, "Close") }
                    },
                    actions = {
                        if (module.downloadRoot != "Local") {
                            IconButton(onClick = { vm.toggleFavorite(module) }) {
                                Icon(
                                    if (favorites.any { it.discoveryKey == module.discoveryKey }) {
                                        Icons.Default.Favorite
                                    } else {
                                        Icons.Default.FavoriteBorder
                                    },
                                    "Favorite"
                                )
                            }
                        }
                    }
                )
            }
        ) { padding ->
            Column(Modifier.fillMaxSize().padding(padding).padding(horizontal = 12.dp)) {
                if (busy) {
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                } else if (matches != null) {
                    val list = matches.orEmpty()
                    if (list.isEmpty()) {
                        Text(
                            error.ifBlank { "No matching catalogue entries found." }
                        )
                    }
                    LazyColumn {
                        items(list) { item ->
                            ListItem(
                                headlineContent = {
                                    Text(item.songtitle.ifBlank { item.filename })
                                },
                                supportingContent = {
                                    Text(
                                        listOf(item.artist, item.downloadRoot, item.date).filter {
                                            it.isNotBlank()
                                        }.joinToString(" · ")
                                    )
                                },
                                modifier = Modifier.clickable {
                                    selected = item
                                    matches = null
                                }
                            )
                        }
                    }
                } else {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        AssistChip(
                            onClick = {},
                            label = { Text(module.downloadRoot) },
                            enabled = false
                        )
                        TextButton(onClick = {
                            browse("Confirmed catalogue matches") {
                                vm.crossReferences(
                                    module,
                                    fingerprint?.first.orEmpty().takeIf { isCurrent }.orEmpty(),
                                    fingerprint?.second.orEmpty().takeIf { isCurrent }.orEmpty()
                                )
                            }
                        }) { Text("Find catalogue matches") }
                    }
                    if (isCurrent) {
                        val duration =
                            vars.sequenceDuration(state.currentSequence).toLong().formatMs()
                        Text(
                            "$duration · " +
                                "${vars.ins} instruments · ${vars.smp} samples",
                            style = MaterialTheme.typography.labelMedium
                        )
                    }
                    ModuleDetailLayout(
                        ModuleResult(module = module), Modifier.weight(1f),
                        isDownloaded =
                            module == local,
                        onMoreArtist = { item ->
                            item.discoveryArtist()?.let { artist ->
                                browse("Artist timeline") { vm.artistTimeline(artist) }
                            }
                        },
                        onArtistRadio = { item ->
                            vm.startRadio(
                                DiscoveryStation.MIXED,
                                null,
                                CatalogueFilter(artist = item.artist),
                                onStarted = onDismiss,
                                onError = { error = it }
                            )
                        },
                        isFavoriteArtist = artists.any { it.key == module.discoveryArtist()?.key },
                        onFavoriteArtist = vm::toggleFavoriteArtist,
                        onSimilar = { item -> browse("Shared samples") { vm.localRelated(item) } },
                        onOnlineSimilar = { item ->
                            browse("Matching sample names") { vm.onlineRelated(item) }
                        },
                    )
                    if (error.isNotBlank()) Text(error, color = MaterialTheme.colorScheme.error)
                }
            }
        }
    }
}
