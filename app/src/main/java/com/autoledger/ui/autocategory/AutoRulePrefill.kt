package com.autoledger.ui.autocategory

import android.net.Uri
import com.autoledger.data.model.Category
import com.autoledger.data.model.MatchField
import com.autoledger.data.model.RuleDirection

/**
 * 「要不要以后自动归类类似交易？」这个提示的产出。
 *
 * 它**不是**已经创建好的规则：提示只负责把用户刚刚做出的选择打包，由用户点「创建规则」
 * 进入编辑页确认后才落库。未经确认绝不自动建规则——一条错规则会把之后所有同源交易
 * 都带偏，代价远大于用户多点一次。
 */
data class AutoRulePrefill(
    val field: MatchField,
    val value: String,
    val category: Category,
    val direction: RuleDirection,
)

/**
 * 预填 → 编辑页路由。
 *
 * 用查询参数而不是塞进返回值里传：提示出现在明细页，编辑页在另一个导航入口，
 * 两者之间没有共享的 ViewModel 作用域。[Uri.encode] 是必须的——关键词可能含 `&`、`=`、空格。
 */
fun AutoRulePrefill.toEditRoute(): String = buildString {
    append(AUTO_CATEGORY_EDIT_ROUTE)
    append("?id=0")
    append("&field=").append(field.name)
    append("&value=").append(Uri.encode(value))
    append("&category=").append(category.name)
    append("&direction=").append(direction.name)
}

/** 编辑页路由模板，[com.autoledger.ui.navigation.Routes] 与这里必须保持一致。 */
const val AUTO_CATEGORY_EDIT_ROUTE = "auto_category/edit"
