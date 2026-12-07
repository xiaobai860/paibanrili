package com.schedulecalendar.app.widget

import com.schedulecalendar.app.domain.model.CalcUtils
import com.schedulecalendar.app.domain.util.DateFormats
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalTime

/**
 * 打卡**归属日**判定的守护测试。
 *
 * ## 背景（用户 2026-12-07 现场反馈）
 * 「跨零点打下班卡，被打到了第二天白班的下班卡里」（两次）。
 *
 * 根因在 [resolveClockTargetDate]：它把「这张卡属于哪一天」错当成了
 * 「这个班次是否跨午夜」—— 只有「昨天 且 班次跨午夜」才写昨天，
 * 其余一律返回 null -> 走兜底写 LocalDate.now()（= 第二天）。
 * 于是「D+1 凌晨补打 D 的白班下班卡」会写进 D+1 => D+1 的白班凭空多出一个下班卡，
 * 而 D 该有的下班卡仍然是空的。
 *
 * 本测试钉住三处：
 * 1. [resolveClockTargetDate] —— 今天/昨天都写各自那天；更早的陈旧数据 -> null（走兜底）。
 * 2. [shouldFallbackToYesterday] —— 兜底路径在「凌晨 + 昨天有排班」时回退到昨天。
 * 3. [CalcUtils.isCrossMidnightShift] —— 「跨午夜」看**班次自身**的时间段，
 *    不看「打卡时间是否早于班次结束时间」（后者会把白班补录的 16:00 误判成跨午夜）。
 */
class WidgetClockTargetDateTest {

    private fun dateOf(offsetDays: Long): String =
        DateFormats.date(LocalDate.now().plusDays(offsetDays))

    // ── ① resolveClockTargetDate ─────────────────────────────────────────────

    @Test
    fun today_writesToday() {
        val today = dateOf(0)
        val data = ClockInWidgetData(clockInDate = today, startTime = "08:00", endTime = "17:00")
        assertEquals(today, resolveClockTargetDate(data))
    }

    /**
     * ★ 修复点：昨天是白班（不跨午夜）时也必须写昨天。
     * 旧实现要求「昨天 且 班次跨午夜」，白班会返回 null -> 兜底写今天（第二天）。
     */
    @Test
    fun yesterdayWhiteShift_writesYesterday() {
        val yesterday = dateOf(-1)
        val data = ClockInWidgetData(clockInDate = yesterday, startTime = "08:00", endTime = "17:00")
        assertEquals(yesterday, resolveClockTargetDate(data))
    }

    /** 昨天是跨午夜夜班（原本就正确，回归保护） */
    @Test
    fun yesterdayNightShift_writesYesterday() {
        val yesterday = dateOf(-1)
        val data = ClockInWidgetData(clockInDate = yesterday, startTime = "20:30", endTime = "08:30")
        assertEquals(yesterday, resolveClockTargetDate(data))
    }

    /** 更早的陈旧组件数据 -> null（由调用方走「写今天」兜底，避免误写进历史记录） */
    @Test
    fun staleData_returnsNullSoCallerFallsBackToToday() {
        assertNull(resolveClockTargetDate(ClockInWidgetData(clockInDate = dateOf(-2))))
        assertNull(resolveClockTargetDate(ClockInWidgetData(clockInDate = dateOf(-30))))
    }

    /** 组件数据为空 -> null（走兜底） */
    @Test
    fun blankDate_returnsNull() {
        assertNull(resolveClockTargetDate(ClockInWidgetData(clockInDate = "")))
    }

    // ── ② 兜底归属：凌晨 + 昨天有排班 -> 昨天 ────────────────────────────────

    @Test
    fun fallback_lateNightWithYesterdaySchedule_goesToYesterday() {
        assertTrue(shouldFallbackToYesterday(LocalTime.of(0, 0), yesterdayHasSchedule = true))
        assertTrue(shouldFallbackToYesterday(LocalTime.of(0, 30), yesterdayHasSchedule = true))
        assertTrue(shouldFallbackToYesterday(LocalTime.of(5, 59), yesterdayHasSchedule = true))
    }

    @Test
    fun fallback_outsideLateNightWindow_staysToday() {
        assertFalse(shouldFallbackToYesterday(LocalTime.of(6, 0), yesterdayHasSchedule = true))
        assertFalse(shouldFallbackToYesterday(LocalTime.of(12, 0), yesterdayHasSchedule = true))
        assertFalse(shouldFallbackToYesterday(LocalTime.of(23, 59), yesterdayHasSchedule = true))
    }

    @Test
    fun fallback_noYesterdaySchedule_staysToday() {
        assertFalse(shouldFallbackToYesterday(LocalTime.of(1, 0), yesterdayHasSchedule = false))
    }

    // ── ③ 「跨午夜」看班次自身，不看打卡时间 ─────────────────────────────────

    @Test
    fun crossMidnightShift_isJudgedByTheShiftItself() {
        assertTrue(CalcUtils.isCrossMidnightShift("20:30", "08:30"))
        assertTrue(CalcUtils.isCrossMidnightShift("22:00", "06:00"))
        // 纯白班：即使补录的打卡时间早于班次结束（16:00 < 17:00），也不算跨午夜
        assertFalse(CalcUtils.isCrossMidnightShift("08:00", "17:00"))
        assertFalse(CalcUtils.isCrossMidnightShift("09:00", "18:00"))
        // 时间缺失/非法 -> 不判跨午夜
        assertFalse(CalcUtils.isCrossMidnightShift("", "17:00"))
        assertFalse(CalcUtils.isCrossMidnightShift("08:00", ""))
    }
}