package com.droid.lucidgravitywatch.protocol

import com.droid.lucidgravitywatch.model.BatteryPreconStatus
import com.droid.lucidgravitywatch.model.ChargeAction
import com.droid.lucidgravitywatch.model.ChargeState
import com.droid.lucidgravitywatch.model.DefrostState
import com.droid.lucidgravitywatch.model.DoorState
import com.droid.lucidgravitywatch.model.HvacPower
import com.droid.lucidgravitywatch.model.LightAction
import com.droid.lucidgravitywatch.model.LockState
import com.droid.lucidgravitywatch.model.LucidRegion
import com.droid.lucidgravitywatch.model.PowerState
import com.droid.lucidgravitywatch.model.SeatClimateMode
import com.droid.lucidgravitywatch.model.SteeringWheelHeaterLevel
import com.droid.lucidgravitywatch.model.VehicleModel
import com.droid.lucidgravitywatch.model.WalkawayState
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import com.droid.lucidgravitywatch.model.GearPosition
import com.droid.lucidgravitywatch.model.GravityVehicleSnapshot
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.util.zip.GZIPOutputStream

class LucidProtobufCodecTest {

    @Test
    fun grpcFrame_roundTrip_encodesAndDecodes5ByteHeaderAndGzipFrame() {
        val payload = byteArrayOf(0x08, 0x01, 0x12, 0x04, 0x74, 0x65, 0x73, 0x74)
        val framed = LucidProtobufCodec.encodeGrpcFrame(payload)
        assertEquals(payload.size + 5, framed.size)
        assertEquals(0.toByte(), framed[0])
        assertEquals(0.toByte(), framed[1])
        assertEquals(0.toByte(), framed[2])
        assertEquals(0.toByte(), framed[3])
        assertEquals(payload.size.toByte(), framed[4])

        val unwrapped = LucidProtobufCodec.decodeGrpcFrame(framed)
        assertArrayEquals(payload, unwrapped)

        val gzipBytes = ByteArrayOutputStream().also { baos ->
            GZIPOutputStream(baos).use { it.write(payload) }
        }.toByteArray()
        val gzipFrame = ByteArray(5 + gzipBytes.size).also { frame ->
            frame[0] = 1
            frame[4] = gzipBytes.size.toByte()
            System.arraycopy(gzipBytes, 0, frame, 5, gzipBytes.size)
        }
        assertArrayEquals(payload, LucidProtobufCodec.decodeGrpcFrame(gzipFrame))
    }

    @Test
    fun loginRequest_encodesRequiredLucidFields() {
        val encoded = LucidProtobufCodec.encodeLoginRequest(
            username = "owner@lucidmotors.com",
            password = "gravity-secret-password",
            deviceId = "a1b2c3d4e5f6",
            locale = "en_US",
            clientName = "LucidGravityWatch/1.0.0"
        )
        val fields = LucidProtobufCodec.parseRawFields(encoded)
        assertEquals("owner@lucidmotors.com", fields.getString(1))
        assertEquals("gravity-secret-password", fields.getString(2))
        assertEquals(1L, fields.getVarint(3)) // NOTIFICATION_CHANNEL_FIREBASE
        assertEquals(2L, fields.getVarint(4)) // OS_ANDROID
        assertEquals("a1b2c3d4e5f6", fields.getString(5))
        assertEquals("en_US", fields.getString(6))
        assertEquals("a1b2c3d4e5f6", fields.getString(7))
        assertEquals("LucidGravityWatch/1.0.0", fields.getString(8))
    }

    @Test
    fun decodeLoginResponse_parsesSessionProfileAndGravityVehicleTelemetry() {
        val sampleResponseBytes = LucidProtobufCodec.buildLoginResponseBytesForTest(
            uid = "uid-gravity-001",
            idToken = "eyJhbGciOiJSUzI1NiIsInR5cCI6IkpXVCJ9.gravity",
            refreshToken = "refresh-token-gravity-99",
            gigyaJwt = "gigya-jwt-01",
            expiryTimeSec = 1890000000,
            email = "owner@lucidmotors.com",
            firstName = "Alex",
            lastName = "Rivera",
            vehicleId = "veh-gravity-gt-01",
            vin = "50EA1GBA7RA000123",
            nickname = "Gravity GT",
            modelCode = 2, // MODEL_GRAVITY
            variantCode = 2, // MODEL_VARIANT_GRAND_TOURING
            paintColorCode = 11, // PAINT_COLOR_AURORA_GREEN
            powerCode = 9, // POWER_STATE_CLOUD_1
            lockCode = 2, // LOCK_STATE_LOCKED
            walkawayCode = 2, // WALKAWAY_ACTIVE
            frunkCode = 2, // DOOR_STATE_CLOSED
            rearTrunkCode = 2, // DOOR_STATE_CLOSED
            chargePortCode = 1, // DOOR_STATE_OPEN
            batteryPercent = 82.5,
            remainingRangeKm = 560.0,
            batteryKwh = 98.4,
            batteryCapacityKwh = 120.0,
            batteryPreconCode = 1, // BATTERY_PRECON_OFF
            chargeStateCode = 8, // CHARGE_STATE_CHARGING
            chargeLimitPercent = 85.0,
            chargeRateKw = 19.2,
            chargeRateMph = 58.0,
            sessionMinutesRemaining = 24,
            interiorTempC = 21.5,
            exteriorTempC = 14.0,
            targetTempC = 21.0,
            hvacPowerCode = 3, // HVAC_PRECONDITION
            defrostCode = 2, // DEFROST_OFF
            maxAcCode = 1, // MAX_AC_STATE_OFF
            driverSeatHeatCode = 4, // SEAT_CLIMATE_MODE_MEDIUM
            driverSeatVentCode = 2, // SEAT_CLIMATE_MODE_OFF
            passengerSeatHeatCode = 3, // SEAT_CLIMATE_MODE_LOW
            steeringHeaterLevelCode = 3, // STEERING_WHEEL_HEATER_LEVEL_2
            odometerKm = 4120.5,
            softwareVersion = "2.5.12",
            lastUpdatedMs = 1792113000000L
        )

        val result = LucidProtobufCodec.decodeLoginResponse(sampleResponseBytes, LucidRegion.US)
        assertEquals("uid-gravity-001", result.session.uid)
        assertEquals("eyJhbGciOiJSUzI1NiIsInR5cCI6IkpXVCJ9.gravity", result.session.idToken)
        assertEquals("refresh-token-gravity-99", result.session.refreshToken)
        assertEquals("owner@lucidmotors.com", result.session.userEmail)
        assertEquals("Alex", result.session.firstName)
        assertEquals("Rivera", result.session.lastName)
        assertEquals(1, result.vehicles.size)

        val vehicle = result.vehicles.first()
        assertEquals("veh-gravity-gt-01", vehicle.vehicleId)
        assertEquals("50EA1GBA7RA000123", vehicle.vin)
        assertEquals("Gravity GT", vehicle.nickname)
        assertEquals(VehicleModel.GRAVITY, vehicle.model)
        assertEquals("Grand Touring", vehicle.variantName)
        assertEquals("Aurora Green", vehicle.paintColorName)
        assertEquals(PowerState.CLOUD_1, vehicle.powerState)
        assertEquals(LockState.LOCKED, vehicle.lockState)
        assertEquals(WalkawayState.ACTIVE, vehicle.walkawayState)
        assertEquals(DoorState.CLOSED, vehicle.frunkState)
        assertEquals(DoorState.CLOSED, vehicle.rearTrunkState)
        assertEquals(DoorState.OPEN, vehicle.chargePortState)
        assertEquals(82.5, vehicle.batteryPercent, 0.01)
        assertEquals(560.0, vehicle.remainingRangeKm, 0.1)
        assertEquals(348, vehicle.remainingRangeMiles)
        assertEquals(ChargeState.CHARGING, vehicle.chargeState)
        assertEquals(85, vehicle.chargeLimitPercent)
        assertEquals(19.2, vehicle.chargeRateKw, 0.01)
        assertEquals(24, vehicle.sessionMinutesRemaining)
        assertEquals(21.5, vehicle.interiorTempCelsius, 0.01)
        assertEquals(14.0, vehicle.exteriorTempCelsius, 0.01)
        assertEquals(21.0, vehicle.targetTempCelsius, 0.01)
        assertEquals(HvacPower.PRECONDITION, vehicle.hvacPower)
        assertEquals(DefrostState.OFF, vehicle.defrostState)
        assertEquals(SeatClimateMode.MEDIUM, vehicle.driverSeatHeatMode)
        assertEquals(SteeringWheelHeaterLevel.LEVEL_2, vehicle.steeringHeaterLevel)
        assertEquals("2.5.12", vehicle.softwareVersion)
    }

