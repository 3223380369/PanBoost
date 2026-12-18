package org.panboost.core.network

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Request
import org.json.JSONObject

/**
 * 登录凭证真实网络校验器（v0.43）。
 *
 * 背景：此前登录态判定是纯本地字符串匹配（PanCatalog.authKeys 全部命中即「已登录」），
 * 这是一个**假象**——登录页刚打开时服务端会先种游客 Cookie、登录过程中 Cookie 分多步写入，
 * 本地匹配都可能命中，结果「账号页显示已登录、实际下载时凭证无效」。
 *
 * 云析（YunX）验证过的正解：**凭证必须经服务端账号接口确认可用才算登录成功**。
 * 本类对 8 家网盘各用其官方账号信息接口实测候选凭证，成功才入库。
 *
 * 关键设计：
 * - 使用**独立的、无 Cookie 拦截器**的 OkHttpClient（DI 注入），显式带上候选凭证——
 *   避免主网的 PanCookieInterceptor 从账簿/WebView 罐注入旧凭证覆盖本次候选值。
 * - [VerifyResult.conclusive]=false 表示「网络异常/无法下结论」，不应当判凭证无效；
 *   轮询层据此允许重试，避免一次网络抖动把真登录态打死。
 * - 纯 JVM 可单测：okHttpClient 由构造注入，可用 MockWebServer 替换接口地址。
 */
