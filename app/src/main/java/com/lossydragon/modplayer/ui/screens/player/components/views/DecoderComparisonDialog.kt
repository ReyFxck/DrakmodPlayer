package com.lossydragon.modplayer.ui.screens.player.components.views

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.net.Uri
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.lossydragon.modplayer.R
import com.lossydragon.renderer.Player
import com.lossydragon.renderer.RenderingBackend
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

private const val PREVIEW_RATE = 44100
private const val PREVIEW_SECONDS = 15

/** Both clips use independent decoder contexts. Switching never changes the main player. */
@Composable
fun DecoderComparisonDialog(modulePath: String, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    val audioManager =
        remember(context) { context.getSystemService(Context.AUDIO_SERVICE) as AudioManager }
    var clips by remember(modulePath) { mutableStateOf<List<ShortArray?>?>(null) }
    var selected by remember { mutableIntStateOf(0) }
    var position by remember { mutableIntStateOf(0) }
    var active by remember { mutableStateOf<AudioTrack?>(null) }
    var failed by remember { mutableStateOf(false) }
    val attributes = remember {
        AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_MEDIA)
            .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
            .build()
    }

    fun releaseTrack(rememberPosition: Boolean = true) {
        active?.let { track ->
            if (rememberPosition) position = track.playbackHeadPosition.coerceAtLeast(0)
            runCatching { track.pause() }
            track.release()
        }
        active = null
    }

    val focus = remember(audioManager) {
        AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
            .setAudioAttributes(attributes)
            .setOnAudioFocusChangeListener { change ->
                if (change < 0) releaseTrack()
            }.build()
    }
    val currentRelease by rememberUpdatedState({ releaseTrack() })
    DisposableEffect(owner, focus) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) {
                currentRelease()
                audioManager.abandonAudioFocusRequest(focus)
            }
        }
        owner.lifecycle.addObserver(observer)
        onDispose {
            owner.lifecycle.removeObserver(observer)
            currentRelease()
            audioManager.abandonAudioFocusRequest(focus)
        }
    }

    LaunchedEffect(modulePath) {
        clips = withContext(Dispatchers.IO) {
            listOf(RenderingBackend.OPENMPT, RenderingBackend.LIBXMP).map { backend ->
                try {
                    context.contentResolver.openFileDescriptor(Uri.parse(modulePath), "r")?.use {
                        Player.renderPreviewPcmFd(it.detachFd(), backend.id, PREVIEW_SECONDS)
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    null
                }
            }
        }
    }
    val pcm = clips
    val commonFrames = pcm?.mapNotNull { it?.size?.div(2) }?.minOrNull() ?: 0

    fun start(index: Int) {
        releaseTrack()
        selected = index
        val samples = pcm?.getOrNull(index) ?: return
        if (commonFrames <= 0) return
        if (position >= commonFrames) position = 0
        if (audioManager.requestAudioFocus(focus) != AudioManager.AUDIOFOCUS_REQUEST_GRANTED) {
            failed = true
            return
        }
        var next: AudioTrack? = null
        try {
            val track = AudioTrack.Builder()
                .setAudioAttributes(attributes)
                .setAudioFormat(
                    AudioFormat.Builder().setSampleRate(PREVIEW_RATE)
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_STEREO).build(),
                )
                .setTransferMode(AudioTrack.MODE_STATIC)
                .setBufferSizeInBytes(commonFrames * 4)
                .build()
            next = track
            check(track.state != AudioTrack.STATE_UNINITIALIZED)
            check(track.write(samples, 0, commonFrames * 2) == commonFrames * 2)
            check(
                track.setPlaybackHeadPosition(position.coerceIn(0, commonFrames - 1)) ==
                    AudioTrack.SUCCESS
            )
            track.play()
            active = track
            failed = false
        } catch (_: Exception) {
            next?.release()
            audioManager.abandonAudioFocusRequest(focus)
            failed = true
        }
    }

    LaunchedEffect(active) {
        val track = active ?: return@LaunchedEffect
        while (active === track) {
            position = track.playbackHeadPosition.coerceIn(0, commonFrames)
            if (position >= commonFrames) {
                releaseTrack(false)
                audioManager.abandonAudioFocusRequest(focus)
                break
            }
            delay(80)
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.player_ab_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (pcm == null) {
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                } else {
                    Text(stringResource(R.string.player_ab_preview, commonFrames / PREVIEW_RATE))
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        listOf("A · OpenMPT", "B · libxmp").forEachIndexed { index, name ->
                            FilterChip(
                                selected = selected == index,
                                enabled = pcm[index] != null,
                                onClick = {
                                    if (active != null) start(index) else selected = index
                                },
                                label = { Text(name) },
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                    if (pcm.any { it == null }) Text(stringResource(R.string.player_ab_unsupported))
                    Slider(
                        value = position.toFloat(),
                        onValueChange = {
                            releaseTrack(false)
                            audioManager.abandonAudioFocusRequest(focus)
                            position = it.toInt()
                        },
                        valueRange = 0f..commonFrames.coerceAtLeast(1).toFloat(),
                        enabled = commonFrames > 0,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            enabled = pcm[selected] != null,
                            onClick = {
                                if (active == null) {
                                    start(selected)
                                } else {
                                    releaseTrack()
                                    audioManager.abandonAudioFocusRequest(focus)
                                }
                            },
                        ) {
                            Text(
                                stringResource(
                                    if (active ==
                                        null
                                    ) {
                                        R.string.play
                                    } else {
                                        R.string.desc_pause
                                    }
                                )
                            )
                        }
                        OutlinedButton(onClick = {
                            releaseTrack(false)
                            position = 0
                            audioManager.abandonAudioFocusRequest(focus)
                        }) { Text(stringResource(R.string.desc_stop_button)) }
                    }
                    if (failed) {
                        Text(
                            stringResource(R.string.error_audio_start),
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.close)) }
        },
    )
}
