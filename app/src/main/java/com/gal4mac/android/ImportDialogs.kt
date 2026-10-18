package com.gal4mac.android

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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.gal4mac.core.EngineType
import com.gal4mac.core.WineLocale

/** 导入相关的图标（material-icons-core 里没有）。路径数据来自 Material Icons（Apache-2.0）。 */
internal object ImportIcons {
    /** 压缩包。 */
    val Archive by lazy {
        icon("M20,6h-8l-2,-2L4,4c-1.1,0 -1.99,0.9 -1.99,2L2,18c0,1.1 0.9,2 2,2h16c1.1,0 2,-0.9 2,-2L22,8c0,-1.1 -0.9,-2 -2,-2zM18,12h-2v2h2v2h-2v2h-2v-2h2v-2h-2v-2h2v-2h-2L14,8h2v2h2v2z")
    }

    /** 链接。 */
    val Link by lazy {
        icon("M3.9,12c0,-1.71 1.39,-3.1 3.1,-3.1h4L11,7L7,7c-2.76,0 -5,2.24 -5,5s2.24,5 5,5h4v-1.9L7,15.1c-1.71,0 -3.1,-1.39 -3.1,-3.1zM8,13h8v-2L8,11v2zM17,7h-4v1.9h4c1.71,0 3.1,1.39 3.1,3.1s-1.39,3.1 -3.1,3.1h-4L13,17h4c2.76,0 5,-2.24 5,-5s-2.24,-5 -5,-5z")
    }

    private fun icon(path: String): ImageVector =
        ImageVector.Builder(defaultWidth = 24.dp, defaultHeight = 24.dp, viewportWidth = 24f, viewportHeight = 24f)
            .apply { addPath(pathData = addPathNodes(path), fill = SolidColor(Color.Black)) }
            .build()
}

// ---------------------------------------------------------------------------------------------
// 添加游戏的方式
// ---------------------------------------------------------------------------------------------

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AddGameSheet(
    onPickFolder: () -> Unit,
    onPickArchive: () -> Unit,
    onLink: () -> Unit,
    onReceive: () -> Unit,
    onDismiss: () -> Unit,
) {
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(
            Modifier
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
                .padding(bottom = 24.dp),
        ) {
            Text(
                "添加游戏",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(start = 8.dp, bottom = 12.dp),
            )
            fun pick(action: () -> Unit) = { onDismiss(); action() }
            AddOption(AppIcons.Folder, "选择游戏文件夹", "游戏已经解压好、放在手机里", pick(onPickFolder))
            AddOption(ImportIcons.Archive, "从压缩包导入", "支持 zip、7z。在文件列表里长按选中压缩包（分卷请全部选中），再点「选择」", pick(onPickArchive))
            AddOption(ImportIcons.Link, "从下载链接导入", "粘贴压缩包的直接下载地址", pick(onLink))
            AddOption(AppIcons.Computer, "从电脑传输", "电脑和手机连同一个 Wi‑Fi，无需数据线", pick(onReceive))
        }
    }
}

@Composable
private fun AddOption(icon: ImageVector, title: String, detail: String, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        shape = MaterialTheme.shapes.large,
        color = Color.Transparent,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(Modifier.padding(horizontal = 8.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(48.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primaryContainer),
                contentAlignment = Alignment.Center,
            ) {
                Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.onPrimaryContainer)
            }
            Spacer(Modifier.width(16.dp))
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleMedium)
                Text(detail, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

/** 输入下载链接。 */
@Composable
fun DownloadLinkDialog(onConfirm: (String) -> Unit, onDismiss: () -> Unit) {
    var text by rememberSaveable { mutableStateOf("") }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    val valid = com.gal4mac.core.Archives.normalizeDownloadUrl(text) != null
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(ImportIcons.Link, contentDescription = null) },
        title = { Text("从下载链接导入") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("粘贴游戏压缩包的下载地址，下载完成后会自动解压并加入游戏库。")
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it.trim() },
                    label = { Text("下载链接") },
                    placeholder = { Text("https://…") },
                    singleLine = true,
                    isError = text.isNotEmpty() && !valid,
                    supportingText = if (text.isNotEmpty() && !valid) {
                        { Text("请填写以 http:// 或 https:// 开头的链接") }
                    } else {
                        null
                    },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Done),
                    modifier = Modifier.fillMaxWidth().focusRequester(focus),
                )
                HintText("需要能直接下载文件的链接（通常以 .zip 或 .7z 结尾），网盘的分享页面不行。建议连接 Wi‑Fi。")
            }
        },
        confirmButton = { Button(onClick = { onConfirm(text) }, enabled = valid) { Text("开始下载") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } },
    )
}

