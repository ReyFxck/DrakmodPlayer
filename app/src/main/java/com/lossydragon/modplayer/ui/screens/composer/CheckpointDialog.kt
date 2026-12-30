package com.lossydragon.modplayer.ui.screens.composer

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.lossydragon.modplayer.composer.CheckpointInfo
import com.lossydragon.modplayer.composer.ComposerCheckpoints
import com.lossydragon.modplayer.composer.ComposerViewModel
import java.text.DateFormat
import java.util.Date
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
internal fun CheckpointDialog(vm: ComposerViewModel, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val store = remember(context) { ComposerCheckpoints(context) }
    val scope = rememberCoroutineScope()
    var snapshots by remember { mutableStateOf<List<CheckpointInfo>>(emptyList()) }
    var name by remember { mutableStateOf(vm.state.value.project.name) }
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf("") }
    LaunchedEffect(store) {
        snapshots = withContext(Dispatchers.IO) { store.list() }
    }
    AlertDialog(
        onDismissRequest = { if (!busy) onDismiss() },
        title = { Text("Project checkpoints") },
        text = {
            LazyColumn(
                Modifier.fillMaxWidth().heightIn(max = 380.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                item {
                    OutlinedTextField(
                        name,
                        { name = it.take(80) },
                        label = { Text("Checkpoint name") },
                        singleLine = true
                    )
                    Button(enabled = !busy, onClick = {
                        busy = true
                        val project = vm.state.value.project
                        scope.launch {
                            try {
                                snapshots = withContext(Dispatchers.IO) {
                                    store.save(name, project)
                                    store.list()
                                }
                                message = "Checkpoint saved"
                            } catch (e: CancellationException) {
                                throw e
                            } catch (_: Exception) {
                                message = "Cannot save checkpoint"
                            } finally {
                                busy = false
                            }
                        }
                    }) { Text("Save checkpoint") }
                    if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                    if (message.isNotBlank()) Text(message)
                }
                items(snapshots, key = { it.id }) { checkpoint ->
                    ListItem(
                        headlineContent = { Text(checkpoint.name) },
                        supportingContent = {
                            Text(DateFormat.getDateTimeInstance().format(Date(checkpoint.created)))
                        },
                        trailingContent = {
                            Row {
                                TextButton(enabled = !busy, onClick = {
                                    busy = true
                                    scope.launch {
                                        try {
                                            val recovered = withContext(Dispatchers.IO) {
                                                store.restore(checkpoint.id)
                                            }
                                            vm.edit { recovered }
                                            onDismiss()
                                        } catch (e: CancellationException) {
                                            throw e
                                        } catch (_: Exception) {
                                            message = "Cannot restore checkpoint"
                                        } finally {
                                            busy = false
                                        }
                                    }
                                }) { Text("Restore") }
                                TextButton(enabled = !busy, onClick = {
                                    scope.launch {
                                        snapshots = withContext(Dispatchers.IO) {
                                            store.delete(checkpoint.id)
                                            store.list()
                                        }
                                    }
                                }) { Text("Delete") }
                            }
                        }
                    )
                }
            }
        },
        confirmButton = { TextButton(enabled = !busy, onClick = onDismiss) { Text("Done") } }
    )
}
