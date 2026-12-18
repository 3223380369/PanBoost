package org.panboost.core.network

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 百度分享纯函数单测（v0.23）。
 *
 * 覆盖：链接/提取码提取、randsk 解码、错误码文案（提取码/列表/转存）、
 * 列表响应解析、转存响应解析（含 errno=12 归一）。
 */
class BaiduShareKitTest {

    // ---- 链接解析 ----

    @Test
    fun surlFull_standardShareUrl() {
        assertEquals(
            "1WsmMhDHLyt6e2-oPNv7TvQ",
            BaiduShareKit.surlFull("https://pan.baidu.com/s/1WsmMhDHLyt6e2-oPNv7TvQ?pwd=gty8"),
        )
    }

    @Test
    fun surlFull_yunHost() {
        assertEquals(
            "1AbC-dEf_1234567890",
            BaiduShareKit.surlFull("https://yun.baidu.com/s/1AbC-dEf_1234567890"),
        )
    }

    @Test
    fun surlFull_invalidUrlReturnsNull() {
        assertNull(BaiduShareKit.surlFull("https://pan.baidu.com/disk/main"))
        assertNull(BaiduShareKit.surlFull("https://example.com/s/1abc"))
    }

    @Test
    fun surlNoPrefix_stripsLeadingOne() {
        assertEquals("WsmMhDHLyt6e2-oPNv7TvQ", BaiduShareKit.surlNoPrefix("1WsmMhDHLyt6e2-oPNv7TvQ"))
        // 不含前导 1 的输入保持原样（防御性）
        assertEquals("abc", BaiduShareKit.surlNoPrefix("abc"))
    }

    @Test
    fun passcodeFromUrl_readsPwdQuery() {
        assertEquals("gty8", BaiduShareKit.passcodeFromUrl("https://pan.baidu.com/s/1xxx?pwd=gty8"))
        assertEquals("ab12", BaiduShareKit.passcodeFromUrl("https://pan.baidu.com/s/1xxx?foo=1&pwd=ab12"))
        assertEquals("", BaiduShareKit.passcodeFromUrl("https://pan.baidu.com/s/1xxx"))
    }

    @Test
    fun decodeSekey_urlEncodedEquals() {
        assertEquals(
            "81WIMjzDbnKE9cm31BKjM0EV7AKDQIlcr5JdwGPf9Rw=",
            BaiduShareKit.decodeSekey("81WIMjzDbnKE9cm31BKjM0EV7AKDQIlcr5JdwGPf9Rw%3D"),
        )
    }

    // ---- 错误码文案 ----

    @Test
    fun verifyError_wrongPasscode() {
        assertTrue(BaiduShareKit.verifyError(-9).orEmpty().contains("提取码错误"))
        assertNull(BaiduShareKit.verifyError(0))
    }

    @Test
    fun verifyError_expiredShare() {
        for (code in listOf(2, 105, 115, 117, 140, 145, -21)) {
            assertTrue("errno=$code", BaiduShareKit.verifyError(code).orEmpty().contains("失效"))
        }
    }

    @Test
    fun listError_needVerify9019() {
        val msg = BaiduShareKit.listError(9019).orEmpty()
        assertTrue(msg.contains("安全验证"))
        assertNull(BaiduShareKit.listError(0))
    }

    @Test
    fun transferError_spaceAndRisk() {
        assertTrue(BaiduShareKit.transferError(-10, "").contains("空间不足"))
        assertTrue(BaiduShareKit.transferError(20, "").contains("空间不足"))
        assertTrue(BaiduShareKit.transferError(9019, "").contains("安全验证"))
        assertTrue(BaiduShareKit.transferError(120, "").contains("非会员"))
    }

    @Test
    fun transferError_unknownFallsBackToShowMsg() {
        assertEquals("自定义原因", BaiduShareKit.transferError(9999, "自定义原因"))
        assertTrue(BaiduShareKit.transferError(9999, "").contains("9999"))
    }

    // ---- 列表解析 ----

