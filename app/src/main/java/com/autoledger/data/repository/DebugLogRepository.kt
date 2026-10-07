package com.autoledger.data.repository

import com.autoledger.data.local.CleanupStats
import com.autoledger.data.local.DebugLogMetaDao
import com.autoledger.data.local.DebugLogMetaEntity
import com.autoledger.data.local.DebugNotificationDao
import com.autoledger.data.local.DebugNotificationEntity
import com.autoledger.data.model.NormalizedNotification
import com.autoledger.data.model.NotificationData
import com.autoledger.diagnostics.DiagnosticEvent
import com.autoledger.util.Fingerprint
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf

/**
 * 调试日志仓库。只负责把通知与诊断落到本机数据库，不做任何交易判断。
 *
 * ## 保留策略（三个上限，先到先剪）
 *
 * | 上限 | 值 | 说明 |
 * |---|---|---|
 * | 时间 | 最近 7 天 | 老于 7 天的行一律删 |
 * | 数量 | 最多 10,000 条 | 超过只留最近的 |
 * | 单类容量 | 页面诊断 500 条 | 高频转储不能把支付证据挤掉 |
 * | 单字段体积 | 正文 4,000 / 结构 8,000 字符 | 超过即截断并**标记截断** |
 *
 * 参数写在 `Companion` 上并且**在界面里如实显示**：日志页不能一边写「最多保留 300 条」
 * 一边实际保留 10,000 条。
 *
 * ## 为什么清理要单独记账
 *
 * 清理会删行，把「删了多少、删的哪段时间」写进被删的表里，下一次清理会把它自己删掉。
 * 所以 [DebugLogMetaEntity] 单独一行；旧版本清理掉的数量在这里永远是**未知**，
 * 不补算也不编造。
 *
 * ## 合并只合并「完全相同」的内容
 *
 * 重复投递的通知、重复写的诊断（同一个空页面转储刷屏）按指纹合并成一行，
 * 记 [DebugNotificationEntity.dedupCount] / 首次 / 最后时间。**不同付款的指纹不同，
 * 绝不合并**——降噪不能把真实账务的证据吃掉。
 */
