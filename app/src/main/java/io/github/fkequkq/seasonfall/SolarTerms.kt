package io.github.fkequkq.seasonfall

import java.time.LocalDate
import kotlin.math.sin

/**
 * Seasons of the Chinese calendar. They begin with the solar terms 立春, 立夏, 立秋 and 立冬, when the sun reaches
 * the ecliptic longitudes 315°, 45°, 135° and 225°. The day is the one in Chinese time, as in printed calendars.
 */
object SolarTerms {
    private fun rad(d: Double) = Math.toRadians(d)

    /** Apparent longitude of the sun at the end of [day] in China, exact to about 0.01° or a quarter of an hour. */
    private fun sun(day: LocalDate): Double {
        // Midnight in China is 16:00 UTC; about 70 s lie between clock time and the uniform time of the formula.
        val t = (day.toEpochDay() + 2440587.5 + 16 / 24.0 + 70 / 86400.0 - 2451545) / 36525
        val m = rad(357.52911 + 35999.05029 * t - 0.0001537 * t * t)
        val mean = 280.46646 + 36000.76983 * t + 0.0003032 * t * t
        val centre = (1.914602 - 0.004817 * t) * sin(m) + (0.019993 - 0.000101 * t) * sin(2 * m) + 0.000289 * sin(3 * m)
        val l = mean + centre - 0.00569 - 0.00478 * sin(rad(125.04 - 1934.136 * t))
        return ((l % 360) + 360) % 360
    }

    /** The day on which a season begins already belongs to it. */
    fun season(day: LocalDate): Season = when (sun(day)) {
        in 45.0..<135.0 -> Season.SUMMER
        in 135.0..<225.0 -> Season.AUTUMN
        in 225.0..<315.0 -> Season.WINTER
        else -> Season.SPRING
    }

    /** First day of the season after the one of [day]. */
    fun nextChange(day: LocalDate): LocalDate {
        val now = season(day)
        var d = day.plusDays(1)
        while (season(d) == now) d = d.plusDays(1)
        return d
    }
}
