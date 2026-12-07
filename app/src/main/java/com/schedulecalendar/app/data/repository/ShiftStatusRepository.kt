// app/src/main/java/com/schedulecalendar/app/data/repository/ShiftStatusRepository.kt
package com.schedulecalendar.app.data.repository
import com.schedulecalendar.app.domain.util.AppLog
import com.schedulecalendar.app.domain.util.LogTags

import com.schedulecalendar.app.data.db.dao.ShiftStatusDao
import com.schedulecalendar.app.domain.model.BUILTIN_STATUSES
import com.schedulecalendar.app.domain.model.ShiftStatus
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class ShiftStatusRepository @Inject constructor(
    private val dao: ShiftStatusDao
) {
    /** 附加状态数据变更信号：写操作后发出，供小组件等全局监听者响应 */
    private val _changeSignal = MutableSharedFlow<Unit>(replay = 1, extraBufferCapacity = 1)
    val changeSignal: Flow<Unit> = _changeSignal.asSharedFlow()

    private fun notifyChanged() {
        if (_changeSignal.tryNotifyChanged()) return
        // 缓冲满（replay 1 + extra 1 ⇒ 连续第 3 次发射失败）分两种性质：
        // ① 无订阅者（冷启动时还没人订阅）→ 正常，值留在 replay 缓存，后来的订阅者必得最新 → D 级；
        // ② 有订阅者却没消费 → 订阅方可能真漏了一次刷新（界面不更新）→ 保留 W 级线索。
        if (_changeSignal.hasActiveCollector()) {
            AppLog.w(LogTags.SHIFT_STATUS_REPOSITORY, "changeSignal emit dropped: buffer full, collector exists")
        } else {
            AppLog.d(LogTags.SHIFT_STATUS_REPOSITORY, "changeSignal emit dropped: buffer full, no collector (expected)")
        }
    }

    /** 观察有效（未归档）的状态 */
    fun observeActive(): Flow<List<ShiftStatus>> =
        dao.observeActive().map { list -> list.map { it.toDomain() } }

    /** 观察所有状态（含内置：请假、调休），内置在最前，去重 */
    fun observeAllWithBuiltin(): Flow<List<ShiftStatus>> {
        val builtinIds = BUILTIN_STATUSES.map { it.id }.toSet()
        return dao.observeActive().map { list ->
            BUILTIN_STATUSES + list.filter { it.id !in builtinIds }.map { it.toDomain() }
        }
    }

    suspend fun getAll(): List<ShiftStatus> = dao.getAll().map { it.toDomain() }
    /** 状态总数（轻量指纹查询） */
    suspend fun countAll(): Int = dao.countAll()

    /** 获取所有状态（**含已归档**）+ 内置状态，仅用于历史数据查找 */
    suspend fun getAllIncludingArchivedWithBuiltin(): List<ShiftStatus> {
        val builtinIds = BUILTIN_STATUSES.map { it.id }.toSet()
        return BUILTIN_STATUSES + dao.getAll().map { it.toDomain() }.filter { it.id !in builtinIds }
    }

    /**
     * 保存状态。
     * @return true=已写入；false=被跳过（内置状态不可写）。
     */
    suspend fun save(item: ShiftStatus): Boolean {
        if (item.builtIn) {
            AppLog.w(LogTags.SHIFT_STATUS_REPOSITORY, "skip save of builtIn status: ${item.id}")
            return false
        }
        dao.upsert(item.toEntity()); notifyChanged()
        return true
    }
    /** 归档项目（逻辑删除） */
    suspend fun archive(id: String) { dao.archiveById(id, java.time.Instant.now().toString()); notifyChanged() }
    suspend fun delete(id: String) { dao.deleteById(id); notifyChanged() }
    suspend fun deleteAllUserDefined() { dao.deleteAllUserDefined(); notifyChanged() }
}