class DebugLogRepository(
    private val dao: DebugNotificationDao,
    private val metaDao: DebugLogMetaDao? = null,
    private val now: () -> Long = System::currentTimeMillis,
    /**
     * 把一段读取包进一个数据库事务。
     *
     * 注入而不是直接依赖 Room：仓库层的单测用假 DAO，没有数据库可开事务；
     * 默认实现是「不开事务、直接跑」，生产侧由 `AutoLedgerApp` 传入
     * `database.withTransaction { … }`——**导出的一致性快照全靠它**。
     */
    private val transaction: suspend (suspend () -> Unit) -> Unit = { it() },
    /**
     * 保留上限。生产用默认值（界面上显示的也是这些常量）；
     * 测试注入更小的值，才可能在几秒内验证「超出上限就剪」这件事。
     */
    private val limits: RetentionLimits = RetentionLimits(),
) {

    // ── 读取（分页 + 计数 + 筛选） ───────────────────────────────

    /** 一页日志。页面只加载这一页，「加载更多」按 offset 追加——**不是调大常量**。 */
    fun observePage(offset: Int, limit: Int = PAGE_SIZE): Flow<List<DebugNotificationEntity>> =
        dao.observePage(offset, limit)

    /** 兼容旧调用点与测试：等价于第一页。 */
    fun observeLatest(limit: Int = PAGE_SIZE): Flow<List<DebugNotificationEntity>> =
        dao.observePage(0, limit)

    /** **数据库里的实际行数**——「共多少条」只有这一个真相，绝不能用列表长度代替。 */
    fun observeTotal(): Flow<Int> = dao.observeTotal()

    suspend fun countAll(): Int = dao.countAll()

    /** 「今天捕获了多少条微信通知 / 疑似支付」这两个旧计数仍被首页与测试使用。 */
    fun observeCountSince(since: Long): Flow<Int> = dao.observeCountSince(since)

    fun observeHintCountSince(since: Long): Flow<Int> = dao.observeHintCountSince(since)

    /** 当前筛选范围内的条数（分页页眉显示它，与总条数分开）。 */
    suspend fun countFiltered(filter: LogFilter): Int =
        dao.countFiltered(filter.since, filter.until, filter.source, filter.stage)

    /** 一段筛选范围内的行（导出直接读它，不读页面已加载的列表）。 */
    suspend fun listFiltered(filter: LogFilter, offset: Int, limit: Int): List<DebugNotificationEntity> =
        dao.listFiltered(filter.since, filter.until, filter.source, filter.stage, offset, limit)

    /**
     * **一致性快照**：把本次筛选范围内的记录与内容在**一个明确的时间点**固定下来。
     *
     * ## 为什么不能沿用 LIMIT/OFFSET 分批读
     *
     * 按 OFFSET 分页读一张正在变化的表，页与页之间不是同一个数据库状态：
     * 期间新写入的行会把后面的行整体后移（同一行可能被读两次或漏掉），
     * 清理删掉的行则会让还没读到的部分直接消失。旧实现把这些当成「正常情况」，
     * 并以尾部的实际写出数为准——那只证明计数自洽，**不证明导出完整**。
     *
     * ## 怎么保证一致
     *
     * 全部读取跑在**同一个 [androidx.room.withTransaction] 事务**里。SQLite 的事务在
     * 第一次读之后持有稳定的读快照，所以：
     *
     * - 快照建立**之后**写入的新日志不在本次文件内（事务看不到它们）；
     * - 快照建立**之后**原表被更新、合并或清理，都不改变本次读到的内容；
     * - 分页边界（每批 [DebugLogExportFile.BATCH_SIZE] 条）不会因 OFFSET 平移漏行或重复。
     *
     * 快照大小与筛选计数在**同一事务内**取，因此两者天然一致，不需要靠「以尾部为准」去圆。
     *
     * ## 为什么不用临时表
     *
     * 临时表能省内存，但要 `CREATE TABLE` / `DROP TABLE` 这类 DDL，还要处理进程被杀留下的
     * 过期表。这条链路的内存峰值本来就被 [MAX_ROWS] 与单字段上限压住（与旧实现攒行相同），
     * 所以选**不落盘的一致读**：没有额外 DDL、没有需要清理的临时文件、崩溃后也不会留残留。
     * 外部文件写入在这之后进行，**不占用任何数据库事务**。
     */
    suspend fun snapshot(filter: LogFilter): Snapshot? = runCatching {
        var rows: List<DebugNotificationEntity> = emptyList()
        var filtered = 0
        var total = 0
        transaction {
            filtered = dao.countFiltered(filter.since, filter.until, filter.source, filter.stage)
            total = dao.countAll()
            rows = readAllFiltered(filter)
        }
        Snapshot(
            takenAt = now(),
            rows = rows,
            databaseTotal = total,
            filteredTotal = filtered,
        )
    }.getOrNull()

    /** 事务内按稳定顺序读完筛选范围。[DebugNotificationEntity.id] 是排序的最终决胜键。 */
    private suspend fun readAllFiltered(filter: LogFilter): List<DebugNotificationEntity> {
        val out = ArrayList<DebugNotificationEntity>()
        var offset = 0
        while (true) {
            val page = dao.listFiltered(
                filter.since,
                filter.until,
                filter.source,
                filter.stage,
                offset,
                SNAPSHOT_BATCH_SIZE,
            )
            out += page
            if (page.size < SNAPSHOT_BATCH_SIZE) return out
            offset += SNAPSHOT_BATCH_SIZE
        }
    }

    suspend fun listCapture(captureId: String): List<DebugNotificationEntity> = dao.listCapture(captureId)

    fun observeMeta(): Flow<DebugLogMetaEntity?> = metaDao?.observe() ?: flowOf(null)

    suspend fun meta(): DebugLogMetaEntity? = metaDao?.get()

    suspend fun recordOutcome(captureId: String, stage: String, outcome: String?) {
        dao.recordOutcome(captureId, stage, outcome)
    }

    // ── 写入 ────────────────────────────────────────────────────

    /**
     * 记录一条通知。
     *
     * @param captureId 由调用方给出（处理管线知道自己正在处理哪一次捕获），
     *   省略时按通知本身算一个。
     * @param parentId 展开为子通知时，指向那条聚合摘要的 [captureId]。
     */
    suspend fun record(
        normalized: NormalizedNotification,
        matchedKeywords: List<String>,
        captureId: String? = null,
        parentId: String? = null,
    ) {
        val data = normalized.source

        // 每个入库字段各自过一遍长度上限，并**逐个**收集「是否被截断」。
        // 这里不能只看 title 与解析器正文：extras 这类字段同样会入库、同样会在导出里原样输出，
        // 它被截断却没有标记时，收件人会把一段砍掉的内容当成完整原文（导出的截断标记就是为此存在的）。
        val title = cap(data.title, TEXT_LIMIT)
        val body = cap(normalized.body, TEXT_LIMIT)
        val text = cap(data.text, TEXT_LIMIT)
        val subText = cap(data.subText, TEXT_LIMIT)
        val bigText = cap(data.bigText, TEXT_LIMIT)
        val summaryText = cap(data.summaryText, TEXT_LIMIT)
        val infoText = cap(data.infoText, TEXT_LIMIT)
        val textLines = cap(data.textLines.takeIf { it.isNotEmpty() }?.joinToString("\n"), TEXT_LIMIT)
        val extras = cap(
            data.extras.takeIf { it.isNotEmpty() }?.entries?.joinToString("\n") { "${it.key} = ${it.value}" },
            TEXT_LIMIT,
        )

        insertOrMerge(
            DebugNotificationEntity(
                fingerprint = Fingerprint.of(data.packageName, data.notificationKey, data.postTime.toString(), data.title, data.text),
                packageName = data.packageName,
                notificationKey = data.notificationKey,
                notificationId = data.notificationId,
                postTime = data.postTime,
                flags = data.flags,
                isGroupSummary = data.isGroupSummary,
                notificationGroup = data.group,
                groupKey = data.groupKey,
                channelId = data.channelId,
                title = title.second,
                text = text.second,
                subText = subText.second,
                bigText = bigText.second,
                summaryText = summaryText.second,
                infoText = infoText.second,
                template = data.template,
                textLines = textLines.second,
                formattedText = body.second,
                aggregatedCount = normalized.aggregatedCount,
                extras = extras.second,
                looksLikePayment = matchedKeywords.isNotEmpty(),
                matchedKeywords = matchedKeywords.takeIf { it.isNotEmpty() }?.joinToString(", "),
                createdAt = now(),
                captureId = captureId ?: captureIdOf(data),
                parentId = parentId,
                version = versionOf(data),
                kind = DebugNotificationEntity.KIND_NOTIFICATION,
                // 任一字段被砍过就标记：标记的口径是「这一行里有不完整的内容」，
                // 不是「title 或解析器正文被砍过」，导出据此决定要不要写「（已截断）」。
                truncated = listOf(title, body, text, subText, bigText, summaryText, infoText, textLines, extras)
                    .any { it.first },
                firstSeenAt = now(),
                lastSeenAt = now(),
            ),
            now(),
        )
        enforceRetention()
    }

    /**
     * 记录一条本机事件（监听服务连接、阶段诊断、页面转储…）。
     *
     * **指纹不含时间**：同一个标题、同一段细节重复出现时合并成一行并累加计数——
     * 这正是「相同空节点与重复诊断合并为一条」。不同内容（细节里有差异）指纹就不同，
     * 不会被并掉。
     */
    suspend fun recordSystemEvent(
        title: String,
        detail: String? = null,
        captureId: String? = null,
        parentId: String? = null,
    ) {
        val captured = cap(detail, if (title == DiagnosticEvent.ACCESSIBILITY_DUMP.title) PAGE_TEXT_LIMIT else TEXT_LIMIT)
        val detailText = captured.second
        insertOrMerge(
            DebugNotificationEntity(
                fingerprint = Fingerprint.of(SYSTEM_PACKAGE, title, detailText.orEmpty()),
                packageName = SYSTEM_PACKAGE,
                notificationKey = "",
                notificationId = 0,
                postTime = now(),
                flags = 0,
                isGroupSummary = false,
                notificationGroup = null,
                groupKey = null,
                channelId = null,
                title = title,
                text = detailText,
                subText = null,
                bigText = null,
                summaryText = null,
                infoText = null,
                template = null,
                textLines = null,
                formattedText = null,
                aggregatedCount = null,
                extras = null,
                matchedKeywords = null,
                looksLikePayment = false,
                createdAt = now(),
                captureId = captureId,
                parentId = parentId,
                kind = kindFor(title),
                truncated = captured.first,
                firstSeenAt = now(),
                lastSeenAt = now(),
            ),
            now(),
        )
        enforceRetention()
    }

    suspend fun clearAll(): Int {
        val stats = runCatching { dao.statsBefore(Long.MAX_VALUE) }.getOrNull()
        val removed = dao.clearAll()
        recordCleanup(stats?.count ?: removed, stats?.minTime ?: 0, stats?.maxTime ?: 0)
        return removed
    }

    // ── 实现细节 ────────────────────────────────────────────────

    /** 指纹相同 → 合并（计数 +1，更新最后出现时间）；否则插入。 */
    private suspend fun insertOrMerge(entity: DebugNotificationEntity, at: Long) {
        val existing = dao.findByFingerprint(entity.fingerprint)
        if (existing != null) {
            dao.bumpDuplicate(existing.id, existing.dedupCount + 1, at)
            return
        }
        dao.insert(entity)
    }

    /**
     * 执行保留策略，并把「这次删了什么」记进 meta。
     *
     * 三个上限各自独立检查：时间、总量、单类容量。**先到先剪**，与界面显示的说明一致。
     */
    private suspend fun enforceRetention() {
        val at = now()
        var removed = 0
        var from = Long.MAX_VALUE
        var to = Long.MIN_VALUE

        val aged = dao.statsBefore(at - limits.ageLimitMs)
        if (aged != null && aged.count > 0) {
            dao.deleteBefore(at - limits.ageLimitMs)
            removed += aged.count
            from = minOf(from, aged.minTime ?: Long.MAX_VALUE)
            to = maxOf(to, aged.maxTime ?: Long.MIN_VALUE)
        }

        if (dao.countAll() > limits.maxRows) {
            val over = dao.statsOverCount(limits.maxRows)
            if (over != null && over.count > 0) {
                dao.trimCount(limits.maxRows)
                removed += over.count
                from = minOf(from, over.minTime ?: Long.MAX_VALUE)
                to = maxOf(to, over.maxTime ?: Long.MIN_VALUE)
            }
        }

        // 页面诊断单独一个小上限：高频转储不得把支付证据挤出去。
        val trimmedPage = dao.trimKind(DebugNotificationEntity.KIND_PAGE_DIAGNOSTIC, limits.pageDiagnosticsMax)
        if (trimmedPage > 0) {
            removed += trimmedPage
        }

        if (removed > 0) {
            recordCleanup(removed, if (from == Long.MAX_VALUE) 0 else from, if (to == Long.MIN_VALUE) 0 else to)
        }
    }

    private suspend fun recordCleanup(count: Int, from: Long, to: Long) {
        val metaDao = metaDao ?: return
        val existing = metaDao.get() ?: DebugLogMetaEntity()
        val at = now()
        metaDao.upsert(
            existing.copy(
                lastCleanupAt = at,
                lastCleanupCount = count,
                lastCleanupFrom = if (from > 0) from else existing.lastCleanupFrom,
                lastCleanupTo = if (to > 0) to else existing.lastCleanupTo,
                // 旧版本清理的数量永远不可考：这一位不因我们自己清理而变成 true。
                historyCountKnown = existing.historyCountKnown,
            ),
        )
    }

    /** 超长字段就截断，并如实标记——导出要能区分「完整」与「截断」。 */
    private fun cap(value: String?, limit: Int): Pair<Boolean, String?> {
        if (value == null) return false to null
        if (value.length <= limit) return false to value
        return true to value.take(limit)
    }

    private fun kindFor(title: String): String = when (title) {
        DiagnosticEvent.ACCESSIBILITY_DUMP.title -> DebugNotificationEntity.KIND_PAGE_DIAGNOSTIC
        else -> DebugNotificationEntity.KIND_SYSTEM
    }

    /** 第 1 次投递是 v1；同 key 的新投递顺次 +1（旧版本行不删）。 */
    private suspend fun versionOf(data: NotificationData): Int =
        1 + dao.countVersionsBefore(data.notificationKey, data.postTime)


    /** 三个保留上限，可注入（测试）。 */
    data class RetentionLimits(
        val ageLimitMs: Long = AGE_LIMIT_MS,
        val maxRows: Int = MAX_ROWS,
        val pageDiagnosticsMax: Int = PAGE_DIAGNOSTIC_MAX,
    )

    /**
     * 一次导出的**一致性快照**：在明确时间点固定下来的记录与内容。
     *
     * [rows] 是**内容本身**，不是一个 id 列表——原表后续更新、合并或清理都不再影响它，
     * 这正是旧实现（只记最大 id / 按 OFFSET 重读）做不到的事。
     */
    data class Snapshot(
        /** 快照时间点（本地毫秒）。文件头写它，收件人据此判断日志覆盖到什么时候。 */
        val takenAt: Long,
        val rows: List<DebugNotificationEntity>,
        /** 同一事务内取的全库条数。 */
        val databaseTotal: Int,
        /** 同一事务内取的筛选范围条数。与 [rows] 的长度必然相等。 */
        val filteredTotal: Int,
    )

    /** 导出 / 筛选条件。三者都可空 = 不限。 */
    data class LogFilter(
        val since: Long? = null,
        val until: Long? = null,
        val source: String? = null,
        val stage: String? = null,
    ) {
        val isDefault: Boolean get() = since == null && until == null && source == null && stage == null
    }

    companion object {
        const val SYSTEM_PACKAGE = "com.autoledger.system"

        /**
         * 一次捕获的标识：同一通知的**同一次投递**只产生一个。
         *
         * 通知更新（同 key、新时间）拿到的是另一个 id，配合 [DebugNotificationEntity.version]
         * 表示「同一通知的第几次投递」——**通知标识不等于交易标识**，别把它当账单主键。
         */
        fun captureIdOf(data: NotificationData): String = Fingerprint.of(
            "capture",
            data.packageName,
            data.notificationKey,
            data.postTime.toString(),
        )

        /** 分页大小。加载更多按页追加。 */
        const val PAGE_SIZE = 60

        /**
         * 一致性快照每批读多少条。**只影响事务内的读取次数，不影响结果**——
         * 事务内的每一批看到的是同一个数据库状态。
         */
        const val SNAPSHOT_BATCH_SIZE = 400

        /** 三个保留上限：界面上要原样显示，不许与实现不一致。 */
        const val AGE_LIMIT_MS = 7L * 24 * 60 * 60 * 1000
        const val MAX_ROWS = 10_000
        const val PAGE_DIAGNOSTIC_MAX = 500

        /** 单字段体积上限。 */
        const val TEXT_LIMIT = 4_000
        const val PAGE_TEXT_LIMIT = 8_000
    }
}
