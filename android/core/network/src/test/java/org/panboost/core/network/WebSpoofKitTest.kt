package org.panboost.core.network

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WebSpoofKitTest {

    @Test
    fun `桌面档固定 Windows UA 且与 Client Hints 版本一致`() {
        val ua = WebSpoofKit.userAgentFor(WebSpoofKit.Profile.DESKTOP, "任意移动 UA")
        assertEquals(WebSpoofKit.DESKTOP_UA, ua)
        assertTrue(ua.contains("Windows NT 10.0"))
        assertTrue(ua.contains("Chrome/131.0.0.0"))
        assertFalse(ua.contains("wv"))
        assertFalse(ua.contains("Version/4.0"))
    }

    @Test
    fun `按网盘选档位 - 百度天翼移动其余桌面`() {
        assertEquals(WebSpoofKit.Profile.MOBILE, WebSpoofKit.profileFor("baidu"))
        assertEquals(WebSpoofKit.Profile.MOBILE, WebSpoofKit.profileFor("tianyi"))
        assertEquals(WebSpoofKit.Profile.DESKTOP, WebSpoofKit.profileFor("alipan"))
        assertEquals(WebSpoofKit.Profile.DESKTOP, WebSpoofKit.profileFor("xunlei"))
        assertEquals(WebSpoofKit.Profile.DESKTOP, WebSpoofKit.profileFor("pan123"))
        // v0.41：夸克/UC/蓝奏也走桌面档拿完整登录表单，避免被引流「打开 APP」
        assertEquals(WebSpoofKit.Profile.DESKTOP, WebSpoofKit.profileFor("quark"))
        assertEquals(WebSpoofKit.Profile.DESKTOP, WebSpoofKit.profileFor("uc"))
        assertEquals(WebSpoofKit.Profile.DESKTOP, WebSpoofKit.profileFor("lanzou"))
    }

    @Test
    fun `移动 UA 清洗掉 wv 与 Version 段并保留内核版本`() {
        val raw = "Mozilla/5.0 (Linux; Android 14; Pixel 8 Build/AP1A; wv) " +
            "AppleWebKit/537.36 (KHTML, like Gecko) Version/4.0 Chrome/131.0.6778.135 Mobile Safari/537.36"
        val out = WebSpoofKit.userAgentFor(WebSpoofKit.Profile.MOBILE, raw)
        assertFalse(out.contains("wv"))
        assertFalse(out.contains("Version/4.0"))
        assertFalse(out.contains("Build/"))
        assertTrue(out.contains("Chrome/131.0.6778.135"))
    }

    @Test
    fun `WebView 特征头被识别为需要剥离`() {
        assertTrue(WebSpoofKit.shouldDropHeader("X-Requested-With"))
        assertTrue(WebSpoofKit.shouldDropHeader("x-requested-with"))
        assertTrue(WebSpoofKit.shouldDropHeader("Cookie"))
        assertTrue(WebSpoofKit.shouldDropHeader("Accept-Encoding"))
        assertFalse(WebSpoofKit.shouldDropHeader("User-Agent"))
        assertFalse(WebSpoofKit.shouldDropHeader("Accept-Language"))
    }

    @Test
    fun `桌面伪装脚本覆盖关键指纹维度并与 UA 自洽`() {
        val js = WebSpoofKit.documentStartScript(WebSpoofKit.Profile.DESKTOP, WebSpoofKit.DESKTOP_UA)
        assertTrue(js.contains("userAgentData"))
        assertTrue(js.contains("PL='Win32'"))
        assertTrue(js.contains("UP='Windows'"))
        assertTrue(js.contains("MB=false"))
        assertTrue(js.contains("maxTouchPoints',0"))
        assertTrue(js.contains("window.chrome.runtime"))
        assertTrue(js.contains("window.chrome.loadTimes"))
        assertTrue(js.contains("window.chrome.csi"))
        assertTrue(js.contains("delete navigator.webdriver"))
        assertTrue(js.contains("getHighEntropyValues"))
        assertTrue(js.contains("CH='131'"))
        assertTrue(js.contains("UA='Mozilla/5.0 (Windows NT 10.0"))
        // v0.29 新增 stealth 维度
        assertTrue(js.contains("navigator,'plugins'"))
        assertTrue(js.contains("Chrome PDF Plugin"))
        assertTrue(js.contains("navigator,'mimeTypes'"))
        assertTrue(js.contains("WebGLRenderingContext"))
        assertTrue(js.contains("37445")) // UNMASKED_VENDOR_WEBGL hook
        assertTrue(js.contains("Intel(R) UHD Graphics")) // 桌面显卡画像
        assertTrue(js.contains("def(navigator,'webdriver',undefined)"))
        assertTrue(js.contains("screen,'width',1920")) // 桌面档伪装屏幕
    }

    @Test
    fun `移动伪装脚本 platform 与 mobile 参数正确`() {
        val js = WebSpoofKit.documentStartScript(WebSpoofKit.Profile.MOBILE, "Mozilla/5.0 Chrome/131.0.0.0 Mobile")
        assertTrue(js.contains("PL='Linux armv8l'"))
        assertTrue(js.contains("UP='Android'"))
        assertTrue(js.contains("MB=true"))
        assertTrue(js.contains("maxTouchPoints',5"))
        assertTrue(js.contains("AR='arm'"))
        assertTrue(js.contains("Mali-G78")) // 移动显卡画像
        assertTrue("桌面分辨率块应被 if(!true) 关闭", js.contains("if(!true){def(screen,'width',1920)"))
    }

    @Test
    fun `脚本能按字节插入 head 之后且保持标签完整`() {
        val html = "<!DOCTYPE html><HTML><HEAD><meta charset=utf-8></HEAD><body>hi</body></HTML>".toByteArray()
        val out = WebSpoofKit.injectIntoHtml(html, "/*SPOOF*/")
        val text = String(out, Charsets.US_ASCII)
        assertTrue(text.contains("<HEAD><script>/*SPOOF*/</script><meta"))
        assertTrue(text.contains("</HEAD><body>hi</body>"))
    }

    @Test
    fun `找不到 head 时原样返回不破坏页面`() {
        val html = "<html><body>no head</body></html>".toByteArray()
        val out = WebSpoofKit.injectIntoHtml(html, "/*SPOOF*/")
        assertEquals(String(html, Charsets.US_ASCII), String(out, Charsets.US_ASCII))
    }

    @Test
    fun `凭证识别按网盘特征键 - 迅雷 credentials 无 token 字样也能命中`() {
        assertTrue(WebSpoofKit.hasCredentialFor("xunlei", "{\"credentials_Xqp0kJBXWhwaTpB6\":\"{}\"}"))
        assertTrue(WebSpoofKit.hasCredentialFor("xunlei", "{\"access_token\":\"eyJ\"}"))
        assertTrue(WebSpoofKit.hasCredentialFor("pan123", "{\"authorToken\":\"eyJ\"}"))
        assertTrue(WebSpoofKit.hasCredentialFor("alipan", "{\"token\":\"{\\\"refresh_token\\\":\\\"x\\\"}\"}"))
        assertFalse(WebSpoofKit.hasCredentialFor("xunlei", "{\"foo\":\"bar\"}"))
        assertFalse(WebSpoofKit.hasCredentialFor("pan123", "null"))
        assertFalse(WebSpoofKit.hasCredentialFor("pan123", ""))
    }

    @Test
    fun `渲染修补脚本 - 桌面档固定 520 视口并放宽 iframe`() {
        val js = WebSpoofKit.renderFixScript(WebSpoofKit.Profile.DESKTOP)
        assertTrue(js.contains("width=520"))
        assertTrue(js.contains("iframe"))
        assertTrue(js.contains("400px"))
        assertTrue(js.contains("overflow:visible"))
        assertTrue(js.contains("pb-render-fix"))
    }

    @Test
    fun `渲染修补脚本 - 移动档 device-width 且允许缩放`() {
        val js = WebSpoofKit.renderFixScript(WebSpoofKit.Profile.MOBILE)
        assertTrue(js.contains("width=device-width"))
        assertTrue(js.contains("user-scalable=yes"))
    }

    @Test
    fun `桌面档 Client Hints 网络头与 UA 自洽`() {
        val h = WebSpoofKit.clientHintHeaders(WebSpoofKit.Profile.DESKTOP, WebSpoofKit.DESKTOP_UA)
        assertEquals("?0", h["Sec-CH-UA-Mobile"])
        assertEquals("\"Windows\"", h["Sec-CH-UA-Platform"])
        assertEquals("\"x86\"", h["Sec-CH-UA-Arch"])
        assertTrue(h["Sec-CH-UA"]!!.contains("v=\"131\""))
        assertTrue(h["Sec-CH-UA-Full-Version-List"]!!.contains("131.0.0.0"))
    }

    @Test
    fun `移动档 Client Hints 网络头为 Android`() {
        val h = WebSpoofKit.clientHintHeaders(WebSpoofKit.Profile.MOBILE, "Mozilla/5.0 Chrome/131.0.0.0 Mobile")
        assertEquals("?1", h["Sec-CH-UA-Mobile"])
        assertEquals("\"Android\"", h["Sec-CH-UA-Platform"])
        assertEquals("\"arm\"", h["Sec-CH-UA-Arch"])
    }
}
