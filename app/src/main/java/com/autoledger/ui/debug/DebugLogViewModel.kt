package com.autoledger.ui.debug

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.autoledger.AutoLedgerApp
import com.autoledger.BuildConfig
import com.autoledger.data.local.DebugLogMetaEntity
import com.autoledger.data.local.DebugNotificationEntity
import com.autoledger.data.repository.DebugLogRepository
import com.autoledger.diagnostics.ServiceStatusRepository
import com.autoledger.notification.ListenerHealth
import com.autoledger.notification.ParserRegistry
import com.autoledger.settings.AppSettingsRepository
import com.autoledger.util.NotificationAccess
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/**
 * 调试日志页的状态。
 *
 * ## 四个数字各自有来源，互不冒充
 *
 * | 数字 | 来源 |
 * |---|---|
 * | 共多少条 | [total]：数据库实际行数（`COUNT(*)`） |
 * | 筛选范围内多少条 | [filteredTotal]：按当前条件重新 `COUNT` |
 * | 本页已加载多少条 | [rows].size |
 * | 导出写出多少条 | 导出流程自己按实际写入行数回报（见 [com.autoledger.ui.debug.DebugLogExportFile]） |
 *
 * 旧行为是「页面加载 200 条 → 显示共 200 条」，而库里可能有 300 条：那是在用列表长度
 * 冒充总数，用户会以为看到的就是全部。
 *
 * ## 分页
 *
 * 一次加载 [DebugLogRepository.PAGE_SIZE] 条，点「加载更多」按 offset 追加。
 * **不把常量调大来「解决」列表过长**——那只是把同一个问题推迟。
 */
