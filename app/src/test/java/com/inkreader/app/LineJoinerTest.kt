package com.inkreader.app

import com.inkreader.app.parser.LineJoiner
import org.junit.Assert.assertEquals
import org.junit.Test

class LineJoinerTest {

    @Test
    fun `joins hard wrapped sentences while keeping dialogue breaks intact`() {
        val raw = "Dòng đầu bị ngắt\ngiữa câu như thế này.\n— Câu thoại mới ở dòng dưới."
        val expected = "Dòng đầu bị ngắt giữa câu như thế này.\n— Câu thoại mới ở dòng dưới."
        assertEquals(expected, LineJoiner.joinBrokenLines(raw))
    }
}
