// app/src/main/java/com/schedulecalendar/app/domain/model/HolidayData.kt
package com.schedulecalendar.app.domain.model

import com.tyme.solar.SolarDay

/**
 * 农历 / 节假日工具类
 *
 * ## 数据来源分工
 * - **法定节假日 / 调休补班**：手工维护的硬编码表（本文件 `holidays` / `transferWorkdays` / `holidayNames`），
 *   **只保留国务院办公厅已公告的年份：2024-2027**（2027 年为国办发明电〔2026〕10 号，2026-11-05 发布）。
 *   ⚠️ **不做未来预估**：放假/调休是逐年行政决定，无法推导（tyme4j 也没有此能力，其公告数据同样止于 2027）；
 *   与其拍脑袋预估导致「与官方不符 ⇒ 工时/薪资静默算错」，不如让超出范围时**退化为「仅按周末判断」**。
 *   守护测试：`HolidayDataTest`（逐条回归 + 覆盖年份 + 自相矛盾检查）、
 *   `HolidayDataInvariantsTest`（三张表互相一致、名称齐全等不变量）、
 *   `HolidayDataCrossCheckTest`（与 tyme4j 内置官方公告数据**逐日对账**，两个独立来源互相校验）。
 * - **农历节日当天**（春节/端午/中秋）：由 tyme4j 农历**推算**（`LunarCalendar.lunarDateInSolarYear`），
 *   **任意年份都准**，无需硬编码 ⇒ 删掉预估数据后，「下一个节假日倒计时」对 2028+ 依然正确。
 * - **二十四节气 / 传统节日 / 公历现代节日**：由 tyme4j 实时推算（见文末对应方法），无年份范围限制。
 */
object HolidayData {

    /**
     * 法定节假日（不上班）：YYYY-MM-DD
     * 数据来源：与小程序 calendar.ts STATUTORY 完全同步（isHoliday: true 条目）
     * 2024-2027 为国务院官方数据；2028-2030 为预估，以官方公告为准
     */
    private val holidays = setOf(
        // ── 2024 ──────────────────────────────────────────────────────
        "2024-01-01",
        // 春节（初一~初八）
        "2024-02-10","2024-02-11","2024-02-12","2024-02-13",
        "2024-02-14","2024-02-15","2024-02-16","2024-02-17",
        // 清明节
        "2024-04-04","2024-04-05","2024-04-06",
        // 劳动节
        "2024-05-01","2024-05-02","2024-05-03","2024-05-04","2024-05-05",
        // 端午节（6/10 周一，与周末 6/8~6/9 连休，无调休）
        "2024-06-08","2024-06-09","2024-06-10",
        // 中秋节
        "2024-09-15","2024-09-16","2024-09-17",
        // 国庆节
        "2024-10-01","2024-10-02","2024-10-03","2024-10-04",
        "2024-10-05","2024-10-06","2024-10-07",

        // ── 2025 ──────────────────────────────────────────────────────
        "2025-01-01",
        // 春节（除夕+初一~初七）
        "2025-01-28","2025-01-29","2025-01-30","2025-01-31",
        "2025-02-01","2025-02-02","2025-02-03","2025-02-04",
        // 清明节
        "2025-04-04","2025-04-05","2025-04-06",
        // 劳动节
        "2025-05-01","2025-05-02","2025-05-03","2025-05-04","2025-05-05",
        // 端午节
        "2025-05-31","2025-06-01","2025-06-02",
        // 国庆+中秋
        "2025-10-01","2025-10-02","2025-10-03","2025-10-04",
        "2025-10-05","2025-10-06","2025-10-07","2025-10-08",

        // ── 2026 ──────────────────────────────────────────────────────
        // 元旦（3天）
        "2026-01-01","2026-01-02","2026-01-03",
        // 春节（腊月二十八 ~ 正月初七，共 9 天）
        "2026-02-15","2026-02-16","2026-02-17","2026-02-18",
        "2026-02-19","2026-02-20","2026-02-21","2026-02-22",
        "2026-02-23",
        // 清明节（4/4~4/6，共 3 天）
        "2026-04-04","2026-04-05","2026-04-06",
        // 劳动节
        "2026-05-01","2026-05-02","2026-05-03","2026-05-04","2026-05-05",
        // 端午节
        "2026-06-19","2026-06-20","2026-06-21",
        // 中秋节
        "2026-09-25","2026-09-26","2026-09-27",
        // 国庆节
        "2026-10-01","2026-10-02","2026-10-03","2026-10-04",
        "2026-10-05","2026-10-06","2026-10-07",

        // ── 2027（官方：国办发明电〔2026〕10号，2026-11-05 发布）──────────
        // 元旦：1/1(周五)~1/3(周日) 放假 3 天
        "2027-01-01","2027-01-02","2027-01-03",
        // 春节：2/5(农历除夕、周五)~2/13(农历正月初八、周六) 放假调休 9 天
        "2027-02-05","2027-02-06","2027-02-07","2027-02-08","2027-02-09",
        "2027-02-10","2027-02-11","2027-02-12","2027-02-13",
        // 清明节：4/3(周六)~4/5(周一) 放假 3 天
        "2027-04-03","2027-04-04","2027-04-05",
        // 劳动节：5/1(周六)~5/5(周三) 放假调休 5 天
        "2027-05-01","2027-05-02","2027-05-03","2027-05-04","2027-05-05",
        // 端午节：6/9(周三) 放假 1 天（农历五月初五=2027-06-09）
        "2027-06-09",
        // 中秋节：9/15(周三) 放假 1 天（农历八月十五=2027-09-15）
        "2027-09-15",
        // 国庆节：10/1(周五)~10/7(周四) 放假调休 7 天
        "2027-10-01","2027-10-02","2027-10-03","2027-10-04",
        "2027-10-05","2027-10-06","2027-10-07",

    )

