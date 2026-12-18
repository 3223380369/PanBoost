package org.panboost.core.network

/**
 * v0.28：WebView 环境伪装（反 WebView 指纹）。
 *
 * 背景：阿里 h5-sign 滑块、123 阿里云盾、迅雷/天翼的"打开 APP / 下载客户端"
 * 都是在页面脚本里检测「当前是否 WebView / 是否像真实桌面浏览器」后主动降级。
 * WebView 相对真实浏览器有几个无法靠改 UA 消除的指纹：
 *
 * 1. 所有请求都被系统强制加上 `X-Requested-With: <包名>`（服务端可见）；
 * 2. `navigator.userAgentData`（Client Hints）暴露 `platform=Android`、`mobile=true`，
 *    与伪装的桌面 UA（Windows）自相矛盾；
 * 3. `navigator.platform` 仍是 `Linux armv8l`；
 * 4. `window.chrome.runtime / loadTimes / csi` 缺失或不完整；
 * 5. `navigator.maxTouchPoints>0`、`webdriver` 等。
 *
 * 本对象只放**纯函数**（UA/脚本生成、HTML 注入、Header 判定），不依赖任何
 * Android 类，便于在 JVM 单测里覆盖；拦截与注入的 Android 侧 glue 在 LoginScreen。
 */
object WebSpoofKit {

    /** 伪装档位：桌面 Windows Chrome / 移动 Android Chrome。 */
    enum class Profile { DESKTOP, MOBILE }

    /** 统一的桌面 UA——与 JS 注入的 Client Hints 严格对齐（Chrome 131）。 */
    const val DESKTOP_UA: String =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 " +
            "(KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"

    /** 转发请求时必须剥掉的 WebView 指纹头 / 由我们重新生成的头。 */
    private val DROP_HEADERS = setOf(
        "x-requested-with", // WebView 硬编码的包名，最明显的 WebView 指纹
        "cookie",           // 由 CookieManager 统一注入，避免与旧值叠加
        "accept-encoding",  // 让 HttpURLConnection 走默认（不声明 gzip，省去二次解压）
        "host",
        "connection",
        "content-length",
        // v0.29：Client Hints 由我们按档位重写，先剥掉 WebView 的真实值——
        // 否则服务端从 Sec-CH-UA-Platform 仍读到 "Android"，与桌面 UA 矛盾。
        "sec-ch-ua",
        "sec-ch-ua-mobile",
        "sec-ch-ua-platform",
        "sec-ch-ua-full-version-list",
        "sec-ch-ua-platform-version",
        "sec-ch-ua-arch",
        "sec-ch-ua-bitness",
        "sec-ch-ua-model",
    )

    fun shouldDropHeader(name: String): Boolean = name.lowercase() in DROP_HEADERS

    /**
     * v0.29：生成网络层 Client Hints 请求头。
     *
     * 服务端可从 Sec-CH-UA / Sec-CH-UA-Mobile / Sec-CH-UA-Platform 直接读出
     * 真实 WebView 的平台（Android），即使 UA 被改成 Windows 也对不上。
     * 这里按档位强制重写，与 [documentStartScript] 里的 navigator.userAgentData
     * 保持同一套值，做到"JS 侧与网络侧口径一致"。
     */
    fun clientHintHeaders(profile: Profile, ua: String): Map<String, String> {
        val ver = Regex("Chrome/([0-9]+)").find(ua)?.groupValues?.getOrNull(1) ?: "131"
        val fullVer = Regex("Chrome/([0-9.]+)").find(ua)?.groupValues?.getOrNull(1) ?: "$ver.0.0.0"
        val brands = "\"Google Chrome\";v=\"$ver\", \"Chromium\";v=\"$ver\", \"Not_A Brand\";v=\"24\""
        val fullList = "\"Google Chrome\";v=\"$fullVer\", \"Chromium\";v=\"$fullVer\", \"Not_A Brand\";v=\"24.0.0.0\""
        return if (profile == Profile.DESKTOP) {
            mapOf(
                "Sec-CH-UA" to brands,
                "Sec-CH-UA-Mobile" to "?0",
                "Sec-CH-UA-Platform" to "\"Windows\"",
                "Sec-CH-UA-Full-Version-List" to fullList,
                "Sec-CH-UA-Platform-Version" to "\"15.0.0\"",
                "Sec-CH-UA-Arch" to "\"x86\"",
                "Sec-CH-UA-Bitness" to "\"64\"",
            )
        } else {
            mapOf(
                "Sec-CH-UA" to brands,
                "Sec-CH-UA-Mobile" to "?1",
                "Sec-CH-UA-Platform" to "\"Android\"",
                "Sec-CH-UA-Full-Version-List" to fullList,
                "Sec-CH-UA-Platform-Version" to "\"14.0.0\"",
                "Sec-CH-UA-Arch" to "\"arm\"",
                "Sec-CH-UA-Bitness" to "\"64\"",
            )
        }
    }

