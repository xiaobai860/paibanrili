// app/src/main/java/com/schedulecalendar/app/widget/ScheduleGlanceWidget.kt
@file:Suppress("RestrictedApi") // Glance 1.2.0 误将 ColorProvider 标为同 library group 限制，此处为已知问题的官方推荐绕过方式

package com.schedulecalendar.app.widget

import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.os.Handler
import android.os.Looper
import android.widget.Toast
import com.schedulecalendar.app.domain.util.DateFormats
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.edit
import androidx.glance.*
import androidx.glance.action.ActionParameters
import androidx.glance.action.actionParametersOf
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetManager
import androidx.glance.appwidget.action.ActionCallback
import androidx.glance.appwidget.action.actionRunCallback
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.provideContent
import androidx.glance.layout.*
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import androidx.glance.unit.ColorProvider
import com.google.gson.Gson
import com.schedulecalendar.app.domain.util.AppLog
import com.schedulecalendar.app.domain.util.LogTags
import com.google.gson.annotations.SerializedName
import com.schedulecalendar.app.domain.model.*
import java.time.LocalDate
import java.time.LocalTime
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import com.schedulecalendar.app.data.repository.ScheduleRepository
import com.schedulecalendar.app.data.repository.ShiftRepository
import com.schedulecalendar.app.data.repository.ShiftStatusRepository
import com.schedulecalendar.app.reminder.ReminderScheduler
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.time.Duration.Companion.milliseconds

// ── 打开小组件样式配置页 ──────────────────────────────────────────
class OpenWidgetConfigAction : ActionCallback {
    companion object { val KEY_TYPE = ActionParameters.Key<String>("widget_type") }
    override suspend fun onAction(
        context: Context,
        glanceId: GlanceId,
        parameters: ActionParameters
    ) {
        val type = parameters[KEY_TYPE] ?: return
        val intent = Intent(context, WidgetConfigActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            putExtra("widget_type", type)
        }
        context.startActivity(intent)
    }
}

/** 2x1 打卡组件手动刷新：回源数据库重新计算并写入数据 */
class RefreshScheduleWidgetAction : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        performManualRefresh(context)
    }
}

// ── 快捷打卡小组件数据模型 ──────────────────────────────────────────

data class ClockInWidgetData(
    @SerializedName("shiftName") val shiftName: String = "",
    @SerializedName("startTime") val startTime: String = "",
    @SerializedName("endTime") val endTime: String = "",
    @SerializedName("tomorrowShiftName") val tomorrowShiftName: String = "",
    @SerializedName("tomorrowStatusName") val tomorrowStatusName: String = "",
    @SerializedName("actualStartTime") val actualStartTime: String = "",
    @SerializedName("actualEndTime") val actualEndTime: String = "",
    @SerializedName("shiftColor") val shiftColor: String = "#059669",
    @SerializedName("statusName") val statusName: String = "",
    // ── 附加状态时间段（内置班次+附加状态场景的打卡与显示）──
    @SerializedName("statusStartTime") val statusStartTime: String = "",
    @SerializedName("statusEndTime") val statusEndTime: String = "",
    // ── 新增：打卡按钮规则控制字段 ──
    @SerializedName("shiftId") val shiftId: String = "",
    @SerializedName("isBuiltInShift") val isBuiltInShift: Boolean = false,
    @SerializedName("appliedStatusId") val appliedStatusId: String = "",
    @SerializedName("isBuiltInStatus") val isBuiltInStatus: Boolean = false,
    @SerializedName("showClockIn") val showClockIn: Boolean = false,
    @SerializedName("showClockOut") val showClockOut: Boolean = false,
    @SerializedName("hasClockIn") val hasClockIn: Boolean = false,
    @SerializedName("hasClockOut") val hasClockOut: Boolean = false,
    @SerializedName("clockInDate") val clockInDate: String = "",
    @SerializedName("widgetClockInTime") val widgetClockInTime: String = "",
    @SerializedName("widgetClockOutTime") val widgetClockOutTime: String = "",
    /** S1：休息/调休且无附加状态时第二行显示的文案 */
    @SerializedName("restMessage") val restMessage: String = "",
    /** 2x1 第三行：跨天班次提醒文案（夜班提醒规则，含「明天：xx」兜底格式）；空 = 不显示 */
    @SerializedName("nextShiftFooter") val nextShiftFooter: String = ""
)

// ── 存储键 ──────────────────────────────────────────────────

private const val WIDGET_DATA_PREFS = "widget_action_data_prefs"
private const val KEY_WIDGET_JSON = "widget_json"

/** 打卡后兜底补刷延迟：等过桌面「交互窗口期」再补一次单路更新（毫秒） */
private const val WIDGET_FALLBACK_RESYNC_DELAY_MS = 1200L

// ── 快捷打卡 Glance 小组件 ─────────────────────────────────────────

