package org.panboost.core.network

import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.util.concurrent.TimeUnit

/**
 * v0.28：WebView 主文档拦截伪装。
 *
 * WebView 会在**所有**请求上强制注入 `X-Requested-With: <包名>`，且没有开关关闭；
 * 服务端据此即可判定"这是 App 内嵌 WebView"并下发降级页（天翼客户端下载、
 * 迅雷打开 APP）。本拦截器在 `WebViewClient.shouldInterceptRequest` 里对
 * **主文档 GET** 用 OkHttp 重新请求：剥掉 WebView 特征头、带上 WebView 现有
 * Cookie，再把 [WebSpoofKit.documentStartScript] 注入到 HTML 的 `<head>` 后，
 * 把响应 Set-Cookie 交回 WebView。
 *
 * 只拦主文档（登录表单的 POST / 后续 XHR 仍走 WebView 原生栈），把影响面压到最小。
 */
class WebSpoofInterceptor(
    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .build(),
) {

    data class Document(
        val body: ByteArray,
        val mimeType: String,
        /** 从 Content-Type 解析出的字符集（如 utf-8 / gb2312），交给 WebView 正确解码中文。 */
        val charset: String,
        val setCookies: List<String>,
    )

    /**
     * 重新请求主文档并注入脚本。任何异常都返回 null——调用方据此放行给 WebView
     * 原生加载，保证"伪装失败也不影响登录"。
     *
     * @param url 主文档 URL
     * @param headers WebView 传来的原始请求头（会按 [WebSpoofKit.shouldDropHeader] 过滤）
     * @param cookieHeader 从 CookieManager 读取的当前域 Cookie（原样带上）
     * @param script 要注入的伪装脚本
     */
    fun fetch(
        url: String,
        headers: Map<String, String>,
        cookieHeader: String,
        script: String,
        extraHeaders: Map<String, String> = emptyMap(),
    ): Document? = try {
        val builder = Request.Builder().url(url)
        headers.forEach { (k, v) ->
            if (!WebSpoofKit.shouldDropHeader(k) && v.isNotBlank()) {
                builder.header(k, v)
            }
        }
        // v0.29：用伪装后的 Client Hints 覆盖（先 drop 再 add，避免重复头）
        extraHeaders.forEach { (k, v) -> builder.header(k, v) }
        if (cookieHeader.isNotBlank()) builder.header("Cookie", cookieHeader)

        client.newCall(builder.build()).execute().use { resp ->
            val raw = resp.body?.bytes() ?: return null
            val contentType = resp.header("Content-Type") ?: "text/html"
            val mime = contentType.substringBefore(";").trim().ifBlank { "text/html" }
            // charset 只影响 WebView 如何解码字节；注入的脚本是纯 ASCII，
            // 在 UTF-8 / GBK 下都是合法字节，不会因转码而破坏。
            val charset = Regex("charset=([\\w-]+)", RegexOption.IGNORE_CASE)
                .find(contentType)?.groupValues?.getOrNull(1) ?: "utf-8"
            val setCookies = resp.headers("Set-Cookie")
            val body = if (mime.contains("html", ignoreCase = true)) {
                WebSpoofKit.injectIntoHtml(raw, script)
            } else {
                raw
            }
            Document(body, mime, charset, setCookies)
        }
    } catch (_: IOException) {
        null
    } catch (_: IllegalArgumentException) {
        null
    }
}
