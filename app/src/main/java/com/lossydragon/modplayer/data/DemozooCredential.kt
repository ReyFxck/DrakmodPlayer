package com.lossydragon.modplayer.data

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** Encrypt a user credential with a service-specific, device-bound Android Keystore key. */
private class DeviceApiCredential(private val alias: String) {

    @Synchronized
    private fun key(create: Boolean): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getKey(alias, null) as? SecretKey)?.let { return it }
        check(create) { "Key not available on this device" }
        return KeyGenerator.getInstance("AES", "AndroidKeyStore").apply {
            init(
                KeyGenParameterSpec.Builder(
                    alias,
                    KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
                )
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .setKeySize(256)
                    .build(),
            )
        }.generateKey()
    }

    fun encrypt(value: String): String {
        if (value.isBlank()) return ""
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key(create = true))
        val data = cipher.doFinal(value.trim().encodeToByteArray())
        return Base64.encodeToString(cipher.iv + data, Base64.NO_WRAP)
    }

    fun decrypt(value: String): String {
        if (value.isBlank()) return ""
        return runCatching {
            val bytes = Base64.decode(value, Base64.NO_WRAP)
            require(bytes.size > 28)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(
                Cipher.DECRYPT_MODE,
                key(create = false),
                GCMParameterSpec(128, bytes.copyOfRange(0, 12)),
            )
            cipher.doFinal(bytes.copyOfRange(12, bytes.size)).decodeToString()
        }.getOrDefault("")
    }
}

/** Keep the existing alias so an upgrade can still decrypt the user's saved Demozoo key. */
internal object DemozooCredential {
    private val credential = DeviceApiCredential("drakmod.demozoo.api.v1")

    fun encrypt(value: String) = credential.encrypt(value)
    fun decrypt(value: String) = credential.decrypt(value)
}

internal object ModArchiveCredential {
    private val credential = DeviceApiCredential("drakmod.modarchive.api.v1")

    fun encrypt(value: String) = credential.encrypt(value)
    fun decrypt(value: String) = credential.decrypt(value)
}
