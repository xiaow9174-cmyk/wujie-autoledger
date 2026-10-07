package com.autoledger.util

import java.math.BigDecimal
import java.math.RoundingMode

/**
 * 从自由文本里找出金额候选，并按上下文给分。
 *
 * 一个页面 / 一条通知里往往有好几个数字（时间、日期、单号、尾号、余额、真正金额），
 * **取第一个数字当金额是必然出错的**。所以这里分成两步：
 *
 * 1. [candidates] 只负责「哪些是金额形态的数字」——`¥88.00`、`88.00元`、`1,299.00元`；
 * 2. [scan] 负责「哪一个是这笔交易的金额」——按上下文关键词打分，分不出高下就明说分不出。
 *
 * 判不出时返回 [Scan.Ambiguous] 而不是「取分数最高的那个」：多个金额平分秋色说明这条信息
 * 本身不足以定位金额，猜一个的代价（错账）远大于让用户选一次的代价。
 *
 * **不处理 `$` / `＄`**：把美元当成人民币是金额错了，比识别不出来更糟。
 */
object MoneyParser {

    /** Strict single CSV cell; preserves sign without changing notification parsing. */
    fun parseImportAmount(text: String): BigDecimal? {
        val match = Regex("""^([+-]?)\s*[¥￥]?\s*([0-9][0-9,]*(?:\.[0-9]{1,2})?)\s*元?$""").matchEntire(text.trim()) ?: return null
        val number = match.groupValues[2]
        if (number.length > 24 || (',' in number && !GROUPING.matches(number))) return null
        return (match.groupValues[1] + number.replace(",", "")).toBigDecimalOrNull()?.setScale(2)
    }

    /** 一个金额候选。[score] 越高越像「这笔交易的金额」，见 [score]。 */
    data class Candidate(
        val amount: BigDecimal,
        /** 匹配到的原文片段，用于诊断与调试日志。 */
        val matchedText: String,
        val start: Int,
        val end: Int,
        val score: Int,
        /** 命中的上下文关键词，仅用于解释为什么给了这个分数。 */
        val markers: List<String>,
    )

    sealed interface Scan {
        /** 唯一可信的金额。 */
        data class Unique(val candidate: Candidate) : Scan

        /** 有多个金额但分不出高下——调用方必须交给人判断，不许自己挑一个。 */
        data class Ambiguous(val candidates: List<Candidate>) : Scan

        /** 一个金额形态的数字都没有。 */
        data object None : Scan
    }

    /** 分数低于这个值的候选不算金额——没有货币标记也没有交易动词的数字不是钱。 */
    const val MIN_SCORE = 40

    /** 前两名分差在这个范围内就认为分不出高下。 */
    const val AMBIGUITY_MARGIN = 15

    /**
     * 上下文窗口。
     *
     * 前窗刻意短（12 字符）：太长会让**前面那笔交易**的动词算到后面这个数头上，
     * 两个金额因此拿到同样的分数，本来能判定的反而变成「分不出来」。
     * `付款成功`、`消费人民币`、`实付金额` 这类短语都在 12 字符内。
     */
    private const val BEFORE_WINDOW = 12
    private const val AFTER_WINDOW = 8

    /** 货币前缀：`¥` / `￥` + 数字。允许 0–2 位小数（`88元` 与 `¥88` 都要能收）。 */
    private val CURRENCY = Regex("""(?:¥|￥)\s*([\d][\d,]*(?:\.\d{1,2})?)(?![\d.,])""")

    /** 人民币后缀：数字 + `元`。前置断言防止从 `1234.5678` 这种长数字里截出子串。 */
    private val YUAN = Regex("""(?<![\d.,])([\d][\d,]*(?:\.\d{1,2})?)\s*元(?![\d.,])""")

    /** 千分位只接受标准分组；`12,34.56` 这种写法要么是别的东西，要么是坏数据，不认。 */
    private val GROUPING = Regex("""\d{1,3}(,\d{3})+(\.\d{1,2})?""")

    /** 强信号：直接说明「这是交易金额」的短语。 */
    private val STRONG = listOf("转账金额", "付款金额", "支付金额", "收款金额", "实付金额", "实付")

