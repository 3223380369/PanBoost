package org.panboost.feature.login

import android.webkit.WebSettings
import androidx.webkit.UserAgentMetadata
import androidx.webkit.WebSettingsCompat
import androidx.webkit.WebViewFeature
import org.panboost.core.network.WebSpoofKit

/**
 * WebView **settings 层**反指纹——v0.30 联网调研落地（参考 YunX 云析 XunleiWebCredential）。
 *
 * 背景：v0.28/v0.29 只在「主文档 OkHttp 重发」时改了 Client Hints，
 * 但登录页里的 **XHR / OAuth iframe**（迅雷 i.xunlei.com、阿里、天翼风控接口）
 * 由 WebView 原生栈发出，带的仍是真实的 Android WebView Client Hints
 *（`"Android WebView"` 品牌 + `Sec-CH-UA-Mobile:?1` + platform=Android）。
 * 服务端只看到「UA 伪装成 Windows、Client Hints 却是 Android」的自相矛盾指纹，
 * 于是降级成「打开 APP / 下载客户端 / 非正确来源 / 滑块」。
 *
 * 这里的修复在 settings 层统一 UA metadata，影响 WebView 发出的**全部**请求
 *（含 XHR/iframe）与页面 JS 读到的 `navigator.userAgentData`；配合 allow-list
 * 抑制 `X-Requested-With`。与 [WebSpoofKit] 的主文档注入是同一套口径。
 *
 * 全部特性探测：设备/WebView 不支持时静默跳过，回退到仅 UA 判定，不影响登录。
 */
internal object WebViewSpoofSetup {

    /**
     * 把 WebView 的 UA / UA metadata / X-Requested-With allow-list 全部对齐到 [profile]。
     * 必须在 WebView 首次 loadUrl 之前调用。
     *
     * v0.43（云析实证）：[engineChromeMajor] 是内核**真实** Chrome 大版本。
     * 模板 UA 里写死的版本（如 131）若与内核（如 155）不符，服务端一次能力探测就能看穿
     * 「UA 版本错位」这一伪装指纹并给风控降分。这里把 UA 与 client hints 一并改写成真实版本，
     * 两者始终一致——真实浏览器永远不会出现版本错位。
     */
    fun apply(
        settings: WebSettings,
        profile: WebSpoofKit.Profile,
        ua: String,
        engineChromeMajor: String? = null,
    ) {
        val alignedUa = if (engineChromeMajor.isNullOrBlank()) {
            ua
        } else {
            ua.replace(Regex("Chrome/\\d+"), "Chrome/$engineChromeMajor")
        }
        settings.userAgentString = alignedUa
        applyUserAgentMetadata(settings, profile, alignedUa)
        suppressRequestedWith(settings)
    }

    /** 读取 WebView 内核真实的 Chrome 大版本（如 155），取不到返回 null。 */
    fun engineChromeMajor(context: android.content.Context): String? = runCatching {
        Regex("Chrome/(\\d+)").find(WebSettings.getDefaultUserAgent(context))?.groupValues?.getOrNull(1)
    }.getOrNull()

    /**
     * 用 [androidx.webkit.WebSettingsCompat.setUserAgentMetadata] 让 WebView 自身发出的
     * 所有请求（XHR/iframe 也不例外）都带桌面/移动一致的品牌与平台，与 [ua] 严格对齐。
     * 依赖 `USER_AGENT_METADATA` 特性；不支持则跳过。
     */
    private fun applyUserAgentMetadata(settings: WebSettings, profile: WebSpoofKit.Profile, ua: String) {
        if (!WebViewFeature.isFeatureSupported(WebViewFeature.USER_AGENT_METADATA)) return
        runCatching {
            val major = Regex("Chrome/(\\d+)").find(ua)?.groupValues?.getOrNull(1) ?: "131"
            val full = "$major.0.0.0"
            // 品牌顺序与 client hints 规范一致（Google Chrome / Chromium / Not_A Brand）
            val brands = listOf(
                brand("Google Chrome", major, full),
                brand("Chromium", major, full),
                brand("Not_A Brand", "24", "24.0.0.0"),
            )
            val desktop = profile == WebSpoofKit.Profile.DESKTOP
            val metadata = UserAgentMetadata.Builder()
                .setBrandVersionList(brands)
                .setFullVersion(full)
                .setPlatform(if (desktop) "Windows" else "Android")
                .setPlatformVersion(if (desktop) "15.0.0" else "14.0.0")
                .setArchitecture(if (desktop) "x86" else "arm")
                .setModel("")
                .setMobile(!desktop)
                .setWow64(false)
                .build()
            WebSettingsCompat.setUserAgentMetadata(settings, metadata)
        }
    }

    private fun brand(name: String, major: String, full: String): UserAgentMetadata.BrandVersion =
        UserAgentMetadata.BrandVersion.Builder()
            .setBrand(name)
            .setMajorVersion(major)
            .setFullVersion(full)
            .build()

    /**
     * 新版 WebView 默认给所有请求加 `X-Requested-With: <包名>`，服务端据此判「App 内嵌 WebView」。
     * 公开 API 只能设 origin allow-list；设成空集即在支持的版本上尽力抑制。
     * （YunX 实证：部分新内核上该头仍会发出，故此路为 best-effort，主文档重发仍会剥离。）
     */
    private fun suppressRequestedWith(settings: WebSettings) {
        if (!WebViewFeature.isFeatureSupported(WebViewFeature.REQUESTED_WITH_HEADER_ALLOW_LIST)) return
        runCatching {
            WebSettingsCompat.setRequestedWithHeaderOriginAllowList(settings, emptySet())
        }
    }
}
