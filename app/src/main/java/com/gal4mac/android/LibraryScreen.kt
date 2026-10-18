package com.gal4mac.android

import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.material3.ProvideTextStyle
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LargeTopAppBar
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.gal4mac.core.Game
import com.gal4mac.core.RunnerResolver
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** 游戏库主界面：封面网格 + 详情面板。 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LibraryScreen(viewModel: LibraryViewModel = viewModel()) {
    val allGames by viewModel.games.collectAsState()
    val importer: ImportViewModel = viewModel()
    val importing by viewModel.importing.collectAsState()
    val message by viewModel.messages.collectAsState()
    val runnerSetup by viewModel.runnerSetup.collectAsState()
    val receiveState by ReceiveHub.state.collectAsState()
    val snackbar = remember { SnackbarHostState() }
    // 启动运行器需要 Activity 作为 context。
    val context = LocalContext.current

    var showReceive by rememberSaveable { mutableStateOf(false) }
    var selectedId by rememberSaveable { mutableStateOf<String?>(null) }
    var coverTargetId by rememberSaveable { mutableStateOf<String?>(null) }
    // 封面轮播（默认）或网格，记住用户的选择。
    val prefs = remember { context.getSharedPreferences("ui", android.content.Context.MODE_PRIVATE) }
    var gridView by remember { mutableStateOf(prefs.getBoolean("grid_view", false)) }
    var showAddSheet by rememberSaveable { mutableStateOf(false) }
    var showLinkDialog by rememberSaveable { mutableStateOf(false) }
    var searching by rememberSaveable { mutableStateOf(false) }
    var query by rememberSaveable { mutableStateOf("") }
    val games = remember(allGames, query) {
        val text = query.trim()
        if (text.isEmpty()) allGames else allGames.filter { it.name.contains(text, ignoreCase = true) }
    }

    val pickFolder = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        uri?.let(viewModel::importTree)
    }
    // 分卷压缩包需要一次选中多个文件；很多文件管理器认不出 7z 的类型，所以不限制类型。
    val pickArchive = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isNotEmpty()) importer.importArchives(uris)
    }
    val pickCover = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        val game = games.find { it.id == coverTargetId }
        if (uri != null && game != null) viewModel.setCover(game, uri)
        coverTargetId = null
    }
    val askNotifications = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        viewModel.startReceiving()
    }

    // 启动时在后台扫描游戏库文件夹，只添加新游戏。
    LaunchedEffect(Unit) { LibraryFolders.autoScan(context, viewModel) }
    BackHandler(enabled = searching) {
        searching = false
        query = ""
    }

    LaunchedEffect(message) {
        message?.let {
            snackbar.showSnackbar(it)
            viewModel.consumeMessage()
        }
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

    if (showAddSheet) {
        AddGameSheet(
            onPickFolder = { pickFolder.launch(null) },
            onPickArchive = { pickArchive.launch(arrayOf("*/*")) },
            onLink = { showLinkDialog = true },
            onReceive = { showReceive = true },
            onDismiss = { showAddSheet = false },
        )
    }
    if (showLinkDialog) {
        DownloadLinkDialog(
            onConfirm = {
                showLinkDialog = false
                importer.importLink(it)
            },
            onDismiss = { showLinkDialog = false },
        )
    }
    ImportFlowDialog(importer, viewModel)

    runnerSetup?.let { setup ->
        RunnerSetupDialog(
            setup = setup,
            onConfirm = viewModel::installRunner,
            onDismiss = viewModel::cancelRunnerSetup,
        )
    }

    allGames.find { it.id == selectedId }?.let { game ->
        GameDetailSheet(
            game = game,
            viewModel = viewModel,
            onPlay = {
                selectedId = null
                viewModel.launch(context, game)
            },
            onChangeCover = {
                coverTargetId = game.id
                pickCover.launch("image/*")
            },
            onRemoved = { selectedId = null },
            onDismiss = { selectedId = null },
        )
    }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val carousel = !gridView && games.isNotEmpty()
        val noMatches = allGames.isNotEmpty() && games.isEmpty()
        // 横屏手机高度有限、以及轮播视图（需要纵向空间放大卡片），用普通标题栏；其余用大标题栏。
        val landscapeCompact = maxHeight < 480.dp
        val compactHeight = maxHeight < 480.dp || carousel
        val wide = maxWidth >= 600.dp
        val scrollBehavior = if (compactHeight || searching) {
            TopAppBarDefaults.pinnedScrollBehavior()
        } else {
            TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
        }
        val gridState = rememberLazyGridState()
        val atTop by remember { derivedStateOf { gridState.firstVisibleItemIndex == 0 } }

        Scaffold(
            modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
            contentWindowInsets = WindowInsets.safeDrawing,
            // 轮播视图的背景是模糊封面，标题栏和容器透明。
            containerColor = if (carousel) Color.Transparent else MaterialTheme.colorScheme.background,
            topBar = {
                Column {
                    val title = @Composable {
                        if (searching) {
                            SearchField(
                                query = query,
                                onQueryChange = { query = it },
                                onClose = {
                                    searching = false
                                    query = ""
                                },
                            )
                        } else {
                            Text("我的游戏", fontWeight = FontWeight.Bold)
                        }
                    }
                    val actions = @Composable {
                        if (allGames.isNotEmpty() && !searching) {
                            IconButton(onClick = { searching = true }) {
                                Icon(Icons.Default.Search, contentDescription = "搜索游戏")
                            }
                        }
                        if (games.isNotEmpty()) {
                            IconButton(onClick = {
                                gridView = !gridView
                                prefs.edit().putBoolean("grid_view", gridView).apply()
                            }) {
                                Icon(
                                    if (gridView) AppIcons.ViewCarousel else AppIcons.ViewGrid,
                                    contentDescription = if (gridView) "封面轮播" else "全部游戏网格",
                                )
                            }
                        }
                        if (!searching) {
                            LibraryActions(
                                onReceive = { showReceive = true },
                                onWineSettings = { RunnerLauncher.openWineSettings(context) },
                            )
                        }
                    }
                    if (carousel && !searching && landscapeCompact) {
                        // 横屏轮播：卡片一直延伸到状态栏下方。用不拦截触摸的普通一行代替 TopAppBar
                        // （TopAppBar 整行都会吃掉点击），只有图标按钮可点，卡片顶部仍能点开详情。
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))
                                .height(56.dp)
                                .padding(start = 16.dp, end = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            ProvideTextStyle(MaterialTheme.typography.titleLarge) { title() }
                            Spacer(Modifier.weight(1f))
                            actions()
                        }
                    } else if (compactHeight || searching) {
                        TopAppBar(
                            title = title,
                            actions = { actions() },
                            scrollBehavior = scrollBehavior,
                            colors = if (carousel) {
                                TopAppBarDefaults.topAppBarColors(containerColor = Color.Transparent, scrolledContainerColor = Color.Transparent)
                            } else {
                                TopAppBarDefaults.topAppBarColors()
                            },
                        )
                    } else {
                        LargeTopAppBar(title = title, actions = { actions() }, scrollBehavior = scrollBehavior)
                    }
                    if (importing) LinearProgressIndicator(Modifier.fillMaxWidth())
                }
            },
            snackbarHost = { SnackbarHost(snackbar) },
            floatingActionButton = {
                if (allGames.isNotEmpty() && !searching) {
                    ExtendedFloatingActionButton(
                        onClick = { showAddSheet = true },
                        expanded = atTop && !carousel,
                        icon = { Icon(Icons.Default.Add, contentDescription = null) },
                        text = { Text("添加游戏") },
                    )
                }
            },
        ) { padding ->
            if (noMatches) {
                NoSearchResults(query = query.trim(), modifier = Modifier.padding(padding), onClear = { query = "" })
            } else if (games.isEmpty()) {
                EmptyLibrary(
                    modifier = Modifier.padding(padding),
                    onPickFolder = { pickFolder.launch(null) },
                    onReceive = { showReceive = true },
                    onMore = { showAddSheet = true },
                )
            } else if (carousel) {
                GameCarousel(
                    games = games,
                    padding = padding,
                    onOpen = { selectedId = it.id },
                    onPlay = { viewModel.launch(context, it) },
                )
            } else {
                GameGrid(
                    games = games,
                    padding = padding,
                    sidePadding = if (wide) 24.dp else 16.dp,
                    gridState = gridState,
                    showContinue = query.isBlank(),
                    onOpen = { selectedId = it.id },
                    onPlay = { viewModel.launch(context, it) },
                )
            }
        }
    }
}

