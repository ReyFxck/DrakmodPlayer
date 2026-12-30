package com.lossydragon.modplayer.ui.screens.downloads

import android.content.ClipData
import android.content.ClipboardManager
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.lossydragon.modplayer.data.LanAudioLibrary
import com.lossydragon.modplayer.data.LanFileShare
import com.lossydragon.modplayer.data.LanSession
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val LOCAL_NETWORK = "android.permission.ACCESS_LOCAL_NETWORK"

@Composable
internal fun LanShareDialog(onDismiss: () -> Unit) {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val scope = rememberCoroutineScope()
    var session by remember { mutableStateOf<LanSession?>(null) }
    var message by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var streamMode by remember { mutableStateOf(false) }

    DisposableEffect(lifecycle, session) {
        val share = session
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) {
                share?.close()
                if (share != null) session = null
            }
        }
        lifecycle.addObserver(observer)
        onDispose {
            lifecycle.removeObserver(observer)
            share?.close()
        }
    }

    LaunchedEffect(session) {
        val share = session ?: return@LaunchedEffect
        while (share.active) delay(500)
        session = null
        message = "Sharing ended"
    }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            busy = true
            scope.launch {
                var pending: LanFileShare? = null
                try {
                    withContext(Dispatchers.IO) {
                        pending = LanFileShare.start(context, uri)
                    }
                    if (lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) {
                        session = pending
                        pending = null
                        message = ""
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    message = e.message ?: "Unable to start sharing"
                } finally {
                    pending?.close()
                    busy = false
                }
            }
        }
    }
    val libraryPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenMultipleDocuments()
    ) { uris ->
        if (uris.isNotEmpty()) {
            busy = true
            scope.launch {
                var pending: LanSession? = null
                try {
                    withContext(Dispatchers.IO) {
                        pending = LanAudioLibrary.start(context, uris)
                    }
                    if (lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) {
                        session = pending
                        pending = null
                        message = ""
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    message = e.message ?: "Cannot prepare audio library"
                } finally {
                    pending?.close()
                    busy = false
                }
            }
        }
    }
    fun chooseFile() {
        if (streamMode) libraryPicker.launch(arrayOf("*/*")) else picker.launch(arrayOf("*/*"))
    }
    val permission = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) chooseFile() else message = "Local network permission denied"
    }

    AlertDialog(
        onDismissRequest = { if (!busy) onDismiss() },
        title = { Text("Share on Wi-Fi") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                val share = session
                if (share == null) {
                    Text("Share only local files you have permission to share.")
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(
                            selected = !streamMode,
                            onClick = { streamMode = false },
                            enabled = !busy,
                            label = { Text("File") }
                        )
                        FilterChip(
                            selected = streamMode,
                            onClick = { streamMode = true },
                            enabled = !busy,
                            label = { Text("Audio library") }
                        )
                    }
                    Text(if (streamMode) "Up to six modules · WAV streaming" else "Up to 32 MB")
                    Button(enabled = !busy, onClick = {
                        if (Build.VERSION.SDK_INT >= 37 &&
                            ContextCompat.checkSelfPermission(context, LOCAL_NETWORK) !=
                            PackageManager.PERMISSION_GRANTED
                        ) {
                            permission.launch(LOCAL_NETWORK)
                        } else {
                            chooseFile()
                        }
                    }) { Text(if (streamMode) "Choose tracks" else "Choose file") }
                } else {
                    Text(
                        if (share is LanAudioLibrary) {
                            "Open this private link on the same Wi-Fi. Audio expires in 10 minutes."
                        } else {
                            "Open this private link on the same Wi-Fi. One download or 5 minutes."
                        }
                    )
                    SelectionContainer { Text(share.url) }
                    OutlinedButton(onClick = {
                        val clipboard = context.getSystemService(ClipboardManager::class.java)
                        clipboard?.setPrimaryClip(
                            ClipData.newPlainText("Local file link", share.url)
                        )
                    }) { Text("Copy link") }
                    Button(onClick = {
                        share.close()
                        session = null
                        message = "Sharing ended"
                    }) { Text("Stop sharing") }
                }
                if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                if (message.isNotBlank()) Text(message)
            }
        },
        confirmButton = {
            TextButton(enabled = !busy, onClick = onDismiss) { Text("Close") }
        }
    )
}
