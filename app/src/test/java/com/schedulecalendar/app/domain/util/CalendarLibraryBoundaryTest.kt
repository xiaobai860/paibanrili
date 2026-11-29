// app/src/test/java/com/schedulecalendar/app/domain/util/CalendarLibraryBoundaryTest.kt
package com.schedulecalendar.app.domain.util

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * **历法库（tyme4j）使用边界**守护。
 *
 * ## 为什么要这条
 * 项目里所有历法计算（农历/干支/八字/黄历全字段/节气/物候/伏天/数九/梅雨/传统节日…）
 * 都由第三方库 tyme4j 计算，**不自己查表**（历史上胎神/二十八宿/建除/神煞都曾是自研
 * 占位算法，与真实历法不符，已全部改为库计算）。
 *
 * 但「库驱动」只是**约定**：任何人在任何页面里手写一张宜忌/神煞查表、或在 `ui/` 里
 * 直接调库，编译器都不会报错，测出来也未必能发现 ⇒ 需要一条**机器强制**的边界：
 *
 * ## 规则
 * 1. **生产代码**（`main` 与 `lint` 模块）里，只有两个「网关文件」可以直接 import tyme4j：
 *    - `domain/model/LunarCalendar.kt` —— 历法网关（唯一的历法计算入口）
 *    - `domain/model/HolidayData.kt` —— 节假日网关（节气查询）
 *    其余文件一律禁止 import（防止绕过封装、在页面里各写各的）。
 * 2. **测试代码**里，只有「对账 / 交叉验证」用途的文件可以直接 import 库
 *    （它们必须**独立**于我们的封装去读原始数据，否则测的就不是我们的封装）；
 *    其余测试同样禁止（防止测试绕过封装，导致封装本身失去覆盖）。
 * 3. 禁止用**全限定名**（`com.tyme.xxx.SolarDay.fromYmd(...)`）绕过 import 规则。
 * 4. 白名单不能被「占坑」：两个网关文件必须**真的**在用 tyme4j，
 *    否则说明网关已空，白名单应当收紧。
 *
 * ## 例外
 * 真正需要直接访问库的场景（新增对账测试等），请在该文件里显式登记到白名单，
 * 并在注释里写明理由 —— 白名单变更需要 review，这是刻意的摩擦。
 */
class CalendarLibraryBoundaryTest {

    /**
     * 生产侧允许直接 import 库的文件（**后缀匹配**，与单元测试的工作目录无关：
     * 工作目录可能是仓库根（`app/src/main/...`）也可能是 app 模块目录（`src/main/...`））。
     */
    private val mainGateways = setOf(
        "main/java/com/schedulecalendar/app/domain/model/LunarCalendar.kt",
        "main/java/com/schedulecalendar/app/domain/model/HolidayData.kt"
    )

    /** 测试侧允许直接 import 库的文件（对账 / 交叉验证，必须独立于我们的封装；后缀匹配） */
    private val testGateways = setOf(
        "test/java/com/schedulecalendar/app/domain/model/HolidayDataCrossCheckTest.kt",
        "test/java/com/schedulecalendar/app/domain/model/TymeAlmanacTest.kt"
    )

    @Test
    fun productionCode_onlyGatewaysMayUseLibrary() {
        val violations = mutableListOf<String>()
        forEachMainSource { path, code ->
            if (isGateway(path, mainGateways)) return@forEachMainSource
            val hits = libraryUsages(code)
            if (hits.isNotEmpty()) {
                violations += "${path.substringAfterLast("/app/src/")} → ${hits.joinToString()}"
            }
        }
        assertTrue(
            "生产代码只允许在网关文件（${mainGateways.joinToString { it.substringAfterLast('/') }}）里直接使用 tyme4j；" +
                "其余文件必须走 LunarCalendar / HolidayData 封装。以下为违规：\n" +
                violations.joinToString("\n"),
            violations.isEmpty()
        )
    }

    @Test
    fun testCode_onlyCrossCheckFilesMayUseLibrary() {
        val violations = mutableListOf<String>()
        forEachTestSource { path, code ->
            if (isGateway(path, testGateways)) return@forEachTestSource
            val hits = libraryUsages(code)
            if (hits.isNotEmpty()) {
                violations += "${path.substringAfterLast("/app/src/")} → ${hits.joinToString()}"
            }
        }
        assertTrue(
            "测试代码只有「对账 / 交叉验证」文件（${testGateways.joinToString { it.substringAfterLast('/') }}）" +
                "可直接访问 tyme4j（须独立于我们的封装）；其余测试请走 LunarCalendar / HolidayData。以下为违规：\n" +
                violations.joinToString("\n"),
            violations.isEmpty()
        )
    }

    /** 白名单不能占坑：两个网关必须真的在用库 */
    @Test
    fun gatewaysActuallyUseTheLibrary() {
        for (rel in listOf("app/src/main/java/com/schedulecalendar/app/domain/model/LunarCalendar.kt", "app/src/main/java/com/schedulecalendar/app/domain/model/HolidayData.kt")) {
            val file = locate(rel)
            assertTrue(
                "$rel 是历法网关，必须真的 import tyme4j（若已不再使用，请把它移出白名单）",
                file.readText().contains("import com.tyme.")
            )
        }
    }

    // ── 工具 ────────────────────────────────────────────────────────────────────

