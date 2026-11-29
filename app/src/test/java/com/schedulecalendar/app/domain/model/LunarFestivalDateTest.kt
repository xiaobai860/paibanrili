// app/src/test/java/com/schedulecalendar/app/domain/model/LunarFestivalDateTest.kt
package com.schedulecalendar.app.domain.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 农历节日「当年公历日」的推算守护（`LunarCalendar.lunarDateInSolarYear`）。
 *
 * ## 背景
 * 删除 `HolidayData` 的未来预估数据后，`getHolidayDatesForYear` 里春节/端午/中秋的
 * **代表日**改由 tyme4j 农历推算（原先是硬编码 2024-2030 的 when 分支，2031 年起就查不到）。
 * 农历节日当天是**历法确定值**（与「放假/调休安排」这种行政决定不同）⇒ 可以无限推算。
 *
 * 守护两点：
 * 1. 推算结果与历史硬编码值一致（回归）；
 * 2. **任意年份**推算都落在目标公历年内，且反查农历确实是该农历日（防「跨年跑偏」）。
 */
class LunarFestivalDateTest {

    private fun assertFestivalDate(
        solarYear: Int,
        lunarMonth: Int,
        lunarDay: Int,
        expected: String
    ) {
        val d = LunarCalendar.lunarDateInSolarYear(solarYear, lunarMonth, lunarDay)
        assertNotNull("$solarYear 年农历${lunarMonth}月${lunarDay}日 推算失败", d)
        assertEquals(
            "$solarYear 年农历${lunarMonth}月${lunarDay}日的公历日",
            expected,
            "%04d-%02d-%02d".format(d!!.year, d.month, d.day)
        )
    }

    /** 春节 = 正月初一（含 2028 起的年份，这些原先靠硬编码） */
    @Test
    fun springFestival_isCorrect() {
        assertFestivalDate(2024, 1, 1, "2024-02-10")
        assertFestivalDate(2025, 1, 1, "2025-01-29")
        assertFestivalDate(2026, 1, 1, "2026-02-17")
        assertFestivalDate(2027, 1, 1, "2027-02-06")
        assertFestivalDate(2028, 1, 1, "2028-01-26")
        assertFestivalDate(2029, 1, 1, "2029-02-13")
        assertFestivalDate(2030, 1, 1, "2030-02-03")
    }

    /** 端午节 = 五月初五 */
    @Test
    fun dragonBoatFestival_isCorrect() {
        assertFestivalDate(2024, 5, 5, "2024-06-10")
        assertFestivalDate(2025, 5, 5, "2025-05-31")
        assertFestivalDate(2026, 5, 5, "2026-06-19")
        assertFestivalDate(2027, 5, 5, "2027-06-09")
        assertFestivalDate(2028, 5, 5, "2028-05-28")
        // ⚠️ 2029 是预估年份（官方公告未发布），原硬编码 06-07 是拍的，农历推算为 06-16
        assertFestivalDate(2029, 5, 5, "2029-06-16")
        // ⚠️ 2030 同为预估年份，原硬编码 06-06 是拍的，农历推算为 06-05
        assertFestivalDate(2030, 5, 5, "2030-06-05")
    }

    /** 中秋节 = 八月十五（口径：**农历当天**，不是官方放假首日） */
    @Test
    fun midAutumnFestival_isCorrect() {
        // ⚠️ 2024 年官方中秋假期是 9/15~9/17（首日 9/15），而**农历八月十五当天是 9/17**
        //    —— 原硬编码写的是 9/15（把放假首日当成了节日当天），此处由农历推算纠正。
        assertFestivalDate(2024, 8, 15, "2024-09-17")
        assertFestivalDate(2025, 8, 15, "2025-10-06")
        assertFestivalDate(2026, 8, 15, "2026-09-25")
        assertFestivalDate(2027, 8, 15, "2027-09-15")
        assertFestivalDate(2028, 8, 15, "2028-10-03")
        // ⚠️ 2029 是预估年份（官方公告未发布），原硬编码 09-06 是拍的，农历推算为 09-22
        assertFestivalDate(2029, 8, 15, "2029-09-22")
        // ⚠️ 2030 同为预估年份，原硬编码 09-20 是拍的，农历推算为 09-12
        assertFestivalDate(2030, 8, 15, "2030-09-12")
    }

    /**
     * 任意年份推算都必须**落在目标公历年内**，且反查农历确实是该农历日。
     *
     * 春节正月初一常落在公历 1 月（此时农历年 = 公历年 - 1），最容易被「多算/少算一年」，
     * 这里逐年覆盖到 2050 年做兜底。
     */
    @Test
    fun festivalsAlwaysFallInRequestedSolarYear_andMatchLunar() {
        val cases = listOf(
            Triple(1, 1, "春节"),
            Triple(5, 5, "端午"),
            Triple(8, 15, "中秋")
        )
        for (year in 2024..2050) {
            for ((lm, ld, name) in cases) {
                val d = LunarCalendar.lunarDateInSolarYear(year, lm, ld)
                assertNotNull("$year 年$name 推算失败", d)
                assertEquals("$year 年$name 应落在 $year 年内", year, d!!.year)
                val lunar = LunarCalendar.solarToLunar(d.year, d.month, d.day)
                assertEquals("$year 年$name 反查农历月", lm, lunar.lunarMonth)
                assertEquals("$year 年$name 反查农历日", ld, lunar.lunarDay)
                assertTrue("$year 年$name 不应落在闰月", !lunar.isLeap)
            }
        }
    }
}