    /**
     * 按网盘选择伪装档位。百度/天翼走移动登录页 → 移动 UA（与 v0.24/v0.27 保持一致）；
     * 其余（阿里/迅雷/123/夸克/UC/蓝奏）走桌面 Chrome 伪装。
     */
    fun profileFor(panKey: String): Profile = when (panKey) {
        "baidu", "tianyi" -> Profile.MOBILE
        else -> Profile.DESKTOP
    }

    /** 生成实际使用的 UA：桌面档用固定 Windows UA；移动档清洗 WebView 默认 UA。 */
    fun userAgentFor(profile: Profile, rawMobileUa: String): String =
        if (profile == Profile.DESKTOP) DESKTOP_UA else sanitizeUa(rawMobileUa).ifBlank { DESKTOP_UA }

    /** 清洗 WebView 默认 UA 里的 wv / Version/4.0 / Build 号（与 BaiduShareKit 同规格）。 */
    fun sanitizeUa(raw: String): String {
        if (raw.isBlank()) return ""
        return raw
            .replace(Regex(""" Build/[^;)]+"""), "")
            .replace("; wv)", ")")
            .replace(" Version/4.0", "")
            .replace(Regex("""\s+\)"""), ")")
            .trim()
    }

    /**
     * 生成"文档最早期"注入的伪装脚本（ASCII only，便于按字节插入任意编码的 HTML）。
     *
     * 关键点：覆盖 navigator.userAgentData / platform / maxTouchPoints，补齐
     * window.chrome.runtime / loadTimes / csi，删除 webdriver——让页面 JS 读到的
     * 是一份与桌面 UA 自洽的真实 Chrome 画像。
     */
    fun documentStartScript(profile: Profile, ua: String): String {
        val desktop = profile == Profile.DESKTOP
        val platform = if (desktop) "Win32" else "Linux armv8l"
        val uaPlatform = if (desktop) "Windows" else "Android"
        val arch = if (desktop) "x86" else "arm"
        val bits = "64"
        val platformVersion = if (desktop) "15.0.0" else "14.0.0"
        val chromeVer = Regex("Chrome/([0-9]+)").find(ua)?.groupValues?.getOrNull(1) ?: "131"
        val mobile = if (desktop) "false" else "true"
        val touch = if (desktop) "0" else "5"
        // v0.29：WebGL 显卡画像与档位一致——桌面用 Intel 核显，移动用 ARM Mali，
        // 都不出现 "SwiftShader / Google SwiftShader"（软件渲染是 headless 判据）。
        val gpuVendor = if (desktop) "Google Inc. (Intel)" else "Google Inc. (ARM)"
        val gpuRenderer = if (desktop) {
            "ANGLE (Intel, Intel(R) UHD Graphics 620 Direct3D11 vs_5_0 ps_5_0, D3D11)"
        } else {
            "ANGLE (ARM, Mali-G78 MP14, OpenGL ES 3.2)"
        }
        return """
(function(){
var UA='$ua',PL='$platform',UP='$uaPlatform',MB=$mobile,CH='$chromeVer',AR='$arch',BT='$bits',PV='$platformVersion';
function def(o,k,v){try{Object.defineProperty(o,k,{configurable:true,get:function(){return v;}});}catch(e){try{o[k]=v;}catch(_){}}}
def(navigator,'platform',PL);
def(navigator,'appVersion',UA.replace('Mozilla/5.0 ',''));
def(navigator,'vendor','Google Inc.');
def(navigator,'language','zh-CN');
def(navigator,'languages',['zh-CN','zh','en']);
def(navigator,'maxTouchPoints',$touch);
def(navigator,'hardwareConcurrency',8);
def(navigator,'deviceMemory',8);
var brands=[{brand:'Chromium',version:CH},{brand:'Google Chrome',version:CH},{brand:'Not A(Brand',version:'99'}];
var full=[{brand:'Chromium',version:CH+'.0.0.0'},{brand:'Google Chrome',version:CH+'.0.0.0'}];
var uad=navigator.userAgentData;
if(!uad){uad={};def(navigator,'userAgentData',uad);}
def(uad,'brands',brands);def(uad,'mobile',MB);def(uad,'platform',UP);
def(uad,'getHighEntropyValues',function(){return Promise.resolve({architecture:AR,bitness:BT,brands:brands,fullVersionList:full,mobile:MB,model:'',platform:UP,platformVersion:PV,uaFullVersion:CH+'.0.0.0',wow64:false});});
if(!uad.toJSON){uad.toJSON=function(){return {brands:brands,mobile:MB,platform:UP};};}
if(!window.chrome){window.chrome={};}
if(!window.chrome.runtime){window.chrome.runtime={};}
if(!window.chrome.loadTimes){window.chrome.loadTimes=function(){var n=Date.now()/1000;return {commitLoadTime:n,connectionInfo:'h2',finishDocumentLoadTime:n,finishLoadTime:n,firstPaintTime:n,navigationType:'Other',npnNegotiatedProtocol:'h2',requestTime:n,startLoadTime:n,wasFetchedViaSpdy:true,wasNpnNegotiated:true};};}
if(!window.chrome.csi){window.chrome.csi=function(){var n=Date.now();return {onloadT:n,pageT:(window.performance&&performance.now)?performance.now():0,startE:n,tran:15};};}
try{delete navigator.webdriver;}catch(e){}
def(navigator,'webdriver',undefined);
var plugDefs=[['Chrome PDF Plugin','internal-pdf-viewer','Portable Document Format'],['Chrome PDF Viewer','mhjfbmdgcfjbbpaeojofohoefgiehjai',''],['Native Client','internal-nacl-plugin','']];
var plugs=plugDefs.map(function(d){return {name:d[0],filename:d[1],description:d[2],length:0};});
plugs.item=function(i){return plugs[i]||null;};plugs.namedItem=function(n){for(var i=0;i<plugs.length;i++){if(plugs[i].name===n){return plugs[i];}}return null;};
def(navigator,'plugins',plugs);
var mimes=[{type:'application/pdf',suffixes:'pdf',description:'Portable Document Format'},{type:'application/x-nacl',suffixes:'',description:'Native Client Executable'},{type:'application/x-pnacl',suffixes:'',description:'Portable Native Client Executable'}];
mimes.item=function(i){return mimes[i]||null;};mimes.namedItem=function(n){for(var i=0;i<mimes.length;i++){if(mimes[i].type===n){return mimes[i];}}return null;};
def(navigator,'mimeTypes',mimes);
var GPU_V='${gpuVendor}',GPU_R='${gpuRenderer}';
function hookGL(C){if(!C)return;var p=C.prototype;if(!p||!p.getParameter)return;var orig=p.getParameter;
p.getParameter=function(x){if(x===37445||x===7936){return GPU_V;}if(x===37446||x===7937){return GPU_R;}return orig.apply(this,arguments);};
var og=p.getExtension;if(og){p.getExtension=function(n){var e=og.apply(this,arguments);if(e&&String(n).toLowerCase().indexOf('debug_renderer_info')>=0){try{Object.defineProperty(e,'UNMASKED_VENDOR_WEBGL',{value:37445});Object.defineProperty(e,'UNMASKED_RENDERER_WEBGL',{value:37446});}catch(_){}}return e;};}}
hookGL(window.WebGLRenderingContext);hookGL(window.WebGL2RenderingContext);
def(screen,'colorDepth',24);def(screen,'pixelDepth',24);
if(!$mobile){def(screen,'width',1920);def(screen,'height',1080);def(screen,'availWidth',1920);def(screen,'availHeight',1040);def(window,'outerWidth',1920);def(window,'outerHeight',1080);}
})();
""".trim()

    }

