package com.droid.lucidgravitywatch.storage

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import com.droid.lucidgravitywatch.model.PollProfile
import com.droid.lucidgravitywatch.model.LucidRegion
import com.droid.lucidgravitywatch.model.LucidSession
import com.droid.lucidgravitywatch.util.UnitDefaults
import org.json.JSONObject
import java.util.Locale
import java.util.UUID

interface SessionStore {
    fun saveSession(session: LucidSession)
    fun loadSession(): LucidSession?
    /** Boot must distinguish temporarily unreadable storage from an absent session. */
    fun restoreSession(): LucidSession? = loadSession()
    fun clearSession()
    fun getDeviceId(): String
    fun getSelectedVehicleId(): String?
    fun setSelectedVehicleId(vehicleId: String?)
    fun isFahrenheitPreferred(): Boolean
    fun setFahrenheitPreferred(fahrenheit: Boolean)

    /** Distances in miles (else kilometres). Until chosen, follows the watch's region. */
    fun isMilesPreferred(): Boolean
    fun setMilesPreferred(miles: Boolean)

    /** Tire pressure in PSI (else Bar). Until chosen, follows the watch's region. */
    fun isPsiPreferred(): Boolean = UnitDefaults.usesPsi()
    fun setPsiPreferred(psi: Boolean) {}

    /**
     * Whether commands that open the car up (unlock, frunk, trunk, vent windows, charge port)
     * need the watch to have a screen lock. On by default.
     */
    fun isScreenLockRequired(): Boolean
    fun setScreenLockRequired(required: Boolean)

    /**
     * Whether this watch was seen without a screen lock while signed in. A lock that turns up
     * afterwards may be the PIN of whoever picked the watch up, so it is not taken as the
     * owner's until the owner has signed in again with the password.
     */
    fun wasSeenWithoutScreenLock(): Boolean = false
    fun setSeenWithoutScreenLock(seen: Boolean) {}

    /** Whether opening the app wakes a sleeping car by itself. On by default. */
    fun privateSurfaces(): Boolean = false
    fun setPrivateSurfaces(enabled: Boolean) {}

    fun pollProfile(): PollProfile = PollProfile.BALANCED
    fun savePollProfile(profile: PollProfile) {}

    fun isWakeOnOpenEnabled(): Boolean
    fun setWakeOnOpenEnabled(enabled: Boolean)

    /**
     * Whether the diagnostic log is switched on (see DiagnosticLog). Off until the wearer turns
     * it on, and off again after a sign-out.
     */
    fun isDiagnosticLogEnabled(): Boolean = false
    fun setDiagnosticLogEnabled(enabled: Boolean) {}
}

/**
 * Keeps the sign-in session in app-private preferences, encrypted with [cipher] (a key held in
 * the Android Keystore). The session's tokens can unlock the car, so they are never written in
 * plain text, and the preferences file is excluded from backups (see res/xml).
 *
 * The decrypted session is also kept in memory, because it is read on every poll. If encryption
 * is unavailable the session lives in memory only and the user signs in again next launch.
 */