@Composable
private fun LibraryActions(onReceive: () -> Unit, onWineSettings: () -> Unit) {
    var menuOpen by remember { mutableStateOf(false) }
    IconButton(onClick = onReceive) {
        Icon(AppIcons.Computer, contentDescription = "从电脑传输")
    }
    Box {
        IconButton(onClick = { menuOpen = true }) {
            Icon(Icons.Default.MoreVert, contentDescription = "更多")
        }
        DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
            DropdownMenuItem(
                leadingIcon = { Icon(Icons.Default.Settings, contentDescription = null) },
                text = {
                    Column {
                        Text("游戏环境设置")
                        Text(
                            "高级：调整电脑版游戏的运行环境",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                },
                onClick = {
                    menuOpen = false
                    onWineSettings()
                },
            )
        }
    }
}

// ---------- 空状态 ----------

@Composable
private fun EmptyLibrary(modifier: Modifier, onPickFolder: () -> Unit, onReceive: () -> Unit, onMore: () -> Unit) {
    Box(
        modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            Modifier.widthIn(max = 420.dp).fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Box(
                Modifier
                    .size(128.dp)
                    .clip(CircleShape)
                    .background(
                        Brush.linearGradient(
                            listOf(MaterialTheme.colorScheme.primaryContainer, MaterialTheme.colorScheme.secondaryContainer),
                        ),
                    ),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    AppIcons.Gamepad,
                    contentDescription = null,
                    modifier = Modifier.size(64.dp),
                    tint = MaterialTheme.colorScheme.primary,
                )
            }
            Spacer(Modifier.height(24.dp))
            Text("还没有游戏", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(8.dp))
            Text(
                "把游戏文件夹放到手机里，然后在这里选择它；也可以直接从电脑传过来。",
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(32.dp))
            Button(onClick = onPickFolder, modifier = Modifier.fillMaxWidth().height(52.dp)) {
                Icon(AppIcons.Folder, contentDescription = null, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(8.dp))
                Text("从手机选择游戏文件夹")
            }
            Spacer(Modifier.height(12.dp))
            OutlinedButton(onClick = onReceive, modifier = Modifier.fillMaxWidth().height(52.dp)) {
                Icon(AppIcons.Computer, contentDescription = null, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(8.dp))
                Text("从电脑传输")
            }
            Spacer(Modifier.height(8.dp))
            TextButton(onClick = onMore) { Text("从压缩包或下载链接导入") }
        }
    }
}

