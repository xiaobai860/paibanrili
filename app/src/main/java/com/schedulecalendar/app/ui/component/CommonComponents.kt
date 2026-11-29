// app/src/main/java/com/schedulecalendar/app/ui/component/CommonComponents.kt
package com.schedulecalendar.app.ui.component

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.AccessTime
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.schedulecalendar.app.domain.util.hexToColorSafe
import com.schedulecalendar.app.ui.theme.ShiftPresetColors
import kotlinx.coroutines.delay
import kotlin.time.Duration.Companion.milliseconds

/** 顶部 AppBar with back button */
@Composable
fun ScheduleTopBar(
    title: String,
    onBack: (() -> Unit)? = null,
    actions: @Composable RowScope.() -> Unit = {}
) {
    // title 为空且无导航图标和操作按钮时，不渲染任何内容以节省空间
    if (title.isEmpty() && onBack == null && actions == {}) return

    TopAppBar(
        windowInsets = WindowInsets(0, 0, 0, 0),
        title = { Text(title, fontWeight = FontWeight.SemiBold) },
        navigationIcon = {
            if (onBack != null) {
                IconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
                }
            }
        },
        actions = actions,
        colors = TopAppBarDefaults.topAppBarColors(
            containerColor    = MaterialTheme.colorScheme.surface,
            titleContentColor = MaterialTheme.colorScheme.onSurface
        )
    )
}

/** 班次颜色选择器（2行×6列，共12色；每行 6 个单元格均分水平空间，圆形自适应不挤压变形） */
@Composable
fun ColorPicker(selected: String, onSelect: (String) -> Unit) {
    val rows = ShiftPresetColors.chunked(6)
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        rows.forEach { rowColors ->
            // 固定尺寸圆点 + 水平均分（SpaceEvenly 自带间隙），不再随宽度撑大
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceEvenly
            ) {
                rowColors.forEach { hex ->
                    val color = hexToColorSafe(hex, Color.Gray)
                    Box(
                        Modifier
                            .size(34.dp)
                            .clip(CircleShape)
                            .background(color)
                            .then(if (hex == selected) Modifier.border(2.dp, MaterialTheme.colorScheme.onSurface, CircleShape) else Modifier)
                            .clickable { onSelect(hex) }
                    )
                }
            }
        }
    }
}

/** 月份切换导航 */
@Composable
fun MonthNavigator(year: Int, month: Int, onPrev: () -> Unit, onNext: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center) {
        IconButton(onClick = onPrev) { Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, "上月") }
        Text("${year}年${month}月", style = MaterialTheme.typography.titleLarge)
        IconButton(onClick = onNext) { Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, "下月") }
    }
}


/**
 * 禁用浮动标签动画的 OutlinedTextField 颜色配置。
 * 将 focusedLabelColor 与 unfocusedLabelColor 设为相同值，
 * label 始终常驻显示在边框固定位置，不随焦点状态产生视觉差异。
 */
@Composable
fun stableLabelColors() = OutlinedTextFieldDefaults.colors(
    focusedLabelColor   = MaterialTheme.colorScheme.onSurfaceVariant,
    unfocusedLabelColor = MaterialTheme.colorScheme.onSurfaceVariant
)

/**
 * 时间选择器输入框 —— 点击后弹出 Material3 TimePicker 对话框。
 * 当提供 [onRequestDialog] 时，点击仅触发回调（由父级渲染对话框，适用于 LazyColumn 等场景）；
 * 否则使用内部对话框（自包含）。
 *
 * @param time        当前时间字符串，格式 "HH:mm"，空字符串表示未设置
 * @param onTimeChange 用户选择新时间后的回调
 * @param label       输入框标签文字
 * @param enabled     是否可交互
 * @param defaultTime 默认时间字符串，格式 "HH:mm"，当 time 为空时用作选择器初始值
 * @param onRequestDialog 可选回调，提供后点击仅触发此回调；未提供时使用内部对话框
 * @param modifier    外部修饰符
 */
@Composable
fun TimePickerField(
    time: String,
    onTimeChange: (String) -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    defaultTime: String = "",
    onRequestDialog: (() -> Unit)? = null
) {
    var showDialog by remember { mutableStateOf(false) }

    val effectiveTime = time.ifEmpty { defaultTime }
    val parts   = effectiveTime.split(":")
    val initH   = parts.getOrNull(0)?.toIntOrNull()?.coerceIn(0, 23) ?: 8
    val initM   = parts.getOrNull(1)?.toIntOrNull()?.coerceIn(0, 59) ?: 0

    Box(modifier = modifier.clickable(enabled = enabled) {
        if (onRequestDialog != null) onRequestDialog() else showDialog = true
    }) {
        OutlinedTextField(
            value         = time,
            onValueChange = {},
            label         = { Text(label) },
            placeholder   = { Text("HH:mm") },
            readOnly      = true,
            enabled       = false,
            trailingIcon  = {
                Icon(Icons.Default.AccessTime, contentDescription = "选择时间",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant)
            },
            modifier      = Modifier.fillMaxWidth(),
            singleLine    = true,
            colors        = OutlinedTextFieldDefaults.colors(
                disabledTextColor         = MaterialTheme.colorScheme.onSurface,
                disabledBorderColor       = MaterialTheme.colorScheme.outline,
                disabledLabelColor        = MaterialTheme.colorScheme.onSurfaceVariant,
                disabledPlaceholderColor  = MaterialTheme.colorScheme.onSurfaceVariant,
                disabledTrailingIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                focusedLabelColor         = MaterialTheme.colorScheme.onSurfaceVariant,
                unfocusedLabelColor       = MaterialTheme.colorScheme.onSurfaceVariant
            )
        )
    }

    // 仅当未提供 onRequestDialog 时使用内部对话框
    if (onRequestDialog == null && showDialog) {
        val state = rememberTimePickerState(
            initialHour   = initH,
            initialMinute = initM,
            is24Hour      = true
        )
        AlertDialog(
            onDismissRequest = { showDialog = false },
            title = { Text(label, style = MaterialTheme.typography.titleMedium) },
            text  = {
                Column(
                    modifier            = Modifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    TimePicker(state = state)
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    val hh = state.hour.toString().padStart(2, '0')
                    val mm = state.minute.toString().padStart(2, '0')
                    onTimeChange("$hh:$mm")
                    showDialog = false
                }) { Text("确定") }
            },
            dismissButton = {
                TextButton(onClick = { showDialog = false }) { Text("取消") }
            }
        )
    }
}

