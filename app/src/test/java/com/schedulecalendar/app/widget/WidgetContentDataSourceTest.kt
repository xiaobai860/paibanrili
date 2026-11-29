package com.schedulecalendar.app.widget

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 「小组件内容必须在组合期直读数据源」的守护测试。
 *
 * ## 为什么需要它
 * Glance 的组件内容是一个**常驻组合**：session 复用时只做重组合（recomposition），
 * 数据由 SharedPreferences 里的 JSON 提供。内容里**每读一次**数据源就重新解析一次，
 * 所以「读」必须发生在**组合函数体里**，而不能被 `remember` 缓存成一次性结果：
 *
 * - 正确：组合体里直接 `prefs.getString(KEY_...)` → 每次重组合都拿到新数据；
 * - 错误：`val json = remember { prefs.getString(KEY_...) }` → 组合活着就永远拿第一次的值，
 *   组件会**一直显示旧数据**（内容不刷新），且运行时没有任何报错，极难察觉。
 *
 * 这是唯一会真的导致「组件内容不刷新」的写法陷阱，而它在代码里看不出问题、
 * 运行时也没有任何日志 —— 只能靠守护测试钉住。
 */
class WidgetContentDataSourceTest {

    /** 被守护的「内容函数 → 数据键」对照表 */
    private data class Target(
        /** 相对 app 模块的源文件路径 */
        val file: String,
        /** 内容组合函数名 */
        val function: String,
        /** 该内容读取的数据键 */
        val dataKey: String
    )

    private val targets = listOf(
        Target(
            file = "src/main/java/com/schedulecalendar/app/widget/ScheduleGlanceWidget.kt",
            function = "ClockInWidgetContent",
            dataKey = "KEY_WIDGET_JSON"
        ),
        Target(
            file = "src/main/java/com/schedulecalendar/app/widget/CalendarGlanceWidget.kt",
            function = "CalendarWidgetContent",
            dataKey = "KEY_CALENDAR_WIDGET_JSON"
        )
    )

    @Test
    fun widgetContentMustNotCacheDataSourceReadWithRemember() {
        val offenders = mutableListOf<String>()
        targets.forEach { t ->
            val src = locateFile(t.file).readText()

            // 前置：内容函数必须存在且真的在用这个数据键
            //（否则「没有 remember 缓存」会因为函数被改名而假通过）
            assertTrue(
                "${t.file} 里找不到内容函数 ${t.function}（被改名或删除了？）",
                src.contains("fun ${t.function}(")
            )
            assertTrue(
                "${t.file} 里没有出现 ${t.dataKey} —— 组件数据键被改名了？",
                src.contains(t.dataKey)
            )

            // 禁止 remember（含带 key 的形式）包住数据键的读取
            // 形如：remember { prefs.getString(KEY_WIDGET_JSON, "") }
            //      remember(Unit) { prefs.getString(KEY_WIDGET_JSON, "") }
            val cached = Regex(
                """remember\s*(\([^)]*\))?\s*\{[^}]*${Regex.escape(t.dataKey)}"""
            )
            if (cached.containsMatchIn(src)) {
                offenders += "${t.file}: ${t.dataKey} 的读取被 remember 缓存了" +
                    "（组件内容是常驻组合，缓存后永远显示第一次读到的旧数据）"
            }
        }
        assertTrue(
            "小组件内容必须每次组合都直读数据源，不能用 remember 缓存：\n" +
                offenders.joinToString("\n"),
            offenders.isEmpty()
        )
    }

    /**
     * 数据源的读取必须发生在**内容组合函数体里**（不能挪到组合之外）。
     *
     * 现状两个内容函数都是在组合体里直接读 SharedPreferences；
     * 这条断言保证「读」不会被人挪走（例如挪进 ViewModel 再 remember），
     * 否则同样会出现「组件内容不刷新且无报错」。
     */
    @Test
    fun widgetContentReadsDataSourceInsideCompositionBody() {
        targets.forEach { t ->
            val src = locateFile(t.file).readText()
            val body = extractFunctionBody(src, t.function)
            assertTrue(
                "${t.file} 里找不到 ${t.function} 的函数体（源码结构变了？）",
                body.isNotEmpty()
            )
            assertTrue(
                "${t.file} 的 ${t.function} 函数体里没有出现 ${t.dataKey} —— " +
                    "数据源的读取必须写在组合函数体里（每次组合重新读）",
                body.contains(t.dataKey)
            )
        }
    }

    // ── 工具 ──────────────────────────────────────────────────────────────────

    /**
     * 定位 app 模块内的源文件。
     *
     * 单测的工作目录是**模块目录** `app/`，所以相对路径以 `src/main/...` 开头；
     * 同时兼容从仓库根目录运行的情况。
     */
    private fun locateFile(vararg candidates: String): File =
        candidates.map { File(it) }
            .firstOrNull { it.exists() }
            ?: error("找不到文件（尝试过：${candidates.toList()}）")

    /**
     * 取出 `fun <name>(...) { ... }` 的函数体文本（按大括号配对）。
     *
     * 找不到函数时返回空串（由调用方断言报错）。
     */
    private fun extractFunctionBody(src: String, function: String): String {
        val sig = src.indexOf("fun $function(")
        if (sig < 0) return ""
        val open = src.indexOf('{', sig)
        if (open < 0) return ""
        var depth = 0
        var i = open
        while (i < src.length) {
            when (src[i]) {
                '{' -> depth++
                '}' -> {
                    depth--
                    if (depth == 0) return src.substring(open + 1, i)
                }
            }
            i++
        }
        return ""
    }
}
