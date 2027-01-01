package com.borgorninja.androtask.ui

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

private data class InstalledLauncherApp(val label: String, val packageName: String)

@Composable
fun InstalledAppPickerCard() {
    val context = LocalContext.current
    val prefs = remember(context) {
        context.getSharedPreferences("automation_prefs", android.content.Context.MODE_PRIVATE)
    }
    var query by remember { mutableStateOf("零跑") }
    var selectedPackage by remember {
        mutableStateOf(prefs.getString("selected_target_package", null).orEmpty())
    }
    var installedApps by remember { mutableStateOf<List<InstalledLauncherApp>>(emptyList()) }

    LaunchedEffect(context) {
        val launcherIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val discovered = context.packageManager.queryIntentActivities(launcherIntent, 0)
            .mapNotNull { info ->
                val packageName = info.activityInfo?.packageName ?: return@mapNotNull null
                if (packageName == context.packageName) return@mapNotNull null
                val label = info.loadLabel(context.packageManager)?.toString()?.trim().orEmpty()
                if (label.isBlank()) null else InstalledLauncherApp(label, packageName)
            }
            .distinctBy { it.packageName }
            .sortedBy { it.label.lowercase() }
        installedApps = discovered
    }

    val filtered = remember(installedApps, query) {
        val term = query.trim()
        if (term.isBlank()) installedApps
        else installedApps.filter {
            it.label.contains(term, ignoreCase = true) ||
                it.packageName.contains(term, ignoreCase = true)
        }
    }
    val selected = installedApps.firstOrNull { it.packageName == selectedPackage }

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = CardDark)
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("目标应用", style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold, color = OnBg)
            Text("搜索手机已安装的应用，选择需要录制或执行签到的 App。",
                style = MaterialTheme.typography.bodySmall, color = OnBgVariant)
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                label = { Text("按应用名称或包名搜索") }
            )
            if (selected != null) {
                Text("当前选择：${selected.label}",
                    style = MaterialTheme.typography.bodyMedium, color = Green400)
                Text("包名：${selected.packageName}",
                    style = MaterialTheme.typography.bodySmall, color = OnBgVariant)
                OutlinedButton(
                    modifier = Modifier.fillMaxWidth(),
                    onClick = {
                        val launch = context.packageManager.getLaunchIntentForPackage(selected.packageName)
                        if (launch != null) context.startActivity(launch)
                    }
                ) { Text("打开所选应用") }
            } else if (selectedPackage.isNotBlank()) {
                Text("已保存的应用当前不可见，请重新搜索选择。",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
            }
            Text("找到 ${filtered.size} 个应用",
                style = MaterialTheme.typography.labelMedium, color = OnBgVariant)
            LazyColumn(
                modifier = Modifier.fillMaxWidth().heightIn(max = 260.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                items(filtered, key = { it.packageName }) { app ->
                    Row(
                        modifier = Modifier.fillMaxWidth()
                            .clickable {
                                selectedPackage = app.packageName
                                prefs.edit().putString("selected_target_package", app.packageName).apply()
                            }
                            .padding(vertical = 9.dp, horizontal = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(app.label, color = OnBg, style = MaterialTheme.typography.bodyMedium)
                            Text(app.packageName, color = OnBgVariant,
                                style = MaterialTheme.typography.labelSmall)
                        }
                        RadioButton(
                            selected = app.packageName == selectedPackage,
                            onClick = {
                                selectedPackage = app.packageName
                                prefs.edit().putString("selected_target_package", app.packageName).apply()
                            }
                        )
                    }
                }
            }
            if (filtered.isEmpty()) {
                Text("没有找到匹配的应用。检查应用是否已安装并出现在桌面启动器中。",
                    color = OnBgVariant, style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}
