package com.droid.lucidgravitywatch.summary

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import com.droid.lucidgravitywatch.model.GravityVehicleSnapshot
import com.droid.lucidgravitywatch.model.LockState
import org.json.JSONObject
import kotlin.math.roundToInt

/**
 * The few facts about the car that the tile and the watch face complication show, as of
 * [updatedAtMs] (wall clock). Kept on the watch so they can be drawn without contacting Lucid.
 */
data class VehicleSummary(
    val vehicleId: String,
    val nickname: String,
    val batteryPercent: Int,
    val rangeKm: Double,
    val lockState: LockState,
    val isCharging: Boolean,
    val isPluggedIn: Boolean,
    val updatedAtMs: Long,
    /** Vehicle clock, separate from the local cache write. Zero for legacy or undated readings. */
    val reportedAtMs: Long = 0L,
    /** A door, the frunk or the trunk was reported open: [lockState] LOCKED is then not a shut car. */
    val hasOpenClosure: Boolean = false
) {
    /** Whether [other] would look different on the tile or complication (time aside). */
    fun differsVisiblyFrom(other: VehicleSummary?): Boolean =
        other == null ||
            vehicleId != other.vehicleId ||
            nickname != other.nickname ||
            batteryPercent != other.batteryPercent ||
            rangeKm.roundToInt() != other.rangeKm.roundToInt() ||
            lockState != other.lockState ||
            hasOpenClosure != other.hasOpenClosure ||
            isCharging != other.isCharging ||
            isPluggedIn != other.isPluggedIn

    fun toJson(): String = JSONObject()
        .put("vehicleId", vehicleId)
        .put("nickname", nickname)
        .put("batteryPercent", batteryPercent)
        .put("rangeKm", rangeKm)
        .put("lockState", lockState.name)
        .put("isCharging", isCharging)
        .put("isPluggedIn", isPluggedIn)
        .put("updatedAtMs", updatedAtMs)
        .put("reportedAtMs", reportedAtMs)
        .put("hasOpenClosure", hasOpenClosure)
        .toString()

    companion object {
        fun from(snapshot: GravityVehicleSnapshot, nowMs: Long): VehicleSummary = VehicleSummary(
            vehicleId = snapshot.vehicleId,
            nickname = snapshot.nickname,
            batteryPercent = snapshot.batteryPercent.roundToInt().coerceIn(0, 100),
            rangeKm = snapshot.remainingRangeKm.takeIf { it.isFinite() && it >= 0.0 } ?: 0.0,
            lockState = snapshot.lockState,
            isCharging = snapshot.chargeState.isActivelyCharging,
            isPluggedIn = snapshot.chargeState.isCablePluggedIn,
            updatedAtMs = nowMs,
            reportedAtMs = snapshot.lastUpdatedMs,
            hasOpenClosure = snapshot.openClosuresText != null
        )

        fun fromJson(json: String): VehicleSummary? = runCatching {
            val obj = JSONObject(json)
            val vehicleId = obj.optString("vehicleId")
            if (vehicleId.isBlank()) return null
            VehicleSummary(
                vehicleId = vehicleId,
                nickname = obj.optString("nickname"),
                batteryPercent = obj.optInt("batteryPercent", 0).coerceIn(0, 100),
                rangeKm = obj.optDouble("rangeKm", 0.0),
                lockState = runCatching { LockState.valueOf(obj.optString("lockState")) }
                    .getOrDefault(LockState.UNKNOWN),
                isCharging = obj.optBoolean("isCharging", false),
                isPluggedIn = obj.optBoolean("isPluggedIn", false),
                updatedAtMs = obj.optLong("updatedAtMs", 0L),
                reportedAtMs = obj.optLong("reportedAtMs", 0L),
                hasOpenClosure = obj.optBoolean("hasOpenClosure", false)
            )
        }.getOrNull()
    }
}

/** Where the last [VehicleSummary] is kept between app runs. */
interface VehicleSummaryStore {
    fun load(): VehicleSummary?
    fun save(summary: VehicleSummary)
    fun clear()

    /**
     * The mark of a sign-in that Lucid Cloud has refused for good (see
     * [VehicleSummaryTracker.currentOrRefreshed]), or null. Kept apart from the summary:
     * [clear] leaves it alone.
     */
    fun loadExpiredSignIn(): String? = null
    fun saveExpiredSignIn(mark: String?) {}
}

/**
 * Keeps the summary in its own preferences file. It holds no credentials (battery level, range,
 * lock state, the car's nickname, and a short one-way mark of a sign-in that has expired); like
 * all app data it is excluded from backups.
 */
class SharedPreferencesVehicleSummaryStore(context: Context) : VehicleSummaryStore {
    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    override fun load(): VehicleSummary? = prefs.getString(KEY_SUMMARY, null)?.let(VehicleSummary::fromJson)

    override fun save(summary: VehicleSummary) {
        prefs.edit { putString(KEY_SUMMARY, summary.toJson()) }
    }

    override fun clear() {
        prefs.edit { remove(KEY_SUMMARY) }
    }

    override fun loadExpiredSignIn(): String? = prefs.getString(KEY_EXPIRED_SIGN_IN, null)

    override fun saveExpiredSignIn(mark: String?) {
        prefs.edit { if (mark == null) remove(KEY_EXPIRED_SIGN_IN) else putString(KEY_EXPIRED_SIGN_IN, mark) }
    }

    companion object {
        const val PREFS_NAME = "lucid_vehicle_summary"
        private const val KEY_SUMMARY = "summary"
        private const val KEY_EXPIRED_SIGN_IN = "expired_sign_in"
    }
}

class InMemoryVehicleSummaryStore : VehicleSummaryStore {
    private var summary: VehicleSummary? = null
    private var expiredSignIn: String? = null
    override fun loadExpiredSignIn(): String? = expiredSignIn
    override fun saveExpiredSignIn(mark: String?) {
        expiredSignIn = mark
    }
    override fun load(): VehicleSummary? = summary
    override fun save(summary: VehicleSummary) {
        this.summary = summary
    }

    override fun clear() {
        summary = null
    }
}