    @Test
    fun decodeVehicle_airReportsSteeringHeaterOnOffWithoutLevel() {
        val bytes = LucidProtobufCodec.buildLoginResponseBytesForTest(
            uid = "uid-air",
            idToken = "token",
            refreshToken = "refresh",
            gigyaJwt = "jwt",
            expiryTimeSec = 0,
            email = "owner@lucidmotors.com",
            firstName = "A",
            lastName = "B",
            vehicleId = "veh-air",
            vin = "50EA1GBA7RA000002",
            nickname = "PE GT",
            modelCode = 1,
            steeringHeaterLevelCode = 0, // the Air never reports a level
            steeringHeaterStatusCode = 2 // STEERING_HEATER_STATUS_ON
        )
        val air = LucidProtobufCodec.decodeLoginResponse(bytes, LucidRegion.US).vehicles.single()
        assertEquals(SteeringWheelHeaterLevel.UNKNOWN, air.steeringHeaterLevel)
        assertTrue(air.hasOnOffSteeringHeater)
        assertTrue(air.isSteeringHeaterOn)
    }

    @Test
    fun rearSeatHeat_decodesFromStateAndConfig_andEncodesAllThreeRearSeats() {
        val bytes = LucidProtobufCodec.buildLoginResponseBytesForTest(
            uid = "uid-air",
            idToken = "token",
            refreshToken = "refresh",
            gigyaJwt = "jwt",
            expiryTimeSec = 0,
            email = "owner@lucidmotors.com",
            firstName = "A",
            lastName = "B",
            vehicleId = "veh-air",
            vin = "50EA1GBA7RA000002",
            nickname = "PE GT",
            rearSeatHeatCode = 4, // SEAT_CLIMATE_MODE_MEDIUM
            rearHeatedSeatsAvailabilityCode = 2 // SECOND_ROW_HEATED_SEATS_AVAILABLE
        )
        val car = LucidProtobufCodec.decodeLoginResponse(bytes, LucidRegion.US).vehicles.single()
        assertEquals(SeatClimateMode.MEDIUM, car.rearSeatHeatMode)
        assertTrue(car.hasHeatedRearSeats)

        val withRear = LucidProtobufCodec.parseRawFields(
            LucidProtobufCodec.encodeSeatClimateControlRequest(
                vehicleId = "veh-air",
                driverHeat = SeatClimateMode.OFF,
                driverVent = SeatClimateMode.OFF,
                passengerHeat = SeatClimateMode.OFF,
                rearHeat = SeatClimateMode.HIGH
            )
        )
        assertEquals(listOf(5L, 5L, 5L), listOf(14, 15, 16).map { withRear.getVarint(it) })

        val frontOnly = LucidProtobufCodec.parseRawFields(
            LucidProtobufCodec.encodeSeatClimateControlRequest(
                vehicleId = "veh-air",
                driverHeat = SeatClimateMode.LOW,
                driverVent = SeatClimateMode.OFF,
                passengerHeat = SeatClimateMode.OFF
            )
        )
        assertTrue(listOf(14, 15, 16).all { frontOnly.varints[it] == null })
        // Passenger cooling is left unchanged unless given
        assertTrue(listOf(12, 13).all { frontOnly.varints[it] == null })
    }

    @Test
    fun seatCooling_decodesPassengerVentAndConfig_andEncodesBothPassengerVentZones() {
        val bytes = LucidProtobufCodec.buildLoginResponseBytesForTest(
            uid = "uid-air",
            idToken = "token",
            refreshToken = "refresh",
            gigyaJwt = "jwt",
            expiryTimeSec = 0,
            email = "owner@lucidmotors.com",
            firstName = "A",
            lastName = "B",
            vehicleId = "veh-air",
            vin = "50EA1GBA7RA000002",
            nickname = "PE GT",
            passengerSeatVentCode = 5, // SEAT_CLIMATE_MODE_HIGH
            frontVentilationAvailabilityCode = 2 // FRONT_SEATS_VENTILATION_AVAILABLE
        )
        val car = LucidProtobufCodec.decodeLoginResponse(bytes, LucidRegion.US).vehicles.single()
        assertEquals(SeatClimateMode.HIGH, car.passengerSeatVentMode)
        assertTrue(car.hasVentilatedFrontSeats)
        assertTrue(car.showsSeatCooling)

        val request = LucidProtobufCodec.parseRawFields(
            LucidProtobufCodec.encodeSeatClimateControlRequest(
                vehicleId = "veh-air",
                driverHeat = SeatClimateMode.OFF,
                driverVent = SeatClimateMode.MEDIUM,
                passengerHeat = SeatClimateMode.OFF,
                passengerVent = SeatClimateMode.LOW
            )
        )
        assertEquals(listOf(4L, 4L), listOf(6, 7).map { request.getVarint(it) }) // driver backrest + cushion
        assertEquals(listOf(3L, 3L), listOf(12, 13).map { request.getVarint(it) }) // passenger backrest + cushion
    }

