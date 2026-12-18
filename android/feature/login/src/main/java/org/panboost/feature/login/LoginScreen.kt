package org.panboost.feature.login

import android.annotation.SuppressLint
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.webkit.WebResourceResponse
import java.io.ByteArrayInputStream
import org.panboost.core.network.WebSpoofInterceptor
import org.panboost.core.network.WebSpoofKit
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Login
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.TextButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.draw.clip
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import kotlinx.coroutines.delay
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import org.panboost.core.ui.design.AppTheme
import org.panboost.core.ui.design.AppTopBar
import org.panboost.core.ui.design.BrandGradient
import org.panboost.core.ui.design.GradientHeroCard
import org.panboost.core.ui.design.Metrics
import org.panboost.core.ui.design.SoftCard
import org.panboost.core.ui.design.PrimaryButton
import org.panboost.core.ui.design.WavyProgressIndeterminate
import androidx.compose.ui.graphics.Color

/**
 * 通用网盘登录屏 —— 卡片式重构。
 *
 * 多域合并采集 Cookie（登录页 host 优先 + PanCatalog 全域），
 * 同键以更精确域覆盖。保留全部采集逻辑，仅精致化 UI。
 */
@Composable
fun LoginScreen(
    onLoggedIn: () -> Unit,
    viewModel: LoginViewModel = hiltViewModel(),
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) { viewModel.checkExistingLogin() }
    LaunchedEffect(uiState.loggedIn) {
        if (uiState.loggedIn) onLoggedIn()
    }
    LoginScreenContent(
        panName = viewModel.pan.name,
        panKey = viewModel.pan.key,
        loginUrl = viewModel.pan.loginUrl,
        homeUrl = viewModel.pan.homeUrl,
        collectDomains = viewModel.pan.domains + loginHost(viewModel.pan.loginUrl),
        authKeys = viewModel.pan.authKeys,
        tokenPan = viewModel.pan.tokenKeys.isNotEmpty(),
        loading = uiState.loading,
        onCookie = viewModel::onLoginCookie,
        onToken = viewModel::onLoginToken,
        onManualCredential = viewModel::onManualCredential,
    )
}

