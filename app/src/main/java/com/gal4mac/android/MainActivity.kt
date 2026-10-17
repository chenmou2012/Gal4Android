package com.gal4mac.android

import android.content.Intent
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Card
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.gal4mac.core.Game
import com.gal4mac.core.RunnerKind
import com.gal4mac.core.RunnerResolver
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    private val viewModel: LibraryViewModel by viewModels()

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleRuntimeResult(intent)
    }

    private fun handleRuntimeResult(intent: Intent?) {
        if (intent?.action != RunnerLauncher.ACTION_RUNTIME_RESULT) return
        val gameId = intent.getStringExtra(RunnerLauncher.EXTRA_GAME_ID) ?: return
        viewModel.onRuntimeResult(
            gameId,
            intent.getLongExtra(RunnerLauncher.EXTRA_PLAY_SECONDS, 0),
            intent.getStringExtra(RunnerLauncher.EXTRA_ERROR),
        )
        // 同一个 Intent 在旋转屏幕重建时不要再处理一次。
        setIntent(Intent(this, MainActivity::class.java))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setContent {
            Gal4AndroidTheme {
                LibraryScreen()
            }
        }
        handleRuntimeResult(intent)
        // 只在前台时打开系统安装确认界面；在后台收到的确认请求，等回到前台再打开。
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.RESUMED) {
                RunnerInstaller.pendingConfirmation.collect { pending ->
                    if (pending != null) RunnerInstaller.takeConfirmation()?.let(::startActivity)
                }
            }
        }
    }
}

