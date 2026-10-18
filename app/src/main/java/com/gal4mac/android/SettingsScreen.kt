package com.gal4mac.android

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

/** 设置：游戏库位置、Steam 账户、运行环境、关于。与 Gal4Mac 的设置页相同的分组。 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(viewModel: LibraryViewModel) {
    val context = LocalContext.current
    val roots by remember { LibraryFolders.roots(context) }.collectAsState()
    val scanning by LibraryFolders.scanning.collectAsState()
    val games by viewModel.games.collectAsState()
    val message by viewModel.messages.collectAsState()
    val snackbar = remember { SnackbarHostState() }
    var hasPermission by remember { mutableStateOf(LibraryFolders.hasStoragePermission(context)) }
    var removing by remember { mutableStateOf<LibraryRoot?>(null) }
    /** 授权后要做的事：添加文件夹后扫描，或直接扫描。 */
    var afterPermission by remember { mutableStateOf<(() -> Unit)?>(null) }

    // 游戏库页面不在时，提示显示在这里。
    LaunchedEffect(message) {
        message?.let {
            snackbar.showSnackbar(it)
            viewModel.consumeMessage()
        }
    }

    val askPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        hasPermission = LibraryFolders.hasStoragePermission(context)
        val next = afterPermission
        afterPermission = null
        if (hasPermission) next?.invoke() else viewModel.showMessage("没有存储权限，无法读取游戏库文件夹")
    }
    fun scanWithPermission() {
        if (LibraryFolders.hasStoragePermission(context)) {
            LibraryFolders.scan(context, viewModel)
        } else {
            afterPermission = { LibraryFolders.scan(context, viewModel) }
            askPermission.launch(LibraryFolders.storagePermissions)
        }
    }
    val pickRoot = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        if (LibraryFolders.add(context, uri)) scanWithPermission() else viewModel.showMessage("这个文件夹已经添加过了")
    }

    removing?.let { root ->
        AlertDialog(
            onDismissRequest = { removing = null },
            title = { Text("移除这个文件夹？") },
            text = { Text("以后不再从「${root.name}」里查找新游戏。已经加入游戏库的游戏和文件都会保留。") },
            confirmButton = {
                TextButton(onClick = {
                    LibraryFolders.remove(context, root, games)
                    removing = null
                }) { Text("移除") }
            },
            dismissButton = { TextButton(onClick = { removing = null }) { Text("取消") } },
        )
    }

    val scrollBehavior = TopAppBarDefaults.pinnedScrollBehavior()
    Scaffold(
        modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        contentWindowInsets = WindowInsets.safeDrawing,
        topBar = {
            TopAppBar(title = { Text("设置", fontWeight = FontWeight.Bold) }, scrollBehavior = scrollBehavior)
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
            LazyColumn(
                modifier = Modifier.widthIn(max = 720.dp).fillMaxWidth(),
                contentPadding = PaddingValues(
                    start = 16.dp,
                    end = 16.dp,
                    top = padding.calculateTopPadding() + 8.dp,
                    bottom = padding.calculateBottomPadding() + 32.dp,
                ),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                item { SectionHeader("游戏库位置") }
                item {
                    LibraryRootsCard(
                        roots = roots,
                        scanning = scanning,
                        hasPermission = hasPermission,
                        onAdd = { pickRoot.launch(null) },
                        onScan = ::scanWithPermission,
                        onRemove = { removing = it },
                        onGrant = {
                            afterPermission = { if (roots.isNotEmpty()) LibraryFolders.scan(context, viewModel) }
                            askPermission.launch(LibraryFolders.storagePermissions)
                        },
                    )
                }

                item { SectionHeader("Steam 账户") }
                item { SteamAccountSection() }

                item { SectionHeader("运行环境") }
                item {
                    SettingsCard {
                        SettingsRow(
                            icon = Icons.Default.Settings,
                            title = "游戏环境设置（高级）",
                            detail = "调整电脑版游戏的画面、操控和运行环境",
                            onClick = { RunnerLauncher.openWineSettings(context) },
                        )
                        HorizontalDivider(Modifier.padding(start = 72.dp))
                        SettingsRow(
                            icon = AppIcons.Computer,
                            title = "从电脑接收游戏",
                            detail = "在「游戏库」点右上角的电脑图标，电脑和手机连同一个 Wi‑Fi，按提示把游戏文件夹拖过来即可",
                        )
                    }
                }

                item { SectionHeader("关于") }
                item { AboutCard() }
            }
        }
    }
}

