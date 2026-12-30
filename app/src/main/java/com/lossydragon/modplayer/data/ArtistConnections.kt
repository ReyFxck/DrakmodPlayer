package com.lossydragon.modplayer.data

import com.lossydragon.modplayer.model.Module
import com.lossydragon.modplayer.model.discoveryKey

internal data class CreditArtist(val key: String, val name: String)
internal data class CreditLink(val artist: CreditArtist, val tracks: List<Module>)

/** Only documented co-credits from known catalogue entries; no inferred social relationships. */
internal fun creditsFor(module: Module): List<CreditArtist> =
    module.artistInfo.artist.mapNotNull { artist ->
        val alias = artist.alias.trim()
        if (alias.isEmpty()) {
            null
        } else {
            val id = artist.id.takeIf { it > 0 }?.toString() ?: alias.lowercase()
            CreditArtist("${module.downloadRoot}:$id", alias)
        }
    }.distinctBy { it.key }

internal fun collaborators(center: CreditArtist, tracks: List<Module>): List<CreditLink> {
    val linked = linkedMapOf<CreditArtist, MutableList<Module>>()
    for (track in tracks.distinctBy { it.discoveryKey }) {
        val artists = creditsFor(track)
        if (artists.none { it.key == center.key }) continue
        for (artist in artists.filterNot { it.key == center.key }) {
            val existing = linked.keys.firstOrNull { it.key == artist.key } ?: artist
            linked.getOrPut(existing) { mutableListOf() }.add(track)
        }
    }
    return linked.map { (artist, songs) -> CreditLink(artist, songs) }
        .sortedByDescending { it.tracks.size }
}
