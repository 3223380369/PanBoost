package org.panboost.core.domain

/**
 * 网盘清单（v0.11：砍掉 10 家未接入浏览的占位网盘——只留
 * 已实现「登录 → 浏览 → 下载」全链路的 8 家。免登录分享解析
 * （GDrive/Dropbox/OneDrive/Box/Yandex 公开直链）不依赖本目录，
 * CompositeShareRepository 独立路由，能力不受影响）。
 *
 * 数据驱动的静态目录：账号页宫格 / 通用登录屏 / 登录态判定
 * 全部从这里取数，新增网盘只改本文件。
 *
 * authKeys：登录成功特征 Cookie 键（全部命中才判"已登录"；
 * 空 = Cookie 无特征键）。
 *
 * tokenKeys（v0.4）：登录态存 localStorage 的网盘——WebView 登录
 * 完成后读取这些键（阿里 = token：JSON 含 refresh_token；123 =
 * authorToken：JWT）写入账簿，仓库用 Token 调 API。非空即代表
 * 该网盘走 Token 通道，Cookie 只作辅助。
 */
data class PanInfo(
    val key: String,
    val name: String,
    val loginUrl: String,
    val homeUrl: String,
    val domains: List<String>,
    val authKeys: List<String>,
    val sharePatterns: List<String>,
    val tokenKeys: List<String> = emptyList(),
)

object PanCatalog {

    val all: List<PanInfo> = listOf(
        PanInfo(
            "quark", "夸克网盘",
            "https://pan.quark.cn/", "https://pan.quark.cn/web/drive",
            listOf("quark.cn"),
            listOf("__uid", "__pus", "__puus"),
            listOf("pan.quark.cn/s/"),
        ),
        PanInfo(
            "uc", "UC网盘",
            "https://drive.uc.cn/", "https://drive.uc.cn/",
            listOf("uc.cn", "pc-api.uc.cn"),
            listOf("__pus", "__puus"),
            listOf("drive.uc.cn/s/"),
        ),
        PanInfo(
            "baidu", "百度网盘",
            // v0.24：带上 tpl=netdisk&u=网盘主页——裸 /v2/?login 没有
            // 业务来源，百度风控更容易判成"异常入口"；登录后也能直接回网盘
            "https://passport.baidu.com/v2/?login&tpl=netdisk&u=https%3A%2F%2Fpan.baidu.com%2Fdisk%2Fmain",
            "https://pan.baidu.com/disk/main",
            listOf("baidu.com", "pan.baidu.com", "passport.baidu.com"),
            listOf("BDUSS", "STOKEN"),
            listOf("pan.baidu.com/s/"),
        ),
        PanInfo(
            "alipan", "阿里云盘",
            // v0.26：/drive 是登录后网盘页，未登录时只落地首页；直接进登录页
            "https://www.alipan.com/sign-in", "https://www.alipan.com/drive/",
            listOf("alipan.com", "aliyundrive.com"),
            emptyList(),
            listOf("alipan.com/s/", "aliyundrive.com/s/"),
            // v0.4：Web 端登录态在 localStorage.token（JSON，含 refresh_token）
            listOf("token"),
        ),
        PanInfo(
            "tianyi", "天翼云盘",
            // v0.31：改用官方 PC 登录页 cloud.189.cn/web/login.html（curl 实测 200）。
            // v0.27 的移动 login2014.jsp 带 redirectURL 参数会被服务端判「非正确来源」
            // 直接弹窗拒绝（真机实证）——PC 登录页才是标准入口，凭证 SSON/COOKIE_LOGIN_USER
            // 落在本域；登录态判定放宽为任一关键 Cookie 命中即可。
            "https://cloud.189.cn/web/login.html",
            "https://cloud.189.cn/web/",
            listOf("189.cn", "cloud.189.cn", "api.cloud.189.cn", "m.cloud.189.cn"),
            // v0.33：天翼登录页登录成功后落地文件列表，登录态 Cookie 实际落在
            // .189.cn 主域（键名随账号类型不同，未必是 SSON）。authKeys 置空=采到
            // 任意有效 Cookie 即保存，不再因死盯单一键导致"已登录却采不到凭证"。
            emptyList(),
            listOf("cloud.189.cn/t/", "189.cn/t/"),
        ),
        PanInfo(
            "xunlei", "迅雷云盘",
            // v0.27：/login 在 WebView 里只给「打开 APP」；GeZi 等
            // 桌面 WebView 实证用根路径才会渲染网页登录，令牌也写在这个域
            "https://pan.xunlei.com/", "https://pan.xunlei.com/",
            listOf("xunlei.com", "pan.xunlei.com"),
            emptyList(),
            listOf("pan.xunlei.com/s/"),
            // v0.4：Web 端登录态在 localStorage credentials_<clientId>
            //（JSON，含 access_token/refresh_token/captcha/deviceid）
            listOf("credentials"),
        ),
        PanInfo(
            "pan123", "123云盘",
            // v0.31：改用官方登录页 www.123pan.com/Open（curl 实测 200，含密码/微信
            // 登录表单）。v0.27 的 yun.123pan.cn 是 React SPA 空壳，被主文档重写后
            // <script> 不执行 → 白屏；本页登录后 authorToken 写入 www.123pan.com
            // localStorage。域名列表覆盖 .com 全系。
            "https://www.123pan.com/Open/", "https://www.123pan.com/",
            listOf("123pan.com", "123pan.cn", "123865.com"),
            emptyList(),
            listOf("123pan.com/s/"),
            // 登录态在 localStorage.authorToken（JWT），兼容 sessionStorage
            listOf("authorToken"),
        ),
        PanInfo(
            "lanzou", "蓝奏云",
            // v0.36：pc.woozooo.com/account.php 返回的只是一行 JS 跳转壳
            //（document.location=accounts.woozooo.com/...），WebView 里表现为白屏——
            // 直接用真正的登录页 accounts.woozooo.com，curl 实测 200 含登录表单。
            "https://accounts.woozooo.com/accounts.php?action=login&ref=pc.woozooo.com",
            "https://pc.woozooo.com/",
            // v0.36：登录态 Cookie（ylogin）落在 accounts.woozooo.com，采集域必须包含它
            listOf("lanzou.com", "lanzoux.com", "woozooo.com", "pc.woozooo.com", "accounts.woozooo.com"),
            // v0.27：没有特征键 → isVerified 永远 false，账号页一直「未验证」
            //（多家开源实证：ylogin + phpdisk_info 缺一不可）
            listOf("ylogin", "phpdisk_info"),
            listOf(
                "lanzou.com/", "lanzoua.com/", "lanzoub.com/",
                "lanzouc.com/", "lanzoud.com/", "lanzoue.com/",
                "lanzouf.com/", "lanzoug.com/", "lanzouh.com/",
                "lanzoui.com/", "lanzouj.com/", "lanzouk.com/",
                "lanzoul.com/", "lanzoum.com/", "lanzoun.com/",
                "lanzouo.com/", "lanzoup.com/", "lanzouq.com/",
                "lanzour.com/", "lanzous.com/", "lanzout.com/",
                "lanzouu.com/", "lanzouv.com/", "lanzouw.com/",
                "lanzoux.com/", "lanzouy.com/", "lanzouz.com/",
                "lanzn.com/", "woozooo.com/",
            ),
        ),
    )

    fun byKey(key: String): PanInfo? = all.firstOrNull { it.key == key }

    fun byShareUrl(url: String): PanInfo? =
        all.firstOrNull { pan -> pan.sharePatterns.any { url.contains(it) } }
}
