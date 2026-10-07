package com.autoledger.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

/**
 * 调试日志的读写。
 *
 * ## 四个数字必须分开
 *
 * 「共多少条」有一个唯一真相：**数据库里的实际行数**（[countAll]）。界面另外还要报
 * 「当前筛选范围内多少条」「这一页加载了多少条」「导出写出了多少条」——
 * 这三者各自来自自己的查询或写入计数，**绝不能拿列表长度冒充总数**（旧行为：列表上限 200
 * 却显示「共 200 条」，300 条库里有 100 条被藏了起来，且导出也只有 200 条）。
 *
 * ## 分页而不是调大常量
 *
 * [observePage] 用 LIMIT/OFFSET，页面只加载一页；「加载更多」按页追加。
 * 把 200 改成更大的硬编码只是把同一个问题推迟到 1000 条。
 */
@Dao
interface DebugNotificationDao {

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insert(entity: DebugNotificationEntity): Long

    @Query("SELECT * FROM debug_notification WHERE fingerprint = :fingerprint LIMIT 1")
    suspend fun findByFingerprint(fingerprint: String): DebugNotificationEntity?

    /** 按主键取一行：测试与诊断要看「某一行的当前内容」时用它。 */
    @Query("SELECT * FROM debug_notification WHERE id = :id LIMIT 1")
    suspend fun findById(id: Long): DebugNotificationEntity?

    /** 相同内容的第 N 次出现：只累加计数与最后出现时间，**不新增一行**。 */
    @Query(
        "UPDATE debug_notification SET dedupCount = :count, lastSeenAt = :seenAt " +
            "WHERE id = :id",
    )
    suspend fun bumpDuplicate(id: Long, count: Int, seenAt: Long)

    /** 解析出结果后回填阶段与原因码（记录发生在解析之前，所以要补一次写）。 */
    @Query("UPDATE debug_notification SET stage = :stage, outcome = :outcome WHERE captureId = :captureId")
    suspend fun recordOutcome(captureId: String, stage: String, outcome: String?)

    @Query(
        "SELECT * FROM debug_notification " +
            "ORDER BY postTime DESC, id DESC LIMIT :limit OFFSET :offset",
    )
    fun observePage(offset: Int, limit: Int): Flow<List<DebugNotificationEntity>>

    @Query("SELECT COUNT(*) FROM debug_notification")
    fun observeTotal(): Flow<Int>

    @Query("SELECT COUNT(*) FROM debug_notification")
    suspend fun countAll(): Int

    // ── 筛选（分页与导出共用同一套谓词） ──────────────────────────

    @Query(
        "SELECT COUNT(*) FROM debug_notification WHERE " +
            "(:since IS NULL OR postTime >= :since) " +
            "AND (:until IS NULL OR postTime < :until) " +
            "AND (:source IS NULL OR packageName = :source) " +
            "AND (:stage IS NULL OR stage = :stage)",
    )
    suspend fun countFiltered(since: Long?, until: Long?, source: String?, stage: String?): Int

    @Query(
        "SELECT * FROM debug_notification WHERE " +
            "(:since IS NULL OR postTime >= :since) " +
            "AND (:until IS NULL OR postTime < :until) " +
            "AND (:source IS NULL OR packageName = :source) " +
            "AND (:stage IS NULL OR stage = :stage) " +
            "ORDER BY postTime DESC, id DESC LIMIT :limit OFFSET :offset",
    )
    suspend fun listFiltered(
        since: Long?,
        until: Long?,
        source: String?,
        stage: String?,
        offset: Int,
        limit: Int,
    ): List<DebugNotificationEntity>

    /** 同一条通知在这条之前投递过几次——**通知更新保留版本**，不是覆盖。 */
    @Query("SELECT COUNT(*) FROM debug_notification WHERE notificationKey = :key AND postTime < :postTime")
    suspend fun countVersionsBefore(key: String, postTime: Long): Int

    /** 同一次处理过程的全部行（通知行 + 它产生的阶段事件）。 */
    @Query("SELECT * FROM debug_notification WHERE captureId = :captureId ORDER BY postTime ASC, id ASC")
    suspend fun listCapture(captureId: String): List<DebugNotificationEntity>

    // ── 保留策略（三个上限，先到先剪） ────────────────────────────

    /** 时间上限：早于 cutoff 的行一律删。 */
    @Query("DELETE FROM debug_notification WHERE postTime < :cutoff")
    suspend fun deleteBefore(cutoff: Long): Int

    /** 数量上限：只留最近 keep 条（**返回删了哪些时间范围**，由调用方汇总）。 */
    @Query(
        "DELETE FROM debug_notification WHERE id NOT IN " +
            "(SELECT id FROM debug_notification ORDER BY postTime DESC, id DESC LIMIT :keep)",
    )
    suspend fun trimCount(keep: Int): Int

    /** 单类容量上限：某一类（例如页面诊断）单独再设一个更小的上限。 */
    @Query(
        "DELETE FROM debug_notification WHERE kind = :kind AND id NOT IN " +
            "(SELECT id FROM debug_notification WHERE kind = :kind " +
            " ORDER BY postTime DESC, id DESC LIMIT :keep)",
    )
    suspend fun trimKind(kind: String, keep: Int): Int

    /** 被清理的时间范围（先查后删；返回被删行的最早/最晚时间）。 */
    @Query("SELECT MIN(postTime) AS minTime, MAX(postTime) AS maxTime, COUNT(*) AS count FROM debug_notification WHERE postTime < :cutoff")
    suspend fun statsBefore(cutoff: Long): CleanupStats?

    @Query("SELECT MIN(postTime) AS minTime, MAX(postTime) AS maxTime, COUNT(*) AS count FROM debug_notification WHERE id NOT IN " +
        "(SELECT id FROM debug_notification ORDER BY postTime DESC, id DESC LIMIT :keep)")
    suspend fun statsOverCount(keep: Int): CleanupStats?

    @Query("DELETE FROM debug_notification")
    suspend fun clearAll(): Int

    @Query(
        "SELECT COUNT(*) FROM debug_notification WHERE postTime >= :since AND packageName = 'com.tencent.mm'",
    )
    fun observeCountSince(since: Long): Flow<Int>

    @Query(
        "SELECT COUNT(*) FROM debug_notification WHERE postTime >= :since AND looksLikePayment = 1",
    )
    fun observeHintCountSince(since: Long): Flow<Int>
}

/** 清理统计的投影。Room 支持一行三列的简单投影。 */
data class CleanupStats(val minTime: Long?, val maxTime: Long?, val count: Int)

@Dao
interface DebugLogMetaDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(meta: DebugLogMetaEntity)

    @Query("SELECT * FROM debug_log_meta WHERE id = 1")
    fun observe(): Flow<DebugLogMetaEntity?>

    @Query("SELECT * FROM debug_log_meta WHERE id = 1")
    suspend fun get(): DebugLogMetaEntity?
}
