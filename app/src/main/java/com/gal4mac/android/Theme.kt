package com.gal4mac.android

import android.content.Context
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** 界面外观主题模式：默认沉浸式深色掌机风，支持日间与跟随系统切换。 */
enum class ThemeMode(val key: String, val label: String) {
    DARK("dark", "深色掌机"),
    LIGHT("light", "浅色明亮"),
    SYSTEM("system", "跟随系统");

    companion object {
        fun fromKey(key: String?): ThemeMode = entries.find { it.key == key } ?: DARK
    }
}

/** 主题偏好持久化（保存在 "ui" SharedPreferences，与视图切换共享同一配置域）。 */
object ThemeSettings {
    private const val PREFS_NAME = "ui"
    private const val KEY_THEME_MODE = "theme_mode"

    private val _mode = MutableStateFlow(ThemeMode.DARK)
    val mode: StateFlow<ThemeMode> = _mode.asStateFlow()

    @Volatile
    private var loaded = false

    fun init(context: Context) {
        if (loaded) return
        val key = context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString(KEY_THEME_MODE, null)
        _mode.value = ThemeMode.fromKey(key)
        loaded = true
    }

    fun set(context: Context, mode: ThemeMode) {
        _mode.value = mode
        loaded = true
        context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_THEME_MODE, mode.key)
            .apply()
    }
}

/** 游戏运行时左上角实时帧率 (FPS) 显示偏好，默认开启。 */
object FpsHudSettings {
    private const val PREFS_NAME = "ui"
    private const val KEY_SHOW_FPS = "show_fps_hud"

    private val _enabled = MutableStateFlow(true)
    val enabled: StateFlow<Boolean> = _enabled.asStateFlow()

    @Volatile
    private var loaded = false

    fun init(context: Context) {
        if (loaded) return
        val value = context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getBoolean(KEY_SHOW_FPS, true)
        _enabled.value = value
        loaded = true
    }

    fun isEnabled(context: Context): Boolean {
        init(context)
        return _enabled.value
    }

    fun set(context: Context, enabled: Boolean) {
        _enabled.value = enabled
        loaded = true
        context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_SHOW_FPS, enabled)
            .apply()
    }
}

/** 掌机/玻璃拟态扩展调色板。 */
@Immutable
data class AppPalette(
    val isDark: Boolean,
    val glassSurface: Color,
    val glassElevated: Color,
    val glassBorder: Color,
    val glassBorderStrong: Color,
    val dockSurface: Color,
    val dockBorder: Color,
    val scrimDark: Color,
    val ambientDefault: Color,
    val success: Color,
    val successContainer: Color,
    val warning: Color,
    val warningContainer: Color,
    val danger: Color,
    val dangerContainer: Color,
)

private val DarkConsolePalette = AppPalette(
    isDark = true,
    glassSurface = Color(0xE8171D2D),
    glassElevated = Color(0xF51E2538),
    glassBorder = Color(0x22FFFFFF),
    glassBorderStrong = Color(0x38FFFFFF),
    dockSurface = Color(0xF0151B29),
    dockBorder = Color(0x2EFFFFFF),
    scrimDark = Color(0xB805070D),
    ambientDefault = Color(0xFF8C7AFF),
    success = Color(0xFF4ADE80),
    successContainer = Color(0x2822C55E),
    warning = Color(0xFFFBBF24),
    warningContainer = Color(0x2BF59E0B),
    danger = Color(0xFFFF6B7D),
    dangerContainer = Color(0x2DFF5468),
)

private val LightConsolePalette = AppPalette(
    isDark = false,
    glassSurface = Color(0xECFFFFFF),
    glassElevated = Color(0xFAFFFFFF),
    glassBorder = Color(0x16141722),
    glassBorderStrong = Color(0x28141722),
    dockSurface = Color(0xF5FFFFFF),
    dockBorder = Color(0x1F141722),
    scrimDark = Color(0x880B0E18),
    ambientDefault = Color(0xFF5B46E5),
    success = Color(0xFF15803D),
    successContainer = Color(0x1E16A34A),
    warning = Color(0xFFB45309),
    warningContainer = Color(0x22D97706),
    danger = Color(0xFFDC2626),
    dangerContainer = Color(0x1CDC2626),
)

val LocalAppPalette = staticCompositionLocalOf { DarkConsolePalette }

private val DarkColors = darkColorScheme(
    primary = Color(0xFF9D8CFF),
    onPrimary = Color(0xFF110A38),
    primaryContainer = Color(0xFF2B235A),
    onPrimaryContainer = Color(0xFFE5E0FF),
    secondary = Color(0xFF5CE1E6),
    onSecondary = Color(0xFF03282B),
    secondaryContainer = Color(0xFF133B44),
    onSecondaryContainer = Color(0xFFC9F9FA),
    tertiary = Color(0xFFFF8AC4),
    onTertiary = Color(0xFF3E0A26),
    tertiaryContainer = Color(0xFF4F1B37),
    onTertiaryContainer = Color(0xFFFFD8EA),
    background = Color(0xFF0A0C12),
    onBackground = Color(0xFFEEF1FA),
    surface = Color(0xFF111520),
    onSurface = Color(0xFFEEF1FA),
    surfaceVariant = Color(0xFF1C2233),
    onSurfaceVariant = Color(0xFF9BA4BC),
    surfaceContainerLowest = Color(0xFF07090E),
    surfaceContainerLow = Color(0xFF10141F),
    surfaceContainer = Color(0xFF171C2B),
    surfaceContainerHigh = Color(0xFF1F2639),
    surfaceContainerHighest = Color(0xFF283148),
    outline = Color(0xFF424C66),
    outlineVariant = Color(0xFF252C40),
    error = Color(0xFFFF6B7D),
    onError = Color(0xFF3E0511),
    errorContainer = Color(0xFF4A1420),
    onErrorContainer = Color(0xFFFFD6DB),
)