class ScheduleGlanceWidget : GlanceAppWidget() {

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        // 组合期异常会被 Glance 框架捕获并保留上一次快照（不会崩进程），
        // 但仍记录日志便于排查渲染失败原因。
        //
        // ⚠️ 刻意**不用 runCatching**：它会把 CancellationException 一并吞掉 → 破坏取消语义
        // （Glance 的契约是「上一轮 provideContent 抛 CancellationException，交给协程的结构化并发」），
        // 吞掉会让组合停在「静默不发布」状态、且现场日志里一条都看不到。
        try {
            provideContent { ClockInWidgetContent() }
        } catch (e: CancellationException) {
            // 预期竞态：session 被替换 → 旧组合被销毁 → 组合内协程被取消
            // （Compose 1.8+ 为 ExitedCompositionCancellationException：
            //   "The coroutine was canceled because it left the composition"）。
            // → D 级（release 下由 DIAGNOSTIC_LOGS 剔除，零噪音），并**原样抛出**。
            AppLog.d(
                LogTags.SCHEDULE_GLANCE_WIDGET,
                "provideGlance session replaced (expected): ${e.message}"
            )
            throw e
        } catch (e: Throwable) {
            if (e.isGlanceSessionCancelled()) {
                // 旧版 Compose 的等价措辞（不是 CancellationException）→ 同样只是预期竞态
                AppLog.d(
                    LogTags.SCHEDULE_GLANCE_WIDGET,
                    "provideGlance session cancelled (expected): ${e.message}"
                )
            } else {
                AppLog.e(LogTags.SCHEDULE_GLANCE_WIDGET, "provideGlance failed", e)
            }
        }
    }

    companion object {
        suspend fun updateWidgetData(context: Context, data: ClockInWidgetData, allowSkipUnchanged: Boolean = false) {
            val json = Gson().toJson(data)
            val todayStr = DateFormats.date(LocalDate.now())
            // P1：周期性后台同步「内容未变且今天已推送过」才跳过；跨天强制推一次，
            // 保证 HOLIDAY 模式的节假日倒计时（组合期按今天现算）等按天内容准时更新。
            // 交互路径（编辑/打卡/后台兜底/手动刷新）传 allowSkipUnchanged=false 强制推送。
            if (allowSkipUnchanged && json == lastPushedClockInJson && lastPushedClockInDay == todayStr) {
                AppLog.d(LogTags.WIDGET_SYNC, "2x1 update skipped (unchanged)")
                return
            }
            // 打卡时间真值统一来自数据库（由 CalendarViewModel.syncWidget 计算并写入 data），
            // 不再使用独立的 clock_in_widget_prefs 存储，避免两套机制数据不一致。
            // 保存到 SharedPreferences，供 content 与 ActionCallback 读取
            context.getSharedPreferences(WIDGET_DATA_PREFS, Context.MODE_PRIVATE)
                .edit { putString(KEY_WIDGET_JSON, json) }
            val widget = ScheduleGlanceWidget()
            val manager = GlanceAppWidgetManager(context)
            manager.getGlanceIds(ScheduleGlanceWidget::class.java).forEach { glanceId ->
                widget.updateSerialized(context, glanceId)
            }
            lastPushedClockInJson = json
            lastPushedClockInDay = todayStr
        }
    }
}



// ── Widget 上班打卡动作 ──────────────────────────────────────────

/**
 * 解析打卡应写入的目标日期。
 *
 * ## 规则（2026-12-07 修正）
 * - `clockInDate` 为**今天** → 写今天（常规）。
 * - `clockInDate` 为**昨天** → 写昨天。
 *   ⚠️ **旧实现要求「昨天且该班次跨午夜」才写昨天，否则返回 null → 走兜底写今天**，
 *   于是「D+1 凌晨补打 D 的**白班**下班卡」会写进 **D+1** ⇒ **D+1 的白班凭空多出一个下班卡**，
 *   而 D 该有的下班卡仍然是空的（用户 2026-12-07 现场反馈）。
 *   根因是把「**这张卡属于哪一天**」错当成了「**这个班次是否跨午夜**」——
 *   组件上显示的那张卡，其归属日就是 `data.clockInDate`，与班次是否跨午夜无关。
 * - **更早的日期（陈旧组件数据）** → 返回 null，由调用方走「写今天」兜底，
 *   避免把打卡误写进几天前的历史记录。
 *
 * 内部开放给守护单测直接校验（纯函数、无副作用）。
 */
internal fun resolveClockTargetDate(data: ClockInWidgetData): String? {
    val clockInDate = data.clockInDate
    if (clockInDate.isBlank()) return null
    val today = LocalDate.now()
    val todayStr = DateFormats.date(today)
    if (clockInDate == todayStr) return todayStr
    val yesterdayStr = DateFormats.date(today.minusDays(1))
    if (clockInDate == yesterdayStr) return clockInDate
    return null
}

/**
 * 兜底打卡的归属日：**凌晨时段且昨天有排班 → 昨天**；否则今天。
 *
 * ⚠️ 不能无条件用 `LocalDate.now()`：跨零点（00:00~05:59）补打**昨天**班次的下班卡时，
 * 会写进**今天** ⇒ 今天的白班凭空多出一个下班卡，而昨天该有的下班卡仍是空的
 * （用户 2026-12-07 现场反馈）。
 *
 * @param scheduleRepo 排班记录仓库（用于查昨天是否有排班）
 * @param today        今天
 * @param now          当前时刻（决定是否处于凌晨窗口）
 */
