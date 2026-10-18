package com.gal4mac.android

import android.os.Build
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PageSize
import androidx.compose.foundation.pager.PagerDefaults
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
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
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.lerp
import com.gal4mac.core.Game
import kotlin.math.absoluteValue
import kotlin.math.min
import kotlin.math.sign
import kotlinx.coroutines.launch

/** 两侧卡片缩小到的比例，以及压暗的程度（用黑色蒙层；直接调透明度会透出阴影）。 */
private const val SIDE_SCALE = 0.82f
private const val SIDE_DIM = 0.5f
/** 两侧卡片向中间转的角度，轻微的“封面流”效果。 */
private const val SIDE_ROTATION = 10f

/**
 * 封面轮播：中间是当前游戏，两侧露出前后的游戏。左右滑动或点箭头切换，
 * 只有中间的卡片底部显示“启动”。背景是当前封面的模糊放大图，切换时淡入淡出。
 */
@Composable
fun GameCarousel(
    games: List<Game>,
    padding: PaddingValues,
    onOpen: (Game) -> Unit,
    onPlay: (Game) -> Unit,
) {
    // 游戏列表会变（新增、删除、按最近游玩重新排序），pager 记住的 lambda 必须读最新的列表。
    val latestGames by rememberUpdatedState(games)
    val pagerState = rememberPagerState { latestGames.size }
    val scope = rememberCoroutineScope()
    val current = games.getOrNull(pagerState.currentPage) ?: games.first()
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }

    fun go(delta: Int) {
        val target = (pagerState.currentPage + delta).coerceIn(0, games.lastIndex)
        scope.launch { pagerState.animateScrollToPage(target, animationSpec = tween(450, easing = FastOutSlowInEasing)) }
    }

    Box(
        Modifier
            .fillMaxSize()
            // 平板接键盘或手柄时，方向键切换、回车启动。
            .focusRequester(focus)
            .focusable()
            .onPreviewKeyEvent { event ->
                if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                when (event.key) {
                    Key.DirectionLeft -> { go(-1); true }
                    Key.DirectionRight -> { go(1); true }
                    Key.Enter, Key.NumPadEnter, Key.ButtonA -> { onPlay(current); true }
                    else -> false
                }
            },
    ) {
        CarouselBackdrop(current)

        BoxWithConstraints(Modifier.fillMaxSize()) {
            // 横屏手机高度很有限：卡片顶到状态栏下方，标题栏浮在两侧，页码也压扁。
            val compact = maxHeight < 480.dp
            val statusBar = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
            val contentPadding = if (compact) {
                PaddingValues(
                    start = padding.calculateStartPadding(LayoutDirection.Ltr),
                    end = padding.calculateEndPadding(LayoutDirection.Ltr),
                    top = statusBar + 8.dp,
                    bottom = padding.calculateBottomPadding(),
                )
            } else {
                padding
            }
            CarouselContent(games = latestGames, pagerState = pagerState, padding = contentPadding, compact = compact, onOpen = onOpen, onPlay = onPlay, go = ::go)
        }
    }
}

