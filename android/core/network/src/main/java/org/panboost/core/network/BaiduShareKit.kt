package org.panboost.core.network

import org.json.JSONObject
import java.net.URLDecoder

/**
 * 百度网盘分享链接纯函数工具（v0.23）。
 *
 * 规格来源（2026-12 实测，见 RESEARCH.md 0.23 节）：
 * - 分享 ID：`pan.baidu.com/s/1xxxxxxxx` 中 `1` 开头的整串是 surlFull，
 *   `shorturl`/`surl` 参数要去掉开头的 `1`（百度网页版自己就这么传）。
 * - 列表：`GET /share/list?shorturl=<surl>&root=1`（根目录）与
 *   `GET /share/list?uk=&shareid=&dir=`（子目录）——**不需要登录**，
 *   但必须先 GET 一次分享页拿到 BAIDUID/PANPSC，带提取码的还要
 *   `POST /share/verify` 拿 BDCLND/randsk，否则 9019 need verify。
 * - 下载：非会员大文件百度只给客户端用的加密串（sharedownload 的
 *   list 变成字符串），所以统一走「转存到自己的网盘 → 用自己网盘
 *   的直链接口」——与夸克分享「先转存再取链」同一思路。
 *
 * 纯函数拆出供 JVM 单测（不依赖 Android/网络）。
 */
object BaiduShareKit {

    /** 分享条目（列表页字段）。 */
    data class ShareEntry(
        val fsId: String,
        val name: String,
        val size: Long,
        val isDir: Boolean,
        val path: String,
    )

    /** `/share/list` 一页响应。 */
    data class SharePage(
        val errno: Int,
        val showMsg: String,
        val shareId: String,
        val uk: String,
        val title: String,
        val list: List<ShareEntry>,
    )

    private val SHARE_URL_RE = Regex("""(?:pan|yun)\.baidu\.com/s/(1[A-Za-z0-9_-]+)""")
    private val PWD_RE = Regex("""[?&]pwd=([A-Za-z0-9]+)""")

    /**
     * v0.24：把 Android WebView 默认 UA 洗成"普通手机 Chrome"UA。
     *
     * 默认 UA 形如 `... Android 14; Pixel 8 Build/xxx; wv) ... Version/4.0
     * Chrome/131.0.6778.135 Mobile Safari/537.36`：`wv` 是 WebView 标记、
     * `Version/4.0` 是 WebView 特有段、`Build/xxx` 带机型指纹。去掉它们、
     * 保留真实内核版本，UA 才和引擎的 Sec-CH-UA / navigator.platform 自洽。
     */
    fun sanitizeWebViewUa(raw: String): String {
        if (raw.isBlank()) return ""
        return raw
            .replace(Regex(""" Build/[^;)]+"""), "")
            .replace("; wv)", ")")
            .replace(" Version/4.0", "")
            .replace(Regex("""\s+\)"""), ")")
            .trim()
    }

    /** 从分享链接提取 surlFull（带前导 1）。 */
    fun surlFull(url: String): String? =
        SHARE_URL_RE.find(url)?.groupValues?.getOrNull(1)

    /** 百度 `shorturl`/`surl` 参数形态：去掉前导 1。 */
    fun surlNoPrefix(surlFull: String): String = surlFull.removePrefix("1")

    /** 链接里自带的提取码（?pwd=xxxx）。 */
    fun passcodeFromUrl(url: String): String =
        PWD_RE.find(url)?.groupValues?.getOrNull(1).orEmpty()

    /** `/share/verify` 返回的 randsk 是 URL 编码的，sekey 要用解码后的值。 */
    fun decodeSekey(raw: String): String = try {
        URLDecoder.decode(raw, "UTF-8")
    } catch (_: Exception) {
        raw
    }

    /** `/share/verify` 错误码 → 用户可读文案；0 返回 null。 */
    fun verifyError(errno: Int): String? = when (errno) {
        0 -> null
        -9 -> "提取码错误——请检查后重试"
        -62, -63 -> "百度要求输入验证码（提取码试错次数过多），请过一会儿再试"
        2, 105, 115, 117, 140, 145, -21 -> "分享链接已失效或不存在"
        else -> "百度提取码校验失败（errno=$errno）"
    }

