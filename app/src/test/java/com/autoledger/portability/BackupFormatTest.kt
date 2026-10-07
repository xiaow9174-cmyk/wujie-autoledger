package com.autoledger.portability

import com.autoledger.data.local.*
import com.autoledger.data.model.*
import com.autoledger.settings.AppSettings
import java.io.ByteArrayOutputStream
import java.math.BigDecimal
import org.junit.Test
import org.junit.Assert.*

class BackupFormatTest {
    private fun modifyEntry(name:String,transform:(String)->String):ByteArray {
        val original=ByteArrayOutputStream();BackupFormat.write(snapshot(),original,"test",10)
        val entries=linkedMapOf<String,ByteArray>();java.util.zip.ZipInputStream(original.toByteArray().inputStream()).use { zip->while(true){val entry=zip.nextEntry ?: break;entries[entry.name]=zip.readBytes()} }
        entries[name]=transform(entries.getValue(name).toString(Charsets.UTF_8)).toByteArray()
        val out=ByteArrayOutputStream();java.util.zip.ZipOutputStream(out).use { zip->entries.forEach { (key,bytes)->zip.putNextEntry(java.util.zip.ZipEntry(key));zip.write(bytes);zip.closeEntry() } };return out.toByteArray()
    }
    @Test fun rejectsFutureBackupVersionBeforeRestoring() { val b=modifyEntry("manifest.json"){it.replace("\"backupFormatVersion\":1","\"backupFormatVersion\":99")};assertTrue(runCatching { BackupFormat.read(b.inputStream()) }.isFailure) }
    @Test fun rejectsChangedDataChecksum() {val b=modifyEntry("transactions.json"){it.replace("0.10","9.99")};val e=runCatching {BackupFormat.read(b.inputStream())}.exceptionOrNull();assertTrue(e?.message.orEmpty().contains("校验失败"))}
    @Test fun rejectsIncorrectCategoryCount() {val b=modifyEntry("manifest.json"){it.replace("\"categories\":12","\"categories\":99")};assertTrue(runCatching {BackupFormat.read(b.inputStream())}.isFailure)}
    private fun snapshot() = BackupSnapshot(listOf(TransactionEntity(1, BigDecimal("0.10"), TransactionType.EXPENSE,
        "商户", 1000, "manual", "sensitive", 2, "秘密通知", Category.FOOD, true, "USER", note="换行\n备注", fingerprint="manual|1", createdAt=1000)),
        emptyList(), emptyList(), emptyList(), emptyList(), emptyList(), emptyList(), emptyList(), AppSettings())
    @Test fun roundTripPreservesDecimalAndRemovesNotification() {
        val bytes = ByteArrayOutputStream(); BackupFormat.write(snapshot(), bytes, "test", 10)
        val read = BackupFormat.read(bytes.toByteArray().inputStream())
        assertEquals(BigDecimal("0.10"), read.snapshot.transactions.single().amount)
        assertEquals("", read.snapshot.transactions.single().rawNotificationText)
        assertEquals("", read.snapshot.transactions.single().sourceNotificationKey)
        assertEquals("换行\n备注", read.snapshot.transactions.single().note)
        assertEquals(snapshot().settings, read.snapshot.settings)
        assertEquals(1, read.manifest.backupFormatVersion)
    }
    @Test(expected=IllegalArgumentException::class) fun rejectsDanglingRelationship() {
        val s = snapshot(); BackupFormat.validate(s.copy(transactions=s.transactions.map { it.copy(relatedTransactionId=9) }))
    }
    @Test(expected=IllegalArgumentException::class) fun rejectsDuplicateIds() {
        val s = snapshot(); BackupFormat.validate(s.copy(transactions=s.transactions+s.transactions))
    }
    @Test(expected=IllegalArgumentException::class) fun rejectsMissingManifest() { BackupFormat.read(byteArrayOf().inputStream()) }

    @Test fun learningEvidenceTravelsWithTheBackup() {
        val events = listOf(
            CategoryLearningEventEntity(1, 1, "咖啡店", TransactionType.EXPENSE, Category.FOOD,
                CategoryLearningSource.USER_EDIT, 1000, 1000),
            // 迁移来的合成 ID 不指向任何账单，但它是用户真实的分类习惯，必须一起带走。
            CategoryLearningEventEntity(2, -1, "滴滴出行", TransactionType.EXPENSE, Category.TRANSPORT,
                CategoryLearningSource.MIGRATED, 1000, 1000),
        )
        val bytes = ByteArrayOutputStream()
        BackupFormat.write(snapshot().copy(learning = events), bytes, "test", 12)
        val read = BackupFormat.read(bytes.toByteArray().inputStream())

        assertEquals(2, read.snapshot.learning.size)
        assertEquals(2, read.manifest.counts["learning"])
        assertEquals(setOf("咖啡店", "滴滴出行"), read.snapshot.learning.map { it.merchantNormalized }.toSet())
    }

    @Test(expected = IllegalArgumentException::class) fun rejectsLearningEvidenceForAMissingTransaction() {
        // 正值却指向备份里不存在的账单 → 备份自相矛盾，必须在写入前就拒绝。
        val orphan = CategoryLearningEventEntity(1, 999, "咖啡店", TransactionType.EXPENSE, Category.FOOD,
            CategoryLearningSource.USER_EDIT, 1000, 1000)
        BackupFormat.validate(snapshot().copy(learning = listOf(orphan)))
    }

