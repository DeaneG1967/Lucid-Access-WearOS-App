package com.droid.lucidgravitywatch.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ChargeAndDoorStateTest {

    @Test
    fun everyChargeStateWithACableIn_isReadAsPluggedIn() {
        // The states Lucid defines beyond the ones this app handled at first: faults and V2X stages.
        for (code in listOf(11, 12, 15, 16, 18, 20, 21, 22, 23, 26, 27, 28, 29)) {
            val state = ChargeState.fromProto(code)
            assertEquals("state $code has its own entry", code, state.protoValue)
            assertTrue("state $code is plugged in", state.isCablePluggedIn)
        }
        // A code newer than this app is still a cable in the port, not "unplugged".
        assertEquals(ChargeState.UNRECOGNISED, ChargeState.fromProto(99))
        assertTrue(ChargeState.fromProto(99).isCablePluggedIn)

        assertFalse(ChargeState.fromProto(0).isCablePluggedIn)
        assertFalse(ChargeState.fromProto(1).isCablePluggedIn)
        assertEquals(ChargeState.UNKNOWN, ChargeState.fromProto(-3))
    }

    @Test
    fun faultsAreFaults_andPreparingToDischargeIsV2x() {
        assertTrue(ChargeState.EVSE_MALFUNCTION.isFault)
        assertTrue(ChargeState.CABLE_LOCK_FAULT.isFault)
        assertTrue(ChargeState.CHARGING_END_ERROR.isFault)
        assertFalse(ChargeState.CHARGING.isFault)
        assertFalse(ChargeState.CHARGING_END_OK.isFault)
        assertTrue(ChargeState.PREPARING_DISCHARGE.isV2xMode)
    }

    @Test
    fun onlyClosedConfirmsAClose_andAFailedCloseCountsAsOpen() {
        assertTrue(DoorState.CLOSED.confirms(open = false))
        assertFalse(DoorState.CLOSE_ERROR.confirms(open = false))
        assertFalse(DoorState.UNKNOWN.confirms(open = false))
        assertFalse(DoorState.AJAR.confirms(open = false))

        assertTrue(DoorState.OPEN.confirms(open = true))
        assertTrue(DoorState.AJAR.confirms(open = true))
        assertFalse(DoorState.CLOSE_ERROR.confirms(open = true))
        assertFalse(DoorState.UNKNOWN.confirms(open = true))

        // Shown as open, so the screen offers "close" again instead of calling it shut.
        assertTrue(DoorState.CLOSE_ERROR.isOpen)
        assertFalse(DoorState.UNKNOWN.isOpen)
    }
}
