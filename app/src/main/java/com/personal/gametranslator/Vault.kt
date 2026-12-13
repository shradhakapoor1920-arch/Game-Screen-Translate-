package com.personal.gametranslator

import android.content.Context
import android.security.keystore.*
import android.util.Base64
import java.security.KeyStore
import javax.crypto.*
import javax.crypto.spec.GCMParameterSpec

class Vault(context: Context) {
    private val store = context.getSharedPreferences("credentials", 0)
    private val alias = "translator.pro.keys"

    private fun secret(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        return ks.getKey(alias, null) as? SecretKey
            ?: KeyGenerator.getInstance("AES", "AndroidKeyStore").run {
                init(
                    KeyGenParameterSpec.Builder(
                        alias,
                        KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
                    ).setBlockModes("GCM")
                        .setEncryptionPaddings("NoPadding")
                        .build()
                )
                generateKey()
            }
    }

    private fun encrypt(index: Int, key: String): String {
        val data = Cipher.getInstance("AES/GCM/NoPadding").run {
            init(Cipher.ENCRYPT_MODE, secret())
            updateAAD("$index:".toByteArray())
            iv + doFinal(key.toByteArray(Charsets.UTF_8))
        }
        return Base64.encodeToString(data, Base64.NO_WRAP)
    }

    fun hasKey(index: Int): Boolean =
        index in 0..2 && store.contains("data$index")

    fun status(index: Int): String =
        store.getString("status$index", if (hasKey(index)) "Untested" else "Empty").orEmpty()

    // Migrate old Project-ID-bound encrypted keys on first read without losing them.
    fun read(index: Int): String? {
        require(index in 0..2)
        val encoded = store.getString("data$index", null) ?: return null
        val legacyProjectId = store.getString("project$index", "").orEmpty()
        val data = Base64.decode(encoded, Base64.NO_WRAP)

        val key = Cipher.getInstance("AES/GCM/NoPadding").run {
            init(
                Cipher.DECRYPT_MODE,
                secret(),
                GCMParameterSpec(128, data.copyOfRange(0, 12))
            )
            updateAAD("$index:$legacyProjectId".toByteArray())
            String(doFinal(data.copyOfRange(12, data.size)), Charsets.UTF_8)
        }

        if (legacyProjectId.isNotEmpty()) {
            store.edit()
                .putString("data$index", encrypt(index, key))
                .remove("project$index")
                .apply()
        }
        return key
    }

    fun save(index: Int, key: String) = synchronized(Vault::class.java) {
        require(index in 0..2)
        val cleanKey = key.replace(Regex("\\s+"), "")
        require(cleanKey.matches(Regex("[A-Za-z0-9._~+/=-]{15,256}")))
        require((0..2).none { it != index && runCatching { read(it) }.getOrNull() == cleanKey })

        store.edit()
            .putString("data$index", encrypt(index, cleanKey))
            .remove("project$index")
            .remove("status$index")
            .remove("until$index")
            .apply()
    }

    fun remove(index: Int) = synchronized(Vault::class.java) {
        require(index in 0..2)
        store.edit()
            .remove("data$index")
            .remove("project$index")
            .remove("status$index")
            .remove("until$index")
            .apply()
    }

    fun eligible(index: Int): Boolean =
        hasKey(index) &&
            status(index) != "Invalid · 401" &&
            System.currentTimeMillis() >= store.getLong("until$index", 0)

    fun report(index: Int, key: String, state: String, waitMs: Long = 0) =
        synchronized(Vault::class.java) {
            if (key == runCatching { read(index) }.getOrNull()) {
                store.edit()
                    .putString("status$index", state)
                    .putLong("until$index", System.currentTimeMillis() + waitMs)
                    .apply()
            }
        }
}
