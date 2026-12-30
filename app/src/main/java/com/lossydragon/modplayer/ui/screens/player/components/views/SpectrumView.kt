package com.lossydragon.modplayer.ui.screens.player.components.views

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.lossydragon.modplayer.R
import com.lossydragon.renderer.Player
import kotlin.math.PI
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

private const val FFT_SAMPLES = 8192
private const val BAND_COUNT = 28

@Composable
fun SpectrumView(isPlaying: Boolean, modifier: Modifier = Modifier) {
    var bands by remember { mutableStateOf(FloatArray(BAND_COUNT)) }
    var wave by remember { mutableStateOf(FloatArray(512)) }
    var showWave by rememberSaveable { mutableStateOf(false) }
    var showWaterfall by rememberSaveable { mutableStateOf(false) }
    var showPhase by rememberSaveable { mutableStateOf(false) }
    var showSpectrogram by rememberSaveable { mutableStateOf(false) }
    val waveformMode = showWave || showPhase
    var waterfall by remember { mutableStateOf<List<FloatArray>>(emptyList()) }
    var displayedRate by remember { mutableIntStateOf(48000) }
    val color = MaterialTheme.colorScheme.primary
    val rightColor = MaterialTheme.colorScheme.tertiary
    val trackColor = MaterialTheme.colorScheme.surfaceContainerHigh
    DisposableEffect(Unit) {
        Player.setSpectrumCapture(true)
        onDispose { Player.setSpectrumCapture(false) }
    }
    LaunchedEffect(isPlaying, showWave, showWaterfall, showPhase, showSpectrogram) {
        val samples = ShortArray(FFT_SAMPLES * 2)
        val left = ShortArray(FFT_SAMPLES)
        val right = ShortArray(FFT_SAMPLES)
        while (isPlaying) {
            val (rate, next) = withContext(Dispatchers.Default) {
                val rate = Player.readSpectrumStereo(samples)
                rate to when {
                    rate <= 0 -> FloatArray(if (waveformMode) 512 else BAND_COUNT)

                    waveformMode -> stereoWaveform(samples, rate)

                    else -> {
                        for (i in left.indices) {
                            left[i] = samples[2 * i]
                            right[i] = samples[2 * i + 1]
                        }
                        val l = spectrumBands(left, rate)
                        val r = spectrumBands(right, rate)
                        FloatArray(BAND_COUNT) { i -> max(l[i], r[i]) }
                    }
                }
            }
            if (rate > 0) displayedRate = rate
            if (waveformMode) {
                wave = next
            } else {
                // Fast attack and slower release, without fabricating energy in silent bands.
                bands = FloatArray(BAND_COUNT) { i -> max(next[i], bands[i] * 0.75f) }
                if (showWaterfall ||
                    showSpectrogram
                ) {
                    waterfall =
                        (waterfall + listOf(next)).takeLast(if (showSpectrogram) 120 else 24)
                }
            }
            delay(50)
        }
        bands = FloatArray(BAND_COUNT)
        wave = FloatArray(512)
        waterfall = emptyList()
    }
    Column(modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            stringResource(R.string.discovery_spectrum),
            style = MaterialTheme.typography.titleLarge,
        )
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(
                selected = !showWave && !showWaterfall && !showPhase && !showSpectrogram,
                onClick = {
                    showWave = false
                    showWaterfall = false
                    showPhase = false
                    showSpectrogram = false
                },
                label = { Text(stringResource(R.string.spectrum_bars)) },
            )
            FilterChip(
                selected = showWave,
                onClick = {
                    showWave = true
                    showWaterfall = false
                    showPhase = false
                    showSpectrogram = false
                },
                label = { Text(stringResource(R.string.spectrum_waveform)) },
            )
            FilterChip(
                selected = showWaterfall,
                onClick = {
                    showWave = false
                    showWaterfall = true
                    showPhase = false
                    showSpectrogram = false
                    waterfall = emptyList()
                },
                label = { Text(stringResource(R.string.spectrum_waterfall)) },
            )
            FilterChip(
                selected = showPhase,
                onClick = {
                    showPhase = true
                    showSpectrogram = false
                    showWave = false
                    showWaterfall = false
                },
                label = { Text(stringResource(R.string.spectrum_phase)) },
            )
            FilterChip(
                selected = showSpectrogram,
                onClick = {
                    showSpectrogram = true
                    showWave = false
                    showWaterfall = false
                    showPhase = false
                    waterfall = emptyList()
                },
                label = { Text(stringResource(R.string.spectrum_spectrogram)) }
            )
        }
        Canvas(Modifier.weight(1f).fillMaxWidth()) {
            if (showSpectrogram) {
                val w = size.width / 120
                val h = size.height / BAND_COUNT
                waterfall.forEachIndexed { index, frame ->
                    val x = (120 - waterfall.size + index) * w
                    frame.forEachIndexed { bin, level ->
                        drawRect(
                            lerp(trackColor, color, level.coerceIn(0f, 1f)),
                            Offset(x, size.height - (bin + 1) * h),
                            Size(w + 0.5f, h + 0.5f)
                        )
                    }
                }
                return@Canvas
            }
            if (showWaterfall) {
                // Perspective history of actual recent FFT frames (oldest at the back).
                waterfall.forEachIndexed { index, frame ->
                    val depth = (24 - waterfall.size + index) / 23f
                    val width = size.width * (0.44f + depth * 0.52f)
                    val base = size.height * (0.36f + depth * 0.58f)
                    val left = (size.width - width) / 2f
                    val path = Path()
                    frame.forEachIndexed { bin, level ->
                        val x = left + width * bin / (frame.size - 1)
                        val y = base - level.coerceIn(0f, 1f) * size.height * (0.22f + depth * 0.2f)
                        if (bin == 0) path.moveTo(x, y) else path.lineTo(x, y)
                    }
                    drawPath(
                        path,
                        color.copy(alpha = 0.22f + depth * 0.78f),
                        style = Stroke((1f + depth) * 1.dp.toPx()),
                    )
                }
                return@Canvas
            }
            if (showPhase) {
                // Stereo vectorscope: x = side, y = mid. Mono forms a vertical line.
                val radius = size.minDimension * 0.46f
                val origin = center
                drawLine(
                    trackColor,
                    origin.copy(x = origin.x - radius),
                    origin.copy(x = origin.x + radius)
                )
                drawLine(
                    trackColor,
                    origin.copy(y = origin.y - radius),
                    origin.copy(y = origin.y + radius)
                )
                drawCircle(trackColor, radius, origin, style = Stroke(1.dp.toPx()))
                val path = Path()
                for (index in 0 until wave.size / 2) {
                    val phase = stereoPhasePoint(wave[index * 2], wave[index * 2 + 1])
                    val x = origin.x + phase.first * radius
                    val y = origin.y - phase.second * radius
                    if (index == 0) path.moveTo(x, y) else path.lineTo(x, y)
                }
                drawPath(path, color, style = Stroke(1.25.dp.toPx()))
                return@Canvas
            }
            if (showWave) {
                for (channel in 0..1) {
                    val mid = size.height * (0.25f + 0.50f * channel)
                    drawLine(trackColor, Offset(0f, mid), Offset(size.width, mid), 1.dp.toPx())
                    val path = Path()
                    for (i in 0 until wave.size / 2) {
                        val x = size.width * i / (wave.size / 2 - 1)
                        val y = mid - wave[i * 2 + channel].coerceIn(-1f, 1f) * size.height * 0.22f
                        if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
                    }
                    drawPath(
                        path,
                        if (channel ==
                            0
                        ) {
                            color
                        } else {
                            rightColor
                        },
                        style = Stroke(1.5.dp.toPx())
                    )
                }
                return@Canvas
            }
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
        if (!waveformMode && !showSpectrogram) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                val high = min(16000.0, displayedRate / 2.0).coerceAtLeast(40.0)
                for (i in 0..4) {
                    val hz = (40 * (high / 40).pow(i / 4.0)).toInt()
                    val label = if (hz < 1000) "$hz Hz" else "${hz / 1000f} kHz"
                    Text(label, style = MaterialTheme.typography.labelSmall)
                }
            }
        }
        if (showSpectrogram) {
            Text("Frequency ↑ · Time → · 6 s", style = MaterialTheme.typography.labelSmall)
        }
        if (showPhase) {
            Text(
                stringResource(R.string.spectrum_phase_axes),
                style = MaterialTheme.typography.labelSmall
            )
        }
        if (showWave) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("L", color = color)
                Text("R", color = rightColor)
            }
        }
    }
}

