package com.autoledger.ui.navigation

import androidx.compose.foundation.background
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ReceiptLong
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.BarChart
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.navigation.NavController
import androidx.navigation.NavType
import androidx.navigation.navArgument
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.autoledger.ui.autocategory.AUTO_CATEGORY_EDIT_ROUTE
import com.autoledger.ui.autocategory.AutoCategoryRuleEditorScreen
import com.autoledger.ui.autocategory.AutoCategoryRulesScreen
import com.autoledger.ui.autocategory.toEditRoute
import com.autoledger.ui.debug.DebugLogScreen
import com.autoledger.ui.ledger.LedgerScreen
import com.autoledger.ui.ledger.toPrefill
import com.autoledger.ui.manual.AddTransactionScreen
import com.autoledger.ui.pending.PendingScreen
import com.autoledger.ui.report.ReportScreen
import com.autoledger.ui.rules.RulesScreen
import com.autoledger.ui.settings.SettingsScreen
import com.autoledger.ui.stats.StatsScreen
import com.autoledger.ui.theme.LedgerGreen
import com.autoledger.ui.theme.LedgerLine
import com.autoledger.ui.theme.LedgerMuted

object Routes {
    const val LEDGER = "ledger"
    const val REPORT = "report"
    const val ADD_TRANSACTION = "add_transaction"
    const val STATS = "stats"
    const val SETTINGS = "settings"
    const val RULES = "rules"
    const val DEBUG_LOG = "debug_log"
    const val PENDING = "pending"
    const val BUDGET = "budget"
    const val AUTO_CATEGORY = "auto_category"
    const val CATEGORY_LEARNING = "category_learning"
    const val CATEGORY_MANAGE = "category_manage"
    const val DEVELOPER_STATEMENT = "developer_statement"
    const val DEVELOPER_MESSAGE = "developer_message"

    /** 与预填路由共用一个常量，避免两处字符串漂移后「创建规则」跳转静默失败。 */
    const val AUTO_CATEGORY_EDIT = AUTO_CATEGORY_EDIT_ROUTE
}

private data class BottomTab(val route: String, val label: String, val icon: ImageVector)

private val bottomTabs = listOf(
    BottomTab(Routes.LEDGER, "明细", Icons.AutoMirrored.Outlined.ReceiptLong),
    BottomTab(Routes.REPORT, "账单", Icons.Outlined.CalendarMonth),
    BottomTab(Routes.STATS, "统计", Icons.Outlined.BarChart),
    BottomTab(Routes.SETTINGS, "设置", Icons.Outlined.Settings),
)

