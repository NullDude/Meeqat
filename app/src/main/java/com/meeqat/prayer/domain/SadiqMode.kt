package com.meeqat.prayer.domain

/**
 * How الفجر الصادق is obtained.
 *
 * The owner settled this on 7 Dec 2026, overriding his earlier instruction that the 36-value table must never change:
 * الفجر الصادق comes from the 16.3-degree twilight angle below the horizon, exactly the way v31 works it out, and
 * الفجر itself stays on the 19.5-degree angle. The deduction table is no longer part of the calculation;
 * [FajrSchedule] stays in the tree only as a fallback for a latitude where the angle yields no time at all.
 */
object SadiqMode {
    /** Degrees below the horizon. Negative, like the value v31 stores. */
    const val DEFAULT_ANGLE_BELOW_HORIZON = -16.3

    @Volatile
    var angleBelowHorizon: Double? = DEFAULT_ANGLE_BELOW_HORIZON
}
