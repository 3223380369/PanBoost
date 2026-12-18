package org.panboost.feature.login

import android.annotation.SuppressLint
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import org.panboost.core.network.WebSpoofKit
import androidx.compose.foundation.layout.Arrangement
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
            val guide = remember(panKey) { LoginGuide.guideFor(panKey) }
            val localContext = LocalContext.current
            // v0.36：官方登录页在 WebView 里常常白屏 / 只给「打开 APP」/ SPA 空壳
            //（阿里 sign-in 是 gzip SPA、蓝奏是 JS 跳转壳），用户点进来看不到登录入口。
            // 把「用系统浏览器登录」做成顶部主入口——浏览器环境完整、能过风控，
            // 登录成功后回本页粘贴凭证（或自动回填）。WebView 仅作辅助。
            val openOfficial: () -> Unit = {
                guide.officialUrl?.let { url ->
                    runCatching {
                        localContext.startActivity(
                            android.content.Intent(
                                android.content.Intent.ACTION_VIEW,
                                android.net.Uri.parse(url),
                            ).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK),
                        )
                    }
                }
            }
            androidx.compose.material3.Surface(
                shape = RoundedCornerShape(Metrics.tile),
                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = Metrics.screenPad, vertical = 4.dp),
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = Metrics.cardInner, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(Metrics.gapSmall),
                ) {
                    Text(
                        guide.subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                        maxLines = 2,
                    )
                    if (guide.officialUrl != null) {
                        androidx.compose.material3.Button(
                            onClick = openOfficial,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text("用系统浏览器登录 $panName（推荐）")
                        }
                    }
                }
            }
            var webView by remember { mutableStateOf<WebView?>(null) }
            // v0.32 登录页纯净化：用真实移动 UA + device-width 视口，零脚本注入、
            // 零 UA metadata 伪装。原因（真机截图证实）：桌面 UA + width=520 强制
            // 视口把官方登录页塞进窄视口，验证码/滑块/二维码被挤压残缺；
            // documentStartScript 改 navigator.webdriver / screen 又触发风控。
            // 官方登录页只需原生完整渲染，让它自己的验证组件正常工作。
            val loginUa = remember(panKey) { mobileLikeUa(localContext) }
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
                        captureToken(view, panKey) { raw ->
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
                    .padding(horizontal = Metrics.screenPad, vertical = 2.dp)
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
                            // v0.32：登录页不伪装桌面、不改 UA metadata、不改视口宽度——
                            // 只设一个干净的移动 UA（去掉 wv/Version），页面按设备宽度原生
                            // 渲染，验证条/滑块/二维码才能完整显示。
                            settings.userAgentString = loginUa
                            // v0.33：迅雷登录页是「左营销图 + 右登录表单」的桌面双栏布局，
                            // 窄视口下右栏被挤出屏外（真机截图：只剩右边一小块、划不到中间）。
                            // 仅对迅雷恢复宽视口 + 整体缩放，让双栏完整显示且可操作；
                            // 其余网盘仍按设备宽度原生渲染，避免污染验证控件。
                            val wideViewport = panKey == "xunlei"
                            settings.useWideViewPort = wideViewport
                            settings.loadWithOverviewMode = wideViewport
                            if (wideViewport) {
                                settings.setSupportZoom(true)
                                settings.builtInZoomControls = true
                                settings.displayZoomControls = false
                            }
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
                                    // v0.32：不再注入任何指纹/渲染脚本——那会污染官方登录页的
                                    // DOM/CSS，导致验证条、滑块、二维码显示残缺并触发风控。
                                    // 只保留只读的令牌扫描与百度风险提示（不改页面）。
                                    if (panKey == "baidu") checkBaiduRisk(view) { msg ->
                                        riskHint = msg
                                    }
                                    if (tokenPan) {
                                        captureToken(view, panKey) { raw ->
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
                        captureToken(view, panKey) { raw ->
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
                Text("粘贴凭证回填 · ${guide.pasteLabel}")
            }
            // v0.36：官网入口已提到顶部主按钮，这里不再重复。
            if (showPaste) {
                AlertDialog(
                    onDismissRequest = { showPaste = false },
                    title = { Text("手动粘贴$panName 凭证") },
                    text = {
                        androidx.compose.foundation.layout.Column {
                            Text(guide.pasteHint, style = MaterialTheme.typography.bodySmall)
                            OutlinedTextField(
                                value = pasteValue,
                                onValueChange = { pasteValue = it },
                                label = { Text(guide.pasteLabel) },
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
private fun captureToken(view: WebView, panKey: String, onResult: (String) -> Unit) {
    view.evaluateJavascript(TOKEN_SCAN_JS) { raw ->
        val payload = raw?.trim()?.trim('"') ?: ""
        // v0.31：按网盘特征键判定，不再用笼统的 contains("token")——
        // 迅雷写的是 credentials_<clientId>（无 "token" 字样），此前永远抓不到。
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
