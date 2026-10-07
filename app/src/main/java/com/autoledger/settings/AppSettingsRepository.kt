package com.autoledger.settings

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.combine
import androidx.room.withTransaction
import com.autoledger.data.local.AppDatabase
import com.autoledger.portability.BackupFormat
import com.autoledger.portability.RestoredSettings

data class AppSettings(
    /** 自动记账总开关。关闭后监听服务不处理任何通知。 */
    val autoLedgerEnabled: Boolean = true,
    /** 微信支付监听开关（com.tencent.mm）。 */
    val wechatListeningEnabled: Boolean = true,
    /** 支付宝监听开关（com.eg.android.AlipayGphone）。 */
    val alipayListeningEnabled: Boolean = true,
    /** 银行卡 / 银行 App 监听开关。包名白名单见 BankPaymentParser.PREAMBLE。 */
    val bankListeningEnabled: Boolean = true,
    /** 调试模式：把捕获到的通知写入本机调试日志。 */
    val debugModeEnabled: Boolean = true,
    /**
     * 是否记录全部微信通知；关闭后只记录命中支付提示关键词的通知。
     *
     * 默认关闭：日志可能包含微信聊天内容，在非本机（例如把 APK 交给他人代测）场景下
     * 默认全量记录等于把对方的聊天记录收进来，不可接受。需要全量采集时由用户显式打开。
     */
    val logAllWeChatNotifications: Boolean = false,
    /** 默认月预算（元，BigDecimal 字符串）。没有按月覆盖行的月份回落到这个值。 */
    val monthlyBudgetDefault: String = "2000.00",
    /**
     * 学习我的分类习惯。默认开启。
     *
     * 关闭后**既不再记录新的学习证据，也不再套用已有学习结果**。只关写入却继续套用旧结论，
     * 用户会以为关掉了，实际上系统还在按他的历史自动分类——那比不给开关更糟。
     * 已有证据保留，重新打开立刻恢复，不需要用户重新教一遍。
     */
    val categoryLearningEnabled: Boolean = true,
) {
    companion object {
        /** DataStore 还没有写入任何值时使用的默认设置，ViewModel 的 StateFlow 初值也用它。 */
        val defaults = AppSettings()
    }
}

private val Context.settingsDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "autoledger_settings"
)

/** 预算仓库需要的设置子集。抽接口是为了 JVM 测试不用构造 DataStore。 */
interface BudgetSettings {
    fun defaultBudget(): Flow<String>
    suspend fun setDefaultBudget(value: String)
}

class AppSettingsRepository(private val context: Context, private val database: AppDatabase = AppDatabase.get(context)) : BudgetSettings {

    private val originalSettings: Flow<AppSettings> = context.settingsDataStore.data.map { prefs ->
        AppSettings(
            autoLedgerEnabled = prefs[KEY_AUTO_LEDGER] ?: true,
            wechatListeningEnabled = prefs[KEY_WECHAT_LISTENING] ?: true,
            alipayListeningEnabled = prefs[KEY_ALIPAY_LISTENING] ?: true,
            bankListeningEnabled = prefs[KEY_BANK_LISTENING] ?: true,
            debugModeEnabled = prefs[KEY_DEBUG_MODE] ?: true,
            logAllWeChatNotifications = prefs[KEY_LOG_ALL] ?: false,
            monthlyBudgetDefault = prefs[KEY_BUDGET_DEFAULT] ?: "2000.00",
            categoryLearningEnabled = prefs[KEY_CATEGORY_LEARNING] ?: true,
        )
    }
    // Restored settings commit atomically with all restored entities. Subsequent edits stay in Room.
    val settings: Flow<AppSettings> = combine(originalSettings, database.restoredSettingsDao().observe()) { original, restored ->
        restored?.let { BackupFormat.gson.fromJson(it.json, AppSettings::class.java) } ?: original
    }
    private suspend fun updateRestored(transform: (AppSettings) -> AppSettings): Boolean = database.withTransaction {
        val dao = database.restoredSettingsDao()
        val row = dao.get() ?: return@withTransaction false
        dao.put(RestoredSettings(json = BackupFormat.gson.toJson(transform(BackupFormat.gson.fromJson(row.json, AppSettings::class.java)))))
        true
    }

    suspend fun setAutoLedgerEnabled(value: Boolean) = put(KEY_AUTO_LEDGER, value)

    suspend fun setWechatListeningEnabled(value: Boolean) = put(KEY_WECHAT_LISTENING, value)

    suspend fun setAlipayListeningEnabled(value: Boolean) = put(KEY_ALIPAY_LISTENING, value)

    suspend fun setBankListeningEnabled(value: Boolean) = put(KEY_BANK_LISTENING, value)

    suspend fun setDebugModeEnabled(value: Boolean) = put(KEY_DEBUG_MODE, value)

    suspend fun setLogAllWeChatNotifications(value: Boolean) = put(KEY_LOG_ALL, value)

    suspend fun setMonthlyBudgetDefault(value: String) = setDefaultBudget(value)

    override suspend fun setDefaultBudget(value: String) {
        if (updateRestored { it.copy(monthlyBudgetDefault = value) }) return
        context.settingsDataStore.edit { it[KEY_BUDGET_DEFAULT] = value }
    }

    suspend fun setCategoryLearningEnabled(value: Boolean) = put(KEY_CATEGORY_LEARNING, value)

    override fun defaultBudget(): Flow<String> = settings.map { it.monthlyBudgetDefault }

    /** 清空所有本地设置，恢复默认值。 */
    suspend fun reset() {
        context.settingsDataStore.edit { it.clear() }
        database.restoredSettingsDao().reset()
    }

    private suspend fun put(key: Preferences.Key<Boolean>, value: Boolean) {
        if (updateRestored { current -> when (key) {
            KEY_AUTO_LEDGER -> current.copy(autoLedgerEnabled = value)
            KEY_WECHAT_LISTENING -> current.copy(wechatListeningEnabled = value)
            KEY_ALIPAY_LISTENING -> current.copy(alipayListeningEnabled = value)
            KEY_BANK_LISTENING -> current.copy(bankListeningEnabled = value)
            KEY_DEBUG_MODE -> current.copy(debugModeEnabled = value)
            KEY_LOG_ALL -> current.copy(logAllWeChatNotifications = value)
            KEY_CATEGORY_LEARNING -> current.copy(categoryLearningEnabled = value)
            else -> error("未知设置键")
        } }) return
        context.settingsDataStore.edit { it[key] = value }
    }

    private companion object {
        val KEY_AUTO_LEDGER = booleanPreferencesKey("auto_ledger_enabled")
        val KEY_WECHAT_LISTENING = booleanPreferencesKey("wechat_listening_enabled")
        val KEY_ALIPAY_LISTENING = booleanPreferencesKey("alipay_listening_enabled")
        val KEY_BANK_LISTENING = booleanPreferencesKey("bank_listening_enabled")
        val KEY_DEBUG_MODE = booleanPreferencesKey("debug_mode_enabled")
        val KEY_LOG_ALL = booleanPreferencesKey("log_all_wechat_notifications")
        val KEY_BUDGET_DEFAULT = stringPreferencesKey("monthly_budget_default")
        val KEY_CATEGORY_LEARNING = booleanPreferencesKey("category_learning_enabled")
    }
}
