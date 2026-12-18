package org.panboost.feature.login

import android.annotation.SuppressLint
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.viewinterop.AndroidView
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.delay
import org.panboost.core.network.WebSpoofKit
import org.panboost.core.ui.design.AppTheme

/**
 * 通用网盘登录屏。
 *
 * v0.38：登录页就是一整块全屏 WebView——尺寸完全由系统 insets 动态决定
 * （fillMaxSize + statusBars padding），不再用硬编码顶栏/卡片/按钮去二次
 * 渲染登录界面。此前叠加的 Compose 层把官方登录页挤占/遮挡，导致所有网盘
 * 都进不去。凭证回填全部在 WebView 回调与只读 JS 里完成，不占任何 UI。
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
    val context = LocalContext.current
    val loginUa = remember(panKey) { mobileLikeUa(context) }
    var webView by remember { mutableStateOf<WebView?>(null) }
    var tokenCaptured by remember { mutableStateOf(false) }

    // Token 型网盘：登录后 SPA 才把令牌写进 localStorage，页面不一定重载，
    // 每 1.2s 轮询一次；纯只读 JS，不碰页面 DOM、不影响渲染。
    if (tokenPan) {
        LaunchedEffect(tokenCaptured) {
            if (tokenCaptured) return@LaunchedEffect
            while (true) {
                delay(1_200)
                val view = webView ?: continue
                captureToken(view, panKey) { raw ->
                    if (raw.isNotEmpty()) {
                        tokenCaptured = true
                        onToken(raw)
                    }
                }
            }
        }
    }

    // 全屏 WebView：只消费状态栏高度（底部导航栏已由外层 innerPadding 处理）。
    // 页面上零 Compose 覆盖层——官方登录框、验证码、二维码、滑块由页面自身
    // 按设备宽度完整渲染，登录入口直接可见可点。
    Box(
        modifier = Modifier
            .fillMaxSize()
            .windowInsetsPadding(WindowInsets.statusBars),
    ) {
        AndroidView(
            factory = { ctx ->
                WebView(ctx).apply {
                    settings.javaScriptEnabled = true
                    settings.domStorageEnabled = true
                    settings.databaseEnabled = true
                    settings.javaScriptCanOpenWindowsAutomatically = true
                    settings.setSupportMultipleWindows(false)
                    // 干净的移动 UA（去掉 wv/Version 标记），页面按设备宽度原生渲染
                    settings.userAgentString = loginUa
                    // 视口宽度交给页面自己的 <meta viewport> 决定（动态适配），
                    // 不硬编码 useWideViewPort / width=520 之类参数。
                    settings.useWideViewPort = false
                    settings.loadWithOverviewMode = false
                    CookieManager.getInstance().setAcceptCookie(true)
                    CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
                    webChromeClient = WebChromeClient()
                    var settled = false
                    webViewClient = object : WebViewClient() {
                        override fun shouldOverrideUrlLoading(
                            view: WebView,
                            request: WebResourceRequest,
                        ): Boolean {
                            val u = request.url?.toString().orEmpty()
                            // 拦掉非 http(s)（baiduboxapp://、intent:// 等），留在网页登录
                            return !(u.startsWith("http://") || u.startsWith("https://"))
                        }

                        override fun onReceivedError(
                            view: WebView,
                            request: WebResourceRequest,
                            error: WebResourceError,
                        ) {
                            super.onReceivedError(view, request, error)
                            if (request.isForMainFrame) {
                                val desc = error.description?.toString().orEmpty()
                                Toast.makeText(
                                    ctx,
                                    "页面加载失败${if (desc.isBlank()) "" else "（$desc）"}，请检查网络后重试",
                                    Toast.LENGTH_LONG,
                                ).show()
                            }
                        }

                        override fun onPageFinished(view: WebView, url: String?) {
                            super.onPageFinished(view, url)
                            if (panKey == "baidu") {
                                checkBaiduRisk(view) { msg ->
                                    if (msg.isNotEmpty()) {
                                        Toast.makeText(ctx, msg, Toast.LENGTH_LONG).show()
                                    }
                                }
                            }
                            if (tokenPan) {
                                captureToken(view, panKey) { raw ->
                                    if (raw.isNotEmpty()) onToken(raw)
                                }
                                return@onPageFinished
                            }
                            val cookie = collectCookie(collectDomains)
                            if (cookie.isNullOrEmpty()) return@onPageFinished
                            val hit = authKeys.isEmpty() ||
                                authKeys.all { cookie.contains("$it=", ignoreCase = true) }
                            if (!hit) return@onPageFinished
                            // 凭证齐了先跳网盘主页让会话 Cookie 落定（百度 STOKEN 等）；
                            // 天翼例外——跳 PC 主页会变成「下载客户端」页。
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
 * Token 型网盘采集：扫 localStorage + sessionStorage 全部键值，
 * 原样 JSON 回传，由 ViewModel/TokenKit 按网盘解析。
 */
private fun captureToken(view: WebView, panKey: String, onResult: (String) -> Unit) {
    view.evaluateJavascript(TOKEN_SCAN_JS) { raw ->
        val payload = raw?.trim()?.trim('"') ?: ""
        onResult(if (WebSpoofKit.hasCredentialFor(panKey, payload)) payload else "")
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
           lk.indexOf('captcha')>=0||lk.indexOf('authorization')>=0||
           lk==='at'||lk==='deviceid'||lk==='current_sub'){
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
 * 把 WebView 默认 UA 洗成"普通手机 Chrome"。
 * 去掉 `; wv`（WebView 标记）、` Version/4.0` 与 Build 号，保留真实内核版本——
 * 这样 UA 与引擎的 Sec-CH-UA / navigator.platform 一致。
 */
private fun mobileLikeUa(context: android.content.Context): String {
    val def = runCatching { android.webkit.WebSettings.getDefaultUserAgent(context) }.getOrDefault("")
    val cleaned = org.panboost.core.network.BaiduShareKit.sanitizeWebViewUa(def)
    return cleaned.ifBlank {
        "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 " +
            "(KHTML, like Gecko) Chrome/130.0.0.0 Mobile Safari/537.36"
    }
}

/** 识别百度登录风控页，给出可执行的兜底提示（Toast，不占 UI）。 */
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
                "百度提示当前登录环境存在风险，可先在手机百度 App 完成一次安全验证再回来登录。"
            } else {
                ""
            }
        )
    }
}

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
