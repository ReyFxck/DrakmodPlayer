package com.lossydragon.modplayer.data

import com.lossydragon.modplayer.db.entity.ModuleEntity
import org.junit.Assert.assertEquals
import org.junit.Test

class SmartPlaylistRuleTest {
    @Test
    fun filtersSizesFormatsAndDuplicatePaths() {
        fun file(name: String, extension: String, size: Long) = ModuleEntity(
            filename = name,
            filePath = name,
            fileExtension = extension,
            fileSize = size,
            isValidModule = true
        )
        val first = file("test-a", "xm", 1024)
        val second = file("test-b", "XM", 2048)
        val files = listOf(
            second,
            first,
            first,
            file("test-c", "xm", 4096),
            file("test-d", "it", 1024),
            file("other", "xm", 512),
            file("test-unknown", "xm", 0)
        )
        val rule = SmartPlaylistRule(
            query = "TEST",
            format = "XM",
            maxKb = 2,
            order = "Smallest"
        )
        assertEquals(listOf(first, second), rule.matches(files))
        assertEquals(listOf(first), rule.copy(limit = 1).matches(files))
    }
}
