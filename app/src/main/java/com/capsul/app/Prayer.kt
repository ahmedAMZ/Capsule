package com.capsul.app

import android.content.SharedPreferences
import kotlin.math.*

/** Offline prayer times. */
object Prayer {
    val names = intArrayOf(R.string.s_fajr, R.string.s_dhuhr, R.string.s_asr,
        R.string.s_maghrib, R.string.s_isha)

    // Fajr angle and Isha angle per method; Umm al-Qura's Isha is 90 minutes after Maghrib
    val methods = listOf(19.5 to 17.5, 18.5 to 0.0, 18.0 to 17.0, 18.0 to 18.0, 15.0 to 15.0)

    private fun rad(d: Double) = Math.toRadians(d)

    // The five times of one UTC day, as epoch milliseconds
    fun day(epochDay: Long, prefs: SharedPreferences): List<Pair<Int, Long>> {
        val lat = prefs.getFloat("lat", 0f).toDouble()
        val lon = prefs.getFloat("lon", 0f).toDouble()
        val (fajr, isha) = methods[prefs.getInt("prayerMethod", 0)]
        val d = (epochDay - 10957).toDouble()
        val g = rad(357.529 + 0.98560028 * d)
        val q = (280.459 + 0.98564736 * d).mod(360.0)
        val l = rad(q + 1.915 * sin(g) + 0.020 * sin(2 * g))
        val e = rad(23.439 - 0.00000036 * d)
        val ra = Math.toDegrees(atan2(cos(e) * sin(l), cos(l))) / 15
        val equation = (q / 15 - ra + 12).mod(24.0) - 12
        val decl = asin(sin(e) * sin(l))
        val noon = 12 - lon / 15 - equation
        // Hours between noon and the sun reaching this altitude
        fun span(alt: Double) = Math.toDegrees(acos(
            (sin(alt) - sin(rad(lat)) * sin(decl)) / (cos(rad(lat)) * cos(decl)))) / 15
        val asr = atan(1 / (prefs.getInt("prayerAsr", 1) + tan(abs(rad(lat) - decl))))
        return listOf(noon - span(rad(-fajr)), noon, noon + span(asr),
            noon + span(rad(-0.833)), if (isha > 0) noon + span(rad(-isha)) else noon + span(rad(-0.833)) + 1.5)
            .mapIndexed { i, hours -> i to hours }
            .filter { it.second.isFinite() }
            .map {
                names[it.first] to epochDay * 86_400_000L + (it.second * 3_600_000).toLong() +
                    prefs.getInt("adj${it.first}", 0) * 60_000L
            }
    }

    /** The first prayer after now: its name and time. */
    fun next(now: Long, prefs: SharedPreferences): Pair<Int, Long>? {
        val today = Math.floorDiv(now, 86_400_000L)
        return (-1L..1L).flatMap { day(today + it, prefs) }.firstOrNull { it.second > now }
    }
}
