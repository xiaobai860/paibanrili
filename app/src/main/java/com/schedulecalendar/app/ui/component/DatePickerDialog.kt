package com.schedulecalendar.app.ui.component

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.commandiron.wheel_picker_compose.core.WheelPickerDefaults
import com.commandiron.wheel_picker_compose.core.WheelTextPicker
import kotlinx.coroutines.delay
import java.time.YearMonth
import kotlin.time.Duration.Companion.seconds

/**
 * 「确定」已点、但库的滚动停稳回调还没到时的等待上限（毫秒）。
 * 超时则按当前值确认（与旧行为一致），避免弹窗卡在"正在确认…"。
 */
internal const val PICKER_CONFIRM_TIMEOUT_MS = 2500L

/**
 * WheelPicker 年/月/日 三列滚轮日期选择弹窗
 * 紧凑布局，最大宽度为屏幕 85%
 *
 * ## 第三方滚轮的固有限制（2026-11-30 现场实证，务必知悉）
 * `com.commandiron.wheel_picker_compose` 的滚轮有两个特性：
 * 1. **只响应拖动，不响应点击** —— 「点」某一项不会有任何反应；
 * 2. **选中值只由异步回调 `onScrollFinished` 送达** —— 库内部状态不向外暴露，
 *    没拖动就没有回调，弹窗只能拿到**打开时的初始值**。
 *
 * 后果：用户没拖动就点「确定」时，弹窗会**原样返回旧值**。日历页曾因此出现
 * 「点确定后日历不跳月、且毫无提示」的现场故障（诊断日志 `month picker confirm: 2026-11` ×4：
 * 点了 4 次确定，返回全是当前月 → 月份没变 → 日历根本没发出跳月请求）。
 *
 * ⇒ 本弹窗这样处理：
 * - **实时预览**：顶部一直显示「已选：X年X月…」，滚轮选没选上**一眼可见**；
 * - **点「确定」的三种情形**：
 *   ① 值已刷新 → 立即确认；
 *   ② 用户拖过、但值还没刷新（滚轮仍在 spring 吸附动画中，库的回调还没来）
 *      → 进入「正在确认…」状态，等库的停稳回调到达后**自动确认**（用户不必点第二次）；
 *   ③ 用户完全没拖 → **与旧行为一致**：按当前值确认（不提示、不阻拦）。
 * - 「用户是否拖过」用 `pointerInput` 的 **Initial pass** 观察指针位移判定
 *   （只观察、不消费事件 → 不影响滚轮手感）；不能用"是否收到过 onScrollFinished"，
 *   因为库在弹窗**首次组合时就会回调一次**（值=初始值）。
 *
 * @param title       弹窗标题
 * @param currentYear 当前选中年份
 * @param currentMonth 当前选中月份（1-12）
 * @param currentDay  当前选中日期（1-31）
 * @param yearList    年份列表
 * @param monthLabels 月份显示标签（12项），为 null 时使用默认 "X月"
 * @param dayLabels   日期显示标签，为 null 时使用默认 "X日"
 * @param onConfirm   确认回调 (year, month, day)
 * @param onDismiss   取消回调
 */
