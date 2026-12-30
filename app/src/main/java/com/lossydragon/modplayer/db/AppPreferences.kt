package com.lossydragon.modplayer.db

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.lossydragon.modplayer.BuildConfig
import com.lossydragon.modplayer.data.DemozooCredential
import com.lossydragon.modplayer.data.LibraryBackup
import com.lossydragon.modplayer.data.LibrarySettings
import com.lossydragon.modplayer.data.ModArchiveCredential
import com.lossydragon.modplayer.data.PlaylistExport
import com.lossydragon.modplayer.data.RadioPreset
import com.lossydragon.modplayer.data.updateRadioPresets
import com.lossydragon.modplayer.db.entity.ModuleEntity
import com.lossydragon.modplayer.model.DiscoveryArtist
import com.lossydragon.modplayer.model.DiscoveryPlay
import com.lossydragon.modplayer.model.Module
import com.lossydragon.modplayer.model.discoveryKey
import com.lossydragon.modplayer.model.discoveryMetadata
import com.lossydragon.modplayer.player.TrackBookmark
import com.lossydragon.renderer.Player
import com.lossydragon.renderer.RenderingBackend
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import timber.log.Timber

/** The cheap, frequently-updated half of the persisted queue. */
data class PlaybackState(
    val index: Int,
    val positionMs: Long,
    val repeat: Int,
    val shuffle: Boolean
)

data class QueueState(val json: String, val playback: PlaybackState) {
    fun decodeModules(): List<ModuleEntity> = Json.decodeFromString(json)
}

// On-disk identifier: renaming it resets every setting and forgets the music folder unless migrated.
private val Context.dataStore by preferencesDataStore(
    name = "xmp_prefs",
    corruptionHandler = ReplaceFileCorruptionHandler {
        Timber.e("Preferences corrupted, resetting.")
        emptyPreferences()
    }
)

/** Own file: an edit rewrites its whole store, and playback state is saved every few seconds. */
private val Context.queueStore by preferencesDataStore(
    name = "queue",
    corruptionHandler = ReplaceFileCorruptionHandler { emptyPreferences() }
)

/** Favorites change independently of the frequently rewritten playback preferences. */
private val Context.discoveryStore by preferencesDataStore(
    name = "discovery_favorites",
    corruptionHandler = ReplaceFileCorruptionHandler { emptyPreferences() }
)

/** materialkolor PaletteStyle names in the enum order older builds persisted as an ordinal. */
private val LEGACY_PALETTE_STYLES = listOf(
    "TonalSpot", "Neutral", "Vibrant", "Expressive", "Rainbow",
    "FruitSalad", "Monochrome", "Fidelity", "Content",
)

/** Maps a legacy PaletteStyle ordinal to its name, or [AppPreferences.DEFAULT_THEME_STYLE]. */
fun legacyPaletteStyleName(ordinal: Int?): String =
    ordinal?.let { LEGACY_PALETTE_STYLES.getOrNull(it) } ?: AppPreferences.DEFAULT_THEME_STYLE

// Open so tests can substitute in-memory behaviour for the methods [ModPlayer] depends on.
open class AppPreferences(context: Context) {

    companion object {
        const val DEFAULT_THEME_STYLE = "Rainbow" // Accents UI element with gray-ish background
        const val DEFAULT_THEME_COLOR: Int = 0xFF660099.toInt() // Purple

        const val THEME_MODE_DARK = "dark"
        const val THEME_MODE_LIGHT = "light"
        const val THEME_MODE_AUTO = "auto"
        const val DEFAULT_THEME_MODE = THEME_MODE_DARK
    }

    private val dataStore: DataStore<Preferences> = context.dataStore
    private val queueStore: DataStore<Preferences> = context.queueStore
    private val discoveryStore: DataStore<Preferences> = context.discoveryStore

    private fun <T> flow(key: Preferences.Key<T>, default: T): Flow<T> =
        dataStore.data.map { it[key] ?: default }.distinctUntilChanged()

    private fun <T> flowNullable(key: Preferences.Key<T>): Flow<T?> =
        dataStore.data.map { it[key] }.distinctUntilChanged()

