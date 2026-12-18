package org.panboost.feature.home

import org.panboost.core.ui.fmtSize

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.CloudQueue
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import org.panboost.core.domain.DriveFile
import org.panboost.core.domain.PanCapabilities
import org.panboost.core.ui.design.AppTheme
import org.panboost.core.ui.design.AppTopBar
import org.panboost.core.ui.design.BadgeTone
import org.panboost.core.ui.design.Metrics
import org.panboost.core.ui.design.SoftCard
import org.panboost.core.ui.design.StatusBadge
import org.panboost.core.ui.design.PrimaryButton
import org.panboost.core.ui.design.SecondaryButton
import org.panboost.core.ui.design.WavyProgressIndeterminate
import androidx.compose.ui.graphics.Color

/**
 * 网盘首页 —— 卡片式重构。
 *
 * 保留全部生命周期刷新 / 空态错误态 / 整夹下载逻辑，
 * 仅将渲染改为圆润卡片：网盘选择条、面包屑、文件列表卡片、进度条。
 */
@Composable
fun HomeScreen(
    onOpenDownload: () -> Unit,
    onOpenAccounts: () -> Unit = {},
    viewModel: HomeViewModel = hiltViewModel(),
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }

    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                viewModel.onIntent(HomeIntent.RefreshOnResume)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    LaunchedEffect(uiState.snackbar) {
        uiState.snackbar?.let {
            snackbarHostState.showSnackbar(it)
            viewModel.onIntent(HomeIntent.SnackbarShown)
        }
    }
    HomeScreenContent(
        uiState = uiState,
        onIntent = viewModel::onIntent,
        onOpenAccounts = onOpenAccounts,
        snackbarHostState = snackbarHostState,
    )
}

