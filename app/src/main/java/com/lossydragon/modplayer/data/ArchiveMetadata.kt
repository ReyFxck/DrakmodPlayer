package com.lossydragon.modplayer.data

import com.lossydragon.modplayer.model.ArtistResult
import com.lossydragon.modplayer.model.Module
import com.lossydragon.modplayer.model.ModuleResult
import com.lossydragon.modplayer.model.SearchListResult
import com.lossydragon.modplayer.model.TypeResult
import com.lossydragon.modplayer.util.decodeCatalogueText

internal fun Module.decodedArchiveMetadata(): Module = copy(
    songtitle = decodeCatalogueText(songtitle),
    filename = decodeCatalogueText(filename),
    genretext = decodeCatalogueText(genretext),
    artistInfo = artistInfo.copy(
        artist = artistInfo.artist.map { it.copy(alias = decodeCatalogueText(it.alias)) },
        guessed_artist = artistInfo.guessed_artist.copy(
            alias = artistInfo.guessedArtistList.map(::decodeCatalogueText),
        ),
    ),
)

/** Preserve IDs, addresses, descriptions with markup, and other non-display values. */
@Suppress("UNCHECKED_CAST")
internal fun <T : TypeResult> T.decodedArchiveResult(): T = when (this) {
    is ModuleResult -> copy(module = module.decodedArchiveMetadata())

    is SearchListResult -> copy(module = module.map { it.decodedArchiveMetadata() })

    is ArtistResult -> copy(
        items = items.copy(item = listItems.map { it.copy(alias = decodeCatalogueText(it.alias)) }),
    )

    else -> this
} as T
