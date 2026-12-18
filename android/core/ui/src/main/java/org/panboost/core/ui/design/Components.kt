package org.panboost.core.ui.design

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * v0.22 表现力组件库（Material 3 Expressive）：
 * - 卡片：色调分层 surfaceContainerLow + 28dp 大圆角 + 按压回弹（scale 0.98）
 * - 按钮：ButtonDefaults.shapes() 按压形变（圆角→方角），Expressive 专属动效
 * - 进度：波浪进度条（LinearWavyProgressIndicator）与形状加载器（LoadingIndicator）
 * - 装饰：MaterialShapes 多边形光斑（Cookie/Sunny）替代死板的圆形装饰
 */

/** 精致卡片容器：色调分层 + 大圆角 + 按压回弹。 */
@Composable
fun SoftCard(
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    containerColor: Color = MaterialTheme.colorScheme.surfaceContainerLow,
    borderColor: Color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f),
    contentPadding: Dp = Metrics.cardInner,
    content: @Composable ColumnScope.() -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) 0.985f else 1f,
        animationSpec = tween(90),
        label = "card-press-scale",
    )
    val shape = MaterialTheme.shapes.large
    Surface(
        onClick = onClick ?: {},
        modifier = modifier
            .fillMaxWidth()
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            },
        enabled = onClick != null,
        shape = shape,
        color = containerColor,
        contentColor = MaterialTheme.colorScheme.onSurface,
        tonalElevation = 0.dp,
        shadowElevation = if (onClick != null) 1.dp else 0.dp,
        border = BorderStroke(1.dp, borderColor),
        interactionSource = interaction,
    ) {
        Column(
            modifier = Modifier.padding(contentPadding),
            verticalArrangement = Arrangement.spacedBy(Metrics.gapSmall),
            content = content,
        )
    }
}

/**
 * Hero 卡片（v0.26：用户要求 UI 不要渐变——改为品牌主色纯色底）。
 * 保留原参数名以兼容调用点；gradient 只取第一个颜色作为纯色。
 */
@Composable
fun GradientHeroCard(
    title: String,
    subtitle: String,
    modifier: Modifier = Modifier,
    gradient: List<Color> = BrandGradient.aurora,
    icon: ImageVector? = null,
    trailing: (@Composable () -> Unit)? = null,
) {
    Box(
        modifier = modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.large)
            .background(gradient.firstOrNull() ?: MaterialTheme.colorScheme.primary),
    ) {
        // 右上角 Cookie9Sided 光斑 + 左下角 Sunny 光斑（Expressive 装饰语言）
        Box(
            modifier = Modifier
                .align(Alignment.TopEnd)
                .offset(x = 26.dp, y = (-26).dp)
                .size(88.dp)
                .graphicsLayer {
                    rotationZ = 18f
                    alpha = 0.14f
                }
                .clip(MaterialShapes.Cookie9Sided.toShape())
                .background(Color.White),
        )
        Box(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .offset(x = (-20).dp, y = 22.dp)
                .size(60.dp)
                .graphicsLayer {
                    rotationZ = -12f
                    alpha = 0.10f
                }
                .clip(MaterialShapes.Sunny.toShape())
                .background(Color.White),
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (icon != null) {
                IconBadge(
                    icon = icon,
                    size = 32,
                    tint = Color.White,
                    container = Color.White.copy(0.20f),
                )
                Spacer(Modifier.width(10.dp))
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    title,
                    style = MaterialTheme.typography.titleLargeEmphasized,
                    color = Color.White,
                    maxLines = 1,
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    subtitle,
                    style = MaterialTheme.typography.labelSmall,
                    color = Color.White.copy(0.90f),
                    maxLines = 2,
                )
            }
            if (trailing != null) trailing()
        }
    }
}

/** 图标徽章（Expressive 方圆角容器）。 */
@Composable
fun IconBadge(
    icon: ImageVector,
    modifier: Modifier = Modifier,
    tint: Color = MaterialTheme.colorScheme.onPrimaryContainer,
    container: Color = MaterialTheme.colorScheme.primaryContainer,
    size: Int = 32,
) {
    Surface(
        modifier = modifier.size(size.dp),
        shape = RoundedCornerShape((size / 2.8).dp),
        color = container,
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(
                icon,
                contentDescription = null,
                tint = tint,
                modifier = Modifier.size((size * 0.55f).dp),
            )
        }
    }
}

/** 状态徽章：小胶囊 + 语义色。 */
@Composable
fun StatusBadge(
    text: String,
    tone: BadgeTone,
    modifier: Modifier = Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    val (fg, bg) = when (tone) {
        BadgeTone.Success -> AuroraPalette.Success to AuroraPalette.SuccessLight
        BadgeTone.Warning -> AuroraPalette.Warning to AuroraPalette.WarningLight
        BadgeTone.Error -> AuroraPalette.Error to AuroraPalette.ErrorLight
        BadgeTone.Info -> scheme.primary to scheme.primaryContainer
        BadgeTone.Neutral -> scheme.onSurfaceVariant to scheme.surfaceContainerHighest
    }
    Surface(modifier = modifier, shape = RoundedCornerShape(Metrics.pill), color = bg) {
        Text(
            text,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
            style = MaterialTheme.typography.labelSmall,
            color = fg,
            fontWeight = FontWeight.SemiBold,
        )
    }
}

