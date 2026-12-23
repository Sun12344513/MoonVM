package com.example.moonvm.security

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * On-device secret vault backed by Android Keystore AES-256-GCM.
 * SSH passwords, private keys, passphrases, and VNC passwords are stored ONLY locally
 * on this device and are never serialized to Cloud Firestore or application logs.
 */
class SecretVault(context: Context) {

    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private fun getOrCreateMasterKey(): SecretKey {
        val keyStore = KeyStore.getInstance(KEYSTORE_PROVIDER).apply { load(null) }
        val existing = keyStore.getKey(KEY_ALIAS, null)
        if (existing is SecretKey) return existing

        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE_PROVIDER)
        val spec = KeyGenParameterSpec.Builder(
            KEY_ALIAS,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .build()
        generator.init(spec)
        return generator.generateKey()
    }

    fun putSecret(refId: String, plaintext: String) {
        if (refId.isBlank()) return
        if (plaintext.isEmpty()) {
            removeSecret(refId)
            return
        }
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateMasterKey())
        val iv = cipher.iv
        val ciphertext = cipher.doFinal(plaintext.toByteArray(Charsets.UTF_8))
        val encoded = Base64.encodeToString(iv, Base64.NO_WRAP) + ":" +
            Base64.encodeToString(ciphertext, Base64.NO_WRAP)
        prefs.edit().putString(refId, encoded).apply()
    }

    fun getSecret(refId: String): String? {
        if (refId.isBlank()) return null
        val encoded = prefs.getString(refId, null) ?: return null
        return try {
            val parts = encoded.split(":")
            if (parts.size != 2) return null
            val iv = Base64.decode(parts[0], Base64.NO_WRAP)
            val ciphertext = Base64.decode(parts[1], Base64.NO_WRAP)
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, getOrCreateMasterKey(), GCMParameterSpec(128, iv))
            String(cipher.doFinal(ciphertext), Charsets.UTF_8)
        } catch (_: Exception) {
            null
        }
    }

    fun hasSecret(refId: String): Boolean = refId.isNotBlank() && prefs.contains(refId)

    fun removeSecret(refId: String) {
        if (refId.isBlank()) return
        prefs.edit().remove(refId).apply()
    }

    fun saveCredentialBundle(
        refId: String,
        password: String? = null,
        privateKey: String? = null,
        passphrase: String? = null,
        vncPassword: String? = null
    ) {
        password?.let { putSecret("${refId}_pwd", it) }
        privateKey?.let { putSecret("${refId}_key", it) }
        passphrase?.let { putSecret("${refId}_pass", it) }
        vncPassword?.let { putSecret("${refId}_vnc", it) }
    }

    fun getPassword(refId: String): String? = getSecret("${refId}_pwd")
    fun getPrivateKey(refId: String): String? = getSecret("${refId}_key")
    fun getPassphrase(refId: String): String? = getSecret("${refId}_pass")
    fun getVncPassword(refId: String): String? = getSecret("${refId}_vnc")

    companion object {
        private const val PREFS_NAME = "moonvm_local_vault"
        private const val KEYSTORE_PROVIDER = "AndroidKeyStore"
        private const val KEY_ALIAS = "moonvm_aes256_master"
        private const val TRANSFORMATION = "AES/GCM/NoPadding"
    }
}
