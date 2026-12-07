package com.schedulecalendar.app.data.repository

import kotlinx.coroutines.flow.MutableSharedFlow

/**
 * 变更信号统一发送方法。
 *
 * 5 个 Repository 都有同构的 `_changeSignal` + `notifyChanged()`。
 *
 * ## 什么时候会「发射失败」
 * `_changeSignal` 的配置是 `MutableSharedFlow(replay = 1, extraBufferCapacity = 1)`
 * ⇒ 缓冲最多容纳 2 个未消费的值 ⇒ **连续第 3 次 `tryEmit` 返回 false**。
 *
 * ⚠️ **旧注释把原因写成「无 collector / 缓冲满」是不准确的**（2026-12-07 更正）：
 * 「无 collector」时 `tryEmit` 其实**是成功的** —— 值进了 replay 缓存
 * （第 1 次占 replay、第 2 次进 extra 缓冲，第 3 次才满）。
 * 真正的原因只有**缓冲满**，而它又分两种性质完全不同的情形：
 * - **无订阅者**（冷启动时还没人订阅）：正常。值留在 replay 里，后来的订阅者必得最新 ⇒ **不需报警**；
 * - **有订阅者却没消费**：订阅方可能真的漏了一次刷新（界面不更新）⇒ **要保留 W 级线索**。
 *
 * ## 为什么不把日志统一打在这里
 * 这里**只负责发信号，不打日志**，也**刻意不接受 TAG 参数**。
 * 参数化 TAG 会让日志来源绕开 `LogTags` 规范与守护测试
 * （2026-10-26 复审发现：5 个 Repository 曾在这里传 "ShiftRepo" / "ExtraItemRepo"
 * 等硬编码字符串，既不在 `LogTags` 里、值也不等于类名）。
 * 现在改由各 Repository 用自己的 `LogTags.XXX` 常量打日志 → 守护测试可完整覆盖。
 */
internal fun MutableSharedFlow<Unit>.tryNotifyChanged(): Boolean = tryEmit(Unit)

/**
 * 当前是否有订阅者（collector）。
 *
 * 用于区分「信号发射失败」的两种性质：
 * 无订阅者 ⇒ 正常（值留在 replay 缓存，后来的订阅者必得最新）⇒ D 级即可；
 * 有订阅者却没消费 ⇒ 可能真漏了一次刷新 ⇒ 保留 W 级。
 */
internal fun MutableSharedFlow<Unit>.hasActiveCollector(): Boolean = subscriptionCount.value > 0
