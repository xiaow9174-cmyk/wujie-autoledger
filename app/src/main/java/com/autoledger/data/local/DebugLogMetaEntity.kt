package com.autoledger.data.local

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.PrimaryKey

/**
 * 调试日志的**保留与清理记录**（单行表）。
 *
 * 为什么单独一行而不是把清理痕迹写进日志本身：清理会删掉日志，把「谁删了谁」写进被删的表里，
 * 下一次清理就把它自己删掉了。
 *
 * `historyCountKnown = false` 是本表最诚实的一条：旧版本清理过多少条，
 * **已经无从得知**——没有记录就是没有记录，界面必须写「未知」，不补算也不编一个数。
 */
@Entity(tableName = "debug_log_meta")
data class DebugLogMetaEntity(
    @PrimaryKey val id: Int = SINGLE_ROW_ID,

    /** 最近一次清理时间；0 表示从未清理过。 */
    val lastCleanupAt: Long = 0,

    /** 最近一次清理掉的条数。 */
    val lastCleanupCount: Int = 0,

    /** 最近一次清理覆盖的时间范围（被删行的最早 / 最晚时间）。 */
    val lastCleanupFrom: Long = 0,
    val lastCleanupTo: Long = 0,

    /** 旧版本（没有本表的版本）清理掉的条数是否可考。false → 界面显示「未知」。 */
    @ColumnInfo(defaultValue = "0")
    val historyCountKnown: Boolean = false,
) {
    companion object {
        const val SINGLE_ROW_ID = 1
    }
}
