package com.gal4mac.android

import android.graphics.Bitmap
import android.graphics.Color as AndroidColor
import android.util.LruCache
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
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
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.gal4mac.core.EngineType
import com.gal4mac.core.Game
import com.gal4mac.core.WineLocale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.abs

private val coverCache = bitmapLruCache(24 * 1024 * 1024)
private val accentCache = LruCache<String, Int>(64)

private val placeholderPalettes = listOf(
    Color(0xFF4B3D8F) to Color(0xFF17132B),
    Color(0xFF235A73) to Color(0xFF0E212E),
    Color(0xFF6E355E) to Color(0xFF241122),
    Color(0xFF335C67) to Color(0xFF13222A),
    Color(0xFF5D4B7A) to Color(0xFF1C172B),
    Color(0xFF2F6B5D) to Color(0xFF10241F),
)

internal fun defaultAccentFor(game: Game): Color =
    placeholderPalettes[abs(game.id.hashCode()) % placeholderPalettes.size].first

@Composable
internal fun rememberCover(game: Game): Bitmap? {
    val context = LocalContext.current
    val version by Covers.version.collectAsState()
    val key = "${game.id}@$version"
    var bitmap by remember(key) { mutableStateOf(coverCache.get(key)) }

    LaunchedEffect(key) {
        if (bitmap == null) {
            val loaded = withContext(Dispatchers.IO) { Covers.load(context, game) }
            if (loaded != null) {
                coverCache.put(key, loaded)
                bitmap = loaded
            }
        }
    }
    return bitmap
}

@Composable
internal fun rememberCoverAccent(game: Game, cover: Bitmap?): Color {
    val version by Covers.version.collectAsState()
    val key = "${game.id}@$version"
    val fallback = remember(game.id) { defaultAccentFor(game) }
    var extracted by remember(key, cover) {
        val cached = accentCache.get(key)
        mutableStateOf(cached?.let { Color(it) } ?: fallback)
    }

    LaunchedEffect(key, cover) {
        if (cover == null) {
            extracted = fallback
            return@LaunchedEffect
        }
        val cached = accentCache.get(key)
        if (cached != null) {
            extracted = Color(cached)
            return@LaunchedEffect
        }
        val computed = withContext(Dispatchers.Default) { extractVibrantAccent(cover, fallback) }
        accentCache.put(key, computed.toArgb())
        extracted = computed
    }
    return extracted
}

private fun extractVibrantAccent(bitmap: Bitmap, fallback: Color): Color {
    val w = bitmap.width
    val h = bitmap.height
    if (w <= 0 || h <= 0) return fallback
    val stepX = (w / 10).coerceAtLeast(1)
    val stepY = (h / 12).coerceAtLeast(1)
    var rSum = 0L
    var gSum = 0L
    var bSum = 0L
    var weightSum = 0L
    val hsv = FloatArray(3)
    var y = stepY / 2
    while (y < h) {
        var x = stepX / 2
        while (x < w) {
            val pixel = bitmap.getPixel(x, y)
            if (AndroidColor.alpha(pixel) > 128) {
                AndroidColor.colorToHSV(pixel, hsv)
                val sat = hsv[1]
                val value = hsv[2]
                // 优先高饱和度、非过暗过白的主题色像素
                val weight = if (value in 0.16f..0.92f) 1L + (sat * 10f).toLong() else 1L
                rSum += AndroidColor.red(pixel) * weight
                gSum += AndroidColor.green(pixel) * weight
                bSum += AndroidColor.blue(pixel) * weight
                weightSum += weight
            }
            x += stepX
        }
        y += stepY
    }
    if (weightSum == 0L) return fallback
    val avg = AndroidColor.rgb(
        (rSum / weightSum).toInt().coerceIn(0, 255),
        (gSum / weightSum).toInt().coerceIn(0, 255),
        (bSum / weightSum).toInt().coerceIn(0, 255),
    )
    AndroidColor.colorToHSV(avg, hsv)
    hsv[1] = hsv[1].coerceIn(0.42f, 0.78f)
    hsv[2] = hsv[2].coerceIn(0.56f, 0.86f)
    return Color(AndroidColor.HSVToColor(hsv))
}

internal fun placeholderGradient(game: Game): Brush {
    val (top, bottom) = placeholderPalettes[abs(game.id.hashCode()) % placeholderPalettes.size]
    return Brush.verticalGradient(listOf(top, bottom))
}

internal fun playStats(game: Game): String {
    val last = formatLastPlayed(game.lastPlayed)
    return when {
        game.playSeconds > 0 && last != null -> "${formatDuration(game.playSeconds)} · $last"
        game.playSeconds > 0 -> "已玩 ${formatDuration(game.playSeconds)}"
        last != null -> last
        else -> "暂未游玩"
    }
}

