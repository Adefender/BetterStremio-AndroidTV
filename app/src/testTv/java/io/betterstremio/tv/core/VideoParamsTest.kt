package io.betterstremio.tv.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class VideoParamsTest {
    @Test
    fun `file name comes from the address`() {
        assertEquals("Show S01E01+.mkv", filenameOf("https://host/dl/abc/Show%20S01E01+.mkv?token=a/b#x"))
        assertEquals("b.mkv", filenameOf("https://host/dl/a%2Fb.mkv"))
        assertEquals("100% done.mkv", filenameOf("https://host/100% done.mkv"))
    }

    @Test
    fun `no file name`() {
        assertNull(filenameOf("https://host"))
        assertNull(filenameOf("https://host/dl/"))
    }
}
