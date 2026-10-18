package com.autoledger.data.repository

import com.autoledger.classify.AutoCategoryRuleMatcher
import com.autoledger.classify.MerchantCategoryPreference
import com.autoledger.classify.MerchantNormalizer
import com.autoledger.classify.TransactionClassifier
import com.autoledger.data.local.AutoCategoryRuleDao
import com.autoledger.data.local.CategoryLearningDao
import com.autoledger.data.local.CategoryLearningEventEntity
import com.autoledger.data.local.CategoryLearningSource
import com.autoledger.data.local.CategoryRuleDao
import com.autoledger.data.local.CategoryRuleEntity
import com.autoledger.capture.PaymentEventCorrelator
import com.autoledger.data.local.PendingTransactionDao
import com.autoledger.data.local.PendingTransactionEntity
import com.autoledger.data.local.TransactionDao
import com.autoledger.data.local.TransactionEntity
import com.autoledger.data.model.Category
import com.autoledger.data.model.NormalizedNotification
import com.autoledger.data.model.TimeBucket
import com.autoledger.data.model.TransactionType
import com.autoledger.diagnostics.DiagnosticEvent
import com.autoledger.notification.ParseResult
import com.autoledger.notification.SourceName
import com.autoledger.util.Fingerprint
import kotlinx.coroutines.flow.Flow
import java.math.BigDecimal

/** 记账结果。用两态而不是布尔，是为了让上层能给出不同的诊断，而不是笼统的「失败」。 */
enum class SaveOutcome {
    /** 确实写入了一笔。 */
    SAVED,

    /** 这条通知之前已经记过（fingerprint 唯一索引命中）。 */
    DUPLICATE,
}

/**
 * 「重新识别」确认入账的结果。分三态是因为界面对它们要说三种不同的话：
 * 入了账、**不能**入账（已有账单）、待确认已经不在了。
 */
enum class PendingConfirmOutcome {
    /** 确实写入了正式账单，待确认已随之清掉。 */
    BOOKED,

    /** 正式账单里已有同源同额同时间窗的一笔，未重复入账；待确认保留，由用户自行忽略。 */
    ALREADY_IN_LEDGER,

    /** 待确认行已经不存在（可能刚被处理掉），什么都没做。 */
    NOT_FOUND,
}

/**
 * 交易仓库。只负责把解析成功的交易落库，以及维护分类规则。
 *
 * 为什么要同时接收 [NormalizedNotification]：解析结果只承载金额、时间与类型，而落库需要的
 * 来源信息（包名、通知 key / id）和通知原文只存在于通知本身。
 */
