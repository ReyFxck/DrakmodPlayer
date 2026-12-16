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
import androidx.compose.ui.layout.onSizeChanged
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

/** Lazily measured per index; recreated with the font size so no string keys are built per frame. */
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
    fitChannels: Boolean = false
) {
    var zoom by remember { mutableFloatStateOf(1f) }
    var userOffset by remember { mutableStateOf(Offset.Zero) }
    var viewportWidth by remember { mutableIntStateOf(0) }
    val landscape = LocalConfiguration.current.screenWidthDp >
        LocalConfiguration.current.screenHeightDp
    val fit = landscape && fitChannels && pattern.numChannels > 0
    LaunchedEffect(fit) {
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
        with(density) { (fitWidth / 2.25f).toSp().value.coerceIn(3f, 10f).sp }
    } else {
        12.sp * verticalZoom
    }
    val rowHeight = baseRowHeight * verticalZoom
    val columnGap = if (fit) 0f else baseColumnGap * zoom
    val headerHeight = rowHeight * 1.5f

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

    val fullChannelWidth = remember(
        fontSize,
        horizontalScale,
        textMeasurer,
        columnGap,
    ) {
        textMeasurer.measure("C-10 01 F00", baseStyle).size.width.toFloat() + columnGap
    }
    val channelWidth = if (fit) fitWidth else fullChannelWidth

    // The compact view drops the INS/FX columns, not their visual identity.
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
        modifier = modifier
            .fillMaxSize()
            .clipToBounds()
            .onSizeChanged { viewportWidth = it.width }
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
        clipRect(left = scaledRowNumWidth, top = 0f, right = size.width, bottom = headerHeight) {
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
                    if (fit) {
                        val cell = rowCells[ch]
                        val layout = cached(textMeasurer, textCache, cell.noteStr, baseStyle)
                        clipRect(
                            left = cellX,
                            top = rowY,
                            right = cellX + channelWidth,
                            bottom = rowY + rowHeight,
                        ) {
                            drawText(
                                textLayoutResult = layout,
                                color = if (cell.note <= 0) {
                                    colors.empty
                                } else {
                                    val instrument = compactInstruments[r][ch]
                                    val paletteIndex = (instrument - 1) % compactPalette.size
                                    val tint = compactPalette[paletteIndex]
                                    if (r == row) {
                                        lerp(tint, colors.currentRowNumber, 0.55f)
                                    } else {
                                        tint
                                    }
                                },
                                topLeft = Offset(
                                    cellX + (channelWidth - layout.size.width) / 2f,
                                    rowY + (rowHeight - layout.size.height) / 2f,
                                ),
                            )
                        }
                    } else {
                        drawCell(
                            measurer = textMeasurer,
                            cache = textCache,
                            cell = rowCells[ch],
                            style = baseStyle,
                            colors = colors,
                            x = cellX,
                            y = rowY,
                        )
                    }
                }
            }
        }
    }
}

private fun DrawScope.drawCell(
    measurer: TextMeasurer,
    cache: TextCache,
    cell: NoteCell,
    style: TextStyle,
    colors: PatternColors,
    x: Float,
    y: Float
) {
    val gap = style.fontSize.toPx() * 0.25f * (style.textGeometricTransform?.scaleX ?: 1f)

    // note
    val noteLayout = cached(measurer, cache, cell.noteStr, style)
    drawText(
        textLayoutResult = noteLayout,
        color = if (cell.note <= 0) colors.empty else colors.note,
        topLeft = Offset(x, y)
    )

    // instrument
    val insX = x + noteLayout.size.width + gap
    val insLayout = cached(measurer, cache, cell.instrumentStr, style)
    drawText(
        textLayoutResult = insLayout,
        color = if (cell.instrument <= 0) colors.empty else colors.instrument,
        topLeft = Offset(insX, y)
    )

    // TODO apply secondary affect to view
    // effect — fall back to the secondary slot (volume column) when the primary is empty
    val fxX = insX + insLayout.size.width + gap
    val showSecondary = cell.fxType < 0 && cell.fx2Type >= 0
    if (cell.fxType < 0 && !showSecondary) {
        drawText(
            textLayoutResult = cached(measurer, cache, "...", style),
            color = colors.empty,
            topLeft = Offset(fxX, y)
        )
    } else {
        val typeStr = if (showSecondary) cell.effect2TypeStr else cell.effectTypeStr
        val paramStr = if (showSecondary) cell.effect2ParamStr else cell.effectParamStr
        val typeLayout = cached(measurer, cache, typeStr, style)
        drawText(
            textLayoutResult = typeLayout,
            color = colors.effectType,
            topLeft = Offset(fxX, y)
        )
        drawText(
            textLayoutResult = cached(measurer, cache, paramStr, style),
            color = colors.effectParam,
            topLeft = Offset(fxX + typeLayout.size.width, y)
        )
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
