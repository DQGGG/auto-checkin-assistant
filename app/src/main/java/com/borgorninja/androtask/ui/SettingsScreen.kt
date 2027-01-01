package com.borgorninja.androtask.ui

import android.content.Intent
import android.provider.Settings
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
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
import com.borgorninja.androtask.AppLogger

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(navController: NavController) {
    val context = LocalContext.current

    Scaffold(
        containerColor = BgDark,
        topBar = {
            TopAppBar(
                title = { Text("设置", fontWeight = FontWeight.SemiBold) },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = SurfaceDark, titleContentColor = OnBg),
                navigationIcon = {
                    IconButton(onClick = { navController.popBackStack() }) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back", tint = OnBg)
                    }
                }
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {

            InstalledAppPickerCard()

            // 运行权限
            SettingsCard(title = "运行权限", icon = Icons.Default.Security) {
                Text(
                    "录制和执行自动化任务需要以下权限。",
                    style = MaterialTheme.typography.bodySmall, color = OnBgVariant
                )
                Spacer(Modifier.height(8.dp))
                SettingsButton("无障碍服务", Icons.Default.Accessibility) {
                    context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
                }
                Spacer(Modifier.height(6.dp))
                设置Button("显示在其他应用上层", Icons.Default.Layers) {
                    context.startActivity(Intent(设置.ACTION_MANAGE_OVERLAY_PERMISSION))
                }
            }

            // 运行日志 / Logs
            设置Card(title = "运行日志", icon = Icons.Default.BugReport) {
                val entryCount = remember { AppLogger.entries().size }
                Text(
                    "$entryCount 条日志。",
                    style = MaterialTheme.typography.bodySmall, color = OnBgVariant
                )
                Spacer(Modifier.height(8.dp))
                设置Button("View 运行日志 Log", Icons.Default.Terminal) {
                    navController.navigate("logs")
                }
            }

            // 关于
            设置Card(title = "关于", icon = Icons.Default.Info) {
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("自动签到助手", style = MaterialTheme.typography.bodyMedium, color = OnBg)
                    Text("v2.0.0", style = MaterialTheme.typography.bodyMedium, color = Green400)
                }
                Spacer(Modifier.height(4.dp))
                Text(
                    "No-root macro recorder using Android 无障碍服务s.",
                    style = MaterialTheme.typography.bodySmall, color = OnBgVariant
                )
            }
        }
    }
}

@Composable
private fun 设置Card(
    title: String,
    icon: ImageVector,
    content: @Composable ColumnScope.() -> Unit
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape    = RoundedCornerShape(14.dp),
        colors   = CardDefaults.cardColors(containerColor = CardDark)
    ) {
        Column(Modifier.padding(16.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(icon, null, tint = Green400, modifier = Modifier.size(20.dp))
                Text(title, style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold, color = OnBg)
            }
            Spacer(Modifier.height(12.dp))
            content()
        }
    }
}

@Composable
private fun 设置Button(label: String, icon: ImageVector, onClick: () -> Unit) {
    OutlinedButton(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth(),
        colors   = ButtonDefaults.outlinedButtonColors(contentColor = OnBg),
        border   = androidx.compose.foundation.BorderStroke(1.dp, Color(0xFF333333))
    ) {
        Icon(icon, null, modifier = Modifier.size(16.dp))
        Spacer(Modifier.width(8.dp))
        Text(label)
    }
}