// ---------------------------------------------------------------------------------------------
// 导入流程
// ---------------------------------------------------------------------------------------------

/** 根据 [ImportViewModel.state] 显示进度、密码、确认名字、完成或失败的对话框。 */
@Composable
fun ImportFlowDialog(importer: ImportViewModel, library: LibraryViewModel) {
    val state by importer.state.collectAsState()
    val context = LocalContext.current
    when (val s = state) {
        ImportState.Idle -> Unit
        is ImportState.Working -> WorkingDialog(s, onCancel = importer::cancel)
        is ImportState.NeedPassword -> PasswordDialog(s, onSubmit = importer::submitPassword, onCancel = importer::cancel)
        is ImportState.Configure -> ConfigureDialog(
            s,
            onConfirm = { name, locale -> importer.confirm(name, locale, library) },
            onCancel = importer::cancel,
        )
        is ImportState.Done -> AlertDialog(
            onDismissRequest = importer::dismiss,
            icon = { Icon(Icons.Default.CheckCircle, contentDescription = null, tint = MaterialTheme.colorScheme.primary) },
            title = { Text("已加入游戏库") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    StepIndicator(ImportStep.DONE)
                    Text(
                        if (s.game.runner != null) "《${s.game.name}》已经准备好了，现在就可以开始玩。"
                        else "《${s.game.name}》已加入游戏库，但暂时还不支持这个游戏。",
                    )
                }
            },
            confirmButton = {
                if (s.game.runner != null) {
                    Button(onClick = {
                        importer.dismiss()
                        library.launch(context, s.game)
                    }) { Text("开始游戏") }
                } else {
                    TextButton(onClick = importer::dismiss) { Text("好") }
                }
            },
            dismissButton = {
                if (s.game.runner != null) TextButton(onClick = importer::dismiss) { Text("稍后再玩") }
            },
        )
        is ImportState.Failed -> AlertDialog(
            onDismissRequest = importer::dismiss,
            icon = { Icon(Icons.Default.Warning, contentDescription = null, tint = MaterialTheme.colorScheme.error) },
            title = { Text(s.title) },
            text = { Text(s.message) },
            confirmButton = { TextButton(onClick = importer::dismiss) { Text("好") } },
        )
    }
}

@Composable
private fun WorkingDialog(state: ImportState.Working, onCancel: () -> Unit) {
    AlertDialog(
        // 误触对话框外面不应中断。
        onDismissRequest = {},
        title = { Text(state.title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                StepIndicator(state.step)
                val progress = state.progress
                if (progress != null) {
                    Text(
                        "${(progress * 100).toInt()}%",
                        style = MaterialTheme.typography.displaySmall,
                        fontWeight = FontWeight.Medium,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(50)))
                } else {
                    LinearProgressIndicator(Modifier.fillMaxWidth().clip(RoundedCornerShape(50)))
                }
                state.detail?.let { HintText(it) }
                HintText("取消会停止导入并清理临时文件。")
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onCancel) { Text("取消") } },
    )
}

