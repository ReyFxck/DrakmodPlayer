package com.lossydragon.modplayer.data

import io.ktor.client.HttpClient
import io.ktor.client.plugins.timeout
import io.ktor.client.request.HttpRequestBuilder
import io.ktor.client.request.prepareGet
import io.ktor.client.statement.HttpResponse
import io.ktor.http.HttpHeaders
import java.net.URI

private const val MAX_REDIRECTS = 8

internal fun moduleDownloadUri(url: String): URI {
    val parsed = URI(url.substringBefore('#')).normalize()
    // Some catalogue entries still advertise HTTP. Attempt HTTPS, never cleartext.
    val uri = if (parsed.scheme.equals("http", true)) {
        URI("https:" + parsed.toASCIIString().substringAfter(':'))
    } else {
        parsed
    }
    require(uri.scheme.equals("https", true) && !uri.host.isNullOrBlank()) {
        "Module downloads require HTTPS"
    }
    require(uri.userInfo == null) { "Unexpected credentials in download address" }
    return uri
}

internal fun redirectedModuleUri(current: URI, location: String?): URI {
    require(!location.isNullOrBlank()) { "Download redirect has no destination" }
    return moduleDownloadUri(current.resolve(location).toASCIIString())
}

private sealed interface DownloadHop<out T> {
    data class Redirect(val uri: URI) : DownloadHop<Nothing>
    data class Complete<T>(val value: T) : DownloadHop<T>
}

/**
 * Stream only the final successful response. The dedicated client disables automatic redirects
 * and does not carry the ModArchive API key or default API URL.
 */
internal suspend fun <T> HttpClient.withModuleResponse(
    url: String,
    requestTimeout: Long = 30_000,
    socketTimeout: Long = 30_000,
    configure: HttpRequestBuilder.() -> Unit = {},
    consume: suspend (HttpResponse) -> T
): T {
    var current = moduleDownloadUri(url)
    val visited = mutableSetOf<URI>()
    repeat(MAX_REDIRECTS + 1) { attempt ->
        require(visited.add(current)) { "Download redirect loop" }
        val hop = prepareGet(current.toASCIIString()) {
            if (attempt == 0) configure()
            timeout {
                requestTimeoutMillis = requestTimeout
                socketTimeoutMillis = socketTimeout
            }
        }.execute { response ->
            when (val status = response.status.value) {
                301, 302, 303, 307, 308 -> DownloadHop.Redirect(
                    redirectedModuleUri(current, response.headers[HttpHeaders.Location]),
                )

                200 -> DownloadHop.Complete(consume(response))

                else -> error("Module request failed (HTTP $status)")
            }
        }
        when (hop) {
            is DownloadHop.Redirect -> current = hop.uri
            is DownloadHop.Complete -> return hop.value
        }
    }
    error("Too many download redirects")
}

internal fun unsupportedModuleMessage(filename: String, prefix: ByteArray): String {
    val text = prefix.toString(Charsets.US_ASCII).trimStart()
    return when {
        prefix.size >= 4 && prefix[0] == 'M'.code.toByte() &&
            prefix[1] == 'U'.code.toByte() && prefix[2] == 'S'.code.toByte() &&
            prefix[3] == 0x1a.toByte() ->
            "This is a Doom MUS score, not a tracker module; it needs a different decoder"

        text.startsWith("<!doctype html", true) || text.startsWith("<html", true) ->
            "The download server returned an HTML page instead of a module"

        else -> "Neither OpenMPT nor libxmp recognizes $filename as a playable tracker module"
    }
}
