// app/src/test/java/com/schedulecalendar/app/domain/model/HolidayDataTest.kt
package com.schedulecalendar.app.domain.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.Year

/**
 * 法定节假日数据守护测试。
 *
 * 背景：项目的法定节假日 / 调休补班数据是**纯手工维护**的硬编码表（`HolidayData`），
 * 没有第三方库兜底；而 `CalcUtils.autoSalaryMode` 依赖它判定「工作日 / 周末 / 节假日」，
 * 直接决定工时归类与薪资。数据一旦过期或写错，会静默算错工资，因此用测试兜住。
 *
 * 覆盖两个问题域：
 *  1. **覆盖年份过期**：`MAX_COVERED_YEAR` 未随年份推进而上调（会随时间自然失败，起提醒作用）；
 *  2. **数据自相矛盾**：同一日期既放假又补班、补班日落在工作日、某年假期数量异常偏少。
 *
 * 维护方式：每年国务院办公厅公告（通常前一年 11 月发布）后更新 `HolidayData` 三张表
 * （`holidays` / `transferWorkdays` / `holidayNames`）并上调 `MAX_COVERED_YEAR`，然后跑：
 * `gradlew testDebugUnitTest`
 */
class HolidayDataTest {

    /** 官方已核验年份（2024–2027 逐条对照国办发明电公告），预估年份不在此列 */
    private val officiallyVerifiedYears = 2024..2027

    private fun dateOf(year: Int, dayOfYear: Int): String {
        val d = LocalDate.ofYearDay(year, dayOfYear)
        return "%04d-%02d-%02d".format(d.year, d.monthValue, d.dayOfMonth)
    }

    /**
     * #1 核心断言：数据覆盖必须至少比当前年份多一年，留出「公告发布 → 更新数据」的窗口。
     * 该断言会随时间自然失败，正是提醒「该更新节假日数据了」。
     */
    @Test
    fun coverage_isAtLeastNextYear() {
        val need = LocalDate.now().year + 1
        assertTrue(
            "节假日数据仅覆盖到 ${HolidayData.MAX_COVERED_YEAR} 年，至少需覆盖到 $need 年。" +
                "请对照国务院公告更新 HolidayData 的 holidays/transferWorkdays/holidayNames，" +
                "并上调 HolidayData.MAX_COVERED_YEAR。",
            HolidayData.MAX_COVERED_YEAR >= need
        )
    }

    /** 覆盖范围内每一年都应有足量法定节假日（全国法定+调休全年约 24~30 天） */
    @Test
    fun eachCoveredYear_hasEnoughHolidays() {
        for (year in HolidayData.MIN_COVERED_YEAR..HolidayData.MAX_COVERED_YEAR) {
            val count = (1..Year.of(year).length()).count { HolidayData.isLegalHoliday(dateOf(year, it)) }
            assertTrue("$year 年法定节假日仅 $count 天，数据疑似缺失或不完整", count >= 15)
        }
    }

    /** 放假日与补班日不得重叠 */
    @Test
    fun holidayAndMakeupDay_neverOverlap() {
        var d = LocalDate.of(HolidayData.MIN_COVERED_YEAR, 1, 1)
        val end = LocalDate.of(HolidayData.MAX_COVERED_YEAR, 12, 31)
        while (!d.isAfter(end)) {
            val s = "%04d-%02d-%02d".format(d.year, d.monthValue, d.dayOfMonth)
            assertFalse(
                "$s 同时被标记为「法定节假日」和「调休补班日」，二者不可能同时成立",
                HolidayData.isLegalHoliday(s) && HolidayData.isMakeupDay(s)
            )
            d = d.plusDays(1)
        }
    }

    /** 补班日必须落在周末（官方只会在周末安排补班）——仅对已官方核验的年份强制 */
    @Test
    fun makeupDays_areAlwaysWeekend_forVerifiedYears() {
        for (year in officiallyVerifiedYears) {
            for (dayOfYear in 1..Year.of(year).length()) {
                val s = dateOf(year, dayOfYear)
                if (!HolidayData.isMakeupDay(s)) continue
                val dow = LocalDate.ofYearDay(year, dayOfYear).dayOfWeek.value // 6=周六 7=周日
                assertTrue("$s 被标记为补班日，但它不是周末（实际 dow=$dow）", dow == 6 || dow == 7)
            }
        }
    }

