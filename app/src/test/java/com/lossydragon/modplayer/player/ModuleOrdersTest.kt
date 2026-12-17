package com.lossydragon.modplayer.player

import org.junit.Assert.*
import org.junit.Test

class ModuleOrdersTest {
    @Test
    fun modAndXmPreserveOriginalOrderIncludingRepeatedPatterns() {
        val mod = ByteArray(1084)
        "M.K.".toByteArray().copyInto(mod, 1080)
        mod[950] = 4
        byteArrayOf(3, 1, 3, 0).copyInto(mod, 952)
        assertEquals(listOf(3, 1, 3, 0), readModuleOrders(mod.inputStream()))
        val xm = ByteArray(336)
        "Extended Module: ".toByteArray().copyInto(xm)
        xm[64] = 3
        byteArrayOf(0, 254.toByte(), 255.toByte()).copyInto(xm, 80)
        assertEquals(listOf(0, 254, 255), readModuleOrders(xm.inputStream()))
    }

    @Test
    fun s3mItMarkersDoNotBecomePatternsAndTruncationIsRejected() {
        val it = ByteArray(196)
        "IMPM".toByteArray().copyInto(it)
        it[32] = 4
        byteArrayOf(2, 254.toByte(), 4, 255.toByte()).copyInto(it, 192)
        assertEquals(listOf(2, -1, 4, -2), readModuleOrders(it.inputStream()))
        assertNull(readModuleOrders(it.copyOf(195).inputStream()))
        assertNull(readModuleOrders(ByteArray(1084).inputStream()))
    }
}