    @Test
    fun controlRequests_encodeExactFieldNumbersAndValues() {
        val lockReq = LucidProtobufCodec.encodeDoorLocksControlRequest(
            vehicleId = "veh-gravity-1",
            lockState = LockState.LOCKED,
            doors = listOf(1, 2, 3, 4)
        )
        val lockFields = LucidProtobufCodec.parseRawFields(lockReq)
        assertEquals(2L, lockFields.getVarint(2))
        assertEquals("veh-gravity-1", lockFields.getString(3))

        val frunkReq = LucidProtobufCodec.encodeFrontCargoControlRequest(
            vehicleId = "veh-gravity-1",
            closureState = DoorState.OPEN
        )
        val frunkFields = LucidProtobufCodec.parseRawFields(frunkReq)
        assertEquals(1L, frunkFields.getVarint(1))
        assertEquals("veh-gravity-1", frunkFields.getString(2))

        val trunkReq = LucidProtobufCodec.encodeRearCargoControlRequest(
            vehicleId = "veh-gravity-1",
            closureState = DoorState.OPEN
        )
        val trunkFields = LucidProtobufCodec.parseRawFields(trunkReq)
        assertEquals(1L, trunkFields.getVarint(1))
        assertEquals("veh-gravity-1", trunkFields.getString(2))

        val chargePortReq = LucidProtobufCodec.encodeControlChargePortRequest(
            vehicleId = "veh-gravity-1",
            closureState = DoorState.CLOSED
        )
        val chargePortFields = LucidProtobufCodec.parseRawFields(chargePortReq)
        assertEquals(2L, chargePortFields.getVarint(1))
        assertEquals("veh-gravity-1", chargePortFields.getString(2))

        val cabinTempReq = LucidProtobufCodec.encodeSetCabinTemperatureRequest(
            vehicleId = "veh-gravity-1",
            temperatureCelsius = 22.0,
            power = HvacPower.PRECONDITION
        )
        val cabinFields = LucidProtobufCodec.parseRawFields(cabinTempReq)
        assertEquals(22.0, cabinFields.getDouble(1), 0.001)
        assertEquals(3L, cabinFields.getVarint(2))
        assertEquals("veh-gravity-1", cabinFields.getString(3))

        val defrostReq = LucidProtobufCodec.encodeHvacDefrostControlRequest(
            vehicleId = "veh-gravity-1",
            defrostState = DefrostState.ON
        )
        val defrostFields = LucidProtobufCodec.parseRawFields(defrostReq)
        assertEquals("veh-gravity-1", defrostFields.getString(1))
        assertEquals(1L, defrostFields.getVarint(2))

        val seatReq = LucidProtobufCodec.encodeSeatClimateControlRequest(
            vehicleId = "veh-gravity-1",
            driverHeat = SeatClimateMode.HIGH,
            driverVent = SeatClimateMode.OFF,
            passengerHeat = SeatClimateMode.LOW
        )
        val seatFields = LucidProtobufCodec.parseRawFields(seatReq)
        assertEquals("veh-gravity-1", seatFields.getString(1))
        assertEquals(5L, seatFields.getVarint(2))
        assertEquals(5L, seatFields.getVarint(4))
        assertEquals(2L, seatFields.getVarint(6))
        assertEquals(3L, seatFields.getVarint(8))

        val steeringReq = LucidProtobufCodec.encodeSteeringWheelHeaterRequest(
            vehicleId = "veh-gravity-1",
            level = SteeringWheelHeaterLevel.LEVEL_3
        )
        val steeringFields = LucidProtobufCodec.parseRawFields(steeringReq)
        assertEquals("veh-gravity-1", steeringFields.getString(1))
        assertEquals(4L, steeringFields.getVarint(2))

        val chargeLimitReq = LucidProtobufCodec.encodeSetChargeLimitRequest(
            vehicleId = "veh-gravity-1",
            limitPercent = 90
        )
        val limitFields = LucidProtobufCodec.parseRawFields(chargeLimitReq)
        assertEquals(90L, limitFields.getVarint(1))
        assertEquals("veh-gravity-1", limitFields.getString(2))

        val chargeActionReq = LucidProtobufCodec.encodeChargeControlRequest(
            vehicleId = "veh-gravity-1",
            action = ChargeAction.START
        )
        val actionFields = LucidProtobufCodec.parseRawFields(chargeActionReq)
        assertEquals(1L, actionFields.getVarint(1))
        assertEquals("veh-gravity-1", actionFields.getString(2))

        val batteryPreconReq = LucidProtobufCodec.encodeSetBatteryPreconRequest(
            vehicleId = "veh-gravity-1",
            status = BatteryPreconStatus.ON
        )
        val preconFields = LucidProtobufCodec.parseRawFields(batteryPreconReq)
        assertEquals("veh-gravity-1", preconFields.getString(1))
        assertEquals(2L, preconFields.getVarint(2))

        val lightsReq = LucidProtobufCodec.encodeLightsControlRequest(
            vehicleId = "veh-gravity-1",
            action = LightAction.FLASH
        )
        val lightsFields = LucidProtobufCodec.parseRawFields(lightsReq)
        assertEquals(1L, lightsFields.getVarint(1))
        assertEquals("veh-gravity-1", lightsFields.getString(2))

        val hornReq = LucidProtobufCodec.encodeHonkHornRequest("veh-gravity-1")
        val hornFields = LucidProtobufCodec.parseRawFields(hornReq)
        assertEquals("veh-gravity-1", hornFields.getString(1))
        assertTrue(hornReq.isNotEmpty())
    }

    @Test
    fun getVehicleState_encodesVehicleId_andDecodesStateKeepingIdentity() {
        assertArrayEquals(
            byteArrayOf(0x0a, 0x03) + "v-1".toByteArray(),
            LucidProtobufCodec.encodeGetVehicleStateRequest("v-1")
        )

        val known = LucidProtobufCodec.decodeGetUserVehiclesResponse(
            LucidProtobufCodec.buildGetUserVehiclesResponseBytesForTest(
                vehicleId = "v-1",
                vin = "50EA1GBA7RA000002",
                nickname = "PE GT",
                modelCode = 1,
                powerCode = 1,
                lockCode = 2
            )
        ).single()

        for (missing in listOf(byteArrayOf(), byteArrayOf(0x12, 0))) {
            org.junit.Assert.assertThrows(java.io.IOException::class.java) {
                LucidProtobufCodec.decodeGetVehicleStateResponse(missing, known)
            }
        }
        val decoded = LucidProtobufCodec.decodeGetVehicleStateResponse(
            LucidProtobufCodec.buildGetVehicleStateResponseBytesForTest(
                vehicleId = "v-1",
                powerCode = 9,
                lockCode = 1,
                frunkCode = 1,
                batteryPercent = 66.0
            ),
            known
        )

        assertEquals("PE GT", decoded.nickname)
        assertEquals("50EA1GBA7RA000002", decoded.vin)
        assertEquals(VehicleModel.AIR, decoded.model)
        assertEquals(PowerState.CLOUD_1, decoded.powerState)
        assertEquals(LockState.UNLOCKED, decoded.lockState)
        assertEquals(DoorState.OPEN, decoded.frunkState)
        assertEquals(66.0, decoded.batteryPercent, 0.01)

        // AC current limit (charge rate)
        assertEquals(
            80,
            LucidProtobufCodec.decodeGetVehicleStateResponse(
                LucidProtobufCodec.buildGetVehicleStateResponseBytesForTest(vehicleId = "v-1", acCurrentLimitAmps = 80),
                decoded
            ).acCurrentLimitAmps
        )
        assertArrayEquals(
            byteArrayOf(0x08, 0x28, 0x12, 0x03) + "v-1".toByteArray(),
            LucidProtobufCodec.encodeSetAcCurrentLimitRequest("v-1", amps = 40)
        )

        // Window positions: closed vs vented
        assertFalse(
            LucidProtobufCodec.decodeGetVehicleStateResponse(
                LucidProtobufCodec.buildGetVehicleStateResponseBytesForTest(vehicleId = "v-1", windowStatusCode = 1),
                decoded
            ).windowsOpen
        )
        assertTrue(
            LucidProtobufCodec.decodeGetVehicleStateResponse(
                LucidProtobufCodec.buildGetVehicleStateResponseBytesForTest(vehicleId = "v-1", windowStatusCode = 12),
                decoded
            ).windowsOpen
        )
        assertArrayEquals(
            byteArrayOf(0x08, 0x03, 0x12, 0x03) + "v-1".toByteArray(),
            LucidProtobufCodec.encodeAllWindowControlRequest("v-1", vent = true)
        )
        assertArrayEquals(
            byteArrayOf(0x08, 0x02, 0x12, 0x03) + "v-1".toByteArray(),
            LucidProtobufCodec.encodeAllWindowControlRequest("v-1", vent = false)
        )

        // A waking Air reported the cabin at 329.4 °C: the previous reading is kept instead
        val glitch = LucidProtobufCodec.decodeGetVehicleStateResponse(
            LucidProtobufCodec.buildGetVehicleStateResponseBytesForTest(
                vehicleId = "v-1",
                interiorTempC = 329.4,
                exteriorTempC = 15.4
            ),
            decoded.copy(interiorTempCelsius = 18.9)
        )
        assertEquals(18.9, glitch.interiorTempCelsius, 0.01)
        assertEquals(15.4, glitch.exteriorTempCelsius, 0.01)

        // A waking car's partial report (power + body only) keeps the other sections' values
        val partialState = LucidProtobufCodec.ProtoWriter().apply {
            writeIntField(2, 11) // MONITOR
            writeBytesField(4, LucidProtobufCodec.ProtoWriter().apply { writeIntField(1, 2) }.toByteArray())
        }.toByteArray()
        val partialResponse = LucidProtobufCodec.ProtoWriter().apply {
            writeStringField(1, "v-1")
            writeBytesField(2, partialState)
        }.toByteArray()
        val partial = LucidProtobufCodec.decodeGetVehicleStateResponse(partialResponse, decoded)
        assertEquals(PowerState.MONITOR, partial.powerState)
        assertEquals(11, partial.powerStateCode)
        assertEquals(LockState.LOCKED, partial.lockState)
        assertEquals(66.0, partial.batteryPercent, 0.01)
        assertEquals(decoded.lastUpdatedMs, partial.lastUpdatedMs)

        // Placeholder battery values sent while the car's battery management boots (seen live:
        // 255% charge, 655 kWh) keep the previous battery reading
        val placeholderState = LucidProtobufCodec.ProtoWriter().apply {
            writeBytesField(
                1,
                LucidProtobufCodec.ProtoWriter().apply {
                    writeDoubleField(1, 486.0)
                    writeDoubleField(2, 255.0)
                    writeDoubleField(3, 655.0)
                }.toByteArray()
            )
            writeIntField(2, 1) // SLEEP
        }.toByteArray()
        val placeholderResponse = LucidProtobufCodec.ProtoWriter().apply {
            writeStringField(1, "v-1")
            writeBytesField(2, placeholderState)
        }.toByteArray()
        val placeholder = LucidProtobufCodec.decodeGetVehicleStateResponse(placeholderResponse, decoded)
        assertEquals(66.0, placeholder.batteryPercent, 0.01)
        assertEquals(decoded.batteryKwh, placeholder.batteryKwh, 0.01)
        assertEquals(PowerState.SLEEP, placeholder.powerState)

        // An unrecognised power state decodes as UNKNOWN but keeps its raw number for logging
        val unknownPower = LucidProtobufCodec.decodeGetVehicleStateResponse(
            LucidProtobufCodec.buildGetVehicleStateResponseBytesForTest(vehicleId = "v-1", powerCode = 42),
            decoded
        )
        assertEquals(PowerState.UNKNOWN, unknownPower.powerState)
        assertEquals(42, unknownPower.powerStateCode)
    }

