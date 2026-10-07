package com.autoledger.ui.debug

import com.autoledger.data.local.DebugNotificationEntity
import com.autoledger.data.repository.DebugLogRepository
import com.autoledger.diagnostics.ServiceStatus
import com.autoledger.diagnostics.ServiceStatusText
import com.autoledger.notification.SourceName
import com.autoledger.settings.AppSettings
import com.autoledger.util.TimeFormat
import kotlinx.coroutines.CancellationException
import java.io.IOException
import java.io.OutputStream
import java.io.OutputStreamWriter
import java.io.Writer

/**
 * 完整日志导出：先取**一致性快照**，再把快照流式写进用户选择的文件。
 *
 * 与剪贴板摘要（[DebugLogExport]）的分工：摘要只够回传一小段，取证要的是全部日志，
 * 几千条塞进剪贴板既会撑爆也会丢，所以完整日志只走文件导出。
 *
 * ## 快照契约（v0.6.3 重写）
 *
 * 在一个**明确的一致性时间点**，把本次筛选范围内的记录**及其内容**固定下来，
 * 本次导出完整输出这份快照：
 *
 * - 快照建立**之后**写入的新日志**不包含**在本次文件内；
 * - 快照建立**之后**原表的更新、合并、清理**不能改变**快照内容；
 * - 因此文件里应有**恰好** [Header.snapshot].rows.size 条记录，头部快照条数与尾部
 *   实际写出数**必须一致**。
 *
 * 建立快照的方式见 [DebugLogRepository.snapshot]（同一事务内读完，SQLite 事务在第一次读之后
 * 持有稳定读快照）。**外部文件写入不在任何数据库事务里**：用户挑位置、存储慢、分享
 * 都不会长时间占着数据库，正常记账不受影响。
 *
 * 旧实现按 OFFSET 分页重读原表，并把「导出期间被清理导致少写」当成正常情况，
 * 让收件人以尾部数字为准——那只证明计数自洽，**不证明导出完整**。这条路径已删除。
 *
 * ## 为什么没有临时快照文件要清理
 *
 * 快照是**事务内的一致读**，不落盘：没有 `CREATE TABLE`、没有临时文件，
 * 因此成功 / 失败 / 取消 / 进程被杀之后都不存在残留物需要回收。
 * 代价是快照期间的行驻留内存——这与旧实现攒行时的占用同量级，
 * 且被 [DebugLogRepository.MAX_ROWS] 与单字段上限压住。
 *
 * ## 失败与取消绝不冒充成功
 *
 * 建立不了快照 → [Outcome.Failure]；写出条数与快照条数不符 → [Outcome.Failure]
 * 并在文件里尽力标上「不完整」。取消与写失败各自写自己的标记；磁盘彻底写不进去时
 * 连标记也写不成（物理限制），此时**界面状态**是最后一道防线：只有
 * [Outcome.Success] 才会显示「导出成功」。
 */
object DebugLogExportFile {

    private const val EMPTY = "（空）"

    /** 中断标记：没有它，半截文件会被收件人当成完整日志。 */
    private const val CANCELLED_MARKER = "=== 导出已取消（文件不完整，不可当作完整日志） ===\n"

    /** 解析器的稳定标识与规则版本——收件人据此判断日志是哪版规则解析的。 */
    data class ParserVersion(val id: String, val version: Int)

    /** 文件头部的全部元数据。纯数据，方便 JVM 测试逐字段固定。 */
    data class Header(
        val versionName: String,
        val versionCode: Int,
        /** 打包时间（毫秒）；0 表示拿不到，头部如实写「未知」。 */
        val buildTimeMillis: Long,
        val parsers: List<ParserVersion>,
        val settings: AppSettings,
        val filter: DebugLogRepository.LogFilter,
        val exportedAt: Long,
        /**
         * 本次导出的一致性快照。头部写的「快照时间 / 快照条数」与尾部「实际写出条数」
         * 都来自它，两者必须一致。
         */
        val snapshot: DebugLogRepository.Snapshot,
        /**
         * 采集链路的观测状态（连接 / 回调 / 页面读取 / 最近一次识别或失败）。
         *
         * 放进头部是刻意的：**这些正是每轮真机反馈里要反复追问的东西**。
         * 写进文件头，测试者导一次日志就够了，不用再回来回答「当时服务连着吗」。
         */
        val serviceStatus: ServiceStatus? = null,
        val notificationPermissionGranted: Boolean = false,
        val listenerConnectedInThisProcess: Boolean = false,
    )

