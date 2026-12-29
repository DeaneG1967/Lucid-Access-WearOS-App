package com.droid.lucidgravitywatch.storage

import android.content.Context
import android.content.SharedPreferences
import android.os.Build
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyPermanentlyInvalidatedException
import android.security.keystore.KeyProperties
import android.security.keystore.UserNotAuthenticatedException
import androidx.core.content.edit
import com.droid.lucidgravitywatch.util.AppLog
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey

/**
 * A [LockCanary] made of a key in the Android Keystore that needs the screen lock
 * (`setUserAuthenticationRequired(true)`). Android documents that such a key is "irreversibly
 * invalidated once the secure lock screen is disabled", and in practice deletes it at that
 * moment; a lock set afterwards does not bring it back. Changing the PIN, or going from a PIN
 * to a pattern without removing the lock in between, leaves it alone.
 *
 * The key is never used to encrypt anything and never asks for the PIN: it is only looked at.
 *
 * A second, ordinary key (the "control") is made at the same time. A canary key that is gone
 * counts as [LockCanary.State.BROKEN] only while the control is still there. With both gone the
 * Keystore lost its keys for another reason, or did not answer (before Android 12 it reports
 * that as "no such key"), and that is no verdict on the screen lock.
 *
 * Whether a canary is set up at all is stored in the app's preferences, so that a key that is
 * gone can be told from one that never was.
 */
class KeystoreLockCanary internal constructor(
    private val prefs: SharedPreferences,
    private val keys: CanaryKeys
) : LockCanary {

    constructor(context: Context) : this(
        context.applicationContext
            .getSharedPreferences(SharedPreferencesSessionStore.PREFS_NAME, Context.MODE_PRIVATE),
        AndroidKeystoreCanaryKeys()
    )

    @Synchronized
    override fun arm() {
        try {
            // Not armed until the new keys are there.
            if (prefs.contains(KEY_ARMED)) setArmed(false)
            deleteKeysQuietly()
            keys.create()
            setArmed(true)
        } catch (err: Exception) {
            AppLog.w(TAG) { "Lock canary not set up: ${err.javaClass.simpleName}" }
            deleteKeysQuietly()
        }
    }

    @Synchronized
    override fun state(): LockCanary.State {
        try {
            if (!isArmed()) return LockCanary.State.UNAVAILABLE
            val usable = try {
                keys.useCanary()
            } catch (err: Exception) {
                return lockCanaryStateFor(err).also { state ->
                    if (state == LockCanary.State.UNAVAILABLE) {
                        AppLog.w(TAG) { "Lock canary not readable: ${err.javaClass.simpleName}" }
                    }
                }
            }
            if (usable) return LockCanary.State.INTACT
            // The key is gone. That is the screen lock's doing only if the Keystore still has
            // the key that does not depend on the lock.
            return if (keys.hasControl()) LockCanary.State.BROKEN else LockCanary.State.UNAVAILABLE
        } catch (err: Exception) {
            AppLog.w(TAG) { "Lock canary not readable: ${err.javaClass.simpleName}" }
            return LockCanary.State.UNAVAILABLE
        }
    }

    @Synchronized
    override fun disarm() {
        try {
            if (!isArmed()) return
            // First what state() goes by, so that a key that cannot be deleted is never read.
            setArmed(false)
            keys.delete()
        } catch (err: Exception) {
            AppLog.w(TAG) { "Lock canary not removed: ${err.javaClass.simpleName}" }
        }
    }

    private fun isArmed(): Boolean = prefs.getBoolean(KEY_ARMED, false)

    private fun setArmed(armed: Boolean) {
        // Written at once, like the "seen without a screen lock" mark it stands beside.
        prefs.edit(commit = true) { if (armed) putBoolean(KEY_ARMED, true) else remove(KEY_ARMED) }
    }

    private fun deleteKeysQuietly() {
        try {
            keys.delete()
        } catch (_: Exception) {
            // Nothing to delete, or no Keystore: creating the keys anew replaces them anyway.
        }
    }

    internal companion object {
        private const val TAG = "LucidLockCanary"
        internal const val KEY_ARMED = "lock_canary_armed"
    }
}

