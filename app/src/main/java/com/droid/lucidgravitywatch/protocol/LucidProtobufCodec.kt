package com.droid.lucidgravitywatch.protocol

import com.droid.lucidgravitywatch.model.BatteryPreconStatus
import com.droid.lucidgravitywatch.model.CABIN_READING_HOLD_MS
import com.droid.lucidgravitywatch.model.ChargeAction
import com.droid.lucidgravitywatch.model.ChargeState
import com.droid.lucidgravitywatch.model.DefrostState
import com.droid.lucidgravitywatch.model.DoorState
import com.droid.lucidgravitywatch.model.GearPosition
import com.droid.lucidgravitywatch.model.GravityVehicleSnapshot
import com.droid.lucidgravitywatch.model.HvacPower
import com.droid.lucidgravitywatch.model.LightAction
import com.droid.lucidgravitywatch.model.LockState
import com.droid.lucidgravitywatch.model.LucidRegion
import com.droid.lucidgravitywatch.model.LucidSession
import com.droid.lucidgravitywatch.model.PowerState
import com.droid.lucidgravitywatch.model.SeatClimateMode
import com.droid.lucidgravitywatch.model.SteeringHeaterStatus
import com.droid.lucidgravitywatch.model.SteeringWheelHeaterLevel
import com.droid.lucidgravitywatch.model.WindowState
import com.droid.lucidgravitywatch.model.WindowPosition
import com.droid.lucidgravitywatch.model.VehicleModel
import com.droid.lucidgravitywatch.model.WalkawayState
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.zip.GZIPInputStream
import kotlin.math.roundToInt

/**
 * Pure Kotlin binary Protocol Buffers (proto3) wire codec and gRPC 5-byte framing handler
 * for the Lucid Motors Mobile Gateway API (`package mobilegateway.protos`).
 */
object LucidProtobufCodec {

    private const val WIRE_VARINT = 0
    private const val WIRE_FIXED64 = 1
    private const val WIRE_LENGTH_DELIMITED = 2
    private const val WIRE_FIXED32 = 5

    /** Cabin/outside temperatures outside this range are placeholders, not readings. */
    private val PLAUSIBLE_TEMP_C = -50.0..80.0

    /** Tire pressures (in bar) outside this range are zero/placeholders, not readings. */
    private val PLAUSIBLE_TIRE_PRESSURE_BAR = 0.1..10.0

    /** Battery health percentages outside 20..110% are treated as unknown/invalid. */
    private val PLAUSIBLE_BATTERY_HEALTH_PERCENT = 20.0..110.0

    /**
     * WindowPositionStatus values that count as open: below the short drop (the small drop
     * frameless windows make when a door opens), vent drop, long drop, fully open, hard stop down,
     * and anywhere between the short drop and fully open.
     */
    // Also 7: a window that reversed on an obstruction did not close.
    private val OPEN_WINDOW_STATUSES = setOf(4, 5, 7, 10, 11, 12, 14)

    data class DecodedLoginResult(
        val session: LucidSession,
        val vehicles: List<GravityVehicleSnapshot>
    )

    class ProtoFieldMap(
        val varints: Map<Int, List<Long>>,
        val fixed64s: Map<Int, List<Long>>,
        val fixed32s: Map<Int, List<Int>>,
        val bytesList: Map<Int, List<ByteArray>>
    ) {
        fun getVarint(fieldNumber: Int, default: Long = 0L): Long =
            varints[fieldNumber]?.lastOrNull() ?: default

        fun getInt(fieldNumber: Int, default: Int = 0): Int =
            getVarint(fieldNumber, default.toLong()).toInt()

        /**
         * [default] when the field is absent. NaN and infinity are never a reading, and passed on
         * they crash the first roundToInt: they become [ifNotFinite].
         */
        fun getDouble(fieldNumber: Int, default: Double = 0.0, ifNotFinite: Double = default): Double {
            val bits = fixed64s[fieldNumber]?.lastOrNull() ?: return default
            return Double.fromBits(bits).takeIf { it.isFinite() } ?: ifNotFinite
        }

        /** Reads a floating-point field encoded as either proto `double` (fixed64) or `float` (fixed32). */
        fun getFloatOrDouble(fieldNumber: Int, default: Double = Double.NaN, ifNotFinite: Double = default): Double {
            fixed64s[fieldNumber]?.lastOrNull()?.let { bits ->
                return Double.fromBits(bits).takeIf { it.isFinite() } ?: ifNotFinite
            }
            fixed32s[fieldNumber]?.lastOrNull()?.let { bits ->
                return Float.fromBits(bits).toDouble().takeIf { it.isFinite() } ?: ifNotFinite
            }
            return default
        }

        fun getString(fieldNumber: Int, default: String = ""): String {
            val bytes = bytesList[fieldNumber]?.lastOrNull() ?: return default
            return bytes.toString(Charsets.UTF_8)
        }

        fun getSubMessage(fieldNumber: Int): ProtoFieldMap? {
            val bytes = bytesList[fieldNumber]?.lastOrNull() ?: return null
            return parseRawFields(bytes)
        }

        /** The first [limit] entries of a repeated message field. */
        fun getSubMessages(fieldNumber: Int, limit: Int = Int.MAX_VALUE): List<ProtoFieldMap> {
            val list = bytesList[fieldNumber] ?: return emptyList()
            return list.take(limit).map { parseRawFields(it) }
        }
    }

    class ProtoWriter {
        private val out = ByteArrayOutputStream()

        fun writeTag(fieldNumber: Int, wireType: Int) {
            writeRawVarint(((fieldNumber shl 3) or wireType).toLong())
        }

        fun writeRawVarint(value: Long) {
            var v = value
            while (true) {
                if ((v and 0x7FL.inv()) == 0L) {
                    out.write(v.toInt())
                    return
                } else {
                    out.write(((v.toInt() and 0x7F) or 0x80))
                    v = v ushr 7
                }
            }
        }

        fun writeVarintField(fieldNumber: Int, value: Long) {
            if (value == 0L) return
            writeTag(fieldNumber, WIRE_VARINT)
            writeRawVarint(value)
        }

        fun writeVarintFieldAlways(fieldNumber: Int, value: Long) {
            writeTag(fieldNumber, WIRE_VARINT)
            writeRawVarint(value)
        }

        fun writeIntField(fieldNumber: Int, value: Int) {
            writeVarintField(fieldNumber, value.toLong())
        }

        fun writeDoubleField(fieldNumber: Int, value: Double) {
            if (value == 0.0) return
            writeTag(fieldNumber, WIRE_FIXED64)
            val buf = ByteBuffer.allocate(8).order(ByteOrder.LITTLE_ENDIAN)
            buf.putLong(value.toRawBits())
            out.write(buf.array())
        }

        fun writeFloatField(fieldNumber: Int, value: Float) {
            if (value == 0f) return
            writeTag(fieldNumber, WIRE_FIXED32)
            val buf = ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN)
            buf.putInt(value.toRawBits())
            out.write(buf.array())
        }

        fun writeStringField(fieldNumber: Int, value: String) {
            if (value.isEmpty()) return
            val bytes = value.toByteArray(Charsets.UTF_8)
            writeBytesField(fieldNumber, bytes)
        }