/** 顶部标题栏里的搜索框。 */
@Composable
private fun SearchField(query: String, onQueryChange: (String) -> Unit, onClose: () -> Unit) {
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    TextField(
        value = query,
        onValueChange = onQueryChange,
        placeholder = { Text("搜索游戏") },
        leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
        trailingIcon = {
            IconButton(onClick = onClose) { Icon(Icons.Default.Close, contentDescription = "关闭搜索") }
        },
        singleLine = true,
        shape = CircleShape,
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        colors = TextFieldDefaults.colors(
            focusedIndicatorColor = Color.Transparent,
            unfocusedIndicatorColor = Color.Transparent,
            focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        ),
        modifier = Modifier.fillMaxWidth().padding(end = 8.dp).focusRequester(focus),
    )
}

@Composable
private fun NoSearchResults(query: String, modifier: Modifier, onClear: () -> Unit) {
    Box(modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(
                Icons.Default.Search,
                contentDescription = null,
                modifier = Modifier.size(48.dp),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(12.dp))
            Text("没有找到「$query」", style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(4.dp))
            Text(
                "换个关键词试试",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            TextButton(onClick = onClear) { Text("清除搜索") }
        }
    }
}

// ---------- 网格 ----------

@Composable
private fun GameGrid(
    games: List<Game>,
    padding: PaddingValues,
    sidePadding: Dp,
    gridState: androidx.compose.foundation.lazy.grid.LazyGridState,
    showContinue: Boolean,
    onOpen: (Game) -> Unit,
    onPlay: (Game) -> Unit,
) {
    val direction = LocalLayoutDirection.current
    // 列表按最近游玩排序，第一个玩过的就是“继续游戏”。
    val recent = games.firstOrNull()?.takeIf { showContinue && it.lastPlayed != null }

    LazyVerticalGrid(
        columns = GridCells.Adaptive(150.dp),
        state = gridState,
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            start = padding.calculateStartPadding(direction) + sidePadding,
            end = padding.calculateEndPadding(direction) + sidePadding,
            top = padding.calculateTopPadding() + 8.dp,
            bottom = padding.calculateBottomPadding() + 96.dp,
        ),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp),
    ) {
        if (recent != null) {
            item(key = "continue", span = { GridItemSpan(maxLineSpan) }) {
                ContinueCard(
                    game = recent,
                    onPlay = { onPlay(recent) },
                    onOpen = { onOpen(recent) },
                    // 网格项的宽度是固定的，先 wrapContentWidth 才能让 widthIn 生效（平板上不铺满整行）。
                    modifier = Modifier.wrapContentWidth(Alignment.Start).widthIn(max = 720.dp),
                )
            }
        }
        item(key = "header", span = { GridItemSpan(maxLineSpan) }) {
            Text(
                (if (showContinue) "全部游戏" else "搜索结果") + " · ${games.size}",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(top = if (recent != null) 8.dp else 0.dp),
            )
        }
        items(games, key = { it.id }) { game ->
            PosterCard(game = game, onClick = { onOpen(game) }, onPlay = { onPlay(game) })
        }
    }
}

