package io.github.fkequkq.seasonfall

import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Test

class SeasonTest {
    /** Day of the month of each term from 2020 to 2060, taken from an independent calendar library. */
    @Test fun seasonsBeginWithTheSolarTerms() {
        check(2, Season.SPRING, Season.WINTER, "43444344434443444344434443444334433443344")
        check(5, Season.SUMMER, Season.SPRING, "55565556555655555555555555555555555555555")
        check(8, Season.AUTUMN, Season.SUMMER, "77787778777877777777777777777777777777777")
        check(11, Season.WINTER, Season.AUTUMN, "77787777777777777777777777777777777777776")
    }

    private fun check(month: Int, season: Season, before: Season, days: String) = days.forEachIndexed { i, c ->
        val d = LocalDate.of(2020 + i, month, c.digitToInt())
        assertEquals("$d", season, SolarTerms.season(d))
        assertEquals("before $d", before, SolarTerms.season(d.minusDays(1)))
    }

    @Test fun theNextChangeIsAnnounced() {
        assertEquals(LocalDate.of(2027, 2, 4), SolarTerms.nextChange(LocalDate.of(2026, 12, 25)))
        assertEquals(LocalDate.of(2027, 5, 6), SolarTerms.nextChange(LocalDate.of(2027, 2, 4)))
    }
}
