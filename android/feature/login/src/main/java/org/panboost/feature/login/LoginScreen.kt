package org.panboost.feature.login

import android.annotation.SuppressLint
import android.util.Log
import android.webkit.ConsoleMessage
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
import org.panboost.core.network.CredentialVerifier
import org.panboost.core.network.WebSpoofKit
import org.panboost.core.ui.design.AppTheme

/**
 * 通用网盘登录屏。
 *
 * v0.38：登录页就是一整块全屏 WebView——尺寸完全由系统 insets 动态决定
 * （fillMaxSize + statusBars padding），不再用硬编码顶栏/卡片/按钮去二次渲染。
 *
 * v0.43：凭证采集从「onPageFinished 单次采集」升级为云析（YunX）验证过的
 * 「轮询自动检测」架构——游客基线闸门 + 稳定采样 + 真实网络校验 + 校验节流。
 * 关键：只有服务端账号接口确认凭证有效才返回账号页，根治「显示已登录但下载无效」
 * 与游客/中间态 Cookie 被误存。校验由 ViewModel 的 suspend 方法执行。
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
        verifying = uiState.verifying,
        onCookie = { viewModel.onLoginCookie(it) },
        onToken = { viewModel.onLoginToken(it) },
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
    verifying: Boolean = false,
    onCookie: suspend (String) -> CredentialVerifier.VerifyResult = { CredentialVerifier.VerifyResult.invalid("noop") },
    onToken: suspend (String) -> CredentialVerifier.VerifyResult = { CredentialVerifier.VerifyResult.invalid("noop") },
) {
    val context = LocalContext.current
    // v0.41：按网盘动态选反指纹档位——只切换「呈现档位」，不动手机 IP 与设备真值。
    val spoofProfile = remember(panKey) { WebSpoofKit.profileFor(panKey) }
    val loginUa = remember(panKey) {
        WebSpoofKit.userAgentFor(spoofProfile, mobileLikeUa(context))
    }
    var webView by remember { mutableStateOf<WebView?>(null) }

    // v0.43：轮询自动检测（云析架构）——游客基线 + 稳定采样 + 校验节流 + 失败凭证去重。
    // 登录页已经 loggedIn 时轮询会随 Composable 离开而取消。
    LaunchedEffect(panKey, webView, tokenPan) {
        val view = webView ?: return@LaunchedEffect
        val pollMs = 1_500L
        val validateThrottleMs = 5_000L
        val sameCredentialRetryMs = 10_000L
        val stableTarget = if (panKey == "baidu") 2 else 1 // 百度 BDUSS 先到、STOKEN 后到——要连续 2 次

        var guestBaseline: String? = null       // 页面刚打开时的游客凭证
        var baselineReady = false               // 基线是否已记录（首次采样）
        var lastCandidate = ""
        var stableCount = 0
        var lastValidateTs = 0L
        var lastFailedCredential = ""
        var lastFailedTs = 0L

        while (true) {
            delay(pollMs)
            val v = webView ?: continue
            if (verifying) continue // 校验在途：暂停采样，避免并发重复写库

            // 采样候选凭证：Cookie 型读 CookieManager，Token 型读 storage
            val candidate = if (tokenPan) {
                captureTokenSync(v, panKey)
            } else {
                collectCookie(collectDomains).orEmpty()
            }
            if (candidate.isBlank()) continue

            // 游客基线闸门：第一次采到的凭证记为基线（可能只是游客态），
            // 后续必须与基线不同才认为「登录动作发生」。
            if (!baselineReady) {
                guestBaseline = candidate
                baselineReady = true
                Log.i(TAG, "[$panKey] 游客基线已记录（${candidate.length} 字）")
                continue
            }
            if (candidate == guestBaseline) continue
            // 廉价预检：Cookie 型要求特征键齐全（不发网络请求）
            if (!tokenPan && authKeys.isNotEmpty() &&
                !authKeys.all { candidate.contains("$it=", ignoreCase = true) }
            ) continue

            // 稳定采样：同一份凭证连续出现 N 次才校验
            if (candidate == lastCandidate) stableCount++ else {
                lastCandidate = candidate
                stableCount = 1
            }
            if (stableCount < stableTarget) continue

            val now = System.currentTimeMillis()
            // 同份凭证刚校验失败过：等凭证变化或超时再试
            if (candidate == lastFailedCredential && now - lastFailedTs < sameCredentialRetryMs) continue
            // 校验节流
            if (now - lastValidateTs < validateThrottleMs) continue
            lastValidateTs = now

            Log.i(TAG, "[$panKey] 候选凭证稳定 ${stableCount} 次，提交真实校验（${candidate.length} 字）")
            val result = if (tokenPan) onToken(candidate) else onCookie(candidate)
            if (result.ok) {
                Log.i(TAG, "[$panKey] 校验通过：${result.detail}——返回账号页")
                return@LaunchedEffect
            }
            // 中间态/无效：记下继续轮询；conclusive=false（网络异常）也走这条，允许重试
            lastFailedCredential = candidate
            lastFailedTs = System.currentTimeMillis()
            Log.w(TAG, "[$panKey] 校验未通过（${result.detail}, conclusive=${result.conclusive}）")
        }
    }

    // 全屏 WebView：只消费状态栏高度。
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
                    // v0.41：settings 层反指纹，按档位动态对齐——只动 settings，不注入
                    // documentStartScript、不改 navigator.webdriver/screen（v0.33 实证会触发风控）。
                    // v0.43：UA 内核版本对齐（云析实证）——把 UA 的 Chrome 大版本改成内核真实版本，
                    // 避免「UA 说 131、内核 155」的矛盾指纹被风控降分；client hints 同步对齐。
                    WebViewSpoofSetup.apply(
                        settings, spoofProfile, loginUa,
                        WebViewSpoofSetup.engineChromeMajor(context),
                    )
                    // 视口按档位配套：桌面档宽视口+缩放，移动档原生视口；不注入 width=520。
                    val desktop = spoofProfile == WebSpoofKit.Profile.DESKTOP
                    settings.useWideViewPort = desktop
                    settings.loadWithOverviewMode = desktop
                    if (desktop) {
                        settings.setSupportZoom(true)
                        settings.builtInZoomControls = true
                        settings.displayZoomControls = false
                    }
                    CookieManager.getInstance().setAcceptCookie(true)
                    CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
                    // v0.43：诊断日志——页面内部 JS/XHR 失败是登录失败真因，WebViewClient 看不到。
                    webChromeClient = object : WebChromeClient() {
                        override fun onConsoleMessage(message: ConsoleMessage): Boolean {
                            if (message.messageLevel() == ConsoleMessage.MessageLevel.WARNING ||
                                message.messageLevel() == ConsoleMessage.MessageLevel.ERROR
                            ) {
                                Log.w(
                                    TAG,
                                    "[$panKey] console[${message.messageLevel()}] " +
                                        "${message.sourceId()}:${message.lineNumber()} " +
                                        message.message().take(200),
                                )
                            }
                            return super.onConsoleMessage(message)
                        }
                    }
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
                                val code = try { error.errorCode } catch (_: Exception) { -1 }
                                Log.w(TAG, "[$panKey] page_error code=$code $desc ${request.url}")
                                val tip = if (code == -102 || desc.contains("CLEARTEXT", ignoreCase = true)) {
                                    "登录页含不安全链接被拦截，请更新到最新版；仍失败请在账号页用「粘贴」登录"
                                } else {
                                    "页面加载失败${if (desc.isBlank()) "" else "（$desc）"}，请检查网络后重试"
                                }
                                Toast.makeText(ctx, tip, Toast.LENGTH_LONG).show()
                            }
                        }

                        override fun onPageFinished(view: WebView, url: String?) {
                            super.onPageFinished(view, url)
                            Log.i(TAG, "[$panKey] page_finished $url")
                            if (panKey == "baidu") {
                                checkBaiduRisk(view) { msg ->
                                    if (msg.isNotEmpty()) Toast.makeText(ctx, msg, Toast.LENGTH_LONG).show()
                                }
                            }
                            // v0.43：不再在 onPageFinished 直接采集——统一交给上面的轮询做
                            // （游客基线/稳定采样/真实校验都在轮询里）。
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

private const val TAG = "PanBoost-Login"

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
 * Token 型网盘同步采集：扫 localStorage + sessionStorage 全部键值，原样 JSON 回传。
 * 轮询里同步调用——evaluateJavascript 的回调在 WebView 线程，这里用一个简洁的
 * 阻塞等待把它转成同步（轮询已经在后台协程里，阻塞不卡 UI）。
 */
private fun captureTokenSync(view: WebView, panKey: String): String {
    var result = ""
    val latch = java.util.concurrent.CountDownLatch(1)
    view.evaluateJavascript(TOKEN_SCAN_JS) { raw ->
        val payload = raw?.trim()?.trim('"') ?: ""
        result = if (payload.isNotBlank() && payload != "{}" && payload != "\"{}\"") payload else ""
        latch.countDown()
    }
    try {
        latch.await(2, java.util.concurrent.TimeUnit.SECONDS)
    } catch (_: InterruptedException) {
        Thread.currentThread().interrupt()
    }
    return result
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
 * 去掉 `; wv`（WebView 标记）、` Version/4.0` 与 Build 号，保留真实内核版本。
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
        )
    }
}