class SharedPreferencesSessionStore(
    context: Context,
    private val cipher: SecretCipher = KeystoreSecretCipher(),
    /** The watch's region decides the units until the user picks them. */
    private val locale: () -> Locale = Locale::getDefault
) : SessionStore {
    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private val lock = Any()
    private var cachedSession: LucidSession? = null
    private var cacheLoaded = false

    override fun saveSession(session: LucidSession) {
        synchronized(lock) {
            val sameAccount = cacheLoaded && cachedSession?.uid == session.uid
            cachedSession = session
            cacheLoaded = true
            val encrypted = cipher.encrypt(session.toJson())
            prefs.edit {
                removeLegacyPlainTextSession()
                when {
                    encrypted != null -> putString(KEY_SESSION_BLOB, encrypted)
                    // Renewed tokens of the account that is already stored could not be encrypted
                    // this time. The stored sign-in stays: older tokens are never worse than none,
                    // and the next save replaces them.
                    sameAccount -> Unit
                    else -> remove(KEY_SESSION_BLOB)
                }
            }
        }
    }

    override fun loadSession(): LucidSession? = try {
        restoreSession()
    } catch (_: SecretUnavailableException) {
        null
    }

    override fun restoreSession(): LucidSession? = synchronized(lock) {
        if (!cacheLoaded) {
            cachedSession = readStoredSession()
            cacheLoaded = true
        }
        cachedSession
    }

    private fun readStoredSession(): LucidSession? {
        val blob = prefs.getString(KEY_SESSION_BLOB, null)
        if (!blob.isNullOrBlank()) {
            val session = cipher.decrypt(blob)?.let(::sessionFromJson)
            if (session == null) {
                // Not decryptable (e.g. the Keystore key is gone): the stored session is useless.
                prefs.edit { remove(KEY_SESSION_BLOB) }
            }
            return session
        }
        // Earlier versions stored the session in plain text: re-store it encrypted.
        val legacy = readLegacyPlainTextSession() ?: return null
        val encrypted = cipher.encrypt(legacy.toJson())
        prefs.edit {
            removeLegacyPlainTextSession()
            if (encrypted != null) putString(KEY_SESSION_BLOB, encrypted)
        }
        return legacy
    }

    private fun readLegacyPlainTextSession(): LucidSession? {
        val idToken = prefs.getString(LEGACY_KEY_ID_TOKEN, null)
        if (idToken.isNullOrBlank()) return null
        return LucidSession(
            uid = prefs.getString(LEGACY_KEY_UID, "").orEmpty(),
            idToken = idToken,
            refreshToken = prefs.getString(LEGACY_KEY_REFRESH_TOKEN, "").orEmpty(),
            gigyaJwt = prefs.getString(LEGACY_KEY_GIGYA_JWT, "").orEmpty(),
            expiryTimeSec = prefs.getInt(LEGACY_KEY_EXPIRY_SEC, 0),
            userEmail = prefs.getString(LEGACY_KEY_EMAIL, "").orEmpty(),
            firstName = prefs.getString(LEGACY_KEY_FIRST_NAME, "").orEmpty(),
            lastName = prefs.getString(LEGACY_KEY_LAST_NAME, "").orEmpty(),
            region = LucidRegion.fromCode(prefs.getString(LEGACY_KEY_REGION, LucidRegion.US.code))
        )
    }

    private fun SharedPreferences.Editor.removeLegacyPlainTextSession() {
        LEGACY_SESSION_KEYS.forEach { remove(it) }
    }

    override fun clearSession() {
        synchronized(lock) {
            cachedSession = null
            cacheLoaded = true
            // Written before this returns: a sign-out must hold even if the app is killed right
            // after it, when a write left for later would never happen.
            prefs.edit(commit = true) {
                remove(KEY_SESSION_BLOB)
                removeLegacyPlainTextSession()
                remove(KEY_SELECTED_VEHICLE_ID)
            }
        }
    }

    override fun getDeviceId(): String {
        val existing = prefs.getString(KEY_DEVICE_ID, null)
        if (!existing.isNullOrBlank()) return existing
        val generated = UUID.randomUUID().toString().replace("-", "").take(16)
        prefs.edit { putString(KEY_DEVICE_ID, generated) }
        return generated
    }

    override fun getSelectedVehicleId(): String? = prefs.getString(KEY_SELECTED_VEHICLE_ID, null)

    override fun setSelectedVehicleId(vehicleId: String?) {
        prefs.edit { putString(KEY_SELECTED_VEHICLE_ID, vehicleId) }
    }

    override fun isFahrenheitPreferred(): Boolean =
        if (prefs.contains(KEY_USE_FAHRENHEIT)) {
            prefs.getBoolean(KEY_USE_FAHRENHEIT, true)
        } else {
            UnitDefaults.usesFahrenheit(locale())
        }

    override fun setFahrenheitPreferred(fahrenheit: Boolean) {
        prefs.edit { putBoolean(KEY_USE_FAHRENHEIT, fahrenheit) }
    }

    override fun isMilesPreferred(): Boolean =
        if (prefs.contains(KEY_USE_MILES)) {
            prefs.getBoolean(KEY_USE_MILES, true)
        } else {
            UnitDefaults.usesMiles(locale())
        }

    override fun setMilesPreferred(miles: Boolean) {
        prefs.edit { putBoolean(KEY_USE_MILES, miles) }
    }

    override fun isPsiPreferred(): Boolean =
        if (prefs.contains(KEY_USE_PSI)) {
            prefs.getBoolean(KEY_USE_PSI, true)
        } else {
            UnitDefaults.usesPsi(locale())
        }

    override fun setPsiPreferred(psi: Boolean) {
        prefs.edit { putBoolean(KEY_USE_PSI, psi) }
    }

    override fun isScreenLockRequired(): Boolean = prefs.getBoolean(KEY_REQUIRE_SCREEN_LOCK, true)

    override fun setScreenLockRequired(required: Boolean) {
        prefs.edit { putBoolean(KEY_REQUIRE_SCREEN_LOCK, required) }
    }

    override fun wasSeenWithoutScreenLock(): Boolean = prefs.getBoolean(KEY_SEEN_WITHOUT_SCREEN_LOCK, false)

    override fun setSeenWithoutScreenLock(seen: Boolean) {
        if (seen == wasSeenWithoutScreenLock()) return
        // Written at once: it must not be lost when the app is killed a moment later.
        prefs.edit(commit = true) { putBoolean(KEY_SEEN_WITHOUT_SCREEN_LOCK, seen) }
    }

    override fun privateSurfaces() = prefs.getBoolean("private_surfaces", false)

    override fun setPrivateSurfaces(enabled: Boolean) {
        prefs.edit { putBoolean("private_surfaces", enabled) }
    }

    override fun pollProfile() = PollProfile.entries.firstOrNull {
        it.name == prefs.getString("poll_profile", null)
    } ?: PollProfile.BALANCED

    override fun savePollProfile(profile: PollProfile) {
        prefs.edit { putString("poll_profile", profile.name) }
    }

    override fun isWakeOnOpenEnabled(): Boolean = prefs.getBoolean(KEY_WAKE_ON_OPEN, true)

    override fun setWakeOnOpenEnabled(enabled: Boolean) {
        prefs.edit { putBoolean(KEY_WAKE_ON_OPEN, enabled) }
    }

    override fun isDiagnosticLogEnabled(): Boolean = prefs.getBoolean(KEY_DIAGNOSTIC_LOG, false)

    override fun setDiagnosticLogEnabled(enabled: Boolean) {
        prefs.edit { putBoolean(KEY_DIAGNOSTIC_LOG, enabled) }
    }

    companion object {
        const val PREFS_NAME = "lucid_gravity_watch_session"
        internal const val KEY_SESSION_BLOB = "session_v2"
        internal const val LEGACY_KEY_UID = "uid"
        internal const val LEGACY_KEY_ID_TOKEN = "id_token"
        internal const val LEGACY_KEY_REFRESH_TOKEN = "refresh_token"
        internal const val LEGACY_KEY_GIGYA_JWT = "gigya_jwt"
        internal const val LEGACY_KEY_EXPIRY_SEC = "expiry_time_sec"
        internal const val LEGACY_KEY_EMAIL = "user_email"
        internal const val LEGACY_KEY_FIRST_NAME = "first_name"
        internal const val LEGACY_KEY_LAST_NAME = "last_name"
        internal const val LEGACY_KEY_REGION = "region"
        private val LEGACY_SESSION_KEYS = listOf(
            LEGACY_KEY_UID,
            LEGACY_KEY_ID_TOKEN,
            LEGACY_KEY_REFRESH_TOKEN,
            LEGACY_KEY_GIGYA_JWT,
            LEGACY_KEY_EXPIRY_SEC,
            LEGACY_KEY_EMAIL,
            LEGACY_KEY_FIRST_NAME,
            LEGACY_KEY_LAST_NAME,
            LEGACY_KEY_REGION
        )
        private const val KEY_DEVICE_ID = "device_id"
        private const val KEY_SELECTED_VEHICLE_ID = "selected_vehicle_id"
        private const val KEY_USE_FAHRENHEIT = "use_fahrenheit"
        private const val KEY_USE_MILES = "use_miles"
        private const val KEY_USE_PSI = "use_psi"
        private const val KEY_REQUIRE_SCREEN_LOCK = "require_screen_lock"
        private const val KEY_SEEN_WITHOUT_SCREEN_LOCK = "seen_without_screen_lock"
        private const val KEY_WAKE_ON_OPEN = "wake_on_open"
        private const val KEY_DIAGNOSTIC_LOG = "diagnostic_log"

        internal fun LucidSession.toJson(): String = JSONObject()
            .put("uid", uid)
            .put("idToken", idToken)
            .put("refreshToken", refreshToken)
            .put("gigyaJwt", gigyaJwt)
            .put("expiryTimeSec", expiryTimeSec)
            .put("userEmail", userEmail)
            .put("firstName", firstName)
            .put("lastName", lastName)
            .put("region", region.code)
            .toString()

        internal fun sessionFromJson(json: String): LucidSession? = runCatching {
            val obj = JSONObject(json)
            val idToken = obj.optString("idToken")
            if (idToken.isBlank()) return null
            LucidSession(
                uid = obj.optString("uid"),
                idToken = idToken,
                refreshToken = obj.optString("refreshToken"),
                gigyaJwt = obj.optString("gigyaJwt"),
                expiryTimeSec = obj.optInt("expiryTimeSec", 0),
                userEmail = obj.optString("userEmail"),
                firstName = obj.optString("firstName"),
                lastName = obj.optString("lastName"),
                region = LucidRegion.fromCode(obj.optString("region", LucidRegion.US.code))
            )
        }.getOrNull()
    }
}