/**
 * IME 自适应输入框 —— 自动处理软键盘遮挡问题。
 *
 * 核心机制：
 * 1. 获得焦点时等待 IME 弹出，然后精确滚动父容器使输入框下边缘刚好在键盘上方
 * 2. 内容增长导致高度变化时再次触发滚动
 * 3. 对于 Column+verticalScroll：传入 scrollState，自动精确计算滚动位置
 * 4. 对于 LazyColumn：通过 onFocused 回调由调用方处理滚动
 *
 * @param scrollState  父级 Column 的 ScrollState，传入后自动处理滚动
 * @param onFocused    LazyColumn 场景下的回调，获得焦点并等待 IME 后触发
 */
@Composable
fun ImeAdaptiveOutlinedTextField(
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    label: @Composable (() -> Unit)? = null,
    placeholder: @Composable (() -> Unit)? = null,
    leadingIcon: @Composable (() -> Unit)? = null,
    trailingIcon: @Composable (() -> Unit)? = null,
    singleLine: Boolean = false,
    minLines: Int = 1,
    maxLines: Int = if (singleLine) 1 else Int.MAX_VALUE,
    textStyle: TextStyle? = null,
    scrollState: ScrollState? = null,
    onFocused: (suspend () -> Unit)? = null
) {
    var isFocused by remember { mutableStateOf(false) }
    val fieldHeight = remember { mutableIntStateOf(0) }
    val fieldYInRoot = remember { mutableFloatStateOf(0f) }
    val density = LocalDensity.current
    val view = LocalView.current

    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        label = label,
        placeholder = placeholder,
        leadingIcon = leadingIcon,
        trailingIcon = trailingIcon,
        singleLine = singleLine,
        minLines = minLines,
        maxLines = maxLines,
        textStyle = textStyle ?: LocalTextStyle.current,
        modifier = modifier
            .onFocusChanged { focusState ->
                isFocused = focusState.isFocused
            }
            .onSizeChanged { size ->
                fieldHeight.intValue = size.height
            }
            .onGloballyPositioned { coordinates: LayoutCoordinates ->
                fieldYInRoot.floatValue = coordinates.positionInRoot().y
            }
    )

    // 精确滚动：使输入框下边缘刚好在 IME 键盘上方
    suspend fun scrollAboveIme() {
        if (scrollState != null) {
            val fieldY = fieldYInRoot.floatValue
            val fieldBottom = fieldY + fieldHeight.intValue

            val windowRect = android.graphics.Rect()
            view.getWindowVisibleDisplayFrame(windowRect)

            val marginPx = with(density) { 16.dp.toPx() }
            val imeTopWithMargin = windowRect.bottom.toFloat() - marginPx

            val overflow = fieldBottom - imeTopWithMargin
            if (overflow > 0) {
                val target = (scrollState.value + overflow.toInt())
                    .coerceIn(0, scrollState.maxValue)
                scrollState.scrollTo(target)
            }
        } else {
            onFocused?.invoke()
        }
    }

    // 触发器 1：获得焦点时 → 等待 IME 完全弹出后滚动
    LaunchedEffect(isFocused) {
        if (isFocused) {
            delay(400.milliseconds)
            scrollAboveIme()
        }
    }

    // 触发器 2：内容增长导致高度变化时 → 快速重新滚动保持可见
    LaunchedEffect(fieldHeight.intValue) {
        if (isFocused && fieldHeight.intValue > 0) {
            delay(100.milliseconds)
            scrollAboveIme()
        }
    }
}

/**
 * 紧凑型选择框：替代 FilterChip（放在这里供多页面共用）。
 *
 * FilterChip 内部左右内边距固定（Material3 未提供调整参数），在多等分窄框内文本容易换行
 * （如纪念日页的 5 枚提醒时间 chip，最后一枚会被挤成三行）；
 * 此组件内边距可调（horizontal 4dp），文本居中、贴框显示，放不下时才自然换行（不裁切、不省略）。
 * 选中态使用主题主色 + 反白文字，对比明显。
 */
@Composable
fun CompactChoiceChip(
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