package com.gal4mac.android

import android.graphics.Bitmap
import android.os.Build
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Info
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.lerp
import com.gal4mac.core.Game
import kotlinx.coroutines.launch
import kotlin.math.absoluteValue

/**
 * 掌机风格的 Cover-Flow 沉浸式轮播视图。
 * 封面保持纯净无遮挡，主色调氛围光与标题操作区置于封面外围。
 */
@Composable
fun GameCarousel(
    games: List<Game>,
    bottomPadding: Dp = 0.dp,
    onPlay: (Game) -> Unit,
    onOpenDetail: (Game) -> Unit,
    modifier: Modifier = Modifier,
) {
    if (games.isEmpty()) return

    var focusedGameId by rememberSaveable { mutableStateOf(games.first().id) }
    val resolvedIndex = games.indexOfFirst { it.id == focusedGameId }.takeIf { it >= 0 } ?: 0
    val pagerState = rememberPagerState(initialPage = resolvedIndex) { games.size }
    val scope = rememberCoroutineScope()
    val focusRequester = remember { FocusRequester() }

    LaunchedEffect(pagerState.currentPage, games) {
        games.getOrNull(pagerState.currentPage)?.let { focusedGameId = it.id }
    }
    LaunchedEffect(games) {
        val target = games.indexOfFirst { it.id == focusedGameId }.takeIf { it >= 0 } ?: 0
        if (target != pagerState.currentPage && target < games.size) {
            pagerState.scrollToPage(target)
        }
    }

    val activeIndex = pagerState.currentPage.coerceIn(0, games.lastIndex)
    val activeGame = games[activeIndex]
    val activeCover = rememberCover(activeGame)
    val rawAccent = rememberCoverAccent(activeGame, activeCover)
    val accent by animateColorAsState(
        targetValue = rawAccent,
        animationSpec = tween(420),
        label = "carouselAccent",
    )

    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .focusRequester(focusRequester)
            .focusable()
            .onPreviewKeyEvent { event ->
                if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                when (event.key) {
                    Key.DirectionLeft -> {
                        if (pagerState.currentPage > 0) {
                            scope.launch { pagerState.animateScrollToPage(pagerState.currentPage - 1) }
                        }
                        true
                    }
                    Key.DirectionRight -> {
                        if (pagerState.currentPage < games.lastIndex) {
                            scope.launch { pagerState.animateScrollToPage(pagerState.currentPage + 1) }
                        }
                        true
                    }
                    Key.Enter, Key.DirectionCenter, Key.ButtonA -> {
                        onPlay(activeGame)
                        true
                    }
                    Key.ButtonX, Key.Menu -> {
                        onOpenDetail(activeGame)
                        true
                    }
                    else -> false
                }
            },
    ) {
        CarouselAmbientBackdrop(
            game = activeGame,
            cover = activeCover,
            accent = accent,
        )

        val containerWidth = maxWidth
        val containerHeight = maxHeight
        val landscapeSplit = containerWidth >= 600.dp && containerWidth > containerHeight
        if (landscapeSplit) {
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(bottom = bottomPadding, top = 8.dp, start = 20.dp, end = 24.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(24.dp),
            ) {
                Box(
                    modifier = Modifier
                        .weight(1.12f)
                        .fillMaxHeight(),
                    contentAlignment = Alignment.Center,
                ) {
                    val cardWidth = (containerHeight * 0.62f).coerceIn(180.dp, 280.dp)
                    HorizontalPager(
                        state = pagerState,
                        contentPadding = PaddingValues(horizontal = ((containerWidth * 0.5f - cardWidth) / 2f).coerceAtLeast(36.dp)),
                        pageSpacing = 14.dp,
                        beyondViewportPageCount = 2,
                        modifier = Modifier.fillMaxWidth(),
                    ) { index ->
                        val offset = ((pagerState.currentPage - index) + pagerState.currentPageOffsetFraction).absoluteValue
                        CarouselPosterCard(
                            game = games[index],
                            cardWidth = cardWidth,
                            pageOffset = offset,
                            accent = accent,
                            focused = index == activeIndex,
                            onClick = {
                                if (index == pagerState.currentPage) onOpenDetail(games[index])
                                else scope.launch { pagerState.animateScrollToPage(index) }
                            },
                        )
                    }
                    CarouselNavArrows(
                        canPrev = activeIndex > 0,
                        canNext = activeIndex < games.lastIndex,
                        onPrev = { scope.launch { pagerState.animateScrollToPage(activeIndex - 1) } },
                        onNext = { scope.launch { pagerState.animateScrollToPage(activeIndex + 1) } },
                    )
                }

                SpotlightInfoPanel(
                    game = activeGame,
                    accent = accent,
                    pageCount = games.size,
                    activeIndex = activeIndex,
                    onPlay = { onPlay(activeGame) },
                    onOpenDetail = { onOpenDetail(activeGame) },
                    onSelectPage = { idx -> scope.launch { pagerState.animateScrollToPage(idx) } },
                    modifier = Modifier.weight(0.88f),
                )
            }
        } else {
            val cardWidth = (minOf(containerWidth * 0.66f, containerHeight * 0.42f)).coerceIn(190.dp, 290.dp)
            val sideInset = ((containerWidth - cardWidth) / 2f).coerceAtLeast(24.dp)

            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(bottom = bottomPadding + 8.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                    contentAlignment = Alignment.Center,
                ) {
                    HorizontalPager(
                        state = pagerState,
                        contentPadding = PaddingValues(horizontal = sideInset),
                        pageSpacing = 14.dp,
                        beyondViewportPageCount = 2,
                        modifier = Modifier.fillMaxWidth(),
                    ) { index ->
                        val offset = ((pagerState.currentPage - index) + pagerState.currentPageOffsetFraction).absoluteValue
                        CarouselPosterCard(
                            game = games[index],
                            cardWidth = cardWidth,
                            pageOffset = offset,
                            accent = accent,
                            focused = index == activeIndex,
                            onClick = {
                                if (index == pagerState.currentPage) onOpenDetail(games[index])
                                else scope.launch { pagerState.animateScrollToPage(index) }
                            },
                        )
                    }

                    if (containerWidth >= 520.dp && games.size > 1) {
                        CarouselNavArrows(
                            canPrev = activeIndex > 0,
                            canNext = activeIndex < games.lastIndex,
                            onPrev = { scope.launch { pagerState.animateScrollToPage(activeIndex - 1) } },
                            onNext = { scope.launch { pagerState.animateScrollToPage(activeIndex + 1) } },
                        )
                    }
                }

                PortraitSpotlightDeck(
                    game = activeGame,
                    accent = accent,
                    pageCount = games.size,
                    activeIndex = activeIndex,
                    onPlay = { onPlay(activeGame) },
                    onOpenDetail = { onOpenDetail(activeGame) },
                    onSelectPage = { idx -> scope.launch { pagerState.animateScrollToPage(idx) } },
                    modifier = Modifier
                        .fillMaxWidth()
                        .widthIn(max = 460.dp)
                        .padding(horizontal = 24.dp),
                )
            }
        }
    }
}

