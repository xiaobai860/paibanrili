package com.schedulecalendar.app.ui.settings

import android.Manifest
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import com.commandiron.wheel_picker_compose.core.WheelPickerDefaults
import com.commandiron.wheel_picker_compose.core.WheelTextPicker
import com.schedulecalendar.app.ui.component.PICKER_CONFIRM_TIMEOUT_MS
import com.schedulecalendar.app.ui.component.ScheduleTopBar
import kotlinx.coroutines.delay
import kotlin.time.Duration.Companion.seconds

/**
 * 上下班提醒设置页面
 * 提供提醒启用/禁用、提醒方式、提醒内容、提前提醒时间等配置
 */
@Composable
fun ReminderSettingsScreen(
    navController: NavController,
    vm: ReminderSettingsViewModel = hiltViewModel()
) {
    val state by vm.state.collectAsStateWithLifecycle()

    // 日历权限请求启动器
    val calendarPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { permissions ->
        val granted = permissions[Manifest.permission.READ_CALENDAR] == true &&
                permissions[Manifest.permission.WRITE_CALENDAR] == true
        if (granted) {
            vm.onCalendarPermissionGranted()
        } else {
            vm.onCalendarPermissionDenied()
        }
    }

    // 监听是否需要请求日历权限
    LaunchedEffect(state.pendingCalendarPermission) {
        if (state.pendingCalendarPermission) {
            // minSdk=34：日历权限恒为同一组，无需版本分支
            val permissions = arrayOf(
                Manifest.permission.READ_CALENDAR,
                Manifest.permission.WRITE_CALENDAR
            )
            calendarPermissionLauncher.launch(permissions)
        }
    }

    // 系统返回键也统一应用设置
    BackHandler {
        vm.applyChanges()
        navController.popBackStack()
    }

    Scaffold(
        topBar = {
            ScheduleTopBar(
                title = "上下班提醒",
                onBack = {
                    vm.applyChanges()
                    navController.popBackStack()
                }
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // ── 总开关 ──────────────────────────────────
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            "启用提醒",
                            style = MaterialTheme.typography.bodyLarge,
                            fontWeight = FontWeight.Medium
                        )
                        Text(
                            "开启后根据排班记录自动发送提醒，可选择精确闹钟或日历方式",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(
                        checked = state.enabled,
                        onCheckedChange = { vm.toggleEnabled() }
                    )
                }
            }

            if (state.enabled) {
                // ── 提醒方式 ──────────────────────────────────
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Text(
                            "提醒方式",
                            style = MaterialTheme.typography.bodyLarge,
                            fontWeight = FontWeight.Medium
                        )

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            CompactChoiceChip(
                                selected = state.method == "alarm",
                                onClick = { vm.setMethod("alarm") },
                                label = "精确闹钟提醒",
                                modifier = Modifier.weight(1f)
                            )
                            CompactChoiceChip(
                                selected = state.method == "calendar",
                                onClick = { vm.setMethod("calendar") },
                                label = "日历提醒",
                                modifier = Modifier.weight(1f)
                            )
                        }

                        Text(
                            if (state.method == "calendar") {
                                "通过创建日历事件并设置提醒来触发，事件存在系统日历中最可靠（杀进程/重启/ROM 清理闹钟均不丢）"
                            } else {
                                "以「系统闹钟」最高优先级精确触发（免疫省电/Doze，系统会显示下一个闹钟图标）；到点由本应用弹通知，不会写入系统时钟 App 的闹钟列表"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                // ── 提醒内容 ──────────────────────────────────
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            "提醒内容",
                            style = MaterialTheme.typography.bodyLarge,
                            fontWeight = FontWeight.Medium
                        )

                        Row(
                            Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Checkbox(
                                checked = state.reminderClockIn,
                                onCheckedChange = { vm.toggleClockIn() }
                            )
                            Text("上班提醒", Modifier.weight(1f))
                        }

                        Row(
                            Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Checkbox(
                                checked = state.reminderClockOut,
                                onCheckedChange = { vm.toggleClockOut() }
                            )
                            Text("下班提醒", Modifier.weight(1f))
                        }
                    }
                }

                // ── 上班提前提醒时间 ──────────────────────────────
                if (state.reminderClockIn) {
                    AdvanceTimeCard(
                        title = "上班提前提醒",
                        selectedMinutes = state.clockInAdvanceMinutes,
                        onSelect = { vm.setClockInAdvanceMinutes(it) }
                    )
                }

                // ── 下班提前提醒时间 ──────────────────────────────
                if (state.reminderClockOut) {
                    AdvanceTimeCard(
                        title = "下班提前提醒",
                        selectedMinutes = state.clockOutAdvanceMinutes,
                        onSelect = { vm.setClockOutAdvanceMinutes(it) }
                    )
                }

                // ── 说明文字 ──────────────────────────────────
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)
                    )
                ) {
                    Text(
                        "提醒触发时间 = 班次时间 - 提前时间\n" +
                                "如上班时间 09:00，提前 15 分钟提醒，则在 08:45 触发提醒。\n" +
                                "如果某天没有排班记录，该天不会触发提醒。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(12.dp)
                    )
                }
            }
        }
    }
}