internal fun stereoPhasePoint(left: Float, right: Float): Pair<Float, Float> =
    (left - right) * 0.5f to (left + right) * 0.5f

/** A shared 24 ms stereo window, triggered by a rising zero crossing. */
internal fun stereoWaveform(samples: ShortArray, rate: Int): FloatArray {
    val frames = samples.size / 2
    if (frames < 2 || rate <= 0) return FloatArray(512)
    val window = (rate * 24 / 1000).coerceIn(2, frames)
    val latest = frames - window
    val earliest = (latest - rate / 100).coerceAtLeast(0)
    var start = latest
    for (i in latest downTo maxOf(1, earliest)) {
        if (samples[2 * (i - 1)] <= 0 && samples[2 * i] > 0) {
            start = i
            break
        }
    }
    return FloatArray(512) { i ->
        val sample = start + (i / 2) * (window - 1) / 255
        samples[2 * sample + i % 2] / 32768f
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
        for (k in 0 until length / 2) {
            val wr = cos(angle * k)
            val wi = sin(angle * k)
            for (start in 0 until n step length) {
                val a = start + k
                val b = a + length / 2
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
    val low = 40.0
    val high = min(16000.0, sampleRate / 2.0)
    if (high <= low) return FloatArray(BAND_COUNT)
    val binHz = sampleRate.toDouble() / n
    val magnitudes = DoubleArray(n / 2 + 1) { bin ->
        sqrt(real[bin] * real[bin] + imag[bin] * imag[bin]) * 4 / n
    }
    fun magnitudeAt(bin: Double): Double {
        val position = bin.coerceIn(1.0, magnitudes.lastIndex.toDouble())
        val a = floor(position).toInt()
        val b = ceil(position).toInt()
        return magnitudes[a] + (magnitudes[b] - magnitudes[a]) * (position - a)
    }
    return FloatArray(BAND_COUNT) { band ->
        val left = low * (high / low).pow(band.toDouble() / BAND_COUNT) / binHz
        val right = low * (high / low).pow((band + 1.0) / BAND_COUNT) / binHz
        var peak = 0.0
        val first = ceil(left).toInt().coerceAtLeast(1)
        val last = floor(right).toInt().coerceAtMost(magnitudes.lastIndex)
        for (bin in first..last) peak = max(peak, magnitudes[bin])
        // An empty band is estimated from the neighbouring measured FFT bins,
        // not forced to zero simply because its interval is narrower than one bin.
        if (first > last) peak = magnitudeAt(sqrt(left * right))
        peak.coerceIn(0.0, 1.0).pow(0.45).toFloat()
    }
}