/** 登录页 host（夸克 = pan.quark.cn）。 */
private fun loginHost(loginUrl: String): String = try {
    android.net.Uri.parse(loginUrl).host ?: ""
} catch (_: Exception) {
    ""
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
internal fun LoginScreenContent(
    panName: String,
    panKey: String = "",
    loginUrl: String,
    homeUrl: String = "",
    collectDomains: List<String>,
    authKeys: List<String>,
    tokenPan: Boolean = false,
    loading: Boolean,
    onCookie: (String) -> Unit,
    onToken: (String) -> Unit = {},
    onManualCredential: (String) -> Boolean = { false },
) {
    Scaffold(
        topBar = { AppTopBar(title = "登录 $panName") },
        containerColor = Color.Transparent,
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
        ) {
            if (loading) {
                WavyProgressIndeterminate(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(Metrics.pill)),
                )
            }
            GradientHeroCard(
                title = "登录 $panName",
                subtitle = when {
                    panKey == "alipan" ->
                        "滑块反复失败就点页面上的「扫码登录」，用手机阿里云盘扫码；令牌自动入库"
                    panKey == "xunlei" ->
                        "在下方页面登录，登录态自动入库；若只看到「打开 APP」，请点页面里的网页登录入口"
                    tokenPan -> "在下方页面登录，登录态（令牌）自动入库，完成后点下方按钮"
                    authKeys.isEmpty() -> "在下方页面登录，保存网页 Cookie 供下载尝试"
                    else -> "支持验证码 / 短信 / 扫码登录，完成后点下方按钮"
                },
                icon = Icons.Filled.Login,
                gradient = BrandGradient.primary,
                modifier = Modifier.padding(horizontal = Metrics.screenPad, vertical = Metrics.gapSmall),
            )
            var webView by remember { mutableStateOf<WebView?>(null) }
            // v0.28：按网盘选伪装档位，预生成 UA / 注入脚本 / 主文档拦截器。
            // 目标：让页面 JS 与服务端看到的都是"真实桌面 Chrome"画像，
            // 消除 v0.24 只改 UA 导致的"UA=桌面、Client Hints=安卓"矛盾指纹。
            val spoofProfile = remember(panKey) { WebSpoofKit.profileFor(panKey) }
            val localContext = LocalContext.current
            val spoofUa = remember(panKey) {
                WebSpoofKit.userAgentFor(spoofProfile, mobileLikeUa(localContext))
            }
            val spoofScript = remember(panKey) {
                WebSpoofKit.documentStartScript(spoofProfile, spoofUa)
            }
            val spoofInterceptor = remember { WebSpoofInterceptor() }
            // v0.24：百度登录页风控提示（检测到"环境存在风险"时给出可操作的兜底指引）
            var riskHint by remember { mutableStateOf("") }
            // v0.27：Token 型网盘不能只靠 onPageFinished 扫一次——
            // 123/迅雷/阿里都是登录后 SPA 才把令牌写进 localStorage，
            // 页面不一定重载。改为每 1.2 秒轮询，命中即停。
            var tokenCaptured by remember { mutableStateOf(false) }
            if (tokenPan) {
                LaunchedEffect(tokenCaptured) {
                    if (tokenCaptured) return@LaunchedEffect
                    while (true) {
                        delay(1_200)
                        val view = webView ?: continue
                        captureToken(view) { raw ->
                            if (raw.isNotEmpty()) {
                                tokenCaptured = true
                                onToken(raw)
                            }
                        }
                    }
                }
            }
            androidx.compose.material3.Surface(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(horizontal = Metrics.screenPad, vertical = Metrics.gapSmall)
                    .clip(RoundedCornerShape(Metrics.card)),
                shape = RoundedCornerShape(Metrics.card),
                color = MaterialTheme.colorScheme.surface,
                border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            ) {
                AndroidView(
                    factory = { context ->
                        WebView(context).apply {
                            settings.javaScriptEnabled = true
                            settings.domStorageEnabled = true
                            settings.databaseEnabled = true
                            settings.javaScriptCanOpenWindowsAutomatically = true
                            settings.setSupportMultipleWindows(false)
                            // v0.30：settings 层统一 UA + UA metadata + X-Requested-With
                            // allow-list（同一份 spoofUa/档位）。相比 v0.29 只在主文档重发
                            // 时改 Client Hints，这里覆盖 WebView 自身发出的 XHR/iframe，
                            // 消除「UA=Windows、Client Hints=Android」的矛盾指纹。
                            WebViewSpoofSetup.apply(settings, spoofProfile, spoofUa)
                            settings.useWideViewPort = true
                            settings.loadWithOverviewMode = true
                            CookieManager.getInstance().setAcceptCookie(true)
                            // 登录域（passport）与网盘域（pan）跨子域共享
                            // Cookie——不放开第三方 Cookie，BDUSS 可能写不进去
                            CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
                            // 部分登录页会探测 window.chrome / 弹窗能力
                            webChromeClient = WebChromeClient()
                            // v0.10：登录凭证齐了先跳网盘主页让会话 Cookie
                            //（百度 STOKEN 等）落定，再采集入库
                            var settled = false
                            webViewClient = object : WebViewClient() {
                                /**
                                 * v0.28：主文档 GET 用 OkHttp 重发——剥掉 WebView
                                 * 强制注入的 X-Requested-With（服务端判 WebView 的
                                 * 头号指纹），并把伪装脚本注入到 <head> 最前面，
                                 * 早于页面任何风控脚本执行。POST / XHR 不拦，避免
                                 * 破坏登录表单提交；失败则放行给 WebView 原生加载。
                                 */
                                override fun shouldInterceptRequest(
                                    view: WebView,
                                    request: WebResourceRequest,
                                ): WebResourceResponse? {
                                    if (request.method != "GET" || !request.isForMainFrame) return null
                                    val url = request.url?.toString().orEmpty()
                                    if (!url.startsWith("https://")) return null
                                    val cookie = CookieManager.getInstance().getCookie(url).orEmpty()
                                    val doc = spoofInterceptor.fetch(
                                        url = url,
                                        headers = request.requestHeaders.orEmpty(),
                                        cookieHeader = cookie,
                                        script = spoofScript,
                                        extraHeaders = WebSpoofKit.clientHintHeaders(spoofProfile, spoofUa),
                                    ) ?: return null
                                    // 服务端下发的 Set-Cookie 交回 WebView，保持登录态
                                    doc.setCookies.forEach { sc ->
                                        runCatching { CookieManager.getInstance().setCookie(url, sc) }
                                    }
                                    return WebResourceResponse(
                                        doc.mimeType,
                                        doc.charset,
                                        ByteArrayInputStream(doc.body),
                                    )
                                }

                                /**
                                 * v0.25：移动 UA 下百度页面会尝试拉起百度 App
                                 *（baiduboxapp://、bdpan://、intent:// 等），
                                 * WebView 默认对未知 scheme 直接渲染错误页
                                 *「网页无法打开（net::ERR_UNKNOWN_URL_SCHEME）」。
                                 * 这里拦掉非 http(s) 跳转，留在当前页继续网页登录。
                                 */
                                override fun shouldOverrideUrlLoading(
                                    view: WebView,
                                    request: WebResourceRequest,
                                ): Boolean {
                                    val u = request.url?.toString().orEmpty()
                                    if (u.startsWith("http://") || u.startsWith("https://")) return false
                                    return true
                                }

                                /** v0.25：主框架加载失败时给出可读原因，而不是白屏。 */
                                override fun onReceivedError(
                                    view: WebView,
                                    request: WebResourceRequest,
                                    error: WebResourceError,
                                ) {
                                    super.onReceivedError(view, request, error)
                                    if (request.isForMainFrame) {
                                        val desc = error.description?.toString().orEmpty()
                                        riskHint = "页面加载失败${if (desc.isBlank()) "" else "（$desc）"}——请检查网络后重试"
                                    }
                                }

                                override fun onPageFinished(view: WebView, url: String?) {
                                    super.onPageFinished(view, url)
                                    // v0.30：修补登录页在 WebView 里的渲染（0 高 body 白屏、
                                    // 桌面布局被压窄、SSO iframe 裁切）——对齐 YunX 实证。
                                    view.evaluateJavascript(
                                        WebSpoofKit.renderFixScript(spoofProfile), null,
                                    )
                                    if (panKey == "baidu") checkBaiduRisk(view) { msg ->
                                        riskHint = msg
                                    }
                                    if (tokenPan) {
                                        captureToken(view) { raw ->
                                            if (raw.isNotEmpty()) onToken(raw)
                                        }
                                        return@onPageFinished
                                    }
                                    val cookie = collectCookie(collectDomains)
                                    val complete = authKeys.isNotEmpty() && cookie != null &&
                                        authKeys.all { cookie.contains("$it=", ignoreCase = true) }
                                    if (!complete) return@onPageFinished
                                    // v0.27：天翼移动登录页登录后若跳去 cloud.189.cn/web/
                                    // 会变成「下载客户端」页——停在移动站采 Cookie 即可
                                    if (panKey != "tianyi" && !settled && homeUrl.isNotBlank() &&
                                        !view.url.orEmpty().startsWith(homeUrl.removeSuffix("/"))
                                    ) {
                                        settled = true
                                        view.loadUrl(homeUrl)
                                        return@onPageFinished
                                    }
                                    onCookie(cookie)
                                }
                            }
                            webView = this
                            loadUrl(loginUrl)
                        }
                    },
                    modifier = Modifier.fillMaxSize(),
                )
            }
            var manualHint by remember { mutableStateOf("") }
            // v0.30：服务端风控（滑块/非正确来源/打开APP）在 WebView 内无解，
            // 与所有公开项目一致提供「浏览器登录后粘贴凭证」兜底通路。
            var showPaste by remember { mutableStateOf(false) }
            var pasteValue by remember { mutableStateOf("") }
            PrimaryButton(
                onClick = {
                    if (tokenPan) {
                        val view = webView
                        if (view == null) {
                            manualHint = "页面尚未就绪——请稍候再点"
                            return@PrimaryButton
                        }
                        captureToken(view) { raw ->
                            if (raw.isNotEmpty()) {
                                onToken(raw)
                            } else {
                                manualHint = "未检测到登录令牌——请先在页面完成登录再点此按钮"
                            }
                        }
                        return@PrimaryButton
                    }
                    val cookie = collectCookie(collectDomains)
                    val complete = cookie != null && (
                            authKeys.isEmpty() ||
                                    authKeys.all { cookie!!.contains("$it=", ignoreCase = true) }
                            )
                    if (complete) {
                        onCookie(cookie!!)
                    } else {
                        manualHint = "未检测到完整登录凭证（${authKeys.joinToString("/")}）——请先在页面完成登录再点此按钮"
                    }
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = Metrics.screenPad, vertical = Metrics.gapSmall),
            ) {
                Text("我已完成登录")
            }
            TextButton(
                onClick = { showPaste = true },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = Metrics.screenPad),
            ) {
                Text(if (tokenPan) "粘贴令牌 / Cookie（登录页打不开时）" else "粘贴 Cookie（登录页打不开时）")
            }
            if (showPaste) {
                AlertDialog(
                    onDismissRequest = { showPaste = false },
                    title = { Text("手动粘贴$panName 凭证") },
                    text = {
                        androidx.compose.foundation.layout.Column {
                            Text(
                                if (tokenPan) {
                                    "在系统浏览器登录 $panName 后，复制令牌或完整 Cookie 粘贴到下方。"
                                } else {
                                    "在系统浏览器登录 $panName 后，复制完整 Cookie 串粘贴到下方。"
                                },
                                style = MaterialTheme.typography.bodySmall,
                            )
                            OutlinedTextField(
                                value = pasteValue,
                                onValueChange = { pasteValue = it },
                                label = { Text(if (tokenPan) "令牌 / Cookie" else "完整 Cookie 串") },
                                modifier = Modifier.fillMaxWidth(),
                                minLines = 3,
                                maxLines = 6,
                            )
                        }
                    },
                    confirmButton = {
                        TextButton(onClick = {
                            val ok = onManualCredential(pasteValue)
                            showPaste = !ok
                            if (!ok) manualHint = "凭证格式无法识别，请检查后重试"
                            else pasteValue = ""
                        }) { Text("保存") }
                    },
                    dismissButton = {
                        TextButton(onClick = { showPaste = false }) { Text("取消") }
                    },
                )
            }
            if (riskHint.isNotEmpty()) {
                Text(
                    text = riskHint,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.padding(horizontal = Metrics.screenPad, vertical = 4.dp),
                )
            }
            if (manualHint.isNotEmpty()) {
                Text(
                    text = manualHint,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.padding(horizontal = Metrics.screenPad, vertical = 4.dp),
                )
            }
        }
    }
}

