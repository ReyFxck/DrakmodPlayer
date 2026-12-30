package com.lossydragon.modplayer.player

import java.io.InputStream
import java.security.MessageDigest

/** Bounded whole-file identity; MD5 is for matching the archive's existing metadata, not security. */
internal object ModuleFileFingerprint {
    fun read(input: InputStream): Pair<String, String>? {
        val sha = MessageDigest.getInstance("SHA-256")
        val md5 = MessageDigest.getInstance("MD5")
        val buffer = ByteArray(64 * 1024)
        var total = 0L
        while (true) {
            val count = input.read(buffer)
            if (count < 0) break
            if (count == 0) continue
            total += count
            if (total > 20L * 1024 * 1024) return null
            sha.update(buffer, 0, count)
            md5.update(buffer, 0, count)
        }
        if (total == 0L) return null
        fun digest(value: MessageDigest) = value.digest().joinToString("") { "%02x".format(it) }
        return digest(sha) to digest(md5)
    }
}