        fun writeBytesField(fieldNumber: Int, bytes: ByteArray) {
            if (bytes.isEmpty()) return
            writeTag(fieldNumber, WIRE_LENGTH_DELIMITED)
            writeRawVarint(bytes.size.toLong())
            out.write(bytes)
        }

        fun toByteArray(): ByteArray = out.toByteArray()
    }

    fun encodeGrpcFrame(protobufBytes: ByteArray): ByteArray {
        val len = protobufBytes.size
        val frame = ByteArray(5 + len)
        frame[0] = 0 // Uncompressed flag
        frame[1] = ((len ushr 24) and 0xFF).toByte()
        frame[2] = ((len ushr 16) and 0xFF).toByte()
        frame[3] = ((len ushr 8) and 0xFF).toByte()
        frame[4] = (len and 0xFF).toByte()
        System.arraycopy(protobufBytes, 0, frame, 5, len)
        return frame
    }

    /** Largest message accepted after decompression. Real messages are a few kilobytes. */
    const val MAX_MESSAGE_BYTES = 1024 * 1024

    /**
     * Most cars taken from one account's list; the rest of a longer list is left out. An account
     * has a handful. A reply of [MAX_MESSAGE_BYTES] could name hundreds of thousands, each one
     * decoded and kept in memory, on a watch.
     */
    const val MAX_VEHICLES = 64

    /**
     * The message inside a gRPC frame. Throws [IllegalArgumentException] when the frame is cut
     * short (fewer bytes than its header declares), compressed in an unknown way, or larger than
     * [MAX_MESSAGE_BYTES]: a partial message would decode into a car state with made-up defaults.
     */
    fun decodeGrpcFrame(framedBytes: ByteArray): ByteArray {
        if (framedBytes.isEmpty()) return ByteArray(0)
        if (framedBytes.size < 5) {
            throw IllegalArgumentException("Invalid gRPC frame: size=${framedBytes.size}")
        }
        val compressed = framedBytes[0].toInt() and 0xFF
        val length = ((framedBytes[1].toInt() and 0xFF) shl 24) or
            ((framedBytes[2].toInt() and 0xFF) shl 16) or
            ((framedBytes[3].toInt() and 0xFF) shl 8) or
            (framedBytes[4].toInt() and 0xFF)
        // A length with the top bit set arrives here as a negative number.
        if (length < 0 || length > framedBytes.size - 5) {
            throw IllegalArgumentException(
                "Truncated gRPC frame: header declares $length bytes, ${framedBytes.size - 5} received"
            )
        }
        if (length > MAX_MESSAGE_BYTES) {
            throw IllegalArgumentException("gRPC message too large: $length bytes")
        }
        if (length == 0) return ByteArray(0)
        val payload = framedBytes.copyOfRange(5, 5 + length)
        return when (compressed) {
            0 -> payload
            1 -> gunzip(payload)
            else -> throw IllegalArgumentException("Unsupported gRPC compression flag: $compressed")
        }
    }

    /** Decompresses [payload], refusing to produce more than [MAX_MESSAGE_BYTES]. */
    private fun gunzip(payload: ByteArray): ByteArray {
        val out = ByteArrayOutputStream()
        val buffer = ByteArray(8192)
        try {
            GZIPInputStream(ByteArrayInputStream(payload)).use { input ->
                while (true) {
                    val read = input.read(buffer)
                    if (read < 0) break
                    if (out.size() + read > MAX_MESSAGE_BYTES) {
                        throw IllegalArgumentException("gRPC message too large after decompression")
                    }
                    out.write(buffer, 0, read)
                }
            }
        } catch (err: java.io.IOException) {
            throw IllegalArgumentException("Invalid compressed gRPC message", err)
        }
        return out.toByteArray()
    }

    fun parseRawFields(bytes: ByteArray): ProtoFieldMap {
        val varints = mutableMapOf<Int, MutableList<Long>>()
        val fixed64s = mutableMapOf<Int, MutableList<Long>>()
        val fixed32s = mutableMapOf<Int, MutableList<Int>>()
        val bytesList = mutableMapOf<Int, MutableList<ByteArray>>()

        var index = 0
        val limit = bytes.size

        fun readVarint(): Long {
            var result = 0L
            var shift = 0
            while (index < limit && shift < 64) {
                val b = bytes[index++].toInt()
                result = result or ((b and 0x7F).toLong() shl shift)
                if ((b and 0x80) == 0) return result
                shift += 7
            }
            return result
        }

        while (index < limit) {
            val tag = readVarint().toInt()
            if (tag == 0) break
            val fieldNumber = tag ushr 3
            val wireType = tag and 0x07

            when (wireType) {
                WIRE_VARINT -> {
                    val v = readVarint()
                    varints.getOrPut(fieldNumber) { mutableListOf() }.add(v)
                }
                WIRE_FIXED64 -> {
                    if (limit - index >= 8) {
                        val buf = ByteBuffer.wrap(bytes, index, 8).order(ByteOrder.LITTLE_ENDIAN)
                        fixed64s.getOrPut(fieldNumber) { mutableListOf() }.add(buf.long)
                        index += 8
                    } else {
                        break
                    }
                }
                WIRE_LENGTH_DELIMITED -> {
                    val len = readVarint().toInt()
                    // Written as a subtraction: index + len overflows for a huge declared length.
                    if (len >= 0 && len <= limit - index) {
                        val sub = bytes.copyOfRange(index, index + len)
                        bytesList.getOrPut(fieldNumber) { mutableListOf() }.add(sub)
                        index += len
                    } else {
                        break
                    }
                }
                WIRE_FIXED32 -> {
                    if (limit - index >= 4) {
                        val buf = ByteBuffer.wrap(bytes, index, 4).order(ByteOrder.LITTLE_ENDIAN)
                        fixed32s.getOrPut(fieldNumber) { mutableListOf() }.add(buf.int)
                        index += 4
                    } else {
                        break
                    }
                }
                else -> break
            }
        }

        return ProtoFieldMap(varints, fixed64s, fixed32s, bytesList)
    }

    // --- LoginSession Requests & Responses ---

    fun encodeLoginRequest(
        username: String,
        password: String,
        deviceId: String,
        locale: String = "en_US",
        clientName: String = "LucidGravityWatch/1.0.0"
    ): ByteArray {
        val writer = ProtoWriter()
        writer.writeStringField(1, username)
        writer.writeStringField(2, password)
        writer.writeIntField(3, 1) // NOTIFICATION_CHANNEL_FIREBASE = 1
        writer.writeIntField(4, 2) // OS_ANDROID = 2
        writer.writeStringField(5, deviceId)
        writer.writeStringField(6, locale)
        writer.writeStringField(7, deviceId)
        writer.writeStringField(8, clientName)
        return writer.toByteArray()
    }

    fun decodeLoginResponse(bytes: ByteArray, region: LucidRegion): DecodedLoginResult {
        val root = parseRawFields(bytes)
        val uid = root.getString(1)
        val sessionSub = root.getSubMessage(2)
        val profileSub = root.getSubMessage(3)

        val idToken = sessionSub?.getString(1).orEmpty()
        val expiryTimeSec = sessionSub?.getInt(2) ?: 0
        val refreshToken = sessionSub?.getString(3).orEmpty()
        val gigyaJwt = sessionSub?.getString(4).orEmpty()

        val email = profileSub?.getString(1).orEmpty()
        val firstName = profileSub?.getString(5).orEmpty()
        val lastName = profileSub?.getString(6).orEmpty()

        // A car without an id cannot be addressed (see decodeGetUserVehiclesResponse).
        val vehicles = root.getSubMessages(4, limit = MAX_VEHICLES).map { decodeVehicleMessage(it) }
            .filter { it.vehicleId.isNotBlank() }

        return DecodedLoginResult(
            session = LucidSession(
                uid = uid,
                idToken = idToken,
                refreshToken = refreshToken,
                gigyaJwt = gigyaJwt,
                expiryTimeSec = expiryTimeSec,
                userEmail = email,
                firstName = firstName,
                lastName = lastName,
                region = region
            ),
            vehicles = vehicles
        )
    }

    fun encodeGetNewJwtTokenRequest(refreshToken: String): ByteArray {
        val writer = ProtoWriter()
        writer.writeStringField(1, refreshToken)
        return writer.toByteArray()
    }

    /**
     * The session with the new ID token in it, or null when the reply carries none. Such a reply
     * is no refresh: taken for one, the old token is saved as new, rejected again, and the app
     * signs the user out although the sign-in may be good.
     */
    fun decodeGetNewJwtTokenResponse(bytes: ByteArray, existingSession: LucidSession): LucidSession? {
        val root = parseRawFields(bytes)
        val sessionSub = root.getSubMessage(1) ?: return null
        val newIdToken = sessionSub.getString(1).ifEmpty { return null }
        val newExpiry = sessionSub.getInt(2, existingSession.expiryTimeSec)
        val newRefresh = sessionSub.getString(3).ifEmpty { existingSession.refreshToken }
        val newGigya = sessionSub.getString(4).ifEmpty { existingSession.gigyaJwt }
        return existingSession.copy(
            idToken = newIdToken,
            expiryTimeSec = newExpiry,
            refreshToken = newRefresh,
            gigyaJwt = newGigya
        )
    }

    /** LogoutRequest: the notification token registered at sign-in (the watch's device id). */
    fun encodeLogoutRequest(notificationDeviceToken: String): ByteArray {
        val writer = ProtoWriter()
        writer.writeStringField(1, notificationDeviceToken)
        return writer.toByteArray()
    }

    fun encodeGetUserVehiclesRequest(): ByteArray = ByteArray(0)

    /**
     * The account's cars. A waking car's entry is as incomplete here as in GetVehicleState (it is
     * the same VehicleState message), so sections it leaves out are taken from [previous]'s
     * snapshot of that car when there is one, as [decodeGetVehicleStateResponse] does. Either
     * way [GravityVehicleSnapshot.hasBatteryReading] says that the entry had no battery reading.
     *
     * An entry without a vehicle id is left out: every request for it would go out naming no car
     * (an empty string is not written), so it can be neither read nor commanded.
     */
    fun decodeGetUserVehiclesResponse(
        bytes: ByteArray,
        previous: (vehicleId: String) -> GravityVehicleSnapshot? = { null }
    ): List<GravityVehicleSnapshot> {
        val root = parseRawFields(bytes)
        return root.getSubMessages(1, limit = MAX_VEHICLES).map { entry ->
            val decoded = decodeVehicleMessage(entry)
            val known = previous(decoded.vehicleId) ?: return@map decoded
            val state = entry.getSubMessage(4)
                ?: return@map decoded.keepSectionsMissingFrom(EMPTY_FIELDS, battery = null, previous = known)
            decoded.keepSectionsMissingFrom(state, state.getSubMessage(1), previous = known)
        }.filter { it.vehicleId.isNotBlank() }
    }

    fun encodeGetVehicleStateRequest(vehicleId: String): ByteArray {
        val writer = ProtoWriter()
        writer.writeStringField(1, vehicleId)
        return writer.toByteArray()
    }

    /**
     * GetVehicleState returns only the state block (field 2, the same VehicleState message as
     * GetUserVehicles' field 4); identity fields such as VIN and nickname are carried over from [vehicle].
     *
     * A waking car's first reports omit whole sections (e.g. no battery block, which would otherwise
     * decode as 0%), so any section missing from the response keeps its value from [vehicle].
     */
    fun decodeGetVehicleStateResponse(bytes: ByteArray, vehicle: GravityVehicleSnapshot): GravityVehicleSnapshot {
        val response = parseRawFields(bytes)
        // Older replies can omit the ID. Never relabel an explicitly different vehicle.
        val returnedId = response.getString(1)
        if (returnedId.isNotEmpty() && returnedId != vehicle.vehicleId) {
            throw java.io.IOException("Unexpected vehicle in state response")
        }
        val state = response.getSubMessage(2)
            ?.takeIf { it.varints.isNotEmpty() || it.bytesList.isNotEmpty() }
            ?: throw java.io.IOException("Missing vehicle state")
        val battery = state.getSubMessage(1)
        val decoded = decodeVehicleState(
            battery = battery,
            hasHeatedRearSeats = vehicle.hasHeatedRearSeats,
            hasVentilatedFrontSeats = vehicle.hasVentilatedFrontSeats,
            state = state,
            vehicleId = vehicle.vehicleId,
            vin = vehicle.vin,
            nickname = vehicle.nickname,
            model = vehicle.model,
            variantName = vehicle.variantName,
            paintColorName = vehicle.paintColorName
        )
        return decoded.keepSectionsMissingFrom(state, battery, previous = vehicle)
    }

    private fun GravityVehicleSnapshot.keepSectionsMissingFrom(
        state: ProtoFieldMap,
        battery: ProtoFieldMap?,
        previous: GravityVehicleSnapshot
    ): GravityVehicleSnapshot {
        fun missing(fieldNumber: Int) = state.bytesList[fieldNumber].isNullOrEmpty()
        var merged = this
        if (state.varints[2].isNullOrEmpty()) {
            merged = merged.copy(powerState = previous.powerState, powerStateCode = previous.powerStateCode)
        }
        // While the car's battery management is still booting after a wake, the battery block
        // carries placeholder values (255% charge, 655 kWh) rather than being omitted.
        val rawBatteryPercent = battery?.fixed64s?.get(2)?.lastOrNull()?.let(Double::fromBits)
        if (missing(1) || rawBatteryPercent == null || rawBatteryPercent !in 0.0..100.0) {
            merged = merged.copy(
                batteryPercent = previous.batteryPercent,
                remainingRangeKm = previous.remainingRangeKm,
                batteryKwh = previous.batteryKwh,
                batteryCapacityKwh = previous.batteryCapacityKwh,
                batteryPreconStatus = previous.batteryPreconStatus,
                batteryHealthPercent = previous.batteryHealthPercent,
                // The values are the previous report's; this one had none.
                hasBatteryReading = false
            )
        }
        // A report can come without a usable cabin reading: the block left out, or 329.4 °C
        // (shown as 625 °F) in place of the cabin, seen from a waking Air and from a dozing
        // Gravity. The last reading bridges that, but only for a minute of the car's own time:
        // kept without limit it stood on the Climate page as the cabin's temperature long after
        // the car had stopped reporting one. After that the screen shows "--".
        val reportMs = if (lastUpdatedMs != 0L) lastUpdatedMs else previous.lastUpdatedMs
        fun stillHeld(readAtMs: Long) = readAtMs > 0L && reportMs - readAtMs in 0L..CABIN_READING_HOLD_MS
        if (merged.interiorTempCelsius !in PLAUSIBLE_TEMP_C) {
            val held = previous.interiorTempCelsius in PLAUSIBLE_TEMP_C && stillHeld(previous.interiorTempReportedAtMs)
            merged = merged.copy(
                interiorTempCelsius = if (held) previous.interiorTempCelsius else Double.NaN,
                interiorTempReportedAtMs = if (held) previous.interiorTempReportedAtMs else 0L
            )
        }
        if (merged.exteriorTempCelsius !in PLAUSIBLE_TEMP_C) {
            val held = previous.exteriorTempCelsius in PLAUSIBLE_TEMP_C && stillHeld(previous.exteriorTempReportedAtMs)
            merged = merged.copy(
                exteriorTempCelsius = if (held) previous.exteriorTempCelsius else Double.NaN,
                exteriorTempReportedAtMs = if (held) previous.exteriorTempReportedAtMs else 0L
            )
        }
        if (missing(4)) {
            merged = merged.copy(
                lockState = previous.lockState,
                walkawayState = previous.walkawayState,
                frunkState = previous.frunkState,
                rearTrunkState = previous.rearTrunkState,
                chargePortState = previous.chargePortState,
                frontLeftDoor = previous.frontLeftDoor,
                frontRightDoor = previous.frontRightDoor,
                rearLeftDoor = previous.rearLeftDoor,
                rearRightDoor = previous.rearRightDoor,
                // The values are the previous report's; this one had none.
                hasBodyReading = false
            )
        }
        if (missing(6)) {
            merged = merged.copy(
                odometerKm = previous.odometerKm,
                softwareVersion = previous.softwareVersion,
                frontLeftTirePressureBar = previous.frontLeftTirePressureBar,
                frontRightTirePressureBar = previous.frontRightTirePressureBar,
                rearLeftTirePressureBar = previous.rearLeftTirePressureBar,
                rearRightTirePressureBar = previous.rearRightTirePressureBar
            )
        }
        if (missing(8)) {
            merged = merged.copy(
                chargeState = previous.chargeState,
                chargeLimitPercent = previous.chargeLimitPercent,
                chargeRateKw = previous.chargeRateKw,
                chargeRateMph = previous.chargeRateMph,
                sessionMinutesRemaining = previous.sessionMinutesRemaining,
                acCurrentLimitAmps = previous.acCurrentLimitAmps,
                sessionAcCurrentLimitAmps = previous.sessionAcCurrentLimitAmps
            )
        }
        if (missing(17)) {
            merged = merged.copy(
                hvacPower = previous.hvacPower,
                defrostState = previous.defrostState,
                maxAcEnabled = previous.maxAcEnabled,
                driverSeatHeatMode = previous.driverSeatHeatMode,
                driverSeatVentMode = previous.driverSeatVentMode,
                passengerSeatHeatMode = previous.passengerSeatHeatMode,
                passengerSeatVentMode = previous.passengerSeatVentMode,
                steeringHeaterLevel = previous.steeringHeaterLevel,
                steeringHeaterStatus = previous.steeringHeaterStatus,
                rearSeatHeatMode = previous.rearSeatHeatMode,
                targetTempCelsius = previous.targetTempCelsius
            )
        }
        if (lastUpdatedMs == 0L) {
            merged = merged.copy(lastUpdatedMs = previous.lastUpdatedMs)
        }
        return merged
    }

    private fun decodeVehicleMessage(veh: ProtoFieldMap): GravityVehicleSnapshot {
        val vehicleId = veh.getString(1)
        val config = veh.getSubMessage(3)

        val vin = config?.getString(1).orEmpty()
        val model = VehicleModel.fromProto(config?.getInt(2) ?: 0)
        val variantName = variantNameFromProto(config?.getInt(3) ?: 0)
        val nickname = config?.getString(5).orEmpty().ifBlank {
            if (model == VehicleModel.GRAVITY) "Lucid Gravity" else "Lucid ${model.displayName}"
        }
        val paintColorName = paintColorNameFromProto(config?.getInt(6) ?: 0)
        val hasHeatedRearSeats = (config?.getInt(25) ?: 0) == 2 // SECOND_ROW_HEATED_SEATS_AVAILABLE
        val hasVentilatedFrontSeats = (config?.getInt(24) ?: 0) == 2 // FRONT_SEATS_VENTILATION_AVAILABLE

        return decodeVehicleState(
            hasHeatedRearSeats = hasHeatedRearSeats,
            hasVentilatedFrontSeats = hasVentilatedFrontSeats,
            state = veh.getSubMessage(4),
            vehicleId = vehicleId,
            vin = vin,
            nickname = nickname,
            model = model,
            variantName = variantName,
            paintColorName = paintColorName
        )
    }

    private fun decodeVehicleState(
        hasHeatedRearSeats: Boolean,
        hasVentilatedFrontSeats: Boolean,
        state: ProtoFieldMap?,
        vehicleId: String,
        vin: String,
        nickname: String,
        model: VehicleModel,
        variantName: String,
        paintColorName: String,
        battery: ProtoFieldMap? = state?.getSubMessage(1)
    ): GravityVehicleSnapshot {
        val powerStateCode = state?.getInt(2) ?: 0
        val powerState = PowerState.fromProto(powerStateCode)
        val cabin = state?.getSubMessage(3)
        val body = state?.getSubMessage(4)
        val lastUpdatedMs = state?.getVarint(5) ?: 0L
        val chassis = state?.getSubMessage(6)
        val charging = state?.getSubMessage(8)
        val hvac = state?.getSubMessage(17)

        val remainingRangeKm = battery?.getDouble(1) ?: 0.0
        val batteryPercent = (battery?.getDouble(2) ?: 0.0).let {
            if (it in 0.0..100.0) it else 0.0
        }
        val batteryKwh = battery?.getDouble(3) ?: 0.0
        val batteryCapacityKwh = battery?.getDouble(4) ?: 0.0
        // The same test keepSectionsMissingFrom uses to tell a reading from a placeholder.
        val hasBatteryReading = battery?.fixed64s?.get(2)?.lastOrNull()?.let(Double::fromBits)
            ?.let { it in 0.0..100.0 } == true
        val batteryPreconStatus = BatteryPreconStatus.fromProto(battery?.getInt(9) ?: 0)
        val rawBatteryHealth = battery?.getFloatOrDouble(11, default = Double.NaN)
            ?.takeIf { !it.isNaN() }
            ?: battery?.varints?.get(11)?.lastOrNull()?.toDouble()
            ?: Double.NaN
        val batteryHealthPercent = rawBatteryHealth
            .takeIf { it in PLAUSIBLE_BATTERY_HEALTH_PERCENT } ?: Double.NaN

        // A missing cabin block and out-of-range readings become NaN ("no reading"): merging a
        // GetVehicleState then keeps the previous value, and with nothing to keep the screen shows
        // "--" instead of an invented room temperature.
        val interiorTempCelsius = (cabin?.getDouble(1, ifNotFinite = Double.NaN) ?: Double.NaN).takeIf { it in PLAUSIBLE_TEMP_C } ?: Double.NaN
        val exteriorTempCelsius = (cabin?.getDouble(2, ifNotFinite = Double.NaN) ?: Double.NaN).takeIf { it in PLAUSIBLE_TEMP_C } ?: Double.NaN

        val lockState = LockState.fromProto(body?.getInt(1) ?: 0)
        val frunkState = DoorState.fromProto(body?.getInt(2) ?: 0)
        val rearTrunkState = DoorState.fromProto(body?.getInt(3) ?: 0)
        val frontLeftDoor = DoorState.fromProto(body?.getInt(4) ?: 0)
        val frontRightDoor = DoorState.fromProto(body?.getInt(5) ?: 0)
        val rearLeftDoor = DoorState.fromProto(body?.getInt(6) ?: 0)
        val rearRightDoor = DoorState.fromProto(body?.getInt(7) ?: 0)
        val chargePortState = DoorState.fromProto(body?.getInt(8) ?: 0)
        val walkawayState = WalkawayState.fromProto(body?.getInt(9) ?: 0)
        val windowPositions = body?.getSubMessage(16)
        val positions = windowPositions?.let { fields ->
            (1..4).map { index ->
                when (fields.getInt(index)) {
                    1 -> WindowState.CLOSED
                    in OPEN_WINDOW_STATUSES -> WindowState.OPEN
                    else -> WindowState.UNKNOWN
                }
            }
        }.orEmpty()
        // Never inherit confirmation evidence from a previous report.
        val aggregate = body?.getInt(14)
        val windowState = when {
            aggregate == 4 -> WindowState.ERROR
            positions.contains(WindowState.OPEN) && positions.any { it != WindowState.OPEN } -> WindowState.PARTIAL
            positions.contains(WindowState.OPEN) || aggregate == 2 -> WindowState.OPEN
            aggregate == 3 || positions.count { it == WindowState.CLOSED } == 4 -> WindowState.CLOSED
            else -> WindowState.UNKNOWN
        }

        val odometerKm = chassis?.getDouble(1) ?: 0.0
        fun ProtoFieldMap?.tirePressureBar(field: Int): Double =
            (this?.getFloatOrDouble(field, default = Double.NaN) ?: Double.NaN)
                .takeIf { it in PLAUSIBLE_TIRE_PRESSURE_BAR } ?: Double.NaN
        val frontLeftTirePressureBar = chassis.tirePressureBar(2)
        val frontRightTirePressureBar = chassis.tirePressureBar(3)
        val rearLeftTirePressureBar = chassis.tirePressureBar(4)
        val rearRightTirePressureBar = chassis.tirePressureBar(5)
        // Gear and speed say whether the car is being driven. Both are read from this report
        // alone: an old gear must never vouch for a car that has since driven off.
        val gearPosition = GearPosition.fromProto(state?.getInt(20) ?: 0)
        val speedMps = chassis?.fixed64s?.get(29)?.lastOrNull()?.let(Double::fromBits)
            ?.takeIf { it.isFinite() } ?: Double.NaN
        val softwareVersion = chassis?.getString(16).orEmpty()

        val chargeState = ChargeState.fromProto(charging?.getInt(1) ?: 0)
        val sessionMinutesRemaining = charging?.getInt(7) ?: 0
        val chargeLimitInt = charging?.getInt(8) ?: 0
        val chargeRateKw = charging?.getDouble(19) ?: 0.0
        val chargeRateMph = charging?.getDouble(12) ?: 0.0
        val chargeLimitDouble = charging?.getDouble(14) ?: 0.0
        // SetACCurrLimit changes field 29; field 30 stayed at the charger's 80 A.
        val sessionAcCurrentLimitAmps = charging?.getInt(29) ?: 0 // active_session_ac_current_limit
        val acCurrentLimitAmps = charging?.getInt(30) ?: 0 // energy_ac_current_limit
        val resolvedChargeLimit = if (chargeLimitDouble in 1.0..100.0) {
            chargeLimitDouble.roundToInt()
        } else if (chargeLimitInt in 1..100) {
            chargeLimitInt
        } else {
            80
        }

        val hvacPower = HvacPower.fromProto(hvac?.getInt(1) ?: 0)
        val defrostState = DefrostState.fromProto(hvac?.getInt(2) ?: 0)
        val maxAcEnabled = (hvac?.getInt(7) ?: 0) == 2 // MAX_AC_STATE_ON = 2
        val seats = hvac?.getSubMessage(8)
        val driverSeatHeatMode = SeatClimateMode.fromProto(seats?.getInt(1) ?: 2)
        val driverSeatVentMode = SeatClimateMode.fromProto(seats?.getInt(5) ?: 2)
        val passengerSeatHeatMode = SeatClimateMode.fromProto(seats?.getInt(7) ?: 2)
        val passengerSeatVentMode = SeatClimateMode.fromProto(seats?.getInt(11) ?: 2)
        // Absent (UNKNOWN) on cars without heated rear seats.
        val rearSeatHeatMode = SeatClimateMode.fromProto(seats?.getInt(13) ?: 0)
        // Absent (0) on the Air, which reports only the on/off status in field 11.
        val steeringHeaterLevel = SteeringWheelHeaterLevel.fromProto(hvac?.getInt(12) ?: 0)
        val steeringHeaterStatus = SteeringHeaterStatus.fromProto(hvac?.getInt(11) ?: 0)
        val targetTempCelsius = (hvac?.getDouble(13) ?: 0.0).let {
            if (it in 15.0..30.0) it else 21.0
        }

        return GravityVehicleSnapshot(
            vehicleId = vehicleId,
            vin = vin,
            nickname = nickname,
            model = model,
            variantName = variantName,
            paintColorName = paintColorName,
            powerState = powerState,
            powerStateCode = powerStateCode,
            lockState = lockState,
            walkawayState = walkawayState,
            frunkState = frunkState,
            rearTrunkState = rearTrunkState,
            chargePortState = chargePortState,
            frontLeftDoor = frontLeftDoor,
            frontRightDoor = frontRightDoor,
            rearLeftDoor = rearLeftDoor,
            rearRightDoor = rearRightDoor,
            batteryPercent = batteryPercent,
            remainingRangeKm = remainingRangeKm,
            batteryKwh = batteryKwh,
            batteryCapacityKwh = batteryCapacityKwh,
            batteryPreconStatus = batteryPreconStatus,
            chargeState = chargeState,
            chargeLimitPercent = resolvedChargeLimit,
            chargeRateKw = chargeRateKw,
            chargeRateMph = chargeRateMph,
            sessionMinutesRemaining = sessionMinutesRemaining,
            acCurrentLimitAmps = acCurrentLimitAmps,
            sessionAcCurrentLimitAmps = sessionAcCurrentLimitAmps,
            interiorTempCelsius = interiorTempCelsius,
            exteriorTempCelsius = exteriorTempCelsius,
            targetTempCelsius = targetTempCelsius,
            hvacPower = hvacPower,
            defrostState = defrostState,
            maxAcEnabled = maxAcEnabled,
            driverSeatHeatMode = driverSeatHeatMode,
            driverSeatVentMode = driverSeatVentMode,
            passengerSeatHeatMode = passengerSeatHeatMode,
            steeringHeaterLevel = steeringHeaterLevel,
            steeringHeaterStatus = steeringHeaterStatus,
            rearSeatHeatMode = rearSeatHeatMode,
            hasHeatedRearSeats = hasHeatedRearSeats,
            passengerSeatVentMode = passengerSeatVentMode,
            hasVentilatedFrontSeats = hasVentilatedFrontSeats,
            windowState = windowState,
            windowPositions = windowPositions?.let { fields ->
                (1..4).map { WindowPosition.fromCode(fields.getInt(it)) }
            }.orEmpty(),
            odometerKm = odometerKm,
            softwareVersion = softwareVersion,
            gearPosition = gearPosition,
            speedMps = speedMps,
            frontLeftTirePressureBar = frontLeftTirePressureBar,
            frontRightTirePressureBar = frontRightTirePressureBar,
            rearLeftTirePressureBar = rearLeftTirePressureBar,
            rearRightTirePressureBar = rearRightTirePressureBar,
            batteryHealthPercent = batteryHealthPercent,
            lastUpdatedMs = lastUpdatedMs,
            hasBatteryReading = hasBatteryReading,
            // The same test keepSectionsMissingFrom uses for a section that was left out.
            hasBodyReading = !state?.bytesList?.get(4).isNullOrEmpty(),
            hasChargeLimit = chargeLimitDouble in 1.0..100.0 || chargeLimitInt in 1..100,
            hasCabinTarget = hvac?.getDouble(13)?.let { it in 15.0..30.0 } == true
        )
    }

    private val EMPTY_FIELDS = ProtoFieldMap(emptyMap(), emptyMap(), emptyMap(), emptyMap())

    private fun variantNameFromProto(code: Int): String = when (code) {
        1 -> "Dream Edition"
        2 -> "Grand Touring"
        3 -> "Touring"
        4 -> "Pure"
        5 -> "Sapphire"
        6 -> "Hyper"
        7 -> "Executive"
        else -> "Grand Touring"
    }

    private fun paintColorNameFromProto(code: Int): String = when (code) {
        1 -> "Eureka Gold"
        2 -> "Stellar White"
        3 -> "Infinite Black"
        4 -> "Cosmos Silver"
        5 -> "Quantum Grey"
        6 -> "Zenith Red"
        7 -> "Fathom Blue"
        9 -> "Sapphire Blue"
        10 -> "Lunar Titanium"
        11 -> "Aurora Green"
        12 -> "Supernova Bronze"
        13 -> "Gloss Black"
        else -> "Lunar Titanium"
    }

    // --- VehicleStateService Control Requests ---

    fun encodeWakeupVehicleRequest(vehicleId: String): ByteArray {
        val writer = ProtoWriter()
        writer.writeStringField(1, vehicleId)
        return writer.toByteArray()
    }

    fun encodeDoorLocksControlRequest(
        vehicleId: String,
        lockState: LockState,
        doors: List<Int> = listOf(1, 2, 3, 4)
    ): ByteArray {
        val writer = ProtoWriter()
        for (door in doors) {
            writer.writeIntField(1, door)
        }
        writer.writeIntField(2, lockState.protoValue)
        writer.writeStringField(3, vehicleId)
        return writer.toByteArray()
    }

    fun encodeFrontCargoControlRequest(vehicleId: String, closureState: DoorState): ByteArray {
        val writer = ProtoWriter()
        writer.writeIntField(1, closureState.protoValue)
        writer.writeStringField(2, vehicleId)
        return writer.toByteArray()
    }

    fun encodeRearCargoControlRequest(vehicleId: String, closureState: DoorState): ByteArray {
        val writer = ProtoWriter()
        writer.writeIntField(1, closureState.protoValue)
        writer.writeStringField(2, vehicleId)
        return writer.toByteArray()
    }

    fun encodeControlChargePortRequest(vehicleId: String, closureState: DoorState): ByteArray {
        val writer = ProtoWriter()
        writer.writeIntField(1, closureState.protoValue)
        writer.writeStringField(2, vehicleId)
        return writer.toByteArray()
    }

    fun encodeSetCabinTemperatureRequest(
        vehicleId: String,
        temperatureCelsius: Double,
        power: HvacPower
    ): ByteArray {
        val writer = ProtoWriter()
        writer.writeDoubleField(1, temperatureCelsius)
        writer.writeIntField(2, power.protoValue)
        writer.writeStringField(3, vehicleId)
        return writer.toByteArray()
    }

    fun encodeHvacDefrostControlRequest(vehicleId: String, defrostState: DefrostState): ByteArray {
        val writer = ProtoWriter()
        writer.writeStringField(1, vehicleId)
        writer.writeIntField(2, defrostState.protoValue)
        return writer.toByteArray()
    }

    /**
     * Every seat field of SeatClimateControlRequest is optional. A level that is null is not
     * written, and the car keeps that seat as it is: a request made for the passenger's seat must
     * not carry a level for the driver's that was read a moment earlier and may be out of date.
     */
    fun encodeSeatClimateControlRequest(
        vehicleId: String,
        driverHeat: SeatClimateMode?,
        driverVent: SeatClimateMode?,
        passengerHeat: SeatClimateMode?,
        /** All three rear seats; null leaves them unchanged. */
        rearHeat: SeatClimateMode? = null,
        /** Null leaves the passenger seat's ventilation unchanged. */
        passengerVent: SeatClimateMode? = null
    ): ByteArray {
        val writer = ProtoWriter()
        writer.writeStringField(1, vehicleId)
        if (driverHeat != null) {
            writer.writeIntField(2, driverHeat.protoValue) // driver_heat_backrest_zone1
            writer.writeIntField(3, driverHeat.protoValue) // driver_heat_backrest_zone3
            writer.writeIntField(4, driverHeat.protoValue) // driver_heat_cushion_zone2
            writer.writeIntField(5, driverHeat.protoValue) // driver_heat_cushion_zone4
        }
        if (driverVent != null) {
            writer.writeIntField(6, driverVent.protoValue) // driver_vent_backrest
            writer.writeIntField(7, driverVent.protoValue) // driver_vent_cushion
        }
        if (passengerHeat != null) {
            writer.writeIntField(8, passengerHeat.protoValue) // front_passenger_heat_backrest_zone1
            writer.writeIntField(9, passengerHeat.protoValue) // front_passenger_heat_backrest_zone3
            writer.writeIntField(10, passengerHeat.protoValue) // front_passenger_heat_cushion_zone2
            writer.writeIntField(11, passengerHeat.protoValue) // front_passenger_heat_cushion_zone4
        }
        if (passengerVent != null) {
            writer.writeIntField(12, passengerVent.protoValue) // front_passenger_vent_backrest
            writer.writeIntField(13, passengerVent.protoValue) // front_passenger_vent_cushion
        }
        if (rearHeat != null) {
            writer.writeIntField(14, rearHeat.protoValue) // rear_passenger_heat_left
            writer.writeIntField(15, rearHeat.protoValue) // rear_passenger_heat_center
            writer.writeIntField(16, rearHeat.protoValue) // rear_passenger_heat_right
        }
        return writer.toByteArray()
    }

    fun encodeSteeringWheelHeaterRequest(
        vehicleId: String,
        level: SteeringWheelHeaterLevel
    ): ByteArray {
        val writer = ProtoWriter()
        writer.writeStringField(1, vehicleId)
        writer.writeIntField(2, level.protoValue)
        return writer.toByteArray()
    }

    fun encodeSetBatteryPreconRequest(
        vehicleId: String,
        status: BatteryPreconStatus
    ): ByteArray {
        val writer = ProtoWriter()
        writer.writeStringField(1, vehicleId)
        writer.writeIntField(2, status.protoValue)
        return writer.toByteArray()
    }

    /** All windows to the vent position ([vent]) or all the way up. */
    fun encodeAllWindowControlRequest(vehicleId: String, vent: Boolean): ByteArray {
        val writer = ProtoWriter()
        writer.writeIntField(1, if (vent) 3 else 2) // WINDOW_SWITCH_STATE_VENT_ALL / _AUTO_UP_ALL
        writer.writeStringField(2, vehicleId)
        return writer.toByteArray()
    }

    fun encodeSetMaxAcRequest(vehicleId: String, enabled: Boolean): ByteArray {
        val writer = ProtoWriter()
        writer.writeIntField(1, if (enabled) 2 else 1)
        writer.writeStringField(2, vehicleId)
        return writer.toByteArray()
    }

    /** SetACCurrLimit: the AC charging current limit in amps. */
    fun encodeSetAcCurrentLimitRequest(vehicleId: String, amps: Int): ByteArray {
        val writer = ProtoWriter()
        writer.writeIntField(1, amps)
        writer.writeStringField(2, vehicleId)
        return writer.toByteArray()
    }

    fun encodeSetChargeLimitRequest(vehicleId: String, limitPercent: Int): ByteArray {
        val writer = ProtoWriter()
        writer.writeIntField(1, limitPercent.coerceIn(50, 100))
        writer.writeStringField(2, vehicleId)
        return writer.toByteArray()
    }

    fun encodeChargeControlRequest(vehicleId: String, action: ChargeAction): ByteArray {
        val writer = ProtoWriter()
        writer.writeIntField(1, action.protoValue)
        writer.writeStringField(2, vehicleId)
        return writer.toByteArray()
    }

    fun encodeLightsControlRequest(vehicleId: String, action: LightAction): ByteArray {
        val writer = ProtoWriter()
        writer.writeIntField(1, action.protoValue)
        writer.writeStringField(2, vehicleId)
        return writer.toByteArray()
    }

    fun encodeHonkHornRequest(vehicleId: String): ByteArray {
        val writer = ProtoWriter()
        writer.writeStringField(1, vehicleId)
        return writer.toByteArray()
    }

    // --- Test / Verification Builders for Protobuf Messages ---

    fun buildLoginResponseBytesForTest(
        uid: String,
        idToken: String,
        refreshToken: String,
        gigyaJwt: String,
        expiryTimeSec: Int,
        email: String,
        firstName: String,
        lastName: String,
        vehicleId: String,
        vin: String,
        nickname: String,
        modelCode: Int = 2,
        variantCode: Int = 2,
        paintColorCode: Int = 11,
        powerCode: Int = 9,
        lockCode: Int = 2,
        walkawayCode: Int = 2,
        frunkCode: Int = 2,
        rearTrunkCode: Int = 2,
        chargePortCode: Int = 2,
        batteryPercent: Double = 80.0,
        remainingRangeKm: Double = 550.0,
        batteryKwh: Double = 96.0,
        batteryCapacityKwh: Double = 120.0,
        batteryPreconCode: Int = 1,
        chargeStateCode: Int = 1,
        chargeLimitPercent: Double = 80.0,
        chargeRateKw: Double = 0.0,
        chargeRateMph: Double = 0.0,
        sessionMinutesRemaining: Int = 0,
        interiorTempC: Double = 21.0,
        exteriorTempC: Double = 18.0,
        targetTempC: Double = 21.0,
        hvacPowerCode: Int = 2,
        defrostCode: Int = 2,
        maxAcCode: Int = 1,
        driverSeatHeatCode: Int = 2,
        driverSeatVentCode: Int = 2,
        passengerSeatHeatCode: Int = 2,
        steeringHeaterLevelCode: Int = 1,
        steeringHeaterStatusCode: Int = 0,
        rearSeatHeatCode: Int = 0,
        rearHeatedSeatsAvailabilityCode: Int = 0,
        passengerSeatVentCode: Int = 2,
        frontVentilationAvailabilityCode: Int = 0,
        odometerKm: Double = 1200.0,
        softwareVersion: String = "2.5.10",
        lastUpdatedMs: Long = 1792113000000L
    ): ByteArray {
        val sessionWriter = ProtoWriter().apply {
            writeStringField(1, idToken)
            writeIntField(2, expiryTimeSec)
            writeStringField(3, refreshToken)
            writeStringField(4, gigyaJwt)
        }
        val profileWriter = ProtoWriter().apply {
            writeStringField(1, email)
            writeStringField(2, "en_US")
            writeStringField(3, email)
            writeStringField(5, firstName)
            writeStringField(6, lastName)
        }
        val vehicleBytes = buildVehicleProtoBytes(
            vehicleId = vehicleId,
            vin = vin,
            nickname = nickname,
            modelCode = modelCode,
            variantCode = variantCode,
            paintColorCode = paintColorCode,
            powerCode = powerCode,
            lockCode = lockCode,
            walkawayCode = walkawayCode,
            frunkCode = frunkCode,
            rearTrunkCode = rearTrunkCode,
            chargePortCode = chargePortCode,
            batteryPercent = batteryPercent,
            remainingRangeKm = remainingRangeKm,
            batteryKwh = batteryKwh,
            batteryCapacityKwh = batteryCapacityKwh,
            batteryPreconCode = batteryPreconCode,
            chargeStateCode = chargeStateCode,
            chargeLimitPercent = chargeLimitPercent,
            chargeRateKw = chargeRateKw,
            chargeRateMph = chargeRateMph,
            sessionMinutesRemaining = sessionMinutesRemaining,
            interiorTempC = interiorTempC,
            exteriorTempC = exteriorTempC,
            targetTempC = targetTempC,
            hvacPowerCode = hvacPowerCode,
            defrostCode = defrostCode,
            maxAcCode = maxAcCode,
            driverSeatHeatCode = driverSeatHeatCode,
            driverSeatVentCode = driverSeatVentCode,
            passengerSeatHeatCode = passengerSeatHeatCode,
            steeringHeaterLevelCode = steeringHeaterLevelCode,
            steeringHeaterStatusCode = steeringHeaterStatusCode,
            rearSeatHeatCode = rearSeatHeatCode,
            rearHeatedSeatsAvailabilityCode = rearHeatedSeatsAvailabilityCode,
            passengerSeatVentCode = passengerSeatVentCode,
            frontVentilationAvailabilityCode = frontVentilationAvailabilityCode,
            odometerKm = odometerKm,
            softwareVersion = softwareVersion,
            lastUpdatedMs = lastUpdatedMs
        )
        return ProtoWriter().apply {
            writeStringField(1, uid)
            writeBytesField(2, sessionWriter.toByteArray())
            writeBytesField(3, profileWriter.toByteArray())
            writeBytesField(4, vehicleBytes)
        }.toByteArray()
    }

    fun buildGetUserVehiclesResponseBytesForTest(
        vehicleId: String,
        vin: String,
        nickname: String,
        modelCode: Int = 2,
        powerCode: Int = 9,
        lockCode: Int = 2,
        lastUpdatedMs: Long = 1792113000000L
    ): ByteArray {
        val vehicleBytes = buildVehicleProtoBytes(
            vehicleId = vehicleId,
            vin = vin,
            nickname = nickname,
            modelCode = modelCode,
            powerCode = powerCode,
            lockCode = lockCode,
            lastUpdatedMs = lastUpdatedMs
        )
        return ProtoWriter().apply {
            writeBytesField(1, vehicleBytes)
        }.toByteArray()
    }

    fun buildGetVehicleStateResponseBytesForTest(
        vehicleId: String,
        powerCode: Int = 9,
        lockCode: Int = 2,
        frunkCode: Int = 2,
        batteryPercent: Double = 80.0,
        interiorTempC: Double = 21.0,
        exteriorTempC: Double = 18.0,
        windowStatusCode: Int = 0,
        acCurrentLimitAmps: Int = 0,
        lastUpdatedMs: Long = 1792113000000L
    ): ByteArray {
        val vehicleBytes = buildVehicleProtoBytes(
            vehicleId = vehicleId,
            vin = "",
            nickname = "",
            powerCode = powerCode,
            lockCode = lockCode,
            frunkCode = frunkCode,
            batteryPercent = batteryPercent,
            interiorTempC = interiorTempC,
            exteriorTempC = exteriorTempC,
            windowStatusCode = windowStatusCode,
            acCurrentLimitAmps = acCurrentLimitAmps,
            lastUpdatedMs = lastUpdatedMs
        )
        val stateBytes = parseRawFields(vehicleBytes).bytesList.getValue(4).last()
        return ProtoWriter().apply {
            writeStringField(1, vehicleId)
            writeBytesField(2, stateBytes)
        }.toByteArray()
    }

    private fun buildVehicleProtoBytes(
        vehicleId: String,
        vin: String,
        nickname: String,
        modelCode: Int = 2,
        variantCode: Int = 2,
        paintColorCode: Int = 11,
        powerCode: Int = 9,
        lockCode: Int = 2,
        walkawayCode: Int = 2,
        frunkCode: Int = 2,
        rearTrunkCode: Int = 2,
        chargePortCode: Int = 2,
        batteryPercent: Double = 80.0,
        remainingRangeKm: Double = 550.0,
        batteryKwh: Double = 96.0,
        batteryCapacityKwh: Double = 120.0,
        batteryPreconCode: Int = 1,
        chargeStateCode: Int = 1,
        chargeLimitPercent: Double = 80.0,
        chargeRateKw: Double = 0.0,
        chargeRateMph: Double = 0.0,
        sessionMinutesRemaining: Int = 0,
        interiorTempC: Double = 21.0,
        exteriorTempC: Double = 18.0,
        targetTempC: Double = 21.0,
        hvacPowerCode: Int = 2,
        defrostCode: Int = 2,
        maxAcCode: Int = 1,
        driverSeatHeatCode: Int = 2,
        driverSeatVentCode: Int = 2,
        passengerSeatHeatCode: Int = 2,
        steeringHeaterLevelCode: Int = 1,
        steeringHeaterStatusCode: Int = 0,
        rearSeatHeatCode: Int = 0,
        rearHeatedSeatsAvailabilityCode: Int = 0,
        passengerSeatVentCode: Int = 2,
        frontVentilationAvailabilityCode: Int = 0,
        odometerKm: Double = 1200.0,
        softwareVersion: String = "2.5.10",
        lastUpdatedMs: Long = 1792113000000L,
        windowStatusCode: Int = 0,
        acCurrentLimitAmps: Int = 0
    ): ByteArray {
        val configBytes = ProtoWriter().apply {
            writeStringField(1, vin)
            writeIntField(2, modelCode)
            writeIntField(3, variantCode)
            writeStringField(5, nickname)
            writeIntField(6, paintColorCode)
            if (frontVentilationAvailabilityCode != 0) writeIntField(24, frontVentilationAvailabilityCode)
            if (rearHeatedSeatsAvailabilityCode != 0) writeIntField(25, rearHeatedSeatsAvailabilityCode)
        }.toByteArray()

        val batteryBytes = ProtoWriter().apply {
            writeDoubleField(1, remainingRangeKm)
            writeDoubleField(2, batteryPercent)
            writeDoubleField(3, batteryKwh)
            writeDoubleField(4, batteryCapacityKwh)
            writeIntField(9, batteryPreconCode)
        }.toByteArray()

        val cabinBytes = ProtoWriter().apply {
            writeDoubleField(1, interiorTempC)
            writeDoubleField(2, exteriorTempC)
        }.toByteArray()

        val bodyBytes = ProtoWriter().apply {
            writeIntField(1, lockCode)
            writeIntField(2, frunkCode)
            writeIntField(3, rearTrunkCode)
            writeIntField(4, 2) // CLOSED
            writeIntField(5, 2)
            writeIntField(6, 2)
            writeIntField(7, 2)
            writeIntField(8, chargePortCode)
            writeIntField(9, walkawayCode)
            if (windowStatusCode != 0) {
                writeBytesField(16, ProtoWriter().apply {
                    (1..4).forEach { writeIntField(it, windowStatusCode) }
                }.toByteArray())
            }
        }.toByteArray()

        val chassisBytes = ProtoWriter().apply {
            writeDoubleField(1, odometerKm)
            writeStringField(16, softwareVersion)
        }.toByteArray()

        val chargingBytes = ProtoWriter().apply {
            writeIntField(1, chargeStateCode)
            writeIntField(7, sessionMinutesRemaining)
            writeIntField(8, chargeLimitPercent.roundToInt())
            writeDoubleField(19, chargeRateKw)
            writeDoubleField(12, chargeRateMph)
            writeDoubleField(14, chargeLimitPercent)
            if (acCurrentLimitAmps != 0) {
                writeIntField(29, acCurrentLimitAmps)
                writeIntField(30, acCurrentLimitAmps)
            }
        }.toByteArray()

        val seatsBytes = ProtoWriter().apply {
            writeIntField(1, driverSeatHeatCode)
            writeIntField(5, driverSeatVentCode)
            writeIntField(7, passengerSeatHeatCode)
            writeIntField(11, passengerSeatVentCode)
            if (rearSeatHeatCode != 0) {
                writeIntField(13, rearSeatHeatCode)
                writeIntField(14, rearSeatHeatCode)
                writeIntField(15, rearSeatHeatCode)
            }
        }.toByteArray()

        val hvacBytes = ProtoWriter().apply {
            writeIntField(1, hvacPowerCode)
            writeIntField(2, defrostCode)
            writeIntField(7, maxAcCode)
            writeBytesField(8, seatsBytes)
            if (steeringHeaterStatusCode != 0) writeIntField(11, steeringHeaterStatusCode)
            if (steeringHeaterLevelCode != 0) writeIntField(12, steeringHeaterLevelCode)
            writeDoubleField(13, targetTempC)
        }.toByteArray()

        val stateBytes = ProtoWriter().apply {
            writeBytesField(1, batteryBytes)
            writeIntField(2, powerCode)
            writeBytesField(3, cabinBytes)
            writeBytesField(4, bodyBytes)
            writeVarintField(5, lastUpdatedMs)
            writeBytesField(6, chassisBytes)
            writeBytesField(8, chargingBytes)
            writeBytesField(17, hvacBytes)
        }.toByteArray()

        return ProtoWriter().apply {
            writeStringField(1, vehicleId)
            writeIntField(2, 2) // ACCESS_LEVEL_PRIMARY_OWNER
            writeBytesField(3, configBytes)
            writeBytesField(4, stateBytes)
        }.toByteArray()
    }
}