@Composable
private fun CarouselContent(
    games: List<Game>,
    pagerState: androidx.compose.foundation.pager.PagerState,
    padding: PaddingValues,
    compact: Boolean,
    onOpen: (Game) -> Unit,
    onPlay: (Game) -> Unit,
    go: (Int) -> Unit,
) {
    val scope = rememberCoroutineScope()
    val latestGames = games
        BoxWithConstraints(Modifier.fillMaxSize().padding(padding)) {
            val wide = maxWidth > maxHeight
            // 卡片 3:4。高度受可用高度限制（给底部的页码留空间），宽度在竖屏时受屏幕宽度限制。
            val indicatorSpace = if (compact) 24.dp else 56.dp
            val maxCardHeight = (maxHeight - indicatorSpace - if (compact) 8.dp else 24.dp) * 0.96f
            val maxCardWidth = if (wide) maxWidth * 0.36f else maxWidth * 0.66f
            val cardWidth = min(maxCardWidth.value, maxCardHeight.value * 3f / 4f).dp
            val cardHeight = cardWidth * 4f / 3f
            val sidePeek = (maxWidth - cardWidth) / 2

            Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.Center) {
                Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                    HorizontalPager(
                        state = pagerState,
                        pageSize = PageSize.Fixed(cardWidth),
                        contentPadding = PaddingValues(horizontal = sidePeek),
                        pageSpacing = if (wide) 28.dp else 12.dp,
                        beyondViewportPageCount = 2,
                        flingBehavior = PagerDefaults.flingBehavior(
                            state = pagerState,
                            snapAnimationSpec = spring(
                                dampingRatio = Spring.DampingRatioLowBouncy,
                                stiffness = Spring.StiffnessMediumLow,
                            ),
                        ),
                        key = { latestGames.getOrNull(it)?.id ?: it },
                        modifier = Modifier.fillMaxWidth().height(cardHeight + 24.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) { page ->
                        val game = latestGames.getOrNull(page) ?: return@HorizontalPager
                        // 与中间的距离：0 = 正中，1 = 相邻一格。随手指连续变化，动画才跟手。
                        val offset = (pagerState.currentPage - page) + pagerState.currentPageOffsetFraction
                        val distance = offset.absoluteValue.coerceIn(0f, 1f)
                        CarouselCard(
                            game = game,
                            focused = distance,
                            width = cardWidth,
                            height = cardHeight,
                            modifier = Modifier.graphicsLayer {
                                val scale = lerp(1f, SIDE_SCALE, distance)
                                scaleX = scale
                                scaleY = scale
                                rotationY = offset.sign * distance * SIDE_ROTATION
                                cameraDistance = 16f * density
                            },
                            onClick = {
                                if (page == pagerState.currentPage) onOpen(game)
                                else scope.launch {
                                    pagerState.animateScrollToPage(page, animationSpec = tween(450, easing = FastOutSlowInEasing))
                                }
                            },
                            onPlay = { onPlay(game) },
                        )
                    }

                    // 箭头放在两侧露出的卡片外缘，窄屏时贴边。
                    val arrowInset = if (wide) (sidePeek - cardWidth * SIDE_SCALE - 64.dp).coerceAtLeast(8.dp) else 4.dp
                    CarouselArrow(
                        left = true,
                        visible = pagerState.currentPage > 0,
                        onClick = { go(-1) },
                        modifier = Modifier.align(Alignment.CenterStart).padding(start = arrowInset),
                    )
                    CarouselArrow(
                        left = false,
                        visible = pagerState.currentPage < games.lastIndex,
                        onClick = { go(1) },
                        modifier = Modifier.align(Alignment.CenterEnd).padding(end = arrowInset),
                    )
                }
                Spacer(Modifier.height(if (compact) 0.dp else 12.dp))
                PageIndicator(
                    count = games.size,
                    current = pagerState.currentPage,
                    modifier = Modifier.align(Alignment.CenterHorizontally).height(if (compact) indicatorSpace else indicatorSpace - 12.dp),
                )
            }
        }
}

/** 背景：当前游戏封面放大、模糊、压暗，切换游戏时淡入淡出。 */
@Composable
private fun CarouselBackdrop(game: Game) {
    val base = MaterialTheme.colorScheme.background
    Box(Modifier.fillMaxSize().background(base)) {
        AnimatedContent(
            targetState = game,
            transitionSpec = { fadeIn(tween(600)) togetherWith fadeOut(tween(600)) },
            contentKey = { it.id },
            label = "backdrop",
        ) { target ->
            val cover = rememberCover(target)
            Box(Modifier.fillMaxSize()) {
                if (cover != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    Image(
                        bitmap = cover,
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize().graphicsLayer { scaleX = 1.2f; scaleY = 1.2f }.blur(48.dp).alpha(0.55f),
                    )
                } else {
                    // 没有封面或系统不支持模糊时，用占位封面的渐变色淡淡地铺一层。
                    val (start, end) = placeholderGradient(target)
                    Box(Modifier.fillMaxSize().alpha(0.22f).background(Brush.linearGradient(listOf(start, end))))
                }
            }
        }
        // 上下压暗，保证标题栏和页码可读。
        Box(
            Modifier.fillMaxSize().background(
                Brush.verticalGradient(listOf(base.copy(alpha = 0.75f), base.copy(alpha = 0.25f), base.copy(alpha = 0.85f))),
            ),
        )
    }
}

