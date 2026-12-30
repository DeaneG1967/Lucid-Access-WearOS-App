package com.droid.lucidgravitywatch.util

import java.util.Locale

/** The units to show until the user picks, from the watch's region. */
object UnitDefaults {
    private val FAHRENHEIT_REGIONS = setOf("US", "BS", "BZ", "KY", "PW", "LR", "FM", "MH")
    private val MILES_REGIONS = setOf("US", "GB", "LR", "MM")

    fun usesFahrenheit(locale: Locale = Locale.getDefault()): Boolean =
        locale.country.uppercase(Locale.ROOT) in FAHRENHEIT_REGIONS

    fun usesMiles(locale: Locale = Locale.getDefault()): Boolean =
        locale.country.uppercase(Locale.ROOT) in MILES_REGIONS

    fun usesPsi(locale: Locale = Locale.getDefault()): Boolean =
        usesMiles(locale)

    const val KM_TO_MILES = 0.621371
    const val BAR_TO_PSI = 14.503773773
}
