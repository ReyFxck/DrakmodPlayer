package com.lossydragon.modplayer.data

import com.lossydragon.modplayer.model.DiscoveryArtist
import com.lossydragon.modplayer.model.DiscoveryPlay
import com.lossydragon.modplayer.model.Module
import com.lossydragon.modplayer.player.TrackBookmark
import com.lossydragon.modplayer.player.TrackDecorationBackup
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** Explicit allowlist; never serializes the preference stores wholesale. */
@Serializable
data class LibrarySettings(
    val themeMode: String,
    val amoled: Boolean,
    val themeStyle: String,
    val themeColor: Int,
    val composerOrientation: String,
    val playerView: Int,
    val rowNumbers: Boolean,
    val shuffle: Boolean,
    val subsongs: Boolean,
    val crossfade: Boolean,
    val preciseSeek: Boolean,
    val autoResume: Boolean,
    val offlineCatalogue: Boolean
)

@Serializable
data class LibraryBackup(
    val version: Int = 1,
    val favorites: List<Module>,
    val artists: List<DiscoveryArtist>,
    val plays: List<DiscoveryPlay>,
    val presets: List<RadioPreset>,
    val bookmarks: List<TrackBookmark>,
    val settings: LibrarySettings,
    val playlists: PlaylistExport,
    val smartRules: List<SmartPlaylistRule> = emptyList(),
    val decorations: TrackDecorationBackup = TrackDecorationBackup()
)

internal val libraryBackupJson = Json {
    ignoreUnknownKeys = true
    prettyPrint = true
}

internal fun parseLibraryBackup(text: String): LibraryBackup {
    require(text.length <= 20 * 1024 * 1024) { "Backup is too large" }
    return libraryBackupJson.decodeFromString<LibraryBackup>(text).also {
        val validRules = it.smartRules.all { rule ->
            rule.name.length in 1..80 && rule.query.length <= 120 &&
                rule.limit in 1..1000 && rule.maxKb >= 0
        }
        require(it.smartRules.size <= 100 && validRules) { "Invalid smart playlist rules" }
        it.decorations.validate()
        require(it.version == 1 && it.playlists.version == 1) { "Unsupported backup version" }
        require(
            it.favorites.size <= 1000 && it.artists.size <= 500 && it.plays.size <= 500 &&
                it.presets.size <= 50 && it.bookmarks.size <= 2000 &&
                it.playlists.playlists.size <= 2000 &&
                it.playlists.playlists.sumOf { p -> p.entries.size.toLong() } <= 100_000L
        ) { "Backup limits exceeded" }
        require(
            it.plays.all { p ->
                p.starts in 0..1_000_000 && p.yearlyStarts.size <= 10 &&
                    p.monthlyStarts.size <= 120 &&
                    p.yearlyStarts.values.all { n -> n in 0..1_000_000 } &&
                    p.monthlyStarts.values.all { n -> n in 0..1_000_000 }
            }
        ) { "Invalid listening history" }
        require(
            it.bookmarks.all { b -> b.positionMs in 0..Int.MAX_VALUE.toLong() && b.sequence >= 0 }
        )
    }
}