    private suspend fun <T> get(key: Preferences.Key<T>, default: T): T =
        dataStore.data.first()[key] ?: default

    private suspend fun <T> set(key: Preferences.Key<T>, value: T) =
        dataStore.edit { it[key] = value }

    suspend fun resetAll() {
        dataStore.edit { it.clear() }
        queueStore.edit { it.clear() }
        discoveryStore.edit { it.clear() }
    }

    private val demozooKey = stringPreferencesKey("demozoo_key_ciphertext")

    fun getUserDemozooKeyFlow(): Flow<String> = flow(demozooKey, "")
        .map(DemozooCredential::decrypt)
        .flowOn(Dispatchers.IO)

    fun getDemozooKeyFlow(): Flow<String> =
        getUserDemozooKeyFlow().map {
            it.ifBlank { BuildConfig.DEMOZOO_API_KEY }
        }.distinctUntilChanged()

    suspend fun getDemozooKey(): String = getDemozooKeyFlow().first()

    suspend fun setDemozooKey(value: String) {
        val encrypted = withContext(Dispatchers.IO) { DemozooCredential.encrypt(value) }
        set(demozooKey, encrypted)
    }

    private val favoritesJson = stringPreferencesKey("favorites")

    private fun decodeFavorites(json: String?): List<Module> = try {
        if (json.isNullOrBlank()) emptyList() else Json.decodeFromString(json)
    } catch (e: Exception) {
        Timber.w(e, "Unable to read discovery favorites")
        emptyList()
    }

    fun getDiscoveryFavoritesFlow(): Flow<List<Module>> =
        discoveryStore.data.map { decodeFavorites(it[favoritesJson]) }.distinctUntilChanged()

    suspend fun toggleDiscoveryFavorite(module: Module) {
        discoveryStore.edit { preferences ->
            val current = decodeFavorites(preferences[favoritesJson])
            val key = module.discoveryKey
            val updated = if (current.any { it.discoveryKey == key }) {
                current.filterNot { it.discoveryKey == key }
            } else {
                require(current.size < 1000) { "Favorite limit reached (1000)" }
                listOf(module.discoveryMetadata()) + current
            }
            preferences[favoritesJson] = Json.encodeToString(updated)
        }
    }

    private val artistFavoritesJson = stringPreferencesKey("artist_favorites")
    private val playsJson = stringPreferencesKey("discovery_plays")

    private inline fun <reified T> decodeList(value: String?): List<T> =
        runCatching<List<T>> {
            if (value.isNullOrBlank()) emptyList() else Json.decodeFromString<List<T>>(value)
        }.getOrDefault(emptyList())

    private val bookmarksJson = stringPreferencesKey("track_bookmarks")

    fun bookmarksFlow(): Flow<List<TrackBookmark>> = discoveryStore.data
        .map { decodeList<TrackBookmark>(it[bookmarksJson]) }.distinctUntilChanged()

    suspend fun saveBookmark(bookmark: TrackBookmark) {
        discoveryStore.edit { prefs ->
            val bookmarks = decodeList<TrackBookmark>(prefs[bookmarksJson])
            prefs[bookmarksJson] = Json.encodeToString(
                (listOf(bookmark) + bookmarks).distinctBy {
                    Triple(it.path, it.sequence, it.positionMs)
                }.take(2000)
            )
        }
    }

    suspend fun removeBookmark(bookmark: TrackBookmark) {
        discoveryStore.edit { prefs ->
            prefs[bookmarksJson] = Json.encodeToString(
                decodeList<TrackBookmark>(prefs[bookmarksJson]).filterNot { it == bookmark }
            )
        }
    }

