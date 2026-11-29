package com.schedulecalendar.app.ui.todo
import com.schedulecalendar.app.domain.util.AppLog
import com.schedulecalendar.app.domain.util.LogTags

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Notes
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.navigation.NavController
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.schedulecalendar.app.domain.model.LunarCalendar
import com.schedulecalendar.app.ui.component.CompactChoiceChip
import com.schedulecalendar.app.ui.component.ImeAdaptiveOutlinedTextField
import com.schedulecalendar.app.ui.component.ScheduleTopBar
import com.schedulecalendar.app.ui.component.WheelFullDatePickerDialog
import java.util.Calendar


/** 系统日历事件提醒提前时间（shortLabel 用于窄框等分排列，避免换行） */
private enum class CalendarReminderTime(val shortLabel: String, val minutes: Int) {
    AT_TIME("发生时", 0),
    FIVE_MIN("5 分钟", 5),
    THIRTY_MIN("30 分钟", 30),
    ONE_HOUR("1 小时", 60),
    ONE_DAY("1 天", 1440)
}

/**
 * 创建/编辑纪念日页面
 * 纪念日以全天重复事件写入系统日历（年度重复）
 * 包含：名称、日期（公历/农历）、每年重复、日历提醒、闹钟提醒、描述/备注
 * @param eventId 非null时为编辑模式，加载已有纪念日数据
 */
