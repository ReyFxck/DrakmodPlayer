package com.lossydragon.modplayer.util

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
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

    @Test
    fun decodesNestedEntitiesButPreservesLiteralSymbols() {
        assertEquals("Can't play", decodeCatalogueText("Can&amp;#039;t play"))
        assertEquals("João & Éva", decodeCatalogueText("Jo&atilde;o &amp; &#xC9;va"))
        assertEquals("A<B> & C", decodeCatalogueText("A<B> & C"))
        assertEquals("&#xD800; &unknown;", decodeCatalogueText("&#xD800; &unknown;"))
        assertEquals("João_A", safeDownloadName("Jo&atilde;o/A"))
    }

    @Test
    fun searchesKeepExactUnicodeBeforeOtherSpellings() {
        val variants = catalogueQueryVariants("João & Ana’s Song")
        assertEquals("João & Ana’s Song", variants.first())
        assertTrue("João & Ana's Song" in variants)
        assertTrue("joao ana s song" in variants)
        assertTrue("João &amp; Ana&#039;s Song" in variants)
    }
}