    private fun assertRejected(frame: ByteArray) {
        try {
            LucidProtobufCodec.decodeGrpcFrame(frame)
            org.junit.Assert.fail("expected the frame to be rejected")
        } catch (expected: IllegalArgumentException) {
            // rejected
        }
    }

    @Test
    fun grpcFrame_cutShortOrMalformed_isRejected() {
        val message = LucidProtobufCodec.encodeWakeupVehicleRequest("veh-gravity-01")
        val frame = LucidProtobufCodec.encodeGrpcFrame(message)

        // Fewer bytes than the header declares
        assertRejected(frame.copyOf(frame.size - 1))
        assertRejected(frame.copyOf(5))
        // Header only partly received
        assertRejected(frame.copyOf(3))
        // Declared length with the top bit set (negative as an Int)
        assertRejected(byteArrayOf(0, 0xFF.toByte(), 0xFF.toByte(), 0xFF.toByte(), 0xFF.toByte(), 1, 2, 3))
        // Marked gzip but not gzip
        assertRejected(byteArrayOf(1, 0, 0, 0, 3, 1, 2, 3))
        // Unknown compression flag
        assertRejected(byteArrayOf(7, 0, 0, 0, 1, 1))

        // Complete frames still decode; an empty body and an empty message are both "no message"
        assertArrayEquals(message, LucidProtobufCodec.decodeGrpcFrame(frame))
        assertEquals(0, LucidProtobufCodec.decodeGrpcFrame(ByteArray(0)).size)
        assertEquals(0, LucidProtobufCodec.decodeGrpcFrame(byteArrayOf(0, 0, 0, 0, 0)).size)
        // Bytes after the first message are ignored
        assertArrayEquals(message, LucidProtobufCodec.decodeGrpcFrame(frame + byteArrayOf(9, 9)))
    }

    @Test
    fun grpcFrame_gzipMessageLargerThanTheLimit_isRejected() {
        val compressed = ByteArrayOutputStream().also { out ->
            GZIPOutputStream(out).use { gzip ->
                val zeros = ByteArray(64 * 1024)
                repeat(LucidProtobufCodec.MAX_MESSAGE_BYTES / zeros.size + 1) { gzip.write(zeros) }
            }
        }.toByteArray()
        val frame = ByteArray(5 + compressed.size)
        frame[0] = 1
        frame[1] = (compressed.size ushr 24).toByte()
        frame[2] = (compressed.size ushr 16).toByte()
        frame[3] = (compressed.size ushr 8).toByte()
        frame[4] = compressed.size.toByte()
        System.arraycopy(compressed, 0, frame, 5, compressed.size)

        assertRejected(frame)
    }

    @Test
    fun parseRawFields_fieldLongerThanTheMessage_isIgnoredWithoutFailing() {
        // Field 1, length-delimited, declared length 0x7FFFFFFF, three bytes of data
        val bytes = byteArrayOf(
            0x0A, 0xFF.toByte(), 0xFF.toByte(), 0xFF.toByte(), 0xFF.toByte(), 0x07, 1, 2, 3
        )
        val parsed = LucidProtobufCodec.parseRawFields(bytes)
        assertTrue(parsed.bytesList.isEmpty())
    }

    @Test
    fun vehicleWithoutCabinReadings_hasNoTemperature_insteadOfAnInventedOne() {
        // GetUserVehiclesResponse { vehicle { vehicle_id = "veh-1"; state { power = 2 } } }
        val state = LucidProtobufCodec.ProtoWriter().apply { writeIntField(2, 2) }.toByteArray()
        val vehicle = LucidProtobufCodec.ProtoWriter().apply {
            writeStringField(1, "veh-1")
            writeBytesField(4, state)
        }.toByteArray()
        val response = LucidProtobufCodec.ProtoWriter().apply { writeBytesField(1, vehicle) }.toByteArray()

        val decoded = LucidProtobufCodec.decodeGetUserVehiclesResponse(response).single()

        assertTrue(decoded.interiorTempCelsius.isNaN())
        assertTrue(decoded.exteriorTempCelsius.isNaN())
    }

    @Test
    fun aCabinReadingTheCarStoppedSending_bridgesAMinuteOfTheCarsTime_andIsThenGone() {
        val t0 = 1792113000000L
        fun report(atMs: Long, interiorC: Double, exteriorC: Double = 14.0) =
            LucidProtobufCodec.buildGetVehicleStateResponseBytesForTest(
                vehicleId = "v-1",
                interiorTempC = interiorC,
                exteriorTempC = exteriorC,
                lastUpdatedMs = atMs
            )
        val known = LucidProtobufCodec.decodeGetUserVehiclesResponse(
            LucidProtobufCodec.buildGetUserVehiclesResponseBytesForTest(vehicleId = "v-1", vin = "VIN", nickname = "Car")
        ).single()
        // The car reports 29.4 °C (85 °F) once, then 329.4 °C in place of the cabin from then on.
        val read = LucidProtobufCodec.decodeGetVehicleStateResponse(report(t0, 29.4), known)
        assertEquals(29.4, read.interiorTempCelsius, 0.01)
        assertEquals(t0, read.interiorTempReportedAtMs)

        // Within a minute of the car's time the reading bridges the gap, under its own time.
        val bridged = LucidProtobufCodec.decodeGetVehicleStateResponse(report(t0 + 40_000, 329.4), read)
        assertEquals(29.4, bridged.interiorTempCelsius, 0.01)
        assertEquals(t0, bridged.interiorTempReportedAtMs)
        assertEquals(14.0, bridged.exteriorTempCelsius, 0.01)
        assertEquals(t0 + 40_000, bridged.exteriorTempReportedAtMs)

        // A bridged reading does not renew itself: 80 s after it was read it is gone, although
        // the report before this one (40 s earlier) still showed it.
        val gone = LucidProtobufCodec.decodeGetVehicleStateResponse(report(t0 + 80_000, 329.4), bridged)
        assertTrue(gone.interiorTempCelsius.isNaN())
        assertEquals(0L, gone.interiorTempReportedAtMs)
        assertEquals("--°F", gone.formatTemperature(gone.interiorTempCelsius, useFahrenheit = true))
        assertEquals(14.0, gone.exteriorTempCelsius, 0.01)

        // Nor does it come back with the next placeholder, and a real reading replaces it at once.
        val stillGone = LucidProtobufCodec.decodeGetVehicleStateResponse(report(t0 + 85_000, 329.4), gone)
        assertTrue(stillGone.interiorTempCelsius.isNaN())
        val fresh = LucidProtobufCodec.decodeGetVehicleStateResponse(report(t0 + 90_000, 24.4), stillGone)
        assertEquals(24.4, fresh.interiorTempCelsius, 0.01)
        assertEquals(t0 + 90_000, fresh.interiorTempReportedAtMs)

        // The outside temperature is held to the same limit, and a report whose clock runs
        // backwards vouches for nothing.
        val outsideGone = LucidProtobufCodec.decodeGetVehicleStateResponse(report(t0 + 61_000, 24.0, exteriorC = 400.0), read)
        assertTrue(outsideGone.exteriorTempCelsius.isNaN())
        val earlier = LucidProtobufCodec.decodeGetVehicleStateResponse(report(t0 - 5_000, 329.4), read)
        assertTrue(earlier.interiorTempCelsius.isNaN())
    }

