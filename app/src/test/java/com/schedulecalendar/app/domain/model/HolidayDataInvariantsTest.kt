package com.schedulecalendar.app.domain.model

import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.Year

/**
 * 节假日数据不变式守护。
 *
 * 背景：节假日/调休数据是**代码常量**（用户改不了），计算时按日期查表，
 * 且已覆盖年份的数据会**参与历史月工时/薪资的三档判定**。
 * 所以纪律是「只向前生效」：允许为新年份补数据，但**不允许改动已覆盖年份的日期**。
 *
 * 这份测试把该纪律变成可执行的约束：
 * 1. 历史锚点日期（元旦）必须仍是法定节假日 —— 有人挪动历史数据会立刻失败；
 * 2. 每个已覆盖年份至少有一天被收录 —— 防止新增年份时整年漏填；
 * 3. 同一天不可能既是法定节假日又是调休补班日；
 * 4. 非法日期查询不抛异常（该函数会在 Glance 组合内执行，抛异常会拖垮组件刷新）；
 * 5. 超出覆盖范围的年份安全退化为「非节假日」（偏保守，不会误判）。
 */
class HolidayDataInvariantsTest {

    private val firstYear = 2024
    private val lastYear = HolidayData.MAX_COVERED_YEAR

    private fun d(date: LocalDate) = "%04d-%02d-%02d".format(date.year, date.monthValue, date.dayOfMonth)

    private inline fun eachDate(block: (String) -> Unit) {
        var cur = LocalDate.of(firstYear, 1, 1)
        val end = LocalDate.of(lastYear, 12, 31)
        while (!cur.isAfter(end)) {
            block(d(cur))
            cur = cur.plusDays(1)
        }
    }

    /** ① 历史锚点：元旦必须始终是法定节假日 */
    @Test
    fun newYearIsAlwaysLegalHolidayInCoveredYears() {
        for (y in 2024..2026) {
            val date = "%04d-01-01".format(y)
            assertTrue("$date 应为法定节假日（历史数据不得改动）", HolidayData.isLegalHoliday(date))
        }
    }

    /** ② 每个已覆盖年份至少收录一天（防止新增年份时整年漏填） */
    @Test
    fun everyCoveredYearHasAtLeastOneLegalHoliday() {
        for (y in firstYear..lastYear) {
            var hasAny = false
            var cur = LocalDate.of(y, 1, 1)
            val end = LocalDate.of(y, 12, 31)
            while (!cur.isAfter(end)) {
                if (HolidayData.isLegalHoliday(d(cur))) { hasAny = true; break }
                cur = cur.plusDays(1)
            }
            assertTrue("$y 年没有任何法定节假日数据", hasAny)
        }
    }

    /** ③ 同一天不可能既是法定节假日又是调休补班日 */
    @Test
    fun noDayIsBothHolidayAndMakeupWorkday() {
        eachDate { date ->
            assertFalse(
                "$date 同时是法定节假日与调休补班日",
                HolidayData.isLegalHoliday(date) && HolidayData.isMakeupDay(date)
            )
        }
    }

    /** ④ 非法日期查询不抛异常（该函数在 Glance 组合内被调用） */
    @Test
    fun invalidDateLookupDoesNotThrow() {
        // 显式断言"不抛异常"：否则将来若有人给这些函数加了 try-catch 吞异常，
        // 本测试会退化成"什么都没验"的空壳（且测试框架不报错）。
        for (bad in listOf("", "2026-02-30", "abc", "2026-13-01", "2026-00-10")) {
            val error = runCatching {
                HolidayData.isLegalHoliday(bad)
                HolidayData.isMakeupDay(bad)
                HolidayData.isTransferWorkday(bad)
            }.exceptionOrNull()
            assertNull("非法日期 '$bad' 不应抛异常，实际抛出：$error", error)
        }
    }

    /** ⑤ 超出覆盖范围安全退化（不误判为节假日/补班） */
    @Test
    fun yearBeyondCoverageDegradesSafely() {
        val beyond = HolidayData.MAX_COVERED_YEAR + 1
        listOf("$beyond-01-01", "$beyond-05-01", "$beyond-10-01").forEach {
            assertFalse(HolidayData.isLegalHoliday(it))
            assertFalse(HolidayData.isMakeupDay(it))
        }
    }

    /**
     * ⑥ **官方未公告的年份，全年不得有任何放假/补班数据**（逐年全年检查，比 ⑤ 更严）。
     *
     * 背景：放假与调休安排是**逐年行政决定**，无法推导 ⇒ 本项目**不做未来预估**
     * （tyme4j 也没有此能力，其公告数据同样止于 2027）。
     * 一旦有人为了「看起来覆盖得久」而手填未来年份的预估，一旦与官方公告不一致，
     * **工时归类与薪资会静默算错**（`autoSalaryMode` 直接查这两张表）。
     * 而超出覆盖范围时调用方退化为「仅按周末判断」——**宁可少识别，也不要算错**。
     */
    @Test
    fun noDataForYearsBeyondOfficialAnnouncement() {
        for (y in (HolidayData.MAX_COVERED_YEAR + 1)..(HolidayData.MAX_COVERED_YEAR + 5)) {
            for (dayOfYear in 1..Year.of(y).length()) {
                val s = d(LocalDate.ofYearDay(y, dayOfYear))
                assertFalse(
                    "$s 属于官方尚未公告的 $y 年，不应有放假/补班数据（只保留官方数据，不做预估）",
                    HolidayData.isLegalHoliday(s) || HolidayData.isMakeupDay(s)
                )
            }
        }
    }
}
