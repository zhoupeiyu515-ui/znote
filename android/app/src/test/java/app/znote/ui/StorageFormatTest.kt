package app.znote.ui

import org.junit.Assert.assertEquals
import org.junit.Test

/** 存储管理的字节格式化（纯函数 → JVM 可测）—— 设计稿 27。 */
class StorageFormatTest {

    @Test
    fun `字节`() {
        assertEquals("0 B", humanBytes(0))
        assertEquals("1023 B", humanBytes(1023))
    }

    @Test
    fun `KB`() {
        assertEquals("1 KB", humanBytes(1024))
        assertEquals("2 KB", humanBytes(2048))
    }

    @Test
    fun `MB 小于 100 保留一位小数`() {
        assertEquals("1.5 MB", humanBytes(1536L * 1024))
    }

    @Test
    fun `MB 达到 100 取整`() {
        assertEquals("102 MB", humanBytes(102L * 1024 * 1024))
    }

    @Test
    fun `GB`() {
        assertEquals("1.0 GB", humanBytes(1024L * 1024 * 1024))
    }
}