internal suspend fun resolveFallbackTargetDate(
    scheduleRepo: ScheduleRepository,
    today: LocalDate,
    now: LocalTime
): String {
    val todayStr = DateFormats.date(today)
    if (!now.isLateNightWindow()) return todayStr
    val yesterdayStr = DateFormats.date(today.minusDays(1))
    val yRec = scheduleRepo.getByDate(yesterdayStr)
    val hasYesterdaySchedule = yRec?.shiftId != null
    return if (shouldFallbackToYesterday(now, hasYesterdaySchedule)) yesterdayStr else todayStr
}

/**
 * 是否应把这次打卡回退到昨天（纯函数，供守护单测）。
 *
 * 判定：凌晨窗口（00:00~05:59）**且**昨天确有排班。
 * 凌晨窗口取 06:00 为界：白班最早一般 06:00 前后开始，此时补打昨天的班次才合理。
 *
 * @param now                  当前时刻
 * @param yesterdayHasSchedule 昨天是否有排班（`ScheduleRecord.shiftId != null`）
 */
internal fun shouldFallbackToYesterday(now: LocalTime, yesterdayHasSchedule: Boolean): Boolean =
    now.hour < FALLBACK_LATE_NIGHT_END_HOUR && yesterdayHasSchedule

/** 凌晨窗口结束小时（不含 ⇒ 06:00 起不再回退到昨天） */
private const val FALLBACK_LATE_NIGHT_END_HOUR = 6

/** 是否处于凌晨窗口（00:00~05:59） */
private fun LocalTime.isLateNightWindow(): Boolean = hour < FALLBACK_LATE_NIGHT_END_HOUR

class WidgetClockInAction : ActionCallback {
    override suspend fun onAction(
        context: Context,
        glanceId: GlanceId,
        parameters: ActionParameters
    ) {
        val now = LocalTime.now()
        val currentTime = "%02d:%02d".format(now.hour, now.minute)

        // 读取 widget 数据
        val prefsJson = context.getSharedPreferences(WIDGET_DATA_PREFS, Context.MODE_PRIVATE)
            .getString(KEY_WIDGET_JSON, "") ?: ""
        val data = runCatching { Gson().fromJson(prefsJson, ClockInWidgetData::class.java) }
            .getOrElse { ClockInWidgetData() }

        // B1：跨午夜夜班仍在打卡区间内时写入该班次所属日（昨天），而非今天的新班次；
        // 仅当目标日为「今天」或「昨天的跨午夜班次」才写入，其它（陈旧数据）走写今天兜底。
        val targetDate = resolveClockTargetDate(data)
        if (targetDate == null) {
            fallbackClock(context, true)
            return
        }
        val isBuiltInShift = data.isBuiltInShift
        val hasCustomStatus = data.appliedStatusId.isNotBlank() && !data.isBuiltInStatus
        val hasBuiltInStatus = data.appliedStatusId.isNotBlank() && data.isBuiltInStatus

        // 持久化到数据库（widget 数据真值统一来自 ScheduleRecord）
        // ⚠️ 必须区分「取消」与「真失败」：
        //   · CancellationException（Glance session 被替换 → 落库中途被取消）**不是失败**，
        //     按项目规范原样抛出（不吞取消）；此时**不能**弹「已打卡」—— 否则打卡根本没落库，
        //     用户却看到「已打卡成功」，表现为「点了没反应」还被误导。
        //   · 其它异常 = 真失败 → 记 E 级，且**明确提示失败**（绝不弹假成功）。
        var saved = false
        try {
            val entryPoint = EntryPointAccessors.fromApplication(
                context.applicationContext, WidgetClockEntryPoint::class.java
            )
            val scheduleRepo = entryPoint.scheduleRepository()
            val shiftRepo = entryPoint.shiftRepository()

            var record = scheduleRepo.getByDate(targetDate) ?: ScheduleRecord(targetDate)

            if (isBuiltInShift && (hasCustomStatus || hasBuiltInStatus)) {
                // S3：休息/调休 + 附加状态 → 写入附加状态开始时间（需求 §3.3）
                val newStatus = record.appliedStatus?.copy(startTime = currentTime)
                    ?: AppliedStatus(data.appliedStatusId, startTime = currentTime)
                record = record.copy(appliedStatus = newStatus)
            } else if (!isBuiltInShift && hasBuiltInStatus) {
                // S4：正常班 + 请假/调休 → 写实际上班时间 + 重算附加状态时间段（需求 §3.5）
                record = record.copy(actualStartTime = currentTime)
                val shift = record.shiftId?.let { id -> shiftRepo.getById(id) }
                if (shift != null) {
                    val grain = entryPoint.calcInputResolver().inputsFor(targetDate).attend.overtimeGranMin
                    record = applyS4StatusRange(record, shift, grain)
                }
            } else {
                // S2 / S5（按 S2 处理）：写实际上班时间
                record = record.copy(actualStartTime = currentTime)
            }

            scheduleRepo.save(record)
            saved = true
        } catch (e: CancellationException) {
            // Glance session 被替换 → 落库中途被取消：不是失败，原样抛出（不吞取消）
            AppLog.d(LogTags.WIDGET_CLOCK_IN_ACTION, "clockIn cancelled before saved: ${e.message}")
            throw e
        } catch (e: Exception) {
            AppLog.e(LogTags.WIDGET_CLOCK_IN_ACTION, "clockIn save failed", e)
        }

        // 打卡反馈：Toast 即时提示（组件自身重渲染为主要反馈，Toast 作补充；
        // 注：部分 OEM（含 OPPO/ColorOS）会拦截后台 Toast，届时以组件按钮态变化为准）。
        // 刷新小组件：数据落库后由 ScheduleApp 全局变更信号自动触发同步（避免动作内多次 update 被桌面丢弃）
        Handler(Looper.getMainLooper()).postDelayed({
            Toast.makeText(
                context,
                if (saved) "已打上班卡 $currentTime" else "上班卡未保存成功，请重试",
                Toast.LENGTH_SHORT
            ).show()
        }, 500)
        // 兜底：信号同步可能落在桌面「交互窗口期」被丢弃，延迟补一次单路更新
        widgetFallbackScope.launch {
            delay(WIDGET_FALLBACK_RESYNC_DELAY_MS.milliseconds)
            // 去重：若刚才已有一次成功的全量同步（如 changeSignal 已刷新），跳过本次兜底，避免每次打卡都双跑
            if (recentWidgetSyncWithin(WIDGET_FALLBACK_RESYNC_DELAY_MS)) return@launch
            runCatching { syncAllWidgets(context.applicationContext) }
        }
    }

