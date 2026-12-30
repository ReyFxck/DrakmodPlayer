package com.lossydragon.modplayer.ui.screens.player.components.views

import android.graphics.Bitmap
import android.os.SystemClock
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.lossydragon.renderer.Player
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.log10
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

private const val HISTORY_BANDS = 72
private const val HISTORY_FRAMES = 120

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SpectrumView(isPlaying: Boolean, modulePath: String, modifier: Modifier = Modifier) {
    var bands by remember(modulePath) { mutableStateOf(FloatArray(BAND_COUNT)) }
    var wave by remember(modulePath) { mutableStateOf(FloatArray(512)) }
    var mode by rememberSaveable { mutableIntStateOf(0) }
    val showWave = mode == 1
    val showWaterfall = mode == 2
    val showPhase = mode == 3
    val showSpectrogram = mode == 4
    val waveformMode = showWave || showPhase
    var history by remember(modulePath) { mutableStateOf<List<FloatArray>>(emptyList()) }
    var displayedRate by remember { mutableIntStateOf(48000) }
    var phaseGain by remember(modulePath) { mutableFloatStateOf(1f) }
    val color = MaterialTheme.colorScheme.primary
    val rightColor = MaterialTheme.colorScheme.tertiary
    val trackColor = MaterialTheme.colorScheme.surfaceContainerHigh
    val labels = listOf("Bars", "Wave", "3D", "Phase", "Spectrogram")
    val spectrumImage = if (showSpectrogram) {
        remember(history) {
            val pixels = spectrogramPixels(history)
            Bitmap.createBitmap(pixels, HISTORY_FRAMES, HISTORY_BANDS, Bitmap.Config.ARGB_8888)
                .asImageBitmap()
        }
    } else {
        null
    }
    DisposableEffect(Unit) {
        Player.setSpectrumCapture(true)
        onDispose { Player.setSpectrumCapture(false) }
    }
    LaunchedEffect(isPlaying, waveformMode, modulePath) {
        val samples = ShortArray(FFT_SAMPLES * 2)
        val left = ShortArray(FFT_SAMPLES)
        val right = ShortArray(FFT_SAMPLES)
        while (isPlaying) {
            val started = SystemClock.elapsedRealtime()
            val (rate, next, waveform) = withContext(Dispatchers.Default) {
                val rate = Player.readSpectrumStereo(samples)
                if (rate <= 0) {
                    Triple(rate, null, null)
                } else {
                    for (i in left.indices) {
                        left[i] = samples[2 * i]
                        right[i] = samples[2 * i + 1]
                    }
                    val l = spectrumBands(left, rate, HISTORY_BANDS)
                    val r = spectrumBands(right, rate, HISTORY_BANDS)
                    Triple(
                        rate,
                        FloatArray(HISTORY_BANDS) { i -> max(l[i], r[i]) },
                        if (waveformMode) stereoWaveform(samples, rate) else null
                    )
                }
            }
            if (rate > 0 && next != null) {
                displayedRate = rate
                if (waveform != null) {
                    wave = waveform
                    // Display gain only. It cannot change the playback or stereo relationship.
                    val peak = waveform.maxOf { abs(it) }
                    val target = if (peak > 0.001f) (0.9f / peak).coerceIn(1f, 8f) else 1f
                    phaseGain = phaseGain * 0.65f + target * 0.35f
                }
                val reduced = reduceBands(next, BAND_COUNT)
                bands = FloatArray(BAND_COUNT) { i -> max(reduced[i], bands[i] * 0.75f) }
                history = (history + listOf(next)).takeLast(HISTORY_FRAMES)
            }
            delay((50L - (SystemClock.elapsedRealtime() - started)).coerceAtLeast(10L))
        }
        // Keep the actual measured spectrum/history visible when paused.
    }
    Column(modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val perRow = if (maxWidth >= 560.dp) labels.size else 3
            Column {
                labels.chunked(perRow).forEachIndexed { group, rowLabels ->
                    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                        rowLabels.forEachIndexed { index, label ->
                            val which = group * perRow + index
                            SegmentedButton(
                                selected = mode == which,
                                onClick = { mode = which },
                                shape = SegmentedButtonDefaults.itemShape(index, rowLabels.size),
                                icon = {},
                                label = {
                                    Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                },
                            )
                        }
                    }
                }
            }
        }
        Canvas(Modifier.weight(1f).fillMaxWidth()) {
            if (showSpectrogram) {
                spectrumImage?.let {
                    drawImage(
                        it,
                        dstSize = IntSize(
                            size.width.toInt().coerceAtLeast(1),
                            size.height.toInt().coerceAtLeast(1)
                        ),
                        filterQuality = FilterQuality.Low,
                    )
                }
                return@Canvas
            }
            if (showWaterfall) {
                val frames = history.takeLast(24)
                frames.forEachIndexed { index, frame ->
                    val depth = (24 - frames.size + index) / 23f
                    val width = size.width * (0.52f + depth * 0.46f)
                    val base = size.height * (0.30f + depth * 0.69f)
                    val left = (size.width - width) / 2f
                    val path = Path()
                    val fill = Path()
                    frame.forEachIndexed { bin, level ->
                        val x = left + width * bin / (frame.size - 1)
                        val y = base - displayEnergy(level) * size.height * (0.25f + depth * 0.24f)
                        if (bin == 0) {
                            path.moveTo(x, y)
                            fill.moveTo(x, base)
                            fill.lineTo(x, y)
                        } else {
                            path.lineTo(x, y)
                            fill.lineTo(x, y)
                        }
                    }
                    fill.lineTo(left + width, base)
                    fill.close()
                    drawPath(fill, color.copy(alpha = 0.025f + depth * 0.07f))
                    drawPath(
                        path,
                        color.copy(alpha = 0.24f + depth * 0.76f),
                        style = Stroke((0.7f + depth) * 1.dp.toPx()),
                    )
                }
                return@Canvas
            }
            if (showPhase) {
                // Stereo vectorscope: x = side, y = mid. Mono remains vertical.
                val radius = size.minDimension * 0.46f
                val origin = center
                drawCircle(trackColor, radius, origin, style = Stroke(1.dp.toPx()))
                drawCircle(trackColor, radius / 2, origin, style = Stroke(0.7.dp.toPx()))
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
                val path = Path()
                for (index in 0 until wave.size / 2) {
                    val phase = stereoPhasePoint(wave[index * 2], wave[index * 2 + 1])
                    val x = origin.x + (phase.first * phaseGain).coerceIn(-1f, 1f) * radius
                    val y = origin.y - (phase.second * phaseGain).coerceIn(-1f, 1f) * radius
                    if (index == 0) path.moveTo(x, y) else path.lineTo(x, y)
                }
                drawPath(path, color.copy(alpha = 0.8f), style = Stroke(1.25.dp.toPx()))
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
                        if (channel == 0) color else rightColor,
                        style = Stroke(1.5.dp.toPx())
                    )
                }
                return@Canvas
            }
            val gap = 3.dp.toPx()
            val width = ((size.width - gap * (bands.size - 1)) / bands.size).coerceAtLeast(0f)
            bands.forEachIndexed { index, level ->
                val x = index * (width + gap)
                val height = size.height * displayEnergy(level)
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
                    val label = if (hz < 1000) "$hz Hz" else "${(hz / 100) / 10f} kHz"
                    Text(label, style = MaterialTheme.typography.labelSmall)
                }
            }
        }
        if (showSpectrogram) {
            Text(
                "Frequency ↑ · Time → · ~6 s · −70 to 0 dB",
                style = MaterialTheme.typography.labelSmall
            )
        }
        if (showPhase) {
            Text(
                "Side ↔ · Mid ↕ · Display gain ×${(phaseGain * 10).toInt() / 10f}",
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

/** Convert the FFT's perceptual magnitude back to an absolute dB display scale. */
internal fun displayEnergy(level: Float): Float {
    if (level <= 0f) return 0f
    val db = 20f / 0.45f * log10(level)
    return ((db + 70f) / 70f).coerceIn(0f, 1f)
}

internal fun reduceBands(input: FloatArray, size: Int): FloatArray =
    FloatArray(size) { i ->
        val first = i * input.size / size
        val end = ((i + 1) * input.size / size).coerceAtLeast(first + 1)
        var peak = 0f
        for (j in first until end.coerceAtMost(input.size)) peak = max(peak, input[j])
        peak
    }

private val heatPalette = listOf(
    Color(0xFF080B14),
    Color(0xFF292060),
    Color(0xFF1D87A4),
    Color(0xFFF2A93C),
    Color(0xFFFFF3BA)
)
private val heatLookup = IntArray(256) { i ->
    val position = i / 255f * (heatPalette.size - 1)
    val index = position.toInt().coerceAtMost(heatPalette.lastIndex - 1)
    lerp(heatPalette[index], heatPalette[index + 1], position - index).toArgb()
}

private fun spectrogramPixels(history: List<FloatArray>): IntArray {
    val pixels = IntArray(HISTORY_FRAMES * HISTORY_BANDS) { heatLookup[0] }
    val frames = history.takeLast(HISTORY_FRAMES)
    frames.forEachIndexed { t, frame ->
        val x = HISTORY_FRAMES - frames.size + t
        frame.forEachIndexed { bin, level ->
            if (bin < HISTORY_BANDS) {
                pixels[(HISTORY_BANDS - 1 - bin) * HISTORY_FRAMES + x] =
                    heatLookup[(displayEnergy(level) * 255).toInt().coerceIn(0, 255)]
            }
        }
    }
    return pixels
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
internal fun spectrumBands(
    samples: ShortArray,
    sampleRate: Int,
    bandCount: Int = BAND_COUNT
): FloatArray {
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
    if (high <= low) return FloatArray(bandCount)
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
    return FloatArray(bandCount) { band ->
        val left = low * (high / low).pow(band.toDouble() / bandCount) / binHz
        val right = low * (high / low).pow((band + 1.0) / bandCount) / binHz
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