    /**
     * 判断 storage 扫描回传的 JSON 是否含目标网盘的登录凭证键（v0.31）。
     * 不能用笼统的 contains("token")——迅雷写的是 credentials_<clientId>，无 "token" 字样。
     */
    fun hasCredentialFor(panKey: String, payload: String): Boolean {
        if (payload.isEmpty() || payload == "null") return false
        return when (panKey) {
            "alipan" -> payload.contains("\"token\"") || payload.contains("refresh_token")
            "xunlei" -> payload.contains("credentials") || payload.contains("access_token")
            // v0.33：123 登录后令牌可能落在 authorToken / authorization / token 等键，
            // 放宽命中条件；extractToken 侧已按多键取值。
            "pan123" -> payload.contains("authorToken", ignoreCase = true) ||
                payload.contains("authorization", ignoreCase = true) ||
                payload.contains("\"token\"", ignoreCase = true) ||
                payload.contains("author_token", ignoreCase = true)
            else -> payload.contains("token", ignoreCase = true)
        }
    }

    /**
     * 页面加载完成后注入的「渲染修补」脚本（对齐 YunX 桌面登录页实证）。
     *
     * 登录页在手机 WebView 里有三个共性坑，单靠改 UA 解决不了：
     * 1) CSS `html,body{height:100%}` 在 WebView 里被算成 0px + `overflow:hidden`
     *    → 整页（含登录框）被裁成一片空白；
     * 2) 桌面版布局按手机宽度（≈360px）会把登录框压成十几像素；
     * 3) 真正的登录表单常在 SSO iframe 里，iframe 宽度不足 →「获取验证码」被裁。
     *
     * 桌面档固定一个较窄的桌面视口（520）并放宽 iframe；移动档用 device-width。
     * 只作用于登录页 WebView，登录完成即销毁，不影响主应用。
     */
    fun renderFixScript(profile: Profile): String {
        val viewport = if (profile == Profile.DESKTOP) "width=520" else
            "width=device-width,initial-scale=1.0,maximum-scale=5.0,user-scalable=yes"
        val vp = viewport.replace("\"", "\\\"")
        return """
(function(){try{
var d=document,m=d.querySelector('meta[name="viewport"]');
if(!m){m=d.createElement('meta');m.setAttribute('name','viewport');(d.head||d.documentElement).appendChild(m);}
m.setAttribute('content','$vp');
var s=d.getElementById('pb-render-fix');
if(!s){s=d.createElement('style');s.id='pb-render-fix';(d.head||d.documentElement).appendChild(s);}
s.textContent=[
'html,body{height:auto !important;min-height:100% !important;overflow:visible !important;}',
'#__nuxt,#__layout,.wrapper,.login-page,.app{height:auto !important;overflow:visible !important;}',
'.login-web,.login-box,.login-form{width:100% !important;max-width:100% !important;}',
'iframe{width:400px !important;max-width:100% !important;}'
].join('');
window.dispatchEvent(new Event('resize'));
}catch(e){}})()
""".trim()
    }