/**
 * 多域 Cookie 合并采集。
 * 顺序：PanCatalog domains 先、登录页 host 最后（更精确域的值覆盖同键）。
 */
private fun collectCookie(domains: List<String>): String? {
    val cm = CookieManager.getInstance()
    val merged = linkedMapOf<String, String>()
    for (d in domains) {
        if (d.isBlank()) continue
        val raw = try {
            cm.getCookie("https://$d")
        } catch (_: Exception) {
            null
        } ?: continue
        for (kv in raw.split(";")) {
            val k = kv.substringBefore("=").trim()
            val v = kv.substringAfter("=").trim()
            if (k.isNotEmpty() && v.isNotEmpty()) merged[k] = v
        }
    }
    return if (merged.isEmpty()) null
        else merged.entries.joinToString("; ") { "${it.key}=${it.value}" }
}

/**
 * Token 型网盘采集（v0.4）：扫 localStorage + sessionStorage 全部键值，
 * 原样 JSON 回传，由 ViewModel/TokenKit 按网盘解析（阿里 token /
 * 迅雷 credentials_* / 123 authorToken——键名解析参考 GeZi 下载器）。
 */
private fun captureToken(view: WebView, onResult: (String) -> Unit) {
    view.evaluateJavascript(TOKEN_SCAN_JS) { raw ->
        val payload = raw?.trim()?.trim('"') ?: ""
        if (payload.isNotEmpty() && payload != "null" && payload.contains("token")) {
            onResult(payload)
        } else {
            onResult("")
        }
    }
}

