package com.gal4mac.android

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.gal4mac.core.EngineType
import com.gal4mac.core.Game

data class Stats(
    val totalPlaySeconds: Long,
    val playedCount: Int,
    val totalGames: Int,
    val steamLinkedCount: Int,
    val longestGame: Game?,
    val lastPlayedGame: Game?,
    val topGames: List<Game>,
    val byEngine: List<Pair<EngineType, Int>>,
    val recentGames: List<Game>,
)

fun computeStats(games: List<Game>): Stats = Stats(
    totalPlaySeconds = games.sumOf { it.playSeconds },
    playedCount = games.count { it.playSeconds > 0 || it.lastPlayed != null },
    totalGames = games.size,
    steamLinkedCount = games.count { it.steamAppId != null },
    longestGame = games.filter { it.playSeconds > 0 }.maxByOrNull { it.playSeconds },
    lastPlayedGame = games.filter { it.lastPlayed != null }.maxByOrNull { it.lastPlayed ?: 0L },
    topGames = games.filter { it.playSeconds > 0 }.sortedByDescending { it.playSeconds }.take(5),
    byEngine = games.groupingBy { it.engine }.eachCount().entries
        .sortedByDescending { it.value }.map { it.key to it.value },
    recentGames = games.filter { it.lastPlayed != null }.sortedByDescending { it.lastPlayed ?: 0L }.take(6),
)

@Composable
fun StatsScreen(
    viewModel: LibraryViewModel,
    bottomContentPadding: Dp,
    onOpenGame: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val games by viewModel.games.collectAsState()
    val stats = remember(games) { computeStats(games) }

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
                text = "游玩统计",
                style = MaterialTheme.typography.headlineMedium,
                color = MaterialTheme.colorScheme.onSurface,
            )
            if (stats.totalGames > 0) {
                ConsolePill(
                    text = "已玩 ${stats.playedCount} / ${stats.totalGames}",
                    icon = AppIcons.Gamepad,
                )
            }
        }

        if (games.isEmpty()) {
            EmptyStats(bottomPadding = bottomContentPadding)
        } else {
            BoxWithConstraints(
                modifier = Modifier.weight(1f).fillMaxWidth(),
                contentAlignment = Alignment.TopCenter,
            ) {
                val wide = maxWidth >= 720.dp
                LazyColumn(
                    modifier = Modifier
                        .widthIn(max = 980.dp)
                        .fillMaxWidth(),
                    contentPadding = PaddingValues(
                        start = 16.dp,
                        end = 16.dp,
                        top = 2.dp,
                        bottom = bottomContentPadding + 16.dp,
                    ),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    item { HeroStatsCard(stats = stats) }
                    item { MetricBentoGrid(stats = stats, columns = if (wide) 4 else 2) }

                    if (wide) {
                        item {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(16.dp),
                                verticalAlignment = Alignment.Top,
                            ) {
                                Column(
                                    modifier = Modifier.weight(1f),
                                    verticalArrangement = Arrangement.spacedBy(16.dp),
                                ) {
                                    RankingPanel(games = stats.topGames, onOpenGame = onOpenGame)
                                    EnginePanel(items = stats.byEngine)
                                }
                                Column(
                                    modifier = Modifier.weight(1f),
                                    verticalArrangement = Arrangement.spacedBy(16.dp),
                                ) {
                                    RecentPanel(games = stats.recentGames, onOpenGame = onOpenGame)
                                }
                            }
                        }
                    } else {
                        item { RankingPanel(games = stats.topGames, onOpenGame = onOpenGame) }
                        item { RecentPanel(games = stats.recentGames, onOpenGame = onOpenGame) }
                        item { EnginePanel(items = stats.byEngine) }
                    }
                }
            }
        }
    }
}

