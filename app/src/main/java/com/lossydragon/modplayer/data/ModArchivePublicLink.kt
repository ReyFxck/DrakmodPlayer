package com.lossydragon.modplayer.data

import com.lossydragon.modplayer.model.Module
import java.net.URI
import java.net.URLDecoder

/**
 * Resolve a single user-supplied public module link. No XML API call, scraping, credentials,
 * guessed IDs or bulk download. Rebuild the URL with only the official host and numeric ID.
 */
internal fun publicModArchiveLink(input: String): Module? = runCatching {
    val raw = input.trim()
    require(raw.length in 1..2000)
    val uri = URI(raw.substringBefore('#'))
    require(uri.scheme.equals("https", true) || uri.scheme.equals("http", true))
    require(uri.userInfo == null && uri.port == -1)
    val host = uri.host?.lowercase()
    require(host in setOf("modarchive.org", "www.modarchive.org", "api.modarchive.org"))
    val params = uri.rawQuery.orEmpty().split('&').mapNotNull { param ->
        val key = param.substringBefore('=')
        val value = param.substringAfter('=', "")
        if (key.isNotEmpty()) key to value else null
    }

    fun single(key: String): String? =
        params.filter { it.first == key }.singleOrNull()?.second

    val idText = when {
        uri.path == "/downloads.php" && host == "api.modarchive.org" -> single("moduleid")

        uri.path in setOf("/", "/index.php") && host != "api.modarchive.org" &&
            single("request") == "view_by_moduleid" -> single("query")

        else -> null
    }
    require(idText != null && idText.all { it in '0'..'9' })
    val id = idText.toInt()
    require(id > 0)
    val fragment = raw.substringAfter('#', "")
    val titleName = URLDecoder.decode(fragment.replace("+", "%2B"), "UTF-8")
        .takeIf {
            it.isNotBlank() && it.length <= 240 && it != "." && it != ".." &&
                it.none { ch -> ch == '/' || ch == '\\' || ch.isISOControl() }
        }
    val name = titleName?.let { "$id-$it" } ?: "module-$id.tracker"
    Module(
        id = id,
        filename = name,
        songtitle = titleName?.substringBeforeLast('.') ?: "Module #$id",
        format = name.substringAfterLast('.', "TRACKER").uppercase(),
        url = "https://api.modarchive.org/downloads.php?moduleid=$id",
        infopage = "https://modarchive.org/index.php?request=view_by_moduleid&query=$id",
    )
}.getOrNull()