@Composable
fun WheelFullDatePickerDialog(
    title: String,
    currentYear: Int,
    currentMonth: Int,
    currentDay: Int,
    yearList: List<Int>,
    monthLabels: List<String>? = null,
    dayLabels: List<String>? = null,
    /** 非null时覆盖自动计算的最大天数（用于农历等场景） */
    fixedMaxDay: Int? = null,
    onConfirm: (year: Int, month: Int, day: Int) -> Unit,
    onDismiss: () -> Unit
) {
    var snappedYear by remember { mutableIntStateOf(currentYear) }
    var snappedMonth by remember { mutableIntStateOf(currentMonth) }
    var snappedDay by remember { mutableIntStateOf(currentDay) }
    // 「确定」已点、但库的滚动停稳回调还没来 → 等回调到达后**自动确认**（见文件头说明）
    var pendingConfirm by remember { mutableStateOf(false) }
    // 用户是否在滚轮上拖动过（pointerInput Initial pass 观察，不消费事件）
    var userDragged by remember { mutableStateOf(false) }

    // 月份标签
    val mLabels = remember(monthLabels) {
        monthLabels ?: (1..12).map { "${it}月" }
    }
    // 根据当前选中年月计算最大天数（或使用固定值）
    val maxDay = remember(snappedYear, snappedMonth, fixedMaxDay) {
        fixedMaxDay ?: try { YearMonth.of(snappedYear, snappedMonth).lengthOfMonth() } catch (_: Exception) { 30 }
    }
    val dayList = (1..maxDay).toList()
    // 日期标签
    val dLabels = remember(dayLabels, maxDay) {
        dayLabels?.take(maxDay) ?: dayList.map { "${it}日" }
    }

    // 当月份变化导致天数缩小时，自动收窄 day
    LaunchedEffect(maxDay) {
        if (snappedDay > maxDay) snappedDay = maxDay
    }

    // 兜底：等了库的停稳回调也没来（异常）→ 按当前值确认（与旧行为一致，不做提示）
    LaunchedEffect(pendingConfirm) {
        if (pendingConfirm) {
            delay(PICKER_CONFIRM_TIMEOUT_MS.seconds)
            if (pendingConfirm) {
                pendingConfirm = false
                onConfirm(
                    snappedYear.coerceIn(yearList.first(), yearList.last()),
                    snappedMonth.coerceIn(1, 12),
                    snappedDay.coerceIn(1, maxDay)
                )
            }
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Card(
            modifier = Modifier.fillMaxWidth(0.85f).wrapContentHeight(),
            shape = RoundedCornerShape(20.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            elevation = CardDefaults.cardElevation(defaultElevation = 8.dp)
        ) {
            Column(
                modifier = Modifier.fillMaxWidth().padding(16.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(bottom = 8.dp)
                )

                // 实时预览：滚轮不响应点击时，"选没选上"只能靠这里判断
                Text(
                    // ⚠️ 索引必须用 getOrNull：
                    //   ① 字符串模板里 "$mLabels[...]" 只解析 $mLabels（简单标识符），
                    //      方括号部分会被当字面文本输出 → 必须写成 "${mLabels[...]}"；
                    //   ② 首帧时 snappedDay 可能还大于 maxDay（收窄要等 LaunchedEffect），
                    //      直接索引会越界崩溃 → 用 getOrNull 兜底。
                    text = "已选：${snappedYear}年" +
                        (mLabels.getOrNull(snappedMonth - 1) ?: "${snappedMonth}月") +
                        (dLabels.getOrNull(snappedDay - 1) ?: "${snappedDay}日"),
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.primary
                )

                // 三列滚轮：年 / 月 / 日
                // ⚠️ 整体居中（用 Arrangement.spacedBy 会让各项靠左排），列间用 Spacer 留间距
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .pointerInput(Unit) {
                            awaitPointerEventScope {
                                while (true) {
                                    val event = awaitPointerEvent(PointerEventPass.Initial)
                                    if (event.changes.any { it.pressed && it.positionChanged() }) {
                                        userDragged = true
                                    }
                                }
                            }
                        },
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    // 年
                    WheelTextPicker(
                        size = DpSize(96.dp, 128.dp),
                        texts = yearList.map { "${it}年" },
                        rowCount = 3,
                        startIndex = yearList.indexOf(currentYear).coerceAtLeast(0),
                        style = MaterialTheme.typography.titleMedium,
                        selectorProperties = WheelPickerDefaults.selectorProperties(
                            enabled = true,
                            shape = RoundedCornerShape(8.dp),
                            color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.3f),
                            border = null
                        ),
                        onScrollFinished = { snappedIndex ->
                            snappedYear = yearList[snappedIndex]
                            // 已经点过「确定」→ 回调一到就**自动确认**，用户不必再点一次
                            if (pendingConfirm) {
                                pendingConfirm = false
                                onConfirm(
                                    snappedYear.coerceIn(yearList.first(), yearList.last()),
                                    snappedMonth.coerceIn(1, 12),
                                    snappedDay.coerceIn(1, maxDay)
                                )
                            }
                            null
                        }
                    )

                    // 列间留间距（隔开两个高亮框），整体仍居中
                    Spacer(Modifier.width(10.dp))

                    // 月
                    WheelTextPicker(
                        size = DpSize(74.dp, 128.dp),
                        texts = mLabels,
                        rowCount = 3,
                        startIndex = (currentMonth - 1).coerceIn(0, mLabels.size - 1),
                        style = MaterialTheme.typography.titleMedium,
                        selectorProperties = WheelPickerDefaults.selectorProperties(
                            enabled = true,
                            shape = RoundedCornerShape(8.dp),
                            color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.3f),
                            border = null
                        ),
                        onScrollFinished = { snappedIndex ->
                            snappedMonth = snappedIndex + 1
                            // 已经点过「确定」→ 回调一到就**自动确认**，用户不必再点一次
                            if (pendingConfirm) {
                                pendingConfirm = false
                                onConfirm(
                                    snappedYear.coerceIn(yearList.first(), yearList.last()),
                                    snappedMonth.coerceIn(1, 12),
                                    snappedDay.coerceIn(1, maxDay)
                                )
                            }
                            null
                        }
                    )

                    // 列间留间距（隔开两个高亮框），整体仍居中
                    Spacer(Modifier.width(10.dp))

                    // 日
                    WheelTextPicker(
                        size = DpSize(74.dp, 128.dp),
                        texts = dLabels,
                        rowCount = 3,
                        startIndex = (currentDay - 1).coerceIn(0, dLabels.size - 1),
                        style = MaterialTheme.typography.titleMedium,
                        selectorProperties = WheelPickerDefaults.selectorProperties(
                            enabled = true,
                            shape = RoundedCornerShape(8.dp),
                            color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.3f),
                            border = null
                        ),
                        onScrollFinished = { snappedIndex ->
                            snappedDay = snappedIndex + 1
                            // 已经点过「确定」→ 回调一到就**自动确认**，用户不必再点一次
                            if (pendingConfirm) {
                                pendingConfirm = false
                                onConfirm(
                                    snappedYear.coerceIn(yearList.first(), yearList.last()),
                                    snappedMonth.coerceIn(1, 12),
                                    snappedDay.coerceIn(1, maxDay)
                                )
                            }
                            null
                        }
                    )
                }


                Spacer(Modifier.height(16.dp))

                // 确认 / 取消按钮
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    OutlinedButton(
                        onClick = onDismiss,
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Text("取消")
                    }
                    Button(
                        onClick = {
                            // 三种情形（同两列弹窗）：
                            // ① 值已刷新 → 立即确认
                            // ② 拖过但值还没刷新 → 等库的停稳回调到达后自动确认
                            // ③ 完全没拖 → 与旧行为一致：按当前值确认（不提示、不阻拦）
                            val changed = snappedYear != currentYear ||
                                snappedMonth != currentMonth ||
                                snappedDay != currentDay
                            when {
                                changed -> onConfirm(
                                    snappedYear.coerceIn(yearList.first(), yearList.last()),
                                    snappedMonth.coerceIn(1, 12),
                                    snappedDay.coerceIn(1, maxDay)
                                )
                                userDragged -> pendingConfirm = true
                                else -> onConfirm(
                                    snappedYear.coerceIn(yearList.first(), yearList.last()),
                                    snappedMonth.coerceIn(1, 12),
                                    snappedDay.coerceIn(1, maxDay)
                                )
                            }
                        },
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Text(if (pendingConfirm) "正在确认…" else "确定", fontSize = 13.sp)
                    }
                }
            }
        }
    }
}

