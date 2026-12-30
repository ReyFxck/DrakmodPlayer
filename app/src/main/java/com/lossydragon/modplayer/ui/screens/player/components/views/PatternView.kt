package com.lossydragon.modplayer.ui.screens.player.components.views

import android.graphics.Bitmap
import android.graphics.Canvas as AndroidCanvas
import android.graphics.Paint
import android.graphics.Typeface
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.*
import androidx.compose.ui.input.pointer.*
import androidx.compose.ui.platform.*
import androidx.compose.ui.text.*
import androidx.compose.ui.text.font.*
import androidx.compose.ui.tooling.preview.*
import androidx.compose.ui.unit.*
import com.lossydragon.modplayer.db.entity.ModuleEntity
import com.lossydragon.modplayer.player.model.NoteCell
import com.lossydragon.modplayer.player.model.PatternData
import com.lossydragon.modplayer.ui.theme.AppTheme
import kotlin.math.ceil
import kotlinx.collections.immutable.toImmutableList
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

data class PatternColors(
    val rowNumberBackground: Color,
    val rowNumber: Color,
    val currentRowNumber: Color,
    val note: Color,
    val instrument: Color,
    val effectType: Color,
    val effectParam: Color,
    val empty: Color,
    val beat: Color,
    val currentRow: Color,
    val background: Color,
    val headerBackground: Color,
    val headerText: Color
)

@Composable
fun rememberDefaultPatternColors(): PatternColors {
    val scheme = MaterialTheme.colorScheme
    return remember(scheme) {
        PatternColors(
            rowNumberBackground = scheme.surfaceContainer,
            rowNumber = scheme.onSurfaceVariant,
            currentRowNumber = scheme.onPrimaryContainer,
            note = scheme.onSurface,
            instrument = scheme.primary,
            effectType = scheme.tertiary,
            effectParam = scheme.secondary,
            empty = scheme.outlineVariant,
            beat = scheme.onSurface.copy(alpha = 0.06f),
            currentRow = scheme.primaryContainer,
            background = scheme.surface,
            headerBackground = scheme.surfaceContainerHigh,
            headerText = scheme.onSurfaceVariant,
        )
    }
}

private typealias TextCache = HashMap<String, TextLayoutResult>

/** Lazily measured per index; rebuilt when font size changes. */
private class LayoutTable(size: Int) {
    val slots = arrayOfNulls<TextLayoutResult>(size)

    inline fun get(index: Int, measure: () -> TextLayoutResult): TextLayoutResult =
        slots[index] ?: measure().also { slots[index] = it }
}

