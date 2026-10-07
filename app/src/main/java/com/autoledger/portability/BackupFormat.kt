package com.autoledger.portability

import com.autoledger.data.local.*
import com.autoledger.data.model.*
import com.autoledger.settings.AppSettings
import com.google.gson.*
import java.io.*
import java.math.BigDecimal
import java.security.MessageDigest
import java.time.Instant
import java.time.YearMonth
import java.util.zip.*

data class BackupSnapshot(
    val transactions: List<TransactionEntity>, val pending: List<PendingTransactionEntity>,
    val budgets: List<BudgetEntity>, val categoryRules: List<CategoryRuleEntity>,
    val merchants: List<MerchantCategoryEntity>, val autoRules: List<AutoCategoryRuleEntity>,
    val budgetRules: List<BudgetAlertRuleEntity>, val triggers: List<AlertTriggerEntity>,
    val settings: AppSettings,
    /**
     * 分类学习证据，默认空。
     *
     * 默认值是为了兼容：1.x 写出的备份没有这个文件，读出来就是「没有学习数据」——
     * 那正是当时的事实。所以**不需要提升 backupFormatVersion**：新增的是可选成员，
     * 老版本读新备份时只会忽略它，新版本读老备份时按空处理，两个方向都不破坏。
     */
    val learning: List<CategoryLearningEventEntity> = emptyList(),
    /**
     * 自定义分类，默认空。
     *
     * 与 [learning] 同样是**可选成员**：1.x 的备份没有这个文件，读出来就是「当时没有自定义分类」，
     * 那正是事实。所以 [VERSION] 不必提升——多一个老版本读出来会忽略的文件，
     * 提升版本反而会让老 App 拒绝一份它其实读得懂的备份。
     */
    val customCategories: List<CustomCategoryEntity> = emptyList(),
)
data class BackupManifest(
    val appName: String = "误解记账", val backupFormatVersion: Int = 1,
    val databaseVersion: Int, val appVersion: String, val createdAt: String = Instant.now().toString(),
    val checksums: Map<String, String>, val counts: Map<String, Int>,
)
data class BackupDocument(val manifest: BackupManifest, val snapshot: BackupSnapshot)

object BackupFormat {
    const val VERSION = 1
    const val MAX_BYTES = 64 * 1024 * 1024
    val gson: Gson = GsonBuilder().serializeNulls().disableHtmlEscaping()
        .registerTypeAdapter(BigDecimal::class.java, object : TypeAdapter<BigDecimal>() {
            override fun write(out: com.google.gson.stream.JsonWriter, value: BigDecimal?) { if(value == null) out.nullValue() else out.value(value.toPlainString()) }
            override fun read(input: com.google.gson.stream.JsonReader): BigDecimal? {
                if(input.peek() == com.google.gson.stream.JsonToken.NULL) { input.nextNull(); return null }
                val value = input.nextString(); require(value.length < 80); return value.toBigDecimal()
            }
        }).create()

    fun write(snapshot: BackupSnapshot, out: OutputStream, appVersion: String, databaseVersion: Int) {
        // 指向已不存在账单的证据先裁掉：它已经没有作用，却会让 validate 直接拒绝整份备份，
        // 用户会因为一条陈旧记录而完全无法备份。负的合成 ID 属于迁移来的证据，正常保留。
        val txIds = snapshot.transactions.map { it.id }.toSet()
        val customIds = snapshot.customCategories.map { it.id }.toSet()
        // 两处孤儿数据都在校验之前清掉：指向已删账单的学习证据直接丢弃，
        // 指向已删分类的账单只清那个 id——**账单本身一个都不能少**。
        // 顺序很重要：先 validate 再清理会让一条陈旧引用把整份备份卡死。
        val snapshot = snapshot.copy(
            learning = snapshot.learning.filter { it.transactionId < 0 || it.transactionId in txIds },
            transactions = snapshot.transactions.map {
                it.copy(customCategoryId = it.customCategoryId?.takeIf { id -> id in customIds })
            },
        )
        validate(snapshot)
        val cleanTransactions = snapshot.transactions.map {
            it.copy(rawNotificationText = "", sourceNotificationKey = "", sourceNotificationId = 0)
        }
        val cleanPending = snapshot.pending.map { it.copy(rawNotificationText = "", sourceNotificationKey = "", sourceNotificationId = 0) }
        val cleanLearning = snapshot.learning
        val entries = linkedMapOf<String, Any>(
            "transactions.json" to cleanTransactions, "pending_transactions.json" to cleanPending,
            "categories.json" to Category.entries.map { mapOf("id" to it.name, "name" to it.label) },
            "budgets.json" to snapshot.budgets, "classification_rules.json" to snapshot.categoryRules,
            "merchant_categories.json" to snapshot.merchants, "auto_category_rules.json" to snapshot.autoRules,
            "budget_alert_rules.json" to snapshot.budgetRules, "alert_trigger_history.json" to snapshot.triggers,
            "settings.json" to snapshot.settings, "category_learning.json" to cleanLearning,
            "custom_categories.json" to snapshot.customCategories,
        ).mapValues { gson.toJson(it.value).toByteArray(Charsets.UTF_8) }
        require(entries.values.sumOf { it.size.toLong() } <= MAX_BYTES) { "备份超过64MB，请先精简过长备注" }
        val counts = mapOf("transactions" to snapshot.transactions.size, "categories" to Category.entries.size,
            "budgets" to snapshot.budgets.size, "rules" to (snapshot.categoryRules.size + snapshot.autoRules.size + snapshot.budgetRules.size),
            "merchants" to snapshot.merchants.size, "pending" to snapshot.pending.size,
            "learning" to cleanLearning.size, "customCategories" to snapshot.customCategories.size)
        val manifest = BackupManifest(databaseVersion = databaseVersion, appVersion = appVersion, checksums = entries.mapValues { digest(it.value) }, counts = counts)
        ZipOutputStream(out).use { zip ->
            val all = linkedMapOf("manifest.json" to gson.toJson(manifest).toByteArray(Charsets.UTF_8)) + entries
            all.forEach { (name, bytes) -> zip.putNextEntry(ZipEntry(name)); zip.write(bytes); zip.closeEntry() }
        }
    }