@Composable
private fun CarouselAmbientBackdrop(
    game: Game,
    cover: Bitmap?,
    accent: Color,
) {
    val bg = MaterialTheme.colorScheme.background
    val palette = LocalAppPalette.current
    val spotlightAlpha = if (palette.isDark) 0.34f else 0.16f

    Box(modifier = Modifier.fillMaxSize()) {
        if (cover != null && Build.VERSION.SDK_INT >= 31) {
            Image(
                bitmap = cover.asImageBitmap(),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .fillMaxSize()
                    .blur(56.dp)
                    .alpha(if (palette.isDark) 0.32f else 0.14f),
            )
        } else {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(placeholderGradient(game))
                    .alpha(if (palette.isDark) 0.25f else 0.1f),
            )
        }

        // 从居中主卡片位置放射出温和的氛围聚光灯
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.radialGradient(
                        colors = listOf(
                            accent.copy(alpha = spotlightAlpha),
                            bg.copy(alpha = if (palette.isDark) 0.72f else 0.84f),
                            bg,
                        ),
                        radius = 1150f,
                    ),
                ),
        )

        // 底部渐隐至纯背景色，保障文字按钮可读性
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        0.0f to bg.copy(alpha = 0.55f),
                        0.38f to Color.Transparent,
                        0.72f to bg.copy(alpha = 0.75f),
                        1.0f to bg,
                    ),
                ),
        )
    }
}