internal fun engineAccentColor(engine: EngineType): Color = when (engine) {
    EngineType.UNITY -> Color(0xFF7B8BFF)
    EngineType.SIGLUS, EngineType.REAL_LIVE -> Color(0xFF4FD1C5)
    EngineType.KIRIKIRI -> Color(0xFFF472B6)
    EngineType.TYRANO_SCRIPT -> Color(0xFFFBBF24)
    EngineType.RENPY -> Color(0xFFA78BFA)
    EngineType.ARTEMIS, EngineType.YURIS -> Color(0xFF60A5FA)
    EngineType.NSCRIPTER -> Color(0xFFFB923C)
    EngineType.UNKNOWN -> Color(0xFF94A3B8)
}

/** 干净无遮挡的游戏封面卡片，默认带 1dp 玻璃边框。 */
@Composable
internal fun GameCover(
    game: Game,
    modifier: Modifier = Modifier,
    shape: Shape = MaterialTheme.shapes.medium,
    border: BorderStroke? = BorderStroke(1.dp, LocalAppPalette.current.glassBorder),
) {
    val cover = rememberCover(game)
    Surface(
        modifier = modifier,
        shape = shape,
        color = MaterialTheme.colorScheme.surfaceContainer,
        contentColor = MaterialTheme.colorScheme.onSurface,
        border = border,
    ) {
        if (cover != null) {
            Image(
                bitmap = cover.asImageBitmap(),
                contentDescription = game.name,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop,
            )
        } else {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(placeholderGradient(game)),
                contentAlignment = Alignment.Center,
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.padding(14.dp),
                ) {
                    Surface(
                        shape = CircleShape,
                        color = Color.White.copy(alpha = 0.12f),
                        modifier = Modifier.size(48.dp),
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Text(
                                text = game.name.take(1).uppercase(),
                                style = MaterialTheme.typography.titleLarge,
                                color = Color.White.copy(alpha = 0.9f),
                            )
                        }
                    }
                    Text(
                        text = game.engine.displayName,
                        style = MaterialTheme.typography.labelSmall,
                        color = Color.White.copy(alpha = 0.7f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

/** 掌机玻璃卡片容器。 */
@Composable
internal fun ConsolePanel(
    modifier: Modifier = Modifier,
    shape: Shape = MaterialTheme.shapes.large,
    containerColor: Color = LocalAppPalette.current.glassSurface,
    contentColor: Color = MaterialTheme.colorScheme.onSurface,
    borderColor: Color = LocalAppPalette.current.glassBorder,
    content: @Composable ColumnScope.() -> Unit,
) {
    Surface(
        modifier = modifier,
        shape = shape,
        color = containerColor,
        contentColor = contentColor,
        border = BorderStroke(1.dp, borderColor),
    ) {
        Column(content = content)
    }
}

/** 分组小标题。 */
@Composable
internal fun SectionHeading(
    title: String,
    modifier: Modifier = Modifier,
    trailing: String? = null,
    trailingContent: (@Composable () -> Unit)? = null,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 4.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (trailingContent != null) {
            trailingContent()
        } else if (trailing != null) {
            Text(
                text = trailing,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f),
            )
        }
    }
}

/** 图标圆角徽章。 */
@Composable
internal fun IconBadge(
    icon: ImageVector,
    modifier: Modifier = Modifier,
    tint: Color = MaterialTheme.colorScheme.primary,
    containerColor: Color = tint.copy(alpha = 0.15f),
    size: Dp = 38.dp,
    iconSize: Dp = 20.dp,
) {
    Box(
        modifier = modifier
            .size(size)
            .clip(RoundedCornerShape(11.dp))
            .background(containerColor),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = tint,
            modifier = Modifier.size(iconSize),
        )
    }
}

/** 轻量胶囊信息标签。 */
@Composable
internal fun ConsolePill(
    text: String,
    modifier: Modifier = Modifier,
    containerColor: Color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.85f),
    contentColor: Color = MaterialTheme.colorScheme.onSurfaceVariant,
    borderColor: Color = LocalAppPalette.current.glassBorder,
    icon: ImageVector? = null,
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(99.dp),
        color = containerColor,
        border = BorderStroke(1.dp, borderColor),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            if (icon != null) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = contentColor,
                    modifier = Modifier.size(13.dp),
                )
            }
            Text(
                text = text,
                style = MaterialTheme.typography.labelSmall,
                color = contentColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/** 按引擎类型着色的专属标签。 */
@Composable
internal fun EngineBadge(
    engine: EngineType,
    modifier: Modifier = Modifier,
) {
    val palette = LocalAppPalette.current
    val color = engineAccentColor(engine)
    ConsolePill(
        text = engine.displayName,
        modifier = modifier,
        containerColor = color.copy(alpha = if (palette.isDark) 0.14f else 0.12f),
        contentColor = if (palette.isDark) color else lerp(color, Color(0xFF101320), 0.42f),
        borderColor = color.copy(alpha = 0.30f),
    )
}

/** 高对比度掌机主启动按钮。 */
@Composable
internal fun PlayPrimaryButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    text: String = "开始游戏",
    accentColor: Color = MaterialTheme.colorScheme.primary,
    compact: Boolean = false,
) {
    val onAccent = if (accentColor.luminance() > 0.45f) Color(0xFF0E121B) else Color.White
    Button(
        onClick = onClick,
        modifier = modifier.height(if (compact) 40.dp else 48.dp),
        shape = RoundedCornerShape(if (compact) 12.dp else 15.dp),
        contentPadding = PaddingValues(horizontal = if (compact) 14.dp else 20.dp),
        colors = ButtonDefaults.buttonColors(
            containerColor = accentColor,
            contentColor = onAccent,
        ),
    ) {
        Icon(
            imageVector = Icons.Default.PlayArrow,
            contentDescription = null,
            modifier = Modifier.size(if (compact) 18.dp else 20.dp),
        )
        Spacer(Modifier.width(6.dp))
        Text(
            text = text,
            style = if (compact) MaterialTheme.typography.labelLarge else MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
        )
    }
}

