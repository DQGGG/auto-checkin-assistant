package com.borgorninja.androtask.ui

import android.Manifest
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.text.TextUtils
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.navigation.NavController
import com.borgorninja.androtask.MacroAccessibilityService
import kotlinx.coroutines.delay

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun OnboardingScreen(navController: NavController) {
    val context = LocalContext.current

    var accessOk  by remember { mutableStateOf(false) }
    var overlayOk by remember { mutableStateOf(false) }
    var notifOk   by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        while (true) {
            accessOk  = isAccessibilityEnabled(context)
            overlayOk = Settings.canDrawOverlays(context)
            notifOk   = if (Build.VERSION.SDK_INT >= 33)
                context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) ==
                        PackageManager.PERMISSION_GRANTED
            else true
            delay(1_000)
        }
    }

    Scaffold(
        containerColor = BgDark,
        topBar = {
            TopAppBar(
                title = { Text("权限设置", fontWeight = FontWeight.SemiBold) },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = SurfaceDark,
                    titleContentColor = OnBg
                ),
                navigationIcon = {
                    IconButton(onClick = { navController.popBackStack() }) {
                        Icon(Icons.Default.Close, "Close", tint = OnBg)
                    }
                }
            )
        }
    ) { pad ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(pad)
                .padding(20.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Text("自动签到助手需要以下权限，才能录制并执行自动化操作。",
                style = MaterialTheme.typography.bodyLarge, color = OnBg)

            PermissionRow(
                icon     = Icons.Default.Accessibility,
                title    = "无障碍服务",
                desc     = "用于识别目标应用中的控件操作，并执行自动化点击。",
                granted  = accessOk,
                on去开启 = { context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }
            )

            PermissionRow(
                icon     = Icons.Default.Layers,
                title    = "显示在其他应用上层",
                desc     = "用于显示悬浮控制球和运行状态。",
                granted  = overlayOk,
                on去开启 = {
                    context.startActivity(Intent(
                        Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                        Uri.parse("package:${context.packageName}")
                    ))
                }
            )

            if (Build.VERSION.SDK_INT >= 33) {
                PermissionRow(
                    icon     = Icons.Default.Notifications,
                    title    = "通知权限",
                    desc     = "用于显示任务提醒和运行状态通知。",
                    granted  = notifOk,
                    on去开启 = {
                        context.startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
                            putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                        })
                    }
                )
            }

            if (accessOk && overlayOk && notifOk) {
                Card(
                    shape  = RoundedCornerShape(14.dp),
                    colors = CardDefaults.cardColors(containerColor = Color(0xFF1B5E20))
                ) {
                    Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.CheckCircle, null,
                            tint = Green400, modifier = Modifier.size(32.dp))
                        Spacer(Modifier.width(12.dp))
                        Column {
                            Text("设置完成", style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold, color = Color.White)
                            Text("现在可以录制并执行自动化任务了。",
                                style = MaterialTheme.typography.bodySmall, color = Color.White)
                        }
                    }
                }
                Button(
                    onClick = { navController.popBackStack() },
                    modifier = Modifier.fillMaxWidth(),
                    colors = ButtonDefaults.buttonColors(containerColor = Green700)
                ) { Text("开始使用", fontWeight = FontWeight.SemiBold) }
            }

            HorizontalDivider(color = Color(0xFF2A2A2A))
            Text("快速使用说明", style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold, color = OnBg)
            Text("""
1. 先开启上方的无障碍服务、悬浮窗和通知权限。
2. 返回首页，点击 + 创建自动化任务。
3. 在设置中搜索并选择需要操作的目标 App。
4. 开始录制后，助手会打开目标 App，记录可识别的控件点击、长按和滚动事件。
5. 完成操作后，点击悬浮球停止录制，再保存任务。
6. 点击任务卡片的执行按钮即可运行；执行前会重新打开目标 App。
7. 可为任务设置定时提醒。到达时间后，点击通知开始执行。
注意：部分 App 使用自绘界面或限制无障碍节点，无法可靠识别的操作会安全暂停，不会盲目点击。
            """.trimIndent(),
                style = MaterialTheme.typography.bodySmall, color = OnBgVariant)
        }
    }
}

@Composable
private fun PermissionRow(
    icon: ImageVector, title: String, desc: String,
    granted: Boolean, on去开启: () -> Unit
) {
    Card(
        shape  = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = CardDark)
    ) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, null,
                tint = if (granted) Green400 else MaterialTheme.colorScheme.error,
                modifier = Modifier.size(36.dp))
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold, color = OnBg)
                Text(desc, style = MaterialTheme.typography.bodySmall, color = OnBgVariant)
            }
            Spacer(Modifier.width(8.dp))
            if (granted) {
                Icon(Icons.Default.CheckCircle, "已授权",
                    tint = Green400, modifier = Modifier.size(28.dp))
            } else {
                TextButton(onClick = on去开启) { Text("去开启", color = Green400) }
            }
        }
    }
}

fun isAccessibilityEnabled(context: Context): Boolean {
    if (MacroAccessibilityService.instance != null) return true
    val enabled = Settings.Secure.getString(
        context.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES) ?: return false
    val splitter = TextUtils.SimpleStringSplitter(':').also { it.setString(enabled) }
    val target   = ComponentName(context, MacroAccessibilityService::class.java)
    while (splitter.hasNext()) {
        val cn = ComponentName.unflattenFromString(splitter.next()) ?: continue
        if (cn == target) return true
    }
    return false
}
