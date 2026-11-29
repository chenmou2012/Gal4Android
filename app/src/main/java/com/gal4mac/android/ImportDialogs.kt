package com.gal4mac.android

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.gal4mac.core.EngineType
import com.gal4mac.core.WineLocale

private val importStepLabels = ImportStep.entries.map { it.title }

// ---------------------------------------------------------------------------------------------
// 添加游戏抽屉
// ---------------------------------------------------------------------------------------------

@Composable
fun AddGameSheet(
    onPickFolder: () -> Unit,
    onPickArchive: () -> Unit,
    onLink: () -> Unit,
    onReceive: () -> Unit,
    onDismiss: () -> Unit,
) {
    val palette = LocalAppPalette.current
    fun pick(action: () -> Unit) = {
        onDismiss()
        action()
    }

    ConsoleSheet(
        onDismissRequest = onDismiss,
        title = "添加游戏",
        subtitle = "选择把作品加入游戏库的方式",
    ) {
        ActionGroup {
            ActionRow(
                icon = AppIcons.Folder,
                title = "选择本地游戏文件夹",
                subtitle = "游戏已解压放在手机存储中",
                trailing = {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                },
                onClick = pick(onPickFolder),
            )
            HorizontalDivider(color = palette.glassBorder, modifier = Modifier.padding(horizontal = 14.dp))
            ActionRow(
                icon = AppIcons.Archive,
                iconTint = MaterialTheme.colorScheme.secondary,
                title = "从压缩包导入 (zip / 7z)",
                subtitle = "分卷压缩包请长按全部选中后点「选择」",
                trailing = {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                },
                onClick = pick(onPickArchive),
            )
            HorizontalDivider(color = palette.glassBorder, modifier = Modifier.padding(horizontal = 14.dp))
            ActionRow(
                icon = AppIcons.Link,
                iconTint = MaterialTheme.colorScheme.tertiary,
                title = "从直链地址下载",
                subtitle = "输入可直接下载 .zip 或 .7z 的 URL",
                trailing = {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                },
                onClick = pick(onLink),
            )
            HorizontalDivider(color = palette.glassBorder, modifier = Modifier.padding(horizontal = 14.dp))
            ActionRow(
                icon = AppIcons.Computer,
                iconTint = palette.success,
                title = "从电脑无线接收 (LocalSend)",
                subtitle = "同一 Wi‑Fi 下将整个游戏文件夹拖过来",
                trailing = {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                },
                onClick = pick(onReceive),
            )
        }
    }
}

// ---------------------------------------------------------------------------------------------
// 下载链接输入
// ---------------------------------------------------------------------------------------------

@Composable
fun DownloadLinkDialog(onConfirm: (String) -> Unit, onDismiss: () -> Unit) {
    var text by remember { mutableStateOf("") }
    val valid = text.startsWith("http://", ignoreCase = true) || text.startsWith("https://", ignoreCase = true)
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }

    ConsoleDialog(
        onDismissRequest = onDismiss,
        title = "从下载链接导入",
        subtitle = "第 1 步 · 选择来源",
        icon = AppIcons.Link,
        iconTint = MaterialTheme.colorScheme.tertiary,
        buttons = {
            TextButton(onClick = onDismiss) { Text("取消") }
            Spacer(Modifier.width(6.dp))
            Button(
                onClick = { onConfirm(text) },
                enabled = valid,
                shape = RoundedCornerShape(12.dp),
            ) {
                Text("开始下载")
            }
        },
    ) {
        OutlinedTextField(
            value = text,
            onValueChange = { text = it.trim() },
            label = { Text("文件直链") },
            placeholder = { Text("https://…") },
            singleLine = true,
            shape = RoundedCornerShape(14.dp),
            isError = text.isNotEmpty() && !valid,
            supportingText = if (text.isNotEmpty() && !valid) {
                { Text("请填写以 http:// 或 https:// 开头的链接") }
            } else {
                null
            },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Done),
            modifier = Modifier
                .fillMaxWidth()
                .focusRequester(focus),
        )
        ConsoleHint("需要直接下载压缩包（通常以 .zip / .7z 结尾）的 URL，网盘分享页面无效。建议连接 Wi‑Fi 下载。")
    }
}

// ---------------------------------------------------------------------------------------------
// 导入向导状态机对话框
// ---------------------------------------------------------------------------------------------

