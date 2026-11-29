package com.gal4mac.android

import android.content.Context
import android.graphics.Bitmap
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.gal4mac.core.EngineType
import com.gal4mac.core.Game

private const val KEY_GRID_VIEW = "grid_view"
private const val KEY_SORT_MODE = "library_sort"

enum class LibrarySort(val key: String, val label: String) {
    RECENT("recent", "最近游玩"),
    TITLE("title", "名称 A-Z"),
    PLAYTIME("playtime", "游玩时长"),
    ADDED("added", "最近添加");

    companion object {
        fun fromKey(key: String?): LibrarySort = entries.find { it.key == key } ?: RECENT
    }
}

sealed interface LibraryFilter {
    data object All : LibraryFilter
    data object Played : LibraryFilter
    data object SteamLinked : LibraryFilter
    data class Engine(val engine: EngineType) : LibraryFilter
}

private fun sortGames(games: List<Game>, sort: LibrarySort): List<Game> = when (sort) {
    LibrarySort.RECENT -> games.sortedWith(
        compareByDescending<Game> { it.lastPlayed ?: 0L }.thenByDescending { it.addedAt },
    )
    LibrarySort.TITLE -> games.sortedBy { it.name.lowercase() }
    LibrarySort.PLAYTIME -> games.sortedWith(
        compareByDescending<Game> { it.playSeconds }.thenBy { it.name.lowercase() },
    )
    LibrarySort.ADDED -> games.sortedByDescending { it.addedAt }
}

private fun filterGames(games: List<Game>, filter: LibraryFilter, query: String): List<Game> {
    val q = query.trim().lowercase()
    return games.filter { game ->
        val matchesFilter = when (filter) {
            LibraryFilter.All -> true
            LibraryFilter.Played -> game.lastPlayed != null
            LibraryFilter.SteamLinked -> game.steamAppId != null
            is LibraryFilter.Engine -> game.engine == filter.engine
        }
        val matchesQuery = q.isEmpty() ||
            game.name.lowercase().contains(q) ||
            game.engine.displayName.lowercase().contains(q)
        matchesFilter && matchesQuery
    }
}