    suspend fun libraryBackup(playlists: PlaylistExport): LibraryBackup {
        val discovery = discoveryStore.data.first()
        val settings = dataStore.data.first()
        return LibraryBackup(
            favorites = decodeFavorites(discovery[favoritesJson]),
            artists = decodeList(discovery[artistFavoritesJson]),
            plays = decodeList(discovery[playsJson]),
            presets = decodeList(discovery[radioPresetsJson]),
            bookmarks = decodeList(discovery[bookmarksJson]),
            settings = LibrarySettings(
                settings[appThemeMode] ?: DEFAULT_THEME_MODE,
                settings[appThemeAmoled] ?: false,
                settings[appThemeStyle] ?: legacyPaletteStyleName(settings[legacyAppThemeStyle]),
                settings[appThemeColor] ?: DEFAULT_THEME_COLOR,
                settings[composerOrientation] ?: "auto",
                settings[playerView] ?: 0,
                settings[showRowNumbers] ?: false,
                settings[globalShuffle] ?: false,
                settings[globalSubSongs] ?: false,
                settings[crossfade] ?: false,
                settings[preciseSeek] ?: false,
                settings[autoResume] ?: false,
                discovery[offlineCatalogue] ?: false
            ),
            playlists = playlists
        )
    }

    /** Merge rather than add historical counters; importing the same backup twice is idempotent. */
    suspend fun restoreLibrary(backup: LibraryBackup) {
        discoveryStore.edit { prefs ->
            prefs[favoritesJson] = Json.encodeToString(
                (decodeFavorites(prefs[favoritesJson]) + backup.favorites).distinctBy {
                    it.discoveryKey
                }.take(1000)
            )
            prefs[artistFavoritesJson] = Json.encodeToString(
                (decodeList<DiscoveryArtist>(prefs[artistFavoritesJson]) + backup.artists)
                    .distinctBy { it.key }.take(500)
            )
            prefs[playsJson] = Json.encodeToString(
                (decodeList<DiscoveryPlay>(prefs[playsJson]) + backup.plays)
                    .groupBy { it.module.discoveryKey }.values.map { group ->
                        val newest = group.maxBy { it.lastPlayedAt }
                        newest.copy(
                            starts = group.maxOf { it.starts },
                            yearlyStarts = group.flatMap { it.yearlyStarts.entries }.groupBy {
                                it.key
                            }
                                .mapValues { (_, entries) -> entries.maxOf { it.value } }
                                .toSortedMap(compareByDescending { it }).entries
                                .take(10).associate {
                                    it.toPair()
                                },
                            monthlyStarts = group.flatMap { it.monthlyStarts.entries }.groupBy {
                                it.key
                            }
                                .mapValues { (_, entries) -> entries.maxOf { it.value } }
                                .toSortedMap(compareByDescending { it }).entries
                                .take(120).associate {
                                    it.toPair()
                                }
                        )
                    }.sortedByDescending { it.lastPlayedAt }.take(500)
            )
            prefs[radioPresetsJson] = Json.encodeToString(
                (decodeList<RadioPreset>(prefs[radioPresetsJson]) + backup.presets).distinctBy {
                    it.key
                }.take(50)
            )
            prefs[bookmarksJson] = Json.encodeToString(
                (decodeList<TrackBookmark>(prefs[bookmarksJson]) + backup.bookmarks)
                    .distinctBy { Triple(it.path, it.sequence, it.positionMs) }.take(2000)
            )
            prefs[offlineCatalogue] = backup.settings.offlineCatalogue
        }
        val saved = backup.settings
        dataStore.edit {
            it[appThemeMode] =
                saved.themeMode.takeIf { mode -> mode in listOf("dark", "light", "auto") }
                    ?: DEFAULT_THEME_MODE
            it[appThemeAmoled] = saved.amoled
            it[appThemeStyle] = saved.themeStyle.take(80)
            it[appThemeColor] = saved.themeColor
            it[composerOrientation] =
                saved.composerOrientation.takeIf { mode ->
                    mode in listOf("auto", "portrait", "landscape")
                }
                    ?: "auto"
            it[playerView] =
                saved.playerView.coerceIn(
                    0,
                    com.lossydragon.modplayer.player.PlayerView.entries.lastIndex
                )
            it[showRowNumbers] = saved.rowNumbers
            it[globalShuffle] = saved.shuffle
            it[globalSubSongs] = saved.subsongs
            it[crossfade] = saved.crossfade
            it[preciseSeek] = saved.preciseSeek
            it[autoResume] = saved.autoResume
        }
    }

    private val radioPresetsJson = stringPreferencesKey("radio_presets")
    private val offlineCatalogue = booleanPreferencesKey("offline_catalogue")