@Composable
fun AutoLedgerNavHost() {
    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route
    val showBottomBar = currentRoute in bottomTabs.map { it.route } || currentRoute == Routes.ADD_TRANSACTION

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        bottomBar = {
            if (showBottomBar) {
                Column(Modifier.windowInsetsPadding(WindowInsets.navigationBars)) {
                    HorizontalDivider(thickness = 1.dp, color = LedgerLine)
                    Row(
                        modifier = Modifier.fillMaxWidth().height(76.dp).background(MaterialTheme.colorScheme.surface),
                        horizontalArrangement = Arrangement.SpaceEvenly,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        bottomTabs.take(2).forEach { tab ->
                            NavTab(tab, currentRoute) { navigateTab(navController, tab.route) }
                        }
                        Column(
                            modifier = Modifier.weight(1f)
                                .clickable { navController.navigate(Routes.ADD_TRANSACTION) { launchSingleTop = true } },
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(3.dp),
                        ) {
                            Box(
                                modifier = Modifier.size(52.dp)
                                    .clip(CircleShape).background(LedgerGreen),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(Icons.Outlined.Add, contentDescription = "记一笔", tint = androidx.compose.ui.graphics.Color.White, modifier = Modifier.size(26.dp))
                            }
                            Text("记一笔", color = LedgerMuted, style = MaterialTheme.typography.labelMedium)
                        }
                        bottomTabs.drop(2).forEach { tab ->
                            NavTab(tab, currentRoute) { navigateTab(navController, tab.route) }
                        }
                    }
                }
            }
        },
    ) { innerPadding ->
        NavHost(navController = navController, startDestination = Routes.LEDGER, modifier = Modifier.padding(innerPadding)) {
            composable(Routes.LEDGER) {
                LedgerScreen(
                    onOpenPending = { navController.navigate(Routes.PENDING) },
                    onOpenSettings = { navController.navigate(Routes.SETTINGS) { launchSingleTop = true } },
                    onCreateAutoCategoryRule = { offer ->
                        navController.navigate(offer.toPrefill().toEditRoute())
                    },
                )
            }
            composable(Routes.REPORT) { ReportScreen() }
            composable(Routes.STATS) { StatsScreen() }
            composable(Routes.SETTINGS) {
                SettingsScreen(
                    onOpenDebugLog = { navController.navigate(Routes.DEBUG_LOG) },
                    onOpenRules = { navController.navigate(Routes.RULES) },
                    onOpenBudget = { navController.navigate(Routes.BUDGET) },
                    onOpenAutoCategory = { navController.navigate(Routes.AUTO_CATEGORY) },
                    onOpenCategoryLearning = { navController.navigate(Routes.CATEGORY_LEARNING) },
                    onOpenCategoryManage = { navController.navigate(Routes.CATEGORY_MANAGE) },
                    onOpenDeveloperStatement = { navController.navigate(Routes.DEVELOPER_STATEMENT) },
                    onOpenDataBackup = { navController.navigate("data_backup") },
                )
            }
            composable("data_backup") { com.autoledger.ui.backup.DataBackupScreen(onBack = { navController.popBackStack() }, onImport={navController.navigate("import_bill")}) }
            composable("import_bill") { com.autoledger.ui.backup.ImportBillScreen(onBack={navController.popBackStack()}) }
            composable(Routes.CATEGORY_MANAGE) {
                com.autoledger.ui.customcategory.CategoryManagementScreen(onBack = { navController.popBackStack() })
            }
            composable(Routes.CATEGORY_LEARNING) {
                com.autoledger.ui.learning.CategoryLearningScreen(onBack = { navController.popBackStack() })
            }
            composable(Routes.DEVELOPER_STATEMENT) {
                com.autoledger.ui.developer.DeveloperStatementScreen(
                    onBack = { navController.popBackStack() },
                    onOpenMessage = { navController.navigate(Routes.DEVELOPER_MESSAGE) },
                )
            }
            composable(Routes.DEVELOPER_MESSAGE) {
                com.autoledger.ui.developer.DeveloperMessageScreen(onBack = { navController.popBackStack() })
            }
            composable(Routes.ADD_TRANSACTION) { AddTransactionScreen(onBack = { navController.popBackStack() }) }
            composable(Routes.PENDING) { PendingScreen(onBack = { navController.popBackStack() }) }
            composable(Routes.RULES) { RulesScreen(onBack = { navController.popBackStack() }) }
            composable(Routes.DEBUG_LOG) { DebugLogScreen(onBack = { navController.popBackStack() }) }
            composable(Routes.BUDGET) { com.autoledger.ui.budget.BudgetScreen(onBack = { navController.popBackStack() }) }
            composable(Routes.AUTO_CATEGORY) {
                AutoCategoryRulesScreen(
                    onBack = { navController.popBackStack() },
                    onCreate = { navController.navigate("${Routes.AUTO_CATEGORY_EDIT}?id=0") },
                    onEdit = { id -> navController.navigate("${Routes.AUTO_CATEGORY_EDIT}?id=$id") },
                )
            }
            composable(
                route = "${Routes.AUTO_CATEGORY_EDIT}?id={id}&field={field}&value={value}" +
                    "&category={category}&direction={direction}",
                arguments = listOf(
                    navArgument("id") { type = NavType.LongType; defaultValue = 0L },
                    navArgument("field") { type = NavType.StringType; nullable = true; defaultValue = null },
                    navArgument("value") { type = NavType.StringType; nullable = true; defaultValue = null },
                    navArgument("category") { type = NavType.StringType; nullable = true; defaultValue = null },
                    navArgument("direction") { type = NavType.StringType; nullable = true; defaultValue = null },
                ),
            ) { entry ->
                val args = entry.arguments
                AutoCategoryRuleEditorScreen(
                    id = args?.getLong("id") ?: 0L,
                    prefillField = args?.getString("field"),
                    prefillValue = args?.getString("value"),
                    prefillCategory = args?.getString("category"),
                    prefillDirection = args?.getString("direction"),
                    onBack = { navController.popBackStack() },
                    onSaved = { navController.popBackStack() },
                )
            }
        }
    }
}

private fun navigateTab(navController: NavController, route: String) {
    navController.navigate(route) {
        popUpTo(Routes.LEDGER) { saveState = true }
        launchSingleTop = true
        restoreState = true
    }
}

@Composable
private fun RowScope.NavTab(tab: BottomTab, currentRoute: String?, onClick: () -> Unit) {
    val selected = tab.route == currentRoute
    val tint = if (selected) LedgerGreen else LedgerMuted
    Column(
        modifier = Modifier.weight(1f).clickable(onClick = onClick),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        if (tab.route == Routes.SETTINGS) {
            Icon(tab.icon, contentDescription = tab.label, tint = tint, modifier = Modifier.size(20.dp))
        } else {
            Canvas(Modifier.size(20.dp)) {
                val w = size.width
                val h = size.height
                val stroke = 1.35.dp.toPx()
                when (tab.route) {
                    Routes.LEDGER -> {
                        for (index in 0..2) {
                            val y = h * (0.24f + index * 0.27f)
                            drawRect(tint, topLeft = Offset(w * 0.16f, y - h * 0.09f), size = Size(w * 0.7f, h * 0.18f), style = Stroke(stroke))
                            drawLine(tint, Offset(w * 0.32f, y), Offset(w * 0.78f, y), stroke)
                        }
                    }
                    Routes.REPORT -> {
                        drawRect(tint, topLeft = Offset(w * 0.12f, h * 0.12f), size = Size(w * 0.76f, h * 0.76f), style = Stroke(stroke))
                        for (i in 1..2) {
                            val x = w * (0.12f + i * 0.253f)
                            val y = h * (0.12f + i * 0.253f)
                            drawLine(tint, Offset(x, h * 0.12f), Offset(x, h * 0.88f), stroke)
                            drawLine(tint, Offset(w * 0.12f, y), Offset(w * 0.88f, y), stroke)
                        }
                    }
                    Routes.STATS -> {
                        val left = floatArrayOf(0.17f, 0.42f, 0.67f)
                        val top = floatArrayOf(0.50f, 0.30f, 0.15f)
                        for (i in 0..2) {
                            drawRect(tint, topLeft = Offset(w * left[i], h * top[i]), size = Size(w * 0.16f, h * (0.85f - top[i])), style = Stroke(stroke))
                        }
                    }
                }
            }
        }
        Text(tab.label, color = tint, style = MaterialTheme.typography.labelMedium, fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal)
    }
}
