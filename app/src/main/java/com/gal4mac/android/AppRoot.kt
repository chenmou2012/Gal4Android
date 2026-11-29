package com.gal4mac.android

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel

enum class AppPage(val label: String) {
    LIBRARY("游戏库"),
    STATS("统计"),
    SETTINGS("设置"),
}

private fun AppPage.icon(): ImageVector = when (this) {
    AppPage.LIBRARY -> AppIcons.Gamepad
    AppPage.STATS -> AppIcons.BarChart
    AppPage.SETTINGS -> Icons.Default.Settings
}

@Composable
fun AppRoot(viewModel: LibraryViewModel = viewModel()) {
    val context = LocalContext.current
    val games by viewModel.games.collectAsState()
    val message by viewModel.messages.collectAsState()
    val receiveState by ReceiveHub.state.collectAsState()

    var page by rememberSaveable { mutableStateOf(AppPage.LIBRARY) }
    var selectedGameId by rememberSaveable { mutableStateOf<String?>(null) }
    var showReceive by rememberSaveable { mutableStateOf(false) }
    val snackbar = remember { SnackbarHostState() }

    val askNotifications = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        viewModel.startReceiving()
    }

    // 启动时在后台扫描游戏库文件夹，只添加新游戏。
    LaunchedEffect(Unit) {
        LibraryFolders.autoScan(context, viewModel)
    }

    LaunchedEffect(message) {
        val text = message ?: return@LaunchedEffect
        snackbar.showSnackbar(text)
        viewModel.consumeMessage()
    }

    LaunchedEffect(receiveState) {
        if (receiveState is ReceiveState.Asking) {
            showReceive = true
        }
    }

    val selectedGame = games.find { it.id == selectedGameId }
    LaunchedEffect(games, selectedGameId) {
        if (selectedGameId != null && selectedGame == null) {
            selectedGameId = null
        }
    }

    if (showReceive) {
        ReceiveDialog(
            state = receiveState,
            onStart = {
                if (Build.VERSION.SDK_INT >= 33) {
                    askNotifications.launch(Manifest.permission.POST_NOTIFICATIONS)
                } else {
                    viewModel.startReceiving()
                }
            },
            onStop = viewModel::stopReceiving,
            onAnswer = ReceiveHub::answer,
            onClose = { showReceive = false },
        )
    }

    Surface(
        modifier = Modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.background,
        contentColor = MaterialTheme.colorScheme.onBackground,
    ) {
    BoxWithConstraints(
        modifier = Modifier.fillMaxSize(),
    ) {
        val wideLayout = maxWidth >= 600.dp
        val navBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()

        AnimatedContent(
            targetState = selectedGame?.id,
            transitionSpec = {
                if (targetState != null) {
                    (fadeIn(tween(220)) + slideInVertically(tween(260)) { it / 10 }) togetherWith fadeOut(tween(160))
                } else {
                    fadeIn(tween(200)) togetherWith (fadeOut(tween(180)) + slideOutVertically(tween(220)) { it / 12 })
                }
            },
            label = "rootNavigation",
        ) { activeDetailId ->
            val detailGame = activeDetailId?.let { id -> games.find { it.id == id } }
            if (detailGame != null) {
                Box(Modifier.fillMaxSize()) {
                    GameDetailScreen(
                        game = detailGame,
                        allGames = games,
                        viewModel = viewModel,
                        onBack = { selectedGameId = null },
                        onPlay = { viewModel.launch(context, detailGame) },
                    )
                    ConsoleSnackbarHost(
                        hostState = snackbar,
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .navigationBarsPadding()
                            .padding(horizontal = 16.dp, vertical = 14.dp),
                    )
                }
            } else if (wideLayout) {
                Row(modifier = Modifier.fillMaxSize()) {
                    ConsoleSideRail(
                        currentPage = page,
                        onSelect = { page = it },
                    )
                    Box(modifier = Modifier.weight(1f).fillMaxHeight()) {
                        MainTabContent(
                            page = page,
                            viewModel = viewModel,
                            receiveActive = receiveState !is ReceiveState.Off,
                            bottomContentPadding = navBottom + 24.dp,
                            onOpenGame = { selectedGameId = it },
                            onOpenReceive = { showReceive = true },
                        )
                        ConsoleSnackbarHost(
                            hostState = snackbar,
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .navigationBarsPadding()
                                .padding(horizontal = 24.dp, vertical = 16.dp),
                        )
                    }
                }
            } else {
                Box(modifier = Modifier.fillMaxSize()) {
                    MainTabContent(
                        page = page,
                        viewModel = viewModel,
                        receiveActive = receiveState !is ReceiveState.Off,
                        bottomContentPadding = navBottom + 96.dp,
                        onOpenGame = { selectedGameId = it },
                        onOpenReceive = { showReceive = true },
                    )
                    ConsoleSnackbarHost(
                        hostState = snackbar,
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .navigationBarsPadding()
                            .padding(start = 16.dp, end = 16.dp, bottom = 86.dp),
                    )
                    FloatingBottomDock(
                        currentPage = page,
                        onSelect = { page = it },
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .navigationBarsPadding()
                            .padding(horizontal = 24.dp, vertical = 12.dp),
                    )
                }
            }
        }
    }
    }
}

