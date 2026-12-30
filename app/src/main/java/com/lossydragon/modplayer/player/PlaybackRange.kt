package com.lossydragon.modplayer.player

import kotlinx.serialization.Serializable

data class PlaybackRange(val startMs: Long? = null, val endMs: Long? = null)

internal fun validPlaybackRange(start: Long, end: Long, duration: Long): Boolean =
    start >= 0 && end > start && end - start >= 250 && end <= duration - 150

@Serializable
data class TrackBookmark(
    val path: String,
    val sequence: Int,
    val positionMs: Long,
    val title: String
)