    /** `/share/list` 错误码 → 用户可读文案；0 返回 null。 */
    fun listError(errno: Int): String? = when (errno) {
        0 -> null
        -9 -> "提取码错误或缺少提取码"
        -62, -63 -> "百度要求输入验证码，请过一会儿再试"
        9019 -> "百度要求安全验证（need verify）——请稍后重试，或先在浏览器打开该分享"
        2, 105, 115, 117, 140, 145, -21 -> "分享链接已失效或不存在"
        else -> "百度分享列表获取失败（errno=$errno）"
    }

    /**
     * `/share/transfer` 错误码 → 用户可读文案。
     *
     * 码表对齐 2026-12 实测（link-downloader baidu provider）：
     * -10/-32/20 空间不足；-62/-33/9013/9019 频繁/风控；111 有转存未完成；
     * 120/130 超过非会员/会员单次转存数；105/115/116/117/145 分享失效。
     */
    fun transferError(errno: Int, showMsg: String): String {
        val known = when (errno) {
            -10, -32, 20 -> "你的百度网盘空间不足"
            -62, -33, 9013 -> "访问太频繁，请过一会儿再试"
            9019 -> "百度要求安全验证——请稍后重试，或先在浏览器打开这个分享按提示验证"
            111 -> "有别的转存还没完成，请稍后再试"
            120 -> "转存的文件数超过了非会员的上限"
            130 -> "转存的文件数超过了上限"
            105, 115, 116, 117, 145 -> "分享已失效或文件已被删除"
            -6 -> "百度登录已过期——请到「账号」页重新登录或粘贴新 Cookie"
            else -> ""
        }
        val tail = showMsg.trim().take(60)
        return when {
            known.isNotEmpty() && tail.isNotEmpty() -> "$known（百度原话：$tail）"
            known.isNotEmpty() -> known
            tail.isNotEmpty() -> tail
            else -> "百度返回错误（errno=$errno）"
        }
    }

    /** 解析 `/share/list` 响应（根目录/子目录通用）。 */
    fun parseSharePage(json: String): SharePage {
        val root = try {
            JSONObject(json)
        } catch (_: Exception) {
            return SharePage(-1, "响应不是 JSON", "", "", "", emptyList())
        }
        val arr = root.optJSONArray("list")
        val items = ArrayList<ShareEntry>(arr?.length() ?: 0)
        if (arr != null) {
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val fsId = o.optString("fs_id").ifBlank { o.optString("fsId") }
                val name = o.optString("server_filename").ifBlank { o.optString("name") }
                if (fsId.isEmpty() || name.isEmpty()) continue
                items.add(
                    ShareEntry(
                        fsId = fsId,
                        name = name,
                        size = flexLong(o.opt("size")),
                        isDir = o.optString("isdir") == "1" || o.optBoolean("isdir", false),
                        path = o.optString("path"),
                    )
                )
            }
        }
        return SharePage(
            errno = root.optInt("errno", -1),
            showMsg = root.optString("show_msg").ifBlank { root.optString("errmsg") },
            shareId = root.optString("share_id").ifBlank { root.optString("shareid") },
            uk = root.optString("uk"),
            title = root.optString("title"),
            list = items,
        )
    }

    /** 从 `/share/transfer` 响应提取转存后的目标路径（extra.list[0].to）。 */
    fun parseTransferPath(json: String): String? {
        val root = try {
            JSONObject(json)
        } catch (_: Exception) {
            return null
        }
        return root.optJSONObject("extra")
            ?.optJSONArray("list")
            ?.optJSONObject(0)
            ?.optString("to")
            ?.takeIf { it.isNotBlank() }
    }

    /**
     * 转存响应的 errno 归一：errno=12 表示"部分失败"，
     * 真正原因在 info[0].errno（如 -30 同名文件、-10 空间不足）。
     */
    fun effectiveTransferErrno(json: String): Int {
        val root = try {
            JSONObject(json)
        } catch (_: Exception) {
            return -1
        }
        val errno = root.optInt("errno", -1)
        if (errno == 12) {
            val inner = root.optJSONArray("info")?.optJSONObject(0)?.optInt("errno", 12)
            if (inner != null && inner != 0) return inner
        }
        return errno
    }

    private fun flexLong(v: Any?): Long = when (v) {
        is Number -> v.toLong()
        is String -> v.trim().toLongOrNull() ?: 0L
        else -> 0L
    }
}