/** 顶部“继续游戏”大卡片。 */
@Composable
private fun ContinueCard(game: Game, onPlay: () -> Unit, onOpen: () -> Unit, modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    Surface(
        onClick = onOpen,
        shape = MaterialTheme.shapes.large,
        color = Color.Transparent,
        modifier = modifier.fillMaxWidth(),
    ) {
        BoxWithConstraints(
            Modifier
                .background(
                    Brush.linearGradient(listOf(colors.primaryContainer, colors.secondaryContainer)),
                )
                .padding(16.dp),
        ) {
            val roomy = maxWidth >= 440.dp
            val playButton = @Composable { buttonModifier: Modifier ->
                Button(onClick = onPlay, enabled = game.runner != null, modifier = buttonModifier.height(48.dp)) {
                    Icon(Icons.Default.PlayArrow, contentDescription = null)
                    Spacer(Modifier.width(6.dp))
                    Text("继续游戏")
                }
            }
            Column {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    GameCover(game, Modifier.width(84.dp).aspectRatio(3f / 4f), MaterialTheme.shapes.medium)
                    Spacer(Modifier.width(16.dp))
                    Column(Modifier.weight(1f)) {
                        Text(
                            "继续游戏",
                            style = MaterialTheme.typography.labelLarge,
                            color = colors.primary,
                        )
                        Spacer(Modifier.height(2.dp))
                        Text(
                            game.name,
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold,
                            color = colors.onPrimaryContainer,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                        playStats(game)?.let {
                            Spacer(Modifier.height(4.dp))
                            Text(it, style = MaterialTheme.typography.bodyMedium, color = colors.onPrimaryContainer.copy(alpha = 0.75f))
                        }
                    }
                    if (roomy) {
                        Spacer(Modifier.width(16.dp))
                        playButton(Modifier)
                    }
                }
                if (!roomy) {
                    Spacer(Modifier.height(16.dp))
                    playButton(Modifier.fillMaxWidth())
                }
            }
        }
    }
}

/** 3:4 封面海报卡片。 */
@Composable
private fun PosterCard(game: Game, onClick: () -> Unit, onPlay: () -> Unit) {
    val shape = MaterialTheme.shapes.large
    Column(
        Modifier
            .clip(MaterialTheme.shapes.medium)
            .clickable(onClick = onClick),
    ) {
        Box(Modifier.fillMaxWidth().aspectRatio(3f / 4f)) {
            GameCover(game, Modifier.matchParentSize().shadow(6.dp, shape), shape)
            if (game.runner != null) {
                Surface(
                    onClick = onPlay,
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary,
                    shadowElevation = 4.dp,
                    modifier = Modifier.align(Alignment.BottomEnd).padding(10.dp).size(44.dp),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(Icons.Default.PlayArrow, contentDescription = "开始游戏")
                    }
                }
            }
        }
        Spacer(Modifier.height(10.dp))
        Text(
            game.name,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 4.dp),
        )
        Text(
            when {
                game.runner == null -> "暂不支持"
                game.playSeconds > 0 -> "已玩 ${formatDuration(game.playSeconds)}"
                else -> "还没玩过"
            },
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            modifier = Modifier.padding(start = 4.dp, end = 4.dp, bottom = 4.dp),
        )
    }
}

/** “已玩 2小时 · 上次 今天”；从没玩过时为 null。 */
internal fun playStats(game: Game): String? = listOfNotNull(
    game.playSeconds.takeIf { it > 0 }?.let { "已玩 ${formatDuration(it)}" },
    formatLastPlayed(game.lastPlayed)?.let { "上次 $it" },
).joinToString(" · ").ifEmpty { null }

