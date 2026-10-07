package com.autoledger.portability

import android.content.ClipData
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.os.Build
import android.provider.MediaStore
import androidx.core.content.FileProvider
import java.io.File

object ImageSharing {
    fun share(context: Context, files: List<File>) {
        require(files.isNotEmpty())
        val uris = ArrayList(files.map { FileProvider.getUriForFile(context, "${context.packageName}.exchange", it) })
        val intent = Intent(Intent.ACTION_SEND_MULTIPLE).apply {
            type = "image/png"; putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            clipData = ClipData.newUri(context.contentResolver, "账单", uris.first()).apply { uris.drop(1).forEach { addItem(ClipData.Item(it)) } }
        }
        context.startActivity(Intent.createChooser(intent, "分享账单"))
    }

    /**
     * 单个任意类型文件的系统分享。与 [share] 共用同一个 FileProvider authority——
     * authority 只能有一个，另立一个就要再改 manifest 和 paths，两处漂移的表现是分享直接崩。
     */
    fun shareFile(context: Context, file: File, mimeType: String, title: String) {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.exchange", file)
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = mimeType
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            clipData = ClipData.newUri(context.contentResolver, title, uri)
        }
        context.startActivity(Intent.createChooser(intent, title))
    }
    fun saveToGallery(context: Context, files: List<File>) {
        require(Build.VERSION.SDK_INT >= 29) { "此系统请使用保存 PNG 选择图片目录" }
        val resolver = context.contentResolver
        files.forEach { file ->
            val values = ContentValues().apply {
                put(MediaStore.Images.Media.DISPLAY_NAME, "误解记账_${System.currentTimeMillis()}_${file.name}")
                put(MediaStore.Images.Media.MIME_TYPE, "image/png")
                put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/误解记账")
                put(MediaStore.Images.Media.IS_PENDING, 1)
            }
            val uri = requireNotNull(resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values))
            try {
                requireNotNull(resolver.openOutputStream(uri)).use { out -> file.inputStream().use { it.copyTo(out) } }
                resolver.update(uri, ContentValues().apply { put(MediaStore.Images.Media.IS_PENDING, 0) }, null, null)
            } catch(e: Exception) { resolver.delete(uri, null, null); throw e }
        }
    }
}
