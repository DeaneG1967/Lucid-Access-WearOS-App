package com.droid.lucidgravitywatch.storage

import android.app.Application
import android.content.Context
import android.content.SharedPreferences
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.droid.lucidgravitywatch.model.LucidRegion
import com.droid.lucidgravitywatch.model.LucidSession
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.util.Base64

@RunWith(AndroidJUnit4::class)
@Config(sdk = [34], application = Application::class)
class SharedPreferencesSessionStoreTest {

    /**
     * Stands in for the Android Keystore cipher, which Robolectric doesn't provide. Reversible and
     * recognisable, and its output never contains the text it was given.
     */
    private class FakeCipher : SecretCipher {
        var available = true

        override fun encrypt(plain: String): String? {
            if (!available) return null
            return PREFIX + Base64.getEncoder().encodeToString(plain.reversed().toByteArray(Charsets.UTF_8))
        }

        /** How many of the next decrypt calls fail the way a busy Keystore does. */
        var passingFaults = 0

        override fun decrypt(encoded: String): String? {
            if (passingFaults > 0) {
                passingFaults--
                throw SecretUnavailableException(IllegalStateException("Keystore busy"))
            }
            if (!available || !encoded.startsWith(PREFIX)) return null
            return runCatching {
                String(Base64.getDecoder().decode(encoded.removePrefix(PREFIX)), Charsets.UTF_8).reversed()
            }.getOrNull()
        }

        companion object {
            const val PREFIX = "fake:"
        }
    }

    private lateinit var context: Context
    private lateinit var prefs: SharedPreferences
    private lateinit var cipher: FakeCipher
    private lateinit var sessionStore: SharedPreferencesSessionStore

    private val session = LucidSession(
        uid = "uid-gravity-900",
        idToken = "id-token-abc",
        refreshToken = "refresh-token-xyz",
        gigyaJwt = "gigya-token-123",
        expiryTimeSec = 1990000000,
        userEmail = "gravity.owner@lucidmotors.com",
        firstName = "Morgan",
        lastName = "Blake",
        region = LucidRegion.SA
    )

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        prefs = context.getSharedPreferences(SharedPreferencesSessionStore.PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit().clear().commit()
        cipher = FakeCipher()
        sessionStore = SharedPreferencesSessionStore(context, cipher)
    }

    /** Everything the preferences file holds, as one string. */
    private fun storedText(): String = prefs.all.entries.joinToString("\n") { "${it.key}=${it.value}" }

    private fun writeLegacyPlainTextSession() {
        prefs.edit()
            .putString(SharedPreferencesSessionStore.LEGACY_KEY_UID, session.uid)
            .putString(SharedPreferencesSessionStore.LEGACY_KEY_ID_TOKEN, session.idToken)
            .putString(SharedPreferencesSessionStore.LEGACY_KEY_REFRESH_TOKEN, session.refreshToken)
            .putString(SharedPreferencesSessionStore.LEGACY_KEY_GIGYA_JWT, session.gigyaJwt)
            .putInt(SharedPreferencesSessionStore.LEGACY_KEY_EXPIRY_SEC, session.expiryTimeSec)
            .putString(SharedPreferencesSessionStore.LEGACY_KEY_EMAIL, session.userEmail)
            .putString(SharedPreferencesSessionStore.LEGACY_KEY_FIRST_NAME, session.firstName)
            .putString(SharedPreferencesSessionStore.LEGACY_KEY_LAST_NAME, session.lastName)
            .putString(SharedPreferencesSessionStore.LEGACY_KEY_REGION, session.region.code)
            .commit()
    }

    @Test
    fun saveAndLoadSession_roundTripsAllFields() {
        assertNull(sessionStore.loadSession())

        val deviceId = sessionStore.getDeviceId()
        assertTrue(deviceId.isNotBlank())
        assertEquals(deviceId, sessionStore.getDeviceId())

        sessionStore.saveSession(session)
        sessionStore.setSelectedVehicleId("veh-gravity-sa-1")
        sessionStore.setFahrenheitPreferred(false)

        val loaded = sessionStore.loadSession()
        assertNotNull(loaded)
        assertEquals(session, loaded)
        assertEquals("veh-gravity-sa-1", sessionStore.getSelectedVehicleId())
        assertFalse(sessionStore.isFahrenheitPreferred())

        sessionStore.clearSession()
        assertNull(sessionStore.loadSession())
        // Device ID and temperature unit preference remain intact across sign-out
        assertEquals(deviceId, sessionStore.getDeviceId())
        assertFalse(sessionStore.isFahrenheitPreferred())
    }

    @Test
    fun savedSession_isReadBackByANewStore_afterAnAppRestart() {
        sessionStore.saveSession(session)

        val afterRestart = SharedPreferencesSessionStore(context, cipher)
        assertEquals(session, afterRestart.loadSession())
    }

