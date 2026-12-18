package org.panboost.core.network

import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * 真实网络凭证校验器单测（v0.43）——MockWebServer 全真链路。
 *
 * 覆盖「服务端确认才有效」「无效明确结论」「网络异常不误判」三条核心契约。
 */
class CredentialVerifierTest {

    private lateinit var server: MockWebServer
    private lateinit var verifier: CredentialVerifier

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        val base = server.url("/").toString().trimEnd('/')
        verifier = CredentialVerifier(
            OkHttpClient.Builder().build(),
            endpointOverrides = mapOf(
                "quark" to "$base/quark/account/info",
                "uc" to "$base/uc/account/info",
                "pan123" to "$base/pan123/user/info",
            ),
        )
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    @Test
    fun `夸克接口success且nickname非空判定有效`() = runBlocking {
        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """{"success":true,"code":"OK","data":{"nickname":"张三"}}"""
            )
        )
        val r = verifier.verifyCookie("quark", "__pus=x; __puus=y")
        assertTrue(r.ok)
        assertTrue(r.conclusive)
    }

    @Test
    fun `夸克接口success为false判定无效但有结论`() = runBlocking {
        server.enqueue(
            MockResponse().setResponseCode(200).setBody("""{"success":false,"code":"NOT_LOGIN"}""")
        )
        val r = verifier.verifyCookie("quark", "__pus=x; __puus=y")
        assertFalse(r.ok)
        assertTrue(r.conclusive)
    }

    @Test
    fun `HTTP500判定为网络不确定允许重试`() = runBlocking {
        server.enqueue(MockResponse().setResponseCode(500))
        val r = verifier.verifyCookie("quark", "__pus=x")
        assertFalse(r.ok)
        assertFalse("HTTP 500 应判为无结论", r.conclusive)
    }

    @Test
    fun `空凭证直接判无效`() = runBlocking {
        val r = verifier.verifyCookie("quark", "")
        assertFalse(r.ok)
        assertTrue(r.conclusive)
        assertEquals("Cookie 为空", r.detail)
    }

    @Test
    fun `123令牌code为0判定有效`() = runBlocking {
        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """{"code":0,"data":{"Nickname":"李四"}}"""
            )
        )
        val token = "a".repeat(40)
        val r = verifier.verifyToken("pan123", token)
        assertTrue(r.ok)
        assertTrue(r.conclusive)
        // 校验请求必须带 Bearer 令牌
        val recorded = server.takeRequest()
        assertEquals("Bearer $token", recorded.getHeader("Authorization"))
    }

    @Test
    fun `响应非JSON判为网络不确定`() = runBlocking {
        server.enqueue(MockResponse().setResponseCode(200).setBody("<html>not json</html>"))
        val r = verifier.verifyCookie("quark", "__pus=x")
        assertFalse(r.ok)
        assertFalse(r.conclusive)
    }
}