class TransactionRepository(
    private val dao: TransactionDao,
    private val ruleDao: CategoryRuleDao,
    private val pendingDao: PendingTransactionDao,
    /**
     * 分类学习证据。可空是给不需要学习能力的调用方（老测试、只做落库的场景）留的；
     * 生产路径在 [com.autoledger.AutoLedgerApp] 里总是注入的。
     */
    private val learningDao: CategoryLearningDao? = null,
    /**
     * 自动归类规则。同样是可空依赖，理由同上：规则读不出来时分类链路退回到
     * 学习习惯 / 关键词 / 启发式，而不是抛异常或把这笔账丢掉。
     */
    private val autoRuleDao: AutoCategoryRuleDao? = null,
    /**
     * 「学习我的分类习惯」开关。
     *
     * 关闭后**既不再学、也不再套用**已有学习结果——只关掉写入而继续使用旧结论，
     * 会让用户以为「我关了它」，实际上系统还在按他的历史自动分类，这是不诚实的。
     * 已有证据不删除，重新打开立刻恢复。
     *
     * 在进入数据库事务**之前**求值：设置读的是 DataStore 与另一张 Room 表，
     * 在事务里挂起等待它们会和事务本身抢同一个执行器。
     */
    private val learningEnabled: suspend () -> Boolean = { true },
    private val write: suspend (suspend () -> Unit) -> Unit = { it() },
    /**
     * 「页面先到、通知后到」时暂存的商户证据（见 `MerchantEvidenceStore`）。
     *
     * 可空依赖：不需要增强识别的调用方（旧测试、纯落库场景）传 null 即可，
     * 此时行为与引入证据之前完全一致。
     */
    private val merchantEvidence: com.autoledger.capture.MerchantEvidenceStore? = null,
    /**
     * 页面（增强识别）链路的诊断钩子：**标题 + 细节**，由调用方决定要不要落库。
     *
     * 仓库自己不碰调试日志——它不该知道日志系统存在；默认空实现也方便旧测试不构造诊断组件。
     * 与 [onExpenseSaved] 同一取舍。
     */
    private val onPageDiagnostic: suspend (title: String, detail: String) -> Unit = { _, _ -> },
    /**
     * 正式 EXPENSE 写入成功后的钩子，预算预警在这里统一评估。
     * **任何正式交易 mutation 都经过这个仓库**，所以不会出现「通知记账会预警、手动记账不预警」
     * 的分裂；默认空实现让旧测试不需要预算组件也能构造。
     */
    private val onExpenseSaved: suspend (SaveContext, BigDecimal) -> Unit = { _, _ -> },
) {

    fun observeAll(): Flow<List<TransactionEntity>> = dao.observeAll()

    /** 范围查询（含头不含尾），月报 / 年报 / 预算用它避免整表读取。 */
    suspend fun listInRange(start: Long, end: Long): List<TransactionEntity> =
        dao.listInRange(start, end)

    fun observeRules() = ruleDao.observeAll()

    suspend fun deleteRule(rule: CategoryRuleEntity) = ruleDao.delete(rule.amountText, rule.timeBucket)

    suspend fun editDetails(id: Long, amountText: String, merchant: String) = write {
        val amount = parseAmount(amountText)
        val row = dao.findById(id) ?: return@write
        val newMerchant = merchant.trim().ifEmpty { null }
        // 用户动过商户字段——改成别的名字，**或者主动清空**——都记下来。
        // 清空是最需要保护的一种：商户空了，只看 merchant IS NULL 无法区分
        // 「还没人补过」与「用户就是要它空着」，于是自动补全会把用户的决定覆盖掉。
        val merchantTouched = row.merchant?.trim().orEmpty() != newMerchant.orEmpty()
        dao.updateDetails(id, amount, newMerchant, row.merchantEditedByUser || merchantTouched)
        // 金额改变后，原来按金额推测出的分类不再可靠；用户明确确认的分类保留。
        if (row.amount.compareTo(amount) != 0 && !row.confirmedByUser) {
            dao.updateCategory(id, null, false)
        }
        // 商户是学习键。改掉商户却留着旧证据，等于继续用「别的商户」的习惯给这笔账分类。
        if (MerchantNormalizer.normalize(row.merchant) != MerchantNormalizer.normalize(newMerchant)) {
            learningDao?.delete(id)
        }
    }

    /**
     * 删除账单，并**同步清理它的学习证据**。
     *
     * 不做外键级联：恢复备份要重映射账单 ID，级联删除与批量插入的顺序耦合太紧。
     * 证据留着不删的后果是实打实的——用户删掉一笔录错的账，那笔的错误分类会继续
     * 以「他很常用这个分类」的名义影响今后的自动分类。
     */
    suspend fun delete(id: Long) = write {
        learningDao?.delete(id)
        dao.delete(id)
    }

    /**
     * 读单笔账单。**只读**——给「用户刚改完分类，要不要顺便建条规则」这个提示用：
     * 提示需要知道这笔账原来是不是未分类、来源与商户是什么，而这些不能靠重新算。
     */
    suspend fun find(id: Long): TransactionEntity? = dao.findById(id)

    suspend fun save(success: ParseResult.Success, notification: NormalizedNotification): SaveOutcome {
        val source = notification.source
        // 分类建议只对支出展开完整链路：内置启发式（2–3 元→交通等）是从支出场景总结出来的，
        // 把它们套到收入 / 转账上就是瞎猜。收入等类型只跑自动归类规则这一层——
        // 用户写的「收入 + 来源 X → 工资」必须生效，否则方向字段就是摆设。
        val suggestion = suggest(
            amount = success.amount,
            occurredAt = success.occurredAt,
            merchant = success.merchant,
            direction = success.transactionType,
            subject = AutoCategoryRuleMatcher.Subject(
                source = source.packageName,
                merchant = success.merchant,
                text = notification.rawBody,
                direction = success.transactionType,
            ),
            lowerLayers = success.transactionType == TransactionType.EXPENSE,
        )
        val inserted = dao.insert(
            TransactionEntity(
                amount = success.amount,
                transactionType = success.transactionType,
                merchant = success.merchant,
                occurredAt = success.occurredAt,
                sourcePackage = source.packageName,
                sourceNotificationKey = source.notificationKey,
                sourceNotificationId = source.notificationId,
                rawNotificationText = notification.rawBody,
                category = suggestion?.category,
                userConfirmed = false,
                categoryOrigin = suggestion?.origin ?: "NONE",
                fingerprint = Fingerprint.of(
                    source.packageName,
                    source.notificationKey,
                    source.postTime.toString(),
                    success.amount.toPlainString(),
                    notification.rawBody,
                ),
                createdAt = System.currentTimeMillis(),
            )
        )
        val outcome = if (inserted == IGNORED) SaveOutcome.DUPLICATE else SaveOutcome.SAVED
        if (outcome == SaveOutcome.SAVED) {
            if (success.transactionType == TransactionType.EXPENSE) {
                onExpenseSaved(SaveContext.LIVE_TRANSACTION, success.amount)
            }
            // 「页面先到」留下的东西只有在这一刻才可能配上对：通知后到时页面早已关闭，
            // 不会再有第二次无障碍回调。**失败一律吞掉**——账已经记下了，
            // 补字段与收掉补记都只是附加动作，绝不能反过来影响这笔账。
            try {
                if (success.transactionType == TransactionType.EXPENSE) {
                    claimMerchantEvidence(inserted, success.amount, source.packageName, success.transactionType)
                }
                supersedePageBackedPending(source.packageName, success.amount, success.occurredAt, success.transactionType)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (_: Exception) {
                // 证据与补记都是增强信息，取不到就当作没有。
            }
        }
        return outcome
    }

    /**
     * 通知到账、正式账单入库之后，把「页面先到」时生成的待确认补记收掉。
     *
     * 页面先到时没有任何账单可补，于是按完整证据生成了一条补记（见 [savePendingFromPage]）；
     * 通知随后到账，两条并存会让用户在待确认里确认出一张**重复的账单**。
     * 两者的身份判据是：同来源、同金额、**同方向**、同交易时间窗口——
     * 不是「最近一条」，也不是同额就算。
     *
     * 方向必须参与：一笔同额的收入账单不该把一条支出补记收掉，那两笔是不同的账
     * （同额不是同一笔交易的充分条件）。
     *
     * 只删 `parserId = accessibility` 的补记：通知自己产生的待确认（微信转账等）不碰。
     */
    private suspend fun supersedePageBackedPending(
        sourcePackage: String,
        amount: java.math.BigDecimal,
        occurredAt: Long,
        transactionType: TransactionType,
    ) {
        val superseded = com.autoledger.capture.PaymentPageCorrelator
            .uniquePendingSupersededByNotification(
                pending = pendingDao.pageBackedPending(sourcePackage),
                amount = amount,
                transactionType = transactionType,
                occurredAt = occurredAt,
            )
        superseded?.let { pendingDao.delete(it.id) }
        if (superseded != null) {
            onPageDiagnostic(
                DiagnosticEvent.PENDING_SUPERSEDED.title,
                "同来源同额同方向，且一分钟内只有一个页面补记；已入库账单保留",
            )
        }
    }

    /**
     * 认领一条与刚入账账单匹配的商户证据（顺序 B：页面先到）。
     *
     * 时间范围由证据自身的有效期兜住（[com.autoledger.capture.MerchantEvidenceStore] 只在
     * 读完页面后的 10 分钟内认可），而这个方法只在**账单刚写成功的这一次**被调用，
     * 所以不存在「拿着无限期的证据去补一笔旧账」。
     */
    private suspend fun claimMerchantEvidence(
        id: Long,
        amount: java.math.BigDecimal,
        sourcePackage: String,
        type: TransactionType,
    ) {
        val store = merchantEvidence ?: return
        val row = dao.findById(id) ?: return
        val evidence = store.claim(sourcePackage, amount, type, occurredAt = row.occurredAt) ?: return
        if (fillMerchant(id, evidence.merchant)) {
            onPageDiagnostic(
                DiagnosticEvent.MERCHANT_FILLED.title,
                "来源=$sourcePackage；商户来自页面（页面先到）",
            )
        }
    }

    /**
     * 手动记一笔。用户亲手输入的数据属于**用户确认事实**：`userConfirmed = true`，
     * 选了分类就是 USER 来源，不再走任何「推测」。
     *
     * 指纹用随机 UUID 而不是内容哈希：两笔一模一样的手动账（今天买了两次 ¥12 的早餐）
     * 是两笔真实消费，绝不能被唯一索引当成重复吞掉。通知入账那套指纹语义在这里不成立。
     */
    suspend fun saveManual(
        amount: BigDecimal,
        type: TransactionType,
        occurredAt: Long,
        merchant: String?,
        note: String?,
        category: Category?,
        /**
         * 自定义分类 id。非 null 时 [category] 退化为兜底值（通常是「其他」），
         * 真正的分类由这一列决定。
         */
        customCategoryId: Long? = null,
    ): Long {
        require(amount.signum() > 0) { "金额必须大于 0" }
        val typedMerchant = merchant?.trim()?.ifEmpty { null }
        val id = dao.insert(
            TransactionEntity(
                amount = amount,
                transactionType = type,
                merchant = typedMerchant,
                // 用户自己写了交易对象就是他的明确选择，之后不许被自动识别改写。
                merchantEditedByUser = typedMerchant != null,
                occurredAt = occurredAt,
                sourcePackage = MANUAL_SOURCE,
                sourceNotificationKey = "",
                sourceNotificationId = 0,
                rawNotificationText = "",
                category = category,
                userConfirmed = true,
                categoryOrigin = if (category != null) "USER" else "NONE",
                note = note?.trim()?.ifEmpty { null },
                fingerprint = "manual|" + java.util.UUID.randomUUID(),
                createdAt = System.currentTimeMillis(),
                customCategoryId = customCategoryId,
            )
        )
        if (id != IGNORED && type == TransactionType.EXPENSE) {
            onExpenseSaved(SaveContext.MANUAL_TRANSACTION, amount)
        }
        // 用户亲手输入并自己选了分类——这是最强的习惯证据：没有推测成分，也不是系统替他做的。
        //
        // 自定义分类除外：证据表存的是内置枚举，照常记录会把这一笔记成「其他」的习惯，
        // 那是拿一个根本不成立的结论去污染自动分类（见 §16 的决策）。
        if (id != IGNORED && category != null && customCategoryId == null) {
            val learning = learningEnabled()
            if (learning) {
                write { recordEvidence(id, merchant, type, category, CategoryLearningSource.USER_MANUAL) }
            }
        }
        return id
    }

    // ─────────────────────────── 待确认 ───────────────────────────

    fun observePending(): Flow<List<PendingTransactionEntity>> = pendingDao.observeAll()

    fun observePendingCount(): Flow<Int> = pendingDao.observeCount()

    /**
     * 把一条「解析不完整」的通知落成待确认。
     *
     * 返回 false 表示同一条通知已经有一条待确认了（指纹唯一索引命中），不用重复打扰用户。
     */
    suspend fun savePending(
        review: ParseResult.NeedsReview,
        notification: NormalizedNotification,
    ): Boolean {
        val source = notification.source
        val inserted = pendingDao.insert(
            PendingTransactionEntity(
                fingerprint = Fingerprint.of(
                    source.packageName,
                    source.notificationKey,
                    source.postTime.toString(),
                    review.amount?.toPlainString() ?: "?",
                    notification.rawBody,
                ),
                amount = review.amount,
                transactionType = review.transactionType,
                merchant = review.merchant,
                occurredAt = review.occurredAt,
                reason = review.reason,
                parserId = review.parserId,
                parserVersion = review.parserVersion,
                sourcePackage = source.packageName,
                sourceNotificationKey = source.notificationKey,
                sourceNotificationId = source.notificationId,
                rawNotificationText = notification.rawBody,
                createdAt = System.currentTimeMillis(),
            )
        )
        return inserted != IGNORED
    }

    /**
     * 用户确认一笔待确认 → 转成正式账单。
     *
     * 金额由用户输入（可能是解析器读不出来的那一笔），**必须走 [parseAmount]**：
     * 字符串直接转 BigDecimal，全程不经过浮点。
     *
     * 转正与删除待确认在同一个事务里：中途失败会留下一条既在待确认、又已在账单里的重复记录。
     */
    suspend fun confirmPending(
        id: Long,
        amountText: String,
        type: TransactionType,
        merchant: String,
        category: Category? = null,
        learn: Boolean = false,
    ): Boolean {
        val amount = parseAmount(amountText)
        val learning = learningEnabled()
        var created = false
        write {
            val pending = pendingDao.findById(id) ?: return@write
            val chosen = category
            val merchantName = merchant.trim().ifEmpty { null }
            val suggestion = if (chosen == null) {
                suggest(
                    amount = amount,
                    occurredAt = pending.occurredAt,
                    merchant = merchantName,
                    direction = type,
                    subject = AutoCategoryRuleMatcher.Subject(
                        source = pending.sourcePackage,
                        merchant = merchantName,
                        text = pending.rawNotificationText,
                        direction = type,
                    ),
                    lowerLayers = type == TransactionType.EXPENSE,
                )
            } else {
                null
            }
            val row = TransactionEntity(
                amount = amount,
                transactionType = type,
                merchant = merchantName,
                // 用户在确认对话框里填的交易对象同样是明确选择，之后不许被自动识别改写；
                // 留空则保持可补全——待确认的转账常常正是要靠增强识别补出对方。
                merchantEditedByUser = merchantName != null,
                occurredAt = pending.occurredAt,
                sourcePackage = pending.sourcePackage,
                sourceNotificationKey = pending.sourceNotificationKey,
                sourceNotificationId = pending.sourceNotificationId,
                rawNotificationText = pending.rawNotificationText,
                category = chosen ?: suggestion?.category,
                userConfirmed = chosen != null,
                categoryOrigin = when {
                    chosen != null -> "USER"
                    else -> suggestion?.origin ?: "NONE"
                },
                // 沿用待确认那一行的指纹：同一条通知不该在转正之后再被记第二遍。
                fingerprint = pending.fingerprint,
                createdAt = System.currentTimeMillis(),
            )
            val inserted = dao.insert(row)
            if (inserted == IGNORED) {
                // 账单里已经有同指纹的记录（例如先前手动补录过），待确认这条就该消失。
                pendingDao.delete(id)
                created = false
                return@write
            }
            if (chosen != null) {
                // 用户亲手选的分类就是一条习惯证据；金额规则仍需显式勾选——同金额同时段
                // 完全可能是两件不相干的事，不该被顺手学成一条规则。
                if (learning) recordEvidence(inserted, row.merchant, type, chosen, CategoryLearningSource.USER_CONFIRM)
                if (learn) learnRule(row, chosen)
            }
            pendingDao.delete(id)
            created = true
        }
        if (created && type == TransactionType.EXPENSE) {
            onExpenseSaved(SaveContext.CONFIRMED_PENDING, amount)
        }
        return created
    }

    /** 忽略一条待确认。删除即结束——「忽略过什么」的痕迹留在调试日志里，不堆在这张表里。 */
    suspend fun ignorePending(id: Long) = pendingDao.delete(id)

    /**
     * 同来源、同金额、同方向、交易时间足够接近且唯一的正式账单。
     *
     * **只读**。「重新识别」确认入账前用它挡重复：老待确认对应的钱可能已经以别的身份
     * （导入、手动补录、另一条通知）进过账单——指纹对不上，`confirmPending` 里的
     * 指纹唯一索引拦不住这次重复。
     *
     * 五分钟只能用来找候选，不能证明身份。这里使用页面关联的一分钟窗口并要求唯一，
     * 避免两笔相邻同额转账互相拦截；方向不同也一定是另一笔。
     */
    suspend fun findBookedTwin(
        sourcePackage: String,
        amount: BigDecimal,
        occurredAt: Long,
        transactionType: TransactionType,
        windowMillis: Long = com.autoledger.capture.PaymentPageCorrelator.IDENTITY_WINDOW_MILLIS,
    ): TransactionEntity? = candidatesInWindow(sourcePackage, occurredAt - windowMillis, occurredAt + windowMillis)
        .filter { it.amount.compareTo(amount) == 0 && it.transactionType == transactionType }
        .singleOrNull()

    /**
     * 「重新识别」的确认入账：先查同源同额同时间窗的正式账单，已有就**不入账**。
     *
     * 与 [confirmPending] 的区别只有前面这道检查，确认语义完全一致（仍然转正并删掉待确认，
     * 仍然由指纹唯一索引兜底），所以旧调用方的行为不受影响。**指纹相同的一律不拦**——
     * 那是同一条通知本身，交给既有路径收尾即可。
     *
     * 检查放在事务外、[confirmPending] 之前：这里是「用户按了确认」与「真的写入」之间
     * 唯一能给出解释的地方——写进去再发现重复，用户只会看到待确认凭空消失。
     */
    suspend fun confirmPendingIfNew(
        id: Long,
        amountText: String,
        type: TransactionType,
        merchant: String,
        category: Category? = null,
        learn: Boolean = false,
    ): PendingConfirmOutcome {
        // 金额先校验：非法输入不该触发任何一次查询，更不该动数据。
        val amount = parseAmount(amountText)
        val pending = pendingDao.findById(id) ?: return PendingConfirmOutcome.NOT_FOUND
        val twin = findBookedTwin(pending.sourcePackage, amount, pending.occurredAt, type)
        // 同指纹 = 同一条通知已经记过了：那种情况交给 [confirmPending] 的唯一索引处理，
        // 它会顺手清掉这条多余的待确认。**只有身份对不上的孪生账单才需要拦下来**
        // ——那可能是另一笔交易，替用户删掉待确认就是替他做决定。
        if (twin != null && twin.fingerprint != pending.fingerprint) {
            return PendingConfirmOutcome.ALREADY_IN_LEDGER
        }
        // 指纹相同的通知级重复在这里同样落回「已在账单中，未重复入账」：
        // 没写新账，待确认也清掉了。
        return if (confirmPending(id, amountText, type, merchant, category, learn)) {
            PendingConfirmOutcome.BOOKED
        } else {
            PendingConfirmOutcome.ALREADY_IN_LEDGER
        }
    }

    /**
     * 支付详情页读到一笔交易，但**窗口里没有对应账单**时，按页面证据生成一条待确认补记。
     *
     * 为什么要补记：页面是唯一在场的证据，而通知可能晚到、可能被聚合吞掉、也可能永远不会来。
     * 由用户确认后才入账——**页面证据不自动变成账单**（自动记账不能拿 UI 文本当事实）。
     *
     * 幂等：`notificationKey` 由**页身份**构成（见 [PageIdentity]），所以同一页面反复打开
     * 只会留一条（[hasPageBackedPending] 先查，指纹唯一索引再兜一层）。
     *
     * @param occurredAt 这笔补记的**临时交易时间**。
     *   - 页面标注了交易时间 → 用它（历史详情页走的也是这一条）；
     *   - 页面没标注、但属于**刚刚发生的实时付款流程** → 用这次流程的观察时间
     *     （由调用方通过 `identity = PageIdentity.LiveFlow` 声明，见 `AlipayPaymentFlowTracker`）。
     *   - **null 表示没有依据**（页面没标注、也没有对应的实时流程）→ 直接返回 false，
     *     调用方据此不补记。绝不用「打开页面的时间」凑数：那会把历史页记成今天的支出。
     * @param identity 页身份。默认按「有单号用单号，否则金额 + 交易时间」推导；
     *   实时付款流程传 [PageIdentity.LiveFlow]，用**稳定的流程 id** 取代会变的观察时间。
     */
    suspend fun savePendingFromPage(
        payment: com.autoledger.capture.PaymentPageEvidence,
        sourcePackage: String,
        occurredAt: Long?,
        identity: PageIdentity? = null,
    ): Boolean {
        val at = occurredAt ?: return false
        val pageIdentity = identity ?: PageIdentity.of(payment, at)
        val body = payment.rawText.take(RAW_TEXT_LIMIT)
        val review = ParseResult.NeedsReview(
            parserId = PAGE_PARSER_ID,
            parserVersion = PAGE_PARSER_VERSION,
            // 说明里带上**来源与「来自详情页」**：用户在待确认列表里要能一眼看出
            // 这条不是通知来的，而是打开某一页时读到的——两者的可信程度不一样。
            reason = pagePendingReason(sourcePackage, pageIdentity),
            code = PAGE_PENDING_CODE,
            amount = payment.amount,
            transactionType = payment.transactionType,
            merchant = payment.merchant,
            occurredAt = at,
            confidence = com.autoledger.notification.ParseConfidence.MEDIUM,
        )
        val notification = NormalizedNotification(
            source = com.autoledger.data.model.NotificationData(
                packageName = sourcePackage,
                notificationKey = pageIdentity.key(sourcePackage),
                notificationId = 0,
                postTime = at,
                flags = 0,
                group = null,
                groupKey = null,
                channelId = "accessibility",
                title = null,
                text = body,
                subText = null,
                bigText = null,
                summaryText = null,
                infoText = null,
                template = null,
                textLines = emptyList(),
                extras = emptyMap(),
            ),
            title = null,
            body = body,
            rawBody = body,
            aggregatedCount = null,
        )
        if (pendingDao.findByKey(pageIdentity.key(sourcePackage)) != null) return false
        return savePending(review, notification)
    }

    /**
     * 有没有一条**同身份**的页面补记。
     *
     * 身份 = 页身份键，不是「同额的任意补记」——两笔同额交易不该共享一条补记。
     */
    suspend fun hasPageBackedPending(
        sourcePackage: String,
        amount: java.math.BigDecimal,
        occurredAt: Long,
        identity: PageIdentity,
    ): Boolean = pendingDao.findByKey(identity.key(sourcePackage)) != null

    suspend fun fillPagePendingMerchant(sourcePackage: String, identity: PageIdentity, merchant: String): Boolean {
        val value = merchant.trim().takeIf { it.isNotEmpty() } ?: return false
        val row = pendingDao.findByKey(identity.key(sourcePackage)) ?: return false
        return pendingDao.fillMerchantIfEmpty(row.id, value) > 0
    }


    /** 页面补记给用户看的说明。实时流程补记要写清**时间是怎么来的**。 */
    private fun pagePendingReason(sourcePackage: String, identity: PageIdentity): String {
        val from = "来自${SourceName.of(sourcePackage)}详情页：读到一笔已完成交易，"
        return when (identity) {
            is PageIdentity.LiveFlow ->
                from + "但同来源的时间窗口里没有对应账单；" +
                    "页面没有标注交易时间，时间取自刚刚这次付款流程的观察时刻；确认后才入账"
            is PageIdentity.Page ->
                from + "但同来源的时间窗口里没有对应账单；确认后才入账"
        }
    }

    companion object {
        /** 手动记账在来源包名字段里的取值。它不是一个真正的包名，只用于区分来源。 */
        /** 页面补记的解析器标识：它不是通知解析器的产物，必须能与通知侧分开统计。 */
        const val PAGE_PARSER_ID = "accessibility"

        /**
         * 页面补记的解析器版本。
         *
         * v3：实时付款流程补记（完成页没有交易时间时用这次流程的观察时间）与
         * 「按流程 id 去重」的页身份。旧记录写的是 v2，`PendingRecheck` 会把两者并排显示，
         * 便于判断某条记录是哪套规则生成的。
         */
        const val PAGE_PARSER_VERSION = 3
        const val PAGE_PENDING_CODE = "PAGE_EVIDENCE"

        /** 页面原文入库存储上限：长页面不该把一张待确认撑成几百 KB。 */
        const val RAW_TEXT_LIMIT = 600

        /** 手动记账在来源包名字段里的取值。它不是一个真正的包名，只用于区分来源。 */
        const val MANUAL_SOURCE = "manual"

        fun parseAmount(text: String): java.math.BigDecimal {
            require(Regex("[0-9]+(?:\\.[0-9]{1,2})?").matches(text.trim())) { "请输入正数金额，最多两位小数" }
            val amount = text.trim().toBigDecimal().setScale(2)
            require(amount.signum() > 0) { "金额必须大于 0" }
            return amount
        }
        /** Room 在 onConflict = IGNORE 且发生冲突时的返回值。 */
        const val IGNORED = -1L
    }
    /**
     * 增强识别为待确认补全金额（例如通知里没有金额的微信转账，用户打开详情页后读到 0.01）。
     *
     * **只补字段，不改状态**：补全后仍然待确认，由用户一键确认——无障碍读到的值
     * 第一版不自动入账（PROJECT_CONTEXT 的诚实性原则）。
     */
    suspend fun fillPendingAmount(id: Long, amount: BigDecimal): Boolean {
        var filled = false
        write {
            val pending = pendingDao.findById(id) ?: return@write
            pendingDao.updateAmount(
                id = id,
                amount = amount,
                reason = pending.reason + "；增强识别已补全金额，请核对后确认",
            )
            filled = true
        }
        return filled
    }

    /**
     * 转账通知已证明“已被接收”，完成态详情页又唯一补出金额时，合并两份证据直接入账。
     * 页面单独出现仍只生成待确认；转正与删除待确认在同一事务里完成。
     */
    suspend fun completeTransferPendingFromPage(
        id: Long,
        amount: BigDecimal,
        counterparty: String?,
        occurredAt: Long?,
    ): SaveOutcome? {
        var outcome: SaveOutcome? = null
        write {
            val pending = pendingDao.findById(id) ?: return@write
            if (pending.transactionType != TransactionType.TRANSFER || pending.amount != null) return@write
            val merchant = counterparty?.trim()?.takeIf { it.isNotEmpty() } ?: pending.merchant
            val row = TransactionEntity(
                amount = amount,
                transactionType = TransactionType.TRANSFER,
                merchant = merchant,
                merchantEditedByUser = false,
                occurredAt = occurredAt ?: pending.occurredAt,
                sourcePackage = pending.sourcePackage,
                sourceNotificationKey = pending.sourceNotificationKey,
                sourceNotificationId = pending.sourceNotificationId,
                rawNotificationText = pending.rawNotificationText,
                category = null,
                userConfirmed = false,
                categoryOrigin = "NONE",
                fingerprint = pending.fingerprint,
                createdAt = System.currentTimeMillis(),
            )
            val inserted = dao.insert(row)
            pendingDao.delete(id)
            outcome = if (inserted == IGNORED) SaveOutcome.DUPLICATE else SaveOutcome.SAVED
        }
        return outcome
    }

    suspend fun clearPending() = pendingDao.clearAll()

    /**
     * 用户指定分类：只确认本笔；习惯证据自动记录，金额规则仍需显式勾选。
     *
     * 「学不学」的开关在进入事务前读一次，避免在事务里挂起等待设置存储。
     */
    suspend fun setCategory(
        id: Long,
        category: Category,
        learn: Boolean = false,
        /**
         * 自定义分类 id。非 null 时 [category] 只是兜底的「其他」，真正的分类由它决定。
         * 此时**既不写学习证据、也不建金额规则**：证据表存的是内置枚举，
         * 记下来只会把这笔算进「其他」的习惯；金额规则的目标同样只能是内置分类。
         */
        customCategoryId: Long? = null,
    ) {
        val learning = learningEnabled()
        write {
            val row = dao.findById(id) ?: return@write
            dao.updateCategoryWithCustom(id, category, customCategoryId, userConfirmed = true)
            if (learning && customCategoryId == null) {
                recordEvidence(id, row.merchant, row.transactionType, category, CategoryLearningSource.USER_EDIT)
            } else if (customCategoryId != null) {
                // 自定义分类不进入只支持内置 Category 的学习表。若这笔账之前选过内置分类，
                // 必须同时删掉旧证据，否则改成自定义分类后仍会暗中训练旧分类。
                learningDao?.delete(id)
            }
            if (learn && customCategoryId == null) learnRule(row, category)
        }
    }

    /**
     * 确认当前推测。
     *
     * 确认同样是用户的明确表态——他看了系统的建议并认可，所以也算一条习惯证据。
     * 但注意：**未确认的自动分类不写证据**，否则系统一次误判会变成自己的学习材料。
     */
    suspend fun confirmCategory(id: Long, learn: Boolean = false) {
        val learning = learningEnabled()
        write {
            val row = dao.findById(id) ?: return@write
            val category = row.category ?: return@write
            dao.updateCategory(id, category, userConfirmed = true)
            // 确认「其他」这个兜底值不等于认可任何自定义分类，跨不过去就别写证据。
            if (learning && row.customCategoryId == null) {
                recordEvidence(id, row.merchant, row.transactionType, category, CategoryLearningSource.USER_CONFIRM)
            }
            if (learn && row.customCategoryId == null) learnRule(row, category)
        }
    }

    /**
     * 分类建议的统一入口：把已学习的用户习惯与自动归类规则读出来，再交给分类器。
     *
     * 学习偏好一次全表聚合（SQL GROUP BY）后建成 Map，而不是每笔交易发一次 SELECT——
     * 与 [ruleDao.all] 同一个取舍。证据表的行数随「用户确认过多少笔账」增长，
     * 因此聚合必须发生在 SQLite 里，不能把整表拉进内存。
     */
    private suspend fun suggest(
        amount: BigDecimal,
        occurredAt: Long,
        merchant: String?,
        direction: TransactionType,
        subject: AutoCategoryRuleMatcher.Subject?,
        lowerLayers: Boolean,
    ): TransactionClassifier.Suggestion? {
        val learning = if (learningEnabled()) learningDao?.counts().orEmpty() else emptyList()
        return TransactionClassifier.suggest(
            amount = amount,
            occurredAt = occurredAt,
            rules = ruleDao.all(),
            merchant = merchant,
            autoRules = autoRuleDao?.all().orEmpty(),
            subject = subject,
            lowerLayers = lowerLayers,
            direction = direction,
            learnedPreferences = MerchantCategoryPreference.index(MerchantCategoryPreference.from(learning)),
        )
    }

    /**
     * 记下「用户把这笔账的这个交易对方分成了这个分类」。
     *
     * **一笔账最多一条证据**：`transactionId` 上有唯一索引，重复编辑走 UPDATE，
     * 所以用户把同一笔账改十次只会留下最后一次的选择，不会攒出十条「习惯」。
     *
     * 只影响之后的交易，不回溯历史：新结论让老账集体改分类不是学习，是篡改。
     * 没有商户键就什么都不做——微信支付通知的标题是「微信支付」，那是渠道不是商户，
     * [MerchantNormalizer] 会把它归一成 null，于是这类通知学不到东西（本来也没有可学的对象）。
     */
    private suspend fun recordEvidence(
        transactionId: Long,
        merchant: String?,
        direction: TransactionType,
        category: Category,
        source: String,
    ) {
        val dao = learningDao ?: return
        val key = MerchantNormalizer.normalize(merchant) ?: return
        val now = System.currentTimeMillis()
        if (dao.update(transactionId, key, direction, category, source, now) == 0) {
            dao.insert(
                CategoryLearningEventEntity(
                    transactionId = transactionId,
                    merchantNormalized = key,
                    direction = direction,
                    category = category,
                    evidenceSource = source,
                    createdAt = now,
                    updatedAt = now,
                ),
            )
        }
    }

    /** 增强识别关联用：取同来源、时间窗内的账单候选。 */
    suspend fun candidatesInWindow(source: String, from: Long, to: Long): List<TransactionEntity> =
        dao.listBySourceInRange(source, from, to)

    /**
     * 无障碍读到商户后补到既有账单上。
     *
     * **只补空**：`merchant` 已经有值就什么都不做——用户手填的、或导入带来的商户
     * 都比从界面上读来的可靠，覆盖它等于用弱证据推翻强证据。
     * **被用户改过或清空过商户的账也不补**（[TransactionEntity.merchantEditedByUser]）：
     * 清空是一种明确动作，从界面上读到一个名字再填回去就是无视它。
     * 也不动金额、类型与分类：这一层只负责补一个缺失字段。
     *
     * @return 真的写入了才返回 true，便于调用方记诊断。
     */
    /** 订单名称只补已有账单，不创建交易或待确认；下单时间不是付款时间。 */
    suspend fun enrichMerchantFromOrder(sourcePackage: String, order: com.autoledger.capture.OrderMerchantEvidence): Boolean {
        val candidates = candidatesInWindow(sourcePackage, order.orderedAt, order.orderedAt + com.autoledger.capture.OrderMerchantEvidence.WINDOW_MILLIS + 1)
        val row = order.matchingBill(candidates) ?: return false
        return fillMerchant(row.id, order.merchant)
    }

    suspend fun fillMerchant(id: Long, merchant: String): Boolean {
        val value = merchant.trim()
        if (value.isEmpty()) return false

        var filled = false
        var needsReclassify: TransactionEntity? = null
        write {
            val row = dao.findById(id) ?: return@write
            if (!row.merchant.isNullOrBlank() || row.merchantEditedByUser) return@write
            // 这一列原样带过去：补商户不是用户的动作，绝不能顺手把它清成 0。
            dao.updateDetails(id, row.amount, value, row.merchantEditedByUser)
            filled = true
            // 商户是从结果页新读到的信息，可能让这笔账第一次具备可分类依据。
            if (row.category == null) needsReclassify = row.copy(merchant = value)
        }
        // 重跑分类放在事务**之外**：suggest() 自己要读若干张表，套在同一个事务里只会
        // 让持锁时间变长；而这一步失败也不该把已经写好的商户回滚掉。
        needsReclassify?.let { reclassifyAfterEnrichment(it) }
        return filled
    }

    /**
     * 补到商户之后，对**仍然未分类**的账单重跑一次分类。
     *
     * 不这么做的话，补全的商户只能看不能用：分类是在入账那一刻算的，那时商户还是 null，
     * 于是「遇见小面」永远停在未分类——案例 2 要的正是它变成餐饮。
     *
     * 三条边界：
     * - **只处理未分类的账**，用户已经定过的分类一律不动；
     * - 结果记为**推测**（`userConfirmed = false`），与通知入账时给出的建议同等强度；
     * - **不写学习证据**——系统自己的推断不能反过来训练自己。
     */
    private suspend fun reclassifyAfterEnrichment(row: TransactionEntity) {
        val suggestion = suggest(
            amount = row.amount,
            occurredAt = row.occurredAt,
            merchant = row.merchant,
            direction = row.transactionType,
            subject = null,
            lowerLayers = row.transactionType == TransactionType.EXPENSE,
        ) ?: return
        write {
            // 再读一次：这中间用户可能已经手动分类了，那就不该被覆盖。
            val current = dao.findById(row.id) ?: return@write
            if (current.category != null) return@write
            dao.suggestCategory(row.id, suggestion.category, suggestion.origin)
        }
    }

    /** 清空分类。不写规则——撤销不是一条「以后都这样」的指引。 */
    /** 清空分类：内置与自定义两列一起清，否则会留下「别的没了但还挂着个自定义 id」的脏状态。 */
    suspend fun clearCategory(id: Long) = write {
        dao.updateCategoryWithCustom(id, null, null, userConfirmed = false)
        // 清空分类表示用户撤销了这笔账的分类判断；旧证据继续参与学习会违背这个动作。
        learningDao?.delete(id)
    }

    private suspend fun learnRule(row: TransactionEntity, category: Category) {
        ruleDao.upsert(
            CategoryRuleEntity(
                amountText = row.amount.setScale(2).toPlainString(),
                timeBucket = TimeBucket.of(row.occurredAt),
                category = category,
                createdAt = System.currentTimeMillis(),
            )
        )
    }
}