/** 100% 纯净的 3:4 封面海报卡片，不叠压任何文字或暗角遮罩。 */
@Composable
private fun CarouselPosterCard(
    game: Game,
    cardWidth: Dp,
    pageOffset: Float,
    accent: Color,
    focused: Boolean,
    onClick: () -> Unit,
) {
    val palette = LocalAppPalette.current
    val t = 1f - pageOffset.coerceIn(0f, 1f)
    val scale = lerp(0.84f, 1.0f, t)
    val cardAlpha = lerp(0.54f, 1.0f, t)
    val shape = RoundedCornerShape(22.dp)
    val border = if (focused) {
        BorderStroke(2.dp, accent.copy(alpha = 0.75f))
    } else {
        BorderStroke(1.dp, palette.glassBorder)
    }

    Box(
        modifier = Modifier.fillMaxWidth(),
        contentAlignment = Alignment.Center,
    ) {
        GameCover(
            game = game,
            shape = shape,
            border = border,
            modifier = Modifier
                .width(cardWidth)
                .aspectRatio(3f / 4f)
                .graphicsLayer {
                    scaleX = scale
                    scaleY = scale
                    alpha = cardAlpha
                    translationY = (1f - t) * 14.dp.toPx()
                }
                .then(
                    if (focused) {
                        Modifier.shadow(
                            elevation = 24.dp,
                            shape = shape,
                            ambientColor = accent,
                            spotColor = accent,
                        )
                    } else {
                        Modifier
                    },
                )
                .clip(shape)
                .clickable(onClick = onClick),
        )
    }
}

@Composable
private fun PortraitSpotlightDeck(
    game: Game,
    accent: Color,
    pageCount: Int,
    activeIndex: Int,
    onPlay: () -> Unit,
    onOpenDetail: () -> Unit,
    onSelectPage: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = LocalAppPalette.current
    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(
            text = game.name,
            style = MaterialTheme.typography.headlineSmall,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
        )

        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            EngineBadge(game.engine)
            ConsolePill(
                text = playStats(game),
                icon = AppIcons.Schedule,
            )
            if (game.steamAppId != null) {
                ConsolePill(
                    text = "Steam",
                    icon = AppIcons.Language,
                    containerColor = MaterialTheme.colorScheme.secondary.copy(alpha = 0.14f),
                    contentColor = MaterialTheme.colorScheme.secondary,
                    borderColor = MaterialTheme.colorScheme.secondary.copy(alpha = 0.30f),
                )
            }
        }

        Spacer(Modifier.height(2.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            PlayPrimaryButton(
                onClick = onPlay,
                accentColor = accent,
                modifier = Modifier.weight(1f),
            )
            Surface(
                onClick = onOpenDetail,
                shape = RoundedCornerShape(15.dp),
                color = palette.glassSurface,
                contentColor = MaterialTheme.colorScheme.onSurface,
                border = BorderStroke(1.dp, palette.glassBorderStrong),
                modifier = Modifier.height(48.dp),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Icon(
                        imageVector = Icons.Default.Info,
                        contentDescription = "游戏详情",
                        tint = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.size(18.dp),
                    )
                    Text(
                        text = "详情",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            }
        }

        if (pageCount > 1) {
            Spacer(Modifier.height(2.dp))
            PageIndicator(
                count = pageCount,
                current = activeIndex,
                accent = accent,
                onSelect = onSelectPage,
            )
        }
    }
}