    /** 弱信号：交易动词。能说明这是钱，但不保证紧挨着的那个数就是本笔金额。 */
    private val WEAK = listOf(
        "金额", "付款", "支付", "消费", "支出", "扣款", "收款", "入账",
        "到账", "退款", "转账", "交易", "工资", "红包",
    )

    /**
     * 紧贴候选前面出现、说明这个数字**不是**金额的东西。
     *
     * 必须「结尾就停在这里」才排除：`2026年9月25日 消费 ¥35.60` 里日期和金额之间隔着
     * 「消费」，那种情况不能把真实金额一起排除掉。
     */
    private val EXCLUDED_BEFORE = listOf(
        Regex("""\d{1,2}:\d{2}\s*$"""),                                  // 时间
        Regex("""\d{4}年\d{1,2}月\d{1,2}日\s*$"""),                      // 日期
        Regex("""\d{1,2}月\d{1,2}日\s*$"""),                             // 日期
        Regex("""1[3-9]\d{9}\s*$"""),                                    // 手机号
        Regex("""(?:尾号|卡号|账号|订单号|交易单号|流水号|参考号|单号|编号|通知ID|通知id)\s*\d*\s*$"""),
        Regex("""(?:可用余额|余额|剩余|总额)\s*$"""),                     // 余额不是本笔金额
    )

    fun candidates(text: String): List<Candidate> {
        if (text.isBlank()) return emptyList()
        val found = mutableListOf<Candidate>()

        CURRENCY.findAll(text).forEach { m ->
            val number = m.groupValues[1]
            val start = m.range.first
            addCandidate(found, text, number, start, m.range.last + 1, hasCurrency = true, hasYuan = false)
        }
        YUAN.findAll(text).forEach { m ->
            val number = m.groupValues[1]
            val start = m.range.first
            addCandidate(found, text, number, start, m.range.last + 1, hasCurrency = false, hasYuan = true)
        }

        // 同一个金额可能被两种形态各命中一次（`¥1,299.00元`）。按金额去重，保留分高那次。
        return found
            .groupBy { it.amount }
            .map { (_, group) -> group.maxBy { it.score } }
            .sortedWith(compareByDescending<Candidate> { it.score }.thenBy { it.start })
    }

    fun scan(text: String): Scan {
        val ranked = candidates(text).filter { it.score >= MIN_SCORE }
        if (ranked.isEmpty()) return Scan.None
        if (ranked.size == 1) return Scan.Unique(ranked.first())
        val best = ranked[0]
        val runnerUp = ranked[1]
        // 同一个金额已经去重过，这里分差小就意味着两条不同的金额分不出高下。
        return if (best.score - runnerUp.score <= AMBIGUITY_MARGIN) {
            Scan.Ambiguous(ranked)
        } else {
            Scan.Unique(best)
        }
    }

    /** 只有唯一可信金额时才返回，其余情况一律 null——调用方据此决定「不猜」。 */
    fun uniqueAmount(text: String): BigDecimal? = when (val result = scan(text)) {
        is Scan.Unique -> result.candidate.amount
        else -> null
    }

    private fun addCandidate(
        out: MutableList<Candidate>,
        text: String,
        rawNumber: String,
        start: Int,
        end: Int,
        hasCurrency: Boolean,
        hasYuan: Boolean,
    ) {
        if (rawNumber.contains(',') && !GROUPING.matches(rawNumber)) return

        val before = text.substring((start - BEFORE_WINDOW).coerceAtLeast(0), start)
        val after = text.substring(end, (end + AFTER_WINDOW).coerceAtMost(text.length))
        if (EXCLUDED_BEFORE.any { it.containsMatchIn(before) }) return

        val markers = mutableListOf<String>()
        var score = 0
        STRONG.filter { before.contains(it) || after.contains(it) }.maxByOrNull { it.length }
            ?.let { markers += it; score += 90 }
        WEAK.filter { before.contains(it) || after.contains(it) }.maxByOrNull { it.length }
            ?.let { markers += it; score += 60 }
        when {
            hasCurrency -> { markers += "¥"; score += 70 }
            hasYuan -> { markers += "元"; score += 40 }
        }

        val amount = runCatching { BigDecimal(rawNumber.replace(",", "")).setScale(2, RoundingMode.HALF_UP) }
            .getOrNull() ?: return
        if (amount.signum() <= 0) return
        out += Candidate(amount, text.substring(start, end), start, end, score, markers)
    }
}
