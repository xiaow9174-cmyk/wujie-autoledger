package com.autoledger.ui.backup

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.autoledger.ui.common.ScreenHeader
import com.autoledger.ui.common.SectionCard

@Composable
fun ImportBillScreen(onBack:()->Unit,model:DataBackupViewModel=viewModel()) {
    val busy by model.busy.collectAsStateWithLifecycle()
    val message by model.message.collectAsStateWithLifecycle()
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(18.dp),verticalArrangement=Arrangement.spacedBy(14.dp)) {
        ScreenHeader("导入账单",onBack=onBack)
        Text("选择文件，在本机识别并预览，确认后才写入账单。")
        if(busy) LinearProgressIndicator(Modifier.fillMaxWidth())
        if(message.isNotBlank()) Text(message)
        SectionCard { ImportPanel(model,busy) }
    }
}