// ---------- 封面 ----------

@Composable
internal fun rememberCover(game: Game): ImageBitmap? {
    val context = LocalContext.current
    val version by Covers.version.collectAsState()
    val cover by produceState<ImageBitmap?>(null, game.id, version) {
        value = withContext(Dispatchers.IO) { Covers.load(context, game)?.asImageBitmap() }
    }
    return cover
}

/** 没有封面时用的渐变色，按名字固定选一组。 */
private val placeholderGradients = listOf(
    Color(0xFFF48FB1) to Color(0xFF9575CD),
    Color(0xFFFFAB91) to Color(0xFFEC407A),
    Color(0xFF81D4FA) to Color(0xFF7E57C2),
    Color(0xFF80CBC4) to Color(0xFF5C6BC0),
    Color(0xFFCE93D8) to Color(0xFF5E35B1),
    Color(0xFFFFCC80) to Color(0xFFE57373),
)

/** 没有封面时的渐变色，按名字固定选一组。 */
internal fun placeholderGradient(game: Game): Pair<Color, Color> =
    placeholderGradients[Math.floorMod(game.name.hashCode(), placeholderGradients.size)]

@Composable
internal fun GameCover(game: Game, modifier: Modifier, shape: Shape) {
    val cover = rememberCover(game)
    Box(modifier.clip(shape)) {
        if (cover != null) {
            Image(
                bitmap = cover,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.matchParentSize(),
            )
        } else {
            val (start, end) = placeholderGradient(game)
            BoxWithConstraints(
                Modifier.matchParentSize().background(Brush.linearGradient(listOf(start, end))),
                contentAlignment = Alignment.Center,
            ) {
                val initial = game.name.trim().let {
                    if (it.isEmpty()) "?" else String(Character.toChars(it.codePointAt(0))).uppercase()
                }
                val size = with(LocalDensity.current) { (maxWidth * 0.42f).toSp() }
                Text(
                    initial,
                    color = Color.White,
                    fontSize = size,
                    fontWeight = FontWeight.Bold,
                    style = TextStyle(shadow = Shadow(Color(0x40000000), Offset(0f, 4f), 12f)),
                )
            }
        }
    }
}

