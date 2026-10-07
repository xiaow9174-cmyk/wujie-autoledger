package com.autoledger.portability

import android.content.Context
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.InputStream
import java.io.OutputStream

/** SAF Uri is the only authority: no arbitrary paths or broad storage permission. */
class ExchangeFiles(private val context: Context) {
    suspend fun <T> read(uri: Uri, action: (InputStream) -> T): T = withContext(Dispatchers.IO) {
        requireNotNull(context.contentResolver.openInputStream(uri)) { "无法打开文件" }.use(action)
    }
    suspend fun write(uri: Uri, action: (OutputStream) -> Unit) = withContext(Dispatchers.IO) {
        requireNotNull(context.contentResolver.openOutputStream(uri, "wt")) { "无法写入文件" }.use(action)
    }
}