    fun read(input: InputStream): BackupDocument {
        val files = linkedMapOf<String, ByteArray>()
        var total = 0L
        ZipInputStream(input).use { zip ->
            while(true) {
                val entry = zip.nextEntry ?: break
                require(!entry.isDirectory && entry.name.matches(Regex("[a-z_]+\\.json")) && files.size < 14 && !files.containsKey(entry.name)) { "备份目录结构无效" }
                val buffer = ByteArrayOutputStream(); val bytes = ByteArray(8192)
                while(true) { val size = zip.read(bytes); if(size < 0) break; total += size; require(total <= MAX_BYTES) { "备份解压后超过64MB" }; buffer.write(bytes, 0, size) }
                files[entry.name] = buffer.toByteArray()
            }
        }
        fun text(name: String) = requireNotNull(files[name]) { "备份缺少 $name" }.toString(Charsets.UTF_8)
        val manifest = gson.fromJson(text("manifest.json"), BackupManifest::class.java)
        require(manifest.backupFormatVersion == VERSION) { "不支持备份格式版本 ${manifest.backupFormatVersion}，请使用兼容版本" }
        require(manifest.databaseVersion in 10..15 && manifest.appName == "误解记账") { "备份数据库版本或应用不兼容" }
        Instant.parse(manifest.createdAt)
        require(files.keys - "manifest.json" == manifest.checksums.keys) { "备份文件清单不一致" }
        manifest.checksums.forEach { (name, hash) -> require(digest(requireNotNull(files[name])) == hash) { "$name 校验失败" } }
        fun <T> list(name: String, type: Class<Array<T>>): List<T> = gson.fromJson(text(name), type).toList()
        val categories = JsonParser.parseString(text("categories.json")).asJsonArray
        require(categories.map { it.asJsonObject["id"].asString }.toSet() == Category.entries.map { it.name }.toSet()) { "备份包含不兼容的分类" }
        val snapshot = BackupSnapshot(list("transactions.json", Array<TransactionEntity>::class.java),
            list("pending_transactions.json", Array<PendingTransactionEntity>::class.java),
            list("budgets.json", Array<BudgetEntity>::class.java), list("classification_rules.json", Array<CategoryRuleEntity>::class.java),
            list("merchant_categories.json", Array<MerchantCategoryEntity>::class.java), list("auto_category_rules.json", Array<AutoCategoryRuleEntity>::class.java),
            list("budget_alert_rules.json", Array<BudgetAlertRuleEntity>::class.java), list("alert_trigger_history.json", Array<AlertTriggerEntity>::class.java),
            gson.fromJson(text("settings.json"), AppSettings::class.java),
            // 1.x 的备份没有这个文件——那不是损坏，是当时确实没有学习数据。
            files["category_learning.json"]?.let { gson.fromJson(it.toString(Charsets.UTF_8), Array<CategoryLearningEventEntity>::class.java).toList() }.orEmpty(),
            // 老备份同样没有这个文件，按「当时没有自定义分类」处理，不能因此拒绝恢复。
            files["custom_categories.json"]?.let { gson.fromJson(it.toString(Charsets.UTF_8), Array<CustomCategoryEntity>::class.java).toList() }.orEmpty())
        validate(snapshot)
        val expected=mapOf("transactions" to snapshot.transactions.size,"categories" to Category.entries.size,
            "budgets" to snapshot.budgets.size,"rules" to snapshot.categoryRules.size+snapshot.autoRules.size+snapshot.budgetRules.size,
            "merchants" to snapshot.merchants.size,"pending" to snapshot.pending.size)
        require(expected.all { (key,count)->manifest.counts[key]==count }) { "备份记录数量不一致" }
        // 老备份没有 learning 这一项，只有清单里声明了才校验，不能凭空要求它为 0。
        // 老备份没有 learning / customCategories 这两项，只有清单里声明了才校验，
        // 不能凭空要求它们为 0——那是把「当时没有」和「数量对不上」混为一谈。
        if ("learning" in manifest.counts) {
            require(manifest.counts["learning"] == snapshot.learning.size) { "备份记录数量不一致" }
        }
        if ("customCategories" in manifest.counts) {
            require(manifest.counts["customCategories"] == snapshot.customCategories.size) { "备份记录数量不一致" }
        }
        return BackupDocument(manifest, snapshot)
    }
    fun validate(s: BackupSnapshot) {
        fun money(v: BigDecimal) { require(v.signum() > 0 && v.scale() <= 2 && v.precision() < 30) { "无效金额" } }
        fun <T> ids(rows: List<T>, id: (T) -> Long) { require(rows.size <= 100_000); val keys = rows.map(id); require(keys.all { it > 0 } && keys.distinct().size == keys.size) { "备份包含重复或无效ID" } }
        ids(s.transactions) { it.id }; ids(s.pending) { it.id }; ids(s.budgets) { it.id }; ids(s.categoryRules) { it.id }
        ids(s.autoRules) { it.id }; ids(s.merchants) { it.id }; ids(s.budgetRules) { it.id }; ids(s.triggers) { it.id }
        val txIds = s.transactions.map { it.id }.toSet(); val ruleIds = s.budgetRules.map { it.id }.toSet()
        val customIds = s.customCategories.map { it.id }.toSet()
        require(s.transactions.map { it.fingerprint }.distinct().size == s.transactions.size)
        require(s.pending.map { it.fingerprint }.distinct().size==s.pending.size)
        require(s.budgets.map { it.yearMonth }.distinct().size==s.budgets.size)
        require(s.categoryRules.map { it.amountText to it.timeBucket }.distinct().size==s.categoryRules.size)
        require(s.merchants.map { it.merchantNormalized }.distinct().size==s.merchants.size)
        require(s.triggers.map { it.ruleId to it.yearMonth }.distinct().size==s.triggers.size)
        // 自定义分类本身
        ids(s.customCategories) { it.id }
        s.customCategories.forEach {
            require(it.name.isNotBlank() && it.name.length <= 16) { "备份包含无效的自定义分类" }
            require(it.iconKey.isNotBlank() && it.tintKey.isNotBlank()) { "备份包含无效的自定义分类" }
        }
        require(s.customCategories.map { it.name.lowercase() }.distinct().size == s.customCategories.size) { "备份包含重名的自定义分类" }
        s.transactions.forEach { money(it.amount); require(it.transactionType in TransactionType.entries); require(it.fingerprint.isNotBlank()); require(it.relatedTransactionId == null || it.relatedTransactionId in txIds); require(it.categoryOrigin.isNotBlank()); require(it.sourcePackage.isNotBlank()); require(it.customCategoryId == null || it.customCategoryId in customIds) { "账单引用了备份里不存在的自定义分类" } }
        s.pending.forEach { it.amount?.let(::money); require(it.fingerprint.isNotBlank() && it.reason.isNotBlank() && it.parserId.isNotBlank()) }
        s.budgets.forEach { money(it.amount); YearMonth.parse(it.yearMonth) }
        s.categoryRules.forEach { money(it.amountText.toBigDecimal()); require(it.category in Category.entries && it.timeBucket in TimeBucket.entries) }
        s.merchants.forEach { require(it.category in Category.entries && it.merchantNormalized.isNotBlank() && it.hitCount > 0) }
        // 学习证据：一笔账最多一条，所以 transactionId 必须唯一；负值是迁移来的合成 ID，
        // 不指向任何账单，正值的则必须真的指向备份里的某笔账，否则恢复后会变成孤儿。
        require(s.learning.size <= 100_000)
        require(s.learning.map { it.transactionId }.distinct().size == s.learning.size) { "备份包含重复的分类学习证据" }
        s.learning.forEach {
            require(it.transactionId != 0L && it.merchantNormalized.isNotBlank()) { "分类学习证据无效" }
            require(it.direction in TransactionType.entries && it.category in Category.entries) { "分类学习证据无效" }
            require(it.evidenceSource in CategoryLearningSource.all) { "分类学习证据来源无效" }
            require(it.transactionId < 0 || it.transactionId in txIds) { "分类学习证据指向了备份里不存在的账单" }
        }
        s.autoRules.forEach { require(it.targetCategory in Category.entries && it.matchField in MatchField.entries && it.matchType in MatchType.entries && it.transactionDirection in RuleDirection.entries && it.matchValue.isNotBlank() && it.name.isNotBlank()) }
        s.budgetRules.forEach { require(it.thresholdType in BudgetThresholdType.entries && it.repeatPolicy in BudgetRepeatPolicy.entries); require(it.dayLimit == null || it.dayLimit in 1..31); require(it.messageTemplate.isNotBlank()); if(it.thresholdType == BudgetThresholdType.PERCENT) require(it.thresholdPercent != null && it.thresholdPercent in 0..100) else money(requireNotNull(it.thresholdAmount)) }
        s.triggers.forEach { require(it.ruleId in ruleIds); YearMonth.parse(it.yearMonth); require(it.message.isNotBlank()) }
        money(s.settings.monthlyBudgetDefault.toBigDecimal())
    }
    private fun digest(bytes: ByteArray) = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
}