// ---------- 详情 ----------

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun GameDetailSheet(
    game: Game,
    viewModel: LibraryViewModel,
    onPlay: () -> Unit,
    onChangeCover: () -> Unit,
    onRemoved: () -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val runner = game.runner
    val candidates = remember(game.engine) { RunnerResolver.candidates(game.engine) }
    var renaming by remember { mutableStateOf(false) }
    var removing by remember { mutableStateOf(false) }
    var editingContainer by remember { mutableStateOf(false) }
    var advancedOpen by rememberSaveable { mutableStateOf(false) }
    var steamMatching by remember { mutableStateOf(false) }
    var steamCloud by remember { mutableStateOf(false) }
    var managingSaves by remember { mutableStateOf(false) }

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
                onRemoved()
            },
            onDismiss = { removing = false },
        )
    }
    if (editingContainer) {
        ContainerIdDialog(
            current = game.winlatorContainerId,
            onConfirm = { viewModel.setWinlatorContainer(game, it); editingContainer = false },
            onDismiss = { editingContainer = false },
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
                GameCover(
                    game,
                    Modifier.size(width = 120.dp, height = 160.dp).shadow(6.dp, MaterialTheme.shapes.large),
                    MaterialTheme.shapes.large,
                )
                Spacer(Modifier.width(20.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        game.name,
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Bold,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(Modifier.height(8.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            AppIcons.Schedule,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            playStats(game) ?: "还没玩过",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }

            Spacer(Modifier.height(24.dp))
            Button(
                onClick = onPlay,
                enabled = runner != null,
                modifier = Modifier.fillMaxWidth().height(56.dp),
            ) {
                if (runner != null) {
                    Icon(Icons.Default.PlayArrow, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text("开始游戏", style = MaterialTheme.typography.titleMedium)
                } else {
                    Text("暂不支持这个游戏", style = MaterialTheme.typography.titleMedium)
                }
            }

            Spacer(Modifier.height(20.dp))
            SettingsGroup {
                SheetItem(AppIcons.Image, "更换封面", onClick = onChangeCover)
                SheetItem(Icons.Default.Edit, "重命名", onClick = { renaming = true })
            }

            Spacer(Modifier.height(12.dp))
            SettingsGroup {
                SheetItem(
                    icon = Icons.Default.Search,
                    title = "Steam 信息",
                    supporting = if (game.steamAppId != null) "已关联 Steam 游戏" else "关联后自动获取封面和介绍",
                    onClick = { steamMatching = true },
                )
                SheetItem(
                    icon = AppIcons.CloudDownload,
                    title = "同步 Steam 云存档",
                    supporting = if (game.steamAppId != null) "从 Steam 下载存档到这台设备" else "需要先关联 Steam 游戏",
                    onClick = { if (game.steamAppId != null) steamCloud = true else steamMatching = true },
                )
                SheetItem(
                    icon = AppIcons.Save,
                    title = "存档备份与恢复",
                    supporting = "导出存档，或从备份恢复",
                    onClick = { managingSaves = true },
                )
            }

            Spacer(Modifier.height(12.dp))
            SettingsGroup {
                val arrow by animateFloatAsState(if (advancedOpen) 180f else 0f, label = "arrow")
                SheetItem(
                    icon = AppIcons.Tune,
                    title = "高级选项",
                    supporting = "一般不需要修改",
                    trailing = {
                        Icon(Icons.Default.KeyboardArrowDown, contentDescription = null, modifier = Modifier.rotate(arrow))
                    },
                    onClick = { advancedOpen = !advancedOpen },
                )
                AnimatedVisibility(advancedOpen) {
                    Column {
                        HorizontalDivider(Modifier.padding(horizontal = 16.dp))
                        Text(
                            "运行方式",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.padding(start = 16.dp, top = 12.dp, bottom = 4.dp),
                        )
                        if (candidates.isEmpty()) {
                            Text(
                                "暂时没有能运行这个游戏的方式",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                            )
                        }
                        candidates.forEachIndexed { index, candidate ->
                            val selected = candidate.id == runner?.id
                            val installed = remember(candidate.id) { RunnerLauncher.isInstalled(context, candidate) }
                            ListItem(
                                headlineContent = {
                                    Text(runnerLabel(candidate, index == 0) + if (installed) "" else "（未安装）")
                                },
                                leadingContent = { RadioButton(selected = selected, onClick = null) },
                                colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                                modifier = Modifier.selectable(
                                    selected = selected,
                                    role = Role.RadioButton,
                                    onClick = { viewModel.chooseRunner(game, candidate.id) },
                                ),
                            )
                        }
                        if (runner == RunnerResolver.RUNTIME) {
                        HorizontalDivider(Modifier.padding(horizontal = 16.dp))
                        Text(
                            "语言环境",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.padding(start = 16.dp, top = 12.dp),
                        )
                        Text(
                            "游戏文字显示成乱码时可以试试。需要在第一次开始游戏之前设置。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                        )
                        LocaleOptions(
                            selected = game.locale,
                            onSelect = { locale -> viewModel.updateGame(game) { it.copy(locale = locale) } },
                        )
                        }
                        if (runner == RunnerResolver.WINLATOR) {
                            HorizontalDivider(Modifier.padding(horizontal = 16.dp))
                            SheetItem(
                                icon = Icons.Default.Settings,
                                title = "Winlator 容器编号",
                                supporting = "当前：${game.winlatorContainerId}",
                                onClick = { editingContainer = true },
                            )
                        }
                    }
                }
            }

            Spacer(Modifier.height(12.dp))
            SettingsGroup {
                SheetItem(
                    icon = Icons.Default.Delete,
                    title = "从游戏库移除",
                    tint = MaterialTheme.colorScheme.error,
                    onClick = { removing = true },
                )
            }
        }
    }
}

@Composable
private fun SettingsGroup(content: @Composable () -> Unit) {
    Surface(
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column { content() }
    }
}

@Composable
private fun SheetItem(
    icon: ImageVector,
    title: String,
    onClick: () -> Unit,
    supporting: String? = null,
    tint: Color = Color.Unspecified,
    trailing: (@Composable () -> Unit)? = null,
) {
    val color = if (tint == Color.Unspecified) MaterialTheme.colorScheme.onSurface else tint
    ListItem(
        headlineContent = { Text(title, color = color) },
        supportingContent = supporting?.let { { Text(it) } },
        leadingContent = {
            Icon(icon, contentDescription = null, tint = if (tint == Color.Unspecified) MaterialTheme.colorScheme.primary else tint)
        },
        trailingContent = trailing,
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        modifier = Modifier.clickable(onClick = onClick),
    )
}
