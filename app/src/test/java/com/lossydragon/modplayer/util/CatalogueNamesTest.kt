package com.lossydragon.modplayer.util

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class CatalogueNamesTest {
    @Test
    fun storageNamesPreserveUnicodeAndReplaceInvalidCharacters() {
        assertEquals("João_A_B", safeDownloadName("João/A:B"))
        assertEquals("Unknown", safeDownloadName(".."))
        assertEquals("a_b.xm", safeDownloadName("a?b.xm"))
        assertEquals("João", safeDownloadName("Joa\u0303o"))
    }

    @Test
    fun artistQueryCanFallBackWithoutAccentsOrPunctuation() {
        assertEquals("joao", catalogueSearchKey("João"))
        assertEquals("joao a b", artistSearchFallback("João/A&B"))
    }
}
