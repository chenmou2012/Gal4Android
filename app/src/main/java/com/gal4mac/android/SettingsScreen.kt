package com.gal4mac.android

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** 设置页面：外观主题、游戏库位置、Steam 账户、传游戏与运行环境、关于。 */
@Composable
fun SettingsScreen(
    viewModel: LibraryViewModel,
    receiveActive: Boolean,
    bottomContentPadding: Dp,
    onOpenReceive: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val palette = LocalAppPalette.current
    val themeMode by ThemeSettings.mode.collectAsState()
    remember(context) { FpsHudSettings.init(context); true }
    val showFpsHud by FpsHudSettings.enabled.collectAsState()
    val roots by remember { LibraryFolders.roots(context) }.collectAsState()
    val scanning by LibraryFolders.scanning.collectAsState()
    val games by viewModel.games.collectAsState()
    var hasPermission by remember { mutableStateOf(LibraryFolders.hasStoragePermission(context)) }
    var removing by remember { mutableStateOf<LibraryRoot?>(null) }
    var afterPermission by remember { mutableStateOf<(() -> Unit)?>(null) }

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
        ConsoleDialog(
            onDismissRequest = { removing = null },
            title = "移除这个文件夹？",
            icon = Icons.Default.Delete,
            iconTint = palette.danger,
            buttons = {
                TextButton(onClick = { removing = null }) { Text("取消") }
                TextButton(onClick = {
                    LibraryFolders.remove(context, root, games)
                    removing = null
                }) {
                    Text("移除", color = palette.danger)
                }
            },
        ) {
            Text(
                text = "以后不再从「${root.name}」里自动扫描新游戏。已经加入游戏库的作品与存储文件均会保留。",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }

    Column(modifier = modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "设置",
                style = MaterialTheme.typography.headlineMedium,
                color = MaterialTheme.colorScheme.onSurface,
            )
        }

        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            contentAlignment = Alignment.TopCenter,
        ) {
            LazyColumn(
                modifier = Modifier
                    .widthIn(max = 760.dp)
                    .fillMaxWidth(),
                contentPadding = PaddingValues(
                    start = 16.dp,
                    end = 16.dp,
                    top = 2.dp,
                    bottom = bottomContentPadding + 16.dp,
                ),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                item {
                    SectionHeading(title = "界面外观", trailing = themeMode.label)
                    Spacer(Modifier.height(6.dp))
                    ThemeModeCard(
                        selected = themeMode,
                        onSelect = { ThemeSettings.set(context, it) },
                    )
                }

                item {
                    SectionHeading(title = "游戏库位置", trailing = "${roots.size} 个目录")
                    Spacer(Modifier.height(6.dp))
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

                item {
                    SectionHeading(title = "Steam 账户")
                    Spacer(Modifier.height(6.dp))
                    SteamAccountSection()
                }

                item {
                    SectionHeading(title = "无线传输与运行环境")
                    Spacer(Modifier.height(6.dp))
                    ActionGroup {
                        ActionRow(
                            icon = AppIcons.Computer,
                            iconTint = if (receiveActive) palette.success else MaterialTheme.colorScheme.primary,
                            title = "从电脑传游戏 (LocalSend)",
                            subtitle = "手机和电脑连同一 Wi‑Fi，把游戏压缩包或文件夹隔空拖过来",
                            trailing = {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    if (receiveActive) {
                                        ConsolePill(
                                            text = "接收中",
                                            containerColor = palette.successContainer,
                                            contentColor = palette.success,
                                            borderColor = palette.success.copy(alpha = 0.35f),
                                        )
                                    }
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            },
                            onClick = onOpenReceive,
                        )
                        HorizontalDivider(color = palette.glassBorder, modifier = Modifier.padding(horizontal = 14.dp))
                        ActionRow(
                            icon = AppIcons.Gamepad,
                            title = "左上角显示实时帧数 (FPS)",
                            subtitle = "在游戏画面左上角显示实时帧率，也可在游戏内四指呼出菜单切换",
                            trailing = {
                                Switch(
                                    checked = showFpsHud,
                                    onCheckedChange = { FpsHudSettings.set(context, it) },
                                )
                            },
                            onClick = { FpsHudSettings.set(context, !showFpsHud) },
                        )
                        HorizontalDivider(color = palette.glassBorder, modifier = Modifier.padding(horizontal = 14.dp))
                        ActionRow(
                            icon = Icons.Default.Settings,
                            title = "Wine 全局运行环境设置",
                            subtitle = "打开内置 Winlator 面板，调整图形驱动、虚拟手柄与全局容器",
                            trailing = {
                                Icon(
                                    imageVector = AppIcons.OpenInNew,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(18.dp),
                                )
                            },
                            onClick = { RunnerLauncher.openWineSettings(context) },
                        )
                    }
                }

                item {
                    SectionHeading(title = "关于")
                    Spacer(Modifier.height(6.dp))
                    AboutCard()
                }
            }
        }
    }
}