    /**
     * 调休补班工作日（周末需上班）：YYYY-MM-DD
     * 数据来源：与小程序 calendar.ts STATUTORY 同步，并逐条对照国务院公告
     * 2024-2027 为国务院官方数据；2028-2030 为预估
     */
    private val transferWorkdays = setOf(
        // ── 2024 ──────────────────────────────────────────────────────
        "2024-02-04","2024-02-18","2024-04-07","2024-04-28",
        "2024-05-11","2024-09-14","2024-09-29","2024-10-12",
        // ── 2025 ──────────────────────────────────────────────────────
        "2025-01-26","2025-02-08","2025-04-27",
        "2025-09-28","2025-10-11",
        // ── 2026 ──────────────────────────────────────────────────────
        "2026-01-04","2026-02-14","2026-02-28","2026-05-09","2026-09-20","2026-10-10",
        // ── 2027（官方：国办发明电〔2026〕10号）────────────────────────
        // 春节：1/31(周日)、2/14(周日) 上班
        // 劳动节：5/8(周六) 上班；国庆节：9/26(周日)、10/9(周六) 上班
        "2027-01-31","2027-02-14","2027-05-08","2027-09-26","2027-10-09",
    )

    /**
     * 数据覆盖年份范围（含端点）。
     *
     * ⚠️ 超出该范围的日期无法识别法定节假日与调休补班：[isLegalHoliday] / [isTransferWorkday]
     * 会恒为 false，调用方（如 `CalcUtils.autoSalaryMode`）**退化为「仅按周末判断」**——
     * 不会把工作日误判为节假日，但也识别不出调休补班（周末上班会被当成周末）。
     *
     * 维护约定：每年国务院办公厅公告（通常在前一年 11 月发布）后，同步更新
     * [holidays] / [transferWorkdays] / [holidayNames] 三张表，并上调 [MAX_COVERED_YEAR]。
     */
    const val MIN_COVERED_YEAR = 2024

    /**
     * **官方已公告**的年份范围（含端点）—— **只含官方真实数据，不含任何预估值**。
     *
     * 用于「设置 → 关于」展示（"节假日数据更新时间"）。由于本表**不做未来预估**
     * （见 [MAX_COVERED_YEAR] 的说明），此范围即"官方数据的真实覆盖范围"。
     */
    fun officialYearRange(): IntRange = MIN_COVERED_YEAR..MAX_COVERED_YEAR

