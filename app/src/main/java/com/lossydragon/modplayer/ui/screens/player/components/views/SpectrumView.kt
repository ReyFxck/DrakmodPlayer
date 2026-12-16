package com.lossydragon.modplayer.ui.screens.player.components.views

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.lossydragon.modplayer.R
import com.lossydragon.renderer.Player
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

@Composable
fun SpectrumView(isPlaying: Boolean, modifier: Modifier = Modifier) {
    var bands by remember { mutableStateOf(FloatArray(28)) }
    val color = MaterialTheme.colorScheme.primary
    val trackColor = MaterialTheme.colorScheme.surfaceContainerHigh
    DisposableEffect(Unit) {
        Player.setSpectrumCapture(true)
        onDispose { Player.setSpectrumCapture(false) }
    }
    LaunchedEffect(isPlaying) {
        val samples = ShortArray(1024)
        while (isPlaying) {
            bands = withContext(Dispatchers.Default) {
                val rate = Player.readSpectrumPcm(samples)
                if (rate > 0) spectrumBands(samples, rate) else FloatArray(28)
            }
            delay(50)
        }
        bands = FloatArray(28)
    }
    Column(modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            stringResource(R.string.discovery_spectrum),
            style = MaterialTheme.typography.titleLarge,
        )
        Canvas(Modifier.weight(1f).fillMaxWidth()) {
            val gap = 3.dp.toPx()
            val width = ((size.width - gap * (bands.size - 1)) / bands.size).coerceAtLeast(0f)
            bands.forEachIndexed { index, level ->
                val x = index * (width + gap)
                val height = size.height * level.coerceIn(0f, 1f)
                drawRoundRect(
                    trackColor,
                    topLeft = Offset(x, 0f),
                    size = Size(width, size.height),
                    cornerRadius = CornerRadius(gap),
                )
                if (height > 0f) {
                    drawRoundRect(
                        color,
                        topLeft = Offset(x, size.height - height),
                        size = Size(width, height),
                        cornerRadius = CornerRadius(gap),
                    )
                }
            }
        }
        Text(
            stringResource(R.string.discovery_spectrum_range),
            style = MaterialTheme.typography.labelMedium,
        )
    }
}

/** Hann-windowed FFT; magnitude of the actual post-EQ PCM, never note-name estimates. */
internal fun spectrumBands(samples: ShortArray, sampleRate: Int): FloatArray {
    val n = samples.size
    require(n >= 2 && n and (n - 1) == 0 && sampleRate > 0)
    val real = DoubleArray(n) { i ->
        samples[i] / 32768.0 * (0.5 - 0.5 * cos(2 * PI * i / (n - 1)))
    }
    val imag = DoubleArray(n)
    var j = 0
    for (i in 1 until n) {
        var bit = n shr 1
        while (j and bit != 0) {
            j = j xor bit
            bit = bit shr 1
        }
        j = j xor bit
        if (i < j) real[i] = real[j].also { real[j] = real[i] }
    }
    var length = 2
    while (length <= n) {
        val angle = -2 * PI / length
        for (start in 0 until n step length) {
            for (k in 0 until length / 2) {
                val a = start + k
                val b = a + length / 2
                val wr = cos(angle * k)
                val wi = sin(angle * k)
                val tr = wr * real[b] - wi * imag[b]
                val ti = wr * imag[b] + wi * real[b]
                real[b] = real[a] - tr
                imag[b] = imag[a] - ti
                real[a] += tr
                imag[a] += ti
            }
        }
        length *= 2
    }
    val bands = FloatArray(28)
    val low = max(40.0, sampleRate.toDouble() / n)
    val high = min(16000.0, sampleRate / 2.0).coerceAtLeast(low + 1)
    for (bin in 1 until n / 2) {
        val frequency = bin * sampleRate.toDouble() / n
        if (frequency !in low..high) continue
        val band = (ln(frequency / low) / ln(high / low) * bands.size)
            .toInt().coerceIn(0, bands.lastIndex)
        val magnitude = sqrt(real[bin] * real[bin] + imag[bin] * imag[bin]) * 4 / n
        val level = (magnitude.coerceIn(0.0, 1.0)).pow(0.45).toFloat()
        bands[band] = max(bands[band], level)
    }
    return bands
}