@Composable
private fun SpotlightInfoPanel(
    game: Game,
    accent: Color,
    pageCount: Int,
    activeIndex: Int,
    onPlay: () -> Unit,
    onOpenDetail: () -> Unit,
    onSelectPage: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = LocalAppPalette.current
    ConsolePanel(
        modifier = modifier.heightIn(max = 360.dp),
        shape = RoundedCornerShape(24.dp),
        containerColor = palette.glassSurface,
        borderColor = accent.copy(alpha = 0.25f),
    ) {
        Column(
            modifier = Modifier.padding(22.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                EngineBadge(game.engine)
                if (game.steamAppId != null) {
                    ConsolePill(
                        text = "Steam",
                        icon = AppIcons.Language,
                        containerColor = MaterialTheme.colorScheme.secondary.copy(alpha = 0.14f),
                        contentColor = MaterialTheme.colorScheme.secondary,
                        borderColor = MaterialTheme.colorScheme.secondary.copy(alpha = 0.30f),
                    )
                }
            }

            Text(
                text = game.name,
                style = MaterialTheme.typography.headlineMedium,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )

            ConsolePill(
                text = playStats(game),
                icon = AppIcons.Schedule,
            )

            Spacer(Modifier.height(4.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                PlayPrimaryButton(
                    onClick = onPlay,
                    accentColor = accent,
                    modifier = Modifier.weight(1f),
                )
                OutlinedButton(
                    onClick = onOpenDetail,
                    shape = RoundedCornerShape(15.dp),
                    border = BorderStroke(1.dp, palette.glassBorderStrong),
                    modifier = Modifier.height(48.dp),
                ) {
                    Icon(Icons.Default.Info, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("详情与配置", fontWeight = FontWeight.SemiBold)
                }
            }

            if (pageCount > 1) {
                PageIndicator(
                    count = pageCount,
                    current = activeIndex,
                    accent = accent,
                    onSelect = onSelectPage,
                    modifier = Modifier.padding(top = 4.dp),
                )
            }
        }
    }
}

@Composable
private fun CarouselNavArrows(
    canPrev: Boolean,
    canNext: Boolean,
    onPrev: () -> Unit,
    onNext: () -> Unit,
) {
    val palette = LocalAppPalette.current
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp),
    ) {
        if (canPrev) {
            FilledTonalIconButton(
                onClick = onPrev,
                modifier = Modifier
                    .align(Alignment.CenterStart)
                    .size(40.dp),
                colors = IconButtonDefaults.filledTonalIconButtonColors(
                    containerColor = palette.glassElevated,
                    contentColor = MaterialTheme.colorScheme.onSurface,
                ),
            ) {
                Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, contentDescription = "上一个")
            }
        }
        if (canNext) {
            FilledTonalIconButton(
                onClick = onNext,
                modifier = Modifier
                    .align(Alignment.CenterEnd)
                    .size(40.dp),
                colors = IconButtonDefaults.filledTonalIconButtonColors(
                    containerColor = palette.glassElevated,
                    contentColor = MaterialTheme.colorScheme.onSurface,
                ),
            ) {
                Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = "下一个")
            }
        }
    }
}

@Composable
private fun PageIndicator(
    count: Int,
    current: Int,
    accent: Color,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (count <= 9) {
            repeat(count) { index ->
                val active = index == current
                val dotWidth by animateDpAsState(if (active) 22.dp else 7.dp, label = "dotW")
                Box(
                    modifier = Modifier
                        .height(6.dp)
                        .width(dotWidth)
                        .clip(CircleShape)
                        .background(
                            if (active) accent
                            else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.30f),
                        )
                        .clickable { onSelect(index) },
                )
            }
        } else {
            ConsolePill(
                text = "${current + 1} / $count",
                containerColor = accent.copy(alpha = 0.16f),
                contentColor = accent,
                borderColor = accent.copy(alpha = 0.32f),
            )
        }
    }
}
