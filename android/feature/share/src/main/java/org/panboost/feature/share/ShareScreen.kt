package org.panboost.feature.share

import org.panboost.core.ui.fmtSize

import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Checklist
import androidx.compose.material.icons.filled.Link
import androidx.compose.material3.Button
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import org.panboost.core.domain.ShareFile
import org.panboost.core.ui.design.AppTheme
import org.panboost.core.ui.design.AppTopBar
import org.panboost.core.ui.design.BrandGradient
import org.panboost.core.ui.design.GradientHeroCard
import org.panboost.core.ui.design.IconBadge
import org.panboost.core.ui.design.Metrics
import org.panboost.core.ui.design.SectionTitle
import org.panboost.core.ui.design.SoftCard
import org.panboost.core.ui.design.ExpressiveSpinner
import org.panboost.core.ui.design.PrimaryButton
import androidx.compose.ui.graphics.Color

/**
 * 分享链接屏 —— 卡片式重构。
 *
 * 粘贴分享链接（含提取码识别；剪贴板自动填入）→ 解析 → 勾选 → 批量下载。
 * 渐变 Hero + 输入卡片 + 文件列表卡片 + 悬浮下载动作。
 */
@Composable
fun ShareScreen(
    onOpenDownload: () -> Unit,
    viewModel: ShareViewModel = hiltViewModel(),
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    val context = LocalContext.current

    LaunchedEffect(Unit) {
        try {
            val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            val text = cm.primaryClip?.getItemAt(0)?.text?.toString().orEmpty()
            if (Regex(ShareUrlPattern).containsMatchIn(text) && text.length < 500) {
                viewModel.onClipboardShareUrl(text.trim())
            }
        } catch (_: Exception) {
        }
    }
    LaunchedEffect(uiState.snackbar) {
        uiState.snackbar?.let {
            snackbarHostState.showSnackbar(it)
            viewModel.onIntent(ShareIntent.SnackbarShown)
        }
    }
    // v0.23：直链到手（含百度转存取链）后再跳下载页
    LaunchedEffect(uiState.openDownload) {
        if (uiState.openDownload) {
            viewModel.onIntent(ShareIntent.DownloadOpened)
            onOpenDownload()
        }
    }
    ShareScreenContent(
        uiState = uiState,
        onIntent = viewModel::onIntent,
        onOpenDownload = onOpenDownload,
        snackbarHostState = snackbarHostState,
    )
}

/**
 * 可识别的分享链接（v0.23：补百度/123/蓝奏/公开分享——旧版只认夸克，
 * 从百度复制链接进来连"已从剪贴板识别"都不弹）。
 */
private const val ShareUrlPattern =
    "quark\\.cn/s/|123pan\\.com/s/|lanzou[a-z]*\\.(?:com|cn)/|" +
        "pan\\.baidu\\.com/s/1|yun\\.baidu\\.com/s/1|" +
        "drive\\.google\\.com/|dropbox\\.com/|1drv\\.ms/|app\\.box\\.com/s/|disk\\.yandex\\.com/d/"

@Composable
internal fun ShareScreenContent(
    uiState: ShareUiState,
    onIntent: (ShareIntent) -> Unit,
    onOpenDownload: () -> Unit,
    snackbarHostState: SnackbarHostState,
) {
    Scaffold(
        topBar = { AppTopBar(title = "分享链接下载") },
        snackbarHost = { SnackbarHost(snackbarHostState) },
        containerColor = Color.Transparent,
        contentWindowInsets = WindowInsets(0),
    ) { padding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(horizontal = Metrics.screenPad),
            verticalArrangement = Arrangement.spacedBy(Metrics.gap),
        ) {
            item {
                GradientHeroCard(
                    title = "解析分享链接",
                    subtitle = "夸克 · 百度 · 123云盘 · 蓝奏云 · GDrive · Dropbox · OneDrive · Box · Yandex",
                    icon = Icons.Filled.Link,
                    gradient = BrandGradient.cool,
                )
            }

            item {
                SoftCard {
                    OutlinedTextField(
                        value = uiState.shareUrl,
                        onValueChange = { onIntent(ShareIntent.UrlChanged(it)) },
                        label = { Text("分享链接") },
                        placeholder = { Text("https://pan.quark.cn/s/…") },
                        supportingText = { Text("提取码可写在链接里（?code=）或单独填写") },
                        singleLine = false,
                        maxLines = 3,
                        shape = RoundedCornerShape(Metrics.tile),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(Metrics.gapSmall),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        OutlinedTextField(
                            value = uiState.passcode,
                            onValueChange = { onIntent(ShareIntent.PasscodeChanged(it)) },
                            label = { Text("提取码（可选）") },
                            singleLine = true,
                            shape = RoundedCornerShape(Metrics.tile),
                            modifier = Modifier.weight(1f),
                        )
                        PrimaryButton(
                            onClick = { onIntent(ShareIntent.Parse) },
                            enabled = !uiState.resolving && uiState.shareUrl.isNotBlank(),
                        ) {
                            Text(if (uiState.resolving) "解析中…" else "解析")
                        }
                    }
                    if (uiState.resolving) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.Center,
                        ) {
                            ExpressiveSpinner(size = 28.dp)
                        }
                    }
                }
            }

            if (uiState.files.isNotEmpty()) {
                item {
                    SoftCard {
                        SectionTitle(
                            title = "文件列表（${uiState.files.size}）",
                            icon = Icons.Filled.Checklist,
                        ) {
                            FilterChip(
                                selected = uiState.allSelected,
                                onClick = { onIntent(ShareIntent.ToggleAll) },
                                label = { Text(if (uiState.allSelected) "全不选" else "全选") },
                            )
                        }
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            uiState.files.forEach { file ->
                                FileRow(
                                    file = file,
                                    checked = file.key in uiState.selected,
                                    onToggle = { onIntent(ShareIntent.Toggle(file)) },
                                )
                            }
                        }
                        PrimaryButton(
                            onClick = { onIntent(ShareIntent.DownloadSelected) },
                            enabled = uiState.canDownload,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(
                                when {
                                    uiState.downloading && uiState.selectedCount > 0 ->
                                        "正在获取直链…（${uiState.selectedCount} 个）"
                                    uiState.selectedCount > 0 ->
                                        "下载所选（${uiState.selectedCount} 个文件）"
                                    else -> "勾选要下载的文件"
                                },
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun FileRow(
    file: ShareFile,
    checked: Boolean,
    onToggle: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onToggle)
            .padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Checkbox(checked = checked, onCheckedChange = { onToggle() })
        IconBadge(
            icon = Icons.Filled.Link,
            size = 28,
            tint = MaterialTheme.colorScheme.secondary,
            container = MaterialTheme.colorScheme.secondaryContainer,
        )
        Column(modifier = Modifier.weight(1f).padding(start = 8.dp)) {
            Text(file.name, style = MaterialTheme.typography.bodyMedium, maxLines = 1)
            Text(
                fmtSize(file.size),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Preview(showBackground = true)
@Composable
private fun ShareScreenPreview() {
    AppTheme {
        ShareScreenContent(
            uiState = ShareUiState(
                shareUrl = "https://pan.quark.cn/s/abc12345",
                files = listOf(
                    ShareFile("电影_a.mp4", 2L * 1024 * 1024 * 1024, "https://dl.quark.cn/1"),
                    ShareFile("文档_b.zip", 15L * 1024 * 1024, "https://dl.quark.cn/2"),
                ),
                selected = setOf("https://dl.quark.cn/1"),
            ),
            onIntent = {},
            onOpenDownload = {},
            snackbarHostState = remember { SnackbarHostState() },
        )
    }
}