/** 排序/筛选胶囊按钮。 */
@Composable
internal fun ConsoleFilterPill(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    leadingIcon: ImageVector? = null,
    accentColor: Color = MaterialTheme.colorScheme.primary,
) {
    val palette = LocalAppPalette.current
    val bg by animateColorAsState(
        if (selected) accentColor.copy(alpha = if (palette.isDark) 0.22f else 0.14f)
        else palette.glassSurface,
        label = "pillBg",
    )
    val border by animateColorAsState(
        if (selected) accentColor.copy(alpha = 0.55f) else palette.glassBorder,
        label = "pillBorder",
    )
    val textColor by animateColorAsState(
        if (selected) accentColor else MaterialTheme.colorScheme.onSurfaceVariant,
        label = "pillText",
    )
    Surface(
        onClick = onClick,
        modifier = modifier,
        shape = RoundedCornerShape(99.dp),
        color = bg,
        border = BorderStroke(1.dp, border),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            if (leadingIcon != null) {
                Icon(
                    imageVector = leadingIcon,
                    contentDescription = null,
                    tint = textColor,
                    modifier = Modifier.size(15.dp),
                )
            }
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                color = textColor,
                maxLines = 1,
            )
        }
    }
}

/** 分组操作面板（内置圆角边框，用于设置与游戏配置列表）。 */
@Composable
internal fun ActionGroup(
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    ConsolePanel(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        content = content,
    )
}

/** [ActionGroup] 中的单行设置/操作项。 */
@Composable
internal fun ActionRow(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    icon: ImageVector? = null,
    iconTint: Color = MaterialTheme.colorScheme.primary,
    titleColor: Color = MaterialTheme.colorScheme.onSurface,
    trailing: (@Composable () -> Unit)? = null,
    enabled: Boolean = true,
    onClick: (() -> Unit)? = null,
) {
    val rowModifier = modifier
        .fillMaxWidth()
        .then(if (onClick != null && enabled) Modifier.clickable(onClick = onClick) else Modifier)
        .padding(horizontal = 14.dp, vertical = 12.dp)

    Row(
        modifier = rowModifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (icon != null) {
            IconBadge(
                icon = icon,
                tint = if (enabled) iconTint else MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.Medium,
                color = if (enabled) titleColor else titleColor.copy(alpha = 0.45f),
            )
            if (subtitle != null) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        if (trailing != null) {
            trailing()
        }
    }
}

/** 三档语言环境切换条（游戏详情与导入向导共用）。 */
@Composable
internal fun LocaleSelector(
    selected: WineLocale,
    onSelect: (WineLocale) -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = LocalAppPalette.current
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLowest.copy(alpha = if (palette.isDark) 0.7f else 1f),
        border = BorderStroke(1.dp, palette.glassBorder),
    ) {
        Row(
            modifier = Modifier.padding(4.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            WineLocale.entries.forEach { locale ->
                val active = locale == selected
                val bg by animateColorAsState(
                    if (active) MaterialTheme.colorScheme.primary else Color.Transparent,
                    label = "localeBg",
                )
                val fg by animateColorAsState(
                    if (active) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                    label = "localeFg",
                )
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(10.dp))
                        .background(bg)
                        .clickable { onSelect(locale) }
                        .padding(vertical = 9.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = locale.displayName,
                        style = MaterialTheme.typography.labelLarge,
                        color = fg,
                        maxLines = 1,
                    )
                }
            }
        }
    }
}

