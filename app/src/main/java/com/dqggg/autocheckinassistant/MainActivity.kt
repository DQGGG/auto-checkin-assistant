package com.dqggg.autocheckinassistant

import android.os.Bundle
import android.widget.Toast
import android.content.Intent
import android.provider.Settings
import android.content.ComponentName
import android.text.TextUtils
import org.json.JSONArray
import android.net.Uri
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Dashboard
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.platform.LocalContext
import androidx.room.Room
import com.dqggg.autocheckinassistant.data.AppDatabase
import com.dqggg.autocheckinassistant.data.PlatformDao
import com.dqggg.autocheckinassistant.data.PlatformEntity
import com.dqggg.autocheckinassistant.data.CheckinRecordEntity
import com.dqggg.autocheckinassistant.scheduler.CheckinScheduler
import kotlinx.coroutines.launch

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
    val context = LocalContext.current
    val database = remember(context) {
        Room.databaseBuilder(context.applicationContext, AppDatabase::class.java, "auto-checkin.db")
            .addMigrations(AppDatabase.MIGRATION_1_2)
            .build()
    }
    val dao = remember(database) { database.platformDao() }
    val platforms by dao.observeAll().collectAsState(initial = emptyList())
    val records by database.checkinRecordDao().observeRecent().collectAsState(initial = emptyList())
    val destinations = listOf(
        Destination("概览", Icons.Default.Dashboard),
        Destination("平台", Icons.Default.Language),
        Destination("记录", Icons.Default.CalendarMonth),
        Destination("设置", Icons.Default.Settings)
    )
    var selected by remember { mutableIntStateOf(0) }
    MaterialTheme(colorScheme = lightColorScheme(primary = androidx.compose.ui.graphics.Color(0xFF176B5B), secondary = androidx.compose.ui.graphics.Color(0xFFB77932), background = androidx.compose.ui.graphics.Color(0xFFF4F7F6), surface = androidx.compose.ui.graphics.Color(0xFFFFFFFF))) {
        Scaffold(
            containerColor = MaterialTheme.colorScheme.background,
            topBar = { CenterAlignedTopAppBar(title = { Text("自动签到助手", fontWeight = FontWeight.SemiBold) }, colors = TopAppBarDefaults.centerAlignedTopAppBarColors(containerColor = MaterialTheme.colorScheme.background)) },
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
                    0 -> OverviewScreen(platformCount = platforms.size, enabledCount = platforms.count { it.enabled }, onManagePlatforms = { selected = 1 }, onRunOnce = {
                        val zeroRunEnabled = platforms.any { it.enabled && it.platformType == "零跑App" }
                        if (zeroRunEnabled && !isZeroRunAccessibilityEnabled(context)) {
                            Toast.makeText(context, "请先启用自动签到助手无障碍服务，才能检查零跑 App 前台状态。", Toast.LENGTH_LONG).show()
                            context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
                        } else if (zeroRunEnabled && context.packageManager.getLaunchIntentForPackage("com.dahua.leapmotor") == null) {
                            Toast.makeText(context, "未检测到零跑 App，请先安装或更新零跑 App。", Toast.LENGTH_LONG).show()
                        } else {
                            if (zeroRunEnabled) {
                                context.getSharedPreferences("zero_run_accessibility", 0).edit()
                                    .putLong("last_foreground_seen_at", 0L).apply()
                            }
                            CheckinScheduler.runOnce(context, if (zeroRunEnabled) 5 else 0)
                            selected = 2
                            if (zeroRunEnabled) {
                                Toast.makeText(context, "正在打开零跑 App；请保持其在前台约 5 秒，随后在「记录」查看识别结果。本次只检查前台识别，不执行签到。", Toast.LENGTH_LONG).show()
                                context.packageManager.getLaunchIntentForPackage("com.dahua.leapmotor")?.let(context::startActivity)
                            } else {
                                Toast.makeText(context, "检查任务已提交，请在「记录」页面查看结果。", Toast.LENGTH_LONG).show()
                            }
                        }
                    })
                    1 -> PlatformsScreen(dao = dao, platforms = platforms)
                    2 -> RecordsScreen(records = records)
                    else -> SettingsScreen(onScheduleChanged = { enabled -> if (enabled) CheckinScheduler.enable(context) else CheckinScheduler.disable(context) }, onOpenAccessibilitySettings = { context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }, onOpenOverlaySettings = { context.startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${context.packageName}"))) }, onStartRecording = { if (!isZeroRunAccessibilityEnabled(context)) { Toast.makeText(context, "请先在系统无障碍设置中启用自动签到助手服务。", Toast.LENGTH_LONG).show(); context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) } else if (!Settings.canDrawOverlays(context)) { Toast.makeText(context, "请先授权悬浮窗显示，再开始录制。", Toast.LENGTH_LONG).show(); context.startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${context.packageName}"))) } else { val launch = context.packageManager.getLaunchIntentForPackage("com.dahua.leapmotor"); if (launch == null) Toast.makeText(context, "未检测到零跑 App，请先安装或更新应用。", Toast.LENGTH_LONG).show() else { startZeroRunMode(context, "record"); context.startActivity(launch) } } }, onStopRecording = { val prefs = context.getSharedPreferences("zero_run_accessibility", 0); if (prefs.getString("workflow_mode", "idle") == "record") { startZeroRunMode(context, "idle"); Toast.makeText(context, "已停止录制，步骤已保存在本机。", Toast.LENGTH_SHORT).show() } else { Toast.makeText(context, "当前没有正在进行的录制任务。", Toast.LENGTH_SHORT).show() } }, onReplay = { val steps = try { JSONArray(context.getSharedPreferences("zero_run_accessibility", 0).getString("workflow_steps", "[]")) } catch (_: Exception) { JSONArray() }; if (steps.length() == 0) Toast.makeText(context, "尚无可回放的录制步骤，请先录制。", Toast.LENGTH_LONG).show() else if (!isZeroRunAccessibilityEnabled(context)) { Toast.makeText(context, "请先启用无障碍服务。", Toast.LENGTH_LONG).show(); context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) } else if (!Settings.canDrawOverlays(context)) { Toast.makeText(context, "请先授权悬浮窗显示。", Toast.LENGTH_LONG).show(); context.startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${context.packageName}"))) } else { val launch = context.packageManager.getLaunchIntentForPackage("com.dahua.leapmotor"); if (launch == null) Toast.makeText(context, "未检测到零跑 App。", Toast.LENGTH_LONG).show() else { startZeroRunMode(context, "replay"); context.startActivity(launch) } } })
                }
            }
        }
    }
}