    /**
     * 数据覆盖到的最后一年（含）。
     *
     * ⚠️ **只到「已由国务院办公厅公告」的那一年为止，不做未来预估**。
     * 放假与调休安排是**逐年行政决定**（无法从历法推导），第三方库 tyme4j 也只提供
     * 到 2027 年的公告数据（它同样没有预估能力）⇒ 若自己拍脑袋预估，一旦与官方公告
     * 不一致，**工时归类与薪资会静默算错**；而超出覆盖范围时 [isLegalHoliday] /
     * [isTransferWorkday] 恒为 false，调用方退化为「仅按周末判断」——
     * **宁可少识别，也不要算错**。
     *
     * 维护约定：每年国务院办公厅公告（通常在前一年 11 月发布）后，同步更新
     * [holidays] / [transferWorkdays] / [holidayNames] 三张表，并上调 [MAX_COVERED_YEAR]。
     *
     * ## ⚠️ 数据更新规则（两条硬规则，机器由守护测试强制）
     * 1. **已抓取的旧官方真实数据必须完整保留，不得删除** —— 历史年份的放假/调休安排是
     *    **已发生**的事实，且直接参与历史月工时与薪资的三档判定；删掉或改动会让历史回溯出错。
     *    （强制：`HolidayDataCrossCheckTest` 与 tyme4j 内置官方公告数据逐日对账、
     *    `HolidayDataTest.year20XX_matchesOfficialNotice` 逐年逐条回归、
     *    `HolidayDataTest.officialYearAnchors_areNeverRemoved` 锚点不可删除。）
     * 2. **旧的预估节假日数据在更新时必须被替换为对应的真实数据** —— 更新后所有旧数据中
     *    **不得存在任何预估值**。放假/调休是逐年行政决定，预估一旦与官方公告不符，
     *    **工时归类与薪资会静默算错**；宁可让超出覆盖范围的年份退化为「仅按周末判断」。
     *    （强制：`HolidayDataInvariantsTest.noDataForYearsBeyondOfficialAnnouncement`
     *    逐年全年检查官方未公告年份无任何放假/补班数据。）
     */
    const val MAX_COVERED_YEAR = 2027

    /** 该日期是否落在节假日数据覆盖范围内（入参格式 yyyy-MM-dd） */
    fun isWithinCoverage(date: String): Boolean {
        val y = date.take(4).toIntOrNull() ?: return false
        return y in MIN_COVERED_YEAR..MAX_COVERED_YEAR
    }

    fun isLegalHoliday(date: String): Boolean = date in holidays
    fun isTransferWorkday(date: String): Boolean = date in transferWorkdays
    /** 是否调休补班工作日（周末但要上班） */
    fun isMakeupDay(date: String): Boolean = date in transferWorkdays