@Composable
private fun MainTabContent(
    page: AppPage,
    viewModel: LibraryViewModel,
    receiveActive: Boolean,
    bottomContentPadding: Dp,
    onOpenGame: (String) -> Unit,
    onOpenReceive: () -> Unit,
) {
    AnimatedContent(
        targetState = page,
        transitionSpec = { fadeIn(tween(180)) togetherWith fadeOut(tween(140)) },
        label = "tabSwitch",
    ) { target ->
        when (target) {
            AppPage.LIBRARY -> LibraryScreen(
                viewModel = viewModel,
                receiveActive = receiveActive,
                bottomContentPadding = bottomContentPadding,
                onOpenGame = onOpenGame,
                onOpenReceive = onOpenReceive,
            )

            AppPage.STATS -> StatsScreen(
                viewModel = viewModel,
                bottomContentPadding = bottomContentPadding,
                onOpenGame = onOpenGame,
            )

            AppPage.SETTINGS -> SettingsScreen(
                viewModel = viewModel,
                receiveActive = receiveActive,
                bottomContentPadding = bottomContentPadding,
                onOpenReceive = onOpenReceive,
            )
        }
    }
}

@Composable
private fun FloatingBottomDock(
    currentPage: AppPage,
    onSelect: (AppPage) -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = LocalAppPalette.current
    Surface(
        modifier = modifier.widthIn(max = 380.dp),
        shape = RoundedCornerShape(28.dp),
        color = palette.dockSurface,
        contentColor = MaterialTheme.colorScheme.onSurface,
        border = BorderStroke(1.dp, palette.dockBorder),
        shadowElevation = 14.dp,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            AppPage.entries.forEach { item ->
                val selected = item == currentPage
                val activeBg = MaterialTheme.colorScheme.primary.copy(alpha = if (palette.isDark) 0.22f else 0.14f)
                val tint = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(22.dp))
                        .background(if (selected) activeBg else Color.Transparent)
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                        ) { onSelect(item) }
                        .padding(vertical = 8.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(3.dp),
                    ) {
                        Icon(
                            imageVector = item.icon(),
                            contentDescription = item.label,
                            tint = tint,
                            modifier = Modifier.size(20.dp),
                        )
                        Text(
                            text = item.label,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                            color = tint,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ConsoleSideRail(
    currentPage: AppPage,
    onSelect: (AppPage) -> Unit,
) {
    val palette = LocalAppPalette.current
    Row(modifier = Modifier.fillMaxHeight()) {
        Surface(
            modifier = Modifier
                .width(84.dp)
                .fillMaxHeight(),
            color = palette.glassSurface,
            contentColor = MaterialTheme.colorScheme.onSurface,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .statusBarsPadding()
                    .navigationBarsPadding()
                    .padding(horizontal = 10.dp, vertical = 16.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.primary.copy(alpha = 0.16f),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)),
                    modifier = Modifier.size(44.dp),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = AppIcons.Gamepad,
                            contentDescription = "Gal4Android",
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(22.dp),
                        )
                    }
                }
                Spacer(Modifier.weight(1f))
                Column(
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    AppPage.entries.forEach { item ->
                        val selected = item == currentPage
                        val bg = if (selected) {
                            MaterialTheme.colorScheme.primary.copy(alpha = if (palette.isDark) 0.22f else 0.14f)
                        } else {
                            Color.Transparent
                        }
                        val tint = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(16.dp))
                                .background(bg)
                                .clickable { onSelect(item) }
                                .padding(vertical = 10.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Icon(
                                imageVector = item.icon(),
                                contentDescription = item.label,
                                tint = tint,
                                modifier = Modifier.size(22.dp),
                            )
                            Text(
                                text = item.label,
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                color = tint,
                            )
                        }
                    }
                }
                Spacer(Modifier.weight(1f))
            }
        }
        Box(
            modifier = Modifier
                .width(1.dp)
                .fillMaxHeight()
                .background(palette.glassBorder),
        )
    }
}

@Composable
private fun ConsoleSnackbarHost(
    hostState: SnackbarHostState,
    modifier: Modifier = Modifier,
) {
    val palette = LocalAppPalette.current
    SnackbarHost(
        hostState = hostState,
        modifier = modifier,
    ) { data ->
        Snackbar(
            snackbarData = data,
            shape = RoundedCornerShape(16.dp),
            containerColor = palette.glassElevated,
            contentColor = MaterialTheme.colorScheme.onSurface,
            actionColor = MaterialTheme.colorScheme.primary,
        )
    }
}