@Composable
private fun CarouselCard(
    game: Game,
    focused: Float,
    width: Dp,
    height: Dp,
    modifier: Modifier,
    onClick: () -> Unit,
    onPlay: () -> Unit,
) {
    val shape = RoundedCornerShape(24.dp)
    // 横屏手机上卡片较小，字和按钮也跟着缩小。
    val small = width < 200.dp
    // 启动栏只在中间的卡片上出现，随滑动渐隐。
    val barAlpha = (1f - focused * 2.5f).coerceIn(0f, 1f)
    Box(
        modifier
            .size(width, height)
            .shadow(androidx.compose.ui.unit.lerp(18.dp, 4.dp, focused), shape)
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onClick),
    ) {
        GameCover(game, Modifier.fillMaxSize(), shape)

        // 顶部：游戏名。
        Box(
            Modifier
                .fillMaxWidth()
                .background(
                    Brush.verticalGradient(listOf(Color(0xB3000000), Color.Transparent)),
                    RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
                )
                .padding(start = if (small) 14.dp else 18.dp, end = if (small) 14.dp else 18.dp, top = if (small) 14.dp else 18.dp, bottom = 36.dp),
        ) {
            Text(
                game.name,
                color = Color.White,
                style = if (small) MaterialTheme.typography.titleMedium else MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }

        if (focused > 0f) {
            Box(Modifier.matchParentSize().background(Color.Black.copy(alpha = focused * SIDE_DIM), shape))
        }

        // 底部：启动。
        if (barAlpha > 0f) {
            Column(
                Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .alpha(barAlpha)
                    .background(
                        Brush.verticalGradient(listOf(Color.Transparent, Color(0xCC000000))),
                        RoundedCornerShape(bottomStart = 24.dp, bottomEnd = 24.dp),
                    )
                    .padding(start = if (small) 10.dp else 16.dp, end = if (small) 10.dp else 16.dp, top = 40.dp, bottom = if (small) 10.dp else 16.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                val stats = if (game.runner == null) "暂不支持这个游戏" else playStats(game) ?: "还没玩过"
                Text(
                    stats,
                    color = Color.White.copy(alpha = 0.85f),
                    style = MaterialTheme.typography.bodySmall,
                    textAlign = TextAlign.Center,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(if (small) 6.dp else 10.dp))
                Button(
                    onClick = onPlay,
                    enabled = game.runner != null && focused < 0.2f,
                    modifier = Modifier.fillMaxWidth().height(if (small) 40.dp else 48.dp),
                    contentPadding = PaddingValues(horizontal = 8.dp),
                ) {
                    Icon(Icons.Default.PlayArrow, contentDescription = null)
                    Spacer(Modifier.width(6.dp))
                    Text("启动", style = MaterialTheme.typography.titleMedium, maxLines = 1)
                }
            }
        }
    }
}

@Composable
private fun CarouselArrow(left: Boolean, visible: Boolean, onClick: () -> Unit, modifier: Modifier) {
    val alpha by androidx.compose.animation.core.animateFloatAsState(if (visible) 1f else 0f, tween(250), label = "arrow")
    if (alpha == 0f) return
    FilledTonalIconButton(
        onClick = onClick,
        enabled = visible,
        modifier = modifier.size(52.dp).alpha(alpha),
        colors = IconButtonDefaults.filledTonalIconButtonColors(
            containerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.75f),
        ),
    ) {
        Icon(
            if (left) Icons.AutoMirrored.Filled.KeyboardArrowLeft else Icons.AutoMirrored.Filled.KeyboardArrowRight,
            contentDescription = if (left) "上一个游戏" else "下一个游戏",
            modifier = Modifier.size(32.dp),
        )
    }
}

/** 页码：当前页是拉长的胶囊，游戏太多时只显示“3 / 20”。 */
@Composable
private fun PageIndicator(count: Int, current: Int, modifier: Modifier) {
    Box(modifier, contentAlignment = Alignment.Center) {
        if (count > 12) {
            Text(
                "${current + 1} / $count",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        } else if (count > 1) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                repeat(count) { index ->
                    val selected = index == current
                    val width by animateDpAsState(if (selected) 22.dp else 8.dp, spring(stiffness = Spring.StiffnessMediumLow), label = "dot")
                    Box(
                        Modifier
                            .size(width, 8.dp)
                            .background(
                                if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.35f),
                                CircleShape,
                            ),
                    )
                }
            }
        }
    }
}