    /**
     * 把脚本按字节插入 HTML 的 `<head...>` 之后（不解码整页，兼容 GBK/UTF-8）。
     * 找不到 head 则原样返回——宁可不注入，也不破坏页面。
     */
    fun injectIntoHtml(html: ByteArray, script: String): ByteArray {
        val head = "<head".toByteArray(Charsets.US_ASCII)
        var i = 0
        while (i + head.size <= html.size) {
            if (html[i].toInt().toChar().equals(head[0].toInt().toChar(), ignoreCase = true)) {
                var matched = true
                for (j in head.indices) {
                    if (!html[i + j].toInt().toChar().equals(head[j].toInt().toChar(), ignoreCase = true)) {
                        matched = false
                        break
                    }
                }
                if (matched) {
                    var gt = i + head.size
                    while (gt < html.size && html[gt] != '>'.code.toByte()) gt++
                    if (gt >= html.size) return html
                    val at = gt + 1
                    val inject = script.toByteArray(Charsets.US_ASCII)
                    val out = ByteArray(html.size + inject.size + 17)
                    System.arraycopy(html, 0, out, 0, at)
                    val open = "<script>".toByteArray(Charsets.US_ASCII)
                    System.arraycopy(open, 0, out, at, open.size)
                    System.arraycopy(inject, 0, out, at + open.size, inject.size)
                    val close = "</script>".toByteArray(Charsets.US_ASCII)
                    System.arraycopy(close, 0, out, at + open.size + inject.size, close.size)
                    System.arraycopy(html, at, out, at + open.size + inject.size + close.size, html.size - at)
                    return out
                }
            }
            i++
        }
        return html
    }
}
