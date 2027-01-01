package com.lossydragon.modplayer.model

import androidx.compose.runtime.*
import com.lossydragon.modplayer.core.Constants
import com.lossydragon.modplayer.util.decodeCatalogueText
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.Transient
import nl.adaptivity.xmlutil.serialization.*

/**
 * XML models for the ModArchive API.
 * Deserialized via `kotlinx.serialization` with xmlutil.
 * API reference: https://modarchive.org/index.php?xml-api
 */

interface TypeResult {
    val error: String?
    val results: Int
    val sponsor: Sponsor
    val totalpages: Int
}

interface ResultItem {
    val date: String
    val id: Int
    val timestamp: Long
}

@Immutable
@Serializable
@SerialName("modarchive")
data class ModuleResult(
    @XmlElement override val error: String? = null,
    @XmlElement override val results: Int = 0,
    @XmlElement override val sponsor: Sponsor = Sponsor(),
    @XmlElement override val totalpages: Int = 0,
    @XmlElement val module: Module = Module()
) : TypeResult {
    @Transient
    val hasSponsor: Boolean = sponsor.details.text.isNotBlank()
}

@Immutable
@Serializable
@SerialName("modarchive")
data class SearchListResult(
    @XmlElement override val error: String? = null,
    @XmlElement override val results: Int = 0,
    @XmlElement override val sponsor: Sponsor = Sponsor(),
    @XmlElement override val totalpages: Int = 0,
    @XmlSerialName("module", "", "") val module: List<Module> = emptyList()
) : TypeResult

@Suppress("PropertyName")
@Immutable
@Serializable
@SerialName("modarchive")
data class ArtistResult(
    @XmlElement override val error: String? = null,
    @XmlElement override val results: Int = 0,
    @XmlElement override val sponsor: Sponsor = Sponsor(),
    @XmlElement override val totalpages: Int = 0,
    @XmlElement val items: Items = Items(),
    @XmlElement val total_results: Int = 0
) : TypeResult {
    val listItems: List<Item>
        get() = items.item
}

@Immutable
@Serializable
@SerialName("module")
data class Module(
    @XmlElement override val date: String = "",
    @XmlElement override val id: Int = 0,
    @XmlElement override val timestamp: Long = 0L,
    @XmlElement val bytes: Int = 0,
    @XmlElement val channels: Int = 0,
    @XmlElement val comment: String = "",
    @XmlElement val favourites: Favourites = Favourites(),
    @XmlElement val featured: Featured = Featured(),
    @XmlElement val filename: String = "",
    @XmlElement val format: String = "",
    @XmlElement val genreid: Int = 0,
    @XmlElement val genretext: String = "",
    @XmlElement val hash: String = "",
    @XmlElement val hidetext: Int = 0,
    @XmlElement val hits: Int = 0,
    @XmlElement val infopage: String = "",
    @XmlElement val instruments: String = "",
    @XmlElement val license: License = License(),
    @XmlElement val size: String = "",
    @XmlElement val songtitle: String = "",
    @XmlElement val url: String = "",
    @XmlElement val catalogue: String = "",
    @XmlElement val localStarts: Int = 0,
    @XmlElement val durationMs: Int = 0,
    @XmlElement val instrumentCount: Int = 0,
    @XmlSerialName("artist_info", "", "")
    @XmlElement val artistInfo: ArtistInfo = ArtistInfo(),
    @XmlSerialName("overall_ratings", "", "")
    @XmlElement val overallRatings: OverallRatings = OverallRatings()
) : ResultItem {
    val downloadUrl: String
        get() {
            val source = url.trim()
            // Scene.org's automatic mirror can redirect to FTP or cleartext HTTP.
            // Fetch directly from the official HTTPS archive without changing catalogue IDs/history URLs.
            val scenePrefix = "https://files.scene.org/get/"
            return if (source.startsWith(scenePrefix)) {
                "https://archive.scene.org/pub/" + source.removePrefix(scenePrefix)
            } else {
                source
            }
        }
    val downloadRoot: String
        get() = when {
            catalogue == "Local" -> "Local"
            catalogue == "Demozoo" -> "Demozoo"
            url.startsWith("https://modland.com/") -> "Modland"
            url.startsWith("https://files.scene.org/") -> "Scene.org"
            else -> "TheModArchive"
        }
    val downloadFilename: String
        get() = if (downloadRoot == "TheModArchive" && '#' in url) {
            decodeCatalogueText(filename.ifBlank { url.substringAfter('#') })
        } else {
            filename
        }
    val artist: String
        get() = artistInfo.artist.firstOrNull()
            ?.alias
            ?.let(::decodeCatalogueText)
            ?.trim()
            ?: artistInfo.guessedArtistList.firstOrNull()?.let(::decodeCatalogueText)?.trim()
            ?: Constants.UNKNOWN_ARTIST
}