    @Test
    fun aReportWithoutTheCabinBlock_showsTheLastReadingForAMinute_notForGood() {
        val t0 = 1792113000000L
        val known = LucidProtobufCodec.decodeGetUserVehiclesResponse(
            LucidProtobufCodec.buildGetUserVehiclesResponseBytesForTest(vehicleId = "v-1", vin = "VIN", nickname = "Car")
        ).single()
        val read = LucidProtobufCodec.decodeGetVehicleStateResponse(
            LucidProtobufCodec.buildGetVehicleStateResponseBytesForTest(
                vehicleId = "v-1", interiorTempC = 22.0, exteriorTempC = 9.0, lastUpdatedMs = t0
            ),
            known
        )
        // Power state, report time and the body section only: no cabin block at all.
        fun withoutCabin(atMs: Long) = LucidProtobufCodec.ProtoWriter().apply {
            writeStringField(1, "v-1")
            writeBytesField(
                2,
                LucidProtobufCodec.ProtoWriter().apply {
                    writeIntField(2, 11) // MONITOR
                    writeBytesField(4, LucidProtobufCodec.ProtoWriter().apply { writeIntField(1, 2) }.toByteArray())
                    writeVarintField(5, atMs)
                }.toByteArray()
            )
        }.toByteArray()

        val soon = LucidProtobufCodec.decodeGetVehicleStateResponse(withoutCabin(t0 + 60_000), read)
        assertEquals(22.0, soon.interiorTempCelsius, 0.01)
        assertEquals(9.0, soon.exteriorTempCelsius, 0.01)

        val later = LucidProtobufCodec.decodeGetVehicleStateResponse(withoutCabin(t0 + 60_001), soon)
        assertTrue(later.interiorTempCelsius.isNaN())
        assertTrue(later.exteriorTempCelsius.isNaN())
    }

    @Test
    fun freezingCabin_isShownAsZero_notAsMissingOrThePreviousReading() {
        val previous = LucidProtobufCodec.decodeGetUserVehiclesResponse(
            LucidProtobufCodec.buildGetUserVehiclesResponseBytesForTest(
                vehicleId = "veh-1",
                vin = "50EA1GBA7RA000001",
                nickname = "Winter"
            )
        ).single()
        // 0.0 is left out on the wire (proto3), so a cabin block without the field means 0 °C.
        val response = LucidProtobufCodec.buildGetVehicleStateResponseBytesForTest(
            vehicleId = "veh-1",
            interiorTempC = 0.0,
            exteriorTempC = -4.5
        )

        val decoded = LucidProtobufCodec.decodeGetVehicleStateResponse(response, previous)

        assertEquals(0.0, decoded.interiorTempCelsius, 0.0)
        assertEquals(-4.5, decoded.exteriorTempCelsius, 0.0)
    }

    @Test
    fun aNumberThatIsNotFinite_isNoReading_andCannotCrashTheScreen() {
        val decoded = LucidProtobufCodec.decodeLoginResponse(
            LucidProtobufCodec.buildLoginResponseBytesForTest(
                uid = "uid-1",
                idToken = "id-token",
                refreshToken = "refresh-token",
                gigyaJwt = "gigya-jwt",
                expiryTimeSec = 1890000000,
                email = "owner@lucidmotors.com",
                firstName = "Elena",
                lastName = "Vance",
                vehicleId = "v-1",
                vin = "50EA1GBA7RA000777",
                nickname = "Gravity",
                chargeStateCode = 2,
                chargeRateKw = Double.NaN,
                remainingRangeKm = Double.POSITIVE_INFINITY,
                interiorTempC = Double.NaN
            ),
            LucidRegion.US
        ).vehicles.single()

        assertEquals(0.0, decoded.chargeRateKw, 0.0)
        assertEquals("0 kW", decoded.formatChargingPowerKw())
        assertEquals(0.0, decoded.remainingRangeKm, 0.0)
        assertTrue(decoded.interiorTempCelsius.isNaN())
        // The formatter itself must not throw either, whatever reaches it.
        assertEquals("0 kW", decoded.copy(chargeRateKw = Double.NaN).formatChargingPowerKw())
    }

    @Test
    fun aWindowThatReversedOnAnObstruction_isNotClosed() {
        val known = LucidProtobufCodec.decodeGetUserVehiclesResponse(
            LucidProtobufCodec.buildGetUserVehiclesResponseBytesForTest(
                vehicleId = "v-1",
                vin = "50EA1GBA7RA000777",
                nickname = "Gravity"
            )
        ).single()

        assertTrue(
            LucidProtobufCodec.decodeGetVehicleStateResponse(
                LucidProtobufCodec.buildGetVehicleStateResponseBytesForTest(vehicleId = "v-1", windowStatusCode = 7),
                known
            ).windowsOpen
        )
    }

    /** One GetUserVehicles entry as a waking Gravity sends it: no battery block, or placeholders in it. */
    private fun wakingListEntry(batteryPercent: Double? = null): ByteArray {
        val state = LucidProtobufCodec.ProtoWriter().apply {
            if (batteryPercent != null) {
                writeBytesField(
                    1,
                    LucidProtobufCodec.ProtoWriter().apply {
                        writeDoubleField(1, 486.0)
                        writeDoubleField(2, batteryPercent)
                        writeDoubleField(3, 655.0)
                    }.toByteArray()
                )
            }
            writeIntField(2, 12) // the first state a waking Gravity reports
            writeBytesField(4, LucidProtobufCodec.ProtoWriter().apply { writeIntField(8, 1) }.toByteArray())
            writeVarintField(5, 1792113060000L)
        }.toByteArray()
        val config = LucidProtobufCodec.ProtoWriter().apply {
            writeStringField(1, "50EA1GBA7RA000001")
            writeIntField(2, 2)
            writeStringField(5, "Gravity Dream")
        }.toByteArray()
        val vehicle = LucidProtobufCodec.ProtoWriter().apply {
            writeStringField(1, "veh-1")
            writeBytesField(3, config)
            writeBytesField(4, state)
        }.toByteArray()
        return LucidProtobufCodec.ProtoWriter().apply { writeBytesField(1, vehicle) }.toByteArray()
    }

