package com.droid.lucidgravitywatch.storage

import android.app.Application
import android.app.KeyguardManager
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.droid.lucidgravitywatch.LucidServices
import com.droid.lucidgravitywatch.model.LucidRegion
import com.droid.lucidgravitywatch.model.LucidSession
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk = [34], application = Application::class)
class ScreenLockCheckTest {

    /** Stands in for the Android Keystore cipher, which Robolectric doesn't provide. */
    private class PlainCipher : SecretCipher {
        override fun encrypt(plain: String): String = "plain:$plain"
        override fun decrypt(encoded: String): String? = encoded.removePrefix("plain:")
    }

    /** Counts what the check asks and writes. */
    private class CountingStore(private val inner: SessionStore = InMemorySessionStore()) : SessionStore by inner {
        var sessionReads = 0
        var writes = 0
        var unreadable = false
        var broken = false

        override fun restoreSession(): LucidSession? {
            sessionReads++
            if (unreadable) throw SecretUnavailableException(IllegalStateException("Keystore busy"))
            return inner.loadSession()
        }

        override fun wasSeenWithoutScreenLock(): Boolean {
            if (broken) throw IllegalStateException("storage failed")
            return inner.wasSeenWithoutScreenLock()
        }

        override fun setSeenWithoutScreenLock(seen: Boolean) {
            writes++
            inner.setSeenWithoutScreenLock(seen)
        }
    }

