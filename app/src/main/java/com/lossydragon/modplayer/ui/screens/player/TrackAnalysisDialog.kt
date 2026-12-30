package com.lossydragon.modplayer.ui.screens.player

import android.content.Context
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.lossydragon.modplayer.db.entity.ModuleEntity
import com.lossydragon.modplayer.player.ModuleProfiles
import com.lossydragon.modplayer.player.MusicalProfile
import com.lossydragon.modplayer.player.PlayerViewModel
import com.lossydragon.modplayer.player.TrackerTitle
import com.lossydragon.modplayer.ui.activityViewModel
import com.lossydragon.modplayer.ui.screens.downloads.DownloadsViewModel
import java.io.ByteArrayOutputStream
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private fun readModule(context: Context, uri: Uri): ByteArray =
    context.contentResolver.openInputStream(uri)?.use { input ->
        val output = ByteArrayOutputStream()
        val buffer = ByteArray(32 * 1024)
        while (true) {
            val read = input.read(buffer)
            if (read < 0) break
            require(output.size() + read <= 20 * 1024 * 1024) { "Module exceeds 20 MB" }
            output.write(buffer, 0, read)
        }
        output.toByteArray()
    } ?: error("Cannot open local module")

private data class SimilarTrack(val file: ModuleEntity, val score: Int, val shared: Int)

