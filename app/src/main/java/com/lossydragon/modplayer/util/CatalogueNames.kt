package com.lossydragon.modplayer.util

import java.text.Normalizer

/** Keep Unicode artist names but replace characters rejected by common Android storage providers. */
internal fun safeDownloadName(name: String): String =
    Normalizer.normalize(name, Normalizer.Form.NFC)
        .map { if (it.isISOControl() || it in "\\/:\"*?<>|") '_' else it }
        .joinToString("")
        .trim().trimEnd('.').ifBlank { "Unknown" }

/** Accent-insensitive search while keeping the original alias for display. */
internal fun catalogueSearchKey(text: String): String =
    Normalizer.normalize(text, Normalizer.Form.NFKD)
        .replace(Regex("\\p{M}+"), "")
        .lowercase()

internal fun artistSearchFallback(query: String): String =
    catalogueSearchKey(query).replace(Regex("[^\\p{L}\\p{N}]+"), " ").trim()
