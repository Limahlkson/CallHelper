package com.example.callhelper

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** Keeps the user's API key on this phone only, encrypted with a key held by the Android Keystore. */
class KeyStorage(context: Context) {
    private val prefs = context.getSharedPreferences("settings", Context.MODE_PRIVATE)

    private fun secret(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").run {
            init(
                KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .build()
            )
            generateKey()
        }
    }

    fun load(): String = try {
        val raw = prefs.getString("api_key", null)?.let { Base64.decode(it, Base64.NO_WRAP) }
        if (raw == null) "" else {
            val c = Cipher.getInstance(ALGO)
            c.init(Cipher.DECRYPT_MODE, secret(), GCMParameterSpec(128, raw, 0, 12))
            String(c.doFinal(raw, 12, raw.size - 12))
        }
    } catch (e: Exception) { "" }

    fun save(key: String) {
        if (key.isBlank()) { prefs.edit().remove("api_key").apply(); return }
        val c = Cipher.getInstance(ALGO)
        c.init(Cipher.ENCRYPT_MODE, secret())
        val raw = c.iv + c.doFinal(key.toByteArray())
        prefs.edit().putString("api_key", Base64.encodeToString(raw, Base64.NO_WRAP)).apply()
    }

    /** What is actually on disk; used by tests to prove the key is not stored in plain text. */
    internal fun rawStored(): String? = prefs.getString("api_key", null)

    private companion object {
        const val ALIAS = "callhelper_api_key"
        const val ALGO = "AES/GCM/NoPadding"
    }
}
