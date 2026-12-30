package com.lossydragon.modplayer.player

import android.content.Context
import com.lossydragon.renderer.Player

/** Optional per-format playback EQ profiles. No changes to files or exported PCM. */
internal object AudioProfiles {
    private val defaults = intArrayOf(120, 1000, 6000)

    private fun prefs(context: Context) =
        context.getSharedPreferences("parametric_audio_profiles", Context.MODE_PRIVATE)

    private fun key(format: String, band: Int) = "${format.lowercase()}:$band"

    fun applyForFormat(context: Context, format: String) {
        val settings = prefs(context)
        repeat(3) { band ->
            val saved = settings.getInt(key(format, band), -1)
            if (saved < 0) {
                Player.setParametricEq(band, defaults[band], 0, 10)
            } else {
                Player.setParametricEq(
                    band,
                    saved and 16383,
                    ((saved shr 14) and 31) - 12,
                    (saved shr 19) and 63
                )
            }
        }
    }

    fun save(context: Context, format: String) {
        val editor = prefs(context).edit()
        repeat(3) { band -> editor.putInt(key(format, band), Player.getParametricEq(band)) }
        editor.apply()
    }

    fun reset(context: Context, format: String) {
        val editor = prefs(context).edit()
        repeat(3) { band -> editor.remove(key(format, band)) }
        editor.apply()
        applyForFormat(context, format)
    }
}
