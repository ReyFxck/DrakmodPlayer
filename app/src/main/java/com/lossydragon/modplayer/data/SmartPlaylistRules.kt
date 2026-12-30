package com.lossydragon.modplayer.data

import android.content.Context
import com.lossydragon.modplayer.db.entity.ModuleEntity
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

@Serializable
data class SmartPlaylistRule(
    val name: String = "",
    val query: String = "",
    val format: String = "All",
    val maxKb: Int = 0,
    val order: String = "Title",
    val limit: Int = 100
) {
    fun matches(files: List<ModuleEntity>): List<ModuleEntity> {
        val selected = files.filter { file ->
            val matchesQuery = query.isBlank() || file.name.contains(query, ignoreCase = true) ||
                file.filename.contains(query, ignoreCase = true)
            file.isValidModule && !file.isDirectory &&
                (format == "All" || file.fileExtension.equals(format, ignoreCase = true)) &&
                (maxKb <= 0 || file.fileSize in 1..maxKb.toLong() * 1024) &&
                matchesQuery
        }.distinctBy { it.filePath }
        val ordered = when (order) {
            "Smallest" -> selected.sortedBy { it.fileSize }
            "Largest" -> selected.sortedByDescending { it.fileSize }
            "Random" -> selected.shuffled()
            else -> selected.sortedBy { it.name.lowercase() }
        }
        return ordered.take(limit.coerceIn(1, 1000))
    }
}

internal class SmartPlaylistStore(context: Context) {
    private val prefs = context.getSharedPreferences("smart_playlists", Context.MODE_PRIVATE)
    private val json = Json { ignoreUnknownKeys = true }

    fun all(): List<SmartPlaylistRule> = runCatching {
        json.decodeFromString<List<SmartPlaylistRule>>(prefs.getString("rules", "[]") ?: "[]")
    }.getOrDefault(emptyList())

    fun save(rule: SmartPlaylistRule) {
        val rules = all().filterNot { it.name == rule.name } + rule
        prefs.edit().putString("rules", json.encodeToString(rules.takeLast(100))).apply()
    }

    fun restore(rules: List<SmartPlaylistRule>) {
        val merged = (all() + rules).distinctBy { it.name }.take(100)
        prefs.edit().putString("rules", json.encodeToString(merged)).apply()
    }

    fun remove(name: String) {
        prefs.edit().putString(
            "rules",
            json.encodeToString(all().filterNot { it.name == name })
        ).apply()
    }
}
