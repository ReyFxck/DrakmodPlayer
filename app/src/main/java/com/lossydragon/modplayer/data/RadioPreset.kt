package com.lossydragon.modplayer.data

import kotlinx.serialization.Serializable

@Serializable
data class RadioPreset(
    val name: String,
    val station: String,
    val year: Int?,
    val filter: CatalogueFilter
) {
    val key: String get() = name.trim().lowercase()
}

internal fun updateRadioPresets(
    current: List<RadioPreset>,
    preset: RadioPreset
): List<RadioPreset> {
    require(preset.name.isNotBlank() && preset.name.length <= 80)
    return (listOf(preset) + current.filterNot { it.key == preset.key }).take(50)
}
