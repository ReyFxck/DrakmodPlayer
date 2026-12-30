package com.lossydragon.modplayer.player

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.graphics.Typeface
import java.io.ByteArrayOutputStream
import kotlin.math.sin

/** Original offline cover designs, not copies of tracker logos, interfaces or compositions. */
internal enum class TrackerArt(
    val label: String,
    val dark: Long,
    val light: Long,
    val accent: Long,
    val motif: Int
) {
    FASTTRACKER_2("FASTTRACKER II", 0x10163D, 0x344AC8, 0x92E5FF, 0),
    FASTTRACKER("FASTTRACKER", 0x142347, 0x536BA5, 0xD4ECFF, 0),
    IMPULSE("IMPULSE TRACKER", 0x17253B, 0x425B87, 0xC5E4FF, 1),
    SCREAM("SCREAM TRACKER", 0x101F1A, 0x24604A, 0xB5F472, 2),
    PROTRACKER("PROTRACKER", 0x32223E, 0x76527D, 0xFFF2A5, 3),
    OPENMPT("OPENMPT", 0x221945, 0x6549B4, 0x9DE5FD, 4),
    DIGIBOOSTER("DIGIBOOSTER", 0x192A40, 0x427472, 0xFFD095, 5),
    OCTAMED("OCTAMED", 0x252937, 0x637485, 0xDCEEF9, 1),
    HIVELY("HIVELYTRACKER", 0x24213D, 0x5F3B8C, 0xF9B66F, 4),
    AHX("AHX", 0x332342, 0xA44874, 0xFCD195, 4),
    MILKY("MILKYTRACKER", 0x19394C, 0x3C7DAD, 0xEDF9FF, 3),
    RENOISE("RENOISE", 0x301C17, 0xA64B2C, 0xFFD56C, 2),
    XM("XM", 0x142650, 0x4B64BB, 0xC4D8FF, 0),
    IT("IT", 0x282A40, 0x546171, 0xD8E7F2, 1),
    S3M("S3M", 0x19372B, 0x43835A, 0xCEFFC6, 2),
    MOD("MOD", 0x362C43, 0x816F8B, 0xF4E1B2, 3),
    OTHER("DRAKMOD", 0x251633, 0x69438A, 0xF0C4FF, 5)
}

/** Prefer the decoder's explicit tracker name; extension only identifies a container. */
internal fun trackerArt(type: String, extension: String = ""): TrackerArt {
    val source = type.lowercase()
    return when {
        "milkytracker" in source -> TrackerArt.MILKY

        "renoise" in source -> TrackerArt.RENOISE

        ("fasttracker" in source || "fast tracker" in source) &&
            (
                "xm" in source || "v2" in source || "tracker 2" in source ||
                    "tracker ii" in source ||
                    extension.equals("xm", ignoreCase = true)
                ) -> TrackerArt.FASTTRACKER_2

        "fasttracker" in source || "fast tracker" in source -> TrackerArt.FASTTRACKER

        "impulse tracker" in source -> TrackerArt.IMPULSE

        "scream tracker" in source -> TrackerArt.SCREAM

        "digibooster" in source || "digi booster" in source -> TrackerArt.DIGIBOOSTER

        "octamed" in source || "octa med" in source -> TrackerArt.OCTAMED

        "hively" in source -> TrackerArt.HIVELY

        "openmpt" in source || "modplug" in source -> TrackerArt.OPENMPT

        "protracker" in source || "pro tracker" in source -> TrackerArt.PROTRACKER

        else -> when (extension.ifBlank { type }.trim().trimStart('.').lowercase()) {
            "xm" -> TrackerArt.XM
            "it" -> TrackerArt.IT
            "s3m" -> TrackerArt.S3M
            "mod" -> TrackerArt.MOD
            "mptm" -> TrackerArt.OPENMPT
            "dbm", "digi" -> TrackerArt.DIGIBOOSTER
            "med", "mmd0", "mmd1", "mmd2", "mmd3" -> TrackerArt.OCTAMED
            "ahx", "thx" -> TrackerArt.AHX
            "hvl" -> TrackerArt.HIVELY
            "xrns" -> TrackerArt.RENOISE
            else -> TrackerArt.OTHER
        }
    }
}