enum class BadgeTone { Success, Warning, Error, Info, Neutral }

/** 分区标题：图标 + 强调标题 + 右侧动作。 */
@Composable
fun SectionTitle(
    title: String,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    action: (@Composable RowScope.() -> Unit)? = null,
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        if (icon != null) {
            Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(16.dp))
        }
        Text(title, style = MaterialTheme.typography.titleMedium)
        Spacer(Modifier.weight(1f))
        if (action != null) action()
    }
}

/** 空状态卡片：多边形光斑徽章 + 强调文案 + 动作。 */
@Composable
fun EmptyStateCard(
    icon: ImageVector,
    title: String,
    message: String,
    modifier: Modifier = Modifier,
    action: (@Composable () -> Unit)? = null,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Box(contentAlignment = Alignment.Center) {
            Box(
                modifier = Modifier
                    .size(60.dp)
                    .graphicsLayer { rotationZ = 8f }
                    .clip(MaterialShapes.Clover4Leaf.toShape())
                    .background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)),
            )
            IconBadge(icon = icon, size = 38)
        }
        Text(title, style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
        Text(
            message,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        if (action != null) {
            Spacer(Modifier.height(4.dp))
            action()
        }
    }
}

/** 统一标题栏：透明底 + Expressive 强调标题。 */
@Composable
fun AppTopBar(
    title: String,
    modifier: Modifier = Modifier,
    navigationIcon: (@Composable () -> Unit)? = null,
    actions: (@Composable RowScope.() -> Unit)? = null,
) {
    // 全动态顶栏：用 Row 自行布局，高度完全由内容决定（无硬编码 64dp），
    // 只用 windowInsetsPadding(statusBars) 精确避让状态栏一次。
    // 替代 TopAppBar——后者默认 64dp 固定高度 + 内部 padding 造成顶部大留白。
    Row(
        modifier = modifier
            .fillMaxWidth()
            .windowInsetsPadding(WindowInsets.statusBars)
            .padding(horizontal = 20.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (navigationIcon != null) navigationIcon()
        Text(
            title,
            style = MaterialTheme.typography.titleLargeEmphasized,
            color = MaterialTheme.colorScheme.onBackground,
            maxLines = 1,
            modifier = Modifier.weight(1f),
        )
        if (actions != null) actions()
    }
}

/**
 * 主按钮（Expressive 按压形变）：按压时圆角向方角过渡。
 */
@Composable
fun PrimaryButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    content: @Composable RowScope.() -> Unit,
) {
    Button(
        onClick = onClick,
        modifier = modifier,
        enabled = enabled,
        shapes = ButtonDefaults.shapes(),
        contentPadding = ButtonDefaults.ContentPadding,
        content = content,
    )
}

/** 描边按钮（Expressive 按压形变）。 */
@Composable
fun SecondaryButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    content: @Composable RowScope.() -> Unit,
) {
    OutlinedButton(
        onClick = onClick,
        modifier = modifier,
        enabled = enabled,
        shapes = ButtonDefaults.shapes(),
        contentPadding = ButtonDefaults.ContentPadding,
        content = content,
    )
}

/** 波浪进度条（Expressive 标志性进度控件）——确定进度。 */
@Composable
fun WavyProgress(
    progress: Float,
    modifier: Modifier = Modifier,
) {
    LinearWavyProgressIndicator(
        progress = { progress.coerceIn(0f, 1f) },
        modifier = modifier.height(16.dp),
        color = MaterialTheme.colorScheme.primary,
        trackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
    )
}

/** 波浪进度条——不确定进度（加载中）。 */
@Composable
fun WavyProgressIndeterminate(
    modifier: Modifier = Modifier,
) {
    LinearWavyProgressIndicator(
        modifier = modifier.height(16.dp),
        color = MaterialTheme.colorScheme.primary,
        trackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
    )
}

/** 形状加载器（Expressive LoadingIndicator：多边形轮转）。 */
@Composable
fun ExpressiveSpinner(
    modifier: Modifier = Modifier,
    size: Dp = 32.dp,
) {
    LoadingIndicator(
        modifier = modifier.size(size),
        color = MaterialTheme.colorScheme.primary,
    )
}

/**
 * 页面底色（v0.26：用户要求 UI 背景不要渐变——改为纯色背景）。
 * 保留组件名与签名不变，调用方无需改动。
 */
@Composable
fun AuroraBackdrop(
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    Box(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
    ) {
        content()
    }
}