@Composable
private fun LibraryRootsCard(
    roots: List<LibraryRoot>,
    scanning: Boolean,
    hasPermission: Boolean,
    onAdd: () -> Unit,
    onScan: () -> Unit,
    onRemove: (LibraryRoot) -> Unit,
    onGrant: () -> Unit,
) {
    SettingsCard {
        Text(
            "把存放游戏的文件夹加进来，里面的每个游戏都会自动加入游戏库；以后放进新游戏，点「重新扫描」即可。",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 8.dp),
        )
        if (roots.isEmpty()) {
            Row(
                Modifier
                    .padding(horizontal = 16.dp, vertical = 8.dp)
                    .fillMaxWidth()
                    .clip(MaterialTheme.shapes.medium)
                    .background(MaterialTheme.colorScheme.surfaceContainer)
                    .padding(16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(AppIcons.Folder, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.width(12.dp))
                Text(
                    "还没有添加文件夹",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        roots.forEach { root ->
            ListItem(
                headlineContent = { Text(root.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                supportingContent = { Text(root.displayPath, maxLines = 2, overflow = TextOverflow.Ellipsis) },
                leadingContent = { IconBadge(AppIcons.Folder) },
                trailingContent = {
                    IconButton(onClick = { onRemove(root) }) {
                        Icon(Icons.Default.Close, contentDescription = "移除")
                    }
                },
                colors = ListItemDefaults.colors(containerColor = Color.Transparent),
            )
        }
        if (roots.isNotEmpty() && !hasPermission) {
            Row(
                Modifier
                    .padding(horizontal = 16.dp, vertical = 4.dp)
                    .fillMaxWidth()
                    .clip(MaterialTheme.shapes.medium)
                    .background(MaterialTheme.colorScheme.errorContainer)
                    .padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Default.Warning, contentDescription = null, tint = MaterialTheme.colorScheme.onErrorContainer)
                Spacer(Modifier.width(12.dp))
                Text(
                    "需要允许访问手机存储，才能读取这些文件夹",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onErrorContainer,
                    modifier = Modifier.weight(1f),
                )
                TextButton(onClick = onGrant) { Text("允许") }
            }
        }
        Row(
            Modifier.padding(16.dp).fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            FilledTonalButton(onClick = onAdd, modifier = Modifier.weight(1f)) {
                Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text("添加文件夹")
            }
            OutlinedButton(onClick = onScan, enabled = roots.isNotEmpty() && !scanning, modifier = Modifier.weight(1f)) {
                if (scanning) {
                    CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                } else {
                    Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                }
                Spacer(Modifier.width(8.dp))
                Text(if (scanning) "正在扫描" else "重新扫描")
            }
        }
    }
}

@Composable
private fun AboutCard() {
    val context = LocalContext.current
    val (label, version) = remember {
        val label = context.applicationInfo.loadLabel(context.packageManager).toString()
        val version = runCatching {
            context.packageManager.getPackageInfo(context.packageName, 0).versionName
        }.getOrNull() ?: "未知"
        label to version
    }
    SettingsCard {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier
                    .size(56.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .background(
                        Brush.linearGradient(
                            listOf(MaterialTheme.colorScheme.primaryContainer, MaterialTheme.colorScheme.secondaryContainer),
                        ),
                    ),
                contentAlignment = Alignment.Center,
            ) {
                Icon(AppIcons.Gamepad, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(32.dp))
            }
            Spacer(Modifier.width(16.dp))
            Column {
                Text(label, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                Text("版本 $version", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        HorizontalDivider(Modifier.padding(start = 72.dp))
        SettingsRow(
            icon = Icons.Default.Info,
            title = "开源说明",
            detail = "基于 Winlator 与 Wine，开源协议 GPL-3.0",
        )
    }
}

// ---------- 通用组件 ----------

@Composable
private fun SectionHeader(title: String) {
    Text(
        title,
        style = MaterialTheme.typography.titleSmall,
        fontWeight = FontWeight.SemiBold,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(start = 8.dp, top = 16.dp, bottom = 4.dp),
    )
}

@Composable
private fun SettingsCard(content: @Composable () -> Unit) {
    Surface(
        shape = MaterialTheme.shapes.extraLarge,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column { content() }
    }
}

@Composable
private fun IconBadge(icon: ImageVector) {
    Box(
        Modifier.size(40.dp).clip(CircleShape).background(MaterialTheme.colorScheme.secondaryContainer),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.onSecondaryContainer, modifier = Modifier.size(22.dp))
    }
}

@Composable
private fun SettingsRow(icon: ImageVector, title: String, detail: String? = null, onClick: (() -> Unit)? = null) {
    ListItem(
        headlineContent = { Text(title) },
        supportingContent = detail?.let { { Text(it) } },
        leadingContent = { IconBadge(icon) },
        trailingContent = onClick?.let {
            { Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null) }
        },
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        modifier = if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier,
    )
}
