package com.ljyh.mei.ui.screen.lockscreen

import java.time.DayOfWeek
import java.time.LocalDateTime
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Test

class LockScreenDateFormatterTest {

    @Test
    fun formatsChineseLunarYearAndDateLikeAppleMusic() {
        // 2025-06-10 is 乙巳年五月十五 (cycle year 42, month index 4, day 15)
        assertEquals(
            "乙巳年五月十五",
            formatChineseLunarPart(cycleYear = 42, monthZeroBased = 4, dayOfMonth = 15, isLeapMonth = false),
        )
        // Leap month formatting
        assertEquals(
            "乙巳年闰六月初一",
            formatChineseLunarPart(cycleYear = 42, monthZeroBased = 5, dayOfMonth = 1, isLeapMonth = true),
        )
        // 2026-12-31 is 丙午年十一月廿三 (cycle year 43, month index 10, day 23)
        assertEquals(
            "丙午年十一月廿三",
            formatChineseLunarPart(cycleYear = 43, monthZeroBased = 10, dayOfMonth = 23, isLeapMonth = false),
        )
        // Cycle wrap boundary: year 1 = 甲子年, year 60 = 癸亥年
        assertEquals(
            "甲子年正月初十",
            formatChineseLunarPart(cycleYear = 1, monthZeroBased = 0, dayOfMonth = 10, isLeapMonth = false),
        )
        assertEquals(
            "癸亥年腊月三十",
            formatChineseLunarPart(cycleYear = 60, monthZeroBased = 11, dayOfMonth = 30, isLeapMonth = false),
        )
    }

    @Test
    fun formatsShortChineseWeekdaysAndFallbackNonChineseYear() {
        assertEquals("周二", formatChineseWeekdayShort(DayOfWeek.TUESDAY))
        assertEquals("周四", formatChineseWeekdayShort(DayOfWeek.THURSDAY))
        assertEquals("周日", formatChineseWeekdayShort(DayOfWeek.SUNDAY))

        val date = LocalDateTime.of(2026, 12, 31, 16, 50)
        assertEquals("Dec 31, Thu · 2026", formatLockScreenDateHeader(date, Locale.US))
    }
}