@Composable
private fun HeroStatsCard(stats: Stats) {
    val palette = LocalAppPalette.current
    val ratio = if (stats.totalGames > 0) stats.playedCount.toFloat() / stats.totalGames else 0f
    val animatedRatio by animateFloatAsState(ratio, tween(600), label = "playedRatio")

    ConsolePanel(
        shape = RoundedCornerShape(24.dp),
        borderColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.30f),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .background(
                    Brush.linearGradient(
                        listOf(
                            MaterialTheme.colorScheme.primary.copy(alpha = if (palette.isDark) 0.16f else 0.08f),
                            MaterialTheme.colorScheme.secondary.copy(alpha = if (palette.isDark) 0.10f else 0.05f),
                            Color.Transparent,
                        ),
                    ),
                )
                .padding(20.dp),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        IconBadge(
                            icon = AppIcons.Schedule,
                            tint = MaterialTheme.colorScheme.primary,
                            size = 34.dp,
                            iconSize = 18.dp,
                        )
                        Text(
                            text = "累计陪伴时光",
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    ConsolePill(
                        text = "${(ratio * 100).toInt()}% 开启率",
                        containerColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.16f),
                        contentColor = MaterialTheme.colorScheme.primary,
                        borderColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.32f),
                    )
                }

                Text(
                    text = if (stats.totalPlaySeconds > 0) formatDuration(stats.totalPlaySeconds) else "等待启程",
                    style = MaterialTheme.typography.headlineLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                )

                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(7.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.surfaceContainerHighest),
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth(animatedRatio.coerceIn(0f, 1f))
                                .fillMaxHeight()
                                .clip(CircleShape)
                                .background(
                                    Brush.horizontalGradient(
                                        listOf(
                                            MaterialTheme.colorScheme.primary,
                                            MaterialTheme.colorScheme.secondary,
                                        ),
                                    ),
                                ),
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            text = "已体验 ${stats.playedCount} 款游戏",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Text(
                            text = "共收藏 ${stats.totalGames} 款",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun MetricBentoGrid(
    stats: Stats,
    columns: Int,
) {
    val topEngine = stats.byEngine.firstOrNull()
    val cards = listOf(
        Triple("最长游玩", stats.longestGame?.let { formatDuration(it.playSeconds) } ?: "—", stats.longestGame?.name ?: "还没玩过游戏"),
        Triple("最近启动", formatLastPlayed(stats.lastPlayedGame?.lastPlayed) ?: "—", stats.lastPlayedGame?.name ?: "暂无运行记录"),
        Triple("最常见引擎", topEngine?.first?.displayName ?: "—", topEngine?.let { "共有 ${it.second} 款" } ?: "暂无作品"),
        Triple("Steam 关联", "${stats.steamLinkedCount} 款", "占全部作品 ${if (stats.totalGames > 0) stats.steamLinkedCount * 100 / stats.totalGames else 0}%"),
    )
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        cards.chunked(columns).forEach { row ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                row.forEachIndexed { idx, (label, value, sub) ->
                    val tint = when ((cards.indexOfFirst { it.first == label } + idx) % 3) {
                        0 -> MaterialTheme.colorScheme.primary
                        1 -> MaterialTheme.colorScheme.secondary
                        else -> MaterialTheme.colorScheme.tertiary
                    }
                    MetricTile(
                        label = label,
                        value = value,
                        subtitle = sub,
                        tint = tint,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }
    }
}

@Composable
private fun MetricTile(
    label: String,
    value: String,
    subtitle: String,
    tint: Color,
    modifier: Modifier = Modifier,
) {
    ConsolePanel(
        modifier = modifier,
        shape = RoundedCornerShape(18.dp),
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
            )
            Text(
                text = value,
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                color = tint,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun RankingPanel(
    games: List<Game>,
    onOpenGame: (String) -> Unit,
) {
    val palette = LocalAppPalette.current
    SectionHeading(title = "游玩时长排行", trailing = "点按查看详情")
    Spacer(Modifier.height(6.dp))
    ConsolePanel(shape = RoundedCornerShape(20.dp)) {
        Column(modifier = Modifier.padding(vertical = 8.dp)) {
            if (games.isEmpty()) {
                PanelEmptyHint("使用内置运行器启动游戏并退出后，这里会自动累计游玩时长。")
            } else {
                val maxSeconds = games.first().playSeconds.coerceAtLeast(1L)
                games.forEachIndexed { index, game ->
                    if (index > 0) {
                        HorizontalDivider(color = palette.glassBorder, modifier = Modifier.padding(horizontal = 16.dp))
                    }
                    val ratio by animateFloatAsState(game.playSeconds.toFloat() / maxSeconds, tween(550), label = "rank$index")
                    val rankColor = when (index) {
                        0 -> Color(0xFFFBBF24)
                        1 -> MaterialTheme.colorScheme.secondary
                        2 -> MaterialTheme.colorScheme.tertiary
                        else -> MaterialTheme.colorScheme.primary
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onOpenGame(game.id) }
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Surface(
                            shape = RoundedCornerShape(9.dp),
                            color = rankColor.copy(alpha = 0.16f),
                            border = BorderStroke(1.dp, rankColor.copy(alpha = 0.35f)),
                            modifier = Modifier.size(26.dp),
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Text(
                                    text = "${index + 1}",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = rankColor,
                                )
                            }
                        }

                        GameCover(
                            game = game,
                            shape = RoundedCornerShape(8.dp),
                            modifier = Modifier
                                .width(36.dp)
                                .aspectRatio(3f / 4f),
                        )

                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = game.name,
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f).padding(end = 8.dp),
                                )
                                Text(
                                    text = formatDuration(game.playSeconds),
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = rankColor,
                                )
                            }
                            StatProgressBar(fraction = ratio, color = rankColor)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun EnginePanel(items: List<Pair<EngineType, Int>>) {
    val total = items.sumOf { it.second }.coerceAtLeast(1)
    SectionHeading(title = "引擎构成")
    Spacer(Modifier.height(6.dp))
    ConsolePanel(shape = RoundedCornerShape(20.dp)) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            if (items.isEmpty()) {
                PanelEmptyHint("导入游戏后这里会展示各引擎分布占比。")
            } else {
                items.forEach { (engine, count) ->
                    val tint = engineAccentColor(engine)
                    val fraction by animateFloatAsState(count.toFloat() / total, tween(550), label = engine.name)
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(8.dp)
                                        .clip(CircleShape)
                                        .background(tint),
                                )
                                Text(
                                    text = engine.displayName,
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.Medium,
                                )
                            }
                            Text(
                                text = "$count 款 (${count * 100 / total}%)",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        StatProgressBar(fraction = fraction, color = tint)
                    }
                }
            }
        }
    }
}

@Composable
private fun RecentPanel(
    games: List<Game>,
    onOpenGame: (String) -> Unit,
) {
    val palette = LocalAppPalette.current
    SectionHeading(title = "最近游玩", trailing = "点按进入详情")
    Spacer(Modifier.height(6.dp))
    ConsolePanel(shape = RoundedCornerShape(20.dp)) {
        Column(modifier = Modifier.padding(vertical = 6.dp)) {
            if (games.isEmpty()) {
                PanelEmptyHint("你最近打开过的游戏会按时间记录在这里。")
            } else {
                games.forEachIndexed { index, game ->
                    if (index > 0) {
                        HorizontalDivider(color = palette.glassBorder, modifier = Modifier.padding(horizontal = 16.dp))
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onOpenGame(game.id) }
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        GameCover(
                            game = game,
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier
                                .width(40.dp)
                                .aspectRatio(3f / 4f),
                        )
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(3.dp),
                        ) {
                            Text(
                                text = game.name,
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.SemiBold,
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
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun StatProgressBar(
    fraction: Float,
    color: Color,
) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(6.dp)
            .clip(CircleShape)
            .background(MaterialTheme.colorScheme.surfaceContainerHighest),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth(fraction.coerceIn(0.03f, 1f))
                .fillMaxHeight()
                .clip(CircleShape)
                .background(color),
        )
    }
}

@Composable
private fun PanelEmptyHint(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
    )
}

@Composable
private fun EmptyStats(bottomPadding: Dp) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 24.dp)
            .padding(bottom = bottomPadding),
        contentAlignment = Alignment.Center,
    ) {
        ConsolePanel(
            shape = RoundedCornerShape(26.dp),
            modifier = Modifier.widthIn(max = 380.dp),
        ) {
            Column(
                modifier = Modifier.padding(26.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                IconBadge(
                    icon = AppIcons.BarChart,
                    size = 60.dp,
                    iconSize = 30.dp,
                    tint = MaterialTheme.colorScheme.primary,
                )
                Text(
                    text = "还没有统计数据",
                    style = MaterialTheme.typography.titleLarge,
                    textAlign = TextAlign.Center,
                )
                Text(
                    text = "在游戏库添加并运行作品后，这里会汇总总时长、引擎占比与历史纪录。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
            }
        }
    }
}
