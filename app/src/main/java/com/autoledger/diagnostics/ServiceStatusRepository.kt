package com.autoledger.diagnostics

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val Context.serviceStatusDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "autoledger_service_status",
)

/**
 * 采集状态的持久化。
 *
 * ## 为什么不用 Room
 *
 * 这张表要回答的第一个问题恰恰是**「数据库还活着吗」**：配置读取失败、
 * 通知提取失败、写库失败都要留下痕迹，而它们全都可能由数据库本身不可用引起。
 * 把「记录失败」这件事也放进那个正在失败的数据库里，等于没有记录。
 * 所以这一层落在独立于 Room 的 DataStore 文件上。
 *
 * ## 为什么每条写入都带时间
 *
 * 「已连接」这样的状态没有时间就是谎言（见 [ServiceStatus] 的说明）。
 * 每个字段都是「最近一次某事件发生在什么时候」。
 */
class ServiceStatusRepository(
    private val context: Context,
    private val now: () -> Long = System::currentTimeMillis,
) {

    val status: Flow<ServiceStatus> = context.serviceStatusDataStore.data.map { prefs ->
        ServiceStatus(
            listenerConnectedAt = prefs[KEY_CONNECTED_AT],
            listenerDisconnectedAt = prefs[KEY_DISCONNECTED_AT],
            lastNotificationAt = prefs[KEY_LAST_NOTIFICATION_AT],
            lastNotificationSource = prefs[KEY_LAST_NOTIFICATION_SOURCE],
            lastPageReadAt = prefs[KEY_LAST_PAGE_READ_AT],
            lastPageReadResult = prefs[KEY_LAST_PAGE_READ_RESULT],
            lastOutcomeAt = prefs[KEY_LAST_OUTCOME_AT],
            lastOutcome = prefs[KEY_LAST_OUTCOME],
            lastRebindAt = prefs[KEY_LAST_REBIND_AT],
            rebindAttemptsInWindow = prefs[KEY_REBIND_ATTEMPTS] ?: 0,
            rebindWindowStartedAt = prefs[KEY_REBIND_WINDOW_START],
        )
    }

    suspend fun current(): ServiceStatus = status.first()

    suspend fun onListenerConnected(at: Long = now()) = context.serviceStatusDataStore.edit {
        it[KEY_CONNECTED_AT] = at
    }

    suspend fun onListenerDisconnected(at: Long = now()) = context.serviceStatusDataStore.edit {
        it[KEY_DISCONNECTED_AT] = at
    }

    /**
     * 允许来源的通知到达时**尽早**调用：不读配置、不碰 Room，只写一行状态。
     *
     * 这样即使后面的配置读取、提取、解析、写库全都失败，也仍然能回答
     * 「当时系统到底有没有把通知交给应用」——真机上最要紧的那个问题。
     */
    suspend fun onNotificationReceived(sourcePackage: String, at: Long = now()) =
        context.serviceStatusDataStore.edit {
            it[KEY_LAST_NOTIFICATION_AT] = at
            it[KEY_LAST_NOTIFICATION_SOURCE] = sourcePackage
        }

    suspend fun onPageRead(result: PageReadResult, at: Long = now()) =
        context.serviceStatusDataStore.edit {
            it[KEY_LAST_PAGE_READ_AT] = at
            it[KEY_LAST_PAGE_READ_RESULT] = result.text
        }

    /** 一次成功识别或一次处理失败。失败同样要在这里留痕，不能只进 logcat。 */
    suspend fun onOutcome(text: String, at: Long = now()) = context.serviceStatusDataStore.edit {
        it[KEY_LAST_OUTCOME_AT] = at
        it[KEY_LAST_OUTCOME] = text
    }

    /**
     * 记一次重新绑定请求，并按 [NotificationRebindPolicy] 维护窗口内的计数。
     *
     * 计数写在**持久化**存储里：进程重启会把内存里的计数清零，
     * 那正是「循环重绑」最容易发生的时候（每次被拉起都重试一轮）。
     */
    suspend fun onRebindRequested(at: Long = now()) = context.serviceStatusDataStore.edit { prefs ->
        val windowStart = prefs[KEY_REBIND_WINDOW_START]
        val withinWindow = windowStart != null && at - windowStart < NotificationRebindPolicy.WINDOW_MS
        val attempts = if (withinWindow) (prefs[KEY_REBIND_ATTEMPTS] ?: 0) + 1 else 1
        prefs[KEY_LAST_REBIND_AT] = at
        prefs[KEY_REBIND_ATTEMPTS] = attempts
        prefs[KEY_REBIND_WINDOW_START] = if (withinWindow) windowStart!! else at
    }

    /** 「清空所有本地数据」时要连状态一起清掉：否则清空之后界面还在报告旧进程的观测。 */
    suspend fun reset() = context.serviceStatusDataStore.edit { it.clear() }

    private companion object {
        val KEY_CONNECTED_AT = longPreferencesKey("listener_connected_at")
        val KEY_DISCONNECTED_AT = longPreferencesKey("listener_disconnected_at")
        val KEY_LAST_NOTIFICATION_AT = longPreferencesKey("last_notification_at")
        val KEY_LAST_NOTIFICATION_SOURCE = stringPreferencesKey("last_notification_source")
        val KEY_LAST_PAGE_READ_AT = longPreferencesKey("last_page_read_at")
        val KEY_LAST_PAGE_READ_RESULT = stringPreferencesKey("last_page_read_result")
        val KEY_LAST_OUTCOME_AT = longPreferencesKey("last_outcome_at")
        val KEY_LAST_OUTCOME = stringPreferencesKey("last_outcome")
        val KEY_LAST_REBIND_AT = longPreferencesKey("last_rebind_at")
        val KEY_REBIND_ATTEMPTS = intPreferencesKey("rebind_attempts")
        val KEY_REBIND_WINDOW_START = longPreferencesKey("rebind_window_start")
    }
}
