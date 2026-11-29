// app/src/main/java/com/schedulecalendar/app/widget/GlanceSessionError.kt
package com.schedulecalendar.app.widget

import kotlinx.coroutines.CancellationException

/**
 * Glance「会话被取消」竞态异常的判定 —— 供本包所有 Glance 组件共用。
 *
 * 背景：Glance 每次收到新的 widget 更新请求时，会取消上一轮 composition，
 * 上一轮 `provideContent` 随即抛 [CancellationException]
 * （Glance 自己的契约，见 `ContentReceiver.provideContent` 注释：
 *  "the previous call will throw CancellationException and the new content will replace it"）。
 * 这是**预期的竞态**（后续 update 会覆盖结果），并非渲染失败。
 *
 * ## 措辞会随 Compose 版本变，两个都要认
 * - 旧（Compose ≤ 1.7）：`IllegalStateException("The coroutine scope left the composition")`
 * - 新（Compose 1.8+；本项目 compose-bom 2026.11.01 → runtime 1.13）：
 *   `androidx.compose.runtime.ExitedCompositionCancellationException`
 *   （"The coroutine was canceled because it left the composition"）
 *   —— 它继承 `PlatformOptimizedCancellationException` → [CancellationException]
 *      （JVM 上即 `java.util.concurrent.CancellationException`，本身是 `IllegalStateException` 的子类），
 *      且覆写了 `fillInStackTrace()` → **日志里只有一行、没有 at 栈帧**（现场日志实证）。
 *
 * 2026-11-30 现场日志实证（256 版导出）：里面 3 条 E **全是**这条误报 ——
 * 旧判据只认旧措辞，新措辞匹配不上 → 预期的会话替换被记成了「渲染失败」。
 * E 级是现场诊断的「真错误」信号，被这类噪音占满就等于废了
 * （同 `LoggingConventionTest` 里「备份失败被误报」是同一类问题）。
 *
 * 为什么要专门区分：把它按 E 级记录，会让 E 级失去"真错误"的含义 ——
 * 真出问题时反而被这类噪音淹没（正是「狼来了」）。
 * 因此约定：**预期竞态 → D 级**（release 下由 DIAGNOSTIC_LOGS 门控整体剔除，零开销），
 * **真正的渲染失败 → E 级**（release 下必留）。
 *
 * @see ScheduleGlanceWidget（2x1 打卡）
 * @see CalendarGlanceWidget（3x3 日历）
 * @see Calendar3x4GlanceWidget（3x4 日历）
 */
internal fun Throwable.isGlanceSessionCancelled(): Boolean {
    // Glance 的契约：同一 widget 的新一轮内容会取消上一轮 provideContent → 抛 CancellationException。
    // 「是取消」就说明不是渲染失败（无论是会话被替换，还是我们自己的协程被取消）。
    if (this is CancellationException) return true
    // 兜底：按措辞匹配（覆盖旧版 Compose 的 IllegalStateException 措辞及其它等价变体）。
    // 新旧措辞都含 "left the composition" 子串，一句即可同时覆盖。
    return message?.contains("left the composition", ignoreCase = true) == true
}