@Composable
private fun ThemeModeCard(
    selected: ThemeMode,
    onSelect: (ThemeMode) -> Unit,
) {
    val palette = LocalAppPalette.current
    ConsolePanel(shape = RoundedCornerShape(18.dp)) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                text = "选择主题风格",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLowest.copy(alpha = if (palette.isDark) 0.7f else 1f),
                border = BorderStroke(1.dp, palette.glassBorder),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier.padding(4.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    ThemeModeOption(
                        mode = ThemeMode.DARK,
                        icon = AppIcons.DarkMode,
                        selected = selected == ThemeMode.DARK,
                        onClick = { onSelect(ThemeMode.DARK) },
                        modifier = Modifier.weight(1f),
                    )
                    ThemeModeOption(
                        mode = ThemeMode.LIGHT,
                        icon = AppIcons.LightMode,
                        selected = selected == ThemeMode.LIGHT,
                        onClick = { onSelect(ThemeMode.LIGHT) },
                        modifier = Modifier.weight(1f),
                    )
                    ThemeModeOption(
                        mode = ThemeMode.SYSTEM,
                        icon = AppIcons.AutoMode,
                        selected = selected == ThemeMode.SYSTEM,
                        onClick = { onSelect(ThemeMode.SYSTEM) },
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }
    }
}

@Composable
private fun ThemeModeOption(
    mode: ThemeMode,
    icon: ImageVector,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val bg by animateColorAsState(
        if (selected) MaterialTheme.colorScheme.primary else Color.Transparent,
        label = "themeBg",
    )
    val fg by animateColorAsState(
        if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
        label = "themeFg",
    )
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(10.dp))
            .background(bg)
            .clickable(onClick = onClick)
            .padding(vertical = 10.dp, horizontal = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(5.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(imageVector = icon, contentDescription = null, tint = fg, modifier = Modifier.size(16.dp))
        Text(
            text = mode.label,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.SemiBold,
            color = fg,
            maxLines = 1,
        )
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
    val palette = LocalAppPalette.current
    ConsolePanel(shape = RoundedCornerShape(18.dp)) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(
                text = "将存放游戏的根目录加入这里，后续新增作品点“重新扫描”即可自动识别。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            if (roots.isEmpty()) {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    border = BorderStroke(1.dp, palette.glassBorder),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier.padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Icon(AppIcons.Folder, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(
                            text = "还没有添加游戏库文件夹",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    roots.forEach { root ->
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerLow,
                            border = BorderStroke(1.dp, palette.glassBorder),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Row(
                                modifier = Modifier.padding(start = 12.dp, top = 10.dp, bottom = 10.dp, end = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                IconBadge(icon = AppIcons.Folder, size = 36.dp, iconSize = 18.dp)
                                Column(
                                    modifier = Modifier.weight(1f),
                                    verticalArrangement = Arrangement.spacedBy(2.dp),
                                ) {
                                    Text(
                                        text = root.name,
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Text(
                                        text = root.displayPath,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                IconButton(onClick = { onRemove(root) }) {
                                    Icon(Icons.Default.Close, contentDescription = "移除")
                                }
                            }
                        }
                    }
                }
            }

            if (roots.isNotEmpty() && !hasPermission) {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = palette.warningContainer,
                    border = BorderStroke(1.dp, palette.warning.copy(alpha = 0.35f)),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Icon(Icons.Default.Warning, contentDescription = null, tint = palette.warning)
                        Text(
                            text = "需要访问手机存储权限才能读取这些目录",
                            style = MaterialTheme.typography.bodySmall,
                            color = palette.warning,
                            modifier = Modifier.weight(1f),
                        )
                        TextButton(onClick = onGrant) { Text("去授权") }
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Button(
                    onClick = onAdd,
                    shape = RoundedCornerShape(13.dp),
                    modifier = Modifier
                        .weight(1f)
                        .height(42.dp),
                ) {
                    Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(17.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("添加文件夹", style = MaterialTheme.typography.labelLarge)
                }
                OutlinedButton(
                    onClick = onScan,
                    enabled = roots.isNotEmpty() && !scanning,
                    shape = RoundedCornerShape(13.dp),
                    border = BorderStroke(1.dp, palette.glassBorderStrong),
                    modifier = Modifier
                        .weight(1f)
                        .height(42.dp),
                ) {
                    if (scanning) {
                        CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                    } else {
                        Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(17.dp))
                    }
                    Spacer(Modifier.width(6.dp))
                    Text(if (scanning) "正在扫描" else "重新扫描", style = MaterialTheme.typography.labelLarge)
                }
            }
        }
    }
}

@Composable
private fun AboutCard() {
    val context = LocalContext.current
    val palette = LocalAppPalette.current
    val (label, version) = remember {
        val label = context.applicationInfo.loadLabel(context.packageManager).toString()
        val version = runCatching {
            context.packageManager.getPackageInfo(context.packageName, 0).versionName
        }.getOrNull() ?: "未知"
        label to version
    }

    ActionGroup {
        Row(
            modifier = Modifier.padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(52.dp)
                    .clip(RoundedCornerShape(15.dp))
                    .background(
                        Brush.linearGradient(
                            listOf(
                                MaterialTheme.colorScheme.primary.copy(alpha = 0.28f),
                                MaterialTheme.colorScheme.secondary.copy(alpha = 0.24f),
                            ),
                        ),
                    ),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = AppIcons.Gamepad,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(28.dp),
                )
            }
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(label, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                Text("版本 $version", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        HorizontalDivider(color = palette.glassBorder, modifier = Modifier.padding(horizontal = 14.dp))
        ActionRow(
            icon = Icons.Default.Info,
            title = "开源说明",
            subtitle = "基于 Winlator 与 Wine，开源协议 GPL-3.0",
        )
    }
}
