package com.droid.lucidgravitywatch.storage

import android.app.Application
import android.content.Context
import android.content.SharedPreferences
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyPermanentlyInvalidatedException
import android.security.keystore.KeyProperties
import android.security.keystore.UserNotAuthenticatedException
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.io.InputStream
import java.io.OutputStream
import java.security.InvalidKeyException
import java.security.Key
import java.security.KeyStoreException
import java.security.KeyStoreSpi
import java.security.Provider
import java.security.ProviderException
import java.security.SecureRandom
import java.security.Security
import java.security.UnrecoverableKeyException
import java.security.cert.Certificate
import java.security.spec.AlgorithmParameterSpec
import java.util.Collections
import java.util.Date
import java.util.Enumeration
import java.util.concurrent.ConcurrentHashMap
import javax.crypto.KeyGeneratorSpi
import javax.crypto.SecretKey
import javax.crypto.spec.SecretKeySpec

@RunWith(AndroidJUnit4::class)
@Config(sdk = [34], application = Application::class)
class KeystoreLockCanaryTest {

    /** The Keystore's two keys, as far as the canary can see them. */
    private class FakeKeys : CanaryKeys {
        var canary = false
        var control = false
        var createError: Exception? = null
        var useError: Exception? = null
        var controlError: Exception? = null
        var deleteError: Exception? = null
        var creates = 0
        var uses = 0
        var deletes = 0

        override fun create() {
            creates++
            control = true
            createError?.let { throw it }
            canary = true
        }

        override fun useCanary(): Boolean {
            uses++
            useError?.let { throw it }
            return canary
        }

        override fun hasControl(): Boolean {
            controlError?.let { throw it }
            return control
        }

        override fun delete() {
            deletes++
            deleteError?.let { throw it }
            canary = false
            control = false
        }

        /** What the system does to a key that needs the screen lock when the lock is taken off. */
        fun screenLockRemoved() {
            canary = false
        }
    }