    /**
     * #2 兜底行为：超出覆盖范围时退化为「仅按周末判断」。
     * 即：绝不判为 HOLIDAY；周末仍判 WEEKEND；工作日判 NORMAL。
     */
    @Test
    fun outOfCoverage_degeneratesToWeekendOnly() {
        // 2035 年国庆：形态上是法定节假日，但数据表覆盖不到 → 不得判为 HOLIDAY
        val beyondNationalDay = "2035-10-01"
        assertFalse(HolidayData.isWithinCoverage(beyondNationalDay))
        assertTrue(
            "超出覆盖范围不应判为 HOLIDAY（应退化为按周末判断）",
            CalcUtils.autoSalaryMode(beyondNationalDay) != SalaryMode.HOLIDAY
        )

        // 动态取一个覆盖范围外的周末，断言按 WEEKEND 处理（而不是被当成普通工作日）
        var weekend = LocalDate.of(2035, 6, 1)
        while (weekend.dayOfWeek.value < 6) weekend = weekend.plusDays(1)
        val weekendStr = "%04d-%02d-%02d".format(weekend.year, weekend.monthValue, weekend.dayOfMonth)
        assertFalse(HolidayData.isWithinCoverage(weekendStr))
        assertEquals(SalaryMode.WEEKEND, CalcUtils.autoSalaryMode(weekendStr))
    }

    /** 回归：2026 年逐条对照《国务院办公厅关于2026年部分节假日安排的通知》（国办发明电〔2025〕7号） */
    @Test
    fun year2026_matchesOfficialNotice() {
        // 元旦：1/1 ~ 1/3 放假；1/4（周日）上班
        assertTrue(HolidayData.isLegalHoliday("2026-01-01"))
        assertTrue(HolidayData.isLegalHoliday("2026-01-03"))
        assertTrue(HolidayData.isMakeupDay("2026-01-04"))

        // 春节：2/15 ~ 2/23 放假（共 9 天）；2/14（周六）、2/28（周六）上班
        assertTrue(HolidayData.isLegalHoliday("2026-02-15"))
        assertTrue(HolidayData.isLegalHoliday("2026-02-23"))
        assertFalse("2/24 已不在官方假期范围内", HolidayData.isLegalHoliday("2026-02-24"))
        assertTrue(HolidayData.isMakeupDay("2026-02-14"))
        assertTrue(HolidayData.isMakeupDay("2026-02-28"))

        // 清明：4/4 ~ 4/6 放假（无补班）
        assertTrue(HolidayData.isLegalHoliday("2026-04-04"))
        assertTrue(HolidayData.isLegalHoliday("2026-04-06"))
        assertFalse("清明无调休补班", HolidayData.isMakeupDay("2026-04-26"))

        // 劳动节：5/1 ~ 5/5 放假；5/9（周六）上班
        assertTrue(HolidayData.isLegalHoliday("2026-05-05"))
        assertTrue(HolidayData.isMakeupDay("2026-05-09"))

        // 中秋：9/25 ~ 9/27；国庆：10/1 ~ 10/7；9/20（周日）、10/10（周六）上班
        assertTrue(HolidayData.isLegalHoliday("2026-09-25"))
        assertTrue(HolidayData.isLegalHoliday("2026-10-07"))
        assertTrue(HolidayData.isMakeupDay("2026-09-20"))
        assertTrue(HolidayData.isMakeupDay("2026-10-10"))
    }

    /**
     * 回归：2027 年逐条对照《国务院办公厅关于2027年部分节假日安排的通知》（国办发明电〔2026〕10号）
     *
     * 2027 年与此前预估的差异较大（元旦 3 天、春节含除夕共 9 天、清明 3 天、中秋仅 1 天，
     * 补班日也换成 1/31、2/14、5/8、9/26、10/9），故单独逐条钉死。
     */
    @Test
    fun year2027_matchesOfficialNotice() {
        // 元旦：1/1(周五)~1/3(周日) 放假 3 天；无补班
        assertTrue(HolidayData.isLegalHoliday("2027-01-01"))
        assertTrue(HolidayData.isLegalHoliday("2027-01-02"))
        assertTrue(HolidayData.isLegalHoliday("2027-01-03"))
        assertFalse("元旦后 1/4 不在假期范围内", HolidayData.isLegalHoliday("2027-01-04"))

        // 春节：2/5(除夕、周五)~2/13(正月初八、周六) 放假调休共 9 天；1/31、2/14(周日) 上班
        assertTrue("除夕 2/5 属春节假期", HolidayData.isLegalHoliday("2027-02-05"))
        assertTrue(HolidayData.isLegalHoliday("2027-02-13"))
        assertFalse("2/14 已不在官方假期范围内", HolidayData.isLegalHoliday("2027-02-14"))
        assertTrue(HolidayData.isMakeupDay("2027-01-31"))
        assertTrue(HolidayData.isMakeupDay("2027-02-14"))

        // 清明节：4/3(周六)~4/5(周一) 放假 3 天；无补班
        assertTrue(HolidayData.isLegalHoliday("2027-04-03"))
        assertTrue(HolidayData.isLegalHoliday("2027-04-05"))
        assertFalse("清明无调休补班", HolidayData.isMakeupDay("2027-04-25"))

        // 劳动节：5/1(周六)~5/5(周三) 放假调休 5 天；5/8(周六) 上班
        assertTrue(HolidayData.isLegalHoliday("2027-05-01"))
        assertTrue(HolidayData.isLegalHoliday("2027-05-05"))
        assertTrue(HolidayData.isMakeupDay("2027-05-08"))

        // 端午节：6/9(周三) 放假 1 天
        assertTrue(HolidayData.isLegalHoliday("2027-06-09"))
        assertFalse("端午仅 1 天", HolidayData.isLegalHoliday("2027-06-10"))

        // 中秋节：9/15(周三) 放假 1 天（与国庆不连休）
        assertTrue(HolidayData.isLegalHoliday("2027-09-15"))
        assertFalse("中秋仅 1 天", HolidayData.isLegalHoliday("2027-09-16"))

        // 国庆节：10/1(周五)~10/7(周四) 放假调休 7 天；9/26(周日)、10/9(周六) 上班
        assertTrue(HolidayData.isLegalHoliday("2027-10-01"))
        assertTrue(HolidayData.isLegalHoliday("2027-10-07"))
        assertTrue(HolidayData.isMakeupDay("2027-09-26"))
        assertTrue(HolidayData.isMakeupDay("2027-10-09"))
    }