    private val session = LucidSession(
        uid = "user-01",
        idToken = "id-token",
        refreshToken = "refresh-token",
        gigyaJwt = "gigya",
        expiryTimeSec = Int.MAX_VALUE,
        userEmail = "driver@lucidmotors.com",
        firstName = "Elena",
        lastName = "Vance",
        region = LucidRegion.US
    )

    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        LucidServices.setForTest(null)
    }

    @After
    fun tearDown() {
        LucidServices.setForTest(null)
    }

    private fun setWatchHasScreenLock(secure: Boolean) {
        shadowOf(context.getSystemService(Context.KEYGUARD_SERVICE) as KeyguardManager).setIsDeviceSecure(secure)
    }

    @Test
    fun signedInWatchWithoutScreenLock_isStored_andALockSetLaterDoesNotClearIt() {
        val store = SharedPreferencesSessionStore(context, PlainCipher())
        store.saveSession(session)
        val check = ScreenLockCheck(store, isDeviceSecure = { LucidServices.isDeviceSecure(context) })

        setWatchHasScreenLock(true)
        check.noteMissingLock()
        assertFalse(store.wasSeenWithoutScreenLock())

        setWatchHasScreenLock(false)
        check.noteMissingLock()
        assertTrue(store.wasSeenWithoutScreenLock())

        // Whoever holds the watch sets a PIN: what was seen stays, also for an app started anew.
        setWatchHasScreenLock(true)
        check.noteMissingLock()
        assertTrue(store.wasSeenWithoutScreenLock())
        assertTrue(SharedPreferencesSessionStore(context, PlainCipher()).wasSeenWithoutScreenLock())
    }

    @Test
    fun signedOutWatchWithoutScreenLock_isNotMarked() {
        val store = CountingStore()
        var asked = 0
        val check = ScreenLockCheck(store, isDeviceSecure = { asked++; false })

        check.noteMissingLock()

        assertFalse(store.wasSeenWithoutScreenLock())
        assertEquals(0, store.writes)
        assertEquals(0, asked)

        // After a sign-out too.
        store.saveSession(session)
        store.clearSession()
        check.noteMissingLock()
        assertEquals(0, store.writes)
    }

    @Test
    fun nothingIsWritten_whenTheWatchHasItsLock_orTheMissingLockIsStoredAlready() {
        val store = CountingStore().apply { saveSession(session) }
        var secure = true
        var asked = 0
        val check = ScreenLockCheck(store, isDeviceSecure = { asked++; secure })

        repeat(3) { check.noteMissingLock() }
        assertEquals(0, store.writes)
        assertEquals(3, asked)

        secure = false
        check.noteMissingLock()
        assertEquals(1, store.writes)
        assertTrue(store.wasSeenWithoutScreenLock())

        // Stored: from here on the check asks nothing more and writes nothing more.
        val readsBefore = store.sessionReads
        repeat(3) { check.noteMissingLock() }
        assertEquals(1, store.writes)
        assertEquals(4, asked)
        assertEquals(readsBefore, store.sessionReads)
    }

    @Test
    fun storedSignInThatCannotBeReadNow_countsAsSignedIn() {
        val store = CountingStore().apply { unreadable = true }
        val check = ScreenLockCheck(store, isDeviceSecure = { false })

        check.noteMissingLock()

        assertTrue(store.wasSeenWithoutScreenLock())
    }

    @Test
    fun aFailureInTheCheck_neverReachesTheCaller_andMarksNothing() {
        val store = CountingStore().apply { saveSession(session) }
        ScreenLockCheck(store, isDeviceSecure = { throw SecurityException("no keyguard") }).noteMissingLock()
        assertEquals(0, store.writes)

        store.broken = true
        ScreenLockCheck(store, isDeviceSecure = { false }).noteMissingLock()
        assertEquals(0, store.writes)
    }

    @Test
    fun theAppsOwnServices_lookAtTheWatchsRealScreenLock() {
        // The objects the tile and the complication get when nothing is replaced for a test.
        val services = LucidServices.get(context)
        services.sessionStore.saveSession(session)

        setWatchHasScreenLock(true)
        services.screenLockCheck.noteMissingLock()
        assertFalse(services.sessionStore.wasSeenWithoutScreenLock())

        setWatchHasScreenLock(false)
        services.screenLockCheck.noteMissingLock()
        assertTrue(services.sessionStore.wasSeenWithoutScreenLock())
    }

    @Test
    fun brokenLockCanary_onAWatchThatHasALock_countsLikeAMissingLock_andIsRemoved() {
        val store = CountingStore().apply { saveSession(session) }
        val canary = FakeLockCanary(armed = true)
        val check = ScreenLockCheck(store, isDeviceSecure = { true }, lockCanary = canary)

        check.noteMissingLock()
        assertFalse(store.wasSeenWithoutScreenLock())
        assertTrue(canary.armed)
        assertEquals(0, store.writes)

        // The lock was taken off and a PIN set again between two looks.
        canary.stateWhenArmed = LockCanary.State.BROKEN
        check.noteMissingLock()
        assertTrue(store.wasSeenWithoutScreenLock())
        assertEquals(1, canary.disarmCalls)
        assertFalse(canary.armed)

        // Stored: the canary is not asked again.
        val asked = canary.stateCalls
        check.noteMissingLock()
        assertEquals(asked, canary.stateCalls)
        assertEquals(1, store.writes)
    }

    @Test
    fun intactOrUnavailableLockCanary_changesNothing() {
        listOf(
            FakeLockCanary(armed = true),
            FakeLockCanary(armed = false),
            FakeLockCanary(stateWhenArmed = LockCanary.State.UNAVAILABLE, armed = true)
        ).forEach { canary ->
            val store = CountingStore().apply { saveSession(session) }
            val wasArmed = canary.armed

            ScreenLockCheck(store, isDeviceSecure = { true }, lockCanary = canary).noteMissingLock()

            assertFalse(store.wasSeenWithoutScreenLock())
            assertEquals(0, store.writes)
            assertEquals(0, canary.disarmCalls)
            assertEquals(wasArmed, canary.armed)
        }
    }

    @Test
    fun lockCanary_isNotAsked_whenSignedOut_andIsRemovedWhenTheLockIsSeenMissing() {
        val signedOut = CountingStore()
        val canary = FakeLockCanary(stateWhenArmed = LockCanary.State.BROKEN, armed = true)
        ScreenLockCheck(signedOut, isDeviceSecure = { true }, lockCanary = canary).noteMissingLock()
        assertEquals(0, canary.stateCalls)
        assertEquals(0, signedOut.writes)
        assertTrue(canary.armed)

        // No lock on the watch: the canary need not be asked, and has nothing left to tell.
        val signedIn = CountingStore().apply { saveSession(session) }
        val intact = FakeLockCanary(armed = true)
        ScreenLockCheck(signedIn, isDeviceSecure = { false }, lockCanary = intact).noteMissingLock()
        assertTrue(signedIn.wasSeenWithoutScreenLock())
        assertEquals(0, intact.stateCalls)
        assertFalse(intact.armed)
    }

    @Test
    fun theAppsOwnServices_shareOneLockCanary_whichIsUnavailableWhereThereIsNoKeystore() {
        val services = LucidServices.get(context)
        services.sessionStore.saveSession(session)
        setWatchHasScreenLock(true)

        assertTrue(services.lockCanary is KeystoreLockCanary)
        services.lockCanary.armAndCheck()
        assertEquals(LockCanary.State.UNAVAILABLE, services.lockCanary.state())
        services.screenLockCheck.noteMissingLock()
        assertFalse(services.sessionStore.wasSeenWithoutScreenLock())
    }
}
