package com.droid.lucidgravitywatch.storage

import android.os.Build
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyPermanentlyInvalidatedException
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import javax.crypto.BadPaddingException
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** Encrypts short secrets (the sign-in session) before they are written to disk. */
interface SecretCipher {
    /** Returns the encrypted form of [plain], or null when encryption is not available. */
    fun encrypt(plain: String): String?

    /**
     * Returns the text [encoded] was made from, or null when it can never be decrypted (not this
     * format, the key is gone, or it is not what the key encrypted).
     *
     * @throws SecretUnavailableException when decrypting could not be tried now; [encoded] may
     * still be good.
     */
    fun decrypt(encoded: String): String?
}

/** Decrypting failed for a reason that may pass, such as the Keystore not answering. */
class SecretUnavailableException(cause: Throwable) : Exception("Secret storage is not available", cause)

/**
 * True when [error] from a decryption says the stored value can never be read again: the key was
 * invalidated for good, or the value is not what this key encrypted (a failed GCM tag check is a
 * BadPaddingException). The Keystore reports most passing faults (service busy, secure hardware
 * not answering) as a plain InvalidKeyException too, so that one alone proves nothing.
 */
internal fun isGoneForGood(error: Throwable): Boolean =
    error is KeyPermanentlyInvalidatedException || error is BadPaddingException

/**
 * AES-256-GCM with a key that lives in the Android Keystore: the key never leaves the watch's
 * secure hardware (where the watch has it), so the stored session is useless when copied off the
 * device, e.g. from a backup or a disk image.
 */
class KeystoreSecretCipher(private val keyAlias: String = DEFAULT_KEY_ALIAS) : SecretCipher {

    @Synchronized
    override fun encrypt(plain: String): String? = runCatching {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey())
        val iv = cipher.iv
        val cipherText = cipher.doFinal(plain.toByteArray(Charsets.UTF_8))
        val packed = ByteArray(1 + iv.size + cipherText.size)
        packed[0] = iv.size.toByte()
        System.arraycopy(iv, 0, packed, 1, iv.size)
        System.arraycopy(cipherText, 0, packed, 1 + iv.size, cipherText.size)
        FORMAT_PREFIX + Base64.encodeToString(packed, Base64.NO_WRAP)
    }.getOrNull()

    @Synchronized
    override fun decrypt(encoded: String): String? {
        if (!encoded.startsWith(FORMAT_PREFIX)) return null
        val packed = try {
            Base64.decode(encoded.substring(FORMAT_PREFIX.length), Base64.NO_WRAP)
        } catch (_: IllegalArgumentException) {
            return null
        }
        if (packed.isEmpty()) return null
        val ivSize = packed[0].toInt()
        if (ivSize <= 0 || packed.size <= 1 + ivSize) return null
        return try {
            val key = existingKey()
            if (key == null) {
                // From Android 12 on, "no key" means the key is gone. Before that the Keystore
                // gave the same answer when its service could not be reached.
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) return null
                throw IllegalStateException("No key reported")
            }
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS, packed, 1, ivSize))
            String(cipher.doFinal(packed, 1 + ivSize, packed.size - 1 - ivSize), Charsets.UTF_8)
        } catch (err: Exception) {
            if (isGoneForGood(err)) return null
            // The Keystore did not answer or failed for another reason. The stored value may be
            // fine, so the caller must not delete it.
            throw SecretUnavailableException(err)
        }
    }

    private fun keyStore(): KeyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }

    private fun existingKey(): SecretKey? = keyStore().getKey(keyAlias, null) as? SecretKey

    private fun getOrCreateKey(): SecretKey {
        existingKey()?.let { return it }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        generator.init(
            KeyGenParameterSpec.Builder(
                keyAlias,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build()
        )
        return generator.generateKey()
    }

    companion object {
        const val DEFAULT_KEY_ALIAS = "lucid_access_session_key"
        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
        private const val TRANSFORMATION = "AES/GCM/NoPadding"
        private const val GCM_TAG_BITS = 128
        private const val FORMAT_PREFIX = "v1:"
    }
}