    @Test
    fun savedSession_isNotStoredInPlainText() {
        sessionStore.saveSession(session)

        val stored = storedText()
        assertTrue(stored.contains(SharedPreferencesSessionStore.KEY_SESSION_BLOB))
        listOf(session.idToken, session.refreshToken, session.gigyaJwt, session.userEmail, session.uid).forEach {
            assertFalse("\"$it\" is readable in the preferences file", stored.contains(it))
        }
    }

    @Test
    fun plainTextSessionFromAnOlderVersion_isKeptAndReStoredEncrypted() {
        writeLegacyPlainTextSession()

        // The user stays signed in after the update...
        assertEquals(session, sessionStore.loadSession())

        // ...and the plain text copy is gone.
        val stored = storedText()
        assertFalse(prefs.contains(SharedPreferencesSessionStore.LEGACY_KEY_ID_TOKEN))
        assertFalse(prefs.contains(SharedPreferencesSessionStore.LEGACY_KEY_REFRESH_TOKEN))
        assertFalse(stored.contains(session.idToken))
        assertFalse(stored.contains(session.refreshToken))
        assertEquals(session, SharedPreferencesSessionStore(context, cipher).loadSession())
    }

    @Test
    fun plainTextSessionFromAnOlderVersion_isRemovedEvenWhenItCannotBeEncrypted() {
        writeLegacyPlainTextSession()
        cipher.available = false

        // Still signed in for this run, from memory only.
        assertEquals(session, sessionStore.loadSession())
        assertFalse(storedText().contains(session.idToken))
        assertNull(SharedPreferencesSessionStore(context, cipher).loadSession())
    }

    @Test
    fun sessionThatCannotBeDecrypted_meansSignedOut_andIsRemoved() {
        prefs.edit().putString(SharedPreferencesSessionStore.KEY_SESSION_BLOB, "not-a-session").commit()

        assertNull(sessionStore.loadSession())
        assertFalse(prefs.contains(SharedPreferencesSessionStore.KEY_SESSION_BLOB))
    }

    @Test
    fun whenEncryptionIsUnavailable_sessionIsKeptInMemoryOnly() {
        cipher.available = false
        sessionStore.saveSession(session)

        assertEquals(session, sessionStore.loadSession())
        assertFalse(prefs.contains(SharedPreferencesSessionStore.KEY_SESSION_BLOB))
        assertFalse(storedText().contains(session.idToken))
        assertNull(SharedPreferencesSessionStore(context, cipher).loadSession())
    }

    @Test
    fun clearSession_removesEncryptedAndPlainTextCopies() {
        writeLegacyPlainTextSession()
        sessionStore.saveSession(session)
        sessionStore.clearSession()

        assertNull(sessionStore.loadSession())
        assertNull(SharedPreferencesSessionStore(context, cipher).loadSession())
        assertFalse(prefs.contains(SharedPreferencesSessionStore.KEY_SESSION_BLOB))
        assertFalse(prefs.contains(SharedPreferencesSessionStore.LEGACY_KEY_ID_TOKEN))
    }

    @Test
    fun screenLockRequirement_isOnByDefault_andSurvivesSignOut() {
        assertTrue(sessionStore.isScreenLockRequired())

        sessionStore.setScreenLockRequired(false)
        sessionStore.clearSession()

        assertFalse(sessionStore.isScreenLockRequired())
        assertFalse(SharedPreferencesSessionStore(context, cipher).isScreenLockRequired())
    }

    @Test
    fun diagnosticLog_isOffByDefault_andIsStored() {
        assertFalse(sessionStore.isDiagnosticLogEnabled())

        sessionStore.setDiagnosticLogEnabled(true)

        assertTrue(SharedPreferencesSessionStore(context, cipher).isDiagnosticLogEnabled())
        sessionStore.setDiagnosticLogEnabled(false)
        assertFalse(SharedPreferencesSessionStore(context, cipher).isDiagnosticLogEnabled())
    }

    @Test
    fun wakeOnOpen_isOnByDefault_andSurvivesSignOut() {
        assertTrue(sessionStore.isWakeOnOpenEnabled())

        sessionStore.setWakeOnOpenEnabled(false)
        sessionStore.clearSession()

        assertFalse(SharedPreferencesSessionStore(context, cipher).isWakeOnOpenEnabled())
    }

