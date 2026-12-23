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
import androidx.compose.ui.text.style.TextGeometricTransform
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

        val verticalZoom = if (fit) 0.85f else zoom.coerceIn(0.5f, 3f)
        val horizontalScale = if (fit) 1f else zoom / verticalZoom
        val scaledRowNumWidth = if (fit) rowNumberWidth else rowNumberWidth * zoom
        val fitWidth = PatternViewport.channelWidth(
            viewportWidth.toFloat(),
            scaledRowNumWidth,
            pattern.numChannels,
        )
        val fontSize = if (fit && viewportWidth > 0) {
            with(density) { (fitWidth / 3f).toSp().value.coerceIn(2f, 10f).sp }
        } else {
            12.sp * verticalZoom
        }
        val columnGap = if (fit) 0f else baseColumnGap * zoom

        val textMeasurer = rememberTextMeasurer()
        val textCache = remember(fontSize, horizontalScale) { TextCache(128) }

        val baseStyle = remember(fontSize, horizontalScale) {
            TextStyle(
                fontSize = fontSize,
                fontFamily = FontFamily.Monospace,
                textGeometricTransform = TextGeometricTransform(scaleX = horizontalScale),
            )
        }
        val headerStyle = remember(fontSize, horizontalScale) {
            TextStyle(
                fontSize = fontSize,
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.Bold,
                textGeometricTransform = TextGeometricTransform(scaleX = horizontalScale),
            )
        }
        val rowLayouts = remember(pattern.numRows, fontSize, horizontalScale, showRowNumbers) {
            LayoutTable(pattern.numRows)
        }
        val headerLayouts = remember(pattern.numChannels, fontSize, horizontalScale) {
            LayoutTable(pattern.numChannels)
        }

        val hasSecondary = remember(pattern) {
            pattern.cells.any { cells -> cells.any { it.fx2Type >= 0 } }
        }
        val reserveSecondary = (fit && fitDetails) || hasSecondary
        val fields = remember(baseStyle, textMeasurer, reserveSecondary) {
            val gap = with(density) { fontSize.toPx() } * 0.25f * horizontalScale
            val noteWidth = textMeasurer.measure("C-10", baseStyle).size.width.toFloat()
            val insWidth = textMeasurer.measure("00", baseStyle).size.width.toFloat()
            val fxWidth = textMeasurer.measure("F00", baseStyle).size.width.toFloat()
            PatternCellGeometry(noteWidth, insWidth, fxWidth, gap, reserveSecondary)
        }
        val channelWidth = if (fit) fitWidth else fields.width + columnGap
        val stacked = fit && fitDetails && fitWidth < fields.width
        val detailLines = PatternViewport.detailLineCount(stacked, reserveSecondary)
        val lineHeight = remember(baseStyle, textMeasurer) {
            textMeasurer.measure("C-10", baseStyle).size.height.toFloat()
        }
        val rowHeight = maxOf(
            baseRowHeight * verticalZoom,
            lineHeight * detailLines + if (stacked) with(density) { 1.dp.toPx() } else 0f,
        )
        val headerHeight = maxOf(baseRowHeight * verticalZoom * 1.5f, lineHeight)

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
                            userOffset.y + pan.y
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
            val scrollY = -(row * rowHeight - gridHeight / 2f + rowHeight / 2f) +
                userOffset.y + headerHeight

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
                        if (fit && (!fitDetails || stacked)) {
                            clipRect(
                                left = cellX,
                                top = rowY,
                                right = cellX + channelWidth,
                                bottom = rowY + rowHeight,
                            ) {
                                // On very narrow screens each field occupies its own line.
                                // Scale long values rather than cropping them.
                                val top = rowY + (rowHeight - lineHeight * detailLines) / 2f
                                fun drawField(
                                    value: String,
                                    color: Color,
                                    empty: Boolean,
                                    line: Int
                                ) {
                                    val layout = cached(textMeasurer, textCache, value, baseStyle)
                                    val textScale = (
                                        channelWidth /
                                            layout.size.width.coerceAtLeast(1)
                                        )
                                        .coerceAtMost(1f)
                                    val center = cellX + channelWidth / 2f
                                    val tint = patternFieldColor(colors, color, empty, isCurrent)
                                    scale(
                                        scaleX = textScale,
                                        scaleY = 1f,
                                        pivot = Offset(center, top)
                                    ) {
                                        drawText(
                                            textLayoutResult = layout,
                                            color = tint,
                                            topLeft = Offset(
                                                center - layout.size.width / 2f,
                                                top + lineHeight * line,
                                            ),
                                        )
                                    }
                                }
                                drawField(cell.noteStr, noteColor, cell.note <= 0, 0)
                                if (fitDetails) {
                                    drawField(
                                        cell.instrumentStr,
                                        colors.instrument,
                                        cell.instrument <= 0,
                                        1
                                    )
                                    drawField(
                                        cell.effectText,
                                        colors.effectType,
                                        cell.fxType < 0,
                                        2
                                    )
                                    if (hasSecondary) {
                                        drawField(
                                            cell.effect2Text,
                                            colors.effectParam,
                                            cell.fx2Type < 0,
                                            3
                                        )
                                    }
                                }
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
