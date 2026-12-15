package com.schedulecalendar.app.domain.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 补录（漏打卡补录）**归属日**的守护测试。
 *
 * ## 背景（用户 2026-12-15 现场反馈）
 * 夜班（20:30→08:30）补录下班卡时：
 *   · 补录 13 号 → 提示「补录成功」，但列表里 13 号**仍显示待补录**；
 *   · 补录 14 号 → 提示「补录成功」→ 列表里 **13 号消失了**，只剩 14 号待补录；
 *   · 再补录 14 号 → 提示「补录成功」→ **14 号仍显示待补录**（永远补不上）。
 *
 * 根因：补录写入用了「班次跨午夜 ⇒ 归属前一天（D-1）」，
 * 而待办列表（`buildTodos`）判定的是 **D 日**那条记录的 `actualEndTime`
 * ⇒ 写入与判定差一天 ⇒ 补录永远补不上，还把下班卡污染到前一天。
 *
 * 现在写入统一走 [CalcUtils.resolveFillTargetDate]（恒等于 D），
 * 本测试守住这条规则，防止「跨午夜挪日期」被再加回来。
 */
class MissedClockFillTargetTest {

    @Test
    fun fillTargetDate_isAlwaysTheGivenDate() {
        assertEquals("2026-12-13", CalcUtils.resolveFillTargetDate("2026-12-13"))
        assertEquals("2026-12-14", CalcUtils.resolveFillTargetDate("2026-12-14"))
    }

    /**
     * 夜班（20:30→08:30）的下班时间落在次日凌晨，
     * 但它属于**班次开始日**这一次班次 ⇒ 补录目标日必须是 D，不能是 D-1。
     */
    @Test
    fun fillTargetDate_nightShiftStaysOnShiftStartDay() {
        val nightShiftStart = "20:30"
        val nightShiftEnd   = "08:30"
        // 前提确认：这个班次确实被判定为跨午夜（说明"看起来该挪"的诱惑确实存在）
        assertEquals(true, CalcUtils.isCrossMidnightShift(nightShiftStart, nightShiftEnd))
        // 但补录归属日仍然必须是传入的那一天（D），不是 D-1
        assertEquals("2026-12-13", CalcUtils.resolveFillTargetDate("2026-12-13"))
    }

    /** 白班补录同样写 D（12-07 曾因「打卡时间 < 班次结束」把白班 16:00 误判成跨午夜） */
    @Test
    fun fillTargetDate_dayShiftUnchanged() {
        assertEquals(false, CalcUtils.isCrossMidnightShift("08:00", "17:00"))
        assertEquals("2026-12-13", CalcUtils.resolveFillTargetDate("2026-12-13"))
    }

    /**
     * 源码级守护：补录函数体内**不得**出现「把归属日往前挪一天」的逻辑。
     *
     * 为什么需要这条：`resolveFillTargetDate` 只是哨兵，若有人绕过它直接在
     * `fillMissedClock` 里写 `LocalDate.parse(date).minusDays(1)`，单测抓不到。
     * ⇒ 这里直接扫源码，把「补录不许挪归属日」钉死在函数体上。
     */
    @Test
    fun fillMissedClock_sourceMustNotShiftTargetDate() {
        val src = readSource(
            "app/src/main/java/com/schedulecalendar/app/ui/calendar/CalendarViewModel.kt",
            "src/main/java/com/schedulecalendar/app/ui/calendar/CalendarViewModel.kt",
            "../app/src/main/java/com/schedulecalendar/app/ui/calendar/CalendarViewModel.kt"
        ) ?: error("找不到 CalendarViewModel.kt（工作目录=" + File(".").absolutePath + "）")

        val start = src.indexOf("fun fillMissedClock(")
        assertTrue("源码里找不到 fillMissedClock", start >= 0)
        // 函数体到下一个成员函数为止
        val rest = src.substring(start + 1)
        val nextFun = rest.indexOf("\n    fun ")
        val body = if (nextFun > 0) rest.substring(0, nextFun) else rest

        assertFalse(
            "补录不得把归属日往前挪一天（夜班下班卡属班次开始日 D，不是 D-1）：" +
                "用户 2026-12-15 反馈「补录提示成功但列表仍待补录、补 14 号反而填掉 13 号」",
            body.contains("minusDays")
        )
        assertFalse(
            "补录不得按「班次跨午夜」改归属日（跨午夜只影响工时归一化，不影响记录归属）：",
            body.contains("isCrossMidnightShift")
        )
    }

    /** 读源码（单测工作目录可能是仓库根，也可能是 app 模块目录 → 多候选路径） */
    private fun readSource(vararg candidates: String): String? {
        for (c in candidates) {
            val f = File(c)
            if (f.isFile) return f.readText()
        }
        return null
    }
}
