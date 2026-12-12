package com.example.security

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.SecretKey
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.KeyGenerator

/**
 * Non-reversible PBKDF2-HMAC-SHA256 PIN verifier protected by Android Keystore AES-GCM wrapping.
 * Never stores a plaintext or reversibly decryptable PIN.
 */
object AppLockCrypto {
    private const val KEYSTORE_PROVIDER = "AndroidKeyStore"
    private const val KEY_ALIAS = "campusconnect_applock_hmac_wrap_v1"
    private const val PBKDF2_ALGORITHM = "PBKDF2WithHmacSHA256"
    private const val PBKDF2_ITERATIONS = 120_000
    private const val KEY_LENGTH_BITS = 256
    private const val SALT_BYTES = 16

    private const val VERSION_RAW_FALLBACK: Byte = 0x00
    private const val VERSION_LEGACY_KEYSTORE: Byte = 0x01
    private const val VERSION_KEYSTORE_GCM: Byte = 0x02

    data class DerivedPinRecord(
        val saltBase64: String,
        val wrappedVerifierBase64: String
    )

    fun createPinRecord(pin: String, useKeystore: Boolean = true): DerivedPinRecord {
        require(pin.length in 4..6 && pin.all { it.isDigit() }) {
            "PIN must be 4 to 6 digits."
        }
        val salt = ByteArray(SALT_BYTES).also { SecureRandom().nextBytes(it) }
        val digest = derivePbkdf2(pin, salt)
        val wrapped = if (useKeystore) {
            wrapWithKeystoreOrFallback(digest)
        } else {
            byteArrayOf(VERSION_RAW_FALLBACK) + digest
        }
        return DerivedPinRecord(
            saltBase64 = Base64.encodeToString(salt, Base64.NO_WRAP),
            wrappedVerifierBase64 = Base64.encodeToString(wrapped, Base64.NO_WRAP)
        )
    }

    fun verifyPin(
        candidatePin: String,
        saltBase64: String,
        storedWrappedVerifierBase64: String,
        useKeystore: Boolean = true
    ): Boolean {
        if (candidatePin.isBlank() || saltBase64.isBlank() || storedWrappedVerifierBase64.isBlank()) {
            return false
        }
        return try {
            val salt = Base64.decode(saltBase64, Base64.NO_WRAP)
            val candidateDigest = derivePbkdf2(candidatePin, salt)
            val storedBytes = Base64.decode(storedWrappedVerifierBase64, Base64.NO_WRAP)
            val expectedDigest = if (useKeystore) {
                unwrapWithKeystoreOrFallback(storedBytes)
            } else {
                unwrapRawOnly(storedBytes)
            }
            MessageDigest.isEqual(candidateDigest, expectedDigest)
        } catch (_: Exception) {
            false
        }
    }

    fun computeLockoutDurationMs(failedAttempts: Int): Long = when {
        failedAttempts < 5 -> 0L
        failedAttempts < 8 -> 30_000L
        failedAttempts < 10 -> 120_000L
        else -> 300_000L
    }

    private fun derivePbkdf2(pin: String, salt: ByteArray): ByteArray {
        val spec = PBEKeySpec(pin.toCharArray(), salt, PBKDF2_ITERATIONS, KEY_LENGTH_BITS)
        return try {
            val factory = SecretKeyFactory.getInstance(PBKDF2_ALGORITHM)
            factory.generateSecret(spec).encoded
        } finally {
            spec.clearPassword()
        }
    }

    private fun wrapWithKeystoreOrFallback(verifierDigest: ByteArray): ByteArray {
        val key = getOrCreateKeystoreKey()
            ?: return byteArrayOf(VERSION_RAW_FALLBACK) + verifierDigest
        return try {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.ENCRYPT_MODE, key)
            val iv = cipher.iv
            val ciphertext = cipher.doFinal(verifierDigest)
            // Prefix 0x02 + 1-byte IV len + IV + ciphertext
            byteArrayOf(VERSION_KEYSTORE_GCM, iv.size.toByte()) + iv + ciphertext
        } catch (_: Exception) {
            byteArrayOf(VERSION_RAW_FALLBACK) + verifierDigest
        }
    }

    private fun unwrapRawOnly(stored: ByteArray): ByteArray {
        return if (stored.size == 33 && stored[0] == VERSION_RAW_FALLBACK) {
            stored.copyOfRange(1, stored.size)
        } else {
            stored
        }
    }

    private fun unwrapWithKeystoreOrFallback(stored: ByteArray): ByteArray {
        if (stored.isEmpty()) return stored
        if (stored[0] == VERSION_RAW_FALLBACK && stored.size == 33) {
            return stored.copyOfRange(1, stored.size)
        }
        val isVersionedKeystore = stored[0] == VERSION_KEYSTORE_GCM && stored.size > 2
        val isLegacyKeystore = stored[0] == VERSION_LEGACY_KEYSTORE &&
            stored.size > 14 &&
            (stored[1].toInt() and 0xFF) == 12
        if (isVersionedKeystore || isLegacyKeystore) {
            val ivLen = stored[1].toInt() and 0xFF
            if (stored.size > 2 + ivLen) {
                val iv = stored.copyOfRange(2, 2 + ivLen)
                val ciphertext = stored.copyOfRange(2 + ivLen, stored.size)
                val key = getOrCreateKeystoreKey()
                    ?: throw IllegalStateException("AndroidKeyStore key unavailable")
                val cipher = Cipher.getInstance("AES/GCM/NoPadding")
                cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, iv))
                return cipher.doFinal(ciphertext)
            }
        }
        return stored
    }

    private fun getOrCreateKeystoreKey(): SecretKey? {
        return try {
            val ks = KeyStore.getInstance(KEYSTORE_PROVIDER).apply { load(null) }
            (ks.getKey(KEY_ALIAS, null) as? SecretKey) ?: run {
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
                generator.generateKey()
            }
        } catch (_: Exception) {
            null
        }
    }
}
