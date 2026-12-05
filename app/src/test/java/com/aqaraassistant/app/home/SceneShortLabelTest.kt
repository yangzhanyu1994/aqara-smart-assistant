package com.aqaraassistant.app.home

import org.junit.Assert.assertEquals
import org.junit.Test

class SceneShortLabelTest {

    @Test
    fun shortNamesTruncateToFourChars() {
        assertEquals("会客模式", sceneShortLabel("会客模式"))
        assertEquals("回家开灯…", sceneShortLabel("回家开灯模式"))
    }
}