/** 通用 storage 扫描脚本：返回键值平面对象 JSON。 */
private const val TOKEN_SCAN_JS = """
(function(){
  try{
    var out={};
    var stores=['localStorage','sessionStorage'];
    for(var si=0;si<stores.length;si++){
      var s=window[stores[si]];
      if(!s) continue;
      for(var i=0;i<s.length;i++){
        var k=s.key(i)||'';
        var lk=k.toLowerCase();
        if(lk.indexOf('token')>=0||lk.indexOf('credential')>=0||
           lk.indexOf('captcha')>=0||k==='deviceid'||k==='current_sub'){
          try{out[k]=s.getItem(k);}catch(e){}
        }
      }
    }
    try{
      var c=document.cookie||'';
      var m=c.match(/deviceid=[^;]+/);
      if(m) out.cookie_deviceid=m[0].split('=')[1];
    }catch(e){}
    return JSON.stringify(out);
  }catch(e){ return '{}'; }
})()
"""

/**
 * v0.24：把 WebView 默认 UA 洗成"普通手机 Chrome"。
 *
 * 默认 UA 形如：
 * `Mozilla/5.0 (Linux; Android 14; Pixel 8 Build/xxx; wv) AppleWebKit/537.36
 *  (KHTML, like Gecko) Version/4.0 Chrome/131.0.6778.135 Mobile Safari/537.36`
 * 去掉 `; wv`（WebView 标记）、` Version/4.0` 与 Build 号，保留真实
 * 内核版本——这样 UA 与引擎的 Sec-CH-UA / navigator.platform 一致，
 * 不再出现"桌面 UA + 安卓内核"的矛盾指纹。
 */
