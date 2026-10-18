package com.gal4mac.android

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel

/** 与 Gal4Mac 侧边栏相同的三个页面。 */
enum class AppPage(val title: String) {
    LIBRARY("游戏库"),
    STATS("统计"),
    SETTINGS("设置"),
}

private val AppPage.icon: ImageVector
    get() = when (this) {
        AppPage.LIBRARY -> AppIcons.Gamepad
        AppPage.STATS -> AppIcons.BarChart
        AppPage.SETTINGS -> Icons.Default.Settings
    }

/** 应用外壳：手机用底部导航栏，平板（宽度 ≥ 600dp）用侧边导航栏。 */
@Composable
fun AppRoot(viewModel: LibraryViewModel = viewModel()) {
    var page by rememberSaveable { mutableStateOf(AppPage.LIBRARY) }
    val content = @Composable {
        AnimatedContent(
            targetState = page,
            transitionSpec = { fadeIn(tween(220)) togetherWith fadeOut(tween(150)) },
            label = "page",
        ) { target ->
            when (target) {
                AppPage.LIBRARY -> LibraryScreen(viewModel)
                AppPage.STATS -> StatsScreen(viewModel)
                AppPage.SETTINGS -> SettingsScreen(viewModel)
            }
        }
    }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        if (maxWidth >= 600.dp) {
            Row(Modifier.fillMaxSize()) {
                NavigationRail {
                    AppPage.entries.forEach { item ->
                        NavigationRailItem(
                            selected = page == item,
                            onClick = { page = item },
                            icon = { Icon(item.icon, contentDescription = null) },
                            label = { Text(item.title) },
                        )
                    }
                }
                Box(Modifier.weight(1f)) { content() }
            }
        } else {
            Scaffold(
                bottomBar = {
                    NavigationBar {
                        AppPage.entries.forEach { item ->
                            NavigationBarItem(
                                selected = page == item,
                                onClick = { page = item },
                                icon = { Icon(item.icon, contentDescription = null) },
                                label = { Text(item.title) },
                            )
                        }
                    }
                },
            ) { padding ->
                // 只扣掉底部导航栏占的高度；顶部状态栏留给各页面自己的标题栏处理。
                val bottom = PaddingValues(bottom = padding.calculateBottomPadding())
                Box(Modifier.fillMaxSize().padding(bottom).consumeWindowInsets(bottom)) {
                    content()
                }
            }
        }
    }
}
