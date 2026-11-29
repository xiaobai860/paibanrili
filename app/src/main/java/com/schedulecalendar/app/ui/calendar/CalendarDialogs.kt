// app/src/main/java/com/schedulecalendar/app/ui/calendar/CalendarDialogs.kt
package com.schedulecalendar.app.ui.calendar

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * 日历页的弹窗与模式工具栏集合
 *
 * 从 CalendarScreen.kt 拆出，避免单文件职责过载（原文件 >2400 行）。
 * 均为 internal：仅对本模块内 CalendarScreen 暴露。
 */

@Composable
internal fun BuiltinTag() {
    Surface(
        shape = RoundedCornerShape(4.dp),
        color = MaterialTheme.colorScheme.primary.copy(alpha = 0.12f)
    ) {
        Text(
            text  = "内置",
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp),
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp)
        )
    }
}

@Composable
internal fun CopyMonthDialog(
    currentYear:  Int,
    currentMonth: Int,
    onConfirm:    (dstYear: Int, dstMonth: Int, overwrite: Boolean) -> Unit,
    onDismiss:    () -> Unit
) {
    val nextMonthYear  = if (currentMonth == 12) currentYear + 1 else currentYear
    val nextMonth      = if (currentMonth == 12) 1 else currentMonth + 1
    var dstYear        by remember { mutableIntStateOf(nextMonthYear) }
    var dstMonth       by remember { mutableIntStateOf(nextMonth) }
    var overwrite      by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title  = { Text("复制排班到其他月") },
        text   = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("将 ${currentYear}年${currentMonth}月 的排班复制到：",
                    style = MaterialTheme.typography.bodyMedium)
                Row(verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("目标年份：", style = MaterialTheme.typography.bodyMedium)
                    IconButton(onClick = { dstYear-- }, modifier = Modifier.size(48.dp)) {
                        Icon(Icons.Default.Remove, "减年")
                    }
                    Text("${dstYear}年", fontWeight = FontWeight.Bold)
                    IconButton(onClick = { dstYear++ }, modifier = Modifier.size(48.dp)) {
                        Icon(Icons.Default.Add, "加年")
                    }
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    (1..12).forEach { m ->
                        val selected = m == dstMonth
                        Surface(
                            shape    = RoundedCornerShape(8.dp),
                            color    = if (selected) MaterialTheme.colorScheme.primary
                                       else MaterialTheme.colorScheme.surfaceVariant,
                            modifier = Modifier.weight(1f).clickable { dstMonth = m }
                        ) {
                            Text("$m", textAlign = TextAlign.Center,
                                style  = MaterialTheme.typography.bodySmall,
                                color     = if (selected) MaterialTheme.colorScheme.onPrimary
                                            else MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier  = Modifier.padding(vertical = 6.dp))
                        }
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = overwrite, onCheckedChange = { overwrite = it })
                    Text("覆盖已有排班", style = MaterialTheme.typography.bodyMedium)
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(dstYear, dstMonth, overwrite) }) {
                Text("确认复制")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        }
    )
}

// ════════════════════════════════════════════════════════════════════════════
// 复制排班工具栏
// ════════════════════════════════════════════════════════════════════════════

@Composable
internal fun CopyRangeToolbar(
    phase: Int,
    sourceCount: Int,
    sourceStart: String?,
    sourceEnd: String?,
    targetDate: String?,
    onConfirmPhase1: () -> Unit,
    onClearSelection: () -> Unit,
    onBackToPhase1: () -> Unit,
    onConfirmExecute: () -> Unit,
    onCancel: () -> Unit
) {
    Surface(
        Modifier.fillMaxWidth(),
        color = MaterialTheme.colorScheme.tertiaryContainer,
        shadowElevation = 4.dp
    ) {
        Column(Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
            // 动态提示语
            // 以 phase 为 when 的主体（原先是无主体的 when + 一串 phase == N 条件）
            val tipText = when (phase) {
                1 -> when {
                    sourceCount == 0 -> "请选择要复制的源日期范围"
                    sourceEnd == null -> "已选起始日期：$sourceStart，请点击结束日期"
                    else -> "已选范围：$sourceStart ~ $sourceEnd（${sourceCount}天）"
                }
                else -> when {
                    targetDate == null -> "请点击目标起始位置"
                    else -> "目标起始位置：$targetDate"
                }
            }
            Text(
                text = tipText,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onTertiaryContainer,
                modifier = Modifier.padding(bottom = 6.dp)
            )

            // 按钮行
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (phase == 1) {
                    OutlinedButton(
                        onClick = onConfirmPhase1,
                        enabled = sourceEnd != null,
                        modifier = Modifier.weight(1f),
                        contentPadding = PaddingValues(vertical = 6.dp)
                    ) {
                        Text("确认复制", style = MaterialTheme.typography.bodyMedium)
                    }
                    OutlinedButton(
                        onClick = onClearSelection,
                        enabled = sourceCount > 0,
                        modifier = Modifier.weight(1f),
                        contentPadding = PaddingValues(vertical = 6.dp)
                    ) {
                        Text("取消选择", style = MaterialTheme.typography.bodyMedium)
                    }
                    OutlinedButton(
                        onClick = onCancel,
                        modifier = Modifier.weight(1f),
                        contentPadding = PaddingValues(vertical = 6.dp)
                    ) {
                        Text("退出", style = MaterialTheme.typography.bodyMedium)
                    }
                } else {
                    OutlinedButton(
                        onClick = onConfirmExecute,
                        enabled = targetDate != null,
                        modifier = Modifier.weight(1f),
                        contentPadding = PaddingValues(vertical = 6.dp)
                    ) {
                        Text("确认应用", style = MaterialTheme.typography.bodyMedium)
                    }
                    OutlinedButton(
                        onClick = onBackToPhase1,
                        modifier = Modifier.weight(1f),
                        contentPadding = PaddingValues(vertical = 6.dp)
                    ) {
                        Text("返回上一级", style = MaterialTheme.typography.bodyMedium)
                    }
                    OutlinedButton(
                        onClick = onCancel,
                        modifier = Modifier.weight(1f),
                        contentPadding = PaddingValues(vertical = 6.dp)
                    ) {
                        Text("退出", style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
        }
    }
}
