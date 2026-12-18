package org.panboost.core.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

/**
 * ShareFile.key 单测（v0.23）：延迟解析条目（url 为空）也要有稳定唯一键，
 * 否则百度分享所有条目会塌成同一个选中项。
 */
class ShareFileTest {

    @Test
    fun key_prefersUrlWhenPresent() {
        val f = ShareFile("a.mp4", 10L, "https://dl.quark.cn/1")
        assertEquals("https://dl.quark.cn/1", f.key)
    }

    @Test
    fun key_fallsBackToRemoteIdWhenUrlBlank() {
        val f = ShareFile("a.mp4", 10L, "", remoteId = "676927006789812")
        assertEquals("remote:676927006789812", f.key)
    }

    @Test
    fun key_distinctRemoteIdsAreDistinct() {
        val a = ShareFile("a.mp4", 1L, "", remoteId = "1")
        val b = ShareFile("b.mp4", 1L, "", remoteId = "2")
        assertNotEquals(a.key, b.key)
    }
}
