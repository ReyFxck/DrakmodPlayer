package com.lossydragon.modplayer.data

import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class ModuleHttpTest {
    @Test
    fun followsSceneMirrorRedirectWithoutDecodingPath() = runBlocking {
        val requested = mutableListOf<String>()
        val engine = MockEngine { request ->
            requested += request.url.toString()
            when (requested.size) {
                1 -> respond(
                    "",
                    HttpStatusCode.Found,
                    headersOf(HttpHeaders.Location, "/mirror/Acid%20Filter.med"),
                )

                2 -> respond(
                    "",
                    HttpStatusCode.TemporaryRedirect,
                    headersOf(HttpHeaders.Location, "https://mirror.example/Acid%20Filter.med"),
                )

                else -> respond("MED DATA", HttpStatusCode.OK)
            }
        }
        HttpClient(engine) {
            followRedirects = false
            expectSuccess = false
        }.use { client ->
            val data = client.withModuleResponse(
                "https://files.scene.org/get/Acid%20Filter.med",
            ) { it.bodyAsText() }
            assertEquals("MED DATA", data)
        }
        assertEquals(
            listOf(
                "https://files.scene.org/get/Acid%20Filter.med",
                "https://files.scene.org/mirror/Acid%20Filter.med",
                "https://mirror.example/Acid%20Filter.med",
            ),
            requested,
        )
    }

    @Test
    fun rejectsRedirectLoopsAndNeverDowngradesToCleartext() {
        val start = moduleDownloadUri("https://files.scene.org/get/song.med#song.med")
        assertEquals(
            "https://files.scene.org/get/song.med",
            start.toString(),
        )
        assertEquals(
            "https://mirror.example/song.med",
            redirectedModuleUri(start, "http://mirror.example/song.med").toString(),
        )
        assertThrows(IllegalArgumentException::class.java) {
            redirectedModuleUri(start, "ftp://mirror.example/song.med")
        }
        val engine = MockEngine {
            respond("", HttpStatusCode.Found, headersOf(HttpHeaders.Location, start.toString()))
        }
        HttpClient(engine) {
            followRedirects = false
            expectSuccess = false
        }.use { client ->
            assertThrows(IllegalArgumentException::class.java) {
                runBlocking {
                    client.withModuleResponse(start.toString()) { error("Unexpected body") }
                }
            }
        }
    }

    @Test
    fun identifiesDoomMusAndHtmlWithoutClaimingTrackerSupport() {
        val doom = byteArrayOf(0x4d, 0x55, 0x53, 0x1a)
        assertTrue(unsupportedModuleMessage("music.mus", doom).contains("Doom MUS"))
        assertTrue(
            unsupportedModuleMessage("song.med", "<html>".toByteArray()).contains("HTML"),
        )
        assertTrue(
            unsupportedModuleMessage("unknown.mus", byteArrayOf(1, 2)).contains("bundled decoders"),
        )
        assertEquals("MUS", sceneModule("/music/unknown.mus", 1234)?.format)
    }
}