    @Test
    fun wakingCarInTheVehicleList_keepsWhatIsKnownOfIt_orSaysItHasNoBatteryReading() {
        val known = LucidProtobufCodec.decodeGetUserVehiclesResponse(
            LucidProtobufCodec.buildGetUserVehiclesResponseBytesForTest(
                vehicleId = "veh-1",
                vin = "50EA1GBA7RA000001",
                nickname = "Gravity Dream",
                powerCode = 1
            )
        ).single()
        assertTrue(known.hasBatteryReading)
        assertTrue(known.batteryPercent > 0.0)

        for (placeholder in listOf(null, 255.0)) {
            // Nothing known about the car (a tile drawn in a new process): zero is not a reading.
            val alone = LucidProtobufCodec.decodeGetUserVehiclesResponse(wakingListEntry(placeholder)).single()
            assertFalse(alone.hasBatteryReading)
            assertEquals(0.0, alone.batteryPercent, 0.0)
            assertEquals(PowerState.UNDOCUMENTED_12, alone.powerState)

            // With an earlier report the sections left out keep their values, as in GetVehicleState,
            // and the snapshot still says that this entry brought no battery reading.
            val merged = LucidProtobufCodec.decodeGetUserVehiclesResponse(wakingListEntry(placeholder)) { id ->
                known.takeIf { it.vehicleId == id }
            }.single()
            assertFalse(merged.hasBatteryReading)
            assertEquals(known.batteryPercent, merged.batteryPercent, 0.0)
            assertEquals(known.remainingRangeKm, merged.remainingRangeKm, 0.0)
            assertEquals(known.chargeState, merged.chargeState)
            // What the entry does say is taken from it.
            assertEquals(PowerState.UNDOCUMENTED_12, merged.powerState)
            assertEquals(DoorState.OPEN, merged.chargePortState)
            assertEquals(1792113060000L, merged.lastUpdatedMs)
        }

        // Another car's snapshot is never used.
        val other = LucidProtobufCodec.decodeGetUserVehiclesResponse(wakingListEntry()) { null }.single()
        assertFalse(other.hasBatteryReading)

        // GetVehicleState marks a reply without a battery reading the same way.
        val partialState = LucidProtobufCodec.ProtoWriter().apply { writeIntField(2, 11) }.toByteArray()
        val partialReply = LucidProtobufCodec.ProtoWriter().apply {
            writeStringField(1, "veh-1")
            writeBytesField(2, partialState)
        }.toByteArray()
        val partial = LucidProtobufCodec.decodeGetVehicleStateResponse(partialReply, known)
        assertFalse(partial.hasBatteryReading)
        assertEquals(known.batteryPercent, partial.batteryPercent, 0.0)
    }

    private fun stateReport(powerCode: Int, gearCode: Int? = null, speedMps: Double? = null): ByteArray {
        val state = LucidProtobufCodec.ProtoWriter().apply {
            writeIntField(2, powerCode)
            writeBytesField(4, LucidProtobufCodec.ProtoWriter().apply { writeIntField(1, 2) }.toByteArray())
            writeVarintField(5, 1792113060000L)
            if (speedMps != null) {
                writeBytesField(
                    6,
                    LucidProtobufCodec.ProtoWriter().apply {
                        writeDoubleField(1, 12_345.0)
                        writeDoubleField(29, speedMps)
                    }.toByteArray()
                )
            }
            if (gearCode != null) writeIntField(20, gearCode)
        }.toByteArray()
        return LucidProtobufCodec.ProtoWriter().apply {
            writeStringField(1, "v-1")
            writeBytesField(2, state)
        }.toByteArray()
    }

    @Test
    fun gearAndSpeed_areReadFromEachReportAlone_andSayWhetherTheCarIsDriven() {
        val known = LucidProtobufCodec.decodeGetUserVehiclesResponse(
            LucidProtobufCodec.buildGetUserVehiclesResponseBytesForTest(
                vehicleId = "v-1", vin = "50EA1GBA7RA000001", nickname = "GT", modelCode = 1, powerCode = 9, lockCode = 2
            )
        ).single()
        assertEquals(GearPosition.UNKNOWN, known.gearPosition)
        assertTrue(known.speedMps.isNaN())
        assertFalse(known.isInMotion)

        fun decode(bytes: ByteArray, previous: GravityVehicleSnapshot = known) =
            LucidProtobufCodec.decodeGetVehicleStateResponse(bytes, previous)

        val driving = decode(stateReport(powerCode = 4, gearCode = 4, speedMps = 27.0))
        assertEquals(PowerState.DRIVE, driving.powerState)
        assertEquals(GearPosition.DRIVE, driving.gearPosition)
        assertEquals(27.0, driving.speedMps, 0.0)
        assertTrue(driving.isInMotion)

        // Reverse and neutral roll as well; a gear this app does not know is "not known".
        assertTrue(decode(stateReport(powerCode = 4, gearCode = 2)).isInMotion)
        assertTrue(decode(stateReport(powerCode = 4, gearCode = 3)).isInMotion)
        assertEquals(GearPosition.UNKNOWN, decode(stateReport(powerCode = 9, gearCode = 99)).gearPosition)

        // Switched on in Park, standing: not driven. Rolling in Park (a tow, a slope): driven.
        assertFalse(decode(stateReport(powerCode = 4, gearCode = 1, speedMps = 0.0)).isInMotion)
        assertTrue(decode(stateReport(powerCode = 4, gearCode = 1, speedMps = 1.5)).isInMotion)
        assertTrue(decode(stateReport(powerCode = 9, gearCode = 1, speedMps = -1.5)).isInMotion)

        // Switched on and silent about its gear: taken as driven. Awake and silent: not.
        assertTrue(decode(stateReport(powerCode = 4)).isInMotion)
        assertFalse(decode(stateReport(powerCode = 9)).isInMotion)

        // Nothing is carried over: the report after "Park, standing" names no gear, so the car
        // that is switched on to drive counts as driven again. And "Drive" is not kept either.
        val parked = decode(stateReport(powerCode = 4, gearCode = 1, speedMps = 0.0))
        val silentAfterPark = decode(stateReport(powerCode = 4), parked)
        assertEquals(GearPosition.UNKNOWN, silentAfterPark.gearPosition)
        assertTrue(silentAfterPark.speedMps.isNaN())
        assertTrue(silentAfterPark.isInMotion)
        val awakeAfterDrive = decode(stateReport(powerCode = 9), driving)
        assertFalse(awakeAfterDrive.isInMotion)

        // A speed that is not a number is no speed.
        assertTrue(decode(stateReport(powerCode = 9, speedMps = Double.NaN)).speedMps.isNaN())
        assertTrue(decode(stateReport(powerCode = 9, speedMps = Double.POSITIVE_INFINITY)).speedMps.isNaN())
    }

    @Test
    fun reportWithoutTheBodySection_keepsLockAndDoors_andSaysTheyAreNotThisReports() {
        val known = LucidProtobufCodec.decodeGetUserVehiclesResponse(
            LucidProtobufCodec.buildGetUserVehiclesResponseBytesForTest(
                vehicleId = "v-1", vin = "50EA1GBA7RA000001", nickname = "GT", modelCode = 1, powerCode = 9, lockCode = 2
            )
        ).single()
        assertTrue(known.hasBodyReading)
        assertEquals(LockState.LOCKED, known.lockState)

        // A later report: power state and a newer time, nothing about the lock or the doors.
        val bodylessState = LucidProtobufCodec.ProtoWriter().apply {
            writeIntField(2, 9)
            writeVarintField(5, 1792113060000L)
        }.toByteArray()
        val bodylessReply = LucidProtobufCodec.ProtoWriter().apply {
            writeStringField(1, "v-1")
            writeBytesField(2, bodylessState)
        }.toByteArray()
        val carried = LucidProtobufCodec.decodeGetVehicleStateResponse(bodylessReply, known)
        // Shown as before, under the new report's time...
        assertEquals(LockState.LOCKED, carried.lockState)
        assertEquals(DoorState.CLOSED, carried.frunkState)
        assertEquals(DoorState.CLOSED, carried.frontLeftDoor)
        assertEquals(1792113060000L, carried.lastUpdatedMs)
        // ...and marked as not read from this report.
        assertFalse(carried.hasBodyReading)

        // The next report that has the section is a reading again.
        val withBody = LucidProtobufCodec.decodeGetVehicleStateResponse(stateReport(powerCode = 9), carried)
        assertTrue(withBody.hasBodyReading)
        assertEquals(LockState.LOCKED, withBody.lockState)

        // The vehicle list is marked the same way, with and without an earlier snapshot.
        val listEntry = LucidProtobufCodec.ProtoWriter().apply {
            writeStringField(1, "v-1")
            writeBytesField(4, bodylessState)
        }.toByteArray()
        val list = LucidProtobufCodec.ProtoWriter().apply { writeBytesField(1, listEntry) }.toByteArray()
        val alone = LucidProtobufCodec.decodeGetUserVehiclesResponse(list).single()
        assertFalse(alone.hasBodyReading)
        assertEquals(LockState.UNKNOWN, alone.lockState)
        val merged = LucidProtobufCodec.decodeGetUserVehiclesResponse(list) { known }.single()
        assertFalse(merged.hasBodyReading)
        assertEquals(LockState.LOCKED, merged.lockState)
    }