/**
 * 提前提醒时间选择卡片
 */
@Composable
private fun AdvanceTimeCard(
    title: String,
    selectedMinutes: Int,
    onSelect: (Int) -> Unit
) {
    var showCustomDialog by remember { mutableStateOf(false) }

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f))
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                title,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.Medium
            )

            // 时间选项网格
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                ADVANCE_TIME_OPTIONS.forEach { optionMinutes ->
                    val isCustom = optionMinutes == -1
                    val isSelected = if (isCustom) {
                        // 自定义选中：当前值不在预设列表中
                        selectedMinutes !in listOf(15, 30, 60)
                    } else {
                        selectedMinutes == optionMinutes
                    }
                    CompactChoiceChip(
                        selected = isSelected,
                        onClick = {
                            if (isCustom) {
                                showCustomDialog = true
                            } else {
                                onSelect(optionMinutes)
                            }
                        },
                        label = when {
                            // 英文简写单位，缩短文本避免在 4 等分窄框内换行
                            isCustom -> "自定义"
                            optionMinutes >= 60 -> "${optionMinutes / 60}h"
                            else -> "${optionMinutes}min"
                        },
                        modifier = Modifier.weight(1f)
                    )
                }
            }

            Text(
                "当前设置：${formatAdvanceTime(selectedMinutes)}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.primary
            )
        }
    }

    // 自定义时间弹窗
    if (showCustomDialog) {
        CustomAdvanceTimeDialog(
            onConfirm = { minutes ->
                onSelect(minutes)
                showCustomDialog = false
            },
            onDismiss = { showCustomDialog = false }
        )
    }
}

/**
 * 格式化提前时间显示
 */
private fun formatAdvanceTime(minutes: Int): String {
    if (minutes == 0) return "到点立即提醒"
    val h = minutes / 60
    val m = minutes % 60
    return buildString {
        append("提前 ")
        if (h > 0) append("${h}小时")
        if (m > 0) append("${m}分钟")
    }
}

/**
 * 自定义提前时间滚轮选择弹窗
 * 使用 WheelPicker 小时 + 分钟 两列滚轮
 *
 * 与日历页的年月选择器同一套处理（详见 `ui/component/DatePickerDialog.kt` 文件头）：
 * 第三方滚轮**只响应拖动**、选中值只由异步回调 `onScrollFinished` 送达 →
 * ① 实时预览（下方的「将提前 X 小时 Y 分钟提醒」）；
 * ② 点「确定」的三种情形：值已刷新→立即确认 / 拖过但值未刷新→等回调自动确认 /
 *    完全没拖→按当前值确认（旧行为，不提示）。
 * ③ 两列之间留间距，避免两个选中高亮框连成一片。
 */
