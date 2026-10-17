package com.gal4mac.android

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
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
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

// ---------------------------------------------------------------------------------------------
// 从电脑接收游戏
// ---------------------------------------------------------------------------------------------

@Composable
fun ReceiveDialog(
    state: ReceiveState,
    onStart: () -> Unit,
    onStop: () -> Unit,
    onAnswer: (Boolean) -> Unit,
    onClose: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onClose,
        icon = { Icon(Icons.Default.Share, contentDescription = null) },
        title = {
            Text(
                when (state) {
                    is ReceiveState.Asking -> "收到一个游戏"
                    is ReceiveState.Receiving -> "正在接收"
                    else -> "从电脑传游戏"
                },
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                when (state) {
                    ReceiveState.Off -> {
                        Text("用免费软件 LocalSend，把电脑上的游戏直接传到这台设备上。")
                        ReceiveSteps(alias = null)
                    }
                    is ReceiveState.Listening -> {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                            Text("已准备好，等待电脑发送…", style = MaterialTheme.typography.titleSmall)
                        }
                        ReceiveSteps(alias = state.alias)
                        if (state.addresses.isNotEmpty()) {
                            SmallHint("电脑上找不到这台设备？可以在 LocalSend 里手动输入地址：" + state.addresses.joinToString("、"))
                        }
                    }
                    is ReceiveState.Asking -> {
                        Text("「${state.offer.senderAlias}」想发给你：")
                        Surface(
                            color = MaterialTheme.colorScheme.secondaryContainer,
                            shape = RoundedCornerShape(16.dp),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text(
                                    "《${state.offer.folderName}》",
                                    style = MaterialTheme.typography.titleMedium,
                                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    "${formatSize(state.offer.totalBytes)} · ${state.offer.fileCount} 个文件",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                                )
                            }
                        }
                        Text("要接收吗？", style = MaterialTheme.typography.bodyMedium)
                    }
                    is ReceiveState.Receiving -> {
                        val progress = if (state.total > 0) (state.received.toFloat() / state.total).coerceIn(0f, 1f) else 0f
                        Text(
                            "${(progress * 100).toInt()}%",
                            style = MaterialTheme.typography.displaySmall,
                            fontWeight = FontWeight.Medium,
                            color = MaterialTheme.colorScheme.primary,
                        )
                        LinearProgressIndicator(
                            progress = { progress },
                            modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(50)),
                        )
                        Text(
                            "${formatSize(state.received)} / ${formatSize(state.total)}",
                            style = MaterialTheme.typography.bodyMedium,
                        )
                        SmallHint("正在传：${state.fileName}")
                        SmallHint("传完后游戏会自动出现在游戏库里。传输期间请保持两台设备连着同一个 Wi‑Fi。")
                    }
                    is ReceiveState.Error -> {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Icon(Icons.Default.Warning, contentDescription = null, tint = MaterialTheme.colorScheme.error)
                            Text("接收时出了点问题", style = MaterialTheme.typography.titleSmall)
                        }
                        SmallHint(state.message)
                        Text("请确认已连上 Wi‑Fi，然后再试一次。")
                    }
                }
            }
        },
        confirmButton = {
            when (state) {
                ReceiveState.Off -> Button(onClick = onStart) { Text("开始接收") }
                is ReceiveState.Error -> Button(onClick = onStart) { Text("再试一次") }
                is ReceiveState.Asking -> Button(onClick = { onAnswer(true) }) { Text("接收") }
                is ReceiveState.Listening -> TextButton(onClick = onStop) { Text("停止接收") }
                is ReceiveState.Receiving -> TextButton(onClick = onStop) { Text("取消传输") }
            }
        },
        dismissButton = {
            when (state) {
                is ReceiveState.Asking -> TextButton(onClick = { onAnswer(false) }) { Text("不要") }
                is ReceiveState.Receiving -> TextButton(onClick = onClose) { Text("在后台继续") }
                else -> TextButton(onClick = onClose) { Text("关闭") }
            }
        },
    )
}

@Composable
private fun ReceiveSteps(alias: String?) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Step(1, "在电脑上打开 LocalSend", "没有的话，在电脑浏览器搜索「LocalSend」免费下载")
        Step(2, "选择游戏所在的整个文件夹", "在 LocalSend 里点「文件夹」，选中游戏文件夹")
        Step(
            3,
            if (alias != null) "发送到「$alias」" else "发送到这台设备",
            if (alias != null) "在附近设备列表里点它，然后在这里确认接收" else "点下面的「开始接收」后，它就会出现在电脑上",
        )
        SmallHint("手机（平板）和电脑需要连着同一个 Wi‑Fi。")
    }
}

