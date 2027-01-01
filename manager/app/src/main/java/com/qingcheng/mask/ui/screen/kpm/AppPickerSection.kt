package com.qingcheng.mask.ui.screen.kpm

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * App picker for the KPM target UID list. Shows user-installed apps only,
 * remembers the checked UIDs locally and hands the CSV back to the caller,
 * which sends it through the normal set_uids path.
 */
private data class PickerApp(val packageName: String, val label: String, val uid: Int)

@Composable
fun AppPickerSection(
    canRun: Boolean,
    busy: Boolean,
    onApply: (String) -> Unit,
) {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("kpm_app_picker", 0) }
    var apps by remember { mutableStateOf<List<PickerApp>>(emptyList()) }
    var selection by remember { mutableStateOf<Set<Int>>(emptySet()) }
    var showDialog by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        apps = withContext(Dispatchers.IO) {
            val pm = context.packageManager
            pm.getInstalledApplications(0)
                .filter {
                    it.uid >= 10000 &&
                        (it.flags and android.content.pm.ApplicationInfo.FLAG_SYSTEM) == 0
                }
                .map { PickerApp(it.packageName, pm.getApplicationLabel(it).toString(), it.uid) }
                .distinctBy { it.uid }
                .sortedBy { it.label.lowercase() }
        }
        selection = prefs.getStringSet("uids", emptySet()).orEmpty()
            .mapNotNull { it.toIntOrNull() }
            .toSet()
    }

    Column(modifier = Modifier.fillMaxWidth().padding(16.dp)) {
        Text(
            text = "勾选要隐藏的应用（只显示用户应用）。勾选会写入隐藏目标 UID 列表。",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(modifier = Modifier.height(8.dp))
        Button(onClick = { showDialog = true }, enabled = !busy) { Text("选择应用") }
        if (selection.isNotEmpty()) {
            Spacer(modifier = Modifier.height(4.dp))
            Text("已选 ${selection.size} 个应用", style = MaterialTheme.typography.bodySmall)
        }
    }

    if (showDialog) {
        AlertDialog(
            onDismissRequest = { showDialog = false },
            title = { Text("选择要隐藏的应用") },
            text = {
                if (apps.isEmpty()) {
                    Text("没有可显示的用户应用")
                } else {
                    LazyColumn(modifier = Modifier.heightIn(max = 420.dp)) {
                        items(apps, key = { it.packageName }) { app ->
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Checkbox(
                                    checked = app.uid in selection,
                                    onCheckedChange = { checked ->
                                        selection = if (checked) selection + app.uid else selection - app.uid
                                    },
                                )
                                Column(modifier = Modifier.padding(start = 8.dp)) {
                                    Text(app.label)
                                    Text(
                                        text = "${app.packageName} · ${app.uid}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showDialog = false
                        prefs.edit().putStringSet("uids", selection.map { it.toString() }.toSet()).apply()
                        val csv = selection.sorted().joinToString(",")
                        if (csv.isNotBlank()) onApply(csv)
                    },
                    enabled = selection.isNotEmpty() && canRun,
                ) { Text("隐藏所选") }
            },
            dismissButton = {
                TextButton(onClick = { showDialog = false }) { Text("取消") }
            },
        )
    }
}