    fun getRadioPresetsFlow(): Flow<List<RadioPreset>> = discoveryStore.data
        .map { decodeList<RadioPreset>(it[radioPresetsJson]) }.distinctUntilChanged()

    suspend fun saveRadioPreset(preset: RadioPreset) {
        discoveryStore.edit { prefs ->
            prefs[radioPresetsJson] = Json.encodeToString(
                updateRadioPresets(decodeList(prefs[radioPresetsJson]), preset),
            )
        }
    }

    suspend fun deleteRadioPreset(preset: RadioPreset) {
        discoveryStore.edit { prefs ->
            prefs[radioPresetsJson] = Json.encodeToString(
                decodeList<RadioPreset>(prefs[radioPresetsJson]).filterNot { it.key == preset.key },
            )
        }
    }

    fun getOfflineCatalogueFlow(): Flow<Boolean> = discoveryStore.data
        .map { it[offlineCatalogue] ?: false }.distinctUntilChanged()

    suspend fun setOfflineCatalogue(enabled: Boolean) {
        discoveryStore.edit { it[offlineCatalogue] = enabled }
    }

    fun getFavoriteArtistsFlow(): Flow<List<DiscoveryArtist>> = discoveryStore.data
        .map { decodeList<DiscoveryArtist>(it[artistFavoritesJson]) }.distinctUntilChanged()

    suspend fun toggleFavoriteArtist(artist: DiscoveryArtist) {
        discoveryStore.edit { prefs ->
            val current = decodeList<DiscoveryArtist>(prefs[artistFavoritesJson])
            val next = if (current.any { it.key == artist.key }) {
                current.filterNot { it.key == artist.key }
            } else {
                (listOf(artist) + current).take(500)
            }
            prefs[artistFavoritesJson] = Json.encodeToString(next)
        }
    }

    fun getDiscoveryPlaysFlow(): Flow<List<DiscoveryPlay>> = discoveryStore.data
        .map { decodeList<DiscoveryPlay>(it[playsJson]) }.distinctUntilChanged()