    @Test
    fun aWindowReportedOpen_isNeverShownClosed_whateverTheSummaryFieldSays() {
        val known = LucidProtobufCodec.decodeGetUserVehiclesResponse(
            LucidProtobufCodec.buildGetUserVehiclesResponseBytesForTest(
                vehicleId = "v-1", vin = "50EA1GBA7RA000001", nickname = "GT", modelCode = 1, powerCode = 9, lockCode = 2
            )
        ).single()

        /** Decodes a report whose all-windows summary (body field 14) is [summary], with these positions. */
        fun windows(summary: Int, vararg positions: Int): GravityVehicleSnapshot {
            val body = LucidProtobufCodec.ProtoWriter().apply {
                writeIntField(1, 2)
                writeIntField(14, summary)
                if (positions.isNotEmpty()) {
                    writeBytesField(
                        16,
                        LucidProtobufCodec.ProtoWriter().apply {
                            positions.forEachIndexed { index, code -> writeIntField(index + 1, code) }
                        }.toByteArray()
                    )
                }
            }.toByteArray()
            val state = LucidProtobufCodec.ProtoWriter().apply {
                writeIntField(2, 9)
                writeBytesField(4, body)
                writeVarintField(5, 1792113060000L)
            }.toByteArray()
            val reply = LucidProtobufCodec.ProtoWriter().apply {
                writeStringField(1, "v-1")
                writeBytesField(2, state)
            }.toByteArray()
            return LucidProtobufCodec.decodeGetVehicleStateResponse(reply, known)
        }

        val closed = com.droid.lucidgravitywatch.model.WindowState.CLOSED
        val partial = com.droid.lucidgravitywatch.model.WindowState.PARTIAL
        val open = com.droid.lucidgravitywatch.model.WindowState.OPEN

        // The summary says "closed" (3) and every window agrees, or no window is reported.
        assertEquals(closed, windows(3, 1, 1, 1, 1).windowState)
        assertEquals(closed, windows(3).windowState)

        // The summary says "closed" but one window is vented (12), fully open (5), part open (4)
        // or stopped on an obstruction (7): the window is believed.
        for (code in listOf(12, 5, 4, 7, 10, 11, 14)) {
            val oneOpen = windows(3, 1, 1, code, 1)
            assertEquals("position $code", partial, oneOpen.windowState)
            assertTrue("position $code", oneOpen.windowsOpen)
        }
        assertEquals(open, windows(3, 5, 5, 5, 5).windowState)
    }

    @Test
    fun vehicleLists_keepTheFirstSixtyFourCars_ofAReplyThatNamesMore() {
        fun listOfOne(n: Int) = LucidProtobufCodec.buildGetUserVehiclesResponseBytesForTest(
            vehicleId = "veh-$n",
            vin = "50EA1GBA7RA000001",
            nickname = "Car $n"
        )
        // A repeated field is its entries one after the other: 70 lists of one car are one list of 70.
        val seventy = (1..70).fold(ByteArray(0)) { all, n -> all + listOfOne(n) }

        val listed = LucidProtobufCodec.decodeGetUserVehiclesResponse(seventy)

        assertEquals(LucidProtobufCodec.MAX_VEHICLES, listed.size)
        assertEquals((1..64).map { "veh-$it" }, listed.map { it.vehicleId })
        // A list of exactly 64 is complete.
        val sixtyFour = (1..64).fold(ByteArray(0)) { all, n -> all + listOfOne(n) }
        assertEquals(64, LucidProtobufCodec.decodeGetUserVehiclesResponse(sixtyFour).size)

        val login = LucidProtobufCodec.buildLoginResponseBytesForTest(
            uid = "uid-1",
            idToken = "token",
            refreshToken = "refresh",
            gigyaJwt = "jwt",
            expiryTimeSec = 0,
            email = "owner@lucidmotors.com",
            firstName = "A",
            lastName = "B",
            vehicleId = "veh-1",
            vin = "50EA1GBA7RA000001",
            nickname = "Car 1"
        )
        val moreCars = (2..70).fold(ByteArray(0)) { all, n ->
            val car = LucidProtobufCodec.parseRawFields(listOfOne(n)).bytesList.getValue(1).single()
            all + LucidProtobufCodec.ProtoWriter().apply { writeBytesField(4, car) }.toByteArray()
        }

        val signedIn = LucidProtobufCodec.decodeLoginResponse(login + moreCars, LucidRegion.US)

        assertEquals("token", signedIn.session.idToken)
        assertEquals((1..64).map { "veh-$it" }, signedIn.vehicles.map { it.vehicleId })
    }

    @Test
    fun chassisTirePressures_decodeBothDoubleAndFloat_ignoreInvalid_andCarryOverWhenChassisMissing() {
        val base = LucidProtobufCodec.decodeGetUserVehiclesResponse(
            LucidProtobufCodec.buildGetUserVehiclesResponseBytesForTest(
                vehicleId = "v-1", vin = "50EA1GBA7RA000001", nickname = "GT", modelCode = 2, powerCode = 9, lockCode = 2
            )
        ).single()

        fun decodeWithChassis(chassisBytes: ByteArray?): GravityVehicleSnapshot {
            val state = LucidProtobufCodec.ProtoWriter().apply {
                writeIntField(2, 9)
                writeVarintField(5, 1792113060000L)
                if (chassisBytes != null) writeBytesField(6, chassisBytes)
            }.toByteArray()
            val reply = LucidProtobufCodec.ProtoWriter().apply {
                writeStringField(1, "v-1")
                writeBytesField(2, state)
            }.toByteArray()
            return LucidProtobufCodec.decodeGetVehicleStateResponse(reply, base)
        }

        // Proto double (fixed64) readings, plus 0.0 and out-of-range placeholder
        val doubleChassis = LucidProtobufCodec.ProtoWriter().apply {
            writeDoubleField(1, 1500.0)
            writeDoubleField(2, 3.45)
            writeDoubleField(3, 3.52)
            writeDoubleField(5, 255.0) // invalid placeholder
        }.toByteArray()
        val fromDouble = decodeWithChassis(doubleChassis)
        assertEquals(3.45, fromDouble.frontLeftTirePressureBar, 0.001)
        assertEquals(3.52, fromDouble.frontRightTirePressureBar, 0.001)
        assertTrue(fromDouble.rearLeftTirePressureBar.isNaN())
        assertTrue(fromDouble.rearRightTirePressureBar.isNaN())

        // Proto float (fixed32) readings
        val floatChassis = LucidProtobufCodec.ProtoWriter().apply {
            writeDoubleField(1, 1500.0)
            writeFloatField(2, 3.40f)
            writeFloatField(3, 3.42f)
            writeFloatField(4, 3.50f)
            writeFloatField(5, 3.55f)
        }.toByteArray()
        val fromFloat = decodeWithChassis(floatChassis)
        assertEquals(3.40, fromFloat.frontLeftTirePressureBar, 0.001)
        assertEquals(3.42, fromFloat.frontRightTirePressureBar, 0.001)
        assertEquals(3.50, fromFloat.rearLeftTirePressureBar, 0.001)
        assertEquals(3.55, fromFloat.rearRightTirePressureBar, 0.001)

        // Missing ChassisState section preserves previous readings
        val partialState = LucidProtobufCodec.ProtoWriter().apply {
            writeIntField(2, 9)
            writeVarintField(5, 1792113090000L)
        }.toByteArray()
        val partialReply = LucidProtobufCodec.ProtoWriter().apply {
            writeStringField(1, "v-1")
            writeBytesField(2, partialState)
        }.toByteArray()
        val carried = LucidProtobufCodec.decodeGetVehicleStateResponse(partialReply, fromFloat)
        assertEquals(3.40, carried.frontLeftTirePressureBar, 0.001)
        assertEquals(3.55, carried.rearRightTirePressureBar, 0.001)
    }