    @Test
    fun parseSharePage_rootWithMixedTypes() {
        val json = """
            {
              "errno": 0,
              "share_id": 65862047810,
              "uk": 1444206073,
              "title": "/视频/美剧/生活大爆炸第1季",
              "list": [
                {"fs_id": "448233545468880", "isdir": "1", "size": "0",
                 "server_filename": "生活大爆炸第1季", "path": "/视频/美剧/生活大爆炸第1季"},
                {"fs_id": 676927006789812, "isdir": 0, "size": 208086176,
                 "server_filename": "第1集.mkv", "path": "/视频/美剧/生活大爆炸第1季/第1集.mkv"}
              ]
            }
        """.trimIndent()
        val page = BaiduShareKit.parseSharePage(json)
        assertEquals(0, page.errno)
        assertEquals("65862047810", page.shareId)
        assertEquals("1444206073", page.uk)
        assertEquals(2, page.list.size)

        val dir = page.list[0]
        assertTrue(dir.isDir)
        assertEquals("448233545468880", dir.fsId)
        assertEquals(0L, dir.size)

        val file = page.list[1]
        assertFalse(file.isDir)
        assertEquals("676927006789812", file.fsId)
        assertEquals(208086176L, file.size)
        assertEquals("第1集.mkv", file.name)
    }

    @Test
    fun parseSharePage_errorResponse() {
        val page = BaiduShareKit.parseSharePage("""{"errno":9019,"errmsg":"need verify"}""")
        assertEquals(9019, page.errno)
        assertEquals("need verify", page.showMsg)
        assertTrue(page.list.isEmpty())
    }

    @Test
    fun parseSharePage_nonJsonIsGraceful() {
        val page = BaiduShareKit.parseSharePage("<html>login</html>")
        assertEquals(-1, page.errno)
        assertTrue(page.list.isEmpty())
    }

    // ---- 转存解析 ----

    @Test
    fun parseTransferPath_readsExtraListTo() {
        val json = """{"errno":0,"extra":{"list":[{"to":"/PanBoost临时转存（可删除）/a.mkv","to_fs_id":123}]}}"""
        assertEquals("/PanBoost临时转存（可删除）/a.mkv", BaiduShareKit.parseTransferPath(json))
        assertNull(BaiduShareKit.parseTransferPath("""{"errno":0}"""))
    }

    @Test
    fun effectiveTransferErrno_unwrapsInner12() {
        val json = """{"errno":12,"info":[{"errno":-30}]}"""
        assertEquals(-30, BaiduShareKit.effectiveTransferErrno(json))
        assertEquals(0, BaiduShareKit.effectiveTransferErrno("""{"errno":0}"""))
        assertEquals(-10, BaiduShareKit.effectiveTransferErrno("""{"errno":-10}"""))
    }

    @Test
    fun effectiveTransferErrno_invalidJson() {
        assertEquals(-1, BaiduShareKit.effectiveTransferErrno("not json"))
        assertNotNull(BaiduShareKit.transferError(-1, ""))
    }

    @Test
    fun `WebView 默认 UA 洗掉 wv 与 Version 段并保留内核版本`() {
        val raw = "Mozilla/5.0 (Linux; Android 14; Pixel 8 Build/AP1A.240505.005; wv) " +
            "AppleWebKit/537.36 (KHTML, like Gecko) Version/4.0 Chrome/131.0.6778.135 Mobile Safari/537.36"
        val out = BaiduShareKit.sanitizeWebViewUa(raw)
        assertTrue("不应保留 wv 标记: $out", !out.contains("wv"))
        assertTrue("不应保留 Version/4.0: $out", !out.contains("Version/4.0"))
        assertTrue("不应保留 Build 号: $out", !out.contains("Build/"))
        assertTrue("应保留真实内核版本: $out", out.contains("Chrome/131.0.6778.135"))
        assertTrue("应为合法括号结尾: $out", out.contains("Pixel 8)"))
    }

    @Test
    fun `空 UA 返回空串交由调用方兜底`() {
        assertEquals("", BaiduShareKit.sanitizeWebViewUa(""))
        assertEquals("", BaiduShareKit.sanitizeWebViewUa("   "))
    }

    @Test
    fun `已清洗的 UA 再洗一次不变`() {
        val ua = "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 " +
            "(KHTML, like Gecko) Chrome/131.0.6778.135 Mobile Safari/537.36"
        assertEquals(ua, BaiduShareKit.sanitizeWebViewUa(ua))
    }
}