@Composable
fun LibraryScreen(
    viewModel: LibraryViewModel,
    receiveActive: Boolean,
    bottomContentPadding: Dp,
    onOpenGame: (String) -> Unit,
    onOpenReceive: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val importer: ImportViewModel = viewModel()
    val uiPrefs = remember(context) { context.getSharedPreferences("ui", Context.MODE_PRIVATE) }

    val allGames by viewModel.games.collectAsState()
    val importing by viewModel.importing.collectAsState()
    val scanning by LibraryFolders.scanning.collectAsState()

    var gridView by rememberSaveable { mutableStateOf(uiPrefs.getBoolean(KEY_GRID_VIEW, false)) }
    var sortKey by rememberSaveable { mutableStateOf(uiPrefs.getString(KEY_SORT_MODE, LibrarySort.RECENT.key) ?: LibrarySort.RECENT.key) }
    var filterKey by rememberSaveable { mutableStateOf("all") }
    var searching by rememberSaveable { mutableStateOf(false) }
    var query by rememberSaveable { mutableStateOf("") }
    var showAddSheet by remember { mutableStateOf(false) }
    var showLinkDialog by remember { mutableStateOf(false) }

    val sort = remember(sortKey) { LibrarySort.fromKey(sortKey) }
    val activeFilter: LibraryFilter = remember(filterKey) {
        when {
            filterKey == "played" -> LibraryFilter.Played
            filterKey == "steam" -> LibraryFilter.SteamLinked
            filterKey.startsWith("engine:") -> {
                val engine = EngineType.entries.find { it.name == filterKey.removePrefix("engine:") }
                engine?.let { LibraryFilter.Engine(it) } ?: LibraryFilter.All
            }
            else -> LibraryFilter.All
        }
    }

    val presentEngines = remember(allGames) {
        allGames.groupingBy { it.engine }.eachCount()
            .entries.sortedByDescending { it.value }
            .map { it.key }
    }

    val visibleGames = remember(allGames, sort, activeFilter, query, searching) {
        val sorted = sortGames(allGames, sort)
        filterGames(sorted, activeFilter, if (searching) query else "")
    }
    val recentPlayGame = remember(allGames) {
        allGames.filter { it.lastPlayed != null }.maxByOrNull { it.lastPlayed ?: 0L }
    }

    val pickFolder = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        uri?.let(viewModel::importTree)
    }
    val pickArchive = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isNotEmpty()) importer.importArchives(uris)
    }

    BackHandler(enabled = searching) {
        searching = false
        query = ""
    }

    if (showAddSheet) {
        AddGameSheet(
            onPickFolder = { pickFolder.launch(null) },
            onPickArchive = { pickArchive.launch(arrayOf("*/*")) },
            onLink = { showLinkDialog = true },
            onReceive = onOpenReceive,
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

    Column(modifier = modifier.fillMaxSize()) {
        LibraryTopBar(
            totalCount = allGames.size,
            gridView = gridView,
            searching = searching,
            query = query,
            receiveActive = receiveActive,
            busy = importing || scanning,
            onQueryChange = { query = it },
            onSearchToggle = {
                searching = !searching
                if (!searching) query = ""
            },
            onViewToggle = { nextGrid ->
                gridView = nextGrid
                uiPrefs.edit().putBoolean(KEY_GRID_VIEW, nextGrid).apply()
            },
            onOpenReceive = onOpenReceive,
            onOpenWineSettings = { RunnerLauncher.openWineSettings(context) },
            onAddGame = { showAddSheet = true },
        )

        Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
            when {
                allGames.isEmpty() -> EmptyLibrary(
                    bottomPadding = bottomContentPadding,
                    onAdd = { showAddSheet = true },
                    onReceive = onOpenReceive,
                )

                visibleGames.isEmpty() -> NoFilteredResults(
                    query = query.takeIf { searching },
                    hasFilter = activeFilter != LibraryFilter.All,
                    bottomPadding = bottomContentPadding,
                    onReset = {
                        query = ""
                        searching = false
                        filterKey = "all"
                    },
                )

                gridView -> GameGrid(
                    games = visibleGames,
                    recentGame = if (!searching && activeFilter == LibraryFilter.All) recentPlayGame else null,
                    sort = sort,
                    activeFilter = activeFilter,
                    presentEngines = presentEngines,
                    bottomPadding = bottomContentPadding,
                    onSortSelect = { next ->
                        sortKey = next.key
                        uiPrefs.edit().putString(KEY_SORT_MODE, next.key).apply()
                    },
                    onFilterSelect = { filter ->
                        filterKey = when (filter) {
                            LibraryFilter.All -> "all"
                            LibraryFilter.Played -> "played"
                            LibraryFilter.SteamLinked -> "steam"
                            is LibraryFilter.Engine -> "engine:${filter.engine.name}"
                        }
                    },
                    onPlay = { viewModel.launch(context, it) },
                    onOpenDetail = { onOpenGame(it.id) },
                )

                else -> GameCarousel(
                    games = visibleGames,
                    bottomPadding = bottomContentPadding,
                    onPlay = { viewModel.launch(context, it) },
                    onOpenDetail = { onOpenGame(it.id) },
                )
            }
        }
    }
}

