// app/src/main/java/com/schedulecalendar/app/data/repository/ShiftBreakRepository.kt
package com.schedulecalendar.app.data.repository
import com.schedulecalendar.app.domain.util.AppLog
import com.schedulecalendar.app.domain.util.LogTags

import com.schedulecalendar.app.data.db.dao.ShiftBreakDao
import com.schedulecalendar.app.domain.model.ShiftBreak
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.map

@Singleton
class ShiftBreakRepository @Inject constructor(
    private val dao: ShiftBreakDao
) {
    /**
     * 数据变更信号：写操作后发出。
     * 与 ScheduleRepository/ShiftRepository 保持一致，供「修改休息时段后刷新小组件」等场景监听
     * （此前该仓库无信号，WidgetSync 收不到休息时段变更）。
     */
    private val _changeSignal = MutableSharedFlow<Unit>(replay = 1, extraBufferCapacity = 1)
    val changeSignal: Flow<Unit> = _changeSignal.asSharedFlow()

    private fun notifyChanged() {
        if (_changeSignal.tryNotifyChanged()) return
        // 缓冲满（replay 1 + extra 1 ⇒ 连续第 3 次发射失败）分两种性质：
        // ① 无订阅者（冷启动时还没人订阅）→ 正常，值留在 replay 缓存，后来的订阅者必得最新 → D 级；
        // ② 有订阅者却没消费 → 订阅方可能真漏了一次刷新（界面不更新）→ 保留 W 级线索。
        if (_changeSignal.hasActiveCollector()) {
            AppLog.w(LogTags.SHIFT_BREAK_REPOSITORY, "changeSignal emit dropped: buffer full, collector exists")
        } else {
            AppLog.d(LogTags.SHIFT_BREAK_REPOSITORY, "changeSignal emit dropped: buffer full, no collector (expected)")
        }
    }

    /** 观察有效（未归档）的时段 */
    fun observeActive(): Flow<List<ShiftBreak>> = dao.observeActive().map { it.map { e -> e.toDomain() } }
    suspend fun getAll(): List<ShiftBreak> = dao.getAll().map { it.toDomain() }
    /** 休息时段总数（轻量指纹查询） */
    suspend fun countAll(): Int = dao.countAll()
    suspend fun getAllWithArchived(): List<ShiftBreak> = dao.getAllWithArchived().map { it.toDomain() }
    suspend fun save(item: ShiftBreak) { dao.upsert(item.toEntity()); notifyChanged() }
    /** 归档项目（逻辑删除） */
    suspend fun archive(id: String) { dao.archiveById(id, java.time.Instant.now().toString()); notifyChanged() }
    suspend fun delete(id: String) { dao.deleteById(id); notifyChanged() }
    suspend fun deleteAll() { dao.deleteAll(); notifyChanged() }
}
