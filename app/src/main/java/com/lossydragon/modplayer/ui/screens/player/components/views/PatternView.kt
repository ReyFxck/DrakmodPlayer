package com.lossydragon.modplayer.ui.screens.player.components.views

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
import kotlinx.collections.immutable.toImmutableList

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

/** [currentRow] is read inside the draw pass only, so a new row redraws without recomposing. */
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
    var zoom by remember { mutableFloatStateOf(1f) }
    var userOffset by remember { mutableStateOf(Offset.Zero) }
    BoxWithConstraints(modifier.fillMaxSize()) {
        val viewportWidth = constraints.maxWidth
        val landscape = LocalConfiguration.current.screenWidthDp >
            LocalConfiguration.current.screenHeightDp
        val fit = landscape && fitChannels && pattern.numChannels > 0
        LaunchedEffect(fit, fitDetails) {
            userOffset = Offset.Zero
        }

        LaunchedEffect(module) {
            zoom = 1f
            userOffset = Offset.Zero
        }

        val density = LocalDensity.current
        val baseRowHeight = with(density) { 14.sp.toPx() }
        val baseColumnGap = with(density) { 6.dp.toPx() }
        val rowNumberWidth = with(density) { 26.dp.toPx() }

        // Use one scale for glyphs, columns and rows; never stretch characters horizontally.
        val manualZoom = zoom.coerceIn(if (landscape) 0.25f else 0.5f, 4f)
        val scaledRowNumWidth = if (fit) rowNumberWidth else rowNumberWidth * manualZoom
        val fitWidth = PatternViewport.channelWidth(
            viewportWidth.toFloat(),
            scaledRowNumWidth,
            pattern.numChannels,
        )
        val textMeasurer = rememberTextMeasurer()
        val referenceStyle = remember {
            TextStyle(fontSize = 12.sp, fontFamily = FontFamily.Monospace)
        }
        val referenceWidths = remember(textMeasurer) {
            listOf("C-10", "C-10 00", "F00 F00", "C-10 00 F00 F00")
                .map { textMeasurer.measure(it, referenceStyle).size.width.toFloat() }
        }
        val compact = PatternViewport.fitPlan(
            fitWidth,
            fitDetails,
            referenceWidths[0],
            maxOf(referenceWidths[1], referenceWidths[2]),
            referenceWidths[3],
        )
        val fontSize = 12.sp * (if (fit) compact.scale else manualZoom)
        val columnGap = if (fit) 0f else baseColumnGap * manualZoom
        val textCache = remember(fontSize, textMeasurer) { TextCache(128) }

        val baseStyle = remember(fontSize) {
            TextStyle(fontSize = fontSize, fontFamily = FontFamily.Monospace)
        }
        val headerStyle = remember(fontSize) {
            baseStyle.copy(fontWeight = FontWeight.Bold)
        }
        val rowLayouts = remember(pattern.numRows, fontSize, showRowNumbers, textMeasurer) {
            LayoutTable(pattern.numRows)
        }
        val headerLayouts = remember(pattern.numChannels, fontSize, textMeasurer) {
            LayoutTable(pattern.numChannels)
        }

        // Reserve both effect columns consistently across patterns. Whether an individual
        // pattern happens to contain volume-column events must not resize the grid.
        val fields = remember(baseStyle, textMeasurer) {
            val gap = with(density) { fontSize.toPx() } * 0.25f
            val noteWidth = textMeasurer.measure("C-10", baseStyle).size.width.toFloat()
            val insWidth = textMeasurer.measure("00", baseStyle).size.width.toFloat()
            val fxWidth = textMeasurer.measure("F00", baseStyle).size.width.toFloat()
            PatternCellGeometry(noteWidth, insWidth, fxWidth, gap, true)
        }
        val channelWidth = if (fit) fitWidth else fields.width + columnGap
        val detailLines = if (fit) compact.lines else 1
        val lineHeight = remember(baseStyle, textMeasurer) {
            textMeasurer.measure("C-10", baseStyle).size.height.toFloat()
        }
        val rowHeight = maxOf(
            baseRowHeight * (if (fit) compact.scale else manualZoom),
            lineHeight * detailLines + (if (detailLines > 1) 1f else 0f),
        )
        val headerHeight = maxOf(
            baseRowHeight * (if (fit) compact.scale else manualZoom) * 1.5f,
            lineHeight + 2f,
        )

        // Keep the compact view's instrument identity even when all columns are visible.
        // Carry the last explicit instrument within this pattern for notes using memory.
        val compactInstruments = remember(pattern, fit) {
            if (!fit) return@remember emptyArray<IntArray>()
            val last = IntArray(pattern.numChannels)
            Array(pattern.numRows) { row ->
                IntArray(pattern.numChannels) { channel ->
                    val instrument = pattern.cells[row][channel].instrument
                    if (instrument > 0) last[channel] = instrument
                    last[channel].takeIf { it > 0 } ?: channel + 1
                }
            }
        }
        val compactPalette = remember(colors) {
            listOf(colors.instrument, colors.effectType, colors.effectParam, colors.note)
        }

        val channelWidthState = rememberUpdatedState(channelWidth)
        val rowNumWidthState = rememberUpdatedState(scaledRowNumWidth)

        Canvas(
            modifier = Modifier
                .fillMaxSize()
                .clipToBounds()
                .pointerInput(pattern.numChannels, fit, landscape) {
                    detectTransformGestures { _, pan, gestureZoom, _ ->
                        if (!fit) {
                            val minZoom = if (landscape) 0.25f else 0.5f
                            zoom = (zoom * gestureZoom).coerceIn(minZoom, 4f)
                        }
                        val cw = channelWidthState.value
                        val rnw = rowNumWidthState.value
                        val minX = ((size.width - rnw) - pattern.numChannels * cw)
                            .coerceAtMost(0f)
                        userOffset = Offset(
                            if (fit) 0f else (userOffset.x + pan.x).coerceIn(minX, 0f),
                            if (fit) 0f else userOffset.y + pan.y
                        )
                    }
                }
                .pointerInput(Unit) {
                    detectTapGestures(
                        onLongPress = {
                            zoom = 1f
                            userOffset = Offset.Zero
                        }
                    )
                }
        ) {
            if (pattern.numRows == 0 || pattern.numChannels == 0 || channelWidth <= 0f ||
                size.height <= headerHeight || size.width <= scaledRowNumWidth
            ) {
                return@Canvas
            }

            val offsetX = if (fit) {
                0f
            } else {
                PatternViewport.clampOffset(
                    userOffset.x,
                    size.width,
                    scaledRowNumWidth,
                    channelWidth,
                    pattern.numChannels,
                )
            }
            val row = currentRow().coerceIn(0, pattern.numRows - 1)

            drawRect(
                color = colors.background,
                size = size
            )
            drawRect(
                color = colors.headerBackground,
                topLeft = Offset.Zero,
                size = Size(size.width, headerHeight)
            )

            // Channel header labels
            clipRect(
                left = scaledRowNumWidth,
                top = 0f,
                right = size.width,
                bottom = headerHeight
            ) {
                for (ch in 0 until pattern.numChannels) {
                    val cellX = scaledRowNumWidth + ch * channelWidth + offsetX
                    if (cellX + channelWidth < 0 || cellX > size.width) continue
                    val layout = headerLayouts.get(ch) {
                        textMeasurer.measure((ch + 1).toString(), headerStyle)
                    }
                    drawText(
                        textLayoutResult = layout,
                        color = colors.headerText,
                        topLeft = Offset(
                            cellX + (channelWidth - columnGap - layout.size.width) / 2f,
                            (headerHeight - layout.size.height) / 2f
                        )
                    )
                }
            }

            val gridHeight = size.height - headerHeight
            val scrollY = headerHeight + PatternViewport.rowOffset(
                row,
                pattern.numRows,
                rowHeight,
                gridHeight,
                userOffset.y,
            )

            val firstRow = ((headerHeight - scrollY) / rowHeight).toInt()
                .coerceAtLeast(0)
            val lastRow = ((size.height - scrollY) / rowHeight).toInt()
                .coerceAtMost(pattern.numRows - 1)

            // Row number column background
            drawRect(
                color = colors.rowNumberBackground,
                topLeft = Offset(0f, headerHeight),
                size = Size(scaledRowNumWidth, size.height - headerHeight)
            )

            // Beat tints (every 4 rows)
            clipRect(scaledRowNumWidth, headerHeight, size.width, size.height) {
                for (r in firstRow..lastRow) {
                    if (r % 4 == 0) {
                        drawRect(
                            color = colors.beat,
                            topLeft = Offset(scaledRowNumWidth, r * rowHeight + scrollY),
                            size = Size(size.width - scaledRowNumWidth, rowHeight)
                        )
                    }
                }
            }

            // Current row highlight
            clipRect(top = headerHeight) {
                drawRect(
                    color = colors.currentRow,
                    topLeft = Offset(0f, row * rowHeight + scrollY),
                    size = Size(size.width, rowHeight)
                )
            }

            // Row numbers
            clipRect(0f, headerHeight, scaledRowNumWidth, size.height) {
                for (r in firstRow..lastRow) {
                    val rowY = r * rowHeight + scrollY
                    val layout = rowLayouts.get(r) {
                        val text = if (showRowNumbers) r.toString() else "%02X".format(r)
                        textMeasurer.measure(text, baseStyle)
                    }
                    drawText(
                        textLayoutResult = layout,
                        color = if (r == row) colors.currentRowNumber else colors.rowNumber,
                        topLeft = Offset(
                            (scaledRowNumWidth - layout.size.width) / 2f,
                            rowY + (rowHeight - layout.size.height) / 2f
                        )
                    )
                }
            }

            // Cell data
            clipRect(scaledRowNumWidth, headerHeight, size.width, size.height) {
                for (r in firstRow..lastRow) {
                    val rowY = r * rowHeight + scrollY
                    val rowCells = pattern.cells[r]
                    for (ch in 0 until pattern.numChannels) {
                        val cellX = scaledRowNumWidth + ch * channelWidth + offsetX
                        if (cellX + channelWidth < 0 || cellX > size.width) continue
                        val cell = rowCells[ch]
                        val noteColor = if (fit && cell.note > 0) {
                            compactPalette[(compactInstruments[r][ch] - 1) % compactPalette.size]
                        } else {
                            colors.note
                        }
                        val isCurrent = r == row
                        if (fit && (!fitDetails || detailLines == 2)) {
                            // Fit all channels without squash transforms or 3–4 giant rows.
                            // The first line is note + instrument, the second both effects.
                            val top = rowY + (rowHeight - lineHeight * detailLines) / 2f
                            val center = cellX + channelWidth / 2f
                            fun text(
                                value: String,
                                tint: Color,
                                empty: Boolean,
                                x: Float,
                                y: Float
                            ) {
                                val layout = cached(textMeasurer, textCache, value, baseStyle)
                                drawText(
                                    textLayoutResult = layout,
                                    color = patternFieldColor(colors, tint, empty, isCurrent),
                                    topLeft = Offset(x, y),
                                )
                            }
                            if (fitDetails) {
                                val topWidth =
                                    fields.noteWidth + fields.gap + fields.instrumentWidth
                                val effectWidth = 2 * fields.effectWidth + fields.gap
                                val firstX = center - topWidth / 2f
                                val secondX = center - effectWidth / 2f
                                text(cell.noteStr, noteColor, cell.note <= 0, firstX, top)
                                text(
                                    cell.instrumentStr,
                                    colors.instrument,
                                    cell.instrument <= 0,
                                    firstX + fields.instrumentX,
                                    top,
                                )
                                text(
                                    cell.effectText,
                                    colors.effectType,
                                    cell.fxType < 0,
                                    secondX,
                                    top + lineHeight,
                                )
                                text(
                                    cell.effect2Text,
                                    colors.effectParam,
                                    cell.fx2Type < 0,
                                    secondX + fields.effectWidth + fields.gap,
                                    top + lineHeight,
                                )
                            } else {
                                val width = cached(textMeasurer, textCache, cell.noteStr, baseStyle)
                                    .size.width
                                text(
                                    cell.noteStr,
                                    noteColor,
                                    cell.note <= 0,
                                    center - width / 2f,
                                    top
                                )
                            }
                        } else {
                            drawCell(
                                measurer = textMeasurer,
                                cache = textCache,
                                cell = cell,
                                style = baseStyle,
                                colors = colors,
                                fields = fields,
                                noteColor = noteColor,
                                current = isCurrent,
                                x = cellX + if (fit) (channelWidth - fields.width) / 2f else 0f,
                                y = rowY + (rowHeight - lineHeight) / 2f,
                            )
                        }
                    }
                }
            }
        }
    }
}

private fun patternFieldColor(
    colors: PatternColors,
    color: Color,
    empty: Boolean,
    current: Boolean
): Color = when {
    current && empty -> colors.currentRowNumber.copy(alpha = 0.4f)
    current -> lerp(color, colors.currentRowNumber, 0.55f)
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
    if (fields.hasSecondary) {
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