    sealed interface Outcome {
        /** [records] 是实际写出的行数，[bytes] 是实际落盘的字节数。 */
        data class Success(val records: Int, val bytes: Long) : Outcome

        data class Cancelled(val reason: String) : Outcome

        data class Failure(val reason: String) : Outcome
    }

    /**
     * 建立快照。返回 null 表示**没能建立一致快照**（读取失败这一类），
     * 此时导出必须报失败，不许退化成「读到哪算哪」。
     */
    fun interface SnapshotLoader {
        suspend fun load(): DebugLogRepository.Snapshot?
    }

    /**
     * 写一个导出文件。
     *
     * @param openOutput 打开目标输出流；返回 null 表示用户没有选择保存位置（取消，不算失败）。
     *   打开过程中的异常会转成 [Outcome.Failure]，绝不冒充成功。
     * @param loadSnapshot 建立一致性快照。**在打开外部文件之前调用**，返回 null 即失败。
     * @param isCancelled 用户主动取消时返回 true；建立快照前、写每一组之前都会检查。
     * @param afterSnapshotTaken 测试用的同步点：快照已固定、文件还没打开时调用。
     *   有了它，「导出期间并发写入 / 修改 / 清理」可以用**确定的事件**复现，而不是靠延时。
     * @param beforeGroupWrite 测试用的同步点：每写一组之前调用，参数是**已写出的组数**。
     *   它让「写到中途时原表被改」这件事有一个可确定的落点。
     */
    suspend fun write(
        openOutput: () -> OutputStream?,
        header: (snapshot: DebugLogRepository.Snapshot) -> Header,
        loadSnapshot: SnapshotLoader,
        isCancelled: () -> Boolean = { false },
        afterSnapshotTaken: suspend (DebugLogRepository.Snapshot) -> Unit = {},
        beforeGroupWrite: suspend (groupsWritten: Int) -> Unit = {},
    ): Outcome {
        if (isCancelled()) return Outcome.Cancelled("导出开始前已取消")

        // 快照先建立：它决定这次要导出哪些行、内容是什么。读不到就失败，不继续。
        val snapshot = try {
            loadSnapshot.load()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            null
        } ?: return Outcome.Failure("无法建立日志快照：读取数据库失败，导出未开始")

        try {
            afterSnapshotTaken(snapshot)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // 测试钩子不该影响导出；它自己的异常不与用户有关。
        }

        val sink = try {
            openOutput()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            return Outcome.Failure("无法打开所选位置：${e.message ?: e.javaClass.simpleName}")
        } ?: return Outcome.Cancelled("未选择保存位置")

        val resolved = header(snapshot)
        return try {
            sink.use { out -> writeAll(out, resolved, snapshot, isCancelled, beforeGroupWrite) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: IOException) {
            // 空间不足、文件描述符失效都走这里：文案必须是失败，绝不显示「导出成功」。
            Outcome.Failure("写入失败：${e.message ?: e.javaClass.simpleName}")
        } catch (e: Exception) {
            Outcome.Failure("导出失败：${e.message ?: e.javaClass.simpleName}")
        }
    }

    /** 头部文本。字段缺一个，收件人就要再麻烦测试者跑一次，所以顺序与措辞都固定在这里。 */
    fun headerText(header: Header): String = buildString {
        val snapshot = header.snapshot
        appendLine("=== 误解记账 通知调试日志（完整导出） ===")
        appendLine("导出时间：${TimeFormat.full(header.exportedAt)}")
        appendLine("应用版本：${header.versionName}（versionCode=${header.versionCode}）")
        appendLine(
            "构建标识：versionCode=${header.versionCode}，" +
                "打包时间=${
                    if (header.buildTimeMillis > 0) TimeFormat.full(header.buildTimeMillis) else "未知"
                }",
        )
        appendLine(
            "解析器版本：" +
                header.parsers.joinToString("，") { "${it.id}=${it.version}" }.ifEmpty { "（无）" },
        )
        appendLine(
            "当前开关：自动记账=${header.settings.autoLedgerEnabled}，" +
                "微信监听=${header.settings.wechatListeningEnabled}，" +
                "支付宝监听=${header.settings.alipayListeningEnabled}，" +
                "银行卡监听=${header.settings.bankListeningEnabled}，" +
                "调试=${header.settings.debugModeEnabled}，" +
                "全部微信日志=${header.settings.logAllWeChatNotifications}",
        )
        appendLine("导出范围：${filterText(header.filter)}")
        header.serviceStatus?.let { status ->
            appendLine("采集状态（全部是**带时间的观测**，不是对当前状态的断言）：")
            ServiceStatusText.lines(
                status = status,
                permissionGranted = header.notificationPermissionGranted,
                connectedInThisProcess = header.listenerConnectedInThisProcess,
                format = TimeFormat::full,
            ).forEach { appendLine("  $it") }
        }
        appendLine(
            "快照时间：${TimeFormat.full(snapshot.takenAt)}（本次导出只包含这一时刻之前的记录）",
        )
        appendLine(
            "快照记录数：${snapshot.filteredTotal} 条（同一事务内取的全库 COUNT(*)=${snapshot.databaseTotal} 条）",
        )
        appendLine(
            "快照口径：本次筛选范围内的记录与内容在同一事务内一次固定，" +
                "导出期间新增、合并、清理都不改变这份快照；" +
                "快照之后写入的日志不在本文件内。尾部「实际导出条数」必须等于本行快照记录数。",
        )
        appendLine("分组步骤：按一次处理过程（captureId）分组，每组先输出通知行，再按时间正序输出它的各阶段事件。")
        appendLine(
            "单字段超过 ${DebugLogRepository.TEXT_LIMIT} 字符入库时已截断，" +
                "这类行标注「（已截断）」，不是完整原文。",
        )
        appendLine("聚合摘要=是 表示系统把多条通知折叠成了一条；[N条]的N 是折叠计数。")
        appendLine()
    }

