package com.lossydragon.modplayer.util

import java.text.Normalizer

private val entityPattern = Regex("&(#(?:[xX][0-9a-fA-F]+|[0-9]+)|[A-Za-z][A-Za-z0-9]+);")
private val namedEntities = mapOf(
    "amp" to "&", "quot" to "\"", "apos" to "'", "lt" to "<", "gt" to ">",
    "nbsp" to " ", "ndash" to "–", "mdash" to "—", "lsquo" to "‘", "rsquo" to "’",
    "ldquo" to "“", "rdquo" to "”", "hellip" to "…", "copy" to "©", "reg" to "®",
    "trade" to "™", "euro" to "€", "bull" to "•", "times" to "×", "divide" to "÷",
) + (
    "Agrave Aacute Acirc Atilde Auml Aring AElig Ccedil Egrave Eacute Ecirc Euml " +
        "Igrave Iacute Icirc Iuml ETH Ntilde Ograve Oacute Ocirc Otilde Ouml times Oslash " +
        "Ugrave Uacute Ucirc Uuml Yacute THORN szlig " +
        "agrave aacute acirc atilde auml aring aelig ccedil egrave eacute ecirc euml " +
        "igrave iacute icirc iuml eth ntilde ograve oacute ocirc otilde ouml divide oslash " +
        "ugrave uacute ucirc uuml yacute thorn yuml"
    ).split(' ').mapIndexed { index, name -> name to (192 + index).toChar().toString() }

/** XML metadata may contain a second layer of HTML escaping. Never interpret literal tags. */
internal fun decodeCatalogueText(text: String): String {
    var decoded = text
    repeat(2) {
        val next = entityPattern.replace(decoded) { match ->
            val entity = match.groupValues[1]
            val code = when {
                entity.startsWith("#x", ignoreCase = true) ->
                    entity.substring(2).toIntOrNull(16)

                entity.startsWith("#") -> entity.substring(1).toIntOrNull()

                else -> null
            }
            if (code != null && Character.isValidCodePoint(code) &&
                code !in 0xD800..0xDFFF && !Character.isISOControl(code)
            ) {
                String(Character.toChars(code))
            } else {
                namedEntities[entity] ?: match.value
            }
        }
        if (next == decoded) return decoded
        decoded = next
    }
    return decoded
}

/** Keep Unicode artist names but replace characters rejected by common Android storage providers. */
internal fun safeDownloadName(name: String): String =
    Normalizer.normalize(decodeCatalogueText(name), Normalizer.Form.NFC)
        .map { if (it.isISOControl() || it in "\\/:\"*?<>|") '_' else it }
        .joinToString("")
        .trim().trimEnd('.').ifBlank { "Unknown" }

/** Accent-insensitive search while keeping the original alias for display. */
internal fun catalogueSearchKey(text: String): String =
    Normalizer.normalize(decodeCatalogueText(text), Normalizer.Form.NFKD)
        .replace(Regex("\\p{M}+"), "")
        .lowercase()

internal fun artistSearchFallback(query: String): String =
    catalogueSearchKey(query).replace(Regex("[^\\p{L}\\p{N}]+"), " ").trim()

/** Try the exact Unicode spelling first, then bounded alternatives only for empty results. */
internal fun catalogueQueryVariants(query: String): List<String> {
    val exact = Normalizer.normalize(decodeCatalogueText(query.trim()), Normalizer.Form.NFC)
    val straight = exact.replace('’', '\'').replace('‘', '\'')
        .replace('“', '"').replace('”', '"')
    val words = artistSearchFallback(straight)
    val encoded = straight.replace("&", "&amp;").replace("'", "&#039;")
        .replace("\"", "&quot;").replace("<", "&lt;").replace(">", "&gt;")
    return listOf(exact, query.trim(), straight, encoded, words)
        .filter { it.isNotBlank() }.distinct().take(5)
}
