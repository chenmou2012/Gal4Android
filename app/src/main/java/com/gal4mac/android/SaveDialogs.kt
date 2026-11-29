package com.gal4mac.android

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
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
@Composable
fun SaveManagerDialog(game: Game, viewModel: LibraryViewModel, onDismiss: () -> Unit) {
    val context = LocalContext.current.applicationContext
    val palette = LocalAppPalette.current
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
            text = "备份里的存档会写入“${target?.label ?: "游戏的存档位置"}”。\n现有存档会先自动保留一份备份。",
            onConfirm = {
                pendingZip = null
                if (target != null) run {
                    val result = context.contentResolver.openInputStream(uri)?.use {
                        Saves.importZip(context, game, it, target.directory)
                    } ?: error("打不开这个备份文件")
                    restoredMessage(result)
                }
            },
            onDismiss = { pendingZip = null },
        )
    }

    pendingBackup?.let { backup ->
        RestoreConfirmDialog(
            text = "确定恢复 ${formatBackupTime(backup.time)} 的历史存档吗？\n当前存档会先自动备份。",
            onConfirm = {
                pendingBackup = null
                val fallback = restoreTarget?.directory ?: backup.target
                if (fallback != null) run { restoredMessage(Saves.restoreBackup(context, game, backup, fallback)) }
            },
            onDismiss = { pendingBackup = null },
        )
    }

    ConsoleSheet(
        onDismissRequest = onDismiss,
        title = "存档备份与恢复",
        subtitle = game.name,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            when {
                current == null -> BusyIndicatorRow("正在扫描游戏存档目录…")
                current.saves.isEmpty() -> ConsolePanel(shape = RoundedCornerShape(16.dp)) {
                    Text(
                        text = "尚未发现本地存档。先启动游戏保存进度，再来这里管理备份。",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(16.dp),
                    )
                }

                else -> {
                    SectionHeading(
                        title = if (current.saves.size > 1) "检测到 ${current.saves.size} 处存档位置" else "已定位存档位置",
                        trailing = if (busy) "处理中…" else null,
                    )
                    ActionGroup {
                        current.saves.forEachIndexed { index, save ->
                            if (index > 0) HorizontalDivider(color = palette.glassBorder, modifier = Modifier.padding(horizontal = 14.dp))
                            val isSelected = index == selected
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .selectable(
                                        selected = isSelected,
                                        role = Role.RadioButton,
                                        onClick = { selected = index },
                                    )
                                    .padding(horizontal = 14.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                RadioButton(selected = isSelected, onClick = null)
                                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text(
                                        text = save.location.label,
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.Medium,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Text(
                                        text = describe(save.summary),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                        }
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Button(
                    onClick = { exportLauncher.launch("${safeFileName(game.name)} 存档 ${today()}.zip") },
                    enabled = !busy && chosen != null,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp),
                ) {
                    if (busy) {
                        CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp, color = MaterialTheme.colorScheme.onPrimary)
                    } else {
                        Icon(AppIcons.Save, contentDescription = null, modifier = Modifier.size(18.dp))
                    }
                    Spacer(Modifier.width(8.dp))
                    Text("导出 ZIP", fontWeight = FontWeight.SemiBold)
                }

                OutlinedButton(
                    onClick = { importLauncher.launch(arrayOf("application/zip", "application/x-zip-compressed", "application/octet-stream")) },
                    enabled = !busy && restoreTarget != null,
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(1.dp, palette.glassBorderStrong),
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp),
                ) {
                    Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("从备份恢复", fontWeight = FontWeight.SemiBold)
                }
            }

            ConsoleHint(
                text = "系统文件列表直接点击 zip 会预览内部文件，需要长按压缩包选中后点右上角「选择」。",
            )

            if (current != null && restoreTarget == null) {
                ConsoleHint(
                    text = "需先运行过一次游戏并初始化存档容器，才能定位恢复目标位置。",
                    isWarning = true,
                )
            }

            if (!current?.backups.isNullOrEmpty()) {
                SectionHeading(title = "自动保护备份", trailing = "每次覆盖恢复前自动保留")
                ActionGroup {
                    current!!.backups.take(10).forEachIndexed { index, backup ->
                        if (index > 0) HorizontalDivider(color = palette.glassBorder, modifier = Modifier.padding(horizontal = 14.dp))
                        ActionRow(
                            icon = AppIcons.Schedule,
                            title = formatBackupTime(backup.time),
                            subtitle = "${backup.fileCount} 个文件",
                            trailing = {
                                TextButton(onClick = { pendingBackup = backup }, enabled = !busy) {
                                    Text("恢复")
                                }
                            },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun RestoreConfirmDialog(text: String, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    ConsoleDialog(
        onDismissRequest = onDismiss,
        title = "确认恢复存档？",
        icon = Icons.Default.Refresh,
        buttons = {
            TextButton(onClick = onDismiss) { Text("取消") }
            Spacer(Modifier.width(6.dp))
            Button(onClick = onConfirm, shape = RoundedCornerShape(12.dp)) { Text("确认恢复") }
        },
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

private fun describe(summary: SaveSummary): String =
    listOfNotNull(
        "${summary.fileCount} 个文件",
        formatLastPlayed(summary.lastModified)?.let { "最后保存于 $it" },
    ).joinToString(" · ")

private fun restoredMessage(result: SaveImportResult): String =
    if (result.backupDirectory != null) "已恢复 ${result.imported} 个存档文件，原存档已自动备份"
    else "已恢复 ${result.imported} 个存档文件"

private fun formatBackupTime(millis: Long): String =
    "${formatLastPlayed(millis) ?: ""} ${SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(millis))}".trim()

private fun today(): String = SimpleDateFormat("yyyyMMdd", Locale.US).format(Date())

private fun safeFileName(name: String): String =
    name.replace(Regex("""[\\/:*?"<>|]"""), " ").trim().ifEmpty { "游戏" }