    suspend fun recordDiscoveryPlay(module: Module) {
        discoveryStore.edit { prefs ->
            val current = decodeList<DiscoveryPlay>(prefs[playsJson])
            val previous = current.firstOrNull { it.module.discoveryKey == module.discoveryKey }
            val calendar = java.util.Calendar.getInstance()
            val year = calendar.get(java.util.Calendar.YEAR)
            val month = "$year-${(
                calendar.get(
                    java.util.Calendar.MONTH
                ) + 1
                ).toString().padStart(2, '0')}"
            val monthly = previous?.monthlyStarts.orEmpty().toMutableMap()
            monthly[month] = ((monthly[month] ?: 0) + 1).coerceAtMost(1_000_000)
            val yearly = previous?.yearlyStarts.orEmpty().toMutableMap()
            yearly[year] = ((yearly[year] ?: 0) + 1).coerceAtMost(1_000_000)
            val record = DiscoveryPlay(
                module.discoveryMetadata(),
                ((previous?.starts ?: 0) + 1).coerceAtMost(1_000_000),
                System.currentTimeMillis(),
                previous?.sampleHashes.orEmpty(),
                previous?.sampleScanDone ?: false,
                yearly.toSortedMap(
                    compareByDescending {
                        it
                    }
                ).entries.take(10).associate { it.toPair() },
                monthly.toSortedMap(
                    compareByDescending {
                        it
                    }
                ).entries.take(120).associate { it.toPair() },
                previous?.fileSha256.orEmpty(),
                previous?.fileMd5.orEmpty(),
            )
            val next = (
                listOf(record) + current.filterNot {
                    it.module.discoveryKey == module.discoveryKey
                }
                ).take(500)
            prefs[playsJson] = Json.encodeToString(next)
        }
    }

    suspend fun recordDiscoverySamples(module: Module, hashes: List<String>) {
        discoveryStore.edit { prefs ->
            val current = decodeList<DiscoveryPlay>(prefs[playsJson])
            prefs[playsJson] = Json.encodeToString(
                current.map { record ->
                    if (record.module.discoveryKey == module.discoveryKey) {
                        record.copy(sampleHashes = hashes.take(64), sampleScanDone = true)
                    } else {
                        record
                    }
                },
            )
        }
    }

    suspend fun recordDiscoveryFingerprint(module: Module, sha256: String, md5: String) {
        discoveryStore.edit { prefs ->
            val records = decodeList<DiscoveryPlay>(prefs[playsJson])
            prefs[playsJson] = Json.encodeToString(
                records.map { record ->
                    if (record.module.discoveryKey == module.discoveryKey) {
                        record.copy(fileSha256 = sha256, fileMd5 = md5)
                    } else {
                        record
                    }
                }
            )
        }
    }

    /* Debug */
    private val fileLogging = booleanPreferencesKey("file_logging")
    fun getFileLoggingFlow() = flow(fileLogging, false)
    suspend fun setFileLogging(v: Boolean) = set(fileLogging, v)

    /* Application */
    private val appThemeMode = stringPreferencesKey("app_theme_mode")
    fun getAppThemeModeFlow() = flow(appThemeMode, DEFAULT_THEME_MODE)
    suspend fun setAppThemeMode(v: String) = set(appThemeMode, v)

    private val appThemeAmoled = booleanPreferencesKey("app_theme_amoled")
    fun getAppThemeAmoledFlow() = flow(appThemeAmoled, false)
    suspend fun setAppThemeAmoled(v: Boolean) = set(appThemeAmoled, v)

    private val legacyAppThemeStyle = intPreferencesKey("app_theme_style")
    private val appThemeStyle = stringPreferencesKey("app_theme_style_name")

    /** PaletteStyle name; falls back to the ordinal older builds stored. */
    fun getAppThemeStyleFlow(): Flow<String> = dataStore.data
        .map { it[appThemeStyle] ?: legacyPaletteStyleName(it[legacyAppThemeStyle]) }
        .distinctUntilChanged()

    suspend fun setAppThemeStyle(name: String) = set(appThemeStyle, name)

    private val appThemeColor = intPreferencesKey("app_theme_color")
    fun getThemeColorFlow(): Flow<Int> = flow(appThemeColor, DEFAULT_THEME_COLOR)
    suspend fun setThemeColor(argb: Int) = set(appThemeColor, argb)

    /* Composer */
    private val composerOrientation = stringPreferencesKey("composer_orientation")
    fun getComposerOrientationFlow() = flow(composerOrientation, "auto")
    suspend fun setComposerOrientation(value: String) = set(
        composerOrientation,
        value.takeIf { it in listOf("auto", "portrait", "landscape") } ?: "auto",
    )

    /* File Browser */
    private val lastDirectoryUri = stringPreferencesKey("last_directory_uri")
    fun getLastDirectoryFlow() = flowNullable(lastDirectoryUri)
    suspend fun getLastDirectoryUri() = get(lastDirectoryUri, "").ifBlank { null }
    suspend fun setLastDirectoryUri(v: String) = set(lastDirectoryUri, v)

    private val lastIndexedAt = longPreferencesKey("last_indexed_at")
    suspend fun getLastIndexedAt() = get(lastIndexedAt, 0L)
    suspend fun setLastIndexedAt(v: Long) = set(lastIndexedAt, v)

    private val globalShuffle = booleanPreferencesKey("global_shuffle")
    fun getGlobalShuffleFlow() = flow(globalShuffle, false)
    suspend fun setGlobalShuffle(v: Boolean) = set(globalShuffle, v)

    private val globalSubSongs = booleanPreferencesKey("global_subsongs")
    open fun getGlobalSubSongsFlow(): Flow<Boolean> = flow(globalSubSongs, false)
    suspend fun setGlobalSubSongs(v: Boolean) = set(globalSubSongs, v)

    /* Downloads */
    private val modArchiveApiKeyLegacy = stringPreferencesKey("mod_archive_api_key")
    private val modArchiveApiKey = stringPreferencesKey("mod_archive_api_key_ciphertext")

    /** One-time migration; leave the old value untouched if encryption is unavailable. */
    private suspend fun migrateModArchiveKey() = withContext(Dispatchers.IO) {
        try {
            if (dataStore.data.first()[modArchiveApiKeyLegacy] == null) return@withContext
            dataStore.edit { preferences ->
                val legacy = preferences[modArchiveApiKeyLegacy] ?: return@edit
                if (preferences[modArchiveApiKey] == null) {
                    preferences[modArchiveApiKey] = ModArchiveCredential.encrypt(legacy)
                }
                preferences.remove(modArchiveApiKeyLegacy)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // Do not expose the key or lose it if a device Keystore is temporarily unavailable.
            Timber.w("ModArchive credential migration will be retried")
        }
    }

    /** The key the user typed in, blank when unset. */
    fun getUserApiKeyFlow(): Flow<String> = dataStore.data
        .map { preferences ->
            preferences[modArchiveApiKey]?.let(ModArchiveCredential::decrypt)
                ?: preferences[modArchiveApiKeyLegacy].orEmpty()
        }
        .onStart { migrateModArchiveKey() }
        .distinctUntilChanged()
        .flowOn(Dispatchers.IO)

    /** The key requests should use: the user's own, else the one compiled in (blank if none). */
    fun getApiKeyFlow(): Flow<String> =
        getUserApiKeyFlow().map { it.ifBlank { BuildConfig.API_KEY } }.distinctUntilChanged()

    suspend fun getApiKey(): String = getApiKeyFlow().first()

    suspend fun setUserApiKey(v: String) {
        val encrypted = withContext(Dispatchers.IO) { ModArchiveCredential.encrypt(v) }
        dataStore.edit {
            it[modArchiveApiKey] = encrypted
            it.remove(modArchiveApiKeyLegacy)
        }
    }

    /* Player */
    private val renderingBackend = intPreferencesKey("rendering_backend")
    fun getRenderingBackendFlow() = flow(renderingBackend, RenderingBackend.INVALID.id)
        .map(RenderingBackend::fromId)

    suspend fun setRenderingBackend(v: RenderingBackend) = set(renderingBackend, v.id)

    private val sampleRate = intPreferencesKey("sample_rate")
    fun getSampleRateFlow() = flow(sampleRate, Player.DEFAULT_SAMPLE_RATE)
    suspend fun setSampleRate(v: Int) = set(sampleRate, v)

    private val playerFlags = intPreferencesKey("player_flags")
    fun getPlayerFlagsFlow() = flow(playerFlags, 0)
    suspend fun setPlayerFlags(v: Int) = set(playerFlags, v)

    private val bufferMs = intPreferencesKey("buffer_ms")
    fun getBufferMsFlow() = flow(bufferMs, Player.DEFAULT_BUFFER_MS)
    suspend fun setBufferMs(v: Int) = set(bufferMs, v)

    private val defaultPan = intPreferencesKey("default_pan")
    fun getDefaultPanFlow() = flow(defaultPan, Player.DEFAULT_PAN_SEPARATION)
    suspend fun setDefaultPan(v: Int) = set(defaultPan, v)

    private val stereoMix = intPreferencesKey("stereo_mix")
    fun getStereoMixFlow() = flow(stereoMix, Player.DEFAULT_STEREO_MIX)
    suspend fun setStereoMix(v: Int) = set(stereoMix, v)

    private val dspEffects = intPreferencesKey("dsp_effects")
    fun getDspEffectFlow() = flow(dspEffects, Player.XMP_DSP_LOWPASS)
    suspend fun setDspEffect(v: Int) = set(dspEffects, v)

    private val interpolationType = intPreferencesKey("interpolation_type")
    fun getInterpolationTypeFlow() = flow(interpolationType, Player.DEFAULT_INTERPOLATION)
    suspend fun setInterpolationType(v: Int) = set(interpolationType, v)

    private val playerVolume = intPreferencesKey("player_volume")
    fun getPlayerVolumeFlow() = flow(playerVolume, Player.DEFAULT_PLAYER_VOLUME)
    suspend fun setPlayerVolume(v: Int) = set(playerVolume, v)

    private val volumeBoost = intPreferencesKey("volume_boost")
    fun getVolumeBoostFlow() = flow(volumeBoost, Player.DEFAULT_VOLUME_BOOST)
    suspend fun setVolumeBoost(v: Int) = set(volumeBoost, v)

    private val crossfade = booleanPreferencesKey("crossfade")
    open fun getCrossfadeFlow(): Flow<Boolean> = flow(crossfade, false)
    suspend fun setCrossfade(v: Boolean) = set(crossfade, v)

    private val preciseSeek = booleanPreferencesKey("precise_seek")
    fun getPreciseSeekFlow() = flow(preciseSeek, false)
    suspend fun setPreciseSeek(v: Boolean) = set(preciseSeek, v)

    private val playerFormat = intPreferencesKey("player_format")
    fun getPlayerFormatFlow(): Flow<Int> = flow(playerFormat, 0)
    suspend fun setPlayerFormat(v: Int) = set(playerFormat, v)

    private val playerView = intPreferencesKey("player_view")
    fun getPlayerViewFlow(): Flow<Int> = flow(playerView, 0)
    suspend fun setPlayerView(v: Int) = set(playerView, v)

    /* Oboe */
    private val oboePerfMode = intPreferencesKey("oboe_perf_mode")
    fun getOboePerfModeFlow() = flow(oboePerfMode, Player.OBOE_PERFMODE_LOWLATENCY)
    suspend fun setOboePerfMode(v: Int) = set(oboePerfMode, v)

    private val oboeAudioApi = intPreferencesKey("oboe_audio_api")
    fun getOboeAudioApiFlow() = flow(oboeAudioApi, Player.OBOE_AUDIO_API_UNSPECIFIED)
    suspend fun setOboeAudioApi(v: Int) = set(oboeAudioApi, v)

    /* Playback */
    private val autoResume = booleanPreferencesKey("auto_resume")
    fun getAutoResumeFlow() = flow(autoResume, false)
    open suspend fun getAutoResume(): Boolean = get(autoResume, false)
    suspend fun setAutoResume(v: Boolean) = set(autoResume, v)

    private val showRowNumbers = booleanPreferencesKey("show_row_numbers")
    fun getRowNumbersFlow() = flow(showRowNumbers, false)
    suspend fun setRowNumbers(v: Boolean) = set(showRowNumbers, v)

    private val queueJson = stringPreferencesKey("queue_json")
    private val queueIndex = intPreferencesKey("queue_index")
    private val queueShuffle = booleanPreferencesKey("queue_shuffle")
    private val queueRepeat = intPreferencesKey("queue_repeat")
    private val queuePositionMs = longPreferencesKey("queue_position_ms")

    /** Stores the serialized queue contents. Call only when the queue itself changes. */
    open suspend fun saveQueueList(json: String) {
        queueStore.edit { it[queueJson] = json }
        // Drop the copy older builds kept in the main store.
        if (queueJson in dataStore.data.first()) dataStore.edit { it.remove(queueJson) }
    }

    /** Stores index / position / modes; small, so fine to call periodically. */
    open suspend fun savePlaybackState(state: PlaybackState) {
        dataStore.edit {
            it[queueIndex] = state.index
            it[queueShuffle] = state.shuffle
            it[queueRepeat] = state.repeat
            it[queuePositionMs] = state.positionMs
        }
    }

    open suspend fun getQueueState(): QueueState? {
        val data = dataStore.data.first()
        // Older builds kept the JSON in the main store.
        val json = (queueStore.data.first()[queueJson] ?: data[queueJson])
            ?.takeIf { it.isNotBlank() } ?: return null
        return QueueState(
            json,
            PlaybackState(
                index = data[queueIndex] ?: 0,
                positionMs = data[queuePositionMs] ?: 0L,
                repeat = data[queueRepeat] ?: 0,
                shuffle = data[queueShuffle] ?: false,
            ),
        )
    }

    open suspend fun clearQueueState() {
        queueStore.edit { it.remove(queueJson) }
        dataStore.edit {
            it.remove(queueJson)
            it.remove(queueIndex)
            it.remove(queueShuffle)
            it.remove(queueRepeat)
            it.remove(queuePositionMs)
        }
    }
}