@Composable
internal fun TrackAnalysisDialog(file: ModuleEntity, vm: PlayerViewModel, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val downloads = activityViewModel<DownloadsViewModel>()
    val scope = rememberCoroutineScope()
    var profile by remember(file.filePath) { mutableStateOf<MusicalProfile?>(null) }
    var comparison by remember(file.filePath) { mutableStateOf<MusicalProfile?>(null) }
    var matches by remember(file.filePath) { mutableStateOf<List<SimilarTrack>>(emptyList()) }
    var busy by remember { mutableStateOf(true) }
    var progress by remember { mutableStateOf("") }
    var message by remember { mutableStateOf("") }
    var title by remember { mutableStateOf<TrackerTitle?>(null) }
    var editTitle by remember { mutableStateOf(false) }
    var newTitle by remember { mutableStateOf("") }
    val compare = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            busy = true
            scope.launch {
                try {
                    comparison = withContext(Dispatchers.IO) {
                        ModuleProfiles.analyse(readModule(context, uri))
                    }
                    message = ""
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    message = "Unsupported or unreadable comparison file"
                } finally {
                    busy = false
                }
            }
        }
    }
    val saveCopy = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/octet-stream")
    ) { uri ->
        val original = title
        if (uri != null && original != null) {
            busy = true
            scope.launch {
                try {
                    withContext(Dispatchers.IO) {
                        require(uri != file.uri) { "Choose a different destination" }
                        val bytes = readModule(context, file.uri)
                        val renamed = original.rename(bytes, newTitle)
                        val output = context.contentResolver.openOutputStream(uri, "wt")
                            ?: error("Cannot open destination")
                        output.use { it.write(renamed) }
                    }
                    editTitle = false
                    message = "Renamed copy saved"
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    message = e.message ?: "Save failed"
                } finally {
                    busy = false
                }
            }
        }
    }
    LaunchedEffect(file.filePath) {
        try {
            val result = withContext(Dispatchers.IO) {
                val bytes = readModule(context, file.uri)
                TrackerTitle.inspect(bytes) to ModuleProfiles.analyse(bytes)
            }
            title = result.first
            newTitle = result.first.title.filter { it.code in 32..126 }
            profile = result.second
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            message = "Analysis supports readable local MOD, XM, S3M and IT files."
        } finally {
            busy = false
        }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Track analysis") },
        text = {
            LazyColumn(
                Modifier.fillMaxWidth().heightIn(max = 430.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                item {
                    if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                    if (progress.isNotBlank()) Text(progress)
                    if (message.isNotBlank()) Text(message)
                    profile?.let { p ->
                        Text("${p.format} · ${p.channels} channel slots · ${p.patterns} patterns")
                        Text("${p.notes} notes · ${p.instruments} referenced instruments")
                        Text("${p.chordRows} rows with three or more distinct pitches")
                        if (p.truncated) Text("Limited to the first million pattern cells")
                        Text("Pitch-class distribution")
                        val names = listOf(
                            "C", "C#", "D", "D#", "E", "F", "F#", "G", "G#", "A", "A#", "B"
                        )
                        val maximum = (p.pitches.maxOrNull() ?: 0).coerceAtLeast(1)
                        p.pitches.forEachIndexed { index, count ->
                            Row {
                                Text(names[index], Modifier.width(34.dp))
                                LinearProgressIndicator(
                                    progress = { count.toFloat() / maximum },
                                    modifier = Modifier.weight(1f).padding(top = 8.dp)
                                )
                                Text(count.toString(), Modifier.padding(start = 8.dp))
                            }
                        }
                    }
                    OutlinedButton(enabled = profile != null && !busy, onClick = {
                        compare.launch(arrayOf("*/*"))
                    }) { Text("Compare another local module") }
                    val a = profile
                    val b = comparison
                    if (a != null && b != null) {
                        val common = a.patternHashes.zip(b.patternHashes).count {
                            it.first == it.second
                        }
                        Text("Structural similarity: ${a.similarity(b)}%")
                        Text("Matching pattern slots: $common")
                        Text("Exact shared samples: ${a.samples.intersect(b.samples).size}")
                        Text("Other module: ${b.format} · ${b.notes} notes")
                    }
                    Button(enabled = profile != null && !busy, onClick = {
                        val seed = profile ?: return@Button
                        busy = true
                        matches = emptyList()
                        scope.launch {
                            try {
                                val formats = setOf("mod", "xm", "s3m", "it")
                                val candidates = downloads.indexedFiles().filter {
                                    it.filePath != file.filePath &&
                                        it.fileExtension.lowercase() in formats
                                }.take(80)
                                val found = mutableListOf<SimilarTrack>()
                                for ((index, candidate) in candidates.withIndex()) {
                                    ensureActive()
                                    progress = "Analysing ${index + 1}/${candidates.size}"
                                    val other = withContext(Dispatchers.IO) {
                                        runCatching {
                                            val bytes = readModule(context, candidate.uri)
                                            ModuleProfiles.analyse(bytes)
                                        }.getOrNull()
                                    } ?: continue
                                    if (other.notes == 0) continue
                                    found.add(
                                        SimilarTrack(
                                            candidate,
                                            seed.similarity(other),
                                            seed.samples.intersect(other.samples).size
                                        )
                                    )
                                }
                                matches = found.sortedByDescending { it.score }.take(20)
                                message = "Compared ${found.size} readable local files"
                            } catch (e: CancellationException) {
                                throw e
                            } catch (_: Exception) {
                                message = "Library unavailable"
                            } finally {
                                busy = false
                                progress = ""
                            }
                        }
                    }) { Text("Find similar local tracks") }
                    OutlinedButton(enabled = title != null && !busy, onClick = {
                        editTitle = !editTitle
                    }) { Text("Edit module title (save copy)") }
                    if (editTitle) {
                        OutlinedTextField(
                            value = newTitle,
                            onValueChange = {
                                newTitle = it.filter { c -> c.code in 32..126 }
                                    .take(title?.length ?: 20)
                            },
                            label = { Text("Module title") },
                            singleLine = true
                        )
                        Button(enabled = !busy, onClick = {
                            val suffix = title?.format?.extension.orEmpty()
                            saveCopy.launch("renamed.$suffix")
                        }) { Text("Save copy") }
                    }
                }
                items(matches, key = { it.file.filePath }) { match ->
                    ListItem(
                        headlineContent = { Text(match.file.name) },
                        supportingContent = {
                            Text("${match.score}% structural · ${match.shared} shared samples")
                        },
                        trailingContent = {
                            TextButton(onClick = {
                                vm.play(match.file)
                                onDismiss()
                            }) { Text("Play") }
                        }
                    )
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Done") } }
    )
}
