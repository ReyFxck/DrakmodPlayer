package com.lossydragon.modplayer.ui.screens.composer

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.lossydragon.modplayer.R
import com.lossydragon.modplayer.composer.NativePattern
import com.lossydragon.modplayer.composer.NativePatternCell
import com.lossydragon.modplayer.composer.NativePatternFile
import com.lossydragon.modplayer.composer.TrackerFormat
import java.io.ByteArrayOutputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val MAX_NATIVE_BYTES = 64 * 1024 * 1024

private fun hex(value: Int?): String = value?.toString(16)?.uppercase()?.padStart(2, '0') ?: ""
private fun displayNote(format: TrackerFormat, note: Int?): String {
    if (note == null) return "---"
    val pitch = when (format) {
        TrackerFormat.XM -> if (note in
            1..96
        ) {
            note - 1
        } else {
            return if (note == 97) "OFF" else hex(note)
        }

        TrackerFormat.IT -> if (note in 0..119) note else return hex(note)

        TrackerFormat.S3M -> {
            val semitone = note and 15
            if (semitone >= 12 || note >= 160) return hex(note)
            (note shr 4) * 12 + semitone
        }

        else -> return hex(note)
    }
    val names = listOf("C-", "C#", "D-", "D#", "E-", "F-", "F#", "G-", "G#", "A-", "A#", "B-")
    return names[pitch % 12] + (pitch / 12).toString()
}