@Composable
private fun PasswordDialog(state: ImportState.NeedPassword, onSubmit: (String) -> Unit, onCancel: () -> Unit) {
    var password by remember { mutableStateOf("") }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    AlertDialog(
        onDismissRequest = {},
        icon = { Icon(Icons.Default.Lock, contentDescription = null) },
        title = { Text("需要解压密码") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                StepIndicator(ImportStep.EXTRACT)
                Text(
                    if (state.wrong) "密码好像不对，请再确认一下。"
                    else "这个压缩包设置了密码。密码一般写在下载页面或说明文件里。",
                )
                OutlinedTextField(
                    value = password,
                    onValueChange = { password = it },
                    label = { Text("解压密码") },
                    singleLine = true,
                    isError = state.wrong,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done),
                    modifier = Modifier.fillMaxWidth().focusRequester(focus),
                )
                HintText(state.archiveName)
            }
        },
        confirmButton = { Button(onClick = { onSubmit(password) }, enabled = password.isNotEmpty()) { Text("解压") } },
        dismissButton = { TextButton(onClick = onCancel) { Text("取消") } },
    )
}

@Composable
private fun ConfigureDialog(state: ImportState.Configure, onConfirm: (String, WineLocale) -> Unit, onCancel: () -> Unit) {
    var name by rememberSaveable { mutableStateOf(state.suggestedName) }
    var locale by rememberSaveable { mutableStateOf(WineLocale.AUTOMATIC) }
    AlertDialog(
        onDismissRequest = {},
        title = { Text("名称与配置") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                StepIndicator(ImportStep.CONFIGURE)
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("游戏名称") },
                    singleLine = true,
                    isError = name.isBlank(),
                    modifier = Modifier.fillMaxWidth(),
                )
                HintText(
                    when {
                        state.engine != EngineType.UNKNOWN -> "已识别：${state.engine.displayName} 引擎"
                        state.executable != null -> "已找到启动程序：${state.executable}"
                        else -> "没有认出这个游戏，可能是安装包或暂不支持的游戏。仍然可以先加入游戏库。"
                    },
                )
                Text("语言环境", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                LocaleOptions(selected = locale, onSelect = { locale = it })
                HintText("一般选「自动」。游戏里的文字显示成乱码时，再按游戏的语言选择。")
            }
        },
        confirmButton = {
            Button(onClick = { onConfirm(name.trim(), locale) }, enabled = name.isNotBlank()) { Text("加入游戏库") }
        },
        dismissButton = { TextButton(onClick = onCancel) { Text("取消") } },
    )
}

/** 自动 / 简体中文 / 日语 三选一，导入时和游戏详情里共用。 */
@Composable
fun LocaleOptions(selected: WineLocale, onSelect: (WineLocale) -> Unit, modifier: Modifier = Modifier) {
    Column(modifier) {
        WineLocale.entries.forEach { option ->
            ListItem(
                headlineContent = { Text(option.displayName) },
                leadingContent = { RadioButton(selected = option == selected, onClick = null) },
                colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                modifier = Modifier.selectable(selected = option == selected, role = Role.RadioButton, onClick = { onSelect(option) }),
            )
        }
    }
}

/** 选择来源 → 解压文件 → 名称与配置 → 完成导入。 */
@Composable
private fun StepIndicator(current: ImportStep) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.fillMaxWidth()) {
            ImportStep.entries.forEach { step ->
                Box(
                    Modifier
                        .weight(1f)
                        .height(4.dp)
                        .clip(RoundedCornerShape(50))
                        .background(
                            if (step.ordinal <= current.ordinal) MaterialTheme.colorScheme.primary
                            else MaterialTheme.colorScheme.surfaceVariant,
                        ),
                )
            }
        }
        Text(
            "第 ${current.ordinal + 1} 步，共 ${ImportStep.entries.size} 步 · ${current.title}",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun HintText(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        textAlign = TextAlign.Start,
    )
}
