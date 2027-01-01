package com.borgorninja.androtask.ui

import android.app.TimePickerDialog
import android.content.Intent
import android.widget.Toast
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.navigation.NavController
import com.borgorninja.androtask.AppLogger
import com.borgorninja.androtask.FloatingOverlayService
import com.borgorninja.androtask.MacroAccessibilityService
import com.borgorninja.androtask.data.MacroWithSteps
import com.borgorninja.androtask.data.ScheduledTrigger
import com.borgorninja.androtask.viewmodel.MacroViewModel

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(navController: NavController, vm: MacroViewModel) {
    val context  = LocalContext.current
    val macrosWS by vm.macrosWithSteps.collectAsState()
    val triggers by vm.triggers.collectAsState()

    val accessOk  = isAccessibilityEnabled(context)
    val overlayOk = android.provider.Settings.canDrawOverlays(context)
    val zeroRunInstalled = remember { context.packageManager.getLaunchIntentForPackage("com.dahua.leapmotor") != null }
    var latestCheckInMessage by remember { mutableStateOf("") }
    LaunchedEffect(Unit) {
        while (true) {
            latestCheckInMessage = AppLogger.entries().lastOrNull { it.tag == "CheckIn" }?.message.orEmpty()
            kotlinx.coroutines.delay(1_000)
        }
    }

    Scaffold(
        containerColor = BgDark,
        topBar = {
            TopAppBar(
                title = {
                    Text("自动签到助手",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold, color = Green400)
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = SurfaceDark),
                actions = {
                    IconButton(onClick = { navController.navigate("settings") }) {
                        Icon(Icons.Default.Settings, "设置", tint = OnBgVariant)
                    }
                }
            )
        },
        floatingActionButton = {
            FloatingActionButton(
                onClick = { navController.navigate("editor/0") },
                containerColor = Green400,
                contentColor   = Color(0xFF003300)
            ) { Icon(Icons.Default.Add, "新建任务") }
        }
    ) { pad ->
        LazyColumn(
            contentPadding = PaddingValues(
                top    = pad.calculateTopPadding() + 8.dp,
                bottom = pad.calculateBottomPadding() + 80.dp,
                start  = 14.dp, end = 14.dp
            ),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {

            // Permission banner
            if (!accessOk || !overlayOk) {
                item {
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        colors   = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.errorContainer),
                        shape    = RoundedCornerShape(12.dp),
                        onClick  = { navController.navigate("onboarding") }
                    ) {
                        Row(Modifier.padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Default.Warning, null,
                                tint = MaterialTheme.colorScheme.error)
                            Spacer(Modifier.width(10.dp))
                            Text("还需要配置运行权限，点击前往设置",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onErrorContainer,
                                modifier = Modifier.weight(1f))
                            Icon(Icons.Default.ChevronRight, null,
                                tint = MaterialTheme.colorScheme.onErrorContainer)
                        }
                    }
                }
            }

            if (latestCheckInMessage.isNotBlank()) {
                item {
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp),
                        colors = CardDefaults.cardColors(containerColor = CardDark)
                    ) {
                        Column(
                            Modifier.padding(horizontal = 14.dp, vertical = 11.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Text("最近签到状态", color = Green400,
                                fontWeight = FontWeight.SemiBold,
                                style = MaterialTheme.typography.labelLarge)
                            Text(latestCheckInMessage, color = OnBg,
                                style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            }

            if (zeroRunInstalled && macrosWS.none { it.macro.name == "零跑自动签到" }) {
                item {
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp),
                        colors = CardDefaults.cardColors(containerColor = CardDark),
                        onClick = {
                            vm.createZeroRunTemplate { id ->
                                if (!accessOk) {
                                    Toast.makeText(context, "任务已创建，请先开启无障碍服务", Toast.LENGTH_LONG).show()
                                    navController.navigate("onboarding")
                                } else if (MacroAccessibilityService.instance == null) {
                                    Toast.makeText(context, "任务已创建，但无障碍服务尚未连接", Toast.LENGTH_LONG).show()
                                } else {
                                    Toast.makeText(context, "正在执行零跑自动签到", Toast.LENGTH_SHORT).show()
                                    vm.playMacro(id)
                                }
                            }
                        }
                    ) {
                        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                            Text("一键执行零跑自动签到",
                                color = Green400, fontWeight = FontWeight.SemiBold)
                            Text("自动进入「我的」并执行签到；只认可「签到成功 / 已签到」明确提示，无法确认时会安全停止。",
                                color = OnBgVariant, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            }

            if (macrosWS.isEmpty()) {
                item {
                    Box(Modifier.fillMaxWidth().padding(top=20.dp),
                        contentAlignment = Alignment.TopCenter) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally,
                               verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Icon(Icons.Default.RadioButtonChecked, null,
                                modifier = Modifier.size(56.dp), tint = OnBgVariant)
                            Text("还没有自动化任务",
                                style = MaterialTheme.typography.titleMedium, color = OnBg)
                            Text("点击右下角 +，创建并录制第一个任务",
                                style = MaterialTheme.typography.bodySmall, color = OnBgVariant)
                        }
                    }
                }
            } else {
                items(macrosWS, key = { it.macro.id }) { mws ->
                    MacroCard(
                        mws      = mws,
                        onEdit   = { navController.navigate("editor/${mws.macro.id}") },
                        on执行   = {
                            if (!accessOk) {
                                Toast.makeText(context,
                                    "请先开启无障碍服务。", Toast.LENGTH_LONG).show()
                                navController.navigate("onboarding")
                                return@MacroCard
                            }
                            if (MacroAccessibilityService.instance == null) {
                                Toast.makeText(context,
                                    "无障碍服务尚未连接，请在系统设置中重新开启。",
                                    Toast.LENGTH_LONG).show()
                                return@MacroCard
                            }
                            vm.playMacro(mws.macro.id)
                            Toast.makeText(context, "▶ ${mws.macro.name}",
                                Toast.LENGTH_SHORT).show()
                        },
                        on删除 = { vm.deleteMacro(mws.macro.id) },
                        onToggle = { vm.setMacroEnabled(mws.macro.id, it) },
                        triggers = triggers.filter { it.macroId == mws.macro.id },
                        onAddSchedule = { hour, minute, days ->
                            vm.addTrigger(ScheduledTrigger(
                                macroId = mws.macro.id,
                                hourOfDay = hour,
                                minute = minute,
                                repeatDays = days
                            ))
                        },
                        onRemoveSchedule = { vm.removeTrigger(it) }
                    )
                }
            }
        }
    }
}