@Composable
private fun LibraryTopBar(
    totalCount: Int,
    gridView: Boolean,
    searching: Boolean,
    query: String,
    receiveActive: Boolean,
    busy: Boolean,
    onQueryChange: (String) -> Unit,
    onSearchToggle: () -> Unit,
    onViewToggle: (Boolean) -> Unit,
    onOpenReceive: () -> Unit,
    onOpenWineSettings: () -> Unit,
    onAddGame: () -> Unit,
) {
    val palette = LocalAppPalette.current
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .statusBarsPadding()
            .padding(horizontal = 16.dp, vertical = 10.dp),
    ) {
        AnimatedContent(
            targetState = searching,
            transitionSpec = { fadeIn() togetherWith fadeOut() },
            label = "topBarSearch",
        ) { isSearch ->
            if (isSearch) {
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = palette.glassSurface,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(horizontal = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Default.Search,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(20.dp),
                        )
                        Box(modifier = Modifier.weight(1f)) {
                            if (query.isEmpty()) {
                                Text(
                                    text = "搜索游戏名称或引擎…",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            BasicTextField(
                                value = query,
                                onValueChange = onQueryChange,
                                singleLine = true,
                                textStyle = MaterialTheme.typography.bodyMedium.copy(
                                    color = MaterialTheme.colorScheme.onSurface,
                                ),
                                cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                        Surface(
                            onClick = {
                                if (query.isNotEmpty()) onQueryChange("") else onSearchToggle()
                            },
                            shape = CircleShape,
                            color = MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.7f),
                            modifier = Modifier.size(28.dp),
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = Icons.Default.Close,
                                    contentDescription = "关闭搜索",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(16.dp),
                                )
                            }
                        }
                    }
                }
            } else {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = "游戏库",
                            style = MaterialTheme.typography.headlineMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        if (totalCount > 0) {
                            ConsolePill(text = "$totalCount")
                        }
                        if (busy) {
                            ConsolePill(
                                text = "同步中",
                                containerColor = MaterialTheme.colorScheme.secondary.copy(alpha = 0.14f),
                                contentColor = MaterialTheme.colorScheme.secondary,
                                borderColor = MaterialTheme.colorScheme.secondary.copy(alpha = 0.30f),
                            )
                        }
                    }

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        TopIconAction(
                            icon = Icons.Default.Search,
                            contentDescription = "搜索",
                            onClick = onSearchToggle,
                        )

                        TopIconAction(
                            icon = AppIcons.CloudDownload,
                            contentDescription = "从电脑传游戏",
                            badgeActive = receiveActive,
                            onClick = onOpenReceive,
                        )

                        TopIconAction(
                            icon = AppIcons.Tune,
                            contentDescription = "Wine 设置",
                            onClick = onOpenWineSettings,
                        )

                        // 轮播 / 网格 切换胶囊
                        Surface(
                            shape = RoundedCornerShape(13.dp),
                            color = palette.glassSurface,
                            border = BorderStroke(1.dp, palette.glassBorder),
                            modifier = Modifier.height(38.dp),
                        ) {
                            Row(
                                modifier = Modifier.padding(3.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                ViewModeButton(
                                    icon = AppIcons.ViewCarousel,
                                    contentDescription = "轮播视图",
                                    selected = !gridView,
                                    onClick = { onViewToggle(false) },
                                )
                                ViewModeButton(
                                    icon = AppIcons.ViewGrid,
                                    contentDescription = "网格视图",
                                    selected = gridView,
                                    onClick = { onViewToggle(true) },
                                )
                            }
                        }

                        Surface(
                            onClick = onAddGame,
                            shape = RoundedCornerShape(13.dp),
                            color = MaterialTheme.colorScheme.primary,
                            contentColor = MaterialTheme.colorScheme.onPrimary,
                            modifier = Modifier.size(38.dp),
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = Icons.Default.Add,
                                    contentDescription = "添加游戏",
                                    tint = MaterialTheme.colorScheme.onPrimary,
                                    modifier = Modifier.size(20.dp),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TopIconAction(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    contentDescription: String,
    badgeActive: Boolean = false,
    onClick: () -> Unit,
) {
    val palette = LocalAppPalette.current
    Box {
        Surface(
            onClick = onClick,
            shape = RoundedCornerShape(13.dp),
            color = palette.glassSurface,
            border = BorderStroke(1.dp, palette.glassBorder),
            modifier = Modifier.size(38.dp),
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = icon,
                    contentDescription = contentDescription,
                    tint = if (badgeActive) palette.success else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(19.dp),
                )
            }
        }
        if (badgeActive) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(5.dp)
                    .size(7.dp)
                    .clip(CircleShape)
                    .background(palette.success),
            )
        }
    }
}

@Composable
private fun ViewModeButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    contentDescription: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    Box(
        modifier = Modifier
            .size(32.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(
                if (selected) MaterialTheme.colorScheme.primary.copy(alpha = 0.20f)
                else Color.Transparent,
            )
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(18.dp),
        )
    }
}

@Composable
private fun GameGrid(
    games: List<Game>,
    recentGame: Game?,
    sort: LibrarySort,
    activeFilter: LibraryFilter,
    presentEngines: List<EngineType>,
    bottomPadding: Dp,
    onSortSelect: (LibrarySort) -> Unit,
    onFilterSelect: (LibraryFilter) -> Unit,
    onPlay: (Game) -> Unit,
    onOpenDetail: (Game) -> Unit,
) {
    LazyVerticalGrid(
        columns = GridCells.Adaptive(minSize = 152.dp),
        contentPadding = PaddingValues(
            start = 16.dp,
            end = 16.dp,
            top = 4.dp,
            bottom = bottomPadding + 12.dp,
        ),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier.fillMaxSize(),
    ) {
        if (recentGame != null) {
            item(span = { GridItemSpan(maxLineSpan) }, key = "continue_banner") {
                ContinueCard(
                    game = recentGame,
                    onPlay = { onPlay(recentGame) },
                    onOpenDetail = { onOpenDetail(recentGame) },
                )
            }
        }

        item(span = { GridItemSpan(maxLineSpan) }, key = "sort_filter_bar") {
            SortAndFilterBar(
                sort = sort,
                activeFilter = activeFilter,
                presentEngines = presentEngines,
                resultCount = games.size,
                onSortSelect = onSortSelect,
                onFilterSelect = onFilterSelect,
            )
        }

        items(games, key = { it.id }) { game ->
            PosterCard(
                game = game,
                onPlay = { onPlay(game) },
                onClick = { onOpenDetail(game) },
            )
        }
    }
}

