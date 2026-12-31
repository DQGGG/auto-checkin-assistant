package com.dqggg.autocheckinassistant

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Dashboard
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { AutoCheckinApp() }
    }
}

private data class Destination(val label: String, val icon: ImageVector)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AutoCheckinApp() {
    val destinations = listOf(
        Destination("概览", Icons.Default.Dashboard),
        Destination("平台", Icons.Default.Language),
        Destination("记录", Icons.Default.CalendarMonth),
        Destination("设置", Icons.Default.Settings)
    )
    var selected by remember { mutableIntStateOf(0) }
    MaterialTheme(colorScheme = lightColorScheme()) {
        Scaffold(
            topBar = { CenterAlignedTopAppBar(title = { Text("自动签到助手", fontWeight = FontWeight.SemiBold) }) },
            bottomBar = {
                NavigationBar {
                    destinations.forEachIndexed { index, item ->
                        NavigationBarItem(
                            selected = selected == index,
                            onClick = { selected = index },
                            icon = { Icon(item.icon, contentDescription = item.label) },
                            label = { Text(item.label) }
                        )
                    }
                }
            }
        ) { padding ->
            Box(Modifier.fillMaxSize().padding(padding)) {
                when (selected) {
                    0 -> OverviewScreen(onManagePlatforms = { selected = 1 })
                    1 -> PlatformsScreen()
                    2 -> RecordsScreen()
                    else -> SettingsScreen()
                }
            }
        }
    }
}

@Composable
private fun OverviewScreen(onManagePlatforms: () -> Unit) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            Text("今日概览", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
            Text("统一管理网站与应用的签到任务", color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        item {
            ElevatedCard(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("今日签到状态", style = MaterialTheme.typography.titleMedium)
                    Text("尚未配置平台", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
                    Text("添加平台后，这里将显示成功、待执行和失败数量。", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Button(onClick = onManagePlatforms) { Text("添加签到平台") }
                }
            }
        }
        item { Text("执行能力", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold) }
        item { FeatureCard("网站签到", "优先使用平台允许的接口或网页流程。", Icons.Default.Language) }
        item { FeatureCard("App 自动操作", "通过用户授权的 Android 无障碍服务执行界面操作。", Icons.Default.CheckCircle) }
        item { FeatureCard("定时任务", "规划 WorkManager 与 AlarmManager 调度及失败补跑。", Icons.Default.CalendarMonth) }
        item {
            Text("当前为第一阶段基础框架，尚未连接真实签到平台。", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun FeatureCard(title: String, description: String, icon: ImageVector) {
    OutlinedCard(Modifier.fillMaxWidth()) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
            Column {
                Text(title, fontWeight = FontWeight.SemiBold)
                Text(description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun PlatformsScreen() {
    Column(Modifier.fillMaxSize().padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("签到平台", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
        Text("平台适配器将以独立模块接入，避免新增平台时改动核心调度逻辑。")
        ElevatedCard(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("还没有添加平台", fontWeight = FontWeight.SemiBold)
                Text("第一阶段先搭建平台管理入口；真实登录授权和签到能力将在后续阶段实现。", color = MaterialTheme.colorScheme.onSurfaceVariant)
                OutlinedButton(onClick = {}, enabled = false) { Text("添加平台（开发中）") }
            }
        }
    }
}

@Composable
private fun RecordsScreen() {
    Column(Modifier.fillMaxSize().padding(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("签到记录", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
        Text("执行时间、平台、结果、失败原因和积分变化将在数据库模块完成后记录。")
        AssistChip(onClick = {}, label = { Text("暂无记录") }, enabled = false)
    }
}

@Composable
private fun SettingsScreen() {
    Column(Modifier.fillMaxSize().padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("设置", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
        ListItem(headlineContent = { Text("自动化权限") }, supportingContent = { Text("无障碍服务将在第三阶段接入，并由用户主动授权。") })
        HorizontalDivider()
        ListItem(headlineContent = { Text("后台任务") }, supportingContent = { Text("定时调度、开机恢复和网络补跑将在第四阶段实现。") })
        HorizontalDivider()
        ListItem(headlineContent = { Text("版本") }, supportingContent = { Text("自动签到助手 1.0.0 · 第一阶段框架") })
    }
}