@Composable
private fun OverviewScreen(platformCount: Int, enabledCount: Int, onManagePlatforms: () -> Unit, onRunOnce: () -> Unit) {
    LazyColumn(modifier = Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        item {
            Text("今日概览", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
            Text("统一管理网站与应用的签到任务", color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        item {
            ElevatedCard(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("平台配置", style = MaterialTheme.typography.titleMedium)
                    Text("$platformCount 个平台", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
                    Text("$enabledCount 个已启用 · 已接入网站入口连通性预检；尚未执行真实签到", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = onManagePlatforms) { Text("管理签到平台") }
                        OutlinedButton(onClick = onRunOnce, enabled = enabledCount > 0) { Text("立即检查") }
                    }
                }
            }
        }
        item { Text("执行能力规划", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold) }
        item { FeatureCard("网站签到", "已接入网站入口连通性预检；需要具体平台规则才能实现签到。", Icons.Default.Language) }
        item { FeatureCard("零跑 App 自动识别", "支持用户主动录制零跑 App 的普通控件点击，并按唯一语义匹配回放；遇到歧义或受保护操作会暂停，签到结果仍需人工确认。", Icons.Default.CheckCircle) }
        item { FeatureCard("后台任务", "WorkManager 联网后按约 6 小时触发适配器调度。", Icons.Default.CalendarMonth) }
        item { Text("注意：网站平台目前仅做入口连通性预检；零跑 App 仅在用户主动录制/回放时执行已录制的普通控件点击，不会后台启动或自动判断签到成功。任何“待签到”或“已识别”状态都不代表签到成功。", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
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
private fun PlatformsScreen(dao: PlatformDao, platforms: List<PlatformEntity>) {
    val scope = rememberCoroutineScope()
    var showAddDialog by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
            Column(Modifier.weight(1f)) {
                Text("签到平台", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                Text("配置保存在本机数据库中", color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Button(onClick = { showAddDialog = true }) { Text("添加平台") }
        }
        if (platforms.isEmpty()) {
            ElevatedCard(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("还没有添加平台", fontWeight = FontWeight.SemiBold)
                    Text("可以先添加网站或 Android App 的名称。登录凭据和自动化授权将在后续阶段单独配置。", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    OutlinedButton(onClick = { showAddDialog = true }) { Text("添加第一个平台") }
                }
            }
        } else {
            LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(platforms, key = { it.id }) { platform ->
                    ElevatedCard(Modifier.fillMaxWidth()) {
                        ListItem(
                            headlineContent = { Text(platform.name, fontWeight = FontWeight.SemiBold) },
                            supportingContent = {
                                Column {
                                    Text(when (platform.platformType) { "网站" -> "网站平台"; "零跑App" -> "零跑汽车官方 App"; else -> "Android App" })
                                    if (platform.entryUrl.isNotBlank()) Text(platform.entryUrl, style = MaterialTheme.typography.bodySmall, maxLines = 1)
                                    Text(if (platform.enabled) "已启用（尚未执行签到）" else "已停用", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
                                }
                            },
                            leadingContent = { Icon(if (platform.platformType == "网站") Icons.Default.Language else Icons.Default.CheckCircle, contentDescription = null) },
                            trailingContent = {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Switch(checked = platform.enabled, onCheckedChange = { enabled -> scope.launch { dao.update(platform.copy(enabled = enabled)) } })
                                    IconButton(onClick = { scope.launch { dao.delete(platform) } }) { Icon(Icons.Default.Delete, contentDescription = "删除平台") }
                                }
                            }
                        )
                    }
                }
            }
        }
    }
    if (showAddDialog) AddPlatformDialog(
        onDismiss = { showAddDialog = false },
        onSave = { name, type, url ->
            scope.launch { dao.insert(PlatformEntity(name = name.trim(), platformType = type, entryUrl = url.trim())) }
            showAddDialog = false
        }
    )
}

@Composable
private fun AddPlatformDialog(onDismiss: () -> Unit, onSave: (String, String, String) -> Unit) {
    var name by remember { mutableStateOf("") }
    var url by remember { mutableStateOf("") }
    var type by remember { mutableStateOf("网站") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("添加签到平台") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("平台名称") }, singleLine = true)
                Text("平台类型", style = MaterialTheme.typography.labelLarge)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(selected = type == "网站", onClick = { type = "网站" }, label = { Text("网站") })
                    FilterChip(selected = type == "Android App", onClick = { type = "Android App" }, label = { Text("Android App") })
                    FilterChip(selected = type == "零跑App", onClick = { type = "零跑App"; name = "零跑App" }, label = { Text("零跑App") })
                }
                if (type == "网站") OutlinedTextField(value = url, onValueChange = { url = it }, label = { Text("网站地址（可选）") }, singleLine = true, placeholder = { Text("https://example.com") })
                if (type == "零跑App") Text("目标应用包名：com.dahua.leapmotor。添加后可在设置中开启无障碍服务；录制/回放仅由用户主动触发；不会自动登录、处理验证码或执行车辆控制、支付等操作。", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text("网站平台仅检查入口页面；零跑 App 的录制/回放由用户主动启动，只执行已录制的普通控件点击，不登录、不处理验证码、不执行车辆控制或支付。", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        },
        confirmButton = { Button(onClick = { onSave(name, type, url) }, enabled = name.isNotBlank()) { Text("保存") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } }
    )
}

@Composable
private fun RecordsScreen(records: List<CheckinRecordEntity>) {
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item { Text("签到记录", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold) }
        if (records.isEmpty()) {
            item { Text("暂无执行记录。可在概览页点击“立即检查”测试调度链路。", color = MaterialTheme.colorScheme.onSurfaceVariant) }
        } else {
            items(records, key = { it.id }) { record ->
                ElevatedCard(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                        Text(record.platformName, fontWeight = FontWeight.SemiBold)
                        Text(record.status, color = MaterialTheme.colorScheme.primary)
                        Text(record.detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(java.text.SimpleDateFormat("yyyy-MM-dd HH:mm", java.util.Locale.getDefault()).format(java.util.Date(record.createdAt)), style = MaterialTheme.typography.labelSmall)
                    }
                }
            }
        }
    }
}

private fun isZeroRunAccessibilityEnabled(context: android.content.Context): Boolean {
    val expected = ComponentName(context, com.dqggg.autocheckinassistant.accessibility.ZeroRunAccessibilityService::class.java)
    val enabled = Settings.Secure.getString(context.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES) ?: return false
    val splitter = TextUtils.SimpleStringSplitter(':')
    splitter.setString(enabled)
    while (splitter.hasNext()) if (ComponentName.unflattenFromString(splitter.next()) == expected) return true
    return false
}

private fun startZeroRunMode(context: android.content.Context, mode: String) {
    val prefs = context.getSharedPreferences("zero_run_accessibility", 0)
    val previousMode = prefs.getString("workflow_mode", "idle")
    val editor = prefs.edit().putString("workflow_mode", mode).putInt("workflow_cursor", 0)
    if (mode == "record") editor.putString("workflow_steps", "[]").putInt("workflow_step_count", 0).putString("workflow_result", "")
    if (mode == "replay") editor.putString("workflow_result", "")
    if (mode == "idle" && previousMode == "record") {
        val count = prefs.getInt("workflow_step_count", 0)
        editor.putString("workflow_result", "录制已停止，已在本机保存 $count 步。")
    }
    editor.apply()
}

@Composable
private fun SettingsScreen(onScheduleChanged: (Boolean) -> Unit, onOpenAccessibilitySettings: () -> Unit, onOpenOverlaySettings: () -> Unit, onStartRecording: () -> Unit, onStopRecording: () -> Unit, onReplay: () -> Unit) {
    val context = LocalContext.current
    val preferences = remember(context) { context.getSharedPreferences("auto_checkin_settings", 0) }
    var scheduled by remember(preferences) { mutableStateOf(preferences.getBoolean("periodic_schedule_enabled", false)) }
    val workflowPreferences = remember(context) { context.getSharedPreferences("zero_run_accessibility", 0) }
    var workflowMode by remember(workflowPreferences) { mutableStateOf(workflowPreferences.getString("workflow_mode", "idle") ?: "idle") }
    var workflowStepCount by remember(workflowPreferences) { mutableIntStateOf(workflowPreferences.getInt("workflow_step_count", 0)) }
    var workflowCursor by remember(workflowPreferences) { mutableIntStateOf(workflowPreferences.getInt("workflow_cursor", 0)) }
    var workflowResult by remember(workflowPreferences) { mutableStateOf(workflowPreferences.getString("workflow_result", "") ?: "") }
    DisposableEffect(workflowPreferences) {
        val listener = android.content.SharedPreferences.OnSharedPreferenceChangeListener { prefs, key ->
            when (key) {
                "workflow_mode" -> workflowMode = prefs.getString("workflow_mode", "idle") ?: "idle"
                "workflow_step_count" -> workflowStepCount = prefs.getInt("workflow_step_count", 0)
                "workflow_cursor" -> workflowCursor = prefs.getInt("workflow_cursor", 0)
                "workflow_result" -> workflowResult = prefs.getString("workflow_result", "") ?: ""
            }
        }
        workflowPreferences.registerOnSharedPreferenceChangeListener(listener)
        onDispose { workflowPreferences.unregisterOnSharedPreferenceChangeListener(listener) }
    }
    Column(Modifier.fillMaxSize().padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("设置", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
        Text("自动化权限与运行偏好", color = MaterialTheme.colorScheme.onSurfaceVariant)
        ElevatedCard(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                Text("录制与回放状态", fontWeight = FontWeight.SemiBold)
                Text(when (workflowMode) { "record" -> "正在录制"; "replay" -> "正在回放"; else -> "当前未运行" }, color = MaterialTheme.colorScheme.primary)
                Text("已保存步骤：$workflowStepCount · 回放进度：${workflowCursor.coerceAtMost(workflowStepCount)}/$workflowStepCount", style = MaterialTheme.typography.bodySmall)
                if (workflowResult.isNotBlank()) Text("最近结果：$workflowResult", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        ListItem(headlineContent = { Text("自动调度（约每 6 小时）") }, supportingContent = { Text("需要网络连接；WorkManager 会根据系统省电策略安排执行时间。网站仅检查入口连通性；零跑仅读取最近前台识别状态，不会自动启动应用或实际签到。") }, trailingContent = { Switch(checked = scheduled, onCheckedChange = { enabled -> scheduled = enabled; preferences.edit().putBoolean("periodic_schedule_enabled", enabled).apply(); onScheduleChanged(enabled) }) })
        HorizontalDivider()
        ListItem(headlineContent = { Text("零跑 App 无障碍识别") }, supportingContent = { Text("服务仅处理 com.dahua.leapmotor 的无障碍事件；用户主动录制/回放时读取控件语义并执行已录制的普通控件点击，不使用坐标，不操作车辆控制或支付等受保护项目。") })
        OutlinedButton(onClick = onOpenAccessibilitySettings, modifier = Modifier.fillMaxWidth()) { Text("打开系统无障碍设置") }
        Text("请在系统设置中手动启用“自动签到助手”无障碍服务。仅在目标 App 前台工作；录制内容保存在本机。", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        ElevatedCard(Modifier.fillMaxWidth()) { Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) { Text("运行状态悬浮窗", fontWeight = FontWeight.SemiBold); Text("录制或回放时显示可拖动的小窗，展示当前状态与步骤进度。首次使用需允许“显示在其他应用上层”。", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant); OutlinedButton(onClick = onOpenOverlaySettings, modifier = Modifier.fillMaxWidth()) { Text("授权悬浮窗显示") } } }
        HorizontalDivider()
        Text("签到流程录制与回放", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
        Text("先开始录制，再在零跑 App 中手动走一遍目标流程，回到本应用停止录制。回放只执行唯一匹配的语义控件；页面变化、控件歧义或受保护操作会安全暂停。回放结束不代表签到成功，必须人工核实。", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Button(onClick = onStartRecording, enabled = workflowMode == "idle", modifier = Modifier.fillMaxWidth()) { Text("开始录制并打开零跑 App") }
        OutlinedButton(onClick = onStopRecording, enabled = workflowMode == "record", modifier = Modifier.fillMaxWidth()) { Text("停止并保存录制流程") }
        OutlinedButton(onClick = onReplay, enabled = workflowMode == "idle" && workflowStepCount > 0, modifier = Modifier.fillMaxWidth()) { Text("回放已保存流程") }
        HorizontalDivider()
        ListItem(headlineContent = { Text("本地数据") }, supportingContent = { Text("平台配置和调度记录使用 Room 数据库存储在本机。") })
        HorizontalDivider()
        ListItem(headlineContent = { Text("版本") }, supportingContent = { Text("自动签到助手 ${BuildConfig.VERSION_NAME} · 录制回放前置检查与安全增强") })
    }
}
