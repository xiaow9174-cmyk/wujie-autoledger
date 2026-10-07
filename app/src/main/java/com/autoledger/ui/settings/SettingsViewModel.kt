package com.autoledger.ui.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.autoledger.AutoLedgerApp
import com.autoledger.data.repository.DebugLogRepository
import com.autoledger.diagnostics.ServiceStatus
import com.autoledger.diagnostics.ServiceStatusRepository
import com.autoledger.settings.AppSettings
import com.autoledger.settings.AppSettingsRepository
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class SettingsViewModel(
    private val settingsRepository: AppSettingsRepository,
    private val debugLogRepository: DebugLogRepository,
    private val serviceStatusRepository: ServiceStatusRepository,
    private val clearDatabase: suspend () -> Unit,
) : ViewModel() {

    val settings: StateFlow<AppSettings> = settingsRepository.settings
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT), AppSettings())

    /**
     * 采集链路的观测状态。界面不显示「服务在线」这种没有时间依据的断言，
     * 只显示**最近一次观测发生在什么时候**（见 [ServiceStatus]）。
     */
    val serviceStatus: StateFlow<ServiceStatus?> = serviceStatusRepository.status
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT), null)

    fun setAutoLedgerEnabled(value: Boolean) {
        viewModelScope.launch { settingsRepository.setAutoLedgerEnabled(value) }
    }

    fun setWechatListeningEnabled(value: Boolean) {
        viewModelScope.launch { settingsRepository.setWechatListeningEnabled(value) }
    }

    fun setAlipayListeningEnabled(value: Boolean) {
        viewModelScope.launch { settingsRepository.setAlipayListeningEnabled(value) }
    }

    fun setBankListeningEnabled(value: Boolean) {
        viewModelScope.launch { settingsRepository.setBankListeningEnabled(value) }
    }

    fun setDebugModeEnabled(value: Boolean) {
        viewModelScope.launch { settingsRepository.setDebugModeEnabled(value) }
    }

    fun setLogAllWeChatNotifications(value: Boolean) {
        viewModelScope.launch { settingsRepository.setLogAllWeChatNotifications(value) }
    }

    fun setCategoryLearningEnabled(value: Boolean) {
        viewModelScope.launch { settingsRepository.setCategoryLearningEnabled(value) }
    }

    /** 清空通知、账单、分类规则、设置与采集状态，保留数据库结构。 */
    fun clearAllLocalData() {
        viewModelScope.launch {
            clearDatabase()
            settingsRepository.reset()
            // 采集状态也要清：否则清空之后界面还在报告上一个进程的观测。
            serviceStatusRepository.reset()
        }
    }

    companion object {
        private const val STOP_TIMEOUT = 5_000L

        val Factory: ViewModelProvider.Factory = viewModelFactory {
            initializer {
                val app = this[ViewModelProvider.AndroidViewModelFactory.APPLICATION_KEY] as AutoLedgerApp
                SettingsViewModel(
                    app.settingsRepository,
                    app.debugLogRepository,
                    app.serviceStatusRepository,
                ) {
                    kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { app.database.clearAllTables() }
                }
            }
        }
    }
}