@Composable
fun AddAnniversaryScreen(
    navController: NavController,
    eventId: Long? = null,
    vm: CalendarEventViewModel = hiltViewModel()
) {
    val context = LocalContext.current
    val isEditMode = eventId != null

    // ── 编辑模式：加载已有数据 ────────────────────────────────
    val loadedEvent by vm.singleEvent.collectAsStateWithLifecycle()
    val isSingleLoading by vm.isSingleLoading.collectAsStateWithLifecycle()

    LaunchedEffect(eventId) {
        if (eventId != null) {
            vm.loadEventById(eventId)
        }
    }

    // 编辑模式下，等待数据加载完成后再初始化表单
    if (isEditMode && isSingleLoading) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            CircularProgressIndicator()
        }
        return
    }

    val existingEvent = if (isEditMode) loadedEvent else null
    // 从标题中去掉 "纪念日: " 前缀，得到纯名称
    val existingName = existingEvent?.title?.removePrefix("纪念日: ") ?: ""

    var title by remember(eventId) { mutableStateOf(existingName) }
    var description by remember(eventId) { mutableStateOf(existingEvent?.description ?: "") }
    var repeatYearly by remember(eventId) { mutableStateOf(existingEvent?.rrule?.contains("FREQ=YEARLY") == true) }

    // ── 公历日期选择 ──────────────────────────────────────────
    // 编辑模式下从事件数据中解析日期
    val initialCalendar = remember(eventId) {
        if (existingEvent != null) {
            Calendar.getInstance().apply { timeInMillis = existingEvent.dtStart }
        } else {
            Calendar.getInstance()
        }
    }
    var selectedYear by remember(eventId) { mutableIntStateOf(initialCalendar.get(Calendar.YEAR)) }
    var selectedMonth by remember(eventId) { mutableIntStateOf(initialCalendar.get(Calendar.MONTH) + 1) }
    var selectedDay by remember(eventId) { mutableIntStateOf(initialCalendar.get(Calendar.DAY_OF_MONTH)) }

    // ── 农历支持 ──────────────────────────────────────────────
    var isLunarMode by remember { mutableStateOf(false) }
    var lunarYear by remember { mutableIntStateOf(initialCalendar.get(Calendar.YEAR)) }
    var lunarMonth by remember { mutableIntStateOf(1) }
    var lunarDay by remember { mutableIntStateOf(1) }

    // 当前选中日期的农历信息（公历模式下显示）
    val currentLunar = remember(selectedYear, selectedMonth, selectedDay) {
        try { LunarCalendar.solarToLunar(selectedYear, selectedMonth, selectedDay) } catch (_: Exception) { null }
    }

    // ── 提醒设置 ──────────────────────────────────────────────
    // 选项A：系统日历提醒（日历事件级别的 reminder，由系统日历应用弹出通知）
    var addCalendarReminder by remember { mutableStateOf(true) }
    var calendarReminderTime by remember { mutableStateOf(CalendarReminderTime.AT_TIME) }

    // ── 日期选择弹窗 ──────────────────────────────────────────
    var showDatePicker by remember { mutableStateOf(false) }
    var showLunarDatePicker by remember { mutableStateOf(false) }

    // 农历月份/日期传统名称
    val lunarMonthNames = listOf("正月","二月","三月","四月","五月","六月","七月","八月","九月","十月","冬月","腊月")
    val lunarDayNames = listOf(
        "初一","初二","初三","初四","初五","初六","初七","初八","初九","初十",
        "十一","十二","十三","十四","十五","十六","十七","十八","十九","二十",
        "廿一","廿二","廿三","廿四","廿五","廿六","廿七","廿八","廿九","三十"
    )
    val lunarYearRange = (1900..2100).toList()

    // ── 纪念日专用日历ID ──────────────────────────────────
    var anniversaryCalId by remember { mutableStateOf<Long?>(null) }
    LaunchedEffect(Unit) {
        anniversaryCalId = vm.getAnniversaryCalendarId()
    }

    // ── 权限 ──────────────────────────────────────────────────
    var hasWritePermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.WRITE_CALENDAR) ==
                    PackageManager.PERMISSION_GRANTED
        )
    }
    val permLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasWritePermission = granted
        if (granted) vm.loadAccounts()
    }

    // 进入页面时即请求权限，而非等到点击保存
    LaunchedEffect(Unit) {
        if (!hasWritePermission) {
            permLauncher.launch(Manifest.permission.WRITE_CALENDAR)
        }
    }

    // ── 错误提示 ──────────────────────────────────────────────
    var errorMessage by remember { mutableStateOf<String?>(null) }
    val snackbarHostState = remember { SnackbarHostState() }
    var isCreating by remember { mutableStateOf(false) }

    // 编辑模式下从描述中解析农历信息
    LaunchedEffect(existingEvent) {
        if (existingEvent != null) {
            val desc = existingEvent.description ?: ""
            val lunarMatch = Regex("农历：(\\d+)年(\\d+)月(\\d+)日").find(desc)
            if (lunarMatch != null) {
                isLunarMode = true
                lunarYear = lunarMatch.groupValues[1].toInt()
                lunarMonth = lunarMatch.groupValues[2].toInt()
                lunarDay = lunarMatch.groupValues[3].toInt()
            }
            // 去掉农历和每年重复的描述，只保留用户备注
            val userDesc = desc
                .replace("每年重复纪念日", "")
                .replace(Regex("农历：\\d+年\\d+月\\d+日"), "")
                .trim('\n', ' ')
            description = userDesc
        }
    }

    // 当 errorMessage 变化时，通过 Snackbar 显示
    LaunchedEffect(errorMessage) {
        val msg = errorMessage ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(msg, duration = SnackbarDuration.Long)
        errorMessage = null
    }



    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            ScheduleTopBar(
                title = if (isEditMode) "编辑纪念日" else "新建纪念日",
                onBack = { navController.popBackStack() }
            )
        }
    ) { padding ->
        val scrollState = rememberScrollState()
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(horizontal = 16.dp)
                .verticalScroll(scrollState)
                .imePadding(),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Spacer(Modifier.height(4.dp))

            // ── 名称 ──────────────────────────────────────────
            ImeAdaptiveOutlinedTextField(
                value = title,
                onValueChange = { title = it },
                label = { Text("纪念日名称") },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                leadingIcon = { Icon(Icons.Default.Celebration, null) },
                placeholder = { Text("如：结婚纪念日、生日等") },
                scrollState = scrollState
            )

            // ── 公历/农历切换 ─────────────────────────────────
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.DateRange, null,
                        tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("日期类型", style = MaterialTheme.typography.bodyLarge)
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        if (isLunarMode) "农历" else "公历",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.primary,
                        fontWeight = FontWeight.Medium
                    )
                    Spacer(Modifier.width(4.dp))
                    Switch(checked = isLunarMode, onCheckedChange = { newMode ->
                        if (newMode != isLunarMode) {
                            if (newMode) {
                                // 公历 → 农历
                                try {
                                    val l = LunarCalendar.solarToLunar(selectedYear, selectedMonth, selectedDay)
                                    lunarYear = l.lunarYear
                                    lunarMonth = l.lunarMonth
                                    lunarDay = l.lunarDay
                                } catch (e: Exception) {
                                    // 转换失败若继续切换模式，农历三项会停留在旧值而公历已变，
                                    // 用户会存下错误的纪念日；这里提示并保持原模式
                                    AppLog.w(LogTags.ADD_ANNIVERSARY_SCREEN, "solarToLunar failed", e)
                                    android.widget.Toast.makeText(
                                        context, "该日期不支持农历转换", android.widget.Toast.LENGTH_SHORT
                                    ).show()
                                    return@Switch
                                }
                            } else {
                                // 农历 → 公历
                                try {
                                    val s = LunarCalendar.lunarToSolar(lunarYear, lunarMonth, lunarDay)
                                    selectedYear = s.year
                                    selectedMonth = s.month
                                    selectedDay = s.day
                                } catch (e: Exception) {
                                    AppLog.w(LogTags.ADD_ANNIVERSARY_SCREEN, "lunarToSolar failed", e)
                                    android.widget.Toast.makeText(
                                        context, "该农历日期不支持转换", android.widget.Toast.LENGTH_SHORT
                                    ).show()
                                    return@Switch
                                }
                            }
                        }
                        isLunarMode = newMode
                    })
                }
            }

            // ── 日期选择 ──────────────────────────────────────
            if (isLunarMode) {
                // 农历日期选择（点击弹窗）
                OutlinedCard(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp),
                    onClick = { showLunarDatePicker = true }
                ) {
                    Row(
                        Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Default.CalendarToday, null,
                            tint = MaterialTheme.colorScheme.primary)
                        Spacer(Modifier.width(12.dp))
                        Column {
                            Text("农历日期", style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text(
                                "农历${lunarYear}年${lunarMonthNames.getOrElse(lunarMonth - 1) { "${lunarMonth}月" }}${lunarDayNames.getOrElse(lunarDay - 1) { "${lunarDay}日" }}",
                                style = MaterialTheme.typography.bodyLarge,
                                fontWeight = FontWeight.Medium
                            )
                            // 显示转换后的公历日期
                            val solar = try {
                                LunarCalendar.lunarToSolar(lunarYear, lunarMonth, lunarDay)
                            } catch (_: Exception) { null }
                            if (solar != null) {
                                Text(
                                    "对应公历：${solar.year}年${solar.month}月${solar.day}日",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            } else {
                // 公历日期选择（使用 DatePicker）
                OutlinedCard(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp),
                    onClick = { showDatePicker = true }
                ) {
                    Row(
                        Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Default.CalendarToday, null,
                            tint = MaterialTheme.colorScheme.primary)
                        Spacer(Modifier.width(12.dp))
                        Column {
                            Text("纪念日日期", style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text(
                                "${selectedYear}年${selectedMonth}月${selectedDay}日",
                                style = MaterialTheme.typography.bodyLarge,
                                fontWeight = FontWeight.Medium
                            )
                            // 显示对应农历
                            if (currentLunar != null) {
                                Text(
                                    "农历${currentLunar.yearGanZhi}年 ${currentLunar.monthText}${currentLunar.dayText}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }

            // ── 每年重复 ──────────────────────────────────────
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column {
                    Text("每年重复", style = MaterialTheme.typography.bodyLarge)
                    Text(
                        "开启后该纪念日将在每年同一天提醒",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Switch(checked = repeatYearly, onCheckedChange = { repeatYearly = it })
            }

            // ── 选项A：系统日历提醒 ──────────────────────────────
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.Event, null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("系统日历提醒", style = MaterialTheme.typography.bodyLarge)
                    }
                    Text(
                        "写入系统日历并设置事件提醒，由系统日历应用弹出通知",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Switch(
                    checked = addCalendarReminder,
                    onCheckedChange = { addCalendarReminder = it }
                )
            }
            // 日历提醒提前时间选择
            // ⚠️ 与「上下班提醒」页的提前时间选择框保持一致：用 CompactChoiceChip（内边距可调）
            //    + weight(1f) 等分 + 短标签；原先用 FilterChip 自然宽度排列，5 枚 chip 放不下
            //    → 最后一枚（「提前 1 小时」）被挤成三行。
            if (addCalendarReminder) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    CalendarReminderTime.entries.forEach { option ->
                        CompactChoiceChip(
                            selected = calendarReminderTime == option,
                            onClick = { calendarReminderTime = option },
                            label = option.shortLabel,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }



            // ── 描述/备注 ─────────────────────────────────────
            ImeAdaptiveOutlinedTextField(
                value = description,
                onValueChange = { description = it },
                label = { Text("备注（可选）") },
                modifier = Modifier.fillMaxWidth(),
                minLines = 2,
                maxLines = Int.MAX_VALUE,
                leadingIcon = { Icon(Icons.AutoMirrored.Filled.Notes, null) },
                scrollState = scrollState
            )

            // ── 错误提示 ──────────────────────────────────────
            if (errorMessage != null) {
                Text(
                    text = errorMessage!!,
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodySmall
                )
            }

            Spacer(Modifier.height(8.dp))

            // ── 创建/保存按钮 ──────────────────────────────
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                // 编辑模式下显示删除按钮
                if (isEditMode) {
                    OutlinedButton(
                        onClick = {
                            eventId.let { id ->
                                vm.deleteEvent(id)
                                navController.popBackStack()
                            }
                        },
                        modifier = Modifier.weight(1f),
                        colors = ButtonDefaults.outlinedButtonColors(
                            contentColor = MaterialTheme.colorScheme.error
                        )
                    ) {
                        Icon(Icons.Default.Delete, null, Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("删除")
                    }
                }
                Button(
                    onClick = {
                        if (!hasWritePermission) {
                            permLauncher.launch(Manifest.permission.WRITE_CALENDAR)
                            return@Button
                        }
                        if (title.isBlank()) return@Button

                        // 计算实际公历日期
                        val (solarY, solarM, solarD) = if (isLunarMode) {
                            try {
                                val s = LunarCalendar.lunarToSolar(lunarYear, lunarMonth, lunarDay)
                                Triple(s.year, s.month, s.day)
                            } catch (_: Exception) {
                                errorMessage = "农历日期转换失败，请检查输入"
                                return@Button
                            }
                        } else {
                            Triple(selectedYear, selectedMonth, selectedDay)
                        }

                        // 全天事件必须使用 UTC 时区，dtEnd 为次日 00:00 UTC
                        val utc = java.util.TimeZone.getTimeZone("UTC")
                        val startCal = Calendar.getInstance(utc).apply {
                            set(solarY, solarM - 1, solarD, 0, 0, 0)
                            set(Calendar.MILLISECOND, 0)
                        }
                        val startTime = startCal.timeInMillis
                        val endCal = Calendar.getInstance(utc).apply {
                            set(solarY, solarM - 1, solarD, 0, 0, 0)
                            set(Calendar.MILLISECOND, 0)
                            add(Calendar.DAY_OF_MONTH, 1)
                        }
                        val endTime = endCal.timeInMillis

                        val desc = buildString {
                            if (repeatYearly) append("每年重复纪念日")
                            if (isLunarMode) {
                                if (isNotEmpty()) append("\n")
                                append("农历：${lunarYear}年${lunarMonth}月${lunarDay}日")
                            }
                            if (description.isNotBlank()) {
                                if (isNotEmpty()) append("\n")
                                append(description)
                            }
                        }.ifBlank { null }

                        val rrule = if (repeatYearly) "FREQ=YEARLY" else null
                        val reminderMinutes = if (addCalendarReminder) calendarReminderTime.minutes else null

                        val fullTitle = "纪念日: ${title.trim()}"
                        isCreating = true

                        if (isEditMode) {
                            // 编辑模式：更新现有事件。
                            // existingEvent 为空说明加载失败或缺日历权限，必须在此拦住，
                            // 否则 existingEvent!! 会直接 NPE 崩溃
                            val target = existingEvent
                            if (target == null) {
                                isCreating = false
                                android.widget.Toast.makeText(
                                    context, "纪念日事件未加载成功，无法保存（请检查日历权限）",
                                    android.widget.Toast.LENGTH_SHORT
                                ).show()
                                return@Button
                            }
                            val editRrule = if (repeatYearly) "FREQ=YEARLY" else null
                            val updatedEvent = target.copy(
                                title = fullTitle,
                                description = desc,
                                dtStart = startTime,
                                dtEnd = endTime,
                                allDay = true,
                                rrule = editRrule,
                                calendarId = anniversaryCalId ?: target.calendarId
                            )
                            // 等保存结果再退出：原实现立即 pop，失败时用户无感知且按钮卡在禁用态
                            vm.updateEvent(updatedEvent) { success ->
                                isCreating = false
                                if (success) {
                                    navController.popBackStack()
                                } else {
                                    android.widget.Toast.makeText(
                                        context, "保存失败，请重试", android.widget.Toast.LENGTH_SHORT
                                    ).show()
                                }
                            }
                        } else {
                            // 创建模式：写入纪念日专用日历
                            vm.createEventAsync(
                                title = fullTitle,
                                description = desc,
                                dtStart = startTime,
                                dtEnd = endTime,
                                allDay = true,
                                calendarId = anniversaryCalId,
                                rrule = rrule,
                                reminderMinutes = reminderMinutes
                            ) { success ->
                                isCreating = false
                                if (success) {
                                    navController.popBackStack()
                                } else {
                                    errorMessage = "创建失败，请确认设备有可用的日历账户"
                                }
                            }
                        }
                    },
                    modifier = Modifier.weight(1f),
                    enabled = title.isNotBlank() && !isCreating,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.primary
                    )
                ) {
                    Icon(Icons.Default.Check, null)
                    Spacer(Modifier.width(8.dp))
                    Text(if (isEditMode) "保存修改" else "创建纪念日", fontWeight = FontWeight.Medium)
                }
            }

            Spacer(Modifier.height(16.dp))

            // IME 适配：底部留白，确保输入框可滚动到键盘上方
            Spacer(Modifier.height(200.dp))
        }
    }

    // ── 公历日期选择弹窗（第三方滚轮） ──────────────────────────────
    if (showDatePicker) {
        WheelFullDatePickerDialog(
            title = "选择日期",
            currentYear = selectedYear,
            currentMonth = selectedMonth,
            currentDay = selectedDay,
            yearList = ((selectedYear - 100)..(selectedYear + 30)).toList(),
            onConfirm = { year, month, day ->
                selectedYear = year
                selectedMonth = month
                selectedDay = day
                showDatePicker = false
            },
            onDismiss = { showDatePicker = false }
        )
    }

    // ── 农历日期选择弹窗（第三方滚轮） ──────────────────────────────
    if (showLunarDatePicker) {
        WheelFullDatePickerDialog(
            title = "选择农历日期",
            currentYear = lunarYear,
            currentMonth = lunarMonth,
            currentDay = lunarDay,
            yearList = lunarYearRange,
            monthLabels = lunarMonthNames,
            dayLabels = lunarDayNames,
            fixedMaxDay = 30,
            onConfirm = { year, month, day ->
                lunarYear = year
                lunarMonth = month
                lunarDay = day
                showLunarDatePicker = false
            },
            onDismiss = { showLunarDatePicker = false }
        )
    }
}
