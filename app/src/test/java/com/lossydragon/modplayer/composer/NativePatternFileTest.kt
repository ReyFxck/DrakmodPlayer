package com.lossydragon.modplayer.composer

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test

class NativePatternFileTest {
    private fun ByteArray.word(at: Int, n: Int) {
        this[at] = n.toByte()
        this[at + 1] = (n shr 8).toByte()
    }

    private fun ByteArray.dword(at: Int, n: Int) {
        word(at, n)
        word(at + 2, n shr 16)
    }

    private fun ByteArray.signature(at: Int, value: String) {
        value.encodeToByteArray().copyInto(this, at)
    }

    @Test
    fun xmRetainsOpaqueTailAndOtherPattern() {
        val source = ByteArray(380)
        source.signature(0, "Extended Module: ")
        source.word(58, 0x104)
        source.dword(60, 276)
        source.word(68, 1)
        source.word(70, 2)
        source.dword(336, 9)
        source.word(341, 2)
        source.word(343, 6)
        byteArrayOf(49, 2, 0x40, 0x35, 0x12, 0x80.toByte()).copyInto(source, 345)
        source.dword(351, 9)
        source.word(356, 1)
        source.word(358, 1)
        source[360] = 0x80.toByte()
        for (i in 361 until source.size) source[i] = i.toByte()
        val file = NativePatternFile.open(source)
        assertArrayEquals(source, file.export(emptyMap()))
        val old = file.pattern(0)
        val change = old.cell(0, 0).copy(note = 50)
        val edited = file.export(mapOf(0 to old.withCell(0, 0, change)))
        val reopened = NativePatternFile.open(edited)
        assertEquals(change, reopened.pattern(0).cell(0, 0))
        assertEquals(old.cell(1, 0), reopened.pattern(0).cell(1, 0))
        assertEquals(file.pattern(1), reopened.pattern(1))
        assertArrayEquals(source.copyOfRange(351, source.size), edited.takeLast(29).toByteArray())
    }

    @Test
    fun itReuseRemainsCorrectAfterEditingFirstNote() {
        val source = ByteArray(256)
        source.signature(0, "IMPM")
        source.word(38, 1)
        source.dword(192, 208)
        val packed = byteArrayOf(
            0x81.toByte(), 15, 24, 3, 40, 6, 12, 0,
            0x81.toByte(), 0xf0.toByte(), 0,
        )
        source.word(208, packed.size)
        source.word(210, 2)
        packed.copyInto(source, 216)
        source[255] = 99
        val file = NativePatternFile.open(source)
        assertArrayEquals(source, file.export(emptyMap()))
        val original = file.pattern(0)
        assertEquals(original.cell(0, 0), original.cell(1, 0))
        val change = original.cell(0, 0).copy(note = 25)
        val edited = file.export(mapOf(0 to original.withCell(0, 0, change)))
        val reopened = NativePatternFile.open(edited).pattern(0)
        assertEquals(change, reopened.cell(0, 0))
        assertEquals(original.cell(1, 0), reopened.cell(1, 0))
        assertArrayEquals(
            source.copyOfRange(196, source.size),
            edited.copyOfRange(196, source.size)
        )
    }

    @Test
    fun s3mPreservesOtherChannelsAndSampleBytes() {
        val source = ByteArray(224)
        source.signature(44, "SCRM")
        source.word(36, 1)
        source.word(96, 7)
        val packed = byteArrayOf(0xe0.toByte(), 0x40, 2, 32, 6, 12, 0) + ByteArray(63)
        source.word(112, packed.size + 2)
        packed.copyInto(source, 114)
        source[223] = 99
        val file = NativePatternFile.open(source)
        assertArrayEquals(source, file.export(emptyMap()))
        val original = file.pattern(0)
        val change = original.cell(0, 0).copy(note = 0x41)
        val edited = file.export(mapOf(0 to original.withCell(0, 0, change)))
        val reopened = NativePatternFile.open(edited).pattern(0)
        assertEquals(change, reopened.cell(0, 0))
        assertEquals(original.cell(0, 1), reopened.cell(0, 1))
        assertArrayEquals(source.copyOfRange(98, source.size), edited.copyOfRange(98, source.size))
    }
}
