package com.lossydragon.modplayer.data

import com.lossydragon.modplayer.util.catalogueSearchKey

/** Mod Archive's public numeric genre identifiers, cross-checked against ProTrackR's
 * ModArchive API helper reference (https://rdrr.io/cran/ProTrackR/src/R/10ModArchiveHelpers.r).
 * These are catalogue metadata identifiers, not an inferred musical classification. */
internal val archiveGenres = mapOf(
    48 to "Alternative", 38 to "Gothic", 103 to "Grunge", 37 to "Metal - Extreme",
    36 to "Metal (general)", 35 to "Punk", 54 to "Chiptune", 55 to "Demo Style",
    53 to "One Hour Compo", 106 to "Chillout", 2 to "Electronic - Ambient",
    9 to "Electronic - Breakbeat", 3 to "Electronic - Dance",
    6 to "Electronic - Drum and Bass", 40 to "Electronic - Gabber",
    39 to "Electronic - Hardcore", 10 to "Electronic - House", 99 to "Electronic - IDM",
    34 to "Electronic - Industrial", 60 to "Electronic - Jungle",
    101 to "Electronic - Minimal", 100 to "Electronic - Other",
    11 to "Electronic - Progressive", 65 to "Electronic - Rave", 7 to "Electronic - Techno",
    1 to "Electronic (general)", 63 to "Trance - Acid", 67 to "Trance - Dream",
    66 to "Trance - Goa", 64 to "Trance - Hard", 85 to "Trance - Progressive",
    70 to "Trance - Tribal", 71 to "Trance (general)", 74 to "Big Band", 19 to "Blues",
    30 to "Jazz - Acid", 31 to "Jazz - Modern", 29 to "Jazz (general)", 75 to "Swing",
    105 to "Bluegrass", 20 to "Classical", 45 to "Comedy", 18 to "Country",
    46 to "Experimental", 52 to "Fantasy", 21 to "Folk", 102 to "Fusion",
    28 to "Medieval", 44 to "New Ages", 50 to "Orchestral", 41 to "Other", 59 to "Piano",
    49 to "Religious", 43 to "Soundtrack", 47 to "Spiritual", 8 to "Video Game",
    76 to "Vocal Montage", 42 to "World", 56 to "Ballad", 58 to "Disco",
    107 to "Easy Listening", 32 to "Funk", 62 to "Pop - Soft", 61 to "Pop - Synth",
    12 to "Pop (general)", 14 to "Rock - Hard", 15 to "Rock - Soft", 13 to "Rock (general)",
    72 to "Christmas", 82 to "Halloween", 22 to "Hip-Hop", 26 to "R and B",
    27 to "Reggae", 24 to "Ska", 25 to "Soul",
)

internal fun archiveGenreId(name: String): Int =
    archiveGenres.entries.firstOrNull {
        catalogueSearchKey(it.value) == catalogueSearchKey(name)
    }?.key
        ?: 0