@Suppress("PropertyName")
@Immutable
@Serializable
@SerialName("item")
data class Item(
    @XmlElement override val date: String = "",
    @XmlElement override val id: Int = 0,
    @XmlElement override val timestamp: Long = 0,
    @XmlElement val alias: String = "",
    @XmlElement val imageurl: String = "",
    @XmlElement val imageurl_icon: String = "",
    @XmlElement val imageurl_thumb: String = "",
    @XmlElement val isartist: String = "",
    @XmlElement val lastseen: String = "",
    @XmlElement val profile: String = ""
) : ResultItem

@Immutable
@Serializable
@SerialName("sponsor")
data class Sponsor(
    @XmlElement val details: SponsorDetails = SponsorDetails()
)

@Immutable
@Serializable
@SerialName("details")
data class SponsorDetails(
    @XmlElement val image: String = "",
    @XmlElement val imagehtml: String = "",
    @XmlElement val link: String = "",
    @XmlElement val text: String = ""
)

@Immutable
@Serializable
@SerialName("featured")
data class Featured(
    @XmlElement val date: String = "",
    @XmlElement val state: String = "",
    @XmlElement val timestamp: String = ""
)

@Immutable
@Serializable
@SerialName("favourites")
data class Favourites(
    @XmlElement val favoured: Int = 0,
    @XmlElement val myfav: Int = 0
)

@Suppress("PropertyName")
@Immutable
@Serializable
@SerialName("overall_ratings")
data class OverallRatings(
    @XmlElement val comment_rating: Double = 0.0,
    @XmlElement val comment_total: Int = 0,
    @XmlElement val review_rating: Int = 0,
    @XmlElement val review_total: Int = 0
)

@Immutable
@Serializable
@SerialName("license")
data class License(
    @XmlElement val deedurl: String = "",
    @XmlElement val description: String = "",
    @XmlElement val imageurl: String = "",
    @XmlElement val legalurl: String = "",
    @XmlElement val licenseid: String = "",
    @XmlElement val title: String = ""
)

@Suppress("PropertyName")
@Immutable
@Serializable
@SerialName("artist_info")
data class ArtistInfo(
    @XmlElement val artists: Int = 0,
    @XmlElement val guessed_artist: GuessedArtists = GuessedArtists(),
    @XmlElement val guessed_artists: Int = 0,
    @XmlSerialName("artist", "", "") val artist: List<Artist> = emptyList()
) {
    val guessedArtistList: List<String>
        get() = guessed_artist.alias
}

@Immutable
@Serializable
@SerialName("guessed_artist")
data class GuessedArtists(
    @XmlSerialName("alias", "", "") val alias: List<String> = emptyList()
)

@Suppress("PropertyName")
@Immutable
@Serializable
@SerialName("artist")
data class Artist(
    @XmlElement val alias: String = "",
    @XmlElement val id: Int = 0,
    @XmlElement val imageurl: String = "",
    @XmlElement val imageurl_icon: String = "",
    @XmlElement val imageurl_thumb: String = "",
    @XmlElement val module_data: ModuleData = ModuleData(),
    @XmlElement val profile: String = ""
)

@Suppress("PropertyName")
@Immutable
@Serializable
@SerialName("module_data")
data class ModuleData(
    @XmlElement val module_description: String = ""
)

@Immutable
@Serializable
@SerialName("items")
data class Items(
    @XmlSerialName("item", "", "") val item: List<Item> = emptyList()
)

/** Do not collide across catalogues whose numeric IDs are unrelated. */
internal val Module.discoveryKey: String
    get() = if (downloadRoot == "TheModArchive" && id > 0) {
        "modarchive:$id"
    } else {
        url
    }