    /**
     * 按日期精确匹配节假日名称（对齐小程序 calendar.ts 中的 name 字段）
     * 补班工作日用「节假日名 + 补班」，节假日本身用节假日名。
     *
     * 一致性约束（由 `HolidayDataTest` 守护）：
     * `holidayNames` 的键集合必须**恰好等于** `holidays ∪ transferWorkdays`，
     * 且「补班」后缀必须与 `transferWorkdays` 一一对应。
     */
    private val holidayNames = mapOf(
        // 2024 节假日名称
        "2024-01-01" to "元旦",
        "2024-02-04" to "春节补班","2024-02-18" to "春节补班",
        "2024-02-10" to "春节","2024-02-11" to "春节","2024-02-12" to "春节",
        "2024-02-13" to "春节","2024-02-14" to "春节","2024-02-15" to "春节",
        "2024-02-16" to "春节","2024-02-17" to "春节",
        "2024-04-04" to "清明节","2024-04-05" to "清明节","2024-04-06" to "清明节",
        "2024-04-07" to "清明节补班",
        "2024-04-28" to "劳动节补班","2024-05-11" to "劳动节补班",
        "2024-05-01" to "劳动节","2024-05-02" to "劳动节","2024-05-03" to "劳动节",
        "2024-05-04" to "劳动节","2024-05-05" to "劳动节",
        "2024-06-08" to "端午节","2024-06-09" to "端午节","2024-06-10" to "端午节",
        "2024-09-14" to "中秋节补班",
        "2024-09-15" to "中秋节","2024-09-16" to "中秋节","2024-09-17" to "中秋节",
        "2024-09-29" to "国庆节补班","2024-10-12" to "国庆节补班",
        "2024-10-01" to "国庆节","2024-10-02" to "国庆节","2024-10-03" to "国庆节",
        "2024-10-04" to "国庆节","2024-10-05" to "国庆节","2024-10-06" to "国庆节","2024-10-07" to "国庆节",
        // 2025 节假日名称
        "2025-01-01" to "元旦",
        "2025-01-26" to "春节补班","2025-02-08" to "春节补班",
        "2025-01-28" to "春节","2025-01-29" to "春节","2025-01-30" to "春节","2025-01-31" to "春节",
        "2025-02-01" to "春节","2025-02-02" to "春节","2025-02-03" to "春节","2025-02-04" to "春节",
        "2025-04-04" to "清明节","2025-04-05" to "清明节","2025-04-06" to "清明节",
        "2025-04-27" to "劳动节补班",
        "2025-05-01" to "劳动节","2025-05-02" to "劳动节","2025-05-03" to "劳动节",
        "2025-05-04" to "劳动节","2025-05-05" to "劳动节",
        "2025-05-31" to "端午节","2025-06-01" to "端午节","2025-06-02" to "端午节",
        "2025-09-28" to "国庆节补班","2025-10-11" to "国庆节补班",
        "2025-10-01" to "国庆节","2025-10-02" to "国庆节","2025-10-03" to "国庆节","2025-10-04" to "国庆节",
        "2025-10-05" to "国庆节","2025-10-06" to "中秋节","2025-10-07" to "国庆节","2025-10-08" to "国庆节",
        // 2026 节假日名称
        "2026-01-01" to "元旦","2026-01-02" to "元旦","2026-01-03" to "元旦",
        "2026-01-04" to "元旦补班",
        "2026-02-14" to "春节补班","2026-02-28" to "春节补班",
        "2026-02-15" to "春节","2026-02-16" to "春节","2026-02-17" to "春节","2026-02-18" to "春节",
        "2026-02-19" to "春节","2026-02-20" to "春节","2026-02-21" to "春节","2026-02-22" to "春节",
        "2026-02-23" to "春节",
        "2026-04-04" to "清明节","2026-04-05" to "清明节","2026-04-06" to "清明节",
        "2026-05-09" to "劳动节补班",
        "2026-05-01" to "劳动节","2026-05-02" to "劳动节","2026-05-03" to "劳动节",
        "2026-05-04" to "劳动节","2026-05-05" to "劳动节",
        "2026-06-19" to "端午节","2026-06-20" to "端午节","2026-06-21" to "端午节",
        "2026-09-25" to "中秋节","2026-09-26" to "中秋节","2026-09-27" to "中秋节",
        "2026-09-20" to "国庆节补班","2026-10-10" to "国庆节补班",
        "2026-10-01" to "国庆节","2026-10-02" to "国庆节","2026-10-03" to "国庆节","2026-10-04" to "国庆节",
        "2026-10-05" to "国庆节","2026-10-06" to "国庆节","2026-10-07" to "国庆节",
        // 2027 节假日名称（官方：国办发明电〔2026〕10号）
        "2027-01-01" to "元旦","2027-01-02" to "元旦","2027-01-03" to "元旦",
        "2027-01-31" to "春节补班","2027-02-14" to "春节补班",
        "2027-02-05" to "春节","2027-02-06" to "春节","2027-02-07" to "春节","2027-02-08" to "春节",
        "2027-02-09" to "春节","2027-02-10" to "春节","2027-02-11" to "春节","2027-02-12" to "春节",
        "2027-02-13" to "春节",
        "2027-04-03" to "清明节","2027-04-04" to "清明节","2027-04-05" to "清明节",
        "2027-05-01" to "劳动节","2027-05-02" to "劳动节","2027-05-03" to "劳动节",
        "2027-05-04" to "劳动节","2027-05-05" to "劳动节",
        "2027-05-08" to "劳动节补班",
        "2027-06-09" to "端午节",
        "2027-09-15" to "中秋节",
        "2027-09-26" to "国庆节补班","2027-10-09" to "国庆节补班",
        "2027-10-01" to "国庆节","2027-10-02" to "国庆节","2027-10-03" to "国庆节","2027-10-04" to "国庆节",
        "2027-10-05" to "国庆节","2027-10-06" to "国庆节","2027-10-07" to "国庆节",
    )

    /** 按完整日期 yyyy-MM-dd 获取节假日名称（更精确，避免跨年月日冲突） */
    fun getHolidayName(date: String): String? = holidayNames[date]

    /** 仅供单元测试对账使用：holidayNames 的全部键 */
    internal fun holidayNameKeys(): Set<String> = holidayNames.keys

    // ════════════════════════════════════════════════════════════════════════════
    // 二十四节气（tyme4j 天文算法，任意年份）
    // ════════════════════════════════════════════════════════════════════════════

    /**
     * 获取指定日期的节气名称
     *
     * 由 tyme4j `SolarDay.getTermDay()` 的「寿星天文历」算法实时推算，
     * 取代原先 2024–2030 的硬编码表（原表见 git 历史）。收益：
     * 1. 任意年份均正确，消除「2030 年之后无法识别节气」的隐患；
     * 2. 无需每年手工维护节气日期。
     *
     * @param date 格式为 "yyyy-MM-dd"
     * @return 节气名称，如果该日不是节气则返回 null
     */
    fun getSolarTerm(date: String): String? = runCatching {
        val termDay = solarDayOf(date).getTermDay()
        if (termDay.getDayIndex() == 0) termDay.getSolarTerm().getName() else null
    }.getOrNull()