@Composable
private fun SortAndFilterBar(
    sort: LibrarySort,
    activeFilter: LibraryFilter,
    presentEngines: List<EngineType>,
    resultCount: Int,
    onSortSelect: (LibrarySort) -> Unit,
    onFilterSelect: (LibraryFilter) -> Unit,
) {
    var sortMenuExpanded by remember { mutableStateOf(false) }
    val palette = LocalAppPalette.current

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box {
                Surface(
                    onClick = { sortMenuExpanded = true },
                    shape = RoundedCornerShape(99.dp),
                    color = MaterialTheme.colorScheme.primary.copy(alpha = if (palette.isDark) 0.18f else 0.12f),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.40f)),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        Icon(
                            imageVector = AppIcons.Sort,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(15.dp),
                        )
                        Text(
                            text = sort.label,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.primary,
                        )
                        Icon(
                            imageVector = Icons.Default.KeyboardArrowDown,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(15.dp),
                        )
                    }
                }
                DropdownMenu(
                    expanded = sortMenuExpanded,
                    onDismissRequest = { sortMenuExpanded = false },
                ) {
                    LibrarySort.entries.forEach { option ->
                        DropdownMenuItem(
                            text = {
                                Text(
                                    text = option.label,
                                    fontWeight = if (option == sort) FontWeight.Bold else FontWeight.Normal,
                                    color = if (option == sort) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                                )
                            },
                            trailingIcon = {
                                if (option == sort) {
                                    Icon(
                                        imageVector = AppIcons.Check,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(18.dp),
                                    )
                                }
                            },
                            onClick = {
                                onSortSelect(option)
                                sortMenuExpanded = false
                            },
                        )
                    }
                }
            }

            ConsoleFilterPill(
                label = "全部 ($resultCount)",
                selected = activeFilter == LibraryFilter.All,
                onClick = { onFilterSelect(LibraryFilter.All) },
            )
            ConsoleFilterPill(
                label = "已游玩",
                selected = activeFilter == LibraryFilter.Played,
                onClick = { onFilterSelect(LibraryFilter.Played) },
            )
            ConsoleFilterPill(
                label = "Steam",
                selected = activeFilter == LibraryFilter.SteamLinked,
                onClick = { onFilterSelect(LibraryFilter.SteamLinked) },
            )
            presentEngines.forEach { engine ->
                ConsoleFilterPill(
                    label = engine.displayName,
                    selected = activeFilter == LibraryFilter.Engine(engine),
                    accentColor = engineAccentColor(engine),
                    onClick = { onFilterSelect(LibraryFilter.Engine(engine)) },
                )
            }
        }
    }
}

@Composable
private fun ContinueCard(
    game: Game,
    onPlay: () -> Unit,
    onOpenDetail: () -> Unit,
) {
    val palette = LocalAppPalette.current
    val cover = rememberCover(game)
    val accent = rememberCoverAccent(game, cover)

    Surface(
        onClick = onOpenDetail,
        shape = RoundedCornerShape(22.dp),
        color = palette.glassSurface,
        contentColor = MaterialTheme.colorScheme.onSurface,
        border = BorderStroke(1.dp, accent.copy(alpha = 0.42f)),
        modifier = Modifier
            .fillMaxWidth()
            .height(142.dp),
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            // 右侧背景氛围图柔和渐隐
            if (cover != null) {
                Image(
                    bitmap = cover.asImageBitmap(),
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .align(Alignment.CenterEnd)
                        .fillMaxWidth(0.55f)
                        .fillMaxHeight()
                        .then(if (Build.VERSION.SDK_INT >= 31) Modifier.blur(20.dp) else Modifier)
                        .alpha(if (palette.isDark) 0.28f else 0.14f),
                )
            }
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.horizontalGradient(
                            0.0f to palette.glassSurface,
                            0.55f to palette.glassSurface.copy(alpha = 0.92f),
                            1.0f to accent.copy(alpha = if (palette.isDark) 0.22f else 0.12f),
                        ),
                    ),
            )

            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                GameCover(
                    game = game,
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(1.dp, accent.copy(alpha = 0.55f)),
                    modifier = Modifier
                        .fillMaxHeight()
                        .aspectRatio(3f / 4f),
                )

                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    ConsolePill(
                        text = "继续上次游玩",
                        containerColor = accent.copy(alpha = 0.18f),
                        contentColor = accent,
                        borderColor = accent.copy(alpha = 0.35f),
                    )
                    Text(
                        text = game.name,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = "${game.engine.displayName} · ${playStats(game)}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                PlayPrimaryButton(
                    onClick = onPlay,
                    text = "继续",
                    accentColor = accent,
                    compact = true,
                )
            }
        }
    }
}

