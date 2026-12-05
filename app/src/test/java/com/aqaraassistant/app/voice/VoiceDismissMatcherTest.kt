package com.aqaraassistant.app.voice

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VoiceDismissMatcherTest {

    @Test
    fun matchesChineseDismissPhrases() {
        assertTrue(VoiceDismissMatcher.isDismiss("退下吧"))
        assertTrue(VoiceDismissMatcher.isDismiss("嗯，没事了谢谢"))
        assertTrue(VoiceDismissMatcher.isDismiss("挂了吧"))
    }

    @Test
    fun matchesEnglishDismiss() {
        assertTrue(VoiceDismissMatcher.isDismiss("dismiss"))
        assertTrue(VoiceDismissMatcher.isDismiss("That's all, thanks"))
    }

    @Test
    fun doesNotMatchControlCommand() {
        assertFalse(VoiceDismissMatcher.isDismiss("打开客厅灯"))
        assertFalse(VoiceDismissMatcher.isDismiss("hello"))
    }
}