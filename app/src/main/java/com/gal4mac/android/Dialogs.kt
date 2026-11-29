package com.gal4mac.android

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

// ---------------------------------------------------------------------------------------------
// 从电脑传游戏（LocalSend 协议）
// ---------------------------------------------------------------------------------------------

@Composable
fun ReceiveDialog(
    state: ReceiveState,
    onStart: () -> Unit,
    onStop: () -> Unit,
    onAnswer: (Boolean) -> Unit,
    onClose: () -> Unit,
) {
    val palette = LocalAppPalette.current
    val title = when (state) {
        is ReceiveState.Asking -> "收到传来的游戏"
        is ReceiveState.Receiving -> "正在接收文件"
        else -> "从电脑传游戏"
    }
    val iconTint = when (state) {
        is ReceiveState.Error -> palette.danger
        is ReceiveState.Listening, is ReceiveState.Receiving -> palette.success
        else -> MaterialTheme.colorScheme.primary
    }

    ConsoleDialog(
        onDismissRequest = { if (state !is ReceiveState.Asking) onClose() },
        dismissible = state !is ReceiveState.Asking,
        scrollableContent = true,
        title = title,
        subtitle = "LocalSend 局域网传输",
        icon = if (state is ReceiveState.Error) Icons.Default.Warning else Icons.Default.Share,
        iconTint = iconTint,
        buttons = {
            when (state) {
                is ReceiveState.Asking -> {
                    TextButton(onClick = { onAnswer(false) }) { Text("拒绝") }
                    Spacer(Modifier.width(6.dp))
                    Button(onClick = { onAnswer(true) }, shape = RoundedCornerShape(12.dp)) { Text("接收") }
                }

                is ReceiveState.Receiving -> {
                    TextButton(onClick = onStop) { Text("取消传输", color = palette.danger) }
                    Spacer(Modifier.width(6.dp))
                    Button(onClick = onClose, shape = RoundedCornerShape(12.dp)) { Text("后台继续") }
                }

                is ReceiveState.Listening -> {
                    TextButton(onClick = onClose) { Text("隐藏窗口") }
                    Spacer(Modifier.width(6.dp))
                    TextButton(onClick = onStop) { Text("停止接收", color = palette.danger) }
                }

                is ReceiveState.Error -> {
                    TextButton(onClick = onClose) { Text("关闭") }
                    Spacer(Modifier.width(6.dp))
                    Button(onClick = onStart, shape = RoundedCornerShape(12.dp)) { Text("再试一次") }
                }

                ReceiveState.Off -> {
                    TextButton(onClick = onClose) { Text("关闭") }
                    Spacer(Modifier.width(6.dp))
                    Button(onClick = onStart, shape = RoundedCornerShape(12.dp)) { Text("开始接收") }
                }
            }
        },
    ) {
        when (state) {
            ReceiveState.Off -> {
                Text(
                    text = "用免费工具 LocalSend，无需数据线就能把电脑上的整个游戏文件夹直接发过来。",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                ReceiveSteps(alias = null)
            }

            is ReceiveState.Listening -> {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = palette.successContainer,
                    border = BorderStroke(1.dp, palette.success.copy(alpha = 0.35f)),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier.padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp,
                            color = palette.success,
                        )
                        Text(
                            text = "已开启监听，等待电脑端发送…",
                            style = MaterialTheme.typography.titleSmall,
                            color = palette.success,
                        )
                    }
                }
                ReceiveSteps(alias = state.alias)
                if (state.addresses.isNotEmpty()) {
                    ConsoleHint(
                        text = "若附近设备未自动出现，可在电脑端手动输入 IP：${state.addresses.joinToString("、")}",
                    )
                }
            }

            is ReceiveState.Asking -> {
                Text(
                    text = "来自「${state.offer.senderAlias}」的传输请求：",
                    style = MaterialTheme.typography.bodyMedium,
                )
                ConsolePanel(
                    shape = RoundedCornerShape(16.dp),
                    containerColor = MaterialTheme.colorScheme.secondary.copy(alpha = 0.12f),
                    borderColor = MaterialTheme.colorScheme.secondary.copy(alpha = 0.35f),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Text(
                            text = "《${state.offer.folderName}》",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = "${formatSize(state.offer.totalBytes)} · ${state.offer.fileCount} 个文件",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.secondary,
                        )
                    }
                }
                Text(
                    text = "确认要接收并自动导入游戏库吗？",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            is ReceiveState.Receiving -> {
                val progress = if (state.total > 0) (state.received.toFloat() / state.total).coerceIn(0f, 1f) else 0f
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.Bottom,
                ) {
                    Text(
                        text = "${(progress * 100).toInt()}%",
                        style = MaterialTheme.typography.headlineLarge,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    Text(
                        text = "${formatSize(state.received)} / ${formatSize(state.total)}",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                LinearProgressIndicator(
                    progress = { progress },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(8.dp)
                        .clip(CircleShape),
                )
                ConsoleHint(text = "当前文件：${state.fileName}\n传输完成后会自动扫描并加入游戏库。")
            }

            is ReceiveState.Error -> {
                ConsoleHint(
                    text = "${state.message}\n请检查手机与电脑是否连接在同一 Wi‑Fi 网络下。",
                    isWarning = true,
                )
            }
        }
    }
}

@Composable
private fun ReceiveSteps(alias: String?) {
    ConsolePanel(shape = RoundedCornerShape(16.dp)) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            StepRow(1, "电脑打开 LocalSend", "无软件可在电脑浏览器免费下载安装")
            StepRow(2, "选择整个游戏文件夹", "在发送页点「文件夹」并选中作品根目录")
            StepRow(
                3,
                if (alias != null) "发送至「$alias」" else "发送至本设备",
                if (alias != null) "在附近设备里选中它并确认发送" else "点右下角「开始接收」后本机即会出现在列表里",
            )
        }
    }
}

