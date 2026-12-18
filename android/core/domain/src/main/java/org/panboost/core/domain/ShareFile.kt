package org.panboost.core.domain

/**
 * 分享链接解析出的可下载文件（v4.2.0：P0 分享链路回补）。
 *
 * 规格对齐 v3.2.8 引擎 resolve_quark 输出：直链 + 下载头
 * （夸克直链校验 Referer）。url 已含全部鉴权，enqueue 即下载。
 *
 * v0.23：部分网盘（百度）解析列表时拿不到直链，要等用户勾选下载时
 * 才转存/换链——这类条目的 url 为空，用 remoteId（如百度 fs_id）
 * 标识，下载前经 [ShareRepository.resolveDownloadUrl] 换成真直链。
 */
data class ShareFile(
    val name: String,
    val size: Long,
    val url: String,
    val remoteId: String = "",
) {
    /** 列表内唯一标识：优先直链；延迟解析条目退回 remoteId。 */
    val key: String get() = url.ifBlank { "remote:$remoteId" }
}

/**
 * 分享链接解析仓库（v4.2.0）。
 *
 * 实现于 :core:network（夸克/123/蓝奏/百度分享）。需登录 Cookie
 * （夸克 __puus、百度 BDUSS）——未登录时抛 IllegalStateException 提示先登录。
 */
interface ShareRepository {
    /**
     * 解析分享链接 → 可下载文件列表。
     *
     * @param shareUrl 分享链接（含或不含提取码参数）
     * @param passcode 提取码（链接内已含时传空）
     */
    suspend fun resolve(shareUrl: String, passcode: String): List<ShareFile>

    /**
     * 按需把条目换成可下载直链（v0.23）。
     *
     * 默认直接返回 [ShareFile.url]；百度等「先转存再取链」的网盘
     * 在此做延迟解析——只在用户真正下载该文件时才转存，不会因为
     * 解析列表就把整个分享搬进用户网盘。
     */
    suspend fun resolveDownloadUrl(
        shareUrl: String,
        passcode: String,
        file: ShareFile,
    ): String = file.url
}