    private lateinit var context: Context
    private lateinit var prefs: SharedPreferences
    private lateinit var keys: FakeKeys
    private lateinit var canary: KeystoreLockCanary

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        prefs = context.getSharedPreferences(SharedPreferencesSessionStore.PREFS_NAME, Context.MODE_PRIVATE)
        keys = FakeKeys()
        canary = KeystoreLockCanary(prefs, keys)
    }

    private fun isStoredAsArmed() = prefs.getBoolean(KeystoreLockCanary.KEY_ARMED, false)

    @Test
    fun whereThereIsNoAndroidKeystore_thereIsNoCanary_andNothingThrows() {
        // Robolectric has no AndroidKeyStore: every Keystore call of the real class fails here,
        // as on a watch whose Keystore is out of order.
        val real = KeystoreLockCanary(context)

        assertEquals(LockCanary.State.UNAVAILABLE, real.state())
        real.arm()
        assertFalse(isStoredAsArmed())
        assertEquals(LockCanary.State.UNAVAILABLE, real.state())
        real.armAndCheck()
        assertFalse(isStoredAsArmed())
        real.disarm()

        // Stored as armed (by an earlier run) and the Keystore does not answer: that is no
        // verdict, and above all not "the lock was removed".
        prefs.edit().putBoolean(KeystoreLockCanary.KEY_ARMED, true).commit()
        assertEquals(LockCanary.State.UNAVAILABLE, real.state())
        real.disarm()
        assertFalse(isStoredAsArmed())
        assertEquals(LockCanary.State.UNAVAILABLE, real.state())
    }

    @Test
    fun notArmed_isUnavailable_andTheKeystoreIsNotAsked() {
        // Even with keys there (left over from an arming that was never stored).
        keys.canary = true
        keys.control = true

        assertEquals(LockCanary.State.UNAVAILABLE, canary.state())
        assertEquals(0, keys.uses)

        canary.disarm()
        assertEquals(0, keys.deletes)
    }

    @Test
    fun armed_isIntact_andStaysArmedForAnAppStartedAnew() {
        canary.arm()

        assertTrue(isStoredAsArmed())
        assertEquals(1, keys.creates)
        assertEquals(LockCanary.State.INTACT, canary.state())
        assertEquals(LockCanary.State.INTACT, KeystoreLockCanary(prefs, keys).state())
    }

    @Test
    fun keyGoneWhileTheControlKeyIsThere_isBroken_andANewLockDoesNotMendIt() {
        canary.arm()

        keys.screenLockRemoved()

        assertEquals(LockCanary.State.BROKEN, canary.state())
        // Setting a new PIN brings nothing back; nor does starting the app anew.
        assertEquals(LockCanary.State.BROKEN, canary.state())
        assertEquals(LockCanary.State.BROKEN, KeystoreLockCanary(prefs, keys).state())
    }

    @Test
    fun bothKeysGone_orAControlKeyThatCannotBeLookedUp_isNoVerdict() {
        canary.arm()
        keys.canary = false
        keys.control = false
        // The Keystore lost everything, or (before Android 12) did not answer.
        assertEquals(LockCanary.State.UNAVAILABLE, canary.state())

        keys.control = true
        keys.controlError = KeyStoreException("Keystore not reachable")
        assertEquals(LockCanary.State.UNAVAILABLE, canary.state())

        // Still armed: a later look can give a verdict.
        keys.controlError = null
        assertEquals(LockCanary.State.BROKEN, canary.state())
    }

    @Test
    fun onlyTheKeystoresOwnInvalidatedForGood_meansTheLockWasRemoved() {
        canary.arm()
        fun stateWhenUsingTheKeyThrows(error: Exception): LockCanary.State {
            keys.useError = error
            return canary.state()
        }

        assertEquals(LockCanary.State.BROKEN, stateWhenUsingTheKeyThrows(KeyPermanentlyInvalidatedException()))
        assertEquals(
            LockCanary.State.BROKEN,
            stateWhenUsingTheKeyThrows(
                UnrecoverableKeyException("Failed to obtain information about key")
                    .apply { initCause(KeyPermanentlyInvalidatedException()) }
            )
        )

        // The key is fine; the PIN was not entered in the last seconds. Like the invalidated
        // key this is an InvalidKeyException, and must not be taken for one.
        assertEquals(LockCanary.State.INTACT, stateWhenUsingTheKeyThrows(UserNotAuthenticatedException()))

        // What the Keystore throws when it is busy, its hardware does not answer, or something
        // unforeseen happens: no verdict.
        listOf(
            InvalidKeyException("Keystore operation failed"),
            UnrecoverableKeyException("Failed to obtain information about key"),
            UnrecoverableKeyException("User changed or deleted their auth credentials"),
            KeyStoreException("AndroidKeyStore not found"),
            ProviderException("Keystore operation failed"),
            IllegalStateException("Keystore not initialized"),
            NullPointerException()
        ).forEach { error ->
            assertEquals(error.toString(), LockCanary.State.UNAVAILABLE, stateWhenUsingTheKeyThrows(error))
        }

        // None of these disarmed it.
        keys.useError = null
        assertEquals(LockCanary.State.INTACT, canary.state())
    }

    @Test
    fun errorsAreToldApartByClass_whateverTheOrder() {
        assertTrue(InvalidKeyException::class.java.isAssignableFrom(KeyPermanentlyInvalidatedException::class.java))
        assertTrue(InvalidKeyException::class.java.isAssignableFrom(UserNotAuthenticatedException::class.java))

        assertEquals(LockCanary.State.BROKEN, lockCanaryStateFor(KeyPermanentlyInvalidatedException()))
        assertEquals(LockCanary.State.INTACT, lockCanaryStateFor(UserNotAuthenticatedException()))
        assertEquals(LockCanary.State.UNAVAILABLE, lockCanaryStateFor(InvalidKeyException()))
        // "Not authenticated" somewhere below another error is not a statement about this key.
        assertEquals(
            LockCanary.State.UNAVAILABLE,
            lockCanaryStateFor(IllegalStateException(UserNotAuthenticatedException()))
        )
    }

    @Test
    fun keyThatCannotBeMade_leavesNoCanary_alsoInPlaceOfAnOlderOne() {
        keys.createError = IllegalStateException("Secure lock screen must be enabled")
        canary.arm()

        assertFalse(isStoredAsArmed())
        assertEquals(LockCanary.State.UNAVAILABLE, canary.state())
        assertEquals(0, keys.uses)
        // The half that was made is cleared away.
        assertFalse(keys.control)

        // An older canary does not survive a failed attempt to replace it.
        keys.createError = null
        canary.arm()
        assertTrue(isStoredAsArmed())
        keys.createError = ProviderException("Keystore operation failed")
        canary.arm()
        assertFalse(isStoredAsArmed())
        assertEquals(LockCanary.State.UNAVAILABLE, canary.state())
    }

    @Test
    fun armingAgain_putsANewCanaryInPlaceOfABrokenOne() {
        canary.arm()
        keys.screenLockRemoved()
        assertEquals(LockCanary.State.BROKEN, canary.state())

        // Deleting the old keys fails: making new ones replaces them all the same.
        keys.deleteError = KeyStoreException("Failed to delete entry")
        canary.arm()

        assertEquals(2, keys.creates)
        assertTrue(isStoredAsArmed())
        assertEquals(LockCanary.State.INTACT, canary.state())
    }

    @Test
    fun disarmed_isUnavailable_andTheKeystoreIsNeverAskedAgain() {
        canary.arm()
        keys.screenLockRemoved()
        assertEquals(LockCanary.State.BROKEN, canary.state())
        val usesBefore = keys.uses

        canary.disarm()

        assertFalse(isStoredAsArmed())
        assertFalse(keys.control)
        assertEquals(LockCanary.State.UNAVAILABLE, canary.state())
        assertEquals(LockCanary.State.UNAVAILABLE, KeystoreLockCanary(prefs, keys).state())
        assertEquals(usesBefore, keys.uses)
    }

    @Test
    fun disarm_holds_evenWhenTheKeysCannotBeDeleted() {
        canary.arm()
        keys.screenLockRemoved()
        keys.deleteError = KeyStoreException("Failed to delete entry")

        canary.disarm()

        assertFalse(isStoredAsArmed())
        assertEquals(LockCanary.State.UNAVAILABLE, canary.state())
    }

    @Test
    fun canaryThatIsNotIntactRightAfterArming_isRemovedAtOnce() {
        // A watch whose Keystore makes the key but cannot use it as documented.
        listOf(
            InvalidKeyException("Keystore operation failed"),
            KeyPermanentlyInvalidatedException()
        ).forEach { error ->
            keys.useError = error
            canary.armAndCheck()

            assertFalse(error.toString(), isStoredAsArmed())
            assertFalse(keys.canary)
            assertEquals(LockCanary.State.UNAVAILABLE, canary.state())
        }

        // One that is intact stays.
        keys.useError = null
        canary.armAndCheck()
        assertTrue(isStoredAsArmed())
        assertEquals(LockCanary.State.INTACT, canary.state())
    }

    @Test
    fun aFailingPreferencesFile_neverReachesTheCaller() {
        // Something else stored under the same name: reading it as a boolean throws.
        prefs.edit().putString(KeystoreLockCanary.KEY_ARMED, "yes").commit()

        assertEquals(LockCanary.State.UNAVAILABLE, canary.state())
        canary.disarm()
        assertEquals(0, keys.uses)

        // Arming anew puts it right.
        canary.arm()
        assertEquals(LockCanary.State.INTACT, canary.state())
    }

    @Test
    fun canaryKey_needsTheScreenLock_withATimeSoThatItNeverNeedsAFingerprint() {
        // The call Android 11 and later have, and the one before it.
        listOf(false, true).forEach { legacyApi ->
            val spec = AndroidKeystoreCanaryKeys.canarySpec(legacyApi)

            assertEquals(AndroidKeystoreCanaryKeys.CANARY_ALIAS, spec.keystoreAlias)
            assertTrue(spec.isUserAuthenticationRequired)
            assertEquals(AndroidKeystoreCanaryKeys.VALIDITY_SECONDS, spec.userAuthenticationValidityDurationSeconds)
            assertTrue(spec.userAuthenticationValidityDurationSeconds > 0)
            assertEquals(
                KeyProperties.AUTH_DEVICE_CREDENTIAL or KeyProperties.AUTH_BIOMETRIC_STRONG,
                spec.userAuthenticationType
            )
            assertEquals(KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT, spec.purposes)
            assertEquals(listOf(KeyProperties.BLOCK_MODE_GCM), spec.blockModes.toList())
            assertEquals(256, spec.keySize)
        }

        // The control key must not depend on the lock, or it would go with it.
        val control = AndroidKeystoreCanaryKeys.controlSpec()
        assertEquals(AndroidKeystoreCanaryKeys.CONTROL_ALIAS, control.keystoreAlias)
        assertFalse(control.isUserAuthenticationRequired)
        assertFalse(AndroidKeystoreCanaryKeys.CANARY_ALIAS == AndroidKeystoreCanaryKeys.CONTROL_ALIAS)
    }

    @Test
    fun keystoreCalls_failWithAnException_whereThereIsNoAndroidKeystore() {
        val real = AndroidKeystoreCanaryKeys()
        listOf<() -> Unit>(real::create, { real.useCanary() }, { real.hasControl() }, real::delete).forEach { call ->
            try {
                call()
                fail("Robolectric has no AndroidKeyStore")
            } catch (expected: Exception) {
                // What KeystoreLockCanary catches.
            }
        }
    }

    // --- The real class against an in-memory stand-in for the AndroidKeyStore provider --------

    /** Holds keys by alias in memory, where the real provider holds them in secure hardware. */
    @Suppress("DEPRECATION")
    private class StandInAndroidKeyStore : Provider("AndroidKeyStore", 1.0, "in-memory stand-in for tests") {
        val stored = ConcurrentHashMap<String, SecretKey>()
        val specs = Collections.synchronizedList(mutableListOf<KeyGenParameterSpec>())

        init {
            val provider = this
            putService(object : Provider.Service(
                provider, "KeyStore", "AndroidKeyStore", StoreSpi::class.java.name, null, null
            ) {
                override fun newInstance(constructorParameter: Any?): Any = StoreSpi(stored)
            })
            putService(object : Provider.Service(
                provider, "KeyGenerator", "AES", GeneratorSpi::class.java.name, null, null
            ) {
                override fun newInstance(constructorParameter: Any?): Any = GeneratorSpi(stored, specs)
            })
        }

        class StoreSpi(private val entries: MutableMap<String, SecretKey>) : KeyStoreSpi() {
            override fun engineGetKey(alias: String, password: CharArray?): Key? = entries[alias]
            override fun engineContainsAlias(alias: String): Boolean = entries.containsKey(alias)
            override fun engineDeleteEntry(alias: String) {
                entries.remove(alias)
            }
            override fun engineAliases(): Enumeration<String> = Collections.enumeration(entries.keys)
            override fun engineSize(): Int = entries.size
            override fun engineIsKeyEntry(alias: String): Boolean = entries.containsKey(alias)
            override fun engineLoad(stream: InputStream?, password: CharArray?) {}
            override fun engineStore(stream: OutputStream?, password: CharArray?) {}
            override fun engineGetCertificateChain(alias: String): Array<Certificate>? = null
            override fun engineGetCertificate(alias: String): Certificate? = null
            override fun engineGetCreationDate(alias: String): Date? = null
            override fun engineIsCertificateEntry(alias: String): Boolean = false
            override fun engineGetCertificateAlias(cert: Certificate?): String? = null
            override fun engineSetKeyEntry(alias: String, key: Key, password: CharArray?, chain: Array<Certificate>?) {
                throw UnsupportedOperationException()
            }
            override fun engineSetKeyEntry(alias: String, key: ByteArray, chain: Array<Certificate>?) {
                throw UnsupportedOperationException()
            }
            override fun engineSetCertificateEntry(alias: String, cert: Certificate?) {
                throw UnsupportedOperationException()
            }
        }

        class GeneratorSpi(
            private val entries: MutableMap<String, SecretKey>,
            private val specs: MutableList<KeyGenParameterSpec>
        ) : KeyGeneratorSpi() {
            private var spec: KeyGenParameterSpec? = null
            override fun engineInit(random: SecureRandom?) {
                throw UnsupportedOperationException()
            }
            override fun engineInit(keysize: Int, random: SecureRandom?) {
                throw UnsupportedOperationException()
            }
            override fun engineInit(params: AlgorithmParameterSpec?, random: SecureRandom?) {
                spec = params as KeyGenParameterSpec
            }
            override fun engineGenerateKey(): SecretKey {
                val spec = checkNotNull(spec)
                val key = SecretKeySpec(ByteArray(spec.keySize / 8).also { SecureRandom().nextBytes(it) }, "AES")
                entries[spec.keystoreAlias] = key
                specs += spec
                return key
            }
        }
    }

    @Test
    fun realKeystoreClass_againstAStandInKeystore_makesLooksAtAndDeletesItsTwoKeys() {
        val standIn = StandInAndroidKeyStore()
        Security.addProvider(standIn)
        try {
            val real = KeystoreLockCanary(context)
            val canaryAlias = AndroidKeystoreCanaryKeys.CANARY_ALIAS
            val controlAlias = AndroidKeystoreCanaryKeys.CONTROL_ALIAS

            real.armAndCheck()
            assertTrue(isStoredAsArmed())
            assertEquals(setOf(canaryAlias, controlAlias), standIn.stored.keys.toSet())
            assertEquals(
                mapOf(controlAlias to false, canaryAlias to true),
                standIn.specs.associate { it.keystoreAlias to it.isUserAuthenticationRequired }
            )
            assertEquals(LockCanary.State.INTACT, real.state())

            // The screen lock is taken off: the system deletes the key that needs it.
            standIn.stored.remove(canaryAlias)
            assertEquals(LockCanary.State.BROKEN, real.state())

            // A new sign-in with the password makes a new pair.
            real.armAndCheck()
            assertEquals(setOf(canaryAlias, controlAlias), standIn.stored.keys.toSet())
            assertEquals(LockCanary.State.INTACT, real.state())

            // The Keystore loses all of the app's keys: no verdict.
            standIn.stored.clear()
            assertEquals(LockCanary.State.UNAVAILABLE, real.state())

            real.armAndCheck()
            real.disarm()
            assertTrue(standIn.stored.isEmpty())
            assertFalse(isStoredAsArmed())
            assertEquals(LockCanary.State.UNAVAILABLE, real.state())
        } finally {
            Security.removeProvider(standIn.name)
        }
    }
}