@Composable
private fun StepRow(number: Int, title: String, detail: String) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Box(
            modifier = Modifier
                .size(26.dp)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.18f)),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = number.toString(),
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.primary,
            )
        }
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(text = title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
            Text(text = detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

// ---------------------------------------------------------------------------------------------
// 游戏细节编辑对话框
// ---------------------------------------------------------------------------------------------

@Composable
fun RenameDialog(current: String, onConfirm: (String) -> Unit, onDismiss: () -> Unit) {
    var name by remember { mutableStateOf(current) }
    val valid = name.isNotBlank()

    ConsoleDialog(
        onDismissRequest = onDismiss,
        title = "修改显示名称",
        icon = Icons.Default.Edit,
        buttons = {
            TextButton(onClick = onDismiss) { Text("取消") }
            Spacer(Modifier.width(6.dp))
            Button(
                onClick = { onConfirm(name) },
                enabled = valid,
                shape = RoundedCornerShape(12.dp),
            ) {
                Text("保存")
            }
        },
    ) {
        OutlinedTextField(
            value = name,
            onValueChange = { name = it },
            singleLine = true,
            label = { Text("游戏名称") },
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
fun RemoveGameDialog(name: String, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    val palette = LocalAppPalette.current
    ConsoleDialog(
        onDismissRequest = onDismiss,
        title = "从游戏库移除？",
        icon = Icons.Default.Delete,
        iconTint = palette.danger,
        buttons = {
            TextButton(onClick = onDismiss) { Text("取消") }
            Spacer(Modifier.width(6.dp))
            Button(
                onClick = onConfirm,
                shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = palette.danger,
                    contentColor = androidx.compose.ui.graphics.Color.White,
                ),
            ) {
                Text("确认移除")
            }
        },
    ) {
        Text(
            text = "确定将《$name》从列表里移除吗？手机存储中的游戏文件与存档目录均会被保留。",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

fun formatSize(bytes: Long): String {
    if (bytes <= 0) return "0 MB"
    val mb = bytes / (1024.0 * 1024.0)
    return if (mb >= 1024) String.format("%.2f GB", mb / 1024) else String.format("%.0f MB", mb)
}
