package com.autoledger.data.model

/**
 * 自定义分类的图标与配色 key。
 *
 * **只接受这些稳定字符串**，不允许用户输入任意 icon 文本或颜色值——
 * glyph / tint 最终要落到 `when(key)` 上，未知 key 只能兜底到默认，
 * 与其让它显示成空白方块，不如根本不让它产生。以后要加新图标只需在这里追加。
 */
object CustomCategoryThemes {

    /** 图标 key → 分类首字。顺序即选择器里的展示顺序。 */
    val ICONS: LinkedHashMap<String, String> = linkedMapOf(
        "tag" to "标",
        "drink" to "饮",
        "coffee" to "咖",
        "bag" to "袋",
        "game" to "玩",
        "trip" to "游",
        "pet" to "宠",
        "gift" to "礼",
        "book" to "书",
        "health" to "健",
        "home" to "宅",
        "bus" to "车",
        "phone" to "机",
        "other" to "·",
    )

    /**
     * 配色 key。具体颜色在 `ui/common` 里按 key 取——数据层只存 key，
     * 不存 Compose [androidx.compose.ui.graphics.Color]，否则数据层就被 UI 类型绑住了。
     */
    val TINTS: LinkedHashMap<String, String> = linkedMapOf(
        "amber" to "#ED9A4A",
        "teal" to "#5F9F86",
        "rose" to "#E88A91",
        "violet" to "#9078C9",
        "cyan" to "#54A7A4",
        "red" to "#E47779",
        "blue" to "#7294C7",
        "brown" to "#BF8D67",
        "sky" to "#5F9BC4",
        "indigo" to "#6687A7",
        "slate" to "#8E9B94",
        "plum" to "#9B91A9",
    )

    const val DEFAULT_ICON = "tag"
    const val DEFAULT_TINT = "slate"

    /** 图标选择器的顺序，用于 UI 线性铺开，避免每次读取顺序不一致。 */
    val iconKeys: List<String> get() = ICONS.keys.toList()
    val tintKeys: List<String> get() = TINTS.keys.toList()

    /** 收到不明 key（老版本写的、或手改过库）时退回默认，而不是让图标变空白。 */
    fun glyphOf(key: String): String = ICONS[key] ?: ICONS.getValue(DEFAULT_ICON)
    fun colorOf(key: String): String = TINTS[key] ?: TINTS.getValue(DEFAULT_TINT)
}