private val LightColors = lightColorScheme(
    primary = Color(0xFF5B46E5),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFE9E6FF),
    onPrimaryContainer = Color(0xFF1D1160),
    secondary = Color(0xFF007B83),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFD5F4F6),
    onSecondaryContainer = Color(0xFF002E32),
    tertiary = Color(0xFFC93B76),
    onTertiary = Color(0xFFFFFFFF),
    tertiaryContainer = Color(0xFFFFE0EC),
    onTertiaryContainer = Color(0xFF4A0D27),
    background = Color(0xFFF4F5FA),
    onBackground = Color(0xFF141722),
    surface = Color(0xFFFFFFFF),
    onSurface = Color(0xFF141722),
    surfaceVariant = Color(0xFFE8EBF5),
    onSurfaceVariant = Color(0xFF5A6278),
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFF8F9FD),
    surfaceContainer = Color(0xFFEEF0F8),
    surfaceContainerHigh = Color(0xFFE5E8F3),
    surfaceContainerHighest = Color(0xFFDBE0EE),
    outline = Color(0xFFB8C0D4),
    outlineVariant = Color(0xFFDCE1EE),
    error = Color(0xFFDC2626),
    onError = Color(0xFFFFFFFF),
    errorContainer = Color(0xFFFEE2E2),
    onErrorContainer = Color(0xFF7F1D1D),
)

private val AppTypography = Typography(
    headlineLarge = TextStyle(
        fontSize = 30.sp,
        lineHeight = 36.sp,
        fontWeight = FontWeight.Bold,
        letterSpacing = (-0.4).sp,
    ),
    headlineMedium = TextStyle(
        fontSize = 24.sp,
        lineHeight = 30.sp,
        fontWeight = FontWeight.Bold,
        letterSpacing = (-0.3).sp,
    ),
    headlineSmall = TextStyle(
        fontSize = 20.sp,
        lineHeight = 26.sp,
        fontWeight = FontWeight.Bold,
        letterSpacing = (-0.2).sp,
    ),
    titleLarge = TextStyle(
        fontSize = 18.sp,
        lineHeight = 24.sp,
        fontWeight = FontWeight.SemiBold,
        letterSpacing = (-0.1).sp,
    ),
    titleMedium = TextStyle(
        fontSize = 16.sp,
        lineHeight = 22.sp,
        fontWeight = FontWeight.SemiBold,
    ),
    titleSmall = TextStyle(
        fontSize = 14.sp,
        lineHeight = 20.sp,
        fontWeight = FontWeight.SemiBold,
    ),
    bodyLarge = TextStyle(
        fontSize = 15.sp,
        lineHeight = 22.sp,
        fontWeight = FontWeight.Normal,
    ),
    bodyMedium = TextStyle(
        fontSize = 14.sp,
        lineHeight = 20.sp,
        fontWeight = FontWeight.Normal,
    ),
    bodySmall = TextStyle(
        fontSize = 12.sp,
        lineHeight = 16.sp,
        fontWeight = FontWeight.Normal,
    ),
    labelLarge = TextStyle(
        fontSize = 13.sp,
        lineHeight = 18.sp,
        fontWeight = FontWeight.SemiBold,
    ),
    labelMedium = TextStyle(
        fontSize = 12.sp,
        lineHeight = 16.sp,
        fontWeight = FontWeight.Medium,
    ),
    labelSmall = TextStyle(
        fontSize = 11.sp,
        lineHeight = 14.sp,
        fontWeight = FontWeight.Medium,
    ),
)

private val AppShapes = Shapes(
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(22.dp),
    extraLarge = RoundedCornerShape(28.dp),
)

@Composable
fun ThemeMode.resolveDark(): Boolean = when (this) {
    ThemeMode.DARK -> true
    ThemeMode.LIGHT -> false
    ThemeMode.SYSTEM -> isSystemInDarkTheme()
}

@Composable
fun Gal4AndroidTheme(
    darkTheme: Boolean = true,
    content: @Composable () -> Unit,
) {
    val colorScheme = if (darkTheme) DarkColors else LightColors
    val palette = if (darkTheme) DarkConsolePalette else LightConsolePalette
    CompositionLocalProvider(LocalAppPalette provides palette) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = AppTypography,
            shapes = AppShapes,
        ) {
            // MaterialTheme 本身不设置 LocalContentColor，必须显式提供，
            // 否则所有未包在 Surface 里或自定义背景色 Surface 内的 Text 会回退成纯黑色。
            CompositionLocalProvider(
                LocalContentColor provides colorScheme.onBackground,
                content = content,
            )
        }
    }
}