    private suspend fun fallbackClock(context: Context, isClockIn: Boolean) {
        val today = LocalDate.now()
        val now = LocalTime.now()
        val currentTime = "%02d:%02d".format(now.hour, now.minute)

        // 无 widget 数据兜底：写入**归属日**的数据库记录
        runCatching {
            val entryPoint = EntryPointAccessors.fromApplication(
                context.applicationContext, WidgetClockEntryPoint::class.java
            )
            val scheduleRepo = entryPoint.scheduleRepository()
            val targetDate = resolveFallbackTargetDate(scheduleRepo, today, now)
            val record = scheduleRepo.getByDate(targetDate) ?: ScheduleRecord(targetDate)
            val updated = if (isClockIn) record.copy(actualStartTime = currentTime)
                else record.copy(actualEndTime = currentTime)
            scheduleRepo.save(updated)
        }.onFailure { e ->
            // ⚠️ 兜底路径原来完全静默（runCatching 不带 onFailure）→ 打卡丢了现场零日志，
            //    无从排查「点了没反应」。这里补 E 级日志。
            // ⚠️ 取消不是失败：Glance session 被替换导致的取消要原样抛出（否则会吞掉取消语义）。
            if (e is CancellationException) throw e
            // ⚠️ TAG 必须是 LogTags 里的**纯常量**（不能写条件表达式）→ 分两个分支各写一次
            if (isClockIn) {
                AppLog.e(LogTags.WIDGET_CLOCK_IN_ACTION, "clock fallback save failed", e)
            } else {
                AppLog.e(LogTags.WIDGET_CLOCK_OUT_ACTION, "clock fallback save failed", e)
            }
        }        // 全局变更信号会自动触发同步；Toast 作即时反馈（后台可能被部分 OEM 拦截，以组件重渲染为准）
        // ⚠️ 必须切主线程：ActionCallback.onAction 由 Glance 后台线程派发，而 Toast 内部的
        // Handler 绑定的是创建它的 Looper → 在无 Looper 的后台线程调用会抛 RuntimeException
        // （同文件 L244/L341 的写法也是先切主线程）。
        withContext(Dispatchers.Main) {
            Toast.makeText(context, "已打卡 $currentTime", Toast.LENGTH_SHORT).show()
        }
    }
}

// ── Widget 下班打卡动作 ──────────────────────────────────────────