    private suspend fun writeAll(
        out: OutputStream,
        header: Header,
        snapshot: DebugLogRepository.Snapshot,
        isCancelled: () -> Boolean,
        beforeGroupWrite: suspend (groupsWritten: Int) -> Unit,
    ): Outcome {
        val counting = CountingOutputStream(out)
        val writer = OutputStreamWriter(counting, Charsets.UTF_8).buffered()
        return try {
            writeBody(writer, counting, header, snapshot, isCancelled, beforeGroupWrite)
        } catch (e: CancellationException) {
            markIncomplete(writer, "导出被中断")
            throw e
        } catch (e: Exception) {
            markIncomplete(writer, e.message ?: e.javaClass.simpleName)
            throw e
        }
    }

    /**
     * 失败/异常时尽力补一个「不完整」标记。
     *
     * 取消那条路径自己会写标记，但写坏（磁盘满、文件描述符失效）和协程被取消同样会留下半截文件：
     * 没有声明，收件人会把半截日志当成完整日志，正是这套标记要防的事。
     *
     * 标记只能是**尽力而为**：底层介质真坏了的时候连标记也写不进去（物理上做不到，
     * 不是这里的缺陷）。所以这里吞掉异常并把原异常继续抛出去，让 [write] 回报失败。
     */
    private fun markIncomplete(writer: Writer, reason: String) {
        runCatching {
            writer.write(
                "=== 导出失败/中断（文件不完整，不可当作完整日志）：$reason ===\n",
            )
            writer.flush()
        }
    }