internal object TrackerArtwork {
    private const val SIZE = 320
    private val images = mutableMapOf<TrackerArt, Bitmap>()
    private val encoded = mutableMapOf<TrackerArt, ByteArray>()

    private fun rgb(value: Long): Int = (0xff000000L or value).toInt()

    @Synchronized
    fun bitmap(style: TrackerArt): Bitmap = images.getOrPut(style) { render(style) }

    @Synchronized
    fun png(style: TrackerArt): ByteArray = encoded.getOrPut(style) {
        // SystemUI uses the centre of the cover as a wide media-card background.
        // Keep the normal square cover for the app, and make these media covers crop-safe.
        val patternCover = style == TrackerArt.PROTRACKER || style == TrackerArt.MOD
        val image = if (patternCover) render(style, mediaPattern = true) else bitmap(style)
        try {
            ByteArrayOutputStream().use { output ->
                image.compress(Bitmap.CompressFormat.PNG, 100, output)
                output.toByteArray()
            }
        } finally {
            if (patternCover) image.recycle()
        }
    }

    private fun render(style: TrackerArt, mediaPattern: Boolean = false): Bitmap {
        val result = Bitmap.createBitmap(SIZE, SIZE, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(result)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        paint.shader = LinearGradient(
            0f,
            0f,
            320f,
            320f,
            rgb(style.dark),
            rgb(style.light),
            Shader.TileMode.CLAMP
        )
        canvas.drawRect(0f, 0f, 320f, 320f, paint)
        paint.shader = null
        paint.color = rgb(style.accent)
        paint.alpha = 35
        for (step in 0..20) {
            val axis = step * 16f
            canvas.drawLine(0f, axis, 320f, axis, paint)
            canvas.drawLine(axis, 0f, axis, 320f, paint)
        }
        // Each cover uses a distinct geometric audio motif, not a screenshot or score.
        paint.alpha = 255
        paint.strokeWidth = 2f
        when (style.motif) {
            0 -> for (column in 0..4) {
                val x = 35f + column * 52
                paint.alpha = 75 + column * 32
                for (row in 0..6) {
                    if ((column + row * 3) % 5 != 0) {
                        canvas.drawRoundRect(
                            x,
                            39f + row * 23,
                            x + 37,
                            49f + row * 23,
                            3f,
                            3f,
                            paint
                        )
                    }
                }
            }

            1 -> for (column in 0..10) {
                val height = 30f + ((column * 47 + 61) % 134)
                paint.alpha = 100 + (column % 4) * 40
                canvas.drawRoundRect(
                    27f + column * 25,
                    195f - height,
                    42f + column * 25,
                    195f,
                    4f,
                    4f,
                    paint
                )
            }

            2 -> {
                paint.style = Paint.Style.STROKE
                repeat(4) { row ->
                    paint.alpha = 85 + row * 40
                    val path = android.graphics.Path()
                    for (i in 0..96) {
                        val x = 26f + i * 2.8f
                        val y = 56f + row * 38 + sin(i * 0.20 + row).toFloat() * 14f
                        if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
                    }
                    canvas.drawPath(path, paint)
                }
                paint.style = Paint.Style.FILL
            }

            3 -> {
                if (mediaPattern) {
                    drawPatternArtwork(canvas, paint, style)
                } else {
                    for (i in 0..5) {
                        paint.alpha = 85 + i * 25
                        val left = 40f + i * 34
                        val top = 50f + (i % 3) * 28
                        canvas.drawRoundRect(left, top, left + 24, 190f, 5f, 5f, paint)
                    }
                }
            }

            4 -> {
                paint.style = Paint.Style.STROKE
                repeat(7) { i ->
                    paint.alpha = 65 + i * 25
                    canvas.drawCircle(160f, 117f, 16f + i * 13f, paint)
                }
                paint.style = Paint.Style.FILL
                paint.alpha = 255
                canvas.drawCircle(160f, 117f, 9f, paint)
            }

            else -> for (i in 0..8) {
                paint.alpha = 75 + (i % 3) * 70
                val x = 28f + i * 30
                val y = 130f + sin(i * 0.8).toFloat() * 50f
                canvas.drawCircle(x, y, 10f + (i % 3) * 3f, paint)
            }
        }
        paint.alpha = 255
        paint.color = Color.argb(235, 15, 16, 23)
        canvas.drawRoundRect(18f, 220f, 302f, 302f, 14f, 14f, paint)
        paint.color = rgb(style.accent)
        paint.typeface = Typeface.create("sans-serif-condensed", Typeface.BOLD)
        paint.textSize = 30f
        val available = 258f
        if (paint.measureText(style.label) > available) {
            paint.textSize *= available / paint.measureText(style.label)
        }
        canvas.drawText(style.label, 30f, 260f, paint)
        paint.color = Color.argb(200, 255, 255, 255)
        paint.typeface = Typeface.create("monospace", Typeface.NORMAL)
        paint.textSize = 12f
        canvas.drawText("DRAKMOD / MODULE MUSIC", 30f, 283f, paint)
        return result
    }

    /**
     * Original four-lane tracker-inspired illustration, not a screenshot or song data.
     * Place the strongest details at y=108..212 so a 3:1 centre crop retains the grid.
     */
    private fun drawPatternArtwork(canvas: Canvas, paint: Paint, style: TrackerArt) {
        val accent = rgb(style.accent)
        val panel = Color.rgb(23, 27, 43)
        paint.alpha = 255
        paint.color = panel
        canvas.drawRoundRect(10f, 36f, 310f, 214f, 9f, 9f, paint)

        // A small four-channel meter above the crop zone remains legible in the square tile.
        val meterWidths = floatArrayOf(48f, 31f, 42f, 23f)
        for (channel in 0..3) {
            val left = 35f + channel * 67f
            paint.color = rgb(style.light)
            canvas.drawRoundRect(left, 56f, left + 55f, 71f, 3f, 3f, paint)
            paint.color = accent
            canvas.drawRoundRect(
                left,
                56f,
                left + meterWidths[channel],
                71f,
                3f,
                3f,
                paint
            )
        }

        paint.typeface = Typeface.create("monospace", Typeface.BOLD)
        paint.textSize = 10f
        paint.color = accent
        canvas.drawText("PATTERN / 4 CHANNELS", 18f, 102f, paint)
        paint.color = rgb(style.light)
        canvas.drawRect(14f, 108f, 306f, 125f, paint)
        paint.color = Color.WHITE
        paint.textSize = 9f
        for (channel in 0..3) {
            val x = 35f + channel * 67f
            canvas.drawText("CH ${channel + 1}", x + 13f, 119f, paint)
        }

        for (row in 0..6) {
            val top = 126f + row * 12f
            paint.color = when {
                row == 3 -> rgb(style.light)
                row % 2 == 0 -> Color.rgb(38, 43, 60)
                else -> panel
            }
            canvas.drawRect(14f, top, 306f, top + 12f, paint)
            paint.color = if (row == 3) Color.WHITE else Color.rgb(187, 193, 216)
            paint.textSize = 8f
            canvas.drawText("0$row", 18f, top + 9f, paint)
            for (channel in 0..3) {
                val x = 35f + channel * 67f
                paint.color = if (row == 3) Color.WHITE else Color.rgb(105, 116, 144)
                paint.alpha = 145
                canvas.drawLine(x - 4f, top, x - 4f, top + 12f, paint)

                // Abstract event marks evoke pattern columns without encoding any notes.
                val active = (row + channel * 2) % 4 != 1
                paint.color = if (active) accent else Color.rgb(123, 132, 156)
                paint.alpha = if (active) 255 else 150
                canvas.drawRect(x, top + 5f, x + 13f, top + 7f, paint)
                canvas.drawRect(x + 17f, top + 5f, x + 23f, top + 7f, paint)
                if (active) {
                    paint.color = Color.rgb(153, 217, 232)
                    canvas.drawRect(x + 29f, top + 4f, x + 33f, top + 8f, paint)
                    paint.color = accent
                }
                canvas.drawRect(x + 39f, top + 5f, x + 48f, top + 7f, paint)
                paint.alpha = 255
            }
        }
        paint.alpha = 255
    }
}
