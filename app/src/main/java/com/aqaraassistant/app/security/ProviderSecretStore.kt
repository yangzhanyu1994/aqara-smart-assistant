package com.aqaraassistant.app.security

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyPermanentlyInvalidatedException
import android.security.keystore.KeyProperties
import android.util.Base64
import java.io.IOException
import java.security.GeneralSecurityException
import java.security.KeyStore
import java.security.ProviderException
import javax.crypto.AEADBadTagException
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Local, device-bound storage for model and Aqara credentials.
 *
 * Call on a background dispatcher: Keystore and durable preference writes can block.
 * Use only fixed, non-secret provider identifiers. This store is single-process.
 * Never put returned values in logs, saved UI state, or backupable configuration.
 */
class ProviderSecretStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    sealed interface ReadResult {
        class Available internal constructor(val value: String) : ReadResult {
            override fun toString(): String = "Available([redacted])"
        }

        data object Missing : ReadResult
        /** The saved ciphertext cannot be read; ask the user to enter the credential again. */
        data object NeedsReentry : ReadResult
        /** The local security service or storage is not available; preserve the saved value. */
        data object Unavailable : ReadResult
        data object InvalidInput : ReadResult
    }

    enum class WriteResult { Saved, Removed, Unavailable, InvalidInput }

    fun save(provider: String, secret: String): WriteResult = synchronized(lock) {
        if (!providerPattern.matches(provider) || secret.isBlank() || secret.length > MAX_SECRET_BYTES) {
            return@synchronized WriteResult.InvalidInput
        }
        val bytes = secret.toByteArray(Charsets.UTF_8)
        try {
            if (bytes.size > MAX_SECRET_BYTES) return@synchronized WriteResult.InvalidInput
            guarded(WriteResult.Unavailable) {
                val keyStore = openKeyStore()
                val alias = aliasFor(provider)
                val record = try {
                    encrypt(provider, findKey(keyStore, alias) ?: generateKey(alias), bytes)
                } catch (_: KeyPermanentlyInvalidatedException) {
                    // Each provider gets its own key; resetting this one cannot affect another provider.
                    keyStore.deleteEntry(alias)
                    encrypt(provider, generateKey(alias), bytes)
                }
                if (prefs.edit().putString(provider, record).commit()) WriteResult.Saved
                else WriteResult.Unavailable
            }
        } finally {
            bytes.fill(0)
        }
    }

    fun load(provider: String): ReadResult = synchronized(lock) {
        if (!providerPattern.matches(provider)) return@synchronized ReadResult.InvalidInput
        guarded<ReadResult>(ReadResult.Unavailable) {
            val record = try {
                prefs.getString(provider, null)
            } catch (_: ClassCastException) {
                return@guarded ReadResult.NeedsReentry
            } ?: return@guarded ReadResult.Missing
            if (!record.startsWith(FORMAT) || record.length > MAX_RECORD_LENGTH) {
                return@guarded ReadResult.NeedsReentry
            }
            val payload = try {
                Base64.decode(record.substring(FORMAT.length), Base64.NO_WRAP)
            } catch (_: IllegalArgumentException) {
                return@guarded ReadResult.NeedsReentry
            }
            if (payload.size !in (IV_BYTES + TAG_BYTES + 1)..(IV_BYTES + TAG_BYTES + MAX_SECRET_BYTES)) {
                return@guarded ReadResult.NeedsReentry
            }
            try {
                val key = findKey(openKeyStore(), aliasFor(provider)) ?: return@guarded ReadResult.NeedsReentry
                val cipher = Cipher.getInstance(TRANSFORMATION)
                cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(TAG_BYTES * 8, payload, 0, IV_BYTES))
                cipher.updateAAD(aad(provider))
                val plaintext = cipher.doFinal(payload, IV_BYTES, payload.size - IV_BYTES)
                try {
                    ReadResult.Available(plaintext.toString(Charsets.UTF_8))
                } finally {
                    plaintext.fill(0)
                }
            } catch (_: KeyPermanentlyInvalidatedException) {
                ReadResult.NeedsReentry
            } catch (_: AEADBadTagException) {
                ReadResult.NeedsReentry
            }
        }
    }

    /** Remove the configured credential, including its provider-specific encryption key. */
    fun remove(provider: String): WriteResult = synchronized(lock) {
        if (!providerPattern.matches(provider)) return@synchronized WriteResult.InvalidInput
        guarded(WriteResult.Unavailable) {
            if (!prefs.edit().remove(provider).commit()) return@guarded WriteResult.Unavailable
            val keyStore = openKeyStore()
            val alias = aliasFor(provider)
            if (keyStore.containsAlias(alias)) keyStore.deleteEntry(alias)
            WriteResult.Removed
        }
    }

    private fun encrypt(provider: String, key: SecretKey, plaintext: ByteArray): String {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        // Do not supply an IV. Android Keystore generates a fresh random IV for every encryption.
        cipher.init(Cipher.ENCRYPT_MODE, key)
        val iv = cipher.iv
        check(iv.size == IV_BYTES)
        cipher.updateAAD(aad(provider))
        return FORMAT + Base64.encodeToString(iv + cipher.doFinal(plaintext), Base64.NO_WRAP)
    }

    private fun openKeyStore(): KeyStore = KeyStore.getInstance(KEYSTORE).apply { load(null) }

    private fun findKey(keyStore: KeyStore, alias: String): SecretKey? {
        val key = keyStore.getKey(alias, null) ?: return null
        return key as? SecretKey ?: throw GeneralSecurityException()
    }

    private fun generateKey(alias: String): SecretKey =
        KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE).apply {
            init(
                KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .setKeySize(256)
                    .setRandomizedEncryptionRequired(true)
                    .build(),
            )
        }.generateKey()

    private fun aliasFor(provider: String): String = "com.aqaraassistant.provider-secret.v1.$provider"

    private fun aad(provider: String): ByteArray =
        "aqara-smart-assistant:provider-secret:v1:$provider".toByteArray(Charsets.UTF_8)

    // No underlying error messages or exception instances cross the storage boundary.
    private inline fun <T> guarded(unavailable: T, operation: () -> T): T = try {
        operation()
    } catch (_: GeneralSecurityException) {
        unavailable
    } catch (_: IOException) {
        unavailable
    } catch (_: ProviderException) {
        unavailable
    } catch (_: SecurityException) {
        unavailable
    } catch (_: IllegalStateException) {
        unavailable
    }

    private companion object {
        const val PREFS_NAME = "aqara_provider_secrets"
        const val KEYSTORE = "AndroidKeyStore"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val FORMAT = "v1:"
        const val IV_BYTES = 12
        const val TAG_BYTES = 16
        const val MAX_SECRET_BYTES = 16_384
        const val MAX_RECORD_LENGTH = 3 + 4 * ((MAX_SECRET_BYTES + IV_BYTES + TAG_BYTES + 2) / 3)
        val providerPattern = Regex("[a-z][a-z0-9_-]{0,63}")
        val lock = Any()
    }
}
