package com.gal4mac.android

import android.graphics.Bitmap
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Info
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.gal4mac.core.Game
import com.gal4mac.core.Runner
import com.gal4mac.core.RunnerResolver
import kotlinx.coroutines.CancellationException

@Composable
fun GameDetailScreen(
    game: Game,
    allGames: List<Game>,
    viewModel: LibraryViewModel,
    onBack: () -> Unit,
    onPlay: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = LocalAppPalette.current
    val cover = rememberCover(game)
    val rawAccent = rememberCoverAccent(game, cover)
    val accent by animateColorAsState(rawAccent, tween(360), label = "detailAccent")

    BackHandler(onBack = onBack)

    var renaming by remember { mutableStateOf(false) }
    var removing by remember { mutableStateOf(false) }
    var steamMatching by remember { mutableStateOf(false) }
    var steamCloud by remember { mutableStateOf(false) }
    var managingSaves by remember { mutableStateOf(false) }

    var steamMeta by remember(game.steamAppId) { mutableStateOf<SteamGameMetadata?>(null) }
    var heroBanner by remember(game.steamAppId) { mutableStateOf<Bitmap?>(null) }
    var metaLoading by remember(game.steamAppId) { mutableStateOf(false) }

    LaunchedEffect(game.steamAppId) {
        val appId = game.steamAppId
        if (appId == null) {
            steamMeta = null
            heroBanner = null
            metaLoading = false
            return@LaunchedEffect
        }
        metaLoading = true
        val fetched = try {
            SteamMetadata.details(appId)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
        steamMeta = fetched
        metaLoading = false
        val url = fetched?.heroUrl ?: SteamMetadata.heroUrl(appId)
        heroBanner = SteamMetadata.loadImage(url, maxWidth = 1080)
    }

    val pickCover = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        val target = allGames.find { it.id == game.id } ?: game
        if (uri != null) viewModel.setCover(target, uri)
    }

    if (steamMatching) SteamMatchDialog(game, viewModel, onDismiss = { steamMatching = false })
    if (steamCloud) SteamCloudDialog(game, viewModel, onDismiss = { steamCloud = false })
    if (managingSaves) SaveManagerDialog(game, viewModel, onDismiss = { managingSaves = false })
    if (renaming) {
        RenameDialog(
            current = game.name,
            onConfirm = { viewModel.rename(game, it); renaming = false },
            onDismiss = { renaming = false },
        )
    }
    if (removing) {
        RemoveGameDialog(
            name = game.name,
            onConfirm = {
                removing = false
                viewModel.remove(game)
                onBack()
            },
            onDismiss = { removing = false },
        )
    }

    val runner = game.runner
    val candidates = remember(game.engine) { RunnerResolver.candidates(game.engine) }

    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
    ) {
        val wideLayout = maxWidth >= 760.dp

        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState()),
        ) {
            DetailHeroSection(
                game = game,
                cover = cover,
                heroBanner = heroBanner,
                steamMeta = steamMeta,
                accent = accent,
                onBack = onBack,
                onRemove = { removing = true },
            )

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 1060.dp)
                    .align(Alignment.CenterHorizontally)
                    .padding(horizontal = 20.dp, vertical = 16.dp)
                    .navigationBarsPadding(),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                PrimaryActionDock(
                    accent = accent,
                    steamLinked = game.steamAppId != null,
                    onPlay = onPlay,
                    onSaves = { managingSaves = true },
                    onChangeCover = { pickCover.launch("image/*") },
                    onRename = { renaming = true },
                    onSteamMatch = { steamMatching = true },
                )

                DetailMetricsRow(
                    game = game,
                    runner = runner,
                )

                if (wideLayout) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(16.dp),
                        verticalAlignment = Alignment.Top,
                    ) {
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(16.dp),
                        ) {
                            SteamSynopsisCard(
                                game = game,
                                meta = steamMeta,
                                loading = metaLoading,
                                onLinkSteam = { steamMatching = true },
                            )
                            StorageAndDangerSection(
                                game = game,
                                onRemove = { removing = true },
                            )
                        }
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(16.dp),
                        ) {
                            RuntimeConfigurationSection(
                                game = game,
                                candidates = candidates,
                                viewModel = viewModel,
                            )
                            DataAndSteamSection(
                                game = game,
                                onSaves = { managingSaves = true },
                                onSteamMatch = { steamMatching = true },
                                onSteamCloud = { steamCloud = true },
                            )
                        }
                    }
                } else {
                    SteamSynopsisCard(
                        game = game,
                        meta = steamMeta,
                        loading = metaLoading,
                        onLinkSteam = { steamMatching = true },
                    )
                    RuntimeConfigurationSection(
                        game = game,
                        candidates = candidates,
                        viewModel = viewModel,
                    )
                    DataAndSteamSection(
                        game = game,
                        onSaves = { managingSaves = true },
                        onSteamMatch = { steamMatching = true },
                        onSteamCloud = { steamCloud = true },
                    )
                    StorageAndDangerSection(
                        game = game,
                        onRemove = { removing = true },
                    )
                }

                Spacer(Modifier.height(18.dp))
            }
        }
    }
}