    /** 解析 "yyyy-MM-dd" 为 tyme4j 公历日；格式非法时抛异常，由调用方 runCatching 兜底 */
    private fun solarDayOf(date: String): SolarDay = SolarDay.fromYmd(
        date.substring(0, 4).toInt(),
        date.substring(5, 7).toInt(),
        date.substring(8, 10).toInt()
    )

    /**
     * 法定节假日名称映射（用于倒计时显示）
     * key: 节假日名称
     * value: 该节假日的代表日期（用于计算倒计时）
     */
    private val statutoryHolidayNames = listOf(
        "元旦", "春节", "清明节", "劳动节", "端午节", "中秋节", "国庆节"
    )

    /**
     * 计算距离下一个法定节假日的天数
     * @param currentDate 当前日期，格式为 "yyyy-MM-dd"
     * @return Pair<节假日名称, 剩余天数>，如果当天是节假日则天数为0
     */
    fun getNextHolidayCountdown(currentDate: String): Pair<String, Int> {
        // 该函数会在 Glance 组件组合内被调用，非法日期若抛异常会直接拖垮组件刷新，
        // 因此这里必须兜底返回而不是让异常冒出去
        val current = runCatching { java.time.LocalDate.parse(currentDate) }.getOrNull()
            ?: return Pair("未知", -1)
        val year = current.year
        val month = current.monthValue
        val day = current.dayOfMonth

        // 检查当天是否为节假日（调休补班日不算「在放假」）
        val todayHoliday = getHolidayName(currentDate)
        if (todayHoliday != null && !isMakeupDay(currentDate)) {
            return Pair(todayHoliday, 0)
        }

        // 查找下一个节假日
        var nextHoliday: String? = null
        var nextHolidayDate: java.time.LocalDate? = null
        var minDays = Int.MAX_VALUE

        // 遍历所有法定节假日，找最近的
        for (holidayName in statutoryHolidayNames) {
            // 获取该节假日在当前年份和下一年份的日期
            val holidayDates = getHolidayDatesForYear(holidayName, year)
            val holidayDatesNextYear = getHolidayDatesForYear(holidayName, year + 1)

            // 检查当前年份的节假日
            for (dateStr in holidayDates) {
                val dateParts = dateStr.split("-")
                val holidayDate = java.time.LocalDate.of(
                    dateParts[0].toInt(), dateParts[1].toInt(), dateParts[2].toInt()
                )
                val daysBetween = java.time.temporal.ChronoUnit.DAYS.between(current, holidayDate).toInt()
                if (daysBetween > 0 && daysBetween < minDays) {
                    minDays = daysBetween
                    nextHoliday = holidayName
                    nextHolidayDate = holidayDate
                }
            }

            // 检查下一年份的节假日
            for (dateStr in holidayDatesNextYear) {
                val dateParts = dateStr.split("-")
                val holidayDate = java.time.LocalDate.of(
                    dateParts[0].toInt(), dateParts[1].toInt(), dateParts[2].toInt()
                )
                val daysBetween = java.time.temporal.ChronoUnit.DAYS.between(current, holidayDate).toInt()
                if (daysBetween > 0 && daysBetween < minDays) {
                    minDays = daysBetween
                    nextHoliday = holidayName
                    nextHolidayDate = holidayDate
                }
            }
        }

        return if (nextHoliday != null) {
            Pair(nextHoliday, minDays)
        } else {
            Pair("未知", -1)
        }
    }

    /**
     * 获取指定年份某个法定节假日的代表日期列表
     * @param holidayName 节假日名称
     * @param year 年份
     * @return 该节假日的日期列表（取第一天作为代表）
     */
    private fun getHolidayDatesForYear(holidayName: String, year: Int): List<String> {
        return when (holidayName) {
            "元旦" -> listOf("$year-01-01")
            // ⚠️ 农历节日（春节/端午/中秋）的**当天**是历法确定值 ⇒ 交给 tyme4j 推算，
            //    任意年份都准，**不需要硬编码未来年份**（tyme4j 的公告数据只到 2027，
            //    但农历可无限推算）。注意这与「放假/调休安排」是两回事：后者是行政决定，
            //    无法推导，故 [holidays] / [transferWorkdays] 只保留官方公告年份。
            "春节" -> lunarFestivalDate(year, 1, 1)      // 正月初一
            "清明节" -> listOf("$year-04-04", "$year-04-05") // 清明节日期在4月4日或5日
            "劳动节" -> listOf("$year-05-01")
            "端午节" -> lunarFestivalDate(year, 5, 5)      // 五月初五
            "中秋节" -> lunarFestivalDate(year, 8, 15)     // 八月十五
            "国庆节" -> listOf("$year-10-01")
            else -> emptyList()
        }
    }

