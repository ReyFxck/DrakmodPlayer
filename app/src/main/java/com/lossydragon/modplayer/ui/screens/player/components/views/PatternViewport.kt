package com.lossydragon.modplayer.ui.screens.player.components.views

/** Layout math shared by the fit-to-width note overview and horizontal scrolling. */
internal object PatternViewport {
    fun channelWidth(viewport: Float, rowNumberWidth: Float, channels: Int): Float =
        if (channels > 0) ((viewport - rowNumberWidth) / channels).coerceAtLeast(0f) else 0f

    fun clampOffset(
        offset: Float,
        viewport: Float,
        rowNumberWidth: Float,
        channelWidth: Float,
        channels: Int
    ): Float {
        val min = (viewport - rowNumberWidth - channelWidth * channels).coerceAtMost(0f)
        return offset.coerceIn(min, 0f)
    }
}