private fun mobileLikeUa(context: android.content.Context): String {
    val def = runCatching { android.webkit.WebSettings.getDefaultUserAgent(context) }.getOrDefault("")
    val cleaned = org.panboost.core.network.BaiduShareKit.sanitizeWebViewUa(def)
    return cleaned.ifBlank {
        "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 " +
            "(KHTML, like Gecko) Chrome/130.0.0.0 Mobile Safari/537.36"
    }
}

/**
 * v0.24：识别百度登录风控页（"当前环境存在风险"/"安全验证"），
 * 给出可执行的兜底路径，而不是让用户对着一个验证页干等。
 */
private fun checkBaiduRisk(view: WebView, onRisk: (String) -> Unit) {
    view.evaluateJavascript(
        "(function(){var t=(document.body&&document.body.innerText)||'';return t.slice(0,500);})()"
    ) { raw ->
        val text = runCatching {
            org.json.JSONTokener(raw).nextValue() as? String
        }.getOrNull().orEmpty()
        val hit = text.contains("风险") || text.contains("安全验证") ||
            text.contains("环境异常") || text.contains("异常登录")
        onRisk(
            if (hit) {
                "百度提示当前登录环境存在风险。可先在手机百度 App 完成一次安全验证再回来登录；" +
                    "若仍被拦截，请用系统浏览器登录 pan.baidu.com 后，到「账号」页粘贴完整 Cookie。"
            } else {
                ""
            }
        )
    }
}

private val DESKTOP_UA =
    "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 " +
            "(KHTML, like Gecko) Chrome/124.0.0.0 Safari/537.36"

@Preview(showBackground = true)
@Composable
private fun LoginScreenPreview() {
    AppTheme {
        LoginScreenContent(
            panName = "夸克网盘",
            loginUrl = "https://pan.quark.cn/",
            collectDomains = listOf("quark.cn", "pan.quark.cn"),
            authKeys = listOf("__pus", "__puus"),
            loading = false,
            onCookie = {},
        )
    }
}