class WidgetClockOutAction : ActionCallback {
    override suspend fun onAction(
        context: Context,
        glanceId: GlanceId,
        parameters: ActionParameters
    ) {
        val now = LocalTime.now()
        val currentTime = "%02d:%02d".format(now.hour, now.minute)

        // 读取 widget 数据
        val prefsJson = context.getSharedPreferences(WIDGET_DATA_PREFS, Context.MODE_PRIVATE)
            .getString(KEY_WIDGET_JSON, "") ?: ""
        val data = runCatching { Gson().fromJson(prefsJson, ClockInWidgetData::class.java) }
            .getOrElse { ClockInWidgetData() }

        // B1：同上班卡——跨午夜夜班写其所属日；仅「今天」或「昨天的跨午夜班次」才写入，其余走写今天兜底。
        val targetDate = resolveClockTargetDate(data)
        if (targetDate == null) {
            fallbackClock(context, false)
            return
        }
        val isBuiltInShift = data.isBuiltInShift
        val hasCustomStatus = data.appliedStatusId.isNotBlank() && !data.isBuiltInStatus
        val hasBuiltInStatus = data.appliedStatusId.isNotBlank() && data.isBuiltInStatus

        // 持久化到数据库（widget 数据真值统一来自 ScheduleRecord）
        // ⚠️ 必须区分「取消」与「真失败」：
        //   · CancellationException（Glance session 被替换 → 落库中途被取消）**不是失败**，
        //     按项目规范原样抛出（不吞取消）；此时**不能**弹「已打卡」—— 否则打卡根本没落库，
        //     用户却看到「已打卡成功」，表现为「点了没反应」还被误导。
        //   · 其它异常 = 真失败 → 记 E 级，且**明确提示失败**（绝不弹假成功）。
        var saved = false
        try {
            val entryPoint = EntryPointAccessors.fromApplication(
                context.applicationContext, WidgetClockEntryPoint::class.java
            )
            val scheduleRepo = entryPoint.scheduleRepository()
            val shiftRepo = entryPoint.shiftRepository()

            var record = scheduleRepo.getByDate(targetDate) ?: ScheduleRecord(targetDate)

            if (isBuiltInShift && (hasCustomStatus || hasBuiltInStatus)) {
                // S3：休息/调休 + 附加状态 → 写入附加状态结束时间（需求 §3.3，支持跨天加班）
                val newStatus = record.appliedStatus?.copy(endTime = currentTime)
                    ?: AppliedStatus(data.appliedStatusId, endTime = currentTime)
                record = record.copy(appliedStatus = newStatus)
            } else if (!isBuiltInShift && hasBuiltInStatus) {
                // S4：正常班 + 请假/调休 → 写实际下班时间 + 重算附加状态时间段（需求 §3.5）
                record = record.copy(actualEndTime = currentTime)
                val shift = record.shiftId?.let { id -> shiftRepo.getById(id) }
                if (shift != null) {
                    val grain = entryPoint.calcInputResolver().inputsFor(targetDate).attend.overtimeGranMin
                    record = applyS4StatusRange(record, shift, grain)
                }
            } else {
                // S2 / S5（按 S2 处理）：写实际下班时间（允许未打上班卡直接打下班卡）
                record = record.copy(actualEndTime = currentTime)
            }

            scheduleRepo.save(record)
            saved = true
        } catch (e: CancellationException) {
            // Glance session 被替换 → 落库中途被取消：不是失败，原样抛出（不吞取消）
            AppLog.d(LogTags.WIDGET_CLOCK_OUT_ACTION, "clockOut cancelled before saved: ${e.message}")
            throw e
        } catch (e: Exception) {
            AppLog.e(LogTags.WIDGET_CLOCK_OUT_ACTION, "clockOut save failed", e)
        }

        // 打卡反馈：Toast 即时提示（组件自身重渲染为主要反馈，Toast 作补充；
        // 注：部分 OEM（含 OPPO/ColorOS）会拦截后台 Toast，届时以组件按钮态变化为准）。
        // 刷新小组件：数据落库后由 ScheduleApp 全局变更信号自动触发同步
        Handler(Looper.getMainLooper()).postDelayed({
            Toast.makeText(
                context,
                if (saved) "已打下班卡 $currentTime" else "下班卡未保存成功，请重试",
                Toast.LENGTH_SHORT
            ).show()
        }, 500)
        // 兜底：信号同步可能落在桌面「交互窗口期」被丢弃，延迟补一次单路更新
        widgetFallbackScope.launch {
            delay(WIDGET_FALLBACK_RESYNC_DELAY_MS.milliseconds)
            // 去重：若刚才已有一次成功的全量同步（如 changeSignal 已刷新），跳过本次兜底，避免每次打卡都双跑
            if (recentWidgetSyncWithin(WIDGET_FALLBACK_RESYNC_DELAY_MS)) return@launch
            runCatching { syncAllWidgets(context.applicationContext) }
        }
    }

    private suspend fun fallbackClock(context: Context, isClockIn: Boolean) {
        val today = LocalDate.now()
        val now = LocalTime.now()
        val currentTime = "%02d:%02d".format(now.hour, now.minute)

        // 无 widget 数据兜底：写入**归属日**的数据库记录
        runCatching {
            val entryPoint = EntryPointAccessors.fromApplication(
                context.applicationContext, WidgetClockEntryPoint::class.java
            )
            val scheduleRepo = entryPoint.scheduleRepository()
            val targetDate = resolveFallbackTargetDate(scheduleRepo, today, now)
            val record = scheduleRepo.getByDate(targetDate) ?: ScheduleRecord(targetDate)
            val updated = if (isClockIn) record.copy(actualStartTime = currentTime)
                else record.copy(actualEndTime = currentTime)
            scheduleRepo.save(updated)
        }.onFailure { e ->
            // ⚠️ 兜底路径原来完全静默（runCatching 不带 onFailure）→ 打卡丢了现场零日志，
            //    无从排查「点了没反应」。这里补 E 级日志。
            // ⚠️ 取消不是失败：Glance session 被替换导致的取消要原样抛出（否则会吞掉取消语义）。
            if (e is CancellationException) throw e
            // ⚠️ TAG 必须是 LogTags 里的**纯常量**（不能写条件表达式）→ 分两个分支各写一次
            if (isClockIn) {
                AppLog.e(LogTags.WIDGET_CLOCK_IN_ACTION, "clock fallback save failed", e)
            } else {
                AppLog.e(LogTags.WIDGET_CLOCK_OUT_ACTION, "clock fallback save failed", e)
            }
        }        // 全局变更信号会自动触发同步；Toast 作即时反馈（后台可能被部分 OEM 拦截，以组件重渲染为准）
        // ⚠️ 必须切主线程：ActionCallback.onAction 由 Glance 后台线程派发，而 Toast 内部的
        // Handler 绑定的是创建它的 Looper → 在无 Looper 的后台线程调用会抛 RuntimeException
        // （同文件 L244/L341 的写法也是先切主线程）。
        withContext(Dispatchers.Main) {
            Toast.makeText(context, "已打卡 $currentTime", Toast.LENGTH_SHORT).show()
        }
    }
}