    /**
     * 找出文件里对 tyme4j 的使用：
     * - `import com.tyme.xxx` —— 直接 import
     * - 非 import 位置出现的 `com.tyme.` —— 全限定名调用（绕过 import 规则）
     */
    private fun libraryUsages(code: String): List<String> {
        val stripped = stripComments(code)
        val hits = mutableListOf<String>()
        stripped.lineSequence().forEach { raw ->
            val line = raw.trim()
            if (line.startsWith("import ") && line.contains("com.tyme.")) {
                hits += line.removePrefix("import ").substringBefore(" as ")
            } else if (!line.startsWith("import ") && libFqn.containsMatchIn(line)) {
                hits += "全限定名调用：${line.take(80)}"
            }
        }
        return hits
    }

    private val libFqn = Regex("""\bcom\.tyme\.[A-Za-z]""")

    /**
     * 遍历生产源码（main 源集 + lint 模块）。
     *
     * ⚠️ **必须多候选路径**：单元测试的工作目录可能是「仓库根」也可能是「app 模块目录」
     * （取决于 Gradle 配置）⇒ 只写一种路径会导致**扫不到任何文件、测试变成永远通过的空壳**
     * （2026-11-30 首次实现就踩了这个坑：探针文件违规却没被抓到）。
     * 故这里同时尝试 `app/src/main` / `src/main` / `../src/main` 三种。
     */
    private fun forEachMainSource(action: (path: String, code: String) -> Unit) {
        val roots = mutableListOf<File>()
        listOf("app/src/main", "src/main", "../src/main", "lint/src/main", "../lint/src/main").forEach { rel ->
            val dir = File(rel)
            if (!dir.isDirectory) return@forEach
            roots += File(dir, "java")
            roots += File(dir, "kotlin")
        }
        val files = roots.filter { it.isDirectory }
            .flatMap { root ->
                root.walkTopDown()
                    .filter { f -> f.isFile && (f.name.endsWith(".kt") || f.name.endsWith(".java")) }
                    .toList()
            }
            .distinctBy { it.canonicalPath }
        // 防空壳：扫不到文件就说明路径候选不对，必须让测试失败而不是"假装通过"
        assertTrue(
            "生产源码扫描结果为空（工作目录=${File(".").absolutePath}）—— 路径候选已失效，测试会变成空壳",
            files.size >= minExpectedSourceFiles
        )
        files.forEach { f -> action(f.path, f.readText()) }
    }

    /** 遍历测试源码（test / androidTest 源集）；同样多候选路径 + 防空壳断言 */
    private fun forEachTestSource(action: (path: String, code: String) -> Unit) {
        val roots = mutableListOf<File>()
        listOf("app/src/test", "src/test", "../src/test", "app/src/androidTest", "src/androidTest", "../src/androidTest")
            .forEach { rel ->
                val dir = File(rel)
                if (!dir.isDirectory) return@forEach
                roots += File(dir, "java")
                roots += File(dir, "kotlin")
            }
        val files = roots.filter { it.isDirectory }
            .flatMap { root ->
                root.walkTopDown()
                    .filter { f -> f.isFile && (f.name.endsWith(".kt") || f.name.endsWith(".java")) }
                    .toList()
            }
            .distinctBy { it.canonicalPath }
        assertTrue(
            "测试源码扫描结果为空（工作目录=${File(".").absolutePath}）—— 路径候选已失效，测试会变成空壳",
            files.isNotEmpty()
        )
        files.forEach { f -> action(f.path, f.readText()) }
    }

    /** 生产源码文件数下限（低于此说明扫描范围不对，测试形同虚设） */
    private val minExpectedSourceFiles = 50

    /**
     * 去掉行注释与块注释（保留字符串字面量里的双斜杠与块注释起始符）。
     * 与 `LoggingConventionTest.stripComments` 同思路，避免把文档里的示例当成违规。
     *
     * ⚠️ 注意：Kotlin 的**块注释可嵌套** ⇒ 本注释里刻意不出现块注释起始符，
     * 否则注释会多嵌一层、后一个结束符闭不掉（编译报 Unclosed comment）。
     */
    private fun stripComments(src: String): String {
        val out = StringBuilder(src.length)
        var i = 0
        var inBlock = false
        var inStr = false
        var inChar = false
        while (i < src.length) {
            val c = src[i]
            if (inBlock) {
                if (c == '*' && i + 1 < src.length && src[i + 1] == '/') {
                    inBlock = false
                    i += 2
                    out.append("  ")
                    continue
                }
                if (c == '\n') out.append('\n') else out.append(' ')
                i++
                continue
            }
            if (inStr || inChar) {
                out.append(c)
                if (c == '\\' && i + 1 < src.length) {
                    out.append(src[i + 1])
                    i += 2
                    continue
                }
                if (inStr && c == '"') inStr = false
                else if (inChar && c == '\'') inChar = false
                i++
                continue
            }
            if (c == '"') { inStr = true; out.append(c); i++; continue }
            if (c == '\'') { inChar = true; out.append(c); i++; continue }
            if (c == '/' && i + 1 < src.length && src[i + 1] == '/') {
                while (i < src.length && src[i] != '\n') i++
                continue
            }
            if (c == '/' && i + 1 < src.length && src[i + 1] == '*') {
                inBlock = true
                i += 2
                out.append("  ")
                continue
            }
            out.append(c)
            i++
        }
        return out.toString()
    }

    private fun normalize(path: String): String = path.replace('\\', '/')

    /** 白名单判定：**后缀匹配**（与工作目录无关） */
    private fun isGateway(path: String, gateways: Set<String>): Boolean {
        val p = normalize(path)
        return gateways.any { p.endsWith(it) }
    }

    private fun locate(rel: String): File =
        listOf(File(rel), File("../$rel"), File(rel.removePrefix("app/")), File("../app/$rel"))
            .firstOrNull { it.exists() }
            ?: error("找不到文件：$rel")
}
