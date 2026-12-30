package com.lossydragon.modplayer.ui.screens.player

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.lossydragon.modplayer.db.entity.ModuleEntity
import com.lossydragon.modplayer.player.PlayerViewModel
import com.lossydragon.modplayer.player.TrackDecorations
import com.lossydragon.modplayer.ui.components.TrackerCover
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
internal fun TrackAppearanceDialog(file: ModuleEntity, vm: PlayerViewModel, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var notes by remember(file.filePath) {
        mutableStateOf(TrackDecorations.notes(context, file.filePath))
    }
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf("") }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            busy = true
            scope.launch {
                try {
                    withContext(Dispatchers.IO) {
                        TrackDecorations.setCover(context, file.filePath, uri)
                    }
                    vm.refreshArtwork(file.filePath)
                    message = ""
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    message = "Unable to read this image"
                } finally {
                    busy = false
                }
            }
        }
    }
    AlertDialog(
        onDismissRequest = { if (!busy) onDismiss() },
        title = { Text("Track cover & notes") },
        text = {
            Column(
                Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                TrackerCover(file.type, file.fileExtension, Modifier.size(128.dp), file.filePath)
                Button(enabled = !busy, onClick = { pick.launch(arrayOf("image/*")) }) {
                    Text("Choose cover")
                }
                OutlinedButton(enabled = !busy, onClick = {
                    TrackDecorations.clearCover(context, file.filePath)
                    vm.refreshArtwork(file.filePath)
                }) { Text("Restore default") }
                OutlinedTextField(
                    notes,
                    { notes = it.take(4096) },
                    label = { Text("Private notes") },
                    modifier = Modifier.fillMaxWidth(),
                    minLines = 2,
                    maxLines = 5
                )
                if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                if (message.isNotBlank()) Text(message)
            }
        },
        confirmButton = {
            TextButton(enabled = !busy, onClick = {
                TrackDecorations.saveNotes(context, file.filePath, notes)
                onDismiss()
            }) { Text("Done") }
        }
    )
}