@Composable
fun MacroCard(
    mws: MacroWithSteps,
    onEdit: () -> Unit,
    on执行: () -> Unit,
    on删除: () -> Unit,
    onToggle: (Boolean) -> Unit,
    triggers: List<ScheduledTrigger>,
    onAddSchedule: (Int, Int, String) -> Unit,
    onRemoveSchedule: (ScheduledTrigger) -> Unit
) {
    val macro        = mws.macro
    var confirm删除 by remember { mutableStateOf(false) }
    var showScheduleDialog by remember { mutableStateOf(false) }

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape    = RoundedCornerShape(14.dp),
        colors   = CardDefaults.cardColors(containerColor = CardDark),
        onClick  = onEdit
    ) {
        Row(
            Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            // Status dot
            Box(
                Modifier
                    .size(10.dp)
                    .then(Modifier.padding(end = 0.dp)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    if (macro.isEnabled) Icons.Default.Circle else Icons.Default.RadioButtonUnchecked,
                    null,
                    tint     = if (macro.isEnabled) Green400 else OnBgVariant,
                    modifier = Modifier.size(10.dp)
                )
            }
            Spacer(Modifier.width(12.dp))

            Column(Modifier.weight(1f)) {
                Text(macro.name,
                    style      = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color      = if (macro.isEnabled) OnBg else OnBgVariant)
                Text(
                    "共 ${mws.steps.size} 个步骤" +
                    (if (macro.loopCount > 1) "  ·  循环 ${macro.loopCount} 次" else ""),
                    style = MaterialTheme.typography.bodySmall, color = OnBgVariant
                )
            }

            // Enable/disable
            Switch(
                checked = macro.isEnabled, onCheckedChange = onToggle,
                colors  = SwitchDefaults.colors(
                    checkedTrackColor   = Green700,
                    uncheckedTrackColor = Color(0xFF333333)
                ),
                modifier = Modifier.padding(end = 4.dp)
            )

            // 执行
            IconButton(onClick = on执行) {
                Icon(Icons.Default.PlayCircle, "执行",
                    tint     = if (macro.isEnabled) Green400 else OnBgVariant,
                    modifier = Modifier.size(36.dp))
            }

            // 删除
            IconButton(onClick = { confirm删除 = true }) {
                Icon(Icons.Default.DeleteOutline, "删除",
                    tint = Color(0xFF666666), modifier = Modifier.size(20.dp))
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth().padding(start = 38.dp, end = 12.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("定时任务", color = OnBgVariant, style = MaterialTheme.typography.labelMedium,
                modifier = Modifier.weight(1f))
            TextButton(onClick = { showScheduleDialog = true }) { Text("添加定时") }
        }
        if (triggers.isNotEmpty()) {
            Column(Modifier.fillMaxWidth().padding(start = 50.dp, end = 12.dp, bottom = 10.dp)) {
                triggers.forEach { trigger ->
                    val dayNames = listOf("一", "二", "三", "四", "五", "六", "日")
                    val daysText = trigger.repeatDays.split(",").mapNotNull { it.toIntOrNull() }
                        .filter { it in 1..7 }.joinToString("、") { "周" + dayNames[it - 1] }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            "%02d:%02d · %s".format(trigger.hourOfDay, trigger.minute, daysText),
                            color = OnBg, style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.weight(1f)
                        )
                        IconButton(onClick = { onRemoveSchedule(trigger) }) {
                            Icon(Icons.Default.DeleteOutline, "删除定时",
                                tint = Color(0xFF777777), modifier = Modifier.size(18.dp))
                        }
                    }
                }
            }
        }
    }

    if (showScheduleDialog) {
        ScheduleDialog(
            onDismiss = { showScheduleDialog = false },
            onSave = { hour, minute, days -> onAddSchedule(hour, minute, days) }
        )
    }

    if (confirm删除) {
        AlertDialog(
            onDismissRequest = { confirm删除 = false },
            containerColor   = CardDark,
            title = { Text("删除 \"${macro.name}\"?") },
            text  = { Text("删除后无法恢复。", color = OnBgVariant) },
            confirmButton = {
                TextButton(onClick = { on删除(); confirm删除 = false }) {
                    Text("删除", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { confirm删除 = false }) { Text("取消") }
            }
        )
    }
}


