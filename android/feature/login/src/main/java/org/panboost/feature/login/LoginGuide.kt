package org.panboost.feature.login

/**
 * 各网盘登录指引与官方授权入口（v0.31 联网调研落地）。
 *
 * 依据：所有成熟开源项目（AList/OpenList、YunX、GDownload、p123）一致结论——
 * 这几家的登录态是行为风控保护的，内嵌 WebView 用账号密码/短信过不了滑块、
 * 来源校验；可靠路径只有两条：
 *  1. 在内置浏览器里用**扫码**登录（扫码不发短信、不触发密码风控）；
 *  2. 官方开放平台授权拿 token，或在系统浏览器登录后复制凭证粘贴回填。
 *
 * 这里把每条路径的准确入口与提示集中管理，UI 只管展示。
 */
internal object LoginGuide {

    data class Guide(
        /** 顶部副标题：告诉用户用哪种方式登录才不会被风控拦。 */
        val subtitle: String,
        /** 手动粘贴框的标签与说明。 */
        val pasteLabel: String,
        val pasteHint: String,
        /** 官方授权/令牌获取入口（在外部浏览器打开）。 */
        val officialUrl: String?,
        val officialLabel: String,
    )

    fun guideFor(panKey: String): Guide = when (panKey) {
        "pan123" -> Guide(
            subtitle = "请用「微信/APP 扫码」登录；手机号+验证码会触发滑块。登录后令牌自动回填",
            pasteLabel = "authorToken 或 Authorization",
            pasteHint = "浏览器登录 www.123pan.com → F12 → Application → Local Storage → 复制 authorToken；或在 Network 里复制任意请求的 Authorization 值（可带 Bearer 前缀）",
            officialUrl = "https://www.123pan.com/Open/",
            officialLabel = "打开 123 官方登录页",
        )
        "alipan" -> Guide(
            subtitle = "请用手机阿里云盘 APP 扫码登录（短信验证常被风控拦截）。登录后令牌自动回填",
            pasteLabel = "refresh_token",
            pasteHint = "在系统浏览器扫码登录 alipan.com → F12 → Application → Local Storage → 复制 token 里的 refresh_token 字段",
            officialUrl = "https://www.alipan.com/",
            officialLabel = "打开阿里云盘官网",
        )
        "xunlei" -> Guide(
            subtitle = "请在页面里扫码 / 网页登录；若只显示「打开 APP」请用下方官方入口登录。登录后凭证自动回填",
            pasteLabel = "凭证 JSON 或 access_token",
            pasteHint = "浏览器登录 pan.xunlei.com → F12 → Application → Local Storage → 复制 credentials_ 开头的键值（整段 JSON）",
            officialUrl = "https://pan.xunlei.com/",
            officialLabel = "打开迅雷云盘官网",
        )
        "tianyi" -> Guide(
            subtitle = "用网页密码登录（勾选 30 天免登录）；若提示设备锁请先在天翼 APP 关闭。登录后自动回填",
            pasteLabel = "完整 Cookie 串",
            pasteHint = "浏览器登录 cloud.189.cn → F12 → Network → 找到 loginSubmit 请求 → Response Headers 里复制 set-cookie 的 SSON 值，粘贴完整 Cookie 串",
            officialUrl = "https://cloud.189.cn/web/login.html",
            officialLabel = "打开天翼官方登录页",
        )
        "baidu" -> Guide(
            subtitle = "扫码或在百度 APP 完成一次安全验证后再登录；被拦时可用系统浏览器登录后粘贴 Cookie",
            pasteLabel = "完整 Cookie 串",
            pasteHint = "浏览器登录 pan.baidu.com → F12 → Network → 复制任意请求的 Cookie（需含 BDUSS 与 STOKEN）",
            officialUrl = "https://pan.baidu.com/",
            officialLabel = "打开百度网盘官网",
        )
        else -> Guide(
            subtitle = "在下方页面登录，登录态自动回填；打不开时可用官方入口登录后粘贴凭证",
            pasteLabel = "完整 Cookie 串",
            pasteHint = "在系统浏览器登录官网后，F12 → Network → 复制任意请求的完整 Cookie 串",
            officialUrl = null,
            officialLabel = "",
        )
    }
}
