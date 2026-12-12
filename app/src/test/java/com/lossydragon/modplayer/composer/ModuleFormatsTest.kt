package com.lossydragon.modplayer.composer

import kotlinx.serialization.json.Json
import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class ModuleFormatsTest {
    private fun ByteArray.u8(i: Int) = this[i].toInt() and 255

    private fun ByteArray.le16(i: Int) = u8(i) or (u8(i + 1) shl 8)

    private fun ByteArray.le32(i: Int) = le16(i) or (le16(i + 2) shl 16)

    @Test
    fun eightChannelModRoundTripsWithoutLosingCommandsOrSamples() {
        val project = TrackerProject(bpm = 146).resizeChannels(8)
            .withNote(0, 0, 7, 12, 4)
            .editPattern(0) { it.withEffect(0, 7, 0xc20) }
            .addPattern().withNote(1, 63, 5, 35, 3)
        val original = ModExporter.encode(project)
        assertEquals("8CHN", original.copyOfRange(1080, 1084).decodeToString())
        val imported = ModImporter.decode(original)
        assertEquals(8, imported.channelCount)
        assertEquals(31, imported.instrumentCount)
        assertEquals(146, imported.bpm)
        assertEquals(0xc20, imported.patterns[0].effect(0, 7))
        assertEquals(35, imported.patterns[1].note(63, 5))
        assertArrayEquals(original, ModExporter.encode(imported))
        val restored = Json.decodeFromString<TrackerProject>(Json.encodeToString(imported))
        assertEquals(imported, restored)
        assertFalse(imported.canResizeChannels(4))
        assertTrue(TrackerProject().resizeChannels(32).canResizeChannels(4))
    }

    @Test
    fun sampleOnlyAndInstrumentMemoryArePreserved() {
        val bytes = ModExporter.encode(TrackerProject().copy(sustainEmptyRows = true))
        bytes[1084 + 16 + 2] = 0x20
        bytes[1084 + 32] = 1
        bytes[1084 + 33] = 0xac.toByte()
        val project = ModImporter.decode(bytes)
        assertEquals(2, project.patterns[0].sample(1, 0))
        assertEquals(EMPTY_NOTE, project.patterns[0].note(1, 0))
        assertEquals(12, project.patterns[0].note(2, 0))
        assertEquals(0, project.patterns[0].sample(2, 0))
        assertArrayEquals(bytes, ModExporter.encode(project))
        assertThrows(IllegalArgumentException::class.java) {
            ModImporter.decode(bytes.copyOf(bytes.size - 1))
        }
    }

    @Test
    fun xmHasValidHeaderPatternAndDeltaEncodedSample() {
        val bytes = XmExporter.encode(TrackerProject().withNote(0, 0, 0, 12, 1))
        assertEquals("Extended Module: ", bytes.copyOfRange(0, 17).decodeToString())
        assertEquals(0x104, bytes.le16(58))
        assertEquals(276, bytes.le32(60))
        assertEquals(4, bytes.le16(68))
        assertEquals(1, bytes.le16(70))
        assertEquals(9, bytes.le32(336))
        assertEquals(64, bytes.le16(341))
        assertEquals(49, bytes.u8(345))
        assertEquals(1, bytes.u8(346))
        val instrument = 345 + 64 * 4 * 5
        assertEquals(263, bytes.le32(instrument))
        assertEquals(4096, bytes.le32(instrument + 263))
        val sample = ModExporter.instruments[0].data
        val pcm = bytes.copyOfRange(instrument + 303, instrument + 303 + sample.size)
        var previous = 0
        for (i in pcm.indices) {
            previous = (previous + pcm.u8(i)) and 255
            assertEquals(sample.u8(i), previous)
        }
    }

    @Test
    fun screamAndImpulseHeadersPointAtRealSamplesAndPatterns() {
        val project = TrackerProject().withNote(0, 0, 0, 12, 1)
        val s3m = ScreamExporter.s3m(project)
        assertEquals("SCRM", s3m.copyOfRange(44, 48).decodeToString())
        val sample = s3m.le16(98) * 16
        assertEquals(
            "SCRS",
            s3m.copyOfRange(sample + 76, sample + 80).decodeToString(),
        )
        val pattern = s3m.le16(98 + 8) * 16
        assertEquals(0x40, s3m.u8(pattern + 3))
        assertEquals(1, s3m.u8(pattern + 4))
        val it = ScreamExporter.it(project)
        assertEquals("IMPM", it.copyOfRange(0, 4).decodeToString())
        val sample2 = it.le32(194)
        assertEquals("IMPS", it.copyOfRange(sample2, sample2 + 4).decodeToString())
        val pattern2 = it.le32(194 + 16)
        assertEquals(64, it.le16(pattern2 + 2))
        assertEquals(0x81, it.u8(pattern2 + 8))
        assertEquals(60, it.u8(pattern2 + 10))
        assertThrows(IllegalArgumentException::class.java) {
            ScreamExporter.s3m(project.resizeChannels(17))
        }
    }

    @Test
    fun editablePcmModulesRoundTripInTheirNativeFormats() {
        val source = TrackerProject(bpm = 142, sustainEmptyRows = true)
            .withNote(0, 0, 0, 12, 1)
            .withNote(0, 1, 2, 23, 3)
            .editPattern(0) { it.withEffect(1, 2, 0xc20) }
            .editPattern(0) { it.withEffect(2, 0, 0x448) }
        for (format in listOf(TrackerFormat.XM, TrackerFormat.S3M, TrackerFormat.IT)) {
            val original = format.encode(source)
            val decoded = ModuleImporter.decode(original)
            assertEquals(format, decoded.format)
            assertEquals(source.bpm, decoded.bpm)
            assertEquals(12, decoded.patterns[0].note(0, 0))
            assertEquals(23, decoded.patterns[0].note(1, 2))
            if (format == TrackerFormat.XM) {
                assertEquals(0xc20, decoded.patterns[0].effect(1, 2))
            } else {
                assertEquals(32, decoded.patterns[0].volume(1, 2))
            }
            assertArrayEquals(ModExporter.instruments[2].data, decoded.customSamples[2].pcm)
            assertArrayEquals(original, format.encode(decoded))
        }
    }

    @Test
    fun xmPackedCellsAndLinearFrequencyAreRecognized() {
        val project = TrackerProject(
            sustainEmptyRows = true,
            initialSpeed = 3,
            xmLinearFrequency = true,
        ).withNote(0, 0, 1, 12, 2)
        val raw = XmExporter.encode(project)
        val start = 345
        val count = 64 * 4
        val packed = java.io.ByteArrayOutputStream()
        repeat(count) { i ->
            val cell = raw.copyOfRange(start + i * 5, start + i * 5 + 5)
            var mask = 128
            cell.forEachIndexed { index, value ->
                if (value.toInt() != 0) mask = mask or (1 shl index)
            }
            packed.write(mask)
            cell.forEach { if (it.toInt() != 0) packed.write(it.toInt() and 255) }
        }
        val encoded = packed.toByteArray()
        val header = raw.copyOfRange(0, start)
        header[343] = encoded.size.toByte()
        header[344] = (encoded.size shr 8).toByte()
        val bytes = header + encoded + raw.copyOfRange(start + count * 5, raw.size)
        val imported = ModuleImporter.decode(bytes)
        assertTrue(imported.xmLinearFrequency)
        assertEquals(3, imported.initialSpeed)
        assertEquals(12, imported.patterns[0].note(0, 1))
        assertArrayEquals(raw, XmExporter.encode(imported))
    }

    @Test
    fun nativeVolumeAndEffectCanShareOneCell() {
        val project = TrackerProject(sustainEmptyRows = true)
            .withNote(0, 1, 2, 12, 3)
            .editPattern(0) { it.withEffect(1, 2, 0x448).withVolume(1, 2, 28) }
        for (format in listOf(TrackerFormat.XM, TrackerFormat.S3M, TrackerFormat.IT)) {
            val imported = ModuleImporter.decode(format.encode(project))
            assertEquals(28, imported.patterns[0].volume(1, 2))
            assertEquals(0x448, imported.patterns[0].effect(1, 2))
        }
        assertThrows(IllegalArgumentException::class.java) { ModExporter.encode(project) }
        val block = project.patterns[0].copyBlock(TrackerRange.between(1, 2, 1, 2))
        val copied = project.patterns[0].pasteBlock(2, 0, block, project.instrumentCount)
        assertEquals(28, copied.volume(2, 0))
        assertEquals(0x448, copied.effect(2, 0))
    }

    @Test
    fun native16BitSamplesPreserveEveryByte() {
        val pcm = byteArrayOf(1, 0, 2, 1, 3, -1, 4, 127)
        val sample = SampleAsset.fromPcm("16 bit", pcm, 16)
        val project = TrackerProject(sustainEmptyRows = true)
            .addSample(sample).withNote(0, 0, 1, 12, 5)
        for (format in listOf(TrackerFormat.XM, TrackerFormat.S3M, TrackerFormat.IT)) {
            val original = format.encode(project)
            val decoded = ModuleImporter.decode(original)
            assertEquals(16, decoded.customSamples[4].bitsPerSample)
            assertArrayEquals(pcm, decoded.customSamples[4].nativePcm)
            assertArrayEquals(original, format.encode(decoded))
        }
        assertArrayEquals(
            byteArrayOf(4, 127, 3, -1, 2, 1, 1, 0),
            sample.reverse().nativePcm,
        )
        assertThrows(IllegalArgumentException::class.java) { TrackerFormat.MOD.encode(project) }
    }

    @Test
    fun livePatchOnlyTouchesCompatibleCells() {
        val source = TrackerProject(sustainEmptyRows = true)
        val changed = source.withNote(0, 1, 2, 12, 3)
        val patch = requireNotNull(ModLivePatch.build(source, changed))
        assertEquals(2, patch.cells.size)
        assertEquals(6, patch.cells[0])
        assertArrayEquals(ModExporter.encode(changed), patch.bytes)
        assertEquals(null, ModLivePatch.build(source, changed.copy(bpm = 150)))
        assertEquals(null, ModLivePatch.build(source, changed.resizeChannels(8)))
        assertEquals(
            null,
            ModLivePatch.build(source, changed.editPattern(0) { it.withEffect(1, 2, 0xf06) }),
        )
    }

    @Test
    fun importerRejectsUnrepresentableDataAndTruncation() {
        val xm = XmExporter.encode(TrackerProject())
        xm[74] = 2 // unsupported frequency flags
        assertThrows(IllegalArgumentException::class.java) { ModuleImporter.decode(xm) }
        val it = ScreamExporter.it(TrackerProject())
        it[44] = 5 // instrument mode
        assertThrows(IllegalArgumentException::class.java) { ModuleImporter.decode(it) }
        val s3m = ScreamExporter.s3m(TrackerProject())
        assertThrows(IllegalArgumentException::class.java) {
            ModuleImporter.decode(s3m.copyOf(100))
        }
    }

    @Test
    fun sampleLibraryAndMidiRunningStatus() {
        SampleLibrary.names.indices.forEach { index ->
            assertTrue(SampleLibrary.create(index).pcm.any { it.toInt() != 0 })
        }
        val sample = SampleAsset.fromPcm("Test", byteArrayOf(1, 2, 3, 4, 5, 6))
            .copy(loopStart = 2, loopEnd = 6)
        val reversed = sample.reverse()
        assertEquals(0, reversed.loopStart)
        assertEquals(4, reversed.loopEnd)
        assertArrayEquals(byteArrayOf(6, 5, 4, 3, 2, 1), reversed.pcm)
        val events = mutableListOf<Pair<Int, Boolean>>()
        val parser = MidiNotes { note, pressed -> events.add(note to pressed) }
        val message = byteArrayOf(0x90.toByte(), 60, 100, 64, 100, 60, 0, 64, 0)
        parser.accept(message, 0, 2)
        parser.accept(message, 2, message.size - 2)
        assertEquals(listOf(12 to true, 16 to true, 12 to false, 16 to false), events)
    }

    @Test
    fun nativePatternsKeepExtremePitchesAndVariableRows() {
        for (format in listOf(TrackerFormat.XM, TrackerFormat.IT, TrackerFormat.S3M)) {
            val rows = if (format.variableRows) 192 else 64
            val project = TrackerProject(format = format, sustainEmptyRows = true)
                .editPattern(0) { it.resizeRows(rows) }
                .withNote(0, 0, 0, encodePitch(format.pitchRange.first), 1)
                .withNote(0, rows - 1, 3, encodePitch(format.pitchRange.last), 4)
                .withNote(0, 2, 1, if (format == TrackerFormat.S3M) CUT_NOTE else KEY_OFF_NOTE)
            val bytes = format.encode(project)
            val restored = ModuleImporter.decode(bytes)
            val pattern = restored.patterns[0]
            assertEquals(rows, pattern.rowCount)
            assertEquals(encodePitch(format.pitchRange.first), pattern.note(0, 0))
            assertEquals(encodePitch(format.pitchRange.last), pattern.note(rows - 1, 3))
            val release = if (format == TrackerFormat.S3M) CUT_NOTE else KEY_OFF_NOTE
            assertEquals(release, pattern.note(2, 1))
            assertFalse(pattern.canResizeRows(rows - 1))
            assertArrayEquals(bytes, format.encode(restored))
        }
    }

    @Test
    fun xmEnvelopeAndNativeCommandRoundTrip() {
        val envelope = XmEnvelope(
            points = listOf(
                XmEnvelopePoint(0, 64),
                XmEnvelopePoint(12, 32),
                XmEnvelopePoint(24, 0),
            ),
            enabled = true,
            sustain = 1,
            loopStart = 0,
            loopEnd = 1,
        )
        val settings = XmInstrumentSettings(volume = envelope, fadeout = 512, panning = 200)
        val sample = SampleAsset.fromPcm("Envelope", byteArrayOf(1, 2, 3, 4))
            .copy(xmSettings = settings)
        val command = nativeEffect(TrackerFormat.XM, 16, 42)
        val project = TrackerProject(format = TrackerFormat.XM, sustainEmptyRows = true)
            .addSample(sample)
            .withNote(0, 0, 0, 12, 5)
            .withNote(0, 2, 0, KEY_OFF_NOTE)
            .editPattern(0) { it.withEffect(1, 0, command) }
        val bytes = TrackerFormat.XM.encode(project)
        val imported = ModuleImporter.decode(bytes)
        assertEquals(settings, imported.customSamples[4].xmSettings)
        assertEquals(KEY_OFF_NOTE, imported.patterns[0].note(2, 0))
        assertEquals(command, imported.patterns[0].effect(1, 0))
        assertArrayEquals(bytes, TrackerFormat.XM.encode(imported))
    }

    @Test
    fun stereoPcmAndNativeEffectsArePreservedInScreamAndImpulse() {
        val data = byteArrayOf(1, 2, 3, 4, 5, 6, 7, 8)
        val sample = SampleAsset.fromPcm("Stereo", data, 16, 2)
        for (format in listOf(TrackerFormat.S3M, TrackerFormat.IT)) {
            val command = nativeEffect(format, 9, 35)
            val project = TrackerProject(format = format, sustainEmptyRows = true)
                .addSample(sample)
                .withNote(0, 0, 0, 12, 5)
                .editPattern(0) { it.withEffect(1, 0, command) }
            val bytes = format.encode(project)
            val imported = ModuleImporter.decode(bytes)
            assertEquals(2, imported.customSamples[4].channels)
            assertArrayEquals(data, imported.customSamples[4].nativePcm)
            assertEquals(command, imported.patterns[0].effect(1, 0))
            assertArrayEquals(bytes, format.encode(imported))
        }
        assertThrows(IllegalArgumentException::class.java) {
            TrackerFormat.XM.encode(TrackerProject().addSample(sample))
        }
    }

    @Test
    fun xmMultisampleKeymapRoundTrips() {
        val primary = SampleAsset.fromPcm("Primary", byteArrayOf(1, 2, 3, 4))
        val second = SampleAsset.fromPcm("Second", byteArrayOf(5, 6, 7, 8))
        val settings = XmInstrumentSettings(
            keymap = List(96) { if (it >= 48) 1 else 0 },
            layers = listOf(XmSampleLayer.fromSample(second)),
        )
        val project = TrackerProject(format = TrackerFormat.XM)
            .addSample(primary.copy(xmSettings = settings))
        val bytes = TrackerFormat.XM.encode(project)
        val imported = ModuleImporter.decode(bytes)
        assertEquals(settings, imported.customSamples[4].xmSettings)
        assertArrayEquals(bytes, TrackerFormat.XM.encode(imported))
    }
}
