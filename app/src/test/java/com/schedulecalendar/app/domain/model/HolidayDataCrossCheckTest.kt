// app/src/test/java/com/schedulecalendar/app/domain/model/HolidayDataCrossCheckTest.kt
package com.schedulecalendar.app.domain.model

import com.tyme.holiday.LegalHoliday
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.Year

/**
 * 法定节假日数据与 **tyme4j 内置官方公告数据**的交叉对账。
 *
 * ## 为什么要有这条
 * `HolidayData` 是**手工维护**的硬编码表（法定节假日 / 调休补班），它直接决定
 * `CalcUtils.autoSalaryMode` 的「工作日 / 周末 / 节假日」判定 → **算错就是算错工资**。
 * 纯手抄难免出错，所以用第三方内置的官方公告数据做**逐日对账**：
 * 两个独立来源（国务院公告通稿 vs tyme4j 内置数据）不一致时立刻暴露。
 *
 * ## tyme4j 的数据格式（`com.tyme.holiday.LegalHoliday.DATA`）
 * 每个条目 17 字符：`YYYYMMDD` + `work` + `nameIdx` + `sign` + `offset`
 *  - `work`：`'1'` = 休（法定假日），`'0'` = 班（调休补班日）
 *  - `nameIdx`：节日序号（0 元旦 / 1 春节 / 2 清明 / 3 劳动 / 4 端午 / 5 中秋 / 6 国庆 …）
 *  - `sign`+`offset`：该日对应的「节假日当天」在它之前(`+`)还是之后(`-`)多少天
 *
 * 关键性质：**假期中的每一天都各有一条记录**（元旦 1/1~1/3 各一条、春节 2/5~2/13 各一条…），
 * 因此「`work='1'` 的条目日期集合」= 法定假日集合，「`work='0'` 的」= 调休补班集合。
 *
 * ## 覆盖范围
 * tyme4j 1.5.5 的公告数据到 **2027 年**（2027 年为国办发明电〔2026〕10 号）⇒
 * 本测试只能对账到 2027；2028 起是预估，无官方基准可比。
 */
class HolidayDataCrossCheckTest {

    /** tyme4j 内置公告数据覆盖到的最后一年（含） */
    private val tyme4jLastOfficialYear = 2027

    private companion object {
        /**
         * tyme4j DATA 单个条目的字符长度：YYYYMMDD(8) + work(1) + nameIdx(1) + sign(1) + offset(2)。
         *
         * 放 companion object 里才能用 `const val`（class 内不允许顶层常量），
         * 而常量用 UPPER_SNAKE_CASE 才是 Kotlin 官方命名规范（普通 `private val` 不允许下划线）。
         */
        const val ENTRY_LEN = 13
    }

    @Test
    fun ourHolidaysAndMakeupDays_matchTyme4jOfficialData() {
        val (tymeHolidays, tymeMakeupDays) = parseTyme4jData()

        for (year in HolidayData.MIN_COVERED_YEAR..tyme4jLastOfficialYear) {
            // ── 法定节假日（休）──
            val ourHolidays = datesOfYear(year).filter { HolidayData.isLegalHoliday(it) }.toSet()
            assertEquals(
                "$year 年法定节假日与 tyme4j 官方公告数据不一致" +
                    "\n仅我们有：${(ourHolidays - tymeHolidays).sorted()}" +
                    "\n仅 tyme4j 有：${(tymeHolidays - ourHolidays).sorted()}",
                tymeHolidays.filter { it.startsWith("$year-") }.toSet(),
                ourHolidays
            )

            // ── 调休补班日（班）──
            val ourMakeupDays = datesOfYear(year).filter { HolidayData.isMakeupDay(it) }.toSet()
            assertEquals(
                "$year 年调休补班日与 tyme4j 官方公告数据不一致" +
                    "\n仅我们有：${(ourMakeupDays - tymeMakeupDays).sorted()}" +
                    "\n仅 tyme4j 有：${(tymeMakeupDays - ourMakeupDays).sorted()}",
                tymeMakeupDays.filter { it.startsWith("$year-") }.toSet(),
                ourMakeupDays
            )
        }
    }

    /** tyme4j 的数据必须确实覆盖到 2027（否则上面的对账是空转，测试形同虚设） */
    @Test
    fun tyme4jData_reallyCovers2027() {
        val (tymeHolidays, _) = parseTyme4jData()
        val y2027 = tymeHolidays.filter { it.startsWith("2027-") }
        assertEquals(
            "tyme4j 内置数据未覆盖 2027 年（或条数与官方不符），对账测试会空转 —— 请确认依赖版本",
            29, y2027.size
        )
        assertTrue(
            "2027 年春节应含除夕 2/5（官方 9 天：2/5~2/13）",
            "2027-02-05" in y2027 && "2027-02-13" in y2027
        )
    }

    /**
     * 解析 tyme4j 的 DATA 串 → (法定假日集合, 调休补班集合)
     *
     * DATA 是**定长 13 字符**的条目串联（无分隔符！）：
     * `YYYYMMDD`(0..7) + `work`(8) + `nameIdx`(9) + `sign`(10) + `offset`(11..12)
     * ⇒ 必须按定长切片，用正则会跨条目贪婪匹配、切出垃圾。
     */
    private fun parseTyme4jData(): Pair<Set<String>, Set<String>> {
        val holidays = mutableSetOf<String>()
        val makeupDays = mutableSetOf<String>()
        val data = LegalHoliday.DATA
        check(data.length % ENTRY_LEN == 0) { "tyme4j DATA 长度异常：${data.length}" }
        var i = 0
        while (i < data.length) {
            val e = data.substring(i, i + ENTRY_LEN)
            val dateStr = "${e.substring(0, 4)}-${e.substring(4, 6)}-${e.substring(6, 8)}"
            if (e[8] == '1') holidays += dateStr else makeupDays += dateStr
            i += ENTRY_LEN
        }
        return holidays to makeupDays
    }

    private fun datesOfYear(year: Int): List<String> =
        (1..Year.of(year).length()).map { LocalDate.ofYearDay(year, it) }
            .map { "%04d-%02d-%02d".format(it.year, it.monthValue, it.dayOfMonth) }
}
