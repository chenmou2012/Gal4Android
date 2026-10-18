package com.gal4mac.android

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.gal4mac.core.EngineType
import com.gal4mac.core.Game

private data class Stats(
    val games: List<Game>,
    val ranked: List<Game>,
    val recent: List<Game>,
    val totalSeconds: Long,
    val recentCount: Int,
    val engines: List<Pair<EngineType, Int>>,
)

private fun computeStats(games: List<Game>): Stats {
    val ranked = games.filter { it.playSeconds > 0 }.sortedByDescending { it.playSeconds }
    val recent = games.filter { (it.lastPlayed ?: 0L) > 0 }.sortedByDescending { it.lastPlayed }
    val cutoff = System.currentTimeMillis() - 30L * 86_400_000L
    val engines = games.groupingBy { it.engine }.eachCount().toList()
        .sortedWith(compareByDescending<Pair<EngineType, Int>> { it.second }.thenBy { it.first.ordinal })
    return Stats(
        games = games,
        ranked = ranked,
        recent = recent,
        totalSeconds = games.sumOf { it.playSeconds },
        recentCount = recent.count { (it.lastPlayed ?: 0L) >= cutoff },
        engines = engines,
    )
}

/** 游玩统计：与 Gal4Mac 的统计页相同的指标。 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StatsScreen(viewModel: LibraryViewModel) {
    val games by viewModel.games.collectAsState()
    val stats = remember(games) { computeStats(games) }

    Scaffold(
        contentWindowInsets = WindowInsets.safeDrawing,
        topBar = { TopAppBar(title = { Text("游玩统计", fontWeight = FontWeight.Bold) }) },
    ) { padding ->
        if (stats.ranked.isEmpty() && stats.recent.isEmpty()) {
            EmptyStats(Modifier.padding(padding))
            return@Scaffold
        }
        BoxWithConstraints(
            Modifier.fillMaxSize().padding(padding),
            contentAlignment = Alignment.TopCenter,
        ) {
            val wide = maxWidth >= 600.dp
            val twoPanels = maxWidth >= 840.dp
            Column(
                Modifier
                    .widthIn(max = 1000.dp)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                MetricGrid(stats, columns = if (wide) 4 else 2)
                if (twoPanels) {
                    Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                        RankingPanel(stats, Modifier.weight(1f))
                        EnginePanel(stats, Modifier.weight(1f))
                    }
                } else {
                    RankingPanel(stats, Modifier.fillMaxWidth())
                    EnginePanel(stats, Modifier.fillMaxWidth())
                }
                RecentPanel(stats)
                Text(
                    "统计只保存在这台设备上，每次玩完游戏都会更新。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
                    textAlign = TextAlign.Center,
                )
            }
        }
    }
}

@Composable
private fun EmptyStats(modifier: Modifier) {
    Column(
        modifier.fillMaxSize().padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Box(
            Modifier
                .size(96.dp)
                .background(
                    Brush.linearGradient(listOf(MaterialTheme.colorScheme.primaryContainer, MaterialTheme.colorScheme.tertiaryContainer)),
                    CircleShape,
                ),
            contentAlignment = Alignment.Center,
        ) {
            Icon(AppIcons.BarChart, contentDescription = null, modifier = Modifier.size(44.dp), tint = MaterialTheme.colorScheme.primary)
        }
        Spacer(Modifier.height(20.dp))
        Text("玩过的游戏会显示在这里", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(8.dp))
        Text(
            "开始玩一款游戏，退出后这里就会记录游玩时长。",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
    }
}

// ---------- 指标卡片 ----------

private data class Metric(val title: String, val value: String, val icon: ImageVector? = null, val highlight: Boolean = false)

@Composable
private fun MetricGrid(stats: Stats, columns: Int) {
    val average = if (stats.ranked.isEmpty()) "—" else formatDuration(stats.totalSeconds / stats.ranked.size)
    val metrics = listOf(
        Metric("累计时长", formatDuration(stats.totalSeconds), AppIcons.Schedule, highlight = true),
        Metric("游戏总数", "${stats.games.size}", AppIcons.Gamepad),
        Metric("已游玩", "${stats.ranked.size}"),
        Metric("未游玩", "${stats.games.size - stats.ranked.size}"),
        Metric("近 30 天游玩", "${stats.recentCount}"),
        Metric("平均每款时长", average),
        Metric("最常玩", stats.ranked.firstOrNull()?.name ?: "—"),
        Metric("最近游玩", stats.recent.firstOrNull()?.name ?: "—"),
    )
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        metrics.chunked(columns).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                row.forEach { MetricCard(it, Modifier.weight(1f)) }
                repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

@Composable
private fun MetricCard(metric: Metric, modifier: Modifier) {
    val colors = MaterialTheme.colorScheme
    val background = if (metric.highlight) {
        Brush.linearGradient(listOf(colors.primaryContainer, colors.tertiaryContainer))
    } else {
        Brush.linearGradient(listOf(colors.surfaceContainerHigh, colors.surfaceContainerHigh))
    }
    val content = if (metric.highlight) colors.onPrimaryContainer else colors.onSurface
    Box(
        modifier
            .height(88.dp)
            .background(background, MaterialTheme.shapes.large)
            .padding(horizontal = 16.dp, vertical = 12.dp),
    ) {
        Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.SpaceBetween) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (metric.icon != null) {
                    Icon(metric.icon, contentDescription = null, modifier = Modifier.size(16.dp), tint = if (metric.highlight) content else colors.primary)
                    Spacer(Modifier.width(6.dp))
                }
                Text(metric.title, style = MaterialTheme.typography.labelMedium, color = if (metric.highlight) content else colors.onSurfaceVariant)
            }
            Text(
                metric.value,
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                color = content,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

// ---------- 面板 ----------

@Composable
private fun Panel(title: String, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainerHigh, modifier = modifier) {
        Column(Modifier.padding(16.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(12.dp))
            content()
        }
    }
}

@Composable
private fun PanelHint(text: String) {
    Box(Modifier.fillMaxWidth().height(80.dp), contentAlignment = Alignment.Center) {
        Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
    }
}

/** 圆角横条，按比例填充，出现时有一点动画。 */
@Composable
private fun Bar(fraction: Float, brush: Brush, modifier: Modifier = Modifier) {
    val animated by animateFloatAsState(fraction.coerceIn(0f, 1f), tween(600), label = "bar")
    Box(
        modifier
            .fillMaxWidth()
            .height(8.dp)
            .background(MaterialTheme.colorScheme.surfaceVariant, RoundedCornerShape(4.dp)),
    ) {
        if (animated > 0f) {
            Box(
                Modifier
                    .fillMaxWidth(maxOf(animated, 0.02f))
                    .fillMaxHeight()
                    .background(brush, RoundedCornerShape(4.dp)),
            )
        }
    }
}