/** The current row stays under a fixed cursor, even at the first and last pattern row. */
@Composable
fun PatternView(
    module: ModuleEntity,
    pattern: PatternData,
    currentRow: () -> Int,
    showRowNumbers: Boolean,
    modifier: Modifier = Modifier,
    colors: PatternColors = rememberDefaultPatternColors(),
    fitChannels: Boolean = false,
    fitDetails: Boolean = true
) {
    var zoom by remember(module) { mutableFloatStateOf(1f) }
    var scrollX by remember(module) { mutableFloatStateOf(0f) }
    BoxWithConstraints(modifier.fillMaxSize()) {
        val landscape = LocalConfiguration.current.screenWidthDp >
            LocalConfiguration.current.screenHeightDp
        val fit = landscape && fitChannels
        val notesOnly = fit && !fitDetails
        val density = LocalDensity.current
        val measurer = rememberTextMeasurer()
        val style = remember { TextStyle(fontSize = 12.sp, fontFamily = FontFamily.Monospace) }
        val headerStyle = remember(style) { style.copy(fontWeight = FontWeight.Bold) }
        val cache = remember(measurer) { TextCache(128) }
        val rows = remember(pattern.numRows, showRowNumbers, measurer) {
            LayoutTable(pattern.numRows)
        }
        val headers = remember(pattern.numChannels, measurer) { LayoutTable(pattern.numChannels) }

        // Measure the characters at the original size, then transform the entire
        // drawing uniformly. Tiny rounded text measurements cannot overlap fields.
        val fields = remember(measurer, density) {
            PatternCellGeometry(
                measurer.measure("C-10", style).size.width.toFloat(),
                measurer.measure("00", style).size.width.toFloat(),
                measurer.measure("F00", style).size.width.toFloat(),
                with(density) { 3.dp.toPx() },
                true,
            )
        }
        val lineHeight = remember(measurer) {
            measurer.measure("C-10", style).size.height.toFloat()
        }
        val rowHeight = maxOf(with(density) { 14.sp.toPx() }, lineHeight)
        val headerHeight = maxOf(rowHeight * 1.5f, lineHeight + 2f)
        val gutter = maxOf(
            with(density) { 26.dp.toPx() },
            measurer.measure("255", style).size.width + fields.gap * 2,
        )
        val gap = with(density) { 6.dp.toPx() }
        val channelWidth = (if (notesOnly) fields.noteWidth else fields.width) + gap
        val minZoom = if (landscape) 0.25f else 0.5f
        val factor = if (fit) {
            PatternViewport.uniformScale(
                constraints.maxWidth.toFloat(),
                gutter + pattern.numChannels * channelWidth,
            )
        } else {
            zoom.coerceIn(minZoom, 4f)
        }
        LaunchedEffect(fit, fitDetails, landscape, pattern.numChannels) {
            scrollX = 0f
        }
        val channelState = rememberUpdatedState(channelWidth)
        val gutterState = rememberUpdatedState(gutter)

        // The pattern changes much less frequently than the playback cursor. In
        // overview mode rasterize the static text off the UI thread once per
        // pattern/scale; each frame only scrolls that image and draws the cursor.
        val fontPx = with(density) { 12.sp.toPx() }
        val rasterSpec = remember(
            factor,
            notesOnly,
            channelWidth,
            rowHeight,
            gap,
            fontPx,
            colors,
            fields
        ) {
            PatternRasterSpec(
                factor,
                notesOnly,
                channelWidth,
                rowHeight,
                gap,
                fontPx,
                colors,
                fields
            )
        }
        val raster by produceState<PatternRaster?>(null, pattern, rasterSpec, fit) {
            value = null
            if (fit) value = renderPatternRaster(pattern, rasterSpec)
        }

        val usableRaster = remember(raster, pattern, rasterSpec, fit) {
            raster?.takeIf { it.pattern == pattern && it.spec == rasterSpec && fit }
        }

        Canvas(
            Modifier.fillMaxSize()
                .clipToBounds()
                .pointerInput(fit, landscape, pattern.numChannels) {
                    detectTransformGestures { _, pan, change, _ ->
                        if (!fit) {
                            zoom = (zoom * change).coerceIn(minZoom, 4f)
                            scrollX = PatternViewport.clampOffset(
                                scrollX + pan.x,
                                size.width.toFloat(),
                                gutterState.value * zoom,
                                channelState.value * zoom,
                                pattern.numChannels,
                            )
                        }
                    }
                }
                .pointerInput(module) {
                    detectTapGestures(onLongPress = {
                        zoom = 1f
                        scrollX = 0f
                    })
                },
        ) {
            if (pattern.numRows <= 0 || pattern.numChannels <= 0 || factor <= 0f) return@Canvas
            val width = size.width / factor
            val height = size.height / factor
            if (height <= headerHeight || width <= gutter) return@Canvas
            val offsetX = if (fit) {
                0f
            } else {
                PatternViewport.clampOffset(
                    scrollX / factor,
                    width,
                    gutter,
                    channelWidth,
                    pattern.numChannels,
                )
            }
            val row = currentRow().coerceIn(0, pattern.numRows - 1)
            val scrollY = headerHeight + PatternViewport.rowOffset(
                row,
                rowHeight,
                height - headerHeight,
            )
            val first = ((headerHeight - scrollY) / rowHeight).toInt().coerceAtLeast(0)
            val last = ((height - scrollY) / rowHeight).toInt().coerceAtMost(pattern.numRows - 1)

            scale(factor, factor, pivot = Offset.Zero) {
                drawRect(colors.background, size = Size(width, height))
                drawRect(colors.headerBackground, size = Size(width, headerHeight))
                drawRect(
                    colors.rowNumberBackground,
                    topLeft = Offset(0f, headerHeight),
                    size = Size(gutter, height - headerHeight),
                )
                clipRect(gutter, 0f, width, headerHeight) {
                    for (ch in 0 until pattern.numChannels) {
                        val x = gutter + ch * channelWidth + offsetX
                        if (x + channelWidth < gutter || x >= width) continue
                        val layout = headers.get(ch) {
                            measurer.measure((ch + 1).toString(), headerStyle)
                        }
                        drawText(
                            layout,
                            colors.headerText,
                            Offset(
                                x + (channelWidth - layout.size.width) / 2f,
                                (headerHeight - layout.size.height) / 2f,
                            ),
                        )
                    }
                }
                clipRect(0f, headerHeight, width, height) {
                    for (r in first..last) {
                        if (r % 4 == 0 && r != row) {
                            drawRect(
                                colors.beat,
                                Offset(gutter, scrollY + r * rowHeight),
                                Size(width - gutter, rowHeight),
                            )
                        }
                    }
                    drawRect(
                        colors.currentRow,
                        Offset(0f, scrollY + row * rowHeight),
                        Size(width, rowHeight),
                    )
                    clipRect(0f, headerHeight, gutter, height) {
                        for (r in first..last) {
                            val layout = rows.get(r) {
                                val label = if (showRowNumbers) r.toString() else "%02X".format(r)
                                measurer.measure(label, style)
                            }
                            drawText(
                                layout,
                                if (r == row) colors.currentRowNumber else colors.rowNumber,
                                Offset(
                                    (gutter - layout.size.width) / 2f,
                                    scrollY + r * rowHeight + (rowHeight - layout.size.height) / 2f,
                                ),
                            )
                        }
                    }
                    clipRect(gutter, headerHeight, width, height) {
                        val image = usableRaster
                        if (image != null) {
                            scale(1f / factor, 1f / factor, pivot = Offset.Zero) {
                                drawImage(
                                    image.bitmap,
                                    topLeft = Offset(gutter * factor, scrollY * factor),
                                )
                            }
                        } else {
                            for (r in first..last) {
                                val y = scrollY + r * rowHeight
                                val rowCells = pattern.cells[r]
                                for (ch in 0 until pattern.numChannels) {
                                    val x = gutter + ch * channelWidth + offsetX
                                    if (x + channelWidth < gutter || x >= width) continue
                                    val cell = rowCells[ch]
                                    val textY = y + (rowHeight - lineHeight) / 2f
                                    if (notesOnly) {
                                        val layout = cached(measurer, cache, cell.noteStr, style)
                                        val tint = patternFieldColor(
                                            colors,
                                            noteOverviewColor(cell, colors),
                                            cell.note <= 0,
                                            r == row,
                                        )
                                        drawText(
                                            layout,
                                            tint,
                                            Offset(
                                                x + (channelWidth - layout.size.width) / 2f,
                                                textY
                                            ),
                                        )
                                    } else {
                                        drawCell(
                                            measurer = measurer,
                                            cache = cache,
                                            cell = cell,
                                            style = style,
                                            colors = colors,
                                            fields = fields,
                                            noteColor = colors.note,
                                            current = r == row,
                                            x = x + gap / 2f,
                                            y = textY,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun noteOverviewColor(cell: NoteCell, colors: PatternColors): Color = when {
    cell.note >= 128 -> colors.effectType

    cell.instrument > 0 -> when ((cell.instrument - 1) % 3) {
        0 -> colors.instrument
        1 -> colors.effectType
        else -> colors.effectParam
    }

    cell.note in 1..127 -> when ((cell.note - 1) % 3) {
        0 -> colors.instrument
        1 -> colors.effectType
        else -> colors.effectParam
    }

    else -> colors.note
}

private data class PatternRasterSpec(
    val factor: Float,
    val notesOnly: Boolean,
    val channelWidth: Float,
    val rowHeight: Float,
    val gap: Float,
    val fontPx: Float,
    val colors: PatternColors,
    val fields: PatternCellGeometry
)

private data class PatternRaster(
    val pattern: PatternData,
    val spec: PatternRasterSpec,
    val bitmap: ImageBitmap
)

private suspend fun renderPatternRaster(
    pattern: PatternData,
    spec: PatternRasterSpec
): PatternRaster? =
    withContext(Dispatchers.Default) {
        val w = ceil(pattern.numChannels * spec.channelWidth * spec.factor).toInt()
        val h = ceil(pattern.numRows * spec.rowHeight * spec.factor).toInt()
        if (w !in 1..8192 || h !in 1..8192 || w.toLong() * h * 4 > 16 * 1024 * 1024) {
            return@withContext null
        }
        val bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = AndroidCanvas(bitmap)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
            typeface = Typeface.MONOSPACE
            textSize = spec.fontPx
        }
        canvas.scale(spec.factor, spec.factor)
        val baseline = (spec.rowHeight - paint.ascent() - paint.descent()) / 2f
        val colors = spec.colors
        val fields = spec.fields
        fun field(text: String, tint: Color, empty: Boolean, x: Float, y: Float) {
            paint.color = (if (empty) colors.empty else tint).toArgb()
            canvas.drawText(text, x, y, paint)
        }
        for (r in 0 until pattern.numRows) {
            ensureActive()
            val y = r * spec.rowHeight + baseline
            for (ch in 0 until pattern.numChannels) {
                val cell = pattern.cells[r][ch]
                val x = ch * spec.channelWidth
                if (spec.notesOnly) {
                    field(
                        cell.noteStr,
                        noteOverviewColor(cell, colors),
                        cell.note <= 0,
                        x + (spec.channelWidth - paint.measureText(cell.noteStr)) / 2f,
                        y,
                    )
                } else {
                    val left = x + spec.gap / 2f
                    field(cell.noteStr, colors.note, cell.note <= 0, left, y)
                    field(
                        cell.instrumentStr,
                        colors.instrument,
                        cell.instrument <= 0,
                        left + fields.instrumentX,
                        y
                    )
                    fun effect(type: String, param: String, empty: Boolean, offset: Float) {
                        field(type, colors.effectType, empty, left + offset, y)
                        field(
                            param,
                            colors.effectParam,
                            empty,
                            left + offset + paint.measureText(type),
                            y
                        )
                    }
                    effect(cell.effectTypeStr, cell.effectParamStr, cell.fxType < 0, fields.effectX)
                    if (fields.hasSecondary && cell.fx2Type >= 0) {
                        effect(cell.effect2TypeStr, cell.effect2ParamStr, false, fields.secondaryX)
                    }
                }
            }
        }
        PatternRaster(pattern, spec, bitmap.asImageBitmap())
    }

private fun patternFieldColor(
    colors: PatternColors,
    color: Color,
    empty: Boolean,
    current: Boolean
): Color = when {
    current && empty -> colors.currentRowNumber.copy(alpha = 0.4f)
    current -> color
    empty -> colors.empty
    else -> color
}

private fun DrawScope.drawCell(
    measurer: TextMeasurer,
    cache: TextCache,
    cell: NoteCell,
    style: TextStyle,
    colors: PatternColors,
    fields: PatternCellGeometry,
    noteColor: Color,
    current: Boolean,
    x: Float,
    y: Float
) {
    fun field(value: String, color: Color, empty: Boolean, offset: Float) {
        drawText(
            textLayoutResult = cached(measurer, cache, value, style),
            color = patternFieldColor(colors, color, empty, current),
            topLeft = Offset(x + offset, y),
        )
    }

    field(cell.noteStr, noteColor, cell.note <= 0, 0f)
    field(cell.instrumentStr, colors.instrument, cell.instrument <= 0, fields.instrumentX)
    fun effect(type: String, param: String, empty: Boolean, offset: Float) {
        field(type, colors.effectType, empty, offset)
        val typeWidth = cached(measurer, cache, type, style).size.width
        field(param, colors.effectParam, empty, offset + typeWidth)
    }
    effect(cell.effectTypeStr, cell.effectParamStr, cell.fxType < 0, fields.effectX)
    if (fields.hasSecondary && cell.fx2Type >= 0) {
        effect(cell.effect2TypeStr, cell.effect2ParamStr, cell.fx2Type < 0, fields.secondaryX)
    }
}

/** Cell strings are precomputed on [NoteCell], so the key is the text itself. */
private fun cached(
    measurer: TextMeasurer,
    cache: TextCache,
    text: String,
    style: TextStyle
): TextLayoutResult = cache.getOrPut(text) { measurer.measure(text, style) }

@Preview(showBackground = true, widthDp = 400, heightDp = 600)
@Composable
private fun PreviewPatternView() {
    val sample = PatternData(
        patternIndex = 0,
        numRows = 64,
        numChannels = 8,
        cells = List(64) { row ->
            List(8) { ch ->
                if (row % 2 == 0 && ch < 4) {
                    NoteCell(
                        note = 37 + (row / 4) % 12,
                        instrument = ch + 1,
                        fxType = if (ch == 0) 0 else -1,
                        fxParam = if (ch == 0) row else -1,
                    )
                } else {
                    NoteCell(fxParam = 0, fxType = 0, instrument = -1, note = -1)
                }
            }.toImmutableList()
        }.toImmutableList(),
    )
    AppTheme {
        Surface(modifier = Modifier.fillMaxSize()) {
            PatternView(
                module = ModuleEntity(),
                pattern = sample,
                currentRow = { 12 },
                showRowNumbers = true
            )
        }
    }
}
