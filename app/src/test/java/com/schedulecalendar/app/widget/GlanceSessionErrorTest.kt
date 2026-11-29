package com.schedulecalendar.app.widget

import kotlinx.coroutines.CancellationException
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 「Glance 会话被取消」判定的守护测试。
 *
 * ## 为什么需要它
 * 2026-11-30 现场日志实证（256 版导出）：日志里 3 条 E **全是**同一条误报 ——
 * Glance 取消上一轮 composition 是**预期竞态**（后一次 update 会覆盖结果），却被记成了
 * 「渲染失败」。根因是 **Compose 换了措辞**：
 * - 旧：`IllegalStateException("The coroutine scope left the composition")`
 * - 新（compose-bom 2026.11.01 → runtime 1.13）：
 *   `ExitedCompositionCancellationException("The coroutine was canceled because it left the composition")`
 *
 * 判据一旦过期，预期的竞态就会以 E 级身份涌进现场日志 → E 级是「真错误」信号，
 * 被噪音占满就等于废了（真出问题时反而被淹没）。
 *
 * 本测试把「认哪些措辞 / 哪些类型」钉死：以后再升级 Compose 换了措辞，
 * `testDebugUnitTest` 立刻失败，而不是等到现场日志里堆满假 E。
 */
class GlanceSessionErrorTest {

    /**
     * 新版 Compose 的措辞（runtime 1.13 实测，也是现场日志里出现的那句）。
     *
     * 注意：Compose 侧该异常是 `ExitedCompositionCancellationException`，
     * 它继承 `CancellationException`（JVM 上 = `java.util.concurrent.CancellationException`），
     * 而后者又是 `IllegalStateException` 的子类 —— 故这里用 IllegalStateException 模拟。
     */
    @Test
    fun newComposeWordingIsTreatedAsExpectedRace() {
        val e = IllegalStateException("The coroutine was canceled because it left the composition")
        assertTrue(
            "新版 Compose 的措辞必须被判定为预期竞态（否则会刷假 E 级日志）",
            e.isGlanceSessionCancelled()
        )
    }

    /** 旧版 Compose 的措辞仍要认（兜底，避免回退 Compose 后又刷假 E） */
    @Test
    fun legacyComposeWordingIsTreatedAsExpectedRace() {
        val e = IllegalStateException("The coroutine scope left the composition")
        assertTrue(
            "旧版 Compose 的措辞必须被判定为预期竞态",
            e.isGlanceSessionCancelled()
        )
    }

    /**
     * Glance 自己的契约：同一 widget 的新一轮内容会取消上一轮 `provideContent`，
     * 抛的就是 [CancellationException]（与措辞无关）→ 任何取消都算预期竞态。
     */
    @Test
    fun cancellationExceptionIsTreatedAsExpectedRace() {
        assertTrue(
            "CancellationException 必须被判定为预期竞态",
            CancellationException("The coroutine was canceled because it left the composition")
                .isGlanceSessionCancelled()
        )
        assertTrue(
            "CancellationException（无文案）同样算预期竞态",
            CancellationException(null).isGlanceSessionCancelled()
        )
    }

    /**
     * **反向断言**：真失败不能被误判成竞态。
     *
     * 误判的代价是「真错误被降级成 D 级」→ release 下 D 级被整体剔除 → 现场日志里
     * 什么都看不到 → 比假 E 更危险。
     */
    @Test
    fun realFailureIsNotTreatedAsExpectedRace() {
        assertFalse(
            "普通异常不能被判定为预期竞态（否则真错误会被降级丢掉）",
            IllegalStateException("render failed").isGlanceSessionCancelled()
        )
        assertFalse(
            "普通异常不能被判定为预期竞态（否则真错误会被降级丢掉）",
            RuntimeException("boom").isGlanceSessionCancelled()
        )
    }
}
