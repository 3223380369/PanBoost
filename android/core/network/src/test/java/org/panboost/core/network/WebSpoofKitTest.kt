package org.panboost.core.network

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WebSpoofKitTest {

    @Test
    fun `桌面档固定 Windows UA`() {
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
}
