package org.panboost.core.network

import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WebSpoofInterceptorTest {

    @Test
    fun `拦截主文档时剥离 X-Requested-With 并带上 WebView Cookie 与注入脚本`() {
        val server = MockWebServer()
        server.enqueue(
            MockResponse()
                .setHeader("Content-Type", "text/html; charset=utf-8")
                .addHeader("Set-Cookie", "BDUSS=abc; Path=/")
                .setBody("<html><head><title>x</title></head><body></body></html>"),
        )
        server.start()
        try {
            val interceptor = WebSpoofInterceptor(OkHttpClient())
            val url = server.url("/disk/main").toString()
            val doc = interceptor.fetch(
                url = url,
                headers = mapOf(
                    "X-Requested-With" to "org.panboost.app",
                    "User-Agent" to WebSpoofKit.DESKTOP_UA,
                    "Accept-Language" to "zh-CN",
                ),
                cookieHeader = "STOKEN=xyz",
                script = "/*SPOOF*/",
            )
            assertNotNull(doc)
            assertEquals("text/html", doc!!.mimeType)
            assertEquals("utf-8", doc.charset)
            assertTrue(String(doc.body, Charsets.US_ASCII).contains("<head><script>/*SPOOF*/</script>"))
            assertEquals(listOf("BDUSS=abc; Path=/"), doc.setCookies)

            val req = server.takeRequest()
            assertFalse("X-Requested-With 必须被剥离", req.headers.names().any {
                it.equals("X-Requested-With", ignoreCase = true)
            })
            assertEquals("STOKEN=xyz", req.getHeader("Cookie"))
            assertEquals(WebSpoofKit.DESKTOP_UA, req.getHeader("User-Agent"))
            assertEquals("zh-CN", req.getHeader("Accept-Language"))
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun `非 HTML 响应不注入脚本`() {
        val server = MockWebServer()
        server.enqueue(
            MockResponse()
                .setHeader("Content-Type", "application/json")
                .setBody("{\"errno\":0}"),
        )
        server.start()
        try {
            val doc = WebSpoofInterceptor(OkHttpClient()).fetch(
                url = server.url("/api/x").toString(),
                headers = emptyMap(),
                cookieHeader = "",
                script = "/*SPOOF*/",
            )
            assertNotNull(doc)
            assertEquals("application/json", doc!!.mimeType)
            assertEquals("utf-8", doc.charset)
            assertFalse(String(doc.body, Charsets.US_ASCII).contains("SPOOF"))
        } finally {
            server.shutdown()
        }
    }
}
