package org.panboost.core.ui.design

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.material3.MotionScheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.panboost.core.ui.design.AuroraPalette as C

/**
 * 极光 · 表现力主题（v0.22 / Material 3 Expressive）。
 *
 * 在原有 Aurora 色板之上补齐 M3 Expressive 的完整角色色：
 * - surfaceContainer* 五级色调（替代"白卡片 + 描边"的旧层次，改用色调分层）
 * - primary/secondary/tertiary 的 Fixed 固定色（深浅主题共用，保证品牌一致）
 * - MotionScheme.expressive()：弹性空间动效 + 收敛效果动效
 */
private val LightColors: ColorScheme = lightColorScheme(
    primary = C.Indigo600,
    onPrimary = Color.White,
    primaryContainer = C.Indigo100,
    onPrimaryContainer = C.Indigo900,
    secondary = C.Teal600,
    onSecondary = Color.White,
    secondaryContainer = C.Teal100,
    onSecondaryContainer = C.Teal900,
    tertiary = C.Orange700,
    onTertiary = Color.White,
    tertiaryContainer = C.Orange100,
    onTertiaryContainer = C.Orange700,
    error = C.Error,
    onError = Color.White,
    errorContainer = C.ErrorLight,
    onErrorContainer = C.Ink900,
    background = C.Paper,
    onBackground = C.Ink900,
    surface = C.Surface,
    onSurface = C.Ink900,
    surfaceVariant = C.SurfaceVariant,
    onSurfaceVariant = C.Ink500,
    surfaceTint = C.Indigo600,
    inverseSurface = C.Ink900,
    inverseOnSurface = C.Paper,
    inversePrimary = C.Indigo300,
    outline = C.Ink300,
    outlineVariant = C.Line,
    scrim = Color.Black,
    // ---- Expressive 色调分层（从底到顶：Lowest → Highest）----
    surfaceBright = Color(0xFFFCFCFF),
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFF6F7FE),
    surfaceContainer = Color(0xFFEFF1FB),
    surfaceContainerHigh = Color(0xFFE8EBF8),
    surfaceContainerHighest = Color(0xFFE1E5F5),
    surfaceDim = Color(0xFFD9DCEC),
    // ---- Fixed 固定品牌色 ----
    primaryFixed = C.Indigo100,
    primaryFixedDim = C.Indigo300,
    onPrimaryFixed = C.Indigo900,
    onPrimaryFixedVariant = C.Indigo700,
    secondaryFixed = C.Teal100,
    secondaryFixedDim = C.Teal200,
    onSecondaryFixed = C.Teal900,
    onSecondaryFixedVariant = C.Teal700,
    tertiaryFixed = C.Orange100,
    tertiaryFixedDim = C.Orange400,
    onTertiaryFixed = C.Orange700,
    onTertiaryFixedVariant = C.Orange700,
)

private val DarkColors: ColorScheme = darkColorScheme(
    primary = C.Indigo300,
    onPrimary = C.Indigo900,
    primaryContainer = C.Indigo700,
    onPrimaryContainer = C.Indigo50,
    secondary = C.Teal400,
    onSecondary = C.Teal900,
    secondaryContainer = C.Teal700,
    onSecondaryContainer = C.Teal100,
    tertiary = C.Orange400,
    onTertiary = C.Orange700,
    tertiaryContainer = C.Orange700,
    onTertiaryContainer = C.Orange100,
    error = C.Error,
    onError = Color.White,
    errorContainer = Color(0xFF7F1D1D),
    onErrorContainer = C.ErrorLight,
    background = C.Night900,
    onBackground = C.NightText,
    surface = C.Night800,
    onSurface = C.NightText,
    surfaceVariant = C.Night700,
    onSurfaceVariant = C.NightTextDim,
    surfaceTint = C.Indigo300,
    inverseSurface = C.NightText,
    inverseOnSurface = C.Night900,
    inversePrimary = C.Indigo600,
    outline = C.Night600,
    outlineVariant = C.Night600,
    scrim = Color.Black,
    // ---- Expressive 色调分层 ----
    surfaceBright = Color(0xFF2A3050),
    surfaceContainerLowest = Color(0xFF090B16),
    surfaceContainerLow = Color(0xFF12152A),
    surfaceContainer = Color(0xFF191D36),
    surfaceContainerHigh = Color(0xFF212642),
    surfaceContainerHighest = Color(0xFF2A3050),
    surfaceDim = Color(0xFF0D0F1C),
    // ---- Fixed 固定品牌色 ----
    primaryFixed = C.Indigo100,
    primaryFixedDim = C.Indigo300,
    onPrimaryFixed = C.Indigo900,
    onPrimaryFixedVariant = C.Indigo700,
    secondaryFixed = C.Teal100,
    secondaryFixedDim = C.Teal200,
    onSecondaryFixed = C.Teal900,
    onSecondaryFixedVariant = C.Teal700,
    tertiaryFixed = C.Orange100,
    tertiaryFixedDim = C.Orange400,
    onTertiaryFixed = C.Orange700,
    onTertiaryFixedVariant = C.Orange700,
)

