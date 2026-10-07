package com.autoledger.data.model

import com.autoledger.data.local.CustomCategoryEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 自定义分类与内置分类并存的分组模型。这里只测纯逻辑，Room 行为由 instrumentation 覆盖。 */
class CategoryOptionTest {

    private fun custom(
        id: Long, name: String, iconKey: String = "tag", tintKey: String = "slate",
        sortOrder: Int = 0, createdAt: Long = 1,
    ) = CustomCategoryEntity(id, name, iconKey, tintKey, sortOrder, true, createdAt, createdAt)

    @Test
    fun builtInAndCustomProduceDistinctKeys() {
        val food = CategoryOption.BuiltIn(Category.FOOD)
        val sameNameCustom = CategoryOption.Custom(1, "餐饮", "tag", "slate")

        assertEquals("builtin:FOOD", food.key)
        assertEquals("custom:1", sameNameCustom.key)
        // 名字一模一样也必须分成两组，否则统计会把它们并成一行。
        assertNotEquals(food.key, sameNameCustom.key)
    }

    @Test
    fun equalCustomIdsGroupTogetherAndDifferentIdsDoNot() {
        val a1 = CategoryOption.of(custom(7, "奶茶"))
        val a2 = CategoryOption.of(custom(7, "奶茶"))
        val b = CategoryOption.of(custom(8, "咖啡"))

        assertEquals(a1, a2)
        assertNotEquals(a1, b)
    }

    @Test
    fun builtInOnlyHasBuiltInField() {
        val option = CategoryOption.of(Category.TRANSPORT)!!
        assertEquals("交通", option.name)
        assertEquals(Category.TRANSPORT, option.builtIn)
        assertNull(option.customId)
        assertEquals("TRANSPORT", option.iconKey)
    }

    @Test
    fun customOnlyHasCustomIdField() {
        val option = CategoryOption.of(custom(42, "宠物", iconKey = "pet", tintKey = "violet"))
        assertEquals("宠物", option.name)
        assertEquals(42L, option.customId)
        assertNull(option.builtIn)
        assertEquals("pet", option.iconKey)
        assertEquals("violet", option.tintKey)
    }

    @Test
    fun optionListKeepsBuiltInsFirstThenSortsCustomsByOrder() {
        val customs = listOf(
            custom(id = 9, name = "乙", sortOrder = 2, createdAt = 5),
            custom(id = 3, name = "甲", sortOrder = 1, createdAt = 9),
            custom(id = 7, name = "丙", sortOrder = 1, createdAt = 1),
        )
        val options = CategoryOption.all(Category.entries, customs)

        assertEquals(Category.entries.size + 3, options.size)
        assertEquals(Category.FOOD, options.first().builtIn)
        assertEquals(Category.OTHER, options[Category.entries.lastIndex].builtIn)
        // sortOrder 优先，相同则按创建时间（甲 createdAt=9 晚于 丙=1），再按 id，保证顺序稳定不抖动。
        assertEquals(listOf("丙", "甲", "乙"), options.drop(Category.entries.size).map { it.name })
    }

    @Test
    fun unknownThemeKeysFallBackToDefaultsInsteadOfBlanking() {
        // 老版本写的 key、或者有人手改过库，都不能让图标变成空白方块。
        assertEquals(CustomCategoryThemes.ICONS.getValue(CustomCategoryThemes.DEFAULT_ICON),
            CustomCategoryThemes.glyphOf("no-such-icon"))
        assertEquals(CustomCategoryThemes.TINTS.getValue(CustomCategoryThemes.DEFAULT_TINT),
            CustomCategoryThemes.colorOf("no-such-tint"))
        assertEquals(CustomCategoryThemes.glyphOf("coffee"), CustomCategoryThemes.glyphOf("coffee"))
    }

    @Test
    fun themeKeysAreUniqueAndPresent() {
        assertEquals(CustomCategoryThemes.iconKeys.size, CustomCategoryThemes.iconKeys.toSet().size)
        assertEquals(CustomCategoryThemes.tintKeys.size, CustomCategoryThemes.tintKeys.toSet().size)
        assertTrue(CustomCategoryThemes.iconKeys.all { CustomCategoryThemes.ICONS.containsKey(it) })
        assertTrue(CustomCategoryThemes.tintKeys.all { CustomCategoryThemes.TINTS.containsKey(it) })
        assertTrue(CustomCategoryThemes.ICONS.values.all { it.length == 1 })
        assertTrue(CustomCategoryThemes.TINTS.values.all { it.matches(Regex("#[0-9A-Fa-f]{6}")) })
    }
}