/** 根据 [ImportViewModel.state] 显示进度、密码、确认名字、完成或失败的对话框。 */
@Composable
fun ImportFlowDialog(importer: ImportViewModel, library: LibraryViewModel) {
    val state by importer.state.collectAsState()
    val context = LocalContext.current
    val palette = LocalAppPalette.current

    when (val s = state) {
        ImportState.Idle -> Unit
        is ImportState.Working -> WorkingDialog(s, onCancel = importer::cancel)
        is ImportState.NeedPassword -> PasswordDialog(s, onSubmit = importer::submitPassword, onCancel = importer::cancel)
        is ImportState.Configure -> ConfigureDialog(
            s,
            onConfirm = { name, locale -> importer.confirm(name, locale, library) },
            onCancel = importer::cancel,
        )

        is ImportState.Done -> ConsoleDialog(
            onDismissRequest = importer::dismiss,
            title = "已加入游戏库",
            icon = Icons.Default.CheckCircle,
            iconTint = palette.success,
            buttons = {
                if (s.game.runner != null) {
                    TextButton(onClick = importer::dismiss) { Text("稍后再玩") }
                    Spacer(Modifier.width(6.dp))
                    Button(
                        onClick = {
                            importer.dismiss()
                            library.launch(context, s.game)
                        },
                        shape = RoundedCornerShape(12.dp),
                    ) {
                        Text("开始游戏")
                    }
                } else {
                    Button(onClick = importer::dismiss, shape = RoundedCornerShape(12.dp)) { Text("完成") }
                }
            },
        ) {
            StepProgressHeader(steps = importStepLabels, activeIndex = ImportStep.DONE.ordinal)
            Text(
                text = if (s.game.runner != null) {
                    "《${s.game.name}》已完成导入配置，可以立即启动。"
                } else {
                    "《${s.game.name}》已加入游戏库，但暂时未匹配到适配的运行环境。"
                },
                style = MaterialTheme.typography.bodyMedium,
            )
        }

        is ImportState.Failed -> ConsoleDialog(
            onDismissRequest = importer::dismiss,
            title = s.title,
            icon = Icons.Default.Warning,
            iconTint = palette.danger,
            buttons = {
                Button(onClick = importer::dismiss, shape = RoundedCornerShape(12.dp)) { Text("关闭") }
            },
        ) {
            Text(
                text = s.message,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun WorkingDialog(state: ImportState.Working, onCancel: () -> Unit) {
    val palette = LocalAppPalette.current
    ConsoleDialog(
        onDismissRequest = {},
        dismissible = false,
        title = state.title,
        icon = AppIcons.Archive,
        buttons = {
            TextButton(onClick = onCancel) {
                Text("取消导入", color = palette.danger)
            }
        },
    ) {
        StepProgressHeader(steps = importStepLabels, activeIndex = state.step.ordinal)
        val progress = state.progress
        if (progress != null) {
            Text(
                text = "${(progress * 100).toInt()}%",
                style = MaterialTheme.typography.headlineLarge,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.primary,
            )
            LinearProgressIndicator(
                progress = { progress },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(8.dp)
                    .clip(CircleShape),
            )
        } else {
            LinearProgressIndicator(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(8.dp)
                    .clip(CircleShape),
            )
        }
        state.detail?.let { ConsoleHint(it) }
        Text(
            text = "取消将终止当前任务并自动清理临时缓存。",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun PasswordDialog(state: ImportState.NeedPassword, onSubmit: (String) -> Unit, onCancel: () -> Unit) {
    val palette = LocalAppPalette.current
    var password by remember { mutableStateOf("") }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }

    ConsoleDialog(
        onDismissRequest = {},
        dismissible = false,
        title = "需要解压密码",
        subtitle = state.archiveName,
        icon = Icons.Default.Lock,
        iconTint = if (state.wrong) palette.danger else MaterialTheme.colorScheme.primary,
        buttons = {
            TextButton(onClick = onCancel) { Text("取消") }
            Spacer(Modifier.width(6.dp))
            Button(
                onClick = { onSubmit(password) },
                enabled = password.isNotEmpty(),
                shape = RoundedCornerShape(12.dp),
            ) {
                Text("确认解压")
            }
        },
    ) {
        StepProgressHeader(steps = importStepLabels, activeIndex = ImportStep.EXTRACT.ordinal)
        ConsoleHint(
            text = if (state.wrong) "密码不正确，请重新核对压缩包密码。" else "该压缩包已加密，密码一般附在下载站页面或说明文件里。",
            isWarning = state.wrong,
        )
        OutlinedTextField(
            value = password,
            onValueChange = { password = it },
            label = { Text("解压密码") },
            singleLine = true,
            shape = RoundedCornerShape(14.dp),
            isError = state.wrong,
            visualTransformation = PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done),
            modifier = Modifier
                .fillMaxWidth()
                .focusRequester(focus),
        )
    }
}

@Composable
private fun ConfigureDialog(
    state: ImportState.Configure,
    onConfirm: (String, WineLocale) -> Unit,
    onCancel: () -> Unit,
) {
    var name by rememberSaveable { mutableStateOf(state.suggestedName) }
    var locale by rememberSaveable { mutableStateOf(WineLocale.AUTOMATIC) }

    ConsoleDialog(
        onDismissRequest = {},
        dismissible = false,
        scrollableContent = true,
        title = "名称与环境配置",
        icon = AppIcons.Tune,
        buttons = {
            TextButton(onClick = onCancel) { Text("取消") }
            Spacer(Modifier.width(6.dp))
            Button(
                onClick = { onConfirm(name.trim(), locale) },
                enabled = name.isNotBlank(),
                shape = RoundedCornerShape(12.dp),
            ) {
                Text("加入游戏库")
            }
        },
    ) {
        StepProgressHeader(steps = importStepLabels, activeIndex = ImportStep.CONFIGURE.ordinal)
        OutlinedTextField(
            value = name,
            onValueChange = { name = it },
            label = { Text("游戏名称") },
            singleLine = true,
            shape = RoundedCornerShape(14.dp),
            isError = name.isBlank(),
            modifier = Modifier.fillMaxWidth(),
        )
        ConsoleHint(
            text = when {
                state.engine != EngineType.UNKNOWN -> "识别到 ${state.engine.displayName} 引擎"
                state.executable != null -> "已定位启动文件：${state.executable}"
                else -> "暂未识别出常见视觉小说引擎，仍可以先加入游戏库稍后手动指定运行器。"
            },
        )
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                text = "Wine 语言环境",
                style = MaterialTheme.typography.titleSmall,
            )
            LocaleSelector(selected = locale, onSelect = { locale = it })
            Text(
                text = "通常选「自动」即可；日文或老游戏若提示乱码可改选对应区域。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