/**
 * What an error from trying the canary key says about the screen lock. Only the Keystore's own
 * "invalidated for good" means the lock was removed. "Not authenticated" means the key is fine
 * and the PIN was not entered lately. Everything else (the Keystore is busy, its hardware does
 * not answer, something unforeseen) is no verdict.
 */
internal fun lockCanaryStateFor(error: Throwable): LockCanary.State {
    // Android 12 and later may report the invalidated key while loading it, wrapped in an
    // UnrecoverableKeyException.
    var cause: Throwable? = error
    var depth = 0
    while (cause != null && depth < 8) {
        if (cause is KeyPermanentlyInvalidatedException) return LockCanary.State.BROKEN
        cause = cause.cause
        depth++
    }
    return if (error is UserNotAuthenticatedException) LockCanary.State.INTACT else LockCanary.State.UNAVAILABLE
}

/** The few Keystore calls [KeystoreLockCanary] needs, apart from it so that the rest can be tested. */
internal interface CanaryKeys {
    /** Makes the canary key and the control key anew. Throws when either cannot be made. */
    fun create()

    /**
     * Starts an encryption with the canary key. True when that worked, false when the Keystore
     * has no such key. Throws whatever the Keystore throws otherwise.
     */
    fun useCanary(): Boolean

    /** Whether the Keystore has the control key. */
    fun hasControl(): Boolean

    /** Deletes both keys; missing ones are no error. */
    fun delete()
}

/** [CanaryKeys] in the watch's Android Keystore. Kept free of decisions: see [KeystoreLockCanary]. */
internal class AndroidKeystoreCanaryKeys : CanaryKeys {

    override fun create() {
        generate(controlSpec())
        generate(canarySpec())
    }

    override fun useCanary(): Boolean {
        val key = keyStore().getKey(CANARY_ALIAS, null) as? SecretKey ?: return false
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, key)
        // It started. End it, so that the Keystore does not keep the operation open; what
        // that returns or throws no longer matters.
        try {
            cipher.doFinal()
        } catch (_: Exception) {
        }
        return true
    }

    override fun hasControl(): Boolean = keyStore().containsAlias(CONTROL_ALIAS)

    override fun delete() {
        val keyStore = keyStore()
        keyStore.deleteEntry(CANARY_ALIAS)
        keyStore.deleteEntry(CONTROL_ALIAS)
    }

    private fun keyStore(): KeyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }

    private fun generate(spec: KeyGenParameterSpec) {
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        generator.init(spec)
        generator.generateKey()
    }

    internal companion object {
        internal const val CANARY_ALIAS = "lucid_access_lock_canary"
        internal const val CONTROL_ALIAS = "lucid_access_lock_canary_control"
        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
        private const val TRANSFORMATION = "AES/GCM/NoPadding"

        /**
         * How long after the PIN was entered the canary key could be used. It is never used, so
         * the length does not matter, but there must be one: a key without it wants the PIN or
         * a fingerprint for every single use, and on Android 10 and older cannot even be made
         * on a watch that has no fingerprint enrolled.
         */
        internal const val VALIDITY_SECONDS = 10

        /** A key like the one the session is encrypted with: it does not depend on the screen lock. */
        internal fun controlSpec(): KeyGenParameterSpec = baseSpec(CONTROL_ALIAS).build()

        /** The key that needs the screen lock. [legacyApi]: the call Android 10 and older have. */
        internal fun canarySpec(
            legacyApi: Boolean = Build.VERSION.SDK_INT < Build.VERSION_CODES.R
        ): KeyGenParameterSpec {
            val builder = baseSpec(CANARY_ALIAS).setUserAuthenticationRequired(true)
            if (!legacyApi && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                builder.setUserAuthenticationParameters(
                    VALIDITY_SECONDS,
                    KeyProperties.AUTH_DEVICE_CREDENTIAL or KeyProperties.AUTH_BIOMETRIC_STRONG
                )
            } else {
                @Suppress("DEPRECATION")
                builder.setUserAuthenticationValidityDurationSeconds(VALIDITY_SECONDS)
            }
            return builder.build()
        }

        private fun baseSpec(alias: String): KeyGenParameterSpec.Builder =
            KeyGenParameterSpec.Builder(
                alias,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
    }
}
