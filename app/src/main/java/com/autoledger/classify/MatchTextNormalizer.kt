package com.autoledger.classify

/**
 * 匹配前的字符串归一化。**规则侧与交易侧都走这一个函数**，否则两边口径不一致，
 * 规则看起来写对了却永远命中不了。
 *
 * 只做三件事，且都不改变中文本身：
 *
 * 1. 全角 ASCII（`Ａ` `１` `（`）→ 半角；
 * 2. **去掉全部空白**（含全角空格、换行、缩进）；
 * 3. 英文转小写（`Starbucks` / `STARBUCKS` 要能对上）。
 *
 * 第 2 条是「多余空格不该让规则失效」的直接实现：通知文本里的缩进、对齐用空格、
 * 前后留白都是排版，不是内容。`  暨南大学  `、`暨南   大学` 与 `暨南大学` 归一化后同一个键。
 *
 * **不做**繁简转换、不做同音归并、不删中文标点——那需要词库，猜错了会把两个不同的
 * 条件合成一个，比漏匹配更难发现。
 *
 * 所以 `瑞幸咖啡` 与 `瑞幸咖啡（望京店）` **不**一致：多出来的店名是真实差异，不该被抹掉。
 */
object MatchTextNormalizer {

    fun normalize(raw: String?): String {
        if (raw.isNullOrEmpty()) return ""
        val folded = buildString(raw.length) {
            for (ch in raw) {
                append(
                    when (ch) {
                        in FULLWIDTH_START..FULLWIDTH_END -> (ch.code - FULLWIDTH_START.code + 0x21).toChar()
                        else -> ch
                    },
                )
            }
        }
        // 过滤而不是替换成空格：`A  B` 与 `AB` 要落进同一个键。
        return folded.filterNot { it.isWhitespace() }.lowercase()
    }

    /** 全角 ASCII 起止：U+FF01…U+FF5E 与 U+0021…U+007E 一一对应。 */
    private const val FULLWIDTH_START = '！'
    private const val FULLWIDTH_END = '～'
}