@Composable
private fun DetailHeroSection(
    game: Game,
    cover: Bitmap?,
    heroBanner: Bitmap?,
    steamMeta: SteamGameMetadata?,
    accent: Color,
    onBack: () -> Unit,
    onRemove: () -> Unit,
) {
    val bg = MaterialTheme.colorScheme.background
    val palette = LocalAppPalette.current
    val backdropBitmap = heroBanner ?: cover

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(310.dp),
    ) {
        if (backdropBitmap != null) {
            Image(
                bitmap = backdropBitmap.asImageBitmap(),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .fillMaxSize()
                    .then(
                        if (heroBanner == null && Build.VERSION.SDK_INT >= 31) Modifier.blur(26.dp)
                        else Modifier,
                    )
                    .alpha(if (palette.isDark) 0.56f else 0.34f),
            )
        } else {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(placeholderGradient(game))
                    .alpha(if (palette.isDark) 0.55f else 0.30f),
            )
        }

        // 上下渐隐+氛围光，保证顶部按钮与底部标题高对比可读
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        0.0f to bg.copy(alpha = 0.55f),
                        0.32f to accent.copy(alpha = if (palette.isDark) 0.16f else 0.10f),
                        0.72f to bg.copy(alpha = 0.80f),
                        1.0f to bg,
                    ),
                ),
        )

        // 顶部返回与快速移除栏
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(horizontal = 16.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Surface(
                onClick = onBack,
                shape = CircleShape,
                color = palette.glassElevated,
                border = BorderStroke(1.dp, palette.glassBorderStrong),
                modifier = Modifier.size(42.dp),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = AppIcons.ArrowBack,
                        contentDescription = "返回",
                        tint = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.size(20.dp),
                    )
                }
            }

            Surface(
                onClick = onRemove,
                shape = CircleShape,
                color = palette.glassElevated,
                border = BorderStroke(1.dp, palette.glassBorderStrong),
                modifier = Modifier.size(42.dp),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.Default.Delete,
                        contentDescription = "移除游戏",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(19.dp),
                    )
                }
            }
        }

        // 封面 + 标题信息区
        Row(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .fillMaxWidth()
                .widthIn(max = 1060.dp)
                .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalAlignment = Alignment.Bottom,
            horizontalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            GameCover(
                game = game,
                shape = RoundedCornerShape(18.dp),
                border = BorderStroke(1.5.dp, accent.copy(alpha = 0.72f)),
                modifier = Modifier
                    .width(108.dp)
                    .aspectRatio(3f / 4f)
                    .shadow(20.dp, RoundedCornerShape(18.dp), ambientColor = accent, spotColor = accent),
            )

            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(bottom = 4.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    EngineBadge(game.engine)
                    if (game.steamAppId != null) {
                        ConsolePill(
                            text = "Steam",
                            icon = AppIcons.Language,
                            containerColor = MaterialTheme.colorScheme.secondary.copy(alpha = 0.16f),
                            contentColor = MaterialTheme.colorScheme.secondary,
                            borderColor = MaterialTheme.colorScheme.secondary.copy(alpha = 0.35f),
                        )
                    }
                }

                Text(
                    text = game.name,
                    style = MaterialTheme.typography.headlineSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )

                val credits = listOfNotNull(
                    steamMeta?.developers?.takeIf { it.isNotEmpty() }?.joinToString(" · "),
                    steamMeta?.releaseDate,
                ).joinToString("  •  ")
                if (credits.isNotEmpty()) {
                    Text(
                        text = credits,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    val executable = game.executable
                    if (!executable.isNullOrBlank()) {
                        Text(
                            text = executable,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun PrimaryActionDock(
    accent: Color,
    steamLinked: Boolean,
    onPlay: () -> Unit,
    onSaves: () -> Unit,
    onChangeCover: () -> Unit,
    onRename: () -> Unit,
    onSteamMatch: () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        PlayPrimaryButton(
            onClick = onPlay,
            accentColor = accent,
            modifier = Modifier.fillMaxWidth(),
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            QuickActionTile(
                icon = AppIcons.Save,
                label = "存档",
                onClick = onSaves,
                modifier = Modifier.weight(1f),
            )
            QuickActionTile(
                icon = AppIcons.Image,
                label = "换封面",
                onClick = onChangeCover,
                modifier = Modifier.weight(1f),
            )
            QuickActionTile(
                icon = Icons.Default.Edit,
                label = "重命名",
                onClick = onRename,
                modifier = Modifier.weight(1f),
            )
            QuickActionTile(
                icon = AppIcons.Language,
                label = if (steamLinked) "Steam" else "关联",
                onClick = onSteamMatch,
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
private fun QuickActionTile(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = LocalAppPalette.current
    Surface(
        onClick = onClick,
        modifier = modifier,
        shape = RoundedCornerShape(14.dp),
        color = palette.glassSurface,
        contentColor = MaterialTheme.colorScheme.onSurface,
        border = BorderStroke(1.dp, palette.glassBorder),
    ) {
        Column(
            modifier = Modifier.padding(vertical = 10.dp, horizontal = 6.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(19.dp),
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun DetailMetricsRow(
    game: Game,
    runner: Runner?,
) {
    val palette = LocalAppPalette.current
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        DetailMetricBox(
            label = "累计时长",
            value = if (game.playSeconds > 0) formatDuration(game.playSeconds) else "未游玩",
            accentColor = MaterialTheme.colorScheme.primary,
            modifier = Modifier.weight(1f),
        )
        DetailMetricBox(
            label = "最近游玩",
            value = formatLastPlayed(game.lastPlayed) ?: "首次等待中",
            accentColor = MaterialTheme.colorScheme.secondary,
            modifier = Modifier.weight(1f),
        )
        DetailMetricBox(
            label = "运行环境",
            value = runner?.displayName ?: "暂不支持",
            accentColor = if (runner != null) palette.success else palette.warning,
            modifier = Modifier.weight(1f),
        )
    }
}

@Composable
private fun DetailMetricBox(
    label: String,
    value: String,
    accentColor: Color,
    modifier: Modifier = Modifier,
) {
    ConsolePanel(
        modifier = modifier,
        shape = RoundedCornerShape(16.dp),
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
            )
            Text(
                text = value,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = accentColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun SteamSynopsisCard(
    game: Game,
    meta: SteamGameMetadata?,
    loading: Boolean,
    onLinkSteam: () -> Unit,
) {
    var expanded by rememberSaveable(game.id) { mutableStateOf(false) }

    SectionHeading(title = "作品介绍")
    ConsolePanel(shape = RoundedCornerShape(18.dp)) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            when {
                game.steamAppId == null -> {
                    Text(
                        text = "尚未关联 Steam 作品信息",
                        style = MaterialTheme.typography.titleSmall,
                    )
                    Text(
                        text = "关联后可自动获取高清封面海报、开发商、发行日期、作品简介与 Steam 云存档同步。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    TextButton(
                        onClick = onLinkSteam,
                        contentPadding = androidx.compose.foundation.layout.PaddingValues(0.dp),
                    ) {
                        Icon(AppIcons.Sparkles, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("立即匹配 Steam 作品")
                    }
                }

                loading && meta == null -> {
                    BusyIndicatorRow("正在读取 Steam 作品详情…")
                }

                meta?.description.isNullOrBlank() -> {
                    Text(
                        text = "已关联 Steam App #${game.steamAppId}",
                        style = MaterialTheme.typography.titleSmall,
                    )
                    Text(
                        text = "未能加载简介（可能是离线状态或商店暂无中文介绍）。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                else -> {
                    Text(
                        text = meta?.description.orEmpty(),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.9f),
                        maxLines = if (expanded) Int.MAX_VALUE else 4,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if ((meta?.description?.length ?: 0) > 120) {
                        TextButton(
                            onClick = { expanded = !expanded },
                            contentPadding = androidx.compose.foundation.layout.PaddingValues(0.dp),
                        ) {
                            Text(if (expanded) "收起简介" else "展开全文")
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun RuntimeConfigurationSection(
    game: Game,
    candidates: List<Runner>,
    viewModel: LibraryViewModel,
) {
    val palette = LocalAppPalette.current
    val runner = game.runner

    SectionHeading(
        title = "运行设置",
        trailing = runner?.displayName ?: "未识别",
    )
    ActionGroup {
        if (candidates.size > 1) {
            candidates.forEachIndexed { index, candidate ->
                if (index > 0) {
                    HorizontalDivider(
                        color = palette.glassBorder,
                        modifier = Modifier.padding(horizontal = 14.dp),
                    )
                }
                val selected = candidate.id == runner?.id
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable(role = Role.RadioButton) {
                            viewModel.chooseRunner(game, candidate.id)
                        }
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    RadioButton(selected = selected, onClick = null)
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = runnerLabel(candidate, index == 0),
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                        )
                        Text(
                            text = when (candidate) {
                                RunnerResolver.RUNTIME -> "使用内置 Winlator 运行，兼容性最好"
                                RunnerResolver.TYRANO_WEBVIEW -> "使用内置网页播放器直接打开 HTML5"
                                else -> "已内置 · 可直接启动"
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    if (selected) {
                        Icon(
                            imageVector = Icons.Default.CheckCircle,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
            }
        }

        if (runner == RunnerResolver.RUNTIME) {
            if (candidates.size > 1) {
                HorizontalDivider(
                    color = palette.glassBorder,
                    modifier = Modifier.padding(horizontal = 14.dp),
                )
            }
            Column(
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = "Wine 语言环境",
                    style = MaterialTheme.typography.titleSmall,
                )
                Text(
                    text = "老式日文/简中游戏文字乱码时可在此切换。建议在首次开始游戏前设置。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                LocaleSelector(
                    selected = game.locale,
                    onSelect = { locale -> viewModel.updateGame(game) { it.copy(locale = locale) } },
                )
            }
        } else if (candidates.isEmpty()) {
            Column(
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    text = "未能识别游戏引擎",
                    style = MaterialTheme.typography.titleSmall,
                )
                Text(
                    text = "请确认游戏目录内包含可执行程序或网页入口，再重新扫描导入。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun DataAndSteamSection(
    game: Game,
    onSaves: () -> Unit,
    onSteamMatch: () -> Unit,
    onSteamCloud: () -> Unit,
) {
    val palette = LocalAppPalette.current
    SectionHeading(title = "存档与云同步")
    ActionGroup {
        ActionRow(
            icon = AppIcons.Save,
            title = "本地存档备份与还原",
            subtitle = "导出 ZIP 备份或恢复历史时间点存档",
            trailing = {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            },
            onClick = onSaves,
        )
        HorizontalDivider(color = palette.glassBorder, modifier = Modifier.padding(horizontal = 14.dp))
        ActionRow(
            icon = AppIcons.Language,
            iconTint = MaterialTheme.colorScheme.secondary,
            title = "Steam 作品关联",
            subtitle = game.steamAppId?.let { "已绑定 App #$it（点此重新匹配）" } ?: "搜索并匹配封面、简介与云存档",
            trailing = {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            },
            onClick = onSteamMatch,
        )
        if (game.steamAppId != null) {
            HorizontalDivider(color = palette.glassBorder, modifier = Modifier.padding(horizontal = 14.dp))
            ActionRow(
                icon = AppIcons.CloudDownload,
                iconTint = MaterialTheme.colorScheme.secondary,
                title = "Steam 云存档",
                subtitle = "查看并导入云端保存的进度文件",
                trailing = {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                },
                onClick = onSteamCloud,
            )
        }
    }
}

@Composable
private fun StorageAndDangerSection(
    game: Game,
    onRemove: () -> Unit,
) {
    val palette = LocalAppPalette.current
    SectionHeading(title = "文件位置与管理")
    ActionGroup {
        ActionRow(
            icon = AppIcons.Folder,
            title = "游戏目录",
            subtitle = buildString {
                append(game.location)
                if (!game.executable.isNullOrBlank()) {
                    append("\n启动文件：")
                    append(game.executable)
                }
            },
            trailing = {
                Icon(
                    imageVector = Icons.Default.Info,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.65f),
                    modifier = Modifier.size(18.dp),
                )
            },
        )
        HorizontalDivider(color = palette.glassBorder, modifier = Modifier.padding(horizontal = 14.dp))
        ActionRow(
            icon = Icons.Default.Delete,
            iconTint = palette.danger,
            title = "从游戏库移除",
            titleColor = palette.danger,
            subtitle = "只删除启动器记录，不会清除存储里的游戏文件",
            onClick = onRemove,
        )
    }
}