@Composable
internal fun NativePatternEditorDialog(uri: Uri, onDismiss: () -> Unit) {
    val resolver = LocalContext.current.contentResolver
    val scope = rememberCoroutineScope()
    var module by remember(uri) { mutableStateOf<NativePatternFile?>(null) }
    var error by remember(uri) { mutableStateOf<String?>(null) }
    var busy by remember(uri) { mutableStateOf(true) }
    var saved by remember(uri) { mutableStateOf(false) }
    var patternIndex by remember(uri) { mutableIntStateOf(0) }
    var channel by remember(uri) { mutableIntStateOf(0) }
    var editingRow by remember(uri) { mutableStateOf<Int?>(null) }
    val edits = remember(uri) { mutableStateMapOf<Int, NativePattern>() }
    LaunchedEffect(uri) {
        val result = withContext(Dispatchers.IO) {
            runCatching {
                val data = requireNotNull(resolver.openInputStream(uri)).use { input ->
                    val output = ByteArrayOutputStream()
                    val buffer = ByteArray(8192)
                    while (true) {
                        val count = input.read(buffer)
                        if (count < 0) break
                        require(output.size() + count <= MAX_NATIVE_BYTES) {
                            "Module exceeds 64 MiB"
                        }
                        output.write(buffer, 0, count)
                    }
                    output.toByteArray()
                }
                NativePatternFile.open(data)
            }
        }
        module = result.getOrNull()
        error =
            result.exceptionOrNull()?.message ?: if (module == null) "Unsupported file" else null
        busy = false
    }
    val save =
        rememberLauncherForActivityResult(
            ActivityResultContracts.CreateDocument("application/octet-stream")
        ) { dest ->
            if (dest != null && dest != uri) {
                val file = module
                if (file != null) {
                    busy = true
                    saved = false
                    val snapshot = edits.toMap()
                    scope.launch {
                        val result = withContext(Dispatchers.IO) {
                            runCatching {
                                val bytes = file.export(snapshot)
                                requireNotNull(resolver.openOutputStream(dest, "wt")).use {
                                    it.write(bytes)
                                }
                            }
                        }
                        error = result.exceptionOrNull()?.message
                        saved = result.isSuccess
                        busy = false
                    }
                }
            }
        }
    val file = module
    val gridResult = remember(file, patternIndex, edits[patternIndex]) {
        runCatching { edits[patternIndex] ?: file?.pattern(patternIndex) }
    }
    val grid = gridResult.getOrNull()
    Dialog(onDismissRequest = {
        if (!busy) onDismiss()
    }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(
            modifier = Modifier.fillMaxWidth().fillMaxHeight(.90f).padding(12.dp),
            shape = MaterialTheme.shapes.large,
        ) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    stringResource(R.string.composer_native_edit),
                    style = MaterialTheme.typography.titleLarge
                )
                if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                gridResult.exceptionOrNull()?.message?.let {
                    Text(it, color = MaterialTheme.colorScheme.error)
                }
                if (saved) Text(stringResource(R.string.composer_exported))
                if (file != null) {
                    Text("${file.format.name} · ${file.channels} CH")
                    Row {
                        TextButton(onClick = {
                            patternIndex--
                        }, enabled = !busy && patternIndex > 0) { Text("−") }
                        Text("PAT ${hex(patternIndex)}", modifier = Modifier.padding(top = 12.dp))
                        TextButton(
                            onClick = { patternIndex++ },
                            enabled =
                                !busy && patternIndex + 1 < file.patternCount
                        ) { Text("+") }
                        Spacer(Modifier.weight(1f))
                        TextButton(onClick = {
                            channel--
                        }, enabled = !busy && channel > 0) { Text("−") }
                        Text("CH ${channel + 1}", modifier = Modifier.padding(top = 12.dp))
                        TextButton(
                            onClick = { channel++ },
                            enabled =
                                !busy && channel + 1 < file.channels
                        ) { Text("+") }
                    }
                }
                LazyColumn(Modifier.weight(1f)) {
                    if (grid != null && file != null) {
                        items((0 until grid.rows).toList(), key = { it }) { row ->
                            val cell = grid.cell(row, channel)
                            ListItem(
                                headlineContent = {
                                    Text(
                                        "${hex(
                                            row
                                        )}    ${displayNote(
                                            file.format,
                                            cell.note
                                        )}    ${hex(cell.instrument).ifEmpty {
                                            ".."
                                        }}    ${hex(cell.volume).ifEmpty {
                                            ".."
                                        }}    ${hex(cell.command)}${hex(cell.parameter)}"
                                    )
                                },
                                modifier = Modifier.clickable(enabled = !busy) { editingRow = row },
                            )
                        }
                    }
                }
                Row {
                    TextButton(onClick = onDismiss, enabled = !busy) {
                        Text(stringResource(R.string.close))
                    }
                    Spacer(Modifier.weight(1f))
                    Button(
                        onClick = {
                            file?.let { save.launch("module-edited.${it.format.extension}") }
                        },
                        enabled = file != null && !busy,
                    ) { Text(stringResource(R.string.composer_native_save)) }
                }
            }
        }
    }
    val row = editingRow
    if (row != null && grid != null) {
        val cell = grid.cell(row, channel)
        val values = remember(row, channel, patternIndex) {
            mutableStateListOf(
                hex(cell.note),
                hex(cell.instrument),
                hex(cell.volume),
                hex(cell.command),
                hex(cell.parameter)
            )
        }
        val labels = listOf("Note", "Instrument", "Volume", "Effect", "Parameter")
        val valid = values.all { it.isEmpty() || (it.toIntOrNull(16) ?: -1) in 0..255 } &&
            (values[3].isEmpty() == values[4].isEmpty())
        AlertDialog(
            onDismissRequest = { editingRow = null },
            title = { Text("PAT ${hex(patternIndex)} · CH ${channel + 1} · ${hex(row)}") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    labels.forEachIndexed { index, label ->
                        OutlinedTextField(
                            value = values[index],
                            onValueChange = {
                                values[index] =
                                    it.uppercase().filter { c -> c in "0123456789ABCDEF" }.take(2)
                            },
                            label = { Text("$label (hex)") },
                            singleLine = true,
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(
                    enabled = valid,
                    onClick = {
                        val fields = values.map { it.toIntOrNull(16) }
                        val replacement =
                            NativePatternCell(fields[0], fields[1], fields[2], fields[3], fields[4])
                        edits[patternIndex] = grid.withCell(row, channel, replacement)
                        saved = false
                        editingRow = null
                    },
                ) { Text("OK") }
            },
            dismissButton = {
                TextButton(onClick = { editingRow = null }) { Text(stringResource(R.string.close)) }
            },
        )
    }
}