@Composable
private fun Gal4AndroidTheme(content: @Composable () -> Unit) {
    val dark = isSystemInDarkTheme()
    val context = LocalContext.current
    val colors = when {
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.S ->
            if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        dark -> darkColorScheme()
        else -> lightColorScheme()
    }
    MaterialTheme(colorScheme = colors, content = content)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun LibraryScreen(viewModel: LibraryViewModel = viewModel()) {
    val games by viewModel.games.collectAsState()
    val importing by viewModel.importing.collectAsState()
    val message by viewModel.messages.collectAsState()
    val runnerSetup by viewModel.runnerSetup.collectAsState()
    val snackbar = remember { SnackbarHostState() }
    val context = LocalContext.current
    var showReceive by remember { mutableStateOf(false) }
    val receiveState by ReceiveHub.state.collectAsState()
    val askNotifications = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        viewModel.startReceiving()
    }
    if (showReceive) {
        ReceiveDialog(
            state = receiveState,
            onStart = {
                if (Build.VERSION.SDK_INT >= 33) askNotifications.launch(android.Manifest.permission.POST_NOTIFICATIONS)
                else viewModel.startReceiving()
            },
            onStop = viewModel::stopReceiving,
            onAnswer = ReceiveHub::answer,
            onClose = { showReceive = false },
        )
    }

    val pickFolder = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        uri?.let(viewModel::importTree)
    }

    LaunchedEffect(message) {
        message?.let {
            snackbar.showSnackbar(it)
            viewModel.consumeMessage()
        }
    }

    runnerSetup?.let { setup ->
        RunnerSetupDialog(
            setup = setup,
            onConfirm = viewModel::installRunner,
            onDismiss = viewModel::cancelRunnerSetup,
        )
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Gal4Android") },
                actions = {
                    TextButton(onClick = { RunnerLauncher.openWineSettings(context) }) { Text("Wine") }
                    TextButton(onClick = { showReceive = true }) { Text("接收") }
                },
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = { pickFolder.launch(null) },
                icon = { Icon(Icons.Default.Add, contentDescription = null) },
                text = { Text("添加游戏目录") },
            )
        },
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize()) {
            if (importing) LinearProgressIndicator(Modifier.fillMaxWidth())
            if (games.isEmpty()) {
                Box(Modifier.fillMaxSize().padding(32.dp), contentAlignment = Alignment.Center) {
                    Text(
                        "还没有游戏。点击右下角，选择一个游戏所在的文件夹，会自动识别引擎。",
                        style = MaterialTheme.typography.bodyLarge,
                    )
                }
            } else {
                LazyColumn(
                    contentPadding = PaddingValues(16.dp, 8.dp, 16.dp, 96.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    items(games, key = { it.id }) { game ->
                        GameCard(
                            game = game,
                            onLaunch = { viewModel.launch(context, game) },
                            onChooseRunner = { viewModel.chooseRunner(game, it) },
                            onSetContainer = { viewModel.setWinlatorContainer(game, it) },
                            onRemove = { viewModel.remove(game) },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun GameCard(
    game: Game,
    onLaunch: () -> Unit,
    onChooseRunner: (String) -> Unit,
    onSetContainer: (Int) -> Unit,
    onRemove: () -> Unit,
) {
    val context = LocalContext.current
    val runner = game.runner
    val candidates = RunnerResolver.candidates(game.engine)
    var menuOpen by remember { mutableStateOf(false) }
    var editingContainer by remember { mutableStateOf(false) }
    if (editingContainer) {
        ContainerIdDialog(
            current = game.winlatorContainerId,
            onConfirm = { onSetContainer(it); editingContainer = false },
            onDismiss = { editingContainer = false },
        )
    }

    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(game.name, style = MaterialTheme.typography.titleMedium)
                    Text(
                        listOfNotNull(
                            game.engine.displayName,
                            game.executable,
                            game.playSeconds.takeIf { it > 0 }?.let { "已玩 ${formatDuration(it)}" },
                        ).joinToString(" · "),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                IconButton(onClick = onRemove) {
                    Icon(Icons.Default.Delete, contentDescription = "从库中移除")
                }
            }

            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Box {
                    AssistChip(
                        onClick = { if (candidates.size > 1 || runner == RunnerResolver.WINLATOR) menuOpen = true },
                        enabled = runner != null,
                        label = {
                            Text(
                                when {
                                    runner == null -> "无可用运行器"
                                    runner == RunnerResolver.WINLATOR -> "Winlator · 容器 ${game.winlatorContainerId}"
                                    else -> "${runner.displayName} · ${kindLabel(runner.kind)}"
                                },
                            )
                        },
                    )
                    DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                        candidates.forEach { candidate ->
                            val installed = RunnerLauncher.isInstalled(context, candidate)
                            DropdownMenuItem(
                                text = {
                                    Text(candidate.displayName + if (installed) "" else "（未安装）")
                                },
                                onClick = {
                                    menuOpen = false
                                    onChooseRunner(candidate.id)
                                },
                            )
                        }
                        if (runner == RunnerResolver.WINLATOR) {
                            DropdownMenuItem(
                                text = { Text("设置 Winlator 容器…") },
                                onClick = {
                                    menuOpen = false
                                    editingContainer = true
                                },
                            )
                        }
                    }
                }
                Box(Modifier.weight(1f))
                FilledTonalButton(onClick = onLaunch, enabled = runner != null) {
                    Icon(Icons.Default.PlayArrow, contentDescription = null)
                    Text("启动")
                }
            }
        }
    }
}

@Composable
private fun ContainerIdDialog(current: Int, onConfirm: (Int) -> Unit, onDismiss: () -> Unit) {
    var text by remember { mutableStateOf(current.toString()) }
    val value = text.toIntOrNull()?.takeIf { it > 0 }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Winlator 容器") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    "Winlator 按创建顺序给容器编号，第一个是 1。请先在 Winlator 里建好容器，再填对应的编号。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it.filter(Char::isDigit).take(4) },
                    label = { Text("容器编号") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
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
private fun ReceiveDialog(
    state: ReceiveState,
    onStart: () -> Unit,
    onStop: () -> Unit,
    onAnswer: (Boolean) -> Unit,
    onClose: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text("从电脑接收游戏") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                when (state) {
                    ReceiveState.Off -> Text(
                        "在电脑上打开 LocalSend，选中游戏文件夹，发送给本机。手机和电脑需要在同一个 Wi-Fi 下。",
                    )
                    is ReceiveState.Listening -> {
                        Text("等待发送… 在 LocalSend 里选择「${state.alias}」。")
                        Text(
                            "找不到设备时，可在 LocalSend 里手动输入地址：" + state.addresses.joinToString("、"),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    is ReceiveState.Asking -> Text(
                        "「${state.offer.senderAlias}」要发送《${state.offer.folderName}》：" +
                            "${state.offer.fileCount} 个文件，${formatSize(state.offer.totalBytes)}。接收吗？",
                    )
                    is ReceiveState.Receiving -> {
                        val progress = if (state.total > 0) state.received.toFloat() / state.total else 0f
                        Text("正在接收 ${state.fileName}")
                        LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth())
                        Text(
                            "${formatSize(state.received)} / ${formatSize(state.total)}",
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                    is ReceiveState.Error -> Text(state.message)
                }
            }
        },
        confirmButton = {
            when (state) {
                ReceiveState.Off, is ReceiveState.Error -> TextButton(onClick = onStart) { Text("开始接收") }
                is ReceiveState.Asking -> TextButton(onClick = { onAnswer(true) }) { Text("接收") }
                else -> TextButton(onClick = onStop) { Text("停止") }
            }
        },
        dismissButton = {
            if (state is ReceiveState.Asking) {
                TextButton(onClick = { onAnswer(false) }) { Text("拒绝") }
            } else {
                TextButton(onClick = onClose) { Text("关闭") }
            }
        },
    )
}

@Composable
private fun RunnerSetupDialog(setup: RunnerSetup, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    val runner = setup.runner
    val download = runner.download ?: return
    AlertDialog(
        onDismissRequest = {},
        title = { Text("需要安装 ${runner.displayName}") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                when (setup) {
                    is RunnerSetup.Confirm -> {
                        Text("运行这个游戏需要 ${runner.displayName} ${download.version}（${formatSize(download.sizeBytes)}）。")
                        Text(
                            "来源：${download.source}\n下载后会校验 SHA-256，再由系统请你确认安装。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    is RunnerSetup.Downloading -> {
                        Text("正在下载… ${(setup.progress * 100).toInt()}%")
                        LinearProgressIndicator(progress = { setup.progress }, modifier = Modifier.fillMaxWidth())
                    }
                    is RunnerSetup.Installing -> {
                        Text("下载完成，等待系统安装确认…")
                        LinearProgressIndicator(Modifier.fillMaxWidth())
                    }
                }
            }
        },
        confirmButton = {
            if (setup is RunnerSetup.Confirm) {
                TextButton(onClick = onConfirm) { Text("下载并安装") }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(if (setup is RunnerSetup.Confirm) "取消" else "放弃") }
        },
    )
}

private fun formatSize(bytes: Long): String =
    if (bytes >= 1L shl 30) "%.1f GB".format(bytes / 1024.0 / 1024.0 / 1024.0) else "%.0f MB".format(bytes / 1024.0 / 1024.0)

private fun kindLabel(kind: RunnerKind) = when (kind) {
    RunnerKind.BUILT_IN_WEBVIEW -> "内置"
    RunnerKind.NATIVE_INTERPRETER -> "原生"
    RunnerKind.WINE -> "Wine"
}
