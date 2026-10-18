package com.gal4mac.android

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewModelScope
import com.gal4mac.core.Game
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private data class FoundSave(val location: SaveLocation, val summary: SaveSummary)

private data class SaveState(
    val saves: List<FoundSave>,
    val fallback: SaveLocation?,
    val backups: List<SaveBackup>,
)

/** 存档备份与恢复：导出 zip、从 zip 恢复、找回导入前自动保存的旧存档。 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SaveManagerDialog(game: Game, viewModel: LibraryViewModel, onDismiss: () -> Unit) {
    val context = LocalContext.current.applicationContext
    var reload by remember { mutableIntStateOf(0) }
    var state by remember { mutableStateOf<SaveState?>(null) }
    var selected by remember { mutableIntStateOf(0) }
    var busy by remember { mutableStateOf(false) }
    var pendingZip by remember { mutableStateOf<Uri?>(null) }
    var pendingBackup by remember { mutableStateOf<SaveBackup?>(null) }

    LaunchedEffect(game.id, reload) {
        state = withContext(Dispatchers.IO) {
            val saves = Saves.locate(context, game)
                .map { FoundSave(it, Saves.summary(it.directory)) }
                .filter { it.summary.fileCount > 0 }
            SaveState(saves, Saves.defaultTarget(context, game), Saves.listBackups(context, game))
        }
        selected = selected.coerceIn(0, maxOf(0, (state?.saves?.size ?: 1) - 1))
    }

    val current = state
    val chosen = current?.saves?.getOrNull(selected)?.location
    // 恢复时放到选中的存档位置；还没有存档时放到最可能的位置。
    val restoreTarget = chosen ?: current?.fallback

    fun run(work: () -> String) {
        busy = true
        viewModel.viewModelScope.launch {
            val message = try {
                withContext(Dispatchers.IO) { work() }
            } catch (e: Exception) {
                "没能完成：${e.message ?: "未知问题"}"
            }
            busy = false
            reload++
            viewModel.showMessage(message)
        }
    }

    val exportLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri ->
        val location = chosen
        if (uri != null && location != null) run {
            val count = context.contentResolver.openOutputStream(uri)?.use { Saves.exportZip(context, game, location, it) }
                ?: error("无法写入这个位置")
            if (count == 0) "这里没有可以导出的存档" else "已导出 $count 个存档文件"
        }
    }
    val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) pendingZip = uri
    }

    pendingZip?.let { uri ->
        val target = restoreTarget
        RestoreConfirmDialog(
            text = "备份里的存档会放进“${target?.label ?: "游戏的存档位置"}”。\n当前存档会先备份，随时可以找回。",
            onConfirm = {
                pendingZip = null
                if (target != null) run {
                    val result = context.contentResolver.openInputStream(uri)?.use {
                        Saves.importZip(context, game, it, target.directory)
                    } ?: error("打不开这个文件")
                    restoredMessage(result)
                }
            },
            onDismiss = { pendingZip = null },
        )
    }
    pendingBackup?.let { backup ->
        RestoreConfirmDialog(
            text = "要把 ${formatBackupTime(backup.time)} 的旧存档放回去吗？\n当前存档会先备份。",
            onConfirm = {
                pendingBackup = null
                val fallback = restoreTarget?.directory ?: backup.target
                if (fallback != null) run { restoredMessage(Saves.restoreBackup(context, game, backup, fallback)) }
            },
            onDismiss = { pendingBackup = null },
        )
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    ) {
        Column(
            Modifier
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp)
                .padding(bottom = 24.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(AppIcons.Save, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text("存档备份与恢复", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                    Text(
                        game.name,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (busy) CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.dp)
            }
            Spacer(Modifier.height(20.dp))

            when {
                current == null -> Box(Modifier.fillMaxWidth().height(120.dp), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator()
                }
                current.saves.isEmpty() -> SaveGroup {
                    Text(
                        "还没有找到存档。先玩一会儿并存档，再来这里备份。",
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(20.dp),
                    )
                }
                else -> {
                    SectionTitle(if (current.saves.size > 1) "找到 ${current.saves.size} 处存档，选一个" else "找到的存档")
                    SaveGroup {
                        current.saves.forEachIndexed { index, save ->
                            if (index > 0) HorizontalDivider(Modifier.padding(horizontal = 16.dp))
                            val isSelected = index == selected
                            ListItem(
                                headlineContent = { Text(save.location.label, maxLines = 2, overflow = TextOverflow.Ellipsis) },
                                supportingContent = { Text(describe(save.summary)) },
                                leadingContent = { RadioButton(selected = isSelected, onClick = null) },
                                colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                                modifier = Modifier.selectable(
                                    selected = isSelected,
                                    role = Role.RadioButton,
                                    onClick = { selected = index },
                                ),
                            )
                        }
                    }
                }
            }

            Spacer(Modifier.height(20.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Button(
                    onClick = { exportLauncher.launch("${safeFileName(game.name)} 存档 ${today()}.zip") },
                    enabled = !busy && chosen != null,
                    modifier = Modifier.weight(1f).height(52.dp),
                ) {
                    Icon(AppIcons.Save, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("导出备份")
                }
                FilledTonalButton(
                    onClick = { importLauncher.launch(arrayOf("application/zip", "application/x-zip-compressed", "application/octet-stream")) },
                    enabled = !busy && restoreTarget != null,
                    modifier = Modifier.weight(1f).height(52.dp),
                ) {
                    Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("从备份恢复")
                }
            }
            // 系统文件选择器点一下 zip 会打开压缩包查看里面的文件，要长按才能选中。
            Text(
                "恢复时在文件列表里长按备份文件（.zip）选中，再点右上角的「选择」。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 8.dp),
            )
            if (current != null && restoreTarget == null) {
                Spacer(Modifier.height(8.dp))
                Text(
                    "先运行一次游戏，才能找到存档该放在哪里。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            if (!current?.backups.isNullOrEmpty()) {
                Spacer(Modifier.height(24.dp))
                SectionTitle("自动备份")
                Text(
                    "每次恢复前，被替换的旧存档都会保存在这里。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(bottom = 8.dp),
                )
                SaveGroup {
                    current!!.backups.take(10).forEachIndexed { index, backup ->
                        if (index > 0) HorizontalDivider(Modifier.padding(horizontal = 16.dp))
                        ListItem(
                            headlineContent = { Text(formatBackupTime(backup.time)) },
                            supportingContent = { Text("${backup.fileCount} 个文件") },
                            leadingContent = {
                                Icon(AppIcons.Schedule, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                            },
                            trailingContent = {
                                TextButton(onClick = { pendingBackup = backup }, enabled = !busy) { Text("恢复这个备份") }
                            },
                            colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun RestoreConfirmDialog(text: String, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(Icons.Default.Refresh, contentDescription = null) },
        title = { Text("恢复存档？") },
        text = { Text(text) },
        confirmButton = { Button(onClick = onConfirm) { Text("恢复") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } },
    )
}

@Composable
private fun SaveGroup(content: @Composable () -> Unit) {
    Surface(
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column { content() }
    }
}

@Composable
private fun SectionTitle(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(start = 4.dp, bottom = 8.dp),
    )
}

private fun describe(summary: SaveSummary): String =
    listOfNotNull(
        "${summary.fileCount} 个文件",
        formatLastPlayed(summary.lastModified)?.let { "最后保存于 $it" },
    ).joinToString(" · ")

private fun restoredMessage(result: SaveImportResult): String =
    if (result.backupDirectory != null) "已恢复 ${result.imported} 个存档文件，原来的存档已自动备份"
    else "已恢复 ${result.imported} 个存档文件"

private fun formatBackupTime(millis: Long): String =
    "${formatLastPlayed(millis) ?: ""} ${SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(millis))}".trim()

private fun today(): String = SimpleDateFormat("yyyyMMdd", Locale.US).format(Date())

private fun safeFileName(name: String): String =
    name.replace(Regex("""[\\/:*?"<>|]"""), " ").trim().ifEmpty { "游戏" }