@Composable
private fun ScheduleDialog(
    onDismiss: () -> Unit,
    onSave: (Int, Int, String) -> Unit
) {
    val context = LocalContext.current
    var hour by remember { mutableIntStateOf(9) }
    var minute by remember { mutableIntStateOf(0) }
    val dayNames = listOf("周一", "周二", "周三", "周四", "周五", "周六", "周日")
    val selectedDays = remember { mutableStateListOf(1, 2, 3, 4, 5, 6, 7) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = CardDark,
        title = { Text("添加定时执行") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedButton(
                    modifier = Modifier.fillMaxWidth(),
                    onClick = {
                        TimePickerDialog(context, { _, h, m ->
                            hour = h
                            minute = m
                        }, hour, minute, true).show()
                    }
                ) {
                    Text("执行时间：%02d:%02d".format(hour, minute))
                }
                Text("重复日期", color = OnBgVariant, style = MaterialTheme.typography.labelMedium)
                dayNames.forEachIndexed { index, day ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(
                            checked = selectedDays.contains(index + 1),
                            onCheckedChange = { checked ->
                                if (checked && !selectedDays.contains(index + 1)) selectedDays.add(index + 1)
                                if (!checked) selectedDays.remove(index + 1)
                            }
                        )
                        Text(day, color = OnBg)
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = selectedDays.isNotEmpty(),
                onClick = {
                    onSave(hour, minute, selectedDays.sorted().joinToString(","))
                    onDismiss()
                }
            ) { Text("保存定时") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } }
    )
}