    private suspend fun writeBody(
        writer: Writer,
        counting: CountingOutputStream,
        header: Header,
        snapshot: DebugLogRepository.Snapshot,
        isCancelled: () -> Boolean,
        beforeGroupWrite: suspend (groupsWritten: Int) -> Unit,
    ): Outcome {
        writer.write(headerText(header))

        // 快照已经固定了内容，这里只按它分组：不再读数据库，也就不会受原表变化影响。
        // 攒的是实体列表而不是一整个字符串，写出去的文本始终是流式的。
        writer.write("=== 正文：一次处理过程为一组 ===\n\n")
        val groups = groupLogRows(snapshot.rows)
        var records = 0
        groups.forEachIndexed { index, group ->
            if (isCancelled()) {
                writer.write(CANCELLED_MARKER)
                writer.flush()
                return Outcome.Cancelled("导出中止，文件不完整")
            }
            beforeGroupWrite(index)
            writer.write(groupHeading(index + 1, groups.size, group))
            writer.write(rowText(group.header))
            records++
            group.stages.forEach { stage ->
                writer.write(rowText(stage))
                records++
            }
        }

        // **完整写出**才有的收尾：条数与快照不符就是漏写，绝不能报成功。
        if (records != snapshot.rows.size) {
            markIncomplete(writer, "写出 $records 条，快照是 ${snapshot.rows.size} 条")
            writer.flush()
            return Outcome.Failure("导出不完整：写出 $records 条，快照是 ${snapshot.rows.size} 条")
        }

        writer.write("=== 结束 ===\n")
        writer.write("快照记录数：${snapshot.rows.size}\n")
        writer.write("实际导出条数：$records\n")
        writer.write("导出完成：是（与快照记录数一致）\n")
        writer.flush()
        return Outcome.Success(records, counting.count)
    }

    private fun groupHeading(index: Int, total: Int, group: LogGroup): String {
        val head = group.header
        val subject = if (head.kind == DebugNotificationEntity.KIND_NOTIFICATION) {
            SourceName.of(head.packageName)
        } else {
            head.title ?: EMPTY
        }
        return "--- 组 $index/$total · ${TimeFormat.full(head.postTime)} · $subject" +
            (head.stage?.let { " · $it" } ?: "") +
            (if (group.hasStages) " · ${group.stages.size + 1} 行" else "") +
            " ---\n"
    }

    /**
     * 一行（一条库记录）的完整转储。
     *
     * 截断行在行头和正文两处都标注「（已截断）」——收件人只看到其中一处也读得出
     * 「这不是完整原文」。
     *
     * 每条记录末尾都有一段**统一的观测块**（来源 / 阶段 / 结果 / 重复次数 / 首次 / 最后 /
     * 是否截断）。相同内容的诊断会被合并成一行，所以「重复了几次、第一次和最后一次是
     * 什么时候」不是装饰：少了它们，收件人会把一条合并行当成只发生过一次。
     */
    private fun rowText(row: DebugNotificationEntity): String = buildString {
        val truncatedMark = if (row.truncated) "（已截断）" else ""
        if (row.kind == DebugNotificationEntity.KIND_NOTIFICATION) {
            appendLine(
                "[通知] id=${row.id} · ${TimeFormat.full(row.postTime)} · " +
                    "${SourceName.of(row.packageName)}（${row.packageName}）· 版本=${row.version}" +
                    (if (row.dedupCount > 1) " · 重复=${row.dedupCount}次" else "") +
                    " · 识别结果=${row.stage ?: "（无）"}$truncatedMark",
            )
            appendLine("  packageName: ${row.packageName}")
            appendLine("  notificationId: ${row.notificationId}")
            appendLine("  notificationKey: ${row.notificationKey}")
            appendLine("  flags: 0x${row.flags.toString(16)}")
            appendLine("  聚合摘要: ${if (row.isGroupSummary) "是" else "否"}")
            appendLine("  groupKey: ${row.groupKey ?: EMPTY}")
            appendLine("  notificationGroup: ${row.notificationGroup ?: EMPTY}")
            appendLine("  channelId: ${row.channelId ?: EMPTY}")
            appendLine("[N条]的N: ${row.aggregatedCount ?: "（无此前缀）"}")
            appendLine("  title: ${row.title ?: EMPTY}")
            appendLine("  text: ${row.text ?: EMPTY}$truncatedMark")
            appendLine("  subText: ${row.subText ?: EMPTY}")
            appendLine("  bigText: ${row.bigText ?: EMPTY}")
            appendLine("  summaryText: ${row.summaryText ?: EMPTY}")
            appendLine("  infoText: ${row.infoText ?: EMPTY}")
            appendLine("  template: ${row.template ?: EMPTY}")
            appendLine("  textLines: ${row.textLines?.replace("\n", " | ") ?: EMPTY}")
            appendLine("  解析器看到的正文: ${row.formattedText ?: EMPTY}$truncatedMark")
            appendLine("  matchedKeywords: ${row.matchedKeywords ?: "（无）"}")
            row.extras?.let { extras ->
                appendLine("  extras:")
                extras.lines().forEach { appendLine("    $it") }
            }
            appendLine("  captureId: ${row.captureId ?: EMPTY}")
        } else {
            val kindLabel = kindLabel(row.kind)
            appendLine(
                "[$kindLabel] id=${row.id} · ${TimeFormat.full(row.postTime)} · " +
                    "标题=${row.title ?: EMPTY}$truncatedMark",
            )
            row.stage?.let { appendLine("  阶段: $it") }
            row.outcome?.let { appendLine("  原因码: $it") }
            row.text?.let { appendLine("  内容: $it${if (row.truncated) "（已截断）" else ""}") }
            appendLine("  captureId: ${row.captureId ?: EMPTY}")
        }
        append(observationBlock(row))
        appendLine()
    }

