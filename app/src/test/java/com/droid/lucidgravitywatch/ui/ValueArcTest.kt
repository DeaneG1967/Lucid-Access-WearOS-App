package com.droid.lucidgravitywatch.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class ValueArcTest {

    @Test
    fun arcFraction_isTheShareOfTheRange() {
        assertEquals(0f, arcFraction(10.0, 10.0, 80.0), 0f)
        assertEquals(0.5f, arcFraction(45.0, 10.0, 80.0), 0.0001f)
        assertEquals(1f, arcFraction(80.0, 10.0, 80.0), 0f)
    }

    @Test
    fun arcFraction_ofARangeWithOneValue_isAFullArc_notADivisionByZero() {
        // A charger that offers exactly the lowest rate the watch shows: 10 A to 10 A.
        assertEquals(1f, arcFraction(10.0, 10.0, 10.0), 0f)
    }
}
