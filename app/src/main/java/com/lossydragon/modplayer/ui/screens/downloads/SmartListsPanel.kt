@file:OptIn(
    androidx.compose.foundation.layout.ExperimentalLayoutApi::class,
    androidx.compose.material3.ExperimentalMaterial3Api::class
)

package com.lossydragon.modplayer.ui.screens.downloads

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.lossydragon.modplayer.data.PlaylistRepository
import com.lossydragon.modplayer.data.SmartPlaylistRule
import com.lossydragon.modplayer.data.SmartPlaylistStore
import com.lossydragon.modplayer.db.entity.ModuleEntity
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.koin.compose.koinInject

@Composable
internal fun SmartListsPanel(vm: DownloadsViewModel, onPlay: (ModuleEntity) -> Unit) {
    val context = LocalContext.current
    val store = remember(context) { SmartPlaylistStore(context) }
    val playlists = koinInject<PlaylistRepository>()
    val scope = rememberCoroutineScope()
    var rules by remember { mutableStateOf(store.all()) }
    var rule by remember { mutableStateOf(SmartPlaylistRule()) }
    var size by remember { mutableStateOf("") }
    var results by remember { mutableStateOf<List<ModuleEntity>?>(null) }
    var message by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }

    fun evaluate(create: Boolean) {
        val selected = rule.copy(name = rule.name.trim(), maxKb = size.toIntOrNull() ?: 0)
        busy = true
        scope.launch {
            try {
                val files = withContext(Dispatchers.IO) {
                    selected.matches(vm.indexedFiles())
                }
                results = files
                message = "${files.size} matching tracks"
                if (create && files.isNotEmpty()) {
                    val id = playlists.createPlaylist(selected.name, "Smart list snapshot")
                    val count = playlists.addAllToPlaylist(id, files)
                    message = "Playlist created · $count tracks"
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                message = "Unable to read the library"
            } finally {
                busy = false
            }
        }
    }

    LazyColumn(
        Modifier.fillMaxSize().padding(horizontal = 12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        item {
            if (rules.isNotEmpty()) {
                HubChoice("Saved", rules.map { it.name }, rule.name.ifBlank { "Choose" }) {
                    rule = rules.first { saved -> saved.name == it }
                    size = rule.maxKb.takeIf { kb -> kb > 0 }?.toString().orEmpty()
                    results = null
                }
            }
            OutlinedTextField(
                rule.name,
                { rule = rule.copy(name = it.take(80)) },
                modifier = Modifier.fillMaxWidth(),
                label = { Text("List name") },
                singleLine = true
            )
            OutlinedTextField(
                rule.query,
                { rule = rule.copy(query = it.take(120)) },
                modifier = Modifier.fillMaxWidth(),
                label = { Text("Title or filename") },
                singleLine = true
            )
            OutlinedTextField(
                size,
                { size = it.filter(Char::isDigit).take(7) },
                modifier = Modifier.fillMaxWidth(),
                label = { Text("Max KB (blank = any)") },
                singleLine = true
            )
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                HubChoice(
                    "Format",
                    listOf("All", "MOD", "XM", "S3M", "IT", "MPTM", "AHX", "HVL", "MED"),
                    rule.format
                ) { rule = rule.copy(format = it) }
                HubChoice(
                    "Order",
                    listOf("Title", "Smallest", "Largest", "Random"),
                    rule.order
                ) { rule = rule.copy(order = it) }
                HubChoice("Limit", listOf("25", "50", "100", "250", "1000"), "${rule.limit}") {
                    rule = rule.copy(limit = it.toInt())
                }
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(enabled = !busy, onClick = { evaluate(false) }) { Text("Preview") }
                FilledTonalButton(
                    enabled = rule.name.isNotBlank() && !busy,
                    onClick = {
                        val saved = rule.copy(
                            name = rule.name.trim(),
                            maxKb = size.toIntOrNull() ?: 0
                        )
                        store.save(saved)
                        rules = store.all()
                        message = "Rule saved"
                    }
                ) { Text("Save rule") }
                OutlinedButton(
                    enabled = rule.name.isNotBlank() && !busy,
                    onClick = { evaluate(true) }
                ) { Text("Create playlist") }
                if (rules.any { it.name == rule.name }) {
                    TextButton(onClick = {
                        store.remove(rule.name)
                        rules = store.all()
                        rule = SmartPlaylistRule()
                        size = ""
                        results = null
                    }) { Text("Delete rule") }
                }
            }
            if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            if (message.isNotBlank()) Text(message)
        }
        items(results.orEmpty(), key = { it.filePath }) { file ->
            ListItem(
                headlineContent = { Text(file.name) },
                supportingContent = { Text(file.type) },
                modifier = Modifier.clickable { onPlay(file) }
            )
        }
    }
}