    @Test
    fun seatRequest_writesNoFieldsForASeatThatIsNotSet() {
        fun request(
            driverHeat: SeatClimateMode? = null,
            driverVent: SeatClimateMode? = null,
            passengerHeat: SeatClimateMode? = null,
            rearHeat: SeatClimateMode? = null,
            passengerVent: SeatClimateMode? = null
        ) = LucidProtobufCodec.encodeSeatClimateControlRequest(
            vehicleId = "veh-air",
            driverHeat = driverHeat,
            driverVent = driverVent,
            passengerHeat = passengerHeat,
            rearHeat = rearHeat,
            passengerVent = passengerVent
        )

        // The passenger's seat heat alone: the vehicle id and fields 8-11, byte for byte.
        val passengerOnly = request(passengerHeat = SeatClimateMode.HIGH)
        val expected = LucidProtobufCodec.ProtoWriter().apply {
            writeStringField(1, "veh-air")
            for (field in 8..11) writeIntField(field, 5)
        }.toByteArray()
        assertArrayEquals(expected, passengerOnly)

        fun varintFields(bytes: ByteArray) = LucidProtobufCodec.parseRawFields(bytes).varints.keys
        assertEquals(setOf(8, 9, 10, 11), varintFields(passengerOnly))
        assertEquals(setOf(2, 3, 4, 5), varintFields(request(driverHeat = SeatClimateMode.LOW)))
        assertEquals(setOf(6, 7), varintFields(request(driverVent = SeatClimateMode.MEDIUM)))
        assertEquals(setOf(12, 13), varintFields(request(passengerVent = SeatClimateMode.HIGH)))
        assertEquals(setOf(14, 15, 16), varintFields(request(rearHeat = SeatClimateMode.HIGH)))

        // "Off" is a level, and is written: it is "not set" (null) that leaves the seat alone.
        val driverOff = LucidProtobufCodec.parseRawFields(request(driverHeat = SeatClimateMode.OFF))
        assertEquals(setOf(2, 3, 4, 5), driverOff.varints.keys)
        assertEquals(listOf(2L, 2L, 2L, 2L), (2..5).map { driverOff.getVarint(it) })

        // Every request names the car.
        for (bytes in listOf(passengerOnly, request(driverHeat = SeatClimateMode.OFF), request(rearHeat = SeatClimateMode.LOW))) {
            assertEquals("veh-air", LucidProtobufCodec.parseRawFields(bytes).getString(1))
        }
    }

    @Test
    fun vehicleLists_leaveOutACarWithoutAnId() {
        fun entry(id: String, name: String) = LucidProtobufCodec.buildGetUserVehiclesResponseBytesForTest(
            vehicleId = id,
            vin = "50EA1GBA7RA000001",
            nickname = name
        )
        // A request for a car with an empty id carries no id at all: this is why it is left out.
        assertEquals(0, LucidProtobufCodec.encodeHonkHornRequest("").size)
        assertEquals(0, LucidProtobufCodec.encodeWakeupVehicleRequest("").size)

        // No id, a blank id, and a real one, in one list.
        val listed = LucidProtobufCodec.decodeGetUserVehiclesResponse(
            entry("", "No id") + entry("  ", "Blank id") + entry("veh-1", "Car 1")
        )
        assertEquals(listOf("veh-1"), listed.map { it.vehicleId })
        assertEquals("Car 1", listed.single().nickname)
        // Alone on the account, it is no car at all.
        assertTrue(LucidProtobufCodec.decodeGetUserVehiclesResponse(entry("", "No id")).isEmpty())

        // The list that comes with the sign-in is read the same way.
        fun login(id: String) = LucidProtobufCodec.buildLoginResponseBytesForTest(
            uid = "uid-1",
            idToken = "token",
            refreshToken = "refresh",
            gigyaJwt = "jwt",
            expiryTimeSec = 0,
            email = "owner@lucidmotors.com",
            firstName = "A",
            lastName = "B",
            vehicleId = id,
            vin = "50EA1GBA7RA000001",
            nickname = "Car"
        )
        val noId = LucidProtobufCodec.decodeLoginResponse(login(""), LucidRegion.US)
        assertEquals("token", noId.session.idToken)
        assertTrue(noId.vehicles.isEmpty())
        assertTrue(LucidProtobufCodec.decodeLoginResponse(login(" "), LucidRegion.US).vehicles.isEmpty())
        assertEquals(
            listOf("veh-1"),
            LucidProtobufCodec.decodeLoginResponse(login("veh-1"), LucidRegion.US).vehicles.map { it.vehicleId }
        )
    }

    @Test
    fun batteryHealthLevel_decodesValidRange_rejectsOutOfBounds_andCarriesOverWhenBatteryMissing() {
        val base = LucidProtobufCodec.decodeGetUserVehiclesResponse(
            LucidProtobufCodec.buildGetUserVehiclesResponseBytesForTest(
                vehicleId = "v-1", vin = "50EA1GBA7RA000001", nickname = "GT", modelCode = 2, powerCode = 9, lockCode = 2
            )
        ).single()

        fun decodeWithBattery(batteryBytes: ByteArray?, previous: GravityVehicleSnapshot = base): GravityVehicleSnapshot {
            val state = LucidProtobufCodec.ProtoWriter().apply {
                writeIntField(2, 9)
                writeVarintField(5, 1792113060000L)
                if (batteryBytes != null) writeBytesField(1, batteryBytes)
            }.toByteArray()
            val reply = LucidProtobufCodec.ProtoWriter().apply {
                writeStringField(1, "v-1")
                writeBytesField(2, state)
            }.toByteArray()
            return LucidProtobufCodec.decodeGetVehicleStateResponse(reply, previous)
        }

        fun batteryWithDoubleHealth(health: Double?) = LucidProtobufCodec.ProtoWriter().apply {
            writeDoubleField(2, 80.0)
            if (health != null) writeDoubleField(11, health)
        }.toByteArray()

        // Valid readings (double & float, including boundaries 20% and 110%)
        assertEquals(95.2, decodeWithBattery(batteryWithDoubleHealth(95.2)).batteryHealthPercent, 0.001)
        assertEquals(20.0, decodeWithBattery(batteryWithDoubleHealth(20.0)).batteryHealthPercent, 0.001)
        assertEquals(110.0, decodeWithBattery(batteryWithDoubleHealth(110.0)).batteryHealthPercent, 0.001)

        val floatBattery = LucidProtobufCodec.ProtoWriter().apply {
            writeDoubleField(2, 80.0)
            writeFloatField(11, 97.6f)
        }.toByteArray()
        val fromFloat = decodeWithBattery(floatBattery)
        assertEquals(97.6, fromFloat.batteryHealthPercent, 0.01)

        // Missing, < 20%, and > 110% become NaN
        assertTrue(decodeWithBattery(batteryWithDoubleHealth(null)).batteryHealthPercent.isNaN())
        assertTrue(decodeWithBattery(batteryWithDoubleHealth(19.9)).batteryHealthPercent.isNaN())
        assertTrue(decodeWithBattery(batteryWithDoubleHealth(110.1)).batteryHealthPercent.isNaN())
        assertTrue(decodeWithBattery(batteryWithDoubleHealth(255.0)).batteryHealthPercent.isNaN())

        // Missing BatteryState carries forward the previous health reading
        val carried = decodeWithBattery(null, previous = fromFloat)
        assertEquals(97.6, carried.batteryHealthPercent, 0.01)
    }
}