/**
 * WheelPicker 年-月 两列滚轮选择弹窗（日历页顶部「X年X月 ▾」用它）。
 *
 * 交互与 [WheelFullDatePickerDialog] 一致：实时预览 + 「点确定」的三种情形
 * （值已刷新→立即确认 / 拖过但值未刷新→等回调自动确认 / 完全没拖→按旧行为确认），
 * 原因见文件头对第三方滚轮固有限制的说明（只响应拖动、选中值只靠异步回调送达）。
 */
@Composable
fun WheelDatePickerDialog(
    currentYear: Int,
    currentMonth: Int,
    onConfirm: (year: Int, month: Int) -> Unit,
    onDismiss: () -> Unit
) {
    val currentCalYear = java.time.Year.now().value
    val yearRange = (currentCalYear - 30)..(currentCalYear + 30)
    val yearList = yearRange.toList()
    val monthList = (1..12).toList()

    var snappedYear by remember { mutableIntStateOf(currentYear) }
    var snappedMonth by remember { mutableIntStateOf(currentMonth) }
    // 「确定」已点、但库的滚动停稳回调还没来 → 等回调到达后**自动确认**（见文件头说明）
    var pendingConfirm by remember { mutableStateOf(false) }
    // 用户是否在滚轮上拖动过：用 pointerInput 的 **Initial pass** 观察指针位移
    // （只观察、不消费事件 → 不影响滚轮手感）。
    // 判据不能只看"值有没有变"：滑完尚未停稳时值也还没变，会被误当成"完全没拖"。
    var userDragged by remember { mutableStateOf(false) }

    // 兜底：等了库的停稳回调也没来（异常）→ 按当前值确认（与旧行为一致，不做提示）
    LaunchedEffect(pendingConfirm) {
        if (pendingConfirm) {
            delay(PICKER_CONFIRM_TIMEOUT_MS.seconds)
            if (pendingConfirm) {
                pendingConfirm = false
                onConfirm(
                    snappedYear.coerceIn(yearRange.first, yearRange.last),
                    snappedMonth.coerceIn(1, 12)
                )
            }
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Card(
            modifier = Modifier.fillMaxWidth(0.85f).wrapContentHeight(),
            shape = RoundedCornerShape(20.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            elevation = CardDefaults.cardElevation(defaultElevation = 8.dp)
        ) {
            Column(
                modifier = Modifier.fillMaxWidth().padding(16.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    text = "选择年月",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(bottom = 8.dp)
                )

                // 实时预览：滚轮不响应点击时，"选没选上"只能靠这里判断
                Text(
                    text = "已选：${snappedYear}年${snappedMonth}月",
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.primary
                )

                // Year + Month wheel pickers side by side
                // ⚠️ 两列之间必须留间距：库的选中高亮框是每列各自一个、紧挨着会连成一片（用户反馈）
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .pointerInput(Unit) {
                            awaitPointerEventScope {
                                while (true) {
                                    val event = awaitPointerEvent(PointerEventPass.Initial)
                                    if (event.changes.any { it.pressed && it.positionChanged() }) {
                                        userDragged = true
                                    }
                                }
                            }
                        },
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    // Year picker
                    WheelTextPicker(
                        size = DpSize(130.dp, 128.dp),
                        texts = yearList.map { "${it}年" },
                        rowCount = 3,
                        startIndex = yearList.indexOf(currentYear).coerceAtLeast(0),
                        style = MaterialTheme.typography.titleMedium,
                        selectorProperties = WheelPickerDefaults.selectorProperties(
                            enabled = true,
                            shape = RoundedCornerShape(8.dp),
                            color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.3f),
                            border = null
                        ),
                        onScrollFinished = { snappedIndex ->
                            snappedYear = yearList[snappedIndex]
                            // 已经点过「确定」→ 回调一到就**自动确认**，用户不必再点一次
                            if (pendingConfirm) {
                                pendingConfirm = false
                                onConfirm(
                                    snappedYear.coerceIn(yearRange.first, yearRange.last),
                                    snappedMonth.coerceIn(1, 12)
                                )
                            }
                            null
                        }
                    )

                    // 列间留间距（隔开两个高亮框），整体仍居中
                    Spacer(Modifier.width(20.dp))

                    // Month picker
                    WheelTextPicker(
                        size = DpSize(100.dp, 128.dp),
                        texts = monthList.map { "${it}月" },
                        rowCount = 3,
                        startIndex = monthList.indexOf(currentMonth).coerceAtLeast(0),
                        style = MaterialTheme.typography.titleMedium,
                        selectorProperties = WheelPickerDefaults.selectorProperties(
                            enabled = true,
                            shape = RoundedCornerShape(8.dp),
                            color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.3f),
                            border = null
                        ),
                        onScrollFinished = { snappedIndex ->
                            snappedMonth = monthList[snappedIndex]
                            // 已经点过「确定」→ 回调一到就**自动确认**，用户不必再点一次
                            if (pendingConfirm) {
                                pendingConfirm = false
                                onConfirm(
                                    snappedYear.coerceIn(yearRange.first, yearRange.last),
                                    snappedMonth.coerceIn(1, 12)
                                )
                            }
                            null
                        }
                    )
                }


                Spacer(Modifier.height(16.dp))

                // Confirm / Cancel buttons
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    OutlinedButton(
                        onClick = onDismiss,
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Text("取消")
                    }
                    Button(
                        onClick = {
                            // 三种情形：
                            // ① 值已刷新 → 立即确认
                            // ② 拖过但值还没刷新（滚轮仍在吸附动画中）→ 等库的停稳回调到达后**自动确认**
                            // ③ 完全没拖 → 与旧行为一致：按当前值确认（不提示、不阻拦）
                            val changed = snappedYear != currentYear || snappedMonth != currentMonth
                            when {
                                changed -> onConfirm(
                                    snappedYear.coerceIn(yearRange.first, yearRange.last),
                                    snappedMonth.coerceIn(1, 12)
                                )
                                userDragged -> pendingConfirm = true
                                else -> onConfirm(
                                    snappedYear.coerceIn(yearRange.first, yearRange.last),
                                    snappedMonth.coerceIn(1, 12)
                                )
                            }
                        },
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Text(if (pendingConfirm) "正在确认…" else "确认", fontSize = 13.sp)
                    }
                }
            }
        }
    }
}