class InMemorySessionStore : SessionStore {
    private var session: LucidSession? = null
    private var deviceId: String = "a1b2c3d4e5f60001"
    private var selectedVehicleId: String? = null
    private var useFahrenheit: Boolean = true
    private var useMiles: Boolean = true
    private var requireScreenLock: Boolean = true
    private var seenWithoutScreenLock: Boolean = false
    private var wakeOnOpen: Boolean = true
    private var privateMode = false
    override fun privateSurfaces() = privateMode
    override fun setPrivateSurfaces(enabled: Boolean) { privateMode = enabled }

    override fun saveSession(session: LucidSession) {
        this.session = session
    }

    override fun loadSession(): LucidSession? = session

    override fun clearSession() {
        session = null
        selectedVehicleId = null
    }

    override fun getDeviceId(): String = deviceId

    override fun getSelectedVehicleId(): String? = selectedVehicleId

    override fun setSelectedVehicleId(vehicleId: String?) {
        selectedVehicleId = vehicleId
    }

    override fun isFahrenheitPreferred(): Boolean = useFahrenheit

    override fun setFahrenheitPreferred(fahrenheit: Boolean) {
        useFahrenheit = fahrenheit
    }

    override fun isMilesPreferred(): Boolean = useMiles

    override fun setMilesPreferred(miles: Boolean) {
        useMiles = miles
    }

    private var usePsi: Boolean = true

    override fun isPsiPreferred(): Boolean = usePsi

    override fun setPsiPreferred(psi: Boolean) {
        usePsi = psi
    }

    override fun isScreenLockRequired(): Boolean = requireScreenLock

    override fun setScreenLockRequired(required: Boolean) {
        requireScreenLock = required
    }

    override fun wasSeenWithoutScreenLock(): Boolean = seenWithoutScreenLock

    override fun setSeenWithoutScreenLock(seen: Boolean) {
        seenWithoutScreenLock = seen
    }

    override fun isWakeOnOpenEnabled(): Boolean = wakeOnOpen

    override fun setWakeOnOpenEnabled(enabled: Boolean) {
        wakeOnOpen = enabled
    }

    private var diagnosticLog: Boolean = false

    override fun isDiagnosticLogEnabled(): Boolean = diagnosticLog

    override fun setDiagnosticLogEnabled(enabled: Boolean) {
        diagnosticLog = enabled
    }
}