    /**
     * 每条记录统一的观测块。
     *
     * 阶段与原因空着时**不写这一行**，而不是写「（无）」：导入文件是给机器与人对读的，
     * 一个占位值会让「这一行没有阶段」和「阶段就叫（无）」变得无法区分。
     *
     * `firstSeenAt` / `lastSeenAt` 在旧版本里没有记录（迁移时为 0），这时**如实说明**并用
     * 入库时间兜底，而不是拿一个编出来的时间冒充「首次出现」。
     */
    private fun observationBlock(row: DebugNotificationEntity): String = buildString {
        appendLine("  来源: ${sourceText(row.packageName)} · 类型=${kindLabel(row.kind)}")
        row.stage?.let { appendLine("  阶段: $it") }
        row.outcome?.let { appendLine("  结果与原因: $it") }
        appendLine("  重复次数: ${row.dedupCount}（相同内容合并成一行；1 表示只出现过一次）")
        appendLine("  首次发生: ${seenText(row.firstSeenAt, row.postTime)}")
        appendLine("  最后发生: ${seenText(row.lastSeenAt, row.postTime)}")
        appendLine(
            "  是否截断: " + if (row.truncated) {
                "是（有字段超过 ${DebugLogRepository.TEXT_LIMIT} 字符上限，本行不是完整原文）"
            } else {
                "否"
            },
        )
    }

    /** 来源名与包名相同时只写一次：`com.autoledger.system（com.autoledger.system）` 是噪音。 */
    private fun sourceText(packageName: String): String {
        val display = SourceName.of(packageName)
        return if (display == packageName) packageName else "$display（$packageName）"
    }

    private fun seenText(seenAt: Long, fallback: Long): String =
        if (seenAt > 0L) {
            TimeFormat.full(seenAt)
        } else {
            "${TimeFormat.full(fallback)}（旧版本未记录该时间，按入库时间显示）"
        }

    private fun kindLabel(kind: String): String = when (kind) {
        DebugNotificationEntity.KIND_PAGE_DIAGNOSTIC -> "页面诊断"
        DebugNotificationEntity.KIND_SYSTEM -> "系统事件"
        else -> "通知"
    }

    private fun filterText(filter: DebugLogRepository.LogFilter): String {
        if (filter.isDefault) return "全部（无筛选）"
        val range = listOf(
            filter.since?.let { "起=${TimeFormat.full(it)}" } ?: "起=不限",
            filter.until?.let { "止<${TimeFormat.full(it)}" } ?: "止=不限",
        ).joinToString("，")
        val source = filter.source?.let { "${SourceName.of(it)}（$it）" } ?: "全部"
        return "时间范围：$range；来源：$source；识别结果：${filter.stage ?: "全部"}"
    }

    /** 只为拿准确的落盘字节数——文件大小报「选择器里看到的」才对得上。 */
    private class CountingOutputStream(private val delegate: OutputStream) : OutputStream() {
        var count: Long = 0
            private set

        override fun write(b: Int) {
            delegate.write(b)
            count++
        }

        override fun write(b: ByteArray) {
            delegate.write(b)
            count += b.size
        }

        override fun write(b: ByteArray, off: Int, len: Int) {
            delegate.write(b, off, len)
            count += len
        }

        override fun flush() = delegate.flush()

        override fun close() = delegate.close()
    }
}