@Composable
internal fun HomeScreenContent(
    uiState: HomeUiState,
    onIntent: (HomeIntent) -> Unit,
    onOpenAccounts: () -> Unit = {},
    snackbarHostState: SnackbarHostState,
) {
    Scaffold(
        topBar = {
            AppTopBar(
                title = uiState.path.last().name,
                navigationIcon = {
                    if (uiState.path.size > 1) {
                        IconButton(onClick = { onIntent(HomeIntent.NavigateUp) }) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回上级")
                        }
                    }
                },
            )
        },
        snackbarHost = { SnackbarHost(snackbarHostState) },
        containerColor = Color.Transparent,
        contentWindowInsets = WindowInsets(0),
    ) { padding ->
        Column(modifier = Modifier.fillMaxSize().padding(padding)) {
            if (uiState.loading) {
                WavyProgressIndeterminate(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(Metrics.pill)),
                )
            }

            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                verticalArrangement = Arrangement.spacedBy(Metrics.gapSmall),
                contentPadding = androidx.compose.foundation.layout.PaddingValues(
                    horizontal = Metrics.screenPad,
                    vertical = Metrics.gapSmall,
                ),
            ) {
                // 网盘选择条（v0.23：FlowRow 自动换行，所有已登录网盘都能点到）
                if (uiState.availablePans.isNotEmpty()) {
                    item {
                        PanChips(
                            entries = uiState.availablePans,
                            selectedPan = uiState.selectedPan,
                            onSelect = { onIntent(HomeIntent.SelectPan(it)) },
                        )
                    }
                }

                // v0.34：面包屑只在进入子目录（层级>1）时显示——根目录顶栏已有
                // 「我的网盘」标题，重复一行造成上方留白。
                if (uiState.path.size > 1) {
                    item {
                        Text(
                            text = uiState.path.joinToString("  ›  ") { it.name },
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp),
                        )
                    }
                }

                if (uiState.downloading != null) {
                    item {
                        WavyProgressIndeterminate(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(Metrics.pill)),
                        )
                    }
                }

                // v0.34：没有任何已登录网盘时，直接给出登录入口，而不是空白页
                if (uiState.availablePans.isEmpty()) {
                    item {
                        SoftCard {
                            Column(
                                modifier = Modifier.fillMaxWidth().padding(Metrics.cardInner),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(Metrics.gapSmall),
                            ) {
                                Icon(
                                    Icons.Filled.CloudQueue,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(36.dp),
                                )
                                Text(
                                    "还没有登录任何网盘",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                )
                                Text(
                                    "登录后即可在这里浏览、下载文件；也可直接去「分享」页粘贴链接下载",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                Spacer(Modifier.height(2.dp))
                                PrimaryButton(
                                    onClick = onOpenAccounts,
                                    modifier = Modifier.fillMaxWidth(),
                                ) { Text("去「账号」页登录") }
                            }
                        }
                    }
                }

                // 未接浏览 API 的网盘占位（已登录但不支持原生浏览）
                if (uiState.availablePans.isNotEmpty() && !PanCapabilities.isBrowsable(uiState.selectedPan)) {
                    item {
                        SoftCard {
                            Column(
                                modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Text(
                                    "${uiState.selectedPanName} 的 Cookie 已保存",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                )
                                Text(
                                    "该网盘的原生浏览下载正在接入中，分享链接下载可先体验夸克",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }

                // 空 / 错误态
                if (uiState.showEmpty && PanCapabilities.isBrowsable(uiState.selectedPan)) {
                    item {
                        SoftCard {
                            Column(
                                modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
                                verticalArrangement = Arrangement.spacedBy(Metrics.gapSmall),
                            ) {
                                if (uiState.error != null) {
                                    StatusBadge(text = "加载失败", tone = BadgeTone.Error)
                                    Text(
                                        uiState.error.orEmpty(),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                } else {
                                    Text("暂无文件", style = MaterialTheme.typography.bodyMedium)
                                }
                                Spacer(Modifier.height(4.dp))
                                PrimaryButton(
                                    onClick = { onIntent(HomeIntent.Refresh) },
                                    enabled = !uiState.loading,
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Icon(Icons.Filled.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Text("  重新加载")
                                }
                                SecondaryButton(
                                    onClick = onOpenAccounts,
                                    modifier = Modifier.fillMaxWidth(),
                                ) { Text("去「账号」页登录") }
                            }
                        }
                    }
                }

                // 整夹展开进度
                uiState.expandingFolder?.let { name ->
                    item {
                        SoftCard {
                            Text(
                                "正在展开「$name」并加入下载队列…",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.primary,
                            )
                            WavyProgressIndeterminate(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(Metrics.pill)),
                            )
                        }
                    }
                }

                // 文件列表
                if (PanCapabilities.isBrowsable(uiState.selectedPan)) {
                    items(uiState.files, key = { it.fid }) { file ->
                        FileRow(
                            file = file,
                            onClick = {
                                if (file.isDir) {
                                    onIntent(HomeIntent.OpenDir(file))
                                } else {
                                    onIntent(HomeIntent.DownloadFile(file))
                                }
                            },
                            onDownloadFolder = { onIntent(HomeIntent.DownloadFolder(it)) },
                            folderBusy = uiState.expandingFolder != null,
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PanChips(
    entries: List<org.panboost.core.domain.AccountEntry>,
    selectedPan: String,
    onSelect: (String) -> Unit,
) {
    FlowRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(Metrics.gapSmall),
        verticalArrangement = Arrangement.spacedBy(Metrics.gapSmall),
    ) {
        entries.forEach { entry ->
            FilterChip(
                selected = selectedPan == entry.pan.key,
                onClick = { onSelect(entry.pan.key) },
                label = {
                    Text(
                        entry.pan.name,
                        style = MaterialTheme.typography.labelSmall,
                        maxLines = 1,
                    )
                },
            )
        }
    }
}

@Composable
private fun FileRow(
    file: DriveFile,
    onClick: () -> Unit,
    onDownloadFolder: (DriveFile) -> Unit = {},
    folderBusy: Boolean = false,
) {
    SoftCard(onClick = onClick, contentPadding = 10.dp) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            androidx.compose.material3.Surface(
                shape = RoundedCornerShape(9.dp),
                color = if (file.isDir) MaterialTheme.colorScheme.primaryContainer
                else MaterialTheme.colorScheme.surfaceVariant,
            ) {
                Icon(
                    imageVector = if (file.isDir) Icons.Filled.Folder else Icons.Filled.Description,
                    contentDescription = null,
                    tint = if (file.isDir) MaterialTheme.colorScheme.primary
                    else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(6.dp).size(18.dp),
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    file.name,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                )
                Text(
                    if (file.isDir) "文件夹" else fmtSize(file.size),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (file.isDir) {
                IconButton(
                    onClick = { onDownloadFolder(file) },
                    enabled = !folderBusy,
                    modifier = Modifier.size(32.dp),
                ) {
                    Icon(
                        Icons.Filled.Download,
                        contentDescription = "下载整个文件夹",
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(18.dp),
                    )
                }
            } else {
                StatusBadge(text = "下载", tone = BadgeTone.Info)
            }
        }
    }
}

@Preview(showBackground = true)
@Composable
private fun HomeScreenPreview() {
    AppTheme {
        HomeScreenContent(
            uiState = HomeUiState(
                selectedPan = "quark",
                files = listOf(
                    DriveFile("1", "电影", 0, true, ""),
                    DriveFile("2", "资料.bin", 5L * 1024 * 1024, false, ""),
                )
            ),
            onIntent = {},
            snackbarHostState = remember { SnackbarHostState() },
        )
    }
}