    /** 农历节日的公历代表日（tyme4j 推算）；推算失败返回空列表 */
    private fun lunarFestivalDate(year: Int, lunarMonth: Int, lunarDay: Int): List<String> {
        val d = LunarCalendar.lunarDateInSolarYear(year, lunarMonth, lunarDay) ?: return emptyList()
        return listOf("%04d-%02d-%02d".format(d.year, d.month, d.day))
    }

    /**
     * 获取中国传统节日
     *
     * 主数据来自 tyme4j `LunarDay.getFestival()`（依据 GB/T 33661-2017），覆盖：
     * 春节 / 元宵节 / 龙头节 / 上巳节 / 清明节 / 端午节 / 七夕节 / 中元节 /
     * 中秋节 / 重阳节 / 冬至节 / 腊八节 / 除夕。
     *
     * 库未收录「北方小年（腊月廿三）」「南方小年（腊月廿四）」，由本方法补充。
     *
     * @param date 格式为 "yyyy-MM-dd"
     * @return 传统节日名称，如果不是传统节日则返回 null
     */
    fun getTraditionalFestival(date: String): String? {
        val fromLib = runCatching { solarDayOf(date).getLunarDay().getFestival()?.getName() }.getOrNull()
        if (fromLib != null) return fromLib

        // 补充：小年（tyme4j LunarFestival 未收录这两个日期）
        return runCatching {
            val lunar = solarDayOf(date).getLunarDay()
            when {
                lunar.getMonth() == 12 && lunar.getDay() == 23 -> "北方小年"
                lunar.getMonth() == 12 && lunar.getDay() == 24 -> "南方小年"
                else -> null
            }
        }.getOrNull()
    }

    /**
     * tyme4j `SolarFestival` 未收录的公历节日（键为 MM-dd）。
     * 库内置 10 个：元旦 / 妇女节 / 植树节 / 劳动节 / 青年节 / 儿童节 /
     * 建党节 / 建军节 / 教师节 / 国庆节。
     */
    private val extraInternationalFestivals = mapOf(
        "02-14" to "情人节",
        "04-01" to "愚人节",
        "12-25" to "圣诞节"
    )

    /**
     * 获取公历现代节日
     *
     * 主数据来自 tyme4j `SolarDay.getFestival()`，再补充 [extraInternationalFestivals]。
     *
     * @param date 格式为 "yyyy-MM-dd"
     * @return 节日名称，如果不是公历现代节日则返回 null
     */
    fun getInternationalFestival(date: String): String? {
        val fromLib = runCatching { solarDayOf(date).getFestival()?.getName() }.getOrNull()
        if (fromLib != null) return fromLib
        return extraInternationalFestivals[date.takeLast(5)]
    }

    /**
     * 获取日期的完整节日信息（包括节气、传统节日、公历现代节日）
     *
     * 注意：tyme4j 把「清明节」「冬至节」也归入农历传统节日，与节气重名，
     * 此处会跳过，避免同一天重复展示（如「清明」与「清明节」）。
     *
     * @param date 格式为 "yyyy-MM-dd"
     * @return 节日信息列表，可能包含多个节日
     */
    fun getFullFestivalInfo(date: String): List<String> {
        val festivals = mutableListOf<String>()

        // 检查节气
        val solarTerm = getSolarTerm(date)
        if (solarTerm != null) {
            festivals.add(solarTerm)
        }

        // 检查传统节日
        val traditionalFestival = getTraditionalFestival(date)
        if (traditionalFestival != null && traditionalFestival != "${solarTerm}节") {
            festivals.add(traditionalFestival)
        }

        // 检查公历现代节日
        val internationalFestival = getInternationalFestival(date)
        if (internationalFestival != null) {
            festivals.add(internationalFestival)
        }

        // 去重（例如端午节既是传统节日又是法定节假日）
        return festivals.distinct()
    }
}