/** Expressive 形状体系：比旧版更"大圆角"——卡片 28dp、容器 20dp、胶囊全圆。 */
val AppShapes = Shapes(
    extraSmall = RoundedCornerShape(6.dp),
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(14.dp),
    large = RoundedCornerShape(20.dp),
    extraLarge = RoundedCornerShape(26.dp),
)

/** 强调排版：标题更重、行高更紧，数字/标签清晰（Expressive 强调变体由系统派生）。 */
val AppTypography = Typography(
    displayLarge = TextStyle(fontWeight = FontWeight.ExtraBold, fontSize = 32.sp, lineHeight = 38.sp),
    displayMedium = TextStyle(fontWeight = FontWeight.ExtraBold, fontSize = 28.sp, lineHeight = 34.sp),
    displaySmall = TextStyle(fontWeight = FontWeight.ExtraBold, fontSize = 24.sp, lineHeight = 30.sp),
    headlineLarge = TextStyle(fontWeight = FontWeight.Bold, fontSize = 24.sp, lineHeight = 30.sp),
    headlineMedium = TextStyle(fontWeight = FontWeight.Bold, fontSize = 21.sp, lineHeight = 27.sp),
    headlineSmall = TextStyle(fontWeight = FontWeight.Bold, fontSize = 18.sp, lineHeight = 24.sp),
    titleLarge = TextStyle(fontWeight = FontWeight.Bold, fontSize = 17.sp, lineHeight = 22.sp),
    titleMedium = TextStyle(fontWeight = FontWeight.SemiBold, fontSize = 15.sp, lineHeight = 20.sp),
    titleSmall = TextStyle(fontWeight = FontWeight.SemiBold, fontSize = 13.sp, lineHeight = 18.sp),
    bodyLarge = TextStyle(fontWeight = FontWeight.Normal, fontSize = 15.sp, lineHeight = 22.sp),
    bodyMedium = TextStyle(fontWeight = FontWeight.Normal, fontSize = 13.sp, lineHeight = 19.sp),
    bodySmall = TextStyle(fontWeight = FontWeight.Normal, fontSize = 12.sp, lineHeight = 18.sp),
    labelLarge = TextStyle(fontWeight = FontWeight.SemiBold, fontSize = 13.sp, lineHeight = 18.sp),
    labelMedium = TextStyle(fontWeight = FontWeight.Medium, fontSize = 12.sp, lineHeight = 16.sp),
    labelSmall = TextStyle(fontWeight = FontWeight.Medium, fontSize = 11.sp, lineHeight = 14.sp),
)

/** 全局主题入口（Material 3 Expressive：弹性动效 + 大圆角 + 色调分层）。 */
@Composable
fun AppTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit,
) {
    MaterialExpressiveTheme(
        colorScheme = if (darkTheme) DarkColors else LightColors,
        motionScheme = MotionScheme.expressive(),
        shapes = AppShapes,
        typography = AppTypography,
        content = content,
    )
}