// ── 小组件 UI 内容 ─────────────────────────────────────────────────

/** 将十六进制颜色字符串转为 androidx.compose.ui.graphics.Color（含深色模式适配） */
private fun parseShiftColor(hex: String, isDark: Boolean): Color {
    val h = hex.removePrefix("#")
    val lightColor = if (h.length >= 6) {
        val r = h.substring(0, 2).toIntOrNull(16) ?: 0x05
        val g = h.substring(2, 4).toIntOrNull(16) ?: 0x96
        val b = h.substring(4, 6).toIntOrNull(16) ?: 0x69
        Color(r / 255f, g / 255f, b / 255f, 1f)
    } else Color(0xFF059669)
    return if (isDark) lightColor.copy(alpha = 0.85f) else lightColor
}

/** 根据深色模式选择颜色 */
private fun pickColor(light: Color, dark: Color, isDark: Boolean): ColorProvider {
    return ColorProvider(if (isDark) dark else light)
}

/** 计算下一个法定节假日天数 */
private fun getHolidayCountdownText(): String {
    val today = LocalDate.now()
    val todayStr = DateFormats.date(today)

    // 检查当天是否是法定节假日
    if (HolidayData.isLegalHoliday(todayStr)) {
        val name = HolidayData.getHolidayName(todayStr)
        return if (name != null && name !in listOf("春节补班", "劳动节补班", "端午节补班", "中秋节补班", "国庆节补班"))
            "今天${name}就是！" else "今日停工"
    }

    // 查找下一个最近法定节假日首日
    val (holidayName, daysUntil) = HolidayData.getNextHolidayCountdown(todayStr)
    return if (daysUntil > 0) {
        "距${holidayName}还有${daysUntil}天"
    } else if (daysUntil == 0) {
        "今天${holidayName}就是！"
    } else {
        ""
    }
}