@Composable
private fun Step(number: Int, title: String, detail: String) {
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Box(
            Modifier.size(28.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primaryContainer),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                number.toString(),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onPrimaryContainer,
            )
        }
        Column(Modifier.weight(1f).padding(top = 3.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
            Text(detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun SmallHint(text: String) {
    Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

// ---------------------------------------------------------------------------------------------
// 安装运行所需的应用
// ---------------------------------------------------------------------------------------------

@Composable
fun RunnerSetupDialog(setup: RunnerSetup, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    val runner = setup.runner
    val download = runner.download ?: return
    val name = runner.displayName
    AlertDialog(
        // 下载中误触对话框外面不应中断下载。
        onDismissRequest = { if (setup is RunnerSetup.Confirm) onDismiss() },
        icon = { Icon(Icons.Default.Settings, contentDescription = null) },
        title = {
            Text(
                when (setup) {
                    is RunnerSetup.Confirm -> "需要先安装 $name"
                    is RunnerSetup.Downloading -> "正在下载 $name"
                    is RunnerSetup.Installing -> "马上就好"
                },
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                when (setup) {
                    is RunnerSetup.Confirm -> {
                        Text("玩这个游戏需要先安装 $name（约 ${formatSize(download.sizeBytes)}），只需要装一次。")
                        Text("下载完成后，系统会弹出安装确认，点「安装」即可。")
                        SmallHint("从官方渠道下载并自动校验，建议连接 Wi‑Fi 后下载。")
                    }
                    is RunnerSetup.Downloading -> {
                        val progress = setup.progress.coerceIn(0f, 1f)
                        Text(
                            "${(progress * 100).toInt()}%",
                            style = MaterialTheme.typography.displaySmall,
                            fontWeight = FontWeight.Medium,
                            color = MaterialTheme.colorScheme.primary,
                        )
                        LinearProgressIndicator(
                            progress = { progress },
                            modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(50)),
                        )
                        SmallHint("${formatSize((download.sizeBytes * progress).toLong())} / ${formatSize(download.sizeBytes)}")
                    }
                    is RunnerSetup.Installing -> {
                        LinearProgressIndicator(Modifier.fillMaxWidth().clip(RoundedCornerShape(50)))
                        Text("下载完成。请在系统弹出的窗口里点「安装」。")
                        SmallHint("如果提示「不允许安装未知应用」，请按提示允许本应用安装，然后返回。")
                    }
                }
            }
        },
        confirmButton = {
            if (setup is RunnerSetup.Confirm) {
                Button(onClick = onConfirm) { Text("下载并安装") }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(if (setup is RunnerSetup.Confirm) "以后再说" else "取消") }
        },
    )
}

// ---------------------------------------------------------------------------------------------
// 游戏设置
// ---------------------------------------------------------------------------------------------

/** 外部 Winlator 应用使用的容器编号（高级设置）。 */
@Composable
fun ContainerIdDialog(current: Int, onConfirm: (Int) -> Unit, onDismiss: () -> Unit) {
    var text by remember { mutableStateOf(current.toString()) }
    val value = text.toIntOrNull()?.takeIf { it > 0 }
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(Icons.Default.Settings, contentDescription = null) },
        title = { Text("Winlator 容器") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("一般不需要修改。")
                SmallHint("如果你在 Winlator 应用里建了好几个容器，可以在这里填想用的那一个。容器按建立的先后编号，第一个是 1。")
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it.filter(Char::isDigit).take(4) },
                    label = { Text("容器编号") },
                    singleLine = true,
                    isError = value == null,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Done),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { value?.let(onConfirm) }, enabled = value != null) { Text("保存") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } },
    )
}

@Composable
fun RenameDialog(current: String, onConfirm: (String) -> Unit, onDismiss: () -> Unit) {
    var text by remember { mutableStateOf(current) }
    val name = text.trim()
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(Icons.Default.Edit, contentDescription = null) },
        title = { Text("修改名称") },
        text = {
            OutlinedTextField(
                value = text,
                onValueChange = { text = it.replace('\n', ' ') },
                label = { Text("游戏名称") },
                singleLine = true,
                isError = name.isEmpty(),
                supportingText = if (name.isEmpty()) ({ Text("名称不能为空") }) else null,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                modifier = Modifier.fillMaxWidth(),
            )
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(name) }, enabled = name.isNotEmpty()) { Text("保存") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } },
    )
}

@Composable
fun RemoveGameDialog(name: String, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(Icons.Default.Delete, contentDescription = null) },
        title = { Text("从游戏库移除？") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("《$name》将不再显示在游戏库里。")
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(
                        Icons.Default.Info,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    SmallHint("游戏文件和存档不会被删除，仍然留在原来的位置，以后可以重新添加。")
                }
            }
        },
        confirmButton = {
            Button(
                onClick = onConfirm,
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.error,
                    contentColor = MaterialTheme.colorScheme.onError,
                ),
            ) { Text("移除") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } },
    )
}

/** 文件大小：KB / MB / GB。 */
fun formatSize(bytes: Long): String = when {
    bytes >= 1L shl 30 -> "%.1f GB".format(bytes / 1024.0 / 1024.0 / 1024.0)
    bytes >= 1L shl 20 -> "%.0f MB".format(bytes / 1024.0 / 1024.0)
    else -> "%.0f KB".format(bytes.coerceAtLeast(0) / 1024.0)
}