@Composable
private fun CustomAdvanceTimeDialog(
    onConfirm: (Int) -> Unit,
    onDismiss: () -> Unit
) {
    // 滚轮选中值用 **可空** state 承载：
    // ① null = 用户还没选过，与「选了 0 小时 0 分钟」区分得开；
    // ② 初值不是 0 → 避免 IDE 的「值始终为零」误报（它看不到第三方库的 onScrollFinished 回调会改写它）。
    var pickedHour by remember { mutableStateOf<Int?>(null) }
    var pickedMinute by remember { mutableStateOf<Int?>(null) }
    // 「确定」已点、但库的滚动停稳回调还没来 → 等回调到达后自动确认
    var pendingConfirm by remember { mutableStateOf(false) }
    // 用户是否在滚轮上拖动过（pointerInput Initial pass 观察，不消费事件）
    var userDragged by remember { mutableStateOf(false) }

    val hourLabels = remember { (0..23).map { "${it}小时" } }
    val minuteLabels = remember { (0..59).map { "${it}分钟" } }

    // 当前选中值（未选时按 0 小时 0 分钟 = 到点提醒）
    val pickedHourValue = pickedHour ?: 0
    val pickedMinuteValue = pickedMinute ?: 0

    /**
     * 当前选中值换算成「提前多少分钟」。
     *
     * 选中值只由**第三方库的 `onScrollFinished` 回调**改写，而 IDE 的数据流分析看不到那个
     * 回调里的赋值 → 会对「值恒为初始值」误报（无论初值是 0 还是 null）。
     * 这里把换算收敛成一个函数并显式抑制，避免整篇代码里散着一堆同源误报。
     */
    @Suppress("VARIABLE_ALWAYS_ZERO")
    fun pickedMinutes(): Int = (pickedHour ?: 0) * 60 + (pickedMinute ?: 0)

    // 兜底：等了库的停稳回调也没来（异常）→ 按当前值确认（与旧行为一致，不做提示）
    LaunchedEffect(pendingConfirm) {
        if (pendingConfirm) {
            delay(PICKER_CONFIRM_TIMEOUT_MS.seconds)
            if (pendingConfirm) {
                pendingConfirm = false
                // 协程里读委托 → 拿到最新值（不能用组合期求值的 pickedHourValue）
                onConfirm(pickedMinutes())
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
                    text = "自定义提前时间",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(bottom = 12.dp)
                )

                // 两列滚轮：小时 / 分钟
                // ⚠️ 列间留间距 + 整体居中：
                //   · 用 Arrangement.spacedBy 只会把各项**靠左排**（不居中），所以这里用 Center + Spacer；
                //   · Spacer 是为了隔开两个选中高亮框（紧挨着会连成一片，用户反馈）。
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
                    // 小时滚轮
                    WheelTextPicker(
                        size = DpSize(100.dp, 128.dp),
                        texts = hourLabels,
                        rowCount = 3,
                        startIndex = 0,
                        style = MaterialTheme.typography.titleMedium,
                        selectorProperties = WheelPickerDefaults.selectorProperties(
                            enabled = true,
                            shape = RoundedCornerShape(8.dp),
                            color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.3f),
                            border = null
                        ),
                        onScrollFinished = { snappedIndex ->
                            pickedHour = snappedIndex
                            // 已点过「确定」→ 回调一到就自动确认，用户不必再点一次
                            if (pendingConfirm) {
                                pendingConfirm = false
                                onConfirm(pickedMinutes())
                            }
                            null
                        }
                    )

                    // 两列之间留间距（隔开两个高亮框），整体仍居中
                    Spacer(Modifier.width(20.dp))

                    // 分钟滚轮
                    WheelTextPicker(
                        size = DpSize(100.dp, 128.dp),
                        texts = minuteLabels,
                        rowCount = 3,
                        startIndex = 0,
                        style = MaterialTheme.typography.titleMedium,
                        selectorProperties = WheelPickerDefaults.selectorProperties(
                            enabled = true,
                            shape = RoundedCornerShape(8.dp),
                            color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.3f),
                            border = null
                        ),
                        onScrollFinished = { snappedIndex ->
                            pickedMinute = snappedIndex
                            // 已点过「确定」→ 回调一到就自动确认，用户不必再点一次
                            if (pendingConfirm) {
                                pendingConfirm = false
                                onConfirm(pickedMinutes())
                            }
                            null
                        }
                    )
                }

                Text(
                    text = if (pickedHourValue == 0 && pickedMinuteValue == 0) "将到点立即提醒"
                           else "将提前 ${if (pickedHourValue > 0) "${pickedHourValue}小时" else ""}${if (pickedMinuteValue > 0) "${pickedMinuteValue}分钟" else ""}提醒",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 8.dp)
                )

                Spacer(Modifier.height(12.dp))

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
                            // 三种情形（与年月选择器一致）：
                            // ① 用户选过（值已刷新）→ 立即确认
                            // ② 拖过但值还没刷新 → 等库的停稳回调到达后自动确认
                            // ③ 完全没拖 → 与旧行为一致：按当前值确认
                            //    （lambda 里读委托拿最新值，不能用组合期求值的 pickedHourValue）
                            val changed = pickedHour != null || pickedMinute != null
                            when {
                                changed -> onConfirm(pickedMinutes())
                                userDragged -> pendingConfirm = true
                                else -> onConfirm(pickedMinutes())
                            }
                        },
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Text(if (pendingConfirm) "正在确认…" else "确定")
                    }
                }
            }
        }
    }
}

/**
 * 紧凑型选择框：替代 FilterChip。
 *
 * FilterChip 内部左右内边距固定（Material3 未提供调整参数），在 4 等分窄框内文本容易换行；
 * 此组件内边距可调（horizontal 4dp），文本居中、贴框显示，放不下时才自然换行（不裁切、不省略）。
 * 选中态使用主题主色 + 反白文字，对比明显。
 */
@Composable
private fun CompactChoiceChip(
    selected: Boolean,
    onClick: () -> Unit,
    label: String,
    modifier: Modifier = Modifier
) {
    val container = if (selected) MaterialTheme.colorScheme.primary
                    else MaterialTheme.colorScheme.surface.copy(alpha = 0.9f)
    val content   = if (selected) MaterialTheme.colorScheme.onPrimary
                    else MaterialTheme.colorScheme.onSurfaceVariant
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(50),
        color = container,
        // 未选态加灰色描边，让按钮形状可见；选中态实心高亮（无边框）
        border = BorderStroke(
            width = 1.dp,
            color = if (selected) MaterialTheme.colorScheme.primary
                    else MaterialTheme.colorScheme.outlineVariant
        ),
        modifier = modifier
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 36.dp)
                .padding(horizontal = 4.dp, vertical = 6.dp)
        ) {
            Text(
                text = label,
                color = content,
                fontSize = 13.sp,
                fontWeight = if (selected) FontWeight.Medium else FontWeight.Normal,
                textAlign = TextAlign.Center,
                maxLines = 2
            )
        }
    }
}
