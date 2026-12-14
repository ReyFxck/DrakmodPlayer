package com.lossydragon.modplayer.data

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

class ModArchivePublicLinkTest {
    @Test
    fun directLinkDownloadsWithoutCredentialsAndKeepsFilename() {
        val module = publicModArchiveLink(
            "https://api.modarchive.org/downloads.php?moduleid=42#My%20Song+Mix.xm",
        )!!
        assertEquals(42, module.id)
        assertEquals("My Song+Mix", module.songtitle)
        assertEquals("42-My Song+Mix.xm", module.downloadFilename)
        assertEquals("https://api.modarchive.org/downloads.php?moduleid=42", module.downloadUrl)
        assertEquals("TheModArchive", module.downloadRoot)
    }

    @Test
    fun modulePageUsesStableNameEvenWithoutFilenameOrApiKey() {
        val module = publicModArchiveLink(
            "https://modarchive.org/index.php?request=view_by_moduleid&query=42",
        )!!
        assertEquals("module-42.tracker", module.downloadFilename)
        assertEquals("https://api.modarchive.org/downloads.php?moduleid=42", module.downloadUrl)
    }

    @Test
    fun rejectsOtherHostsAndAmbiguousIds() {
        listOf(
            "https://api.modarchive.org.evil.invalid/downloads.php?moduleid=42",
            "https://api.modarchive.org@evil.invalid/downloads.php?moduleid=42",
            "https://api.modarchive.org/downloads.php?moduleid=42&moduleid=43",
            "https://api.modarchive.org/downloads.php?moduleid=-1",
            "https://api.modarchive.org/xml-tools.php?request=random",
        ).forEach { assertNull(publicModArchiveLink(it)) }
    }

    @Test
    fun doesNotForwardExtraQueryOrPathInFragment() {
        val module = publicModArchiveLink(
            "https://api.modarchive.org/downloads.php?moduleid=42&extra=ignored#../bad.xm",
        )!!
        assertEquals("module-42.tracker", module.downloadFilename)
        assertEquals("https://api.modarchive.org/downloads.php?moduleid=42", module.downloadUrl)
    }
}
