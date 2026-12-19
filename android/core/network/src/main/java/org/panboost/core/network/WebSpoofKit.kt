package org.panboost.core.network

/**
 * WebView 登录 UA 画像工具（纯函数，不依赖 Android 类，便于 JVM 单测）。
 *
 * 登录页不再做主文档重写 / 脚本注入（那会在页面脚本里触发风控、挤坏验证码），
 * 只在 WebView settings 层做反指纹：按网盘选档位、生成对齐的 UA，
 * 再由 [org.panboost.feature.login.WebViewSpoofSetup] 把 UA 与 Client Hints 写进 WebView。
 *
 * 保留的能力只有三件：档位分类、桌面 UA 常量、UA 清洗/生成。
 */
object WebSpoofKit {

    /** 伪装档位：桌面 Windows Chrome / 移动 Android Chrome。 */
    enum class Profile { DESKTOP, MOBILE }

    /** 桌面 UA，与 WebViewSpoofSetup 写入的 Client Hints 严格对齐。 */
    const val DESKTOP_UA: String =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 " +
            "(KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"

    /**
     * 按网盘选择档位：百度/天翼走移动登录页；其余（阿里/迅雷/123/夸克/UC/蓝奏）走
     * 桌面档拿完整网页登录表单，避免被引流到「打开 APP / 下载客户端」。
     */
    fun profileFor(panKey: String): Profile = when (panKey) {
        "baidu", "tianyi" -> Profile.MOBILE
        else -> Profile.DESKTOP
    }

    /** 生成实际使用的 UA：桌面档用固定 Windows UA；移动档清洗 WebView 默认 UA。 */
    fun userAgentFor(profile: Profile, rawMobileUa: String): String =
        if (profile == Profile.DESKTOP) DESKTOP_UA else sanitizeUa(rawMobileUa).ifBlank { DESKTOP_UA }

    /** 清洗 WebView 默认 UA 里的 wv / Version/4.0 / Build 号。 */
    fun sanitizeUa(raw: String): String {
        if (raw.isBlank()) return ""
        return raw
            .replace(Regex(""" Build/[^;)]+"""), "")
            .replace("; wv)", ")")
            .replace(" Version/4.0", "")
            .replace(Regex("""\s+\)"""), ")")
            .trim()
    }
}