    /**
     * 回归：**官方已核验年份的关键锚点日期不得被删除/改动**（数据更新规则①）。
     *
     * 规则①：已抓取的旧官方真实数据必须完整保留，不得删除 —— 历史年份的放假安排是**已发生**的事实，
     * 且直接参与历史月工时与薪资的三档判定；删掉会让历史回溯出错。
     *
     * 锚点取每个官方年份的**元旦 / 春节首日（除夕）/ 国庆首日** —— 覆盖三张表里
     * 最容易被"更新时顺手重写"的代表性日期。
     */
    @Test
    fun officialYearAnchors_areNeverRemoved() {
        val anchors = mapOf(
            2024 to listOf("2024-01-01", "2024-02-10", "2024-10-01"),
            2025 to listOf("2025-01-01", "2025-01-28", "2025-10-01"),
            2026 to listOf("2026-01-01", "2026-02-15", "2026-10-01"),
            2027 to listOf("2027-01-01", "2027-02-05", "2027-10-01")
        )
        for ((year, dates) in anchors) {
            for (d in dates) {
                assertTrue(
                    "$d 是 $year 年的官方锚点日期，不得被删除（历史数据必须完整保留）",
                    HolidayData.isLegalHoliday(d)
                )
                assertTrue(
                    "$d 是 $year 年的官方锚点日期，必须有对应名称",
                    HolidayData.getHolidayName(d) != null
                )
            }
        }
    }

    /** 回归：2027 年全年补班日应恰为官方公布的 5 天 */
    @Test
    fun year2027_makeupDays_areExactlyTheOfficialFive() {
        val expected = setOf(
            "2027-01-31", "2027-02-14", "2027-05-08", "2027-09-26", "2027-10-09"
        )
        val actual = (1..Year.of(2027).length())
            .map { dateOf(2027, it) }
            .filter { HolidayData.isMakeupDay(it) }
            .toSet()
        assertEquals("2027 年补班日与官方公告不符", expected, actual)
    }

    /** 回归：2027 年法定节假日总数应为 29 天（3+9+3+5+1+1+7） */
    @Test
    fun year2027_holidayCount_is29() {
        val count = (1..Year.of(2027).length()).count { HolidayData.isLegalHoliday(dateOf(2027, it)) }
        assertEquals("2027 年法定节假日天数与官方公告不符", 29, count)
    }

    /** 回归：2025 年全年补班日应恰为 5 天（国办发明电〔2024〕7号：元旦/清明/端午均不调休） */
    @Test
    fun year2025_makeupDays_areExactlyTheOfficialFive() {
        val expected = setOf(
            "2025-01-26", "2025-02-08", "2025-04-27", "2025-09-28", "2025-10-11"
        )
        val actual = (1..Year.of(2025).length())
            .map { dateOf(2025, it) }
            .filter { HolidayData.isMakeupDay(it) }
            .toSet()
        assertEquals("2025 年补班日与官方公告不符", expected, actual)
    }

    /** 回归：2024 年清明调休补班日 4/7（周日）容易漏，单列守护 */
    @Test
    fun year2024_qingmingMakeupDay_isApril7() {
        assertTrue(HolidayData.isLegalHoliday("2024-04-04"))
        assertTrue(HolidayData.isMakeupDay("2024-04-07"))
    }
}
