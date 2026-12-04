package com.aqaraassistant.voice

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class SpokenSentenceBufferTest {
    @Test
    fun emitsSentencesAcrossDeltasAndFlushesTailOnFinish() {
        val text = SpokenSentenceBuffer()
        assertEquals(emptyList(), text.add("第一"))
        assertEquals(listOf("第一句。", "第二句！"), text.add("句。第二句！剩余"))
        assertEquals(listOf("剩余"), text.finish())
    }

    @Test
    fun boundsTotalAndNeverSplitsASurrogatePair() {
        val text = SpokenSentenceBuffer(totalLimit = 12, segmentLimit = 8)
        assertEquals(emptyList(), text.add("1234567\uD83D"))
        assertEquals(listOf("1234567😀"), text.add("\uDE00"))
        assertFailsWith<IllegalArgumentException> { text.add("1234") }
        assertEquals(emptyList(), text.finish())
    }

    @Test
    fun refusesEmptySpeech() {
        val text = SpokenSentenceBuffer()
        assertEquals(emptyList(), text.add(" ！ "))
        assertFailsWith<IllegalStateException> { text.finish() }
    }
}