/** 网格海报卡片：纯净 3:4 封面，标题、引擎与快捷启动放在下方的独立底栏。 */
@Composable
private fun PosterCard(
    game: Game,
    onPlay: () -> Unit,
    onClick: () -> Unit,
) {
    val palette = LocalAppPalette.current
    val cover = rememberCover(game)
    val accent = rememberCoverAccent(game, cover)

    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(18.dp),
        color = palette.glassSurface,
        contentColor = MaterialTheme.colorScheme.onSurface,
        border = BorderStroke(1.dp, palette.glassBorder),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column {
            GameCover(
                game = game,
                shape = RoundedCornerShape(topStart = 18.dp, topEnd = 18.dp),
                border = null,
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(3f / 4f),
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 11.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(3.dp),
                ) {
                    Text(
                        text = game.name,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = "${game.engine.displayName} · ${playStats(game)}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                Surface(
                    onClick = onPlay,
                    shape = CircleShape,
                    color = accent.copy(alpha = if (palette.isDark) 0.22f else 0.14f),
                    border = BorderStroke(1.dp, accent.copy(alpha = 0.40f)),
                    modifier = Modifier.size(34.dp),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Default.PlayArrow,
                            contentDescription = "启动 ${game.name}",
                            tint = accent,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun EmptyLibrary(
    bottomPadding: Dp,
    onAdd: () -> Unit,
    onReceive: () -> Unit,
) {
    val palette = LocalAppPalette.current
    Box(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 24.dp)
            .padding(bottom = bottomPadding),
        contentAlignment = Alignment.Center,
    ) {
        ConsolePanel(
            shape = RoundedCornerShape(26.dp),
            modifier = Modifier.widthIn(max = 420.dp),
        ) {
            Column(
                modifier = Modifier.padding(26.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                IconBadge(
                    icon = AppIcons.Gamepad,
                    size = 64.dp,
                    iconSize = 32.dp,
                    tint = MaterialTheme.colorScheme.primary,
                )
                Text(
                    text = "打造你的掌上 Galgame 库",
                    style = MaterialTheme.typography.headlineSmall,
                    textAlign = TextAlign.Center,
                )
                Text(
                    text = "支持导入手机本地文件夹、ZIP/7z 压缩包、直链下载，也可以用 LocalSend 从电脑隔空无线传输。",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
                Spacer(Modifier.height(4.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Button(
                        onClick = onAdd,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .weight(1f)
                            .height(46.dp),
                    ) {
                        Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("添加游戏", fontWeight = FontWeight.SemiBold)
                    }
                    OutlinedButton(
                        onClick = onReceive,
                        shape = RoundedCornerShape(14.dp),
                        border = BorderStroke(1.dp, palette.glassBorderStrong),
                        modifier = Modifier
                            .weight(1f)
                            .height(46.dp),
                    ) {
                        Icon(AppIcons.CloudDownload, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("电脑传输", fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }
    }
}

@Composable
private fun NoFilteredResults(
    query: String?,
    hasFilter: Boolean,
    bottomPadding: Dp,
    onReset: () -> Unit,
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 24.dp)
            .padding(bottom = bottomPadding),
        contentAlignment = Alignment.Center,
    ) {
        ConsolePanel(
            shape = RoundedCornerShape(24.dp),
            modifier = Modifier.widthIn(max = 380.dp),
        ) {
            Column(
                modifier = Modifier.padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                IconBadge(
                    icon = Icons.Default.Search,
                    size = 52.dp,
                    iconSize = 26.dp,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    text = if (!query.isNullOrBlank()) "找不到“$query”" else "当前筛选下没有游戏",
                    style = MaterialTheme.typography.titleLarge,
                    textAlign = TextAlign.Center,
                )
                Text(
                    text = if (hasFilter) "尝试清除筛选条件或更换关键词再搜索" else "请换一个游戏名称或引擎关键字试试",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
                OutlinedButton(
                    onClick = onReset,
                    shape = RoundedCornerShape(12.dp),
                ) {
                    Text("重置条件")
                }
            }
        }
    }
}