    @Test(expected = IllegalArgumentException::class) fun rejectsDuplicateLearningEvidenceForOneTransaction() {
        val twice = listOf(1L, 1L).mapIndexed { index, txId ->
            CategoryLearningEventEntity((index + 1).toLong(), txId, "咖啡店", TransactionType.EXPENSE,
                Category.FOOD, CategoryLearningSource.USER_EDIT, 1000, 1000)
        }
        BackupFormat.validate(snapshot().copy(learning = twice))
    }

    // ── 自定义分类：备份兼容性 ──────────────────────────────────

    private fun customCategory(id: Long, name: String, icon: String = "drink", tint: String = "rose") =
        CustomCategoryEntity(id, name, icon, tint, sortOrder = 3, enabled = true, createdAt = 1, updatedAt = 2)

    private fun txWithCustom(id: Long, customId: Long?) = snapshot().transactions[0]
        .copy(id = id, fingerprint = "fp-$id", customCategoryId = customId)

    @Test fun customCategoriesTravelWithTheBackup() {
        val snapshot = snapshot().copy(
            transactions = listOf(txWithCustom(1, 7), txWithCustom(2, null)),
            customCategories = listOf(customCategory(7, "奶茶")),
        )
        val bytes = ByteArrayOutputStream()
        BackupFormat.write(snapshot, bytes, "test", 13)
        val read = BackupFormat.read(bytes.toByteArray().inputStream())

        assertEquals(1, read.snapshot.customCategories.size)
        val restored = read.snapshot.customCategories.single()
        assertEquals("奶茶", restored.name)
        assertEquals("drink", restored.iconKey)
        assertEquals("rose", restored.tintKey)
        assertEquals("sortOrder 必须原样往返", 3, restored.sortOrder)
        assertEquals(1L, restored.createdAt)
        assertEquals(2L, restored.updatedAt)
        assertEquals(7L, read.snapshot.transactions.first().customCategoryId)
        assertNull("没有自定义分类的账单不能被误挂上", read.snapshot.transactions.last().customCategoryId)
        assertEquals(1, read.manifest.counts["customCategories"])
    }

    @Test fun backupWrittenBeforeCustomCategoriesExistedStillReads() {
        // 老备份没有 custom_categories.json：那不是损坏，是当时确实没有自定义分类。
        val snapshot = snapshot().copy(
            transactions = listOf(txWithCustom(1, null)),
            customCategories = listOf(customCategory(7, "奶茶")),
        )
        val bytes = ByteArrayOutputStream()
        BackupFormat.write(snapshot, bytes, "test", 13)

        val read = BackupFormat.read(stripCustomCategories(bytes.toByteArray()).inputStream())

        assertTrue("老备份按「没有自定义分类」处理", read.snapshot.customCategories.isEmpty())
        assertEquals(1, read.snapshot.transactions.size)
        assertNull(read.snapshot.transactions.single().customCategoryId)
    }

    @Test fun danglingCustomCategoryIdIsClearedRatherThanBlockingTheBackup() {
        // 账单指着一个不存在的分类：清掉这个 id，但账单必须完好——
        // 拒绝备份或直接丢账单都是更糟的结果。
        val snapshot = snapshot().copy(transactions = listOf(txWithCustom(1, 999)))
        val bytes = ByteArrayOutputStream()
        BackupFormat.write(snapshot, bytes, "test", 13)
        val read = BackupFormat.read(bytes.toByteArray().inputStream())

        assertEquals(1, read.snapshot.transactions.size)
        assertNull(read.snapshot.transactions.single().customCategoryId)
    }

    @Test(expected = IllegalArgumentException::class) fun validatesCustomCategoryReferences() {
        // 直接调 validate（读取路径）：自相矛盾的备份必须被拒，不能带着断链恢复。
        BackupFormat.validate(snapshot().copy(transactions = listOf(txWithCustom(1, 999))))
    }

    @Test(expected = IllegalArgumentException::class) fun rejectsDuplicateCustomCategoryNames() {
        BackupFormat.validate(snapshot().copy(customCategories = listOf(
            customCategory(1, "奶茶"), customCategory(2, "奶茶"),
        )))
    }

    /** 把 zip 里的 custom_categories.json 抽掉，同步改掉清单与计数，模拟老版本写出的备份。 */
    private fun stripCustomCategories(original: ByteArray): ByteArray {
        val files = linkedMapOf<String, ByteArray>()
        java.util.zip.ZipInputStream(original.inputStream()).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                val buffer = java.io.ByteArrayOutputStream()
                zip.readBytes().let { buffer.write(it) }
                files[entry.name] = buffer.toByteArray()
            }
        }
        val manifest = BackupFormat.gson.fromJson(
            String(files.getValue("manifest.json"), Charsets.UTF_8), BackupManifest::class.java,
        )
        val updated = manifest.copy(
            checksums = manifest.checksums - "custom_categories.json",
            counts = manifest.counts - "customCategories",
        )
        val stripped = LinkedHashMap<String, ByteArray>()
        stripped["manifest.json"] = BackupFormat.gson.toJson(updated).toByteArray(Charsets.UTF_8)
        files.filterKeys { it != "manifest.json" && it != "custom_categories.json" }.forEach { (k, v) -> stripped[k] = v }
        return packZip(stripped)
    }

    private fun packZip(files: Map<String, ByteArray>): ByteArray {
        val out = ByteArrayOutputStream()
        java.util.zip.ZipOutputStream(out).use { zip ->
            files.forEach { (name, bytes) -> zip.putNextEntry(java.util.zip.ZipEntry(name)); zip.write(bytes); zip.closeEntry() }
        }
        return out.toByteArray()
    }
}