class CredentialVerifier(
    private val client: OkHttpClient,
    /** 测试/接口迁移用：覆盖指定网盘的校验 URL（key=panKey）。 */
    private val endpointOverrides: Map<String, String> = emptyMap(),
) {

    data class VerifyResult(
        val ok: Boolean,
        val detail: String,
        /** true=服务端明确给出结论（有效/无效）；false=网络异常，无法判定。 */
        val conclusive: Boolean,
    ) {
        companion object {
            fun invalid(detail: String) = VerifyResult(false, detail, true)
            fun valid(detail: String) = VerifyResult(true, detail, true)
            fun inconclusive(detail: String) = VerifyResult(false, detail, false)
        }
    }

    /** 校验 Token 型网盘（阿里/迅雷/123）的令牌。 */
    suspend fun verifyToken(panKey: String, token: String): VerifyResult =
        withContext(Dispatchers.IO) {
            if (token.isBlank()) return@withContext VerifyResult.invalid("令牌为空")
            runCatching {
                when (panKey) {
                    "alipan" -> verifyAliToken(token)
                    "pan123" -> verifyPan123Token(token)
                    "xunlei" -> verifyXunleiToken(token)
                    else -> VerifyResult.inconclusive("未支持的 Token 网盘：$panKey")
                }
            }.getOrElse { VerifyResult.inconclusive("校验异常：${it.message?.take(80) ?: "未知错误"}") }
        }

    /** 校验 Cookie 型网盘（夸克/UC/百度/天翼/蓝奏）的 Cookie。 */
    suspend fun verifyCookie(panKey: String, cookie: String): VerifyResult =
        withContext(Dispatchers.IO) {
            if (cookie.isBlank()) return@withContext VerifyResult.invalid("Cookie 为空")
            runCatching {
                when (panKey) {
                    "quark" -> verifyQuarkCookie(cookie)
                    "uc" -> verifyUcCookie(cookie)
                    "baidu" -> verifyBaiduCookie(cookie)
                    "tianyi" -> verifyTianyiCookie(cookie)
                    "lanzou" -> verifyLanzouCookie(cookie)
                    else -> VerifyResult.inconclusive("未支持的 Cookie 网盘：$panKey")
                }
            }.getOrElse { VerifyResult.inconclusive("校验异常：${it.message?.take(80) ?: "未知错误"}") }
        }

    // ---------- 通用请求 ----------

    /** 接口地址：允许测试用 endpointOverrides 覆盖（key 为 panKey）。 */
    private fun url(panKey: String, default: String): String =
        endpointOverrides[panKey] ?: default

    private fun get(url: String, cookie: String?, ua: String, referer: String? = null,
                    extraHeaders: Map<String, String> = emptyMap()): String? {
        val builder = Request.Builder()
            .url(url)
            .header("User-Agent", ua)
            .header("Accept", "application/json, text/plain, */*")
        if (!cookie.isNullOrBlank()) builder.header("Cookie", cookie)
        if (!referer.isNullOrBlank()) builder.header("Referer", referer)
        extraHeaders.forEach { (k, v) -> builder.header(k, v) }
        return client.newCall(builder.get().build()).execute().use { response ->
            if (!response.isSuccessful) return null
            response.body?.string()
        }
    }

    private fun postJson(url: String, body: String, ua: String, referer: String? = null,
                         auth: String? = null): String? {
        val mediaType = "application/json; charset=utf-8".toMediaType()
        val reqBody = body.toRequestBody(mediaType)
        val builder = Request.Builder()
            .url(url)
            .header("User-Agent", ua)
            .header("Accept", "application/json, text/plain, */*")
        if (!referer.isNullOrBlank()) builder.header("Referer", referer)
        if (!auth.isNullOrBlank()) builder.header("Authorization", auth)
        return client.newCall(builder.post(reqBody).build()).execute().use { response ->
            if (!response.isSuccessful) return null
            response.body?.string()
        }
    }

    // ---------- Cookie 型 ----------

    private fun verifyQuarkCookie(cookie: String): VerifyResult {
        val body = get(
            url("quark", "https://pan.quark.cn/account/info"), cookie,
            UA_DESKTOP, "https://pan.quark.cn/",
        ) ?: return VerifyResult.inconclusive("夸克账号接口无响应")
        val json = runCatching { JSONObject(body) }.getOrNull()
            ?: return VerifyResult.inconclusive("夸克账号接口响应非 JSON")
        return if (json.optBoolean("success", false) &&
            json.optJSONObject("data")?.optString("nickname").orEmpty().isNotBlank()
        ) {
            VerifyResult.valid("夸克登录态有效")
        } else {
            VerifyResult.invalid("夸克 Cookie 无效或未登录")
        }
    }

    private fun verifyUcCookie(cookie: String): VerifyResult {
        val body = get(
            url("uc", "https://drive.uc.cn/account/info"), cookie,
            UA_DESKTOP, "https://drive.uc.cn/",
        ) ?: return VerifyResult.inconclusive("UC 账号接口无响应")
        val json = runCatching { JSONObject(body) }.getOrNull()
            ?: return VerifyResult.inconclusive("UC 账号接口响应非 JSON")
        return if (json.optBoolean("success", false) &&
            json.optJSONObject("data")?.optString("nickname").orEmpty().isNotBlank()
        ) {
            VerifyResult.valid("UC 登录态有效")
        } else {
            VerifyResult.invalid("UC Cookie 无效或未登录")
        }
    }

    private fun verifyBaiduCookie(cookie: String): VerifyResult {
        // gettemplatevariable 的 username 字段：errno==0 且 username 非空即有效
        val baiduUrl = url("baidu", "https://pan.baidu.com/api/gettemplatevariable") +
            "?clienttype=0&app_id=250528&web=1&fields=%5B%22username%22%5D"
        val body = get(baiduUrl, cookie, UA_DESKTOP, "https://pan.baidu.com/")
            ?: return VerifyResult.inconclusive("百度账号接口无响应")
        val json = runCatching { JSONObject(body) }.getOrNull()
            ?: return VerifyResult.inconclusive("百度账号接口响应非 JSON")
        if (json.optInt("errno", -1) != 0) {
            return VerifyResult.invalid("百度 Cookie 无效（errno=${json.optInt("errno")}）")
        }
        val username = json.optJSONObject("data")?.optString("username").orEmpty()
        return if (username.isNotBlank() && username != "null") {
            VerifyResult.valid("百度登录态有效")
        } else {
            VerifyResult.invalid("百度Cookie 未取到用户名")
        }
    }

    private fun verifyTianyiCookie(cookie: String): VerifyResult {
        // 天翼 web 账号接口：返回 success / 用户信息
        val body = get(
            url("tianyi", "https://cloud.189.cn/api/portal/getUserInfo.action"),
            cookie, UA_DESKTOP, "https://cloud.189.cn/",
        ) ?: return VerifyResult.inconclusive("天翼账号接口无响应")
        val json = runCatching { JSONObject(body) }.getOrNull()
            ?: return VerifyResult.inconclusive("天翼账号接口响应非 JSON")
        // 天翼接口成功时 data 含 nickname/userId 等；失败时 errorCode 非 0
        if (json.has("errorCode") && json.optInt("errorCode", -1) != 0) {
            return VerifyResult.invalid("天翼 Cookie 无效（errorCode=${json.optInt("errorCode")}）")
        }
        val data = json.optJSONObject("data")
        return if (data != null && data.length() > 0) {
            VerifyResult.valid("天翼登录态有效")
        } else {
            VerifyResult.invalid("天翼 Cookie 无效或未登录")
        }
    }

    private fun verifyLanzouCookie(cookie: String): VerifyResult {
        // 蓝奏：账号页 HTML 含「退出登录」/用户名即有效；未登录返回登录表单
        val body = get(
            url("lanzou", "https://pc.woozooo.com/account.php"), cookie, UA_DESKTOP,
            "https://pc.woozooo.com/",
        ) ?: return VerifyResult.inconclusive("蓝奏账号接口无响应")
        return if (body.contains("退出登录") || body.contains("logout") ||
            body.contains("我的文件") || body.contains("folder")
        ) {
            VerifyResult.valid("蓝奏登录态有效")
        } else {
            VerifyResult.invalid("蓝奏 Cookie 无效或未登录")
        }
    }

    // ---------- Token 型 ----------

    private fun verifyAliToken(token: String): VerifyResult {
        // 用 refresh_token 换 access_token——服务端确认令牌可用
        val body = postJson(
            url("alipan", "https://api.aliyundrive.com/token/refresh"),
            JSONObject().put("refresh_token", token).toString(),
            UA_DESKTOP, "https://www.alipan.com/",
        ) ?: return VerifyResult.inconclusive("阿里令牌接口无响应")
        val json = runCatching { JSONObject(body) }.getOrNull()
            ?: return VerifyResult.inconclusive("阿里令牌接口响应非 JSON")
        return if (json.optString("access_token").isNotBlank()) {
            VerifyResult.valid("阿里令牌有效")
        } else {
            VerifyResult.invalid("阿里令牌无效或已过期（${json.optString("code")}）")
        }
    }

    private fun verifyPan123Token(token: String): VerifyResult {
        val body = get(
            url("pan123", "https://www.123pan.com/b/api/user/info"), null, UA_DESKTOP,
            "https://www.123pan.com/",
            mapOf("Authorization" to "Bearer $token"),
        ) ?: return VerifyResult.inconclusive("123 账号接口无响应")
        val json = runCatching { JSONObject(body) }.getOrNull()
            ?: return VerifyResult.inconclusive("123 账号接口响应非 JSON")
        return if (json.optInt("code", -1) == 0 && json.optJSONObject("data") != null) {
            VerifyResult.valid("123 令牌有效")
        } else {
            VerifyResult.invalid("123 令牌无效（code=${json.optInt("code")}）")
        }
    }

    private fun verifyXunleiToken(token: String): VerifyResult {
        // token 是 credentials JSON（含 access_token / refresh_token 等）
        val creds = runCatching { JSONObject(token) }.getOrNull()
            ?: return VerifyResult.invalid("迅雷凭证格式异常")
        val access = creds.optString("access_token")
        if (access.isBlank()) return VerifyResult.invalid("迅雷凭证缺少 access_token")
        // 用 access_token 调 drive/v1 用户/files 接口验证
        val body = get(
            url("xunlei", "https://api-pan.xunlei.com/drive/v1/files?limit=1&trashed=false"),
            null, UA_XUNLEI, "https://pan.xunlei.com/",
            mapOf(
                "Authorization" to "Bearer $access",
                "Sec-Ch-Ua" to SEC_CH_UA_XUNLEI,
            ),
        ) ?: return VerifyResult.inconclusive("迅雷账号接口无响应")
        val json = runCatching { JSONObject(body) }.getOrNull()
            ?: return VerifyResult.inconclusive("迅雷账号接口响应非 JSON")
        return if (json.has("file_list") || json.has("files") || json.optInt("errno", -1) == 0) {
            VerifyResult.valid("迅雷令牌有效")
        } else {
            VerifyResult.invalid("迅雷令牌无效（${json.optString("error")}）")
        }
    }

    private companion object {
        const val UA_DESKTOP =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 " +
                "(KHTML, like Gecko) Chrome/124.0.0.0 Safari/537.36"
        const val UA_XUNLEI =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 " +
                "(KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"
        const val SEC_CH_UA_XUNLEI =
            "\"Google Chrome\";v=\"131\", \"Chromium\";v=\"131\", \"Not_A Brand\";v=\"24\""
    }
}