@Composable
private fun RankingPanel(stats: Stats, modifier: Modifier) {
    val brush = Brush.horizontalGradient(listOf(MaterialTheme.colorScheme.primary, MaterialTheme.colorScheme.tertiary))
    Panel("游玩时长排行", modifier) {
        if (stats.ranked.isEmpty()) {
            PanelHint("玩完游戏后，这里会显示累计时长。")
            return@Panel
        }
        val max = stats.ranked.first().playSeconds.coerceAtLeast(1)
        Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
            stats.ranked.take(8).forEachIndexed { index, game ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "${index + 1}",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold,
                        color = if (index < 3) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.width(22.dp),
                    )
                    GameCover(game, Modifier.size(width = 36.dp, height = 48.dp), MaterialTheme.shapes.small)
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                game.name,
                                style = MaterialTheme.typography.bodyMedium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                formatDuration(game.playSeconds),
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Spacer(Modifier.height(6.dp))
                        Bar(game.playSeconds.toFloat() / max, brush)
                    }
                }
            }
        }
    }
}

@Composable
private fun EnginePanel(stats: Stats, modifier: Modifier) {
    val brush = Brush.horizontalGradient(listOf(MaterialTheme.colorScheme.tertiary, MaterialTheme.colorScheme.primary))
    Panel("引擎分布", modifier) {
        if (stats.engines.isEmpty()) {
            PanelHint("导入游戏后，这里会显示引擎分布。")
            return@Panel
        }
        val total = stats.games.size.coerceAtLeast(1)
        Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
            stats.engines.forEach { (engine, count) ->
                Column {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            if (engine == EngineType.UNKNOWN) "其他" else engine.displayName,
                            style = MaterialTheme.typography.bodyMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        Text(
                            "$count 款 · ${Math.round(count * 100.0 / total)}%",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Spacer(Modifier.height(6.dp))
                    Bar(count.toFloat() / total, brush)
                }
            }
        }
    }
}

@Composable
private fun RecentPanel(stats: Stats) {
    Panel("最近游玩", Modifier.fillMaxWidth()) {
        if (stats.recent.isEmpty()) {
            PanelHint("玩完游戏后，这里会显示最近的游玩记录。")
            return@Panel
        }
        Column {
            stats.recent.take(8).forEachIndexed { index, game ->
                if (index > 0) HorizontalDivider(Modifier.padding(vertical = 8.dp), color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    GameCover(game, Modifier.size(40.dp), CircleShape)
                    Spacer(Modifier.width(12.dp))
                    Text(
                        game.name,
                        style = MaterialTheme.typography.bodyLarge,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    Spacer(Modifier.width(8.dp))
                    Column(horizontalAlignment = Alignment.End) {
                        Text(
                            if (game.playSeconds > 0) formatDuration(game.playSeconds) else "—",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary,
                        )
                        Text(
                            formatLastPlayed(game.lastPlayed) ?: "",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}