    @Test
    fun units_followTheWatchRegionUntilChosen_thenTheChoiceWins() {
        fun storeIn(locale: java.util.Locale) = SharedPreferencesSessionStore(context, cipher) { locale }

        assertTrue(storeIn(java.util.Locale.US).isFahrenheitPreferred())
        assertTrue(storeIn(java.util.Locale.US).isMilesPreferred())
        assertTrue(storeIn(java.util.Locale.US).isPsiPreferred())
        // United Kingdom: miles, PSI, and Celsius
        assertFalse(storeIn(java.util.Locale.UK).isFahrenheitPreferred())
        assertTrue(storeIn(java.util.Locale.UK).isMilesPreferred())
        assertTrue(storeIn(java.util.Locale.UK).isPsiPreferred())
        assertFalse(storeIn(java.util.Locale.GERMANY).isFahrenheitPreferred())
        assertFalse(storeIn(java.util.Locale.GERMANY).isMilesPreferred())
        assertFalse(storeIn(java.util.Locale.GERMANY).isPsiPreferred())

        val german = storeIn(java.util.Locale.GERMANY)
        german.setMilesPreferred(true)
        german.setFahrenheitPreferred(true)
        german.setPsiPreferred(true)
        assertTrue(storeIn(java.util.Locale.GERMANY).isMilesPreferred())
        assertTrue(storeIn(java.util.Locale.GERMANY).isFahrenheitPreferred())
        assertTrue(storeIn(java.util.Locale.GERMANY).isPsiPreferred())
        // ...and it survives a sign-out.
        german.clearSession()
        assertTrue(german.isMilesPreferred())
        assertTrue(german.isPsiPreferred())
    }

    @Test
    fun sessionJson_roundTrips_andRejectsGarbage() {
        with(SharedPreferencesSessionStore) {
            assertEquals(session, sessionFromJson(session.toJson()))
            assertNull(sessionFromJson("{"))
            assertNull(sessionFromJson("{\"uid\":\"u\"}"))
        }
    }


    @Test
    fun passingKeystoreFault_doesNotSignTheUserOut() {
        sessionStore.saveSession(session)
        val restarted = SharedPreferencesSessionStore(context, cipher)
        cipher.passingFaults = 2
        assertTrue(runCatching { restarted.restoreSession() }.exceptionOrNull() is SecretUnavailableException)

        // Not readable at this moment...
        assertNull(restarted.loadSession())
        assertTrue(prefs.contains(SharedPreferencesSessionStore.KEY_SESSION_BLOB))
        // ...and back at the next try, where it used to be deleted.
        assertEquals(session, restarted.loadSession())
    }

    @Test
    fun renewedTokensThatCannotBeEncrypted_doNotDeleteTheStoredSignIn() {
        sessionStore.saveSession(session)

        // One failed encryption while saving renewed tokens of the same account...
        cipher.available = false
        sessionStore.saveSession(session.copy(idToken = "renewed-id-token"))
        assertEquals("renewed-id-token", sessionStore.loadSession()?.idToken)
        cipher.available = true

        // ...must not leave the watch signed out at its next start.
        val afterRestart = SharedPreferencesSessionStore(context, cipher).loadSession()
        assertEquals(session.uid, afterRestart?.uid)
    }

    @Test
    fun anotherAccountThatCannotBeEncrypted_doesNotLeaveTheFirstAccountStored() {
        sessionStore.saveSession(session)

        cipher.available = false
        sessionStore.saveSession(session.copy(uid = "another-user"))
        cipher.available = true

        assertNull(SharedPreferencesSessionStore(context, cipher).loadSession())
    }

    @Test
    fun watchSeenWithoutScreenLock_isRemembered_acrossRestartAndSignOut() {
        assertFalse(sessionStore.wasSeenWithoutScreenLock())

        sessionStore.setSeenWithoutScreenLock(true)
        sessionStore.clearSession()

        assertTrue(sessionStore.wasSeenWithoutScreenLock())
        assertTrue(SharedPreferencesSessionStore(context, cipher).wasSeenWithoutScreenLock())

        sessionStore.setSeenWithoutScreenLock(false)
        assertFalse(SharedPreferencesSessionStore(context, cipher).wasSeenWithoutScreenLock())
    }

    @Test
    fun signOut_isWrittenBeforeTheCallReturns() {
        // commit() writes at once. apply() leaves the write for later: killed before then, the
        // app would start signed in again.
        val writes = mutableListOf<String>()
        val recording = object : android.content.ContextWrapper(context) {
            override fun getApplicationContext(): Context = this
            override fun getSharedPreferences(name: String, mode: Int): SharedPreferences {
                val real = super.getSharedPreferences(name, mode)
                return object : SharedPreferences by real {
                    override fun edit(): SharedPreferences.Editor {
                        val editor = real.edit()
                        return object : SharedPreferences.Editor by editor {
                            override fun commit(): Boolean {
                                writes += "commit"
                                return editor.commit()
                            }

                            override fun apply() {
                                writes += "apply"
                                editor.apply()
                            }
                        }
                    }
                }
            }
        }
        val store = SharedPreferencesSessionStore(recording, cipher)
        store.saveSession(session)
        writes.clear()

        store.clearSession()
        assertEquals(listOf("commit"), writes)
        assertNull(SharedPreferencesSessionStore(context, cipher).loadSession())
    }
}