@Suppress("LocalContextConfigurationRead")
@Composable
private fun ClockInWidgetContent() {
    val prefs = LocalContext.current.getSharedPreferences(WIDGET_DATA_PREFS, Context.MODE_PRIVATE)
    val jsonStr = prefs.getString(KEY_WIDGET_JSON, "")
    val data = if (!jsonStr.isNullOrBlank())
        runCatching { Gson().fromJson(jsonStr, ClockInWidgetData::class.java) }
            .getOrElse { ClockInWidgetData() }
    else ClockInWidgetData()

    val context = LocalContext.current

    // 打卡时间统一来自数据库（syncWidget 写入 data.actualStartTime/actualEndTime）
    val actualStart = data.actualStartTime
    val actualEnd = data.actualEndTime

    // 判断打卡状态
    val hasClockIn = actualStart.isNotEmpty()
    val hasClockOut = actualEnd.isNotEmpty()

    // 读取配置的显示模式
    val configPrefs = context.getSharedPreferences(WIDGET_CONFIG_PREFS, Context.MODE_PRIVATE)
    val displayMode = configPrefs.getString(
        KEY_CFG_DISPLAY_MODE, DISPLAY_MODE_SHIFT_TOMORROW
    ) ?: DISPLAY_MODE_SHIFT_TOMORROW
    val textHex = configPrefs.getString(KEY_CFG_TEXT_COLOR, "#FF333333") ?: "#FF333333"
    val bgHex = configPrefs.getString(KEY_CFG_BG_COLOR, "#FFFFFFFF") ?: "#FFFFFFFF"
    val bgTransparency = configPrefs.getFloat(KEY_CFG_SCHEDULE_BG_TRANSPARENCY,
        configPrefs.getFloat(KEY_CFG_BG_TRANSPARENCY, 0.0f))
    val bgAlpha = 1.0f - bgTransparency  // 0%=不透明，100%=全透明
    val utc = hexToWidgetColor(textHex, Color(0xFF333333))
    val ubg = hexToWidgetColor(bgHex, Color.White).copy(alpha = bgAlpha)
    // 检测深色模式
    val isDark = (context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
    // 深色模式文字
    val utcDark = hexToWidgetColor(textHex, Color(0xFFE0E0E0)).copy(alpha = bgAlpha.coerceAtLeast(0.5f))

    // 解析班次颜色
    val shiftColor = parseShiftColor(data.shiftColor, isDark)

    // 显示时间：已打卡显示实际时间，否则显示班次时间
    val displayStart = actualStart.ifEmpty { data.startTime }
    val displayEnd = actualEnd.ifEmpty { data.endTime }

    // 内置班次（休息/调休）+ 附加状态（内置或自定义）：打卡与显示均以附加状态时间段为准
    val isBuiltInWithStatus = data.isBuiltInShift && data.appliedStatusId.isNotBlank()
    val statusTimeText = when {
        data.statusStartTime.isNotEmpty() && data.statusEndTime.isNotEmpty() ->
            "${data.statusStartTime}–${data.statusEndTime}"
        data.statusStartTime.isNotEmpty() -> data.statusStartTime
        data.statusEndTime.isNotEmpty() -> data.statusEndTime
        else -> "未设置时间段"
    }
    val timeText = if (isBuiltInWithStatus) statusTimeText else "$displayStart–$displayEnd"
    val hasTimeContent = isBuiltInWithStatus || data.startTime.isNotEmpty() || data.endTime.isNotEmpty()

    // === 新外观 2x1 V4 (返回 3 行 defaultWeight 等分高度布局) ===

    Box(
        modifier = GlanceModifier
            .fillMaxSize()
            .background(ColorProvider(ubg))
            .cornerRadius(6.dp),
        contentAlignment = Alignment.TopStart
    ) {
        Column(
            modifier = GlanceModifier
                .fillMaxSize()
                .padding(horizontal = 10.dp, vertical = 4.dp)
        ) {
            // 第一行：班次徽章 + 附加状态名 + 齿轮（设置入口）
            Row(
                modifier = GlanceModifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = GlanceModifier
                        .background(ColorProvider(shiftColor.copy(alpha = 0.18f * bgAlpha)))
                        .cornerRadius(4.dp)
                        .padding(horizontal = 6.dp, vertical = 1.dp)
                        .clickable(actionRunCallback<OpenAppAction>())
                ) {
                    Text(
                        text = data.shiftName.ifEmpty { "今日无排班" },
                        style = if (data.shiftName.isNotEmpty())
                            TextStyle(
                                color = if (isDark) ColorProvider(shiftColor.copy(alpha = 0.95f)) else ColorProvider(shiftColor),
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Bold
                            )
                        else
                            TextStyle(
                                color = pickColor(utc.copy(alpha = 0.55f), utcDark.copy(alpha = 0.55f), isDark),
                                fontSize = 12.sp
                            ),
                        maxLines = 1
                    )
                }
                if (data.statusName.isNotEmpty()) {
                    Text(
                        text = "\u00b7 ${data.statusName}",
                        style = TextStyle(
                            color = pickColor(Color(0xFFF97316), Color(0xFFFB923C), isDark),
                            fontSize = 12.sp
                        ),
                        maxLines = 1,
                        modifier = GlanceModifier.padding(start = 4.dp).defaultWeight()
                    )
                } else {
                    Spacer(modifier = GlanceModifier.defaultWeight())
                }
                Spacer(modifier = GlanceModifier.width(4.dp))
                WidgetIcon(
                    context = context,
                    resId = com.schedulecalendar.app.R.drawable.ic_widget_gear,
                    color = if (isDark) utcDark.copy(alpha = 0.4f) else utc.copy(alpha = 0.4f),
                    modifier = GlanceModifier
                        .size(18.dp)
                        .clickable(
                            actionRunCallback<OpenWidgetConfigAction>(
                                parameters = actionParametersOf(OpenWidgetConfigAction.KEY_TYPE to WIDGET_TYPE_SCHEDULE)
                            )
                        )
                )
                Spacer(modifier = GlanceModifier.width(2.dp))
                WidgetIcon(
                    context = context,
                    resId = com.schedulecalendar.app.R.drawable.ic_widget_refresh,
                    color = if (isDark) utcDark.copy(alpha = 0.4f) else utc.copy(alpha = 0.4f),
                    modifier = GlanceModifier
                        .size(18.dp)
                        .clickable(actionRunCallback<RefreshScheduleWidgetAction>())
                )
            }

            // 第二行：大号时间 + 打卡按钮（S1 显示休息文案）
            Row(
                modifier = GlanceModifier.fillMaxWidth().defaultWeight(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (data.restMessage.isNotEmpty()) {
                    // S1：休息/调休且无附加状态 → 显示文案，无按钮（需求规则1）
                    Text(
                        text = data.restMessage,
                        style = TextStyle(
                            color = pickColor(utc.copy(alpha = 0.6f), utcDark.copy(alpha = 0.6f), isDark),
                            fontSize = 13.sp
                        ),
                        maxLines = 1,
                        modifier = GlanceModifier.defaultWeight()
                    )
                } else if (hasTimeContent) {
                    val timeColor = when {
                        isBuiltInWithStatus -> when {
                            data.statusEndTime.isNotEmpty() -> pickColor(Color(0xFF10B981), Color(0xFF4ADE80), isDark)
                            data.statusStartTime.isNotEmpty() -> pickColor(Color(0xFFF59E0B), Color(0xFFFBBF24), isDark)
                            else -> pickColor(utc.copy(alpha = 0.6f), utcDark.copy(alpha = 0.6f), isDark)
                        }
                        hasClockIn && !hasClockOut -> pickColor(Color(0xFFF59E0B), Color(0xFFFBBF24), isDark)
                        hasClockOut -> pickColor(Color(0xFF10B981), Color(0xFF4ADE80), isDark)
                        else -> pickColor(utc, utcDark, isDark)
                    }
                    Text(
                        text = timeText,
                        style = TextStyle(color = timeColor, fontSize = 14.sp, fontWeight = FontWeight.Bold),
                        maxLines = 1,
                        modifier = GlanceModifier.defaultWeight()
                    )
                } else {
                    Spacer(modifier = GlanceModifier.defaultWeight())
                }
                val showBtn = data.showClockIn || data.showClockOut
                if (showBtn) {
                    // 内置班次+附加状态：以附加状态时间作为打卡进度；普通班次用实际打卡时间
                    val btnInDone = if (isBuiltInWithStatus) data.statusStartTime.isNotEmpty() else data.hasClockIn
                    val btnOutDone = if (isBuiltInWithStatus) data.statusEndTime.isNotEmpty() else data.hasClockOut
                    val btnLabel: String
                    val btnBgColor: ColorProvider
                    val btnTextColor: ColorProvider
                    val btnAction: ActionCallback
                    when {
                        data.showClockIn && !btnInDone -> {
                            btnLabel = "上班卡"
                            btnBgColor = pickColor(Color(0xFF059669).copy(alpha = 0.18f * bgAlpha), Color(0xFF059669).copy(alpha = 0.30f), isDark)
                            btnTextColor = pickColor(Color(0xFF059669), Color(0xFF4ADE80), isDark)
                            btnAction = WidgetClockInAction()
                        }
                        data.showClockOut && !btnOutDone -> {
                            // 允许未打上班卡直接打下班卡（决策点6，仅 S2 窗口内会出现）
                            btnLabel = "下班卡"
                            btnBgColor = pickColor(Color(0xFFF59E0B).copy(alpha = 0.18f * bgAlpha), Color(0xFFF59E0B).copy(alpha = 0.30f), isDark)
                            btnTextColor = pickColor(Color(0xFFD97706), Color(0xFFFBBF24), isDark)
                            btnAction = WidgetClockOutAction()
                        }
                        else -> {
                            btnLabel = "下班卡"
                            btnBgColor = pickColor(Color(0xFF9CA3AF).copy(alpha = 0.14f * bgAlpha), Color(0xFF9CA3AF).copy(alpha = 0.22f), isDark)
                            btnTextColor = pickColor(Color(0xFF6B7280), Color(0xFF9CA3AF), isDark)
                            btnAction = WidgetClockOutAction()
                        }
                    }
                    Box(
                        modifier = GlanceModifier
                            .padding(start = 0.dp)
                            .fillMaxHeight()
                            .background(btnBgColor)
                            .cornerRadius(6.dp)
                            .padding(start = 2.dp, top = 3.dp, end = 2.dp, bottom = 3.dp)
                            .clickable(actionRunCallback(btnAction::class.java)),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = btnLabel,
                            style = TextStyle(
                                color = btnTextColor, fontSize = 11.sp,
                                fontWeight = FontWeight.Bold
                            ),
                            maxLines = 1
                        )
                    }
                }
            }

            // 第三行：明天班次（含附加状态）/ 跨天夜班提醒 / 节假日倒计时（字号 12sp）
            // nextShiftFooter 由 WidgetSync 按夜班提醒规则生成（「明天晚上/今天晚上/明天晚班/今天晚班/明天：xx」）；
            // 为空时回退旧格式（兼容旧缓存 JSON 缺字段的情况）
            val footerText = when (displayMode) {
                DISPLAY_MODE_SHIFT_HOLIDAY -> getHolidayCountdownText()
                else -> data.nextShiftFooter.ifEmpty {
                    if (data.tomorrowShiftName.isNotEmpty()) {
                        if (data.tomorrowStatusName.isNotEmpty())
                            "明天：${data.tomorrowShiftName} · ${data.tomorrowStatusName}"
                        else "明天：${data.tomorrowShiftName}"
                    } else ""
                }
            }
            if (footerText.isNotEmpty()) {
                Box(
                    modifier = GlanceModifier.fillMaxWidth(),
                    contentAlignment = Alignment.CenterStart
                ) {
                    Text(
                        text = footerText,
                        style = TextStyle(
                            color = if (displayMode == DISPLAY_MODE_SHIFT_HOLIDAY)
                                pickColor(Color(0xFFDC2626), Color(0xFFEF4444), isDark)
                            else
                                pickColor(utc.copy(alpha = 0.6f), utcDark.copy(alpha = 0.6f), isDark),
                            fontSize = 12.sp
                        ),
                        maxLines = 1
                    )
                }
            }
        }
    }
}