class DebugLogViewModel(
    private val debugLogRepository: DebugLogRepository,
    private val settingsRepository: AppSettingsRepository,
    private val serviceStatusRepository: ServiceStatusRepository,
) : ViewModel() {

    /** 数据库里的实际条数。 */
    val total: StateFlow<Int> = debugLogRepository.observeTotal()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT), 0)

    /** 最近一次清理记录（旧版本清理的数量永远是「未知」）。 */
    val cleanup: StateFlow<DebugLogMetaEntity?> = debugLogRepository.observeMeta()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT), null)

    private val _rows = MutableStateFlow<List<DebugNotificationEntity>>(emptyList())

    /** 已加载的行（分页累加，不是全部）。 */
    val rows: StateFlow<List<DebugNotificationEntity>> = _rows.asStateFlow()

    /** 已加载行按「一次处理过程」分组后的结果。 */
    val groups: StateFlow<List<LogGroup>> = _rows.map { groupLogRows(it) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT), emptyList())

    private val _filter = MutableStateFlow(DebugLogRepository.LogFilter())
    val filter: StateFlow<DebugLogRepository.LogFilter> = _filter.asStateFlow()

    private val _filteredTotal = MutableStateFlow<Int?>(null)

    /** 当前筛选范围内的条数；**没有筛选时为 null**（此时与 [total] 同义，不重复报一个数字）。 */
    val filteredTotal: StateFlow<Int?> = _filteredTotal.asStateFlow()

    private val _loading = MutableStateFlow(false)
    val loading: StateFlow<Boolean> = _loading.asStateFlow()

    /** 还有没有下一页（与 [total] 无关，只看筛选范围内已加载多少）。 */
    val hasMore: StateFlow<Boolean> = rows
        .map { _filteredTotal.value?.let { total -> it.size < total } ?: false }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT), false)

    private val _notice = MutableStateFlow<String?>(null)
    val notice: StateFlow<String?> = _notice.asStateFlow()

    val logAllWeChatNotifications: StateFlow<Boolean> = settingsRepository.settings
        .map { it.logAllWeChatNotifications }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT), false)

    /** 保留参数（界面上要原样显示，不能与实现不一致）。 */
    val retention: Retention = Retention()

    init {
        reload()
    }

    fun setLogAllWeChatNotifications(value: Boolean) {
        viewModelScope.launch { settingsRepository.setLogAllWeChatNotifications(value) }
    }

    fun setFilter(filter: DebugLogRepository.LogFilter) {
        _filter.value = filter
        reload()
    }

    /** 换筛选条件、或者清空之后重载第一页。 */
    fun reload() {
        viewModelScope.launch {
            _rows.value = emptyList()
            // 没有筛选时不报「筛选条数」——那时它和 total 是同一个数，重复显示是噪音。
            _filteredTotal.value = null
            append()
        }
    }

    /** 追加一页。 */
    fun loadMore() {
        if (_loading.value) return
        viewModelScope.launch { append() }
    }

    fun clearLogs() {
        viewModelScope.launch {
            val removed = debugLogRepository.clearAll()
            _notice.value = "已清空 $removed 条日志；旧版本清理的数量不可考，显示为未知"
            reload()
        }
    }

    fun dismissNotice() {
        _notice.value = null
    }

    private suspend fun append() {
        val filter = _filter.value
        _loading.value = true
        try {
            val offset = _rows.value.size
            val page = debugLogRepository.listFiltered(
                filter = filter,
                offset = offset,
                limit = DebugLogRepository.PAGE_SIZE,
            )
            _rows.value = _rows.value + page
            // 筛选条数每次重新数：它是「范围内总数」，与加载了多少条无关。
            // **没有筛选时保持 null**：那时它与 total 是同一个数，多报一次是噪音。
            _filteredTotal.value = if (filter.isDefault) null else debugLogRepository.countFiltered(filter)
        } finally {
            _loading.value = false
        }
    }

    /**
     * 复制到剪贴板的**摘要**（不是完整日志）：只覆盖当前已加载的行，并在文案里如实标注。
     * 完整日志要走文件导出——剪贴板不该被几万字符撑爆。
     */
    suspend fun summaryText(): String = DebugLogExport.format(
        logs = _rows.value,
        settings = settingsRepository.settings.first(),
        versionName = BuildConfig.VERSION_NAME,
        versionCode = BuildConfig.VERSION_CODE,
        loadedOnly = true,
        databaseTotal = debugLogRepository.countAll(),
        filteredTotal = debugLogRepository.countFiltered(_filter.value),
    )

    /** 导出头里要写的版本信息（导出文件必须能区分「哪次构建」的产物）。 */
    suspend fun exportMeta(): ExportMeta = ExportMeta(
        versionName = BuildConfig.VERSION_NAME,
        versionCode = BuildConfig.VERSION_CODE,
        debugMode = settingsRepository.settings.first().debugModeEnabled,
    )

    // ── 文件导出 ────────────────────────────────────────────────

    private val _exportBusy = MutableStateFlow(false)
    val exportBusy: StateFlow<Boolean> = _exportBusy.asStateFlow()

    private val _exportResult = MutableStateFlow<ExportUiResult?>(null)

    /** 最近一次导出的结果；成功、取消、失败三种各自有文案，互不冒充。 */
    val exportResult: StateFlow<ExportUiResult?> = _exportResult.asStateFlow()

    /**
     * 用户主动取消的标志。IO 协程里每批读取、每组写出都会看它——
     * 用标志而不是直接 cancel Job，是为了让导出流程自己收尾并回报「已取消」，
     * 而不是被协程取消异常吞掉，界面上就说不清到底发生了什么。
     */
    @Volatile
    private var exportCancelRequested = false

    fun cancelExport() {
        exportCancelRequested = true
    }

    fun dismissExportResult() {
        _exportResult.value = null
    }

    /**
     * 导出全部（或按 [filter] 筛选的）日志到用户选择的位置。
     *
     * uri 为 null = 用户在系统选择器里点了取消：只提示已取消，不算成功也不算失败。
     * 整段跑在 [Dispatchers.IO] 上并且**只读数据库**，不碰通知处理链路。
     */
    fun exportLogs(context: Context, uri: Uri?, filter: DebugLogRepository.LogFilter) {
        if (_exportBusy.value) return
        exportCancelRequested = false
        _exportResult.value = null
        _exportBusy.value = true
        viewModelScope.launch {
            try {
                val outcome = withContext(Dispatchers.IO) {
                    performExport(context.applicationContext, uri, filter)
                }
                _exportResult.value = when (outcome) {
                    is DebugLogExportFile.Outcome.Success -> successResult(context, uri, outcome)
                    is DebugLogExportFile.Outcome.Cancelled ->
                        ExportUiResult.Cancelled(outcome.reason)
                    is DebugLogExportFile.Outcome.Failure ->
                        ExportUiResult.Failure(outcome.reason)
                }
            } catch (e: CancellationException) {
                // 离开页面会取消 viewModelScope：工作随之停止，页面已不在，无处提示。
                throw e
            } catch (e: Exception) {
                _exportResult.value =
                    ExportUiResult.Failure("导出失败：${e.message ?: e.javaClass.simpleName}")
            } finally {
                _exportBusy.value = false
            }
        }
    }

    private suspend fun performExport(
        context: Context,
        uri: Uri?,
        filter: DebugLogRepository.LogFilter,
    ): DebugLogExportFile.Outcome {
        val parsers = parserVersions()
        val settings = settingsRepository.settings.first()
        val exportedAt = System.currentTimeMillis()
        // 采集状态取一次快照：导出期间它还会变，而文件里的这一段应当对应**导出开始那一刻**。
        val status = serviceStatusRepository.current()
        // 权限是**系统层的当前事实**，每次导出重新读，不用缓存值。
        val permissionGranted = NotificationAccess.isGranted(context)
        val connected = ListenerHealth.isConnectedInThisProcess()
        return DebugLogExportFile.write(
            openOutput = {
                uri?.let {
                    requireNotNull(context.contentResolver.openOutputStream(it, "wt")) {
                        "系统无法写入所选位置"
                    }
                }
            },
            // 头部在**快照建立之后**才成型：快照时间与快照条数都来自那份快照，
            // 因此头尾两个数字天生一致，不需要「以尾部为准」这种对账方式。
            header = { snapshot ->
                DebugLogExportFile.Header(
                    versionName = BuildConfig.VERSION_NAME,
                    versionCode = BuildConfig.VERSION_CODE,
                    buildTimeMillis = BuildConfig.BUILD_TIME_MILLIS,
                    parsers = parsers,
                    settings = settings,
                    filter = filter,
                    exportedAt = exportedAt,
                    snapshot = snapshot,
                    serviceStatus = status,
                    notificationPermissionGranted = permissionGranted,
                    listenerConnectedInThisProcess = connected,
                )
            },
            loadSnapshot = { debugLogRepository.snapshot(filter) },
            isCancelled = { exportCancelRequested },
        )
    }

    /**
     * 各解析器的 id / 版本。[ParserRegistry] 没有暴露解析器列表，
     * 但 `supportedPackages() + parserFor()` 拿到的就是同一批实例，不必为此改 notification 包。
     */
    private fun parserVersions(): List<DebugLogExportFile.ParserVersion> {
        val registry = ParserRegistry.default()
        return registry.supportedPackages()
            .sorted()
            .mapNotNull { pkg -> registry.parserFor(pkg) }
            .distinctBy { it.id }
            .map { DebugLogExportFile.ParserVersion(it.id, it.version) }
    }

    /** 成功之后补两件事：向系统问真实文件名、拷一份到缓存供 FileProvider 分享。 */
    private fun successResult(
        context: Context,
        uri: Uri?,
        outcome: DebugLogExportFile.Outcome.Success,
    ): ExportUiResult.Success {
        val resolver = context.contentResolver
        val fileName = uri?.let { u ->
            resolver.query(u, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) cursor.getString(0) else null
            }
        } ?: DEFAULT_EXPORT_NAME
        return ExportUiResult.Success(
            fileName = fileName,
            records = outcome.records,
            bytes = outcome.bytes,
            shareFile = uri?.let { copyForSharing(context, it, fileName) },
        )
    }

    /**
     * SAF 拿不到 File，分享要走 FileProvider 就必须有真实文件——
     * 把刚写好的内容拷进 cacheDir。拷贝失败只影响「分享」入口，保存本身已经完成，不改判成功。
     */
    private fun copyForSharing(context: Context, uri: Uri, fileName: String): File? = runCatching {
        val safeName = fileName.replace(Regex("""[\\/:*?"<>|]"""), "_")
        val target = File(File(context.cacheDir, "debug_logs").apply { mkdirs() }, safeName)
        val input = context.contentResolver.openInputStream(uri) ?: return null
        input.use { ins -> target.outputStream().use { ins.copyTo(it) } }
        target
    }.getOrNull()

    data class Retention(
        val ageDays: Int = (DebugLogRepository.AGE_LIMIT_MS / (24 * 60 * 60 * 1000)).toInt(),
        val maxRows: Int = DebugLogRepository.MAX_ROWS,
        val pageDiagnosticsMax: Int = DebugLogRepository.PAGE_DIAGNOSTIC_MAX,
        val textLimit: Int = DebugLogRepository.TEXT_LIMIT,
    )

    companion object {
        private const val STOP_TIMEOUT = 5_000L

        /** 系统没报文件名时的兜底名。 */
        const val DEFAULT_EXPORT_NAME = "误解记账_调试日志.txt"

        val Factory: ViewModelProvider.Factory = viewModelFactory {
            initializer {
                val app = this[ViewModelProvider.AndroidViewModelFactory.APPLICATION_KEY] as AutoLedgerApp
                DebugLogViewModel(
                    app.debugLogRepository,
                    app.settingsRepository,
                    app.serviceStatusRepository,
                )
            }
        }
    }
}

/** 导出文件头要写的构建标识。 */
data class ExportMeta(val versionName: String, val versionCode: Int, val debugMode: Boolean)

/**
 * 导出结果的三种形态，文案必须能互相区分：
 * 成功才有文件名与条数，取消说明为什么取消，失败带上原因——**失败绝不显示「导出成功」**。
 */
sealed interface ExportUiResult {
    data class Success(
        val fileName: String,
        /** 实际写入的行数（写一行 +1），不是页面上显示的数字，也不是 countFiltered。 */
        val records: Int,
        val bytes: Long,
        /** 供 FileProvider 分享的缓存副本；拷贝失败时为 null，只影响分享入口。 */
        val shareFile: File?,
    ) : ExportUiResult

    data class Cancelled(val reason: String) : ExportUiResult

    data class Failure(val reason: String) : ExportUiResult
}