/** 统一加载状态行。 */
@Composable
internal fun BusyIndicatorRow(
    text: String,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(vertical = 22.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CircularProgressIndicator(
            modifier = Modifier.size(18.dp),
            strokeWidth = 2.dp,
            color = MaterialTheme.colorScheme.primary,
        )
        Spacer(Modifier.width(10.dp))
        Text(
            text = text,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/** 统一提示/警示信息条。 */
@Composable
internal fun ConsoleHint(
    text: String,
    modifier: Modifier = Modifier,
    isWarning: Boolean = false,
    icon: ImageVector? = if (isWarning) Icons.Default.Warning else Icons.Default.Info,
) {
    val palette = LocalAppPalette.current
    val bg = if (isWarning) palette.warningContainer else MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.7f)
    val tint = if (isWarning) palette.warning else MaterialTheme.colorScheme.primary
    val textColor = if (isWarning) tint else MaterialTheme.colorScheme.onSurfaceVariant

    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        color = bg,
        border = BorderStroke(1.dp, if (isWarning) tint.copy(alpha = 0.3f) else palette.glassBorder),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.Top,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (icon != null) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = tint,
                    modifier = Modifier
                        .padding(top = 1.dp)
                        .size(16.dp),
                )
            }
            Text(
                text = text,
                style = MaterialTheme.typography.bodySmall,
                color = textColor,
            )
        }
    }
}

/** 导入步骤指示器。 */
@Composable
internal fun StepProgressHeader(
    steps: List<String>,
    activeIndex: Int,
    modifier: Modifier = Modifier,
) {
    val palette = LocalAppPalette.current
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        steps.forEachIndexed { index, label ->
            val current = index == activeIndex
            val done = index < activeIndex
            val barColor = when {
                current -> MaterialTheme.colorScheme.primary
                done -> palette.success
                else -> MaterialTheme.colorScheme.surfaceContainerHighest
            }
            val textColor = when {
                current -> MaterialTheme.colorScheme.primary
                done -> palette.success
                else -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.65f)
            }
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(3.dp)
                        .clip(RoundedCornerShape(99.dp))
                        .background(barColor),
                )
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = if (current) FontWeight.Bold else FontWeight.Medium,
                    color = textColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

/** 统一玻璃拟态弹窗框架，避免原生 AlertDialog 与暗色掌机界面割裂。 */
@Composable
internal fun ConsoleDialog(
    onDismissRequest: () -> Unit,
    title: String,
    subtitle: String? = null,
    icon: ImageVector? = null,
    iconTint: Color = MaterialTheme.colorScheme.primary,
    dismissible: Boolean = true,
    scrollableContent: Boolean = false,
    buttons: @Composable RowScope.() -> Unit,
    content: @Composable ColumnScope.() -> Unit,
) {
    val palette = LocalAppPalette.current
    Dialog(
        onDismissRequest = onDismissRequest,
        properties = DialogProperties(
            dismissOnBackPress = dismissible,
            dismissOnClickOutside = dismissible,
            usePlatformDefaultWidth = false,
        ),
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 24.dp)
                .widthIn(max = 480.dp)
                .heightIn(max = 640.dp),
            shape = RoundedCornerShape(26.dp),
            color = palette.glassElevated,
            contentColor = MaterialTheme.colorScheme.onSurface,
            border = BorderStroke(1.dp, palette.glassBorderStrong),
            tonalElevation = 0.dp,
        ) {
            Column(modifier = Modifier.padding(20.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    if (icon != null) {
                        IconBadge(icon = icon, tint = iconTint, size = 40.dp)
                    }
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        Text(
                            text = title,
                            style = MaterialTheme.typography.titleLarge,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        if (subtitle != null) {
                            Text(
                                text = subtitle,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
                Spacer(Modifier.height(14.dp))
                HorizontalDivider(color = palette.glassBorder)
                Spacer(Modifier.height(14.dp))
                val bodyModifier = Modifier
                    .weight(1f, fill = false)
                    .then(if (scrollableContent) Modifier.verticalScroll(rememberScrollState()) else Modifier)
                Column(
                    modifier = bodyModifier,
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    content = content,
                )
                Spacer(Modifier.height(18.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically,
                    content = buttons,
                )
            }
        }
    }
}

/** 统一样式的底部抽屉面板。 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ConsoleSheet(
    onDismissRequest: () -> Unit,
    title: String,
    subtitle: String? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val palette = LocalAppPalette.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismissRequest,
        sheetState = sheetState,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        contentColor = MaterialTheme.colorScheme.onSurface,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 20.dp, end = 20.dp, bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.headlineSmall,
                )
                if (subtitle != null) {
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            HorizontalDivider(color = palette.glassBorder)
            content()
        }
    }
}