/** 点击小组件打开 App */
class OpenAppAction : ActionCallback {
    override suspend fun onAction(
        context: Context,
        glanceId: GlanceId,
        parameters: ActionParameters
    ) {
        val intent = context.packageManager
            .getLaunchIntentForPackage(context.packageName)
            ?.apply { addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) }
        intent?.let { context.startActivity(it) }
    }
}

// ── 判断附加状态是否为内置（调休/请假） ──────────────────────────────

fun isBuiltInStatus(statusId: String): Boolean {
    return statusId == BUILTIN_STATUS_LEAVE || statusId == BUILTIN_STATUS_SWAP
}

// ── Hilt EntryPoint：允许小组件 ActionCallback 访问 Repository ─────

@EntryPoint
@InstallIn(SingletonComponent::class)
interface WidgetClockEntryPoint {
    fun scheduleRepository(): ScheduleRepository
    fun shiftRepository(): ShiftRepository
    fun shiftStatusRepository(): ShiftStatusRepository
    fun calcInputResolver(): com.schedulecalendar.app.data.repository.CalcInputResolver
    fun reminderScheduler(): ReminderScheduler
    fun widgetRefreshScheduler(): WidgetRefreshScheduler
    fun backupManager(): com.schedulecalendar.app.ui.settings.BackupManager
}
