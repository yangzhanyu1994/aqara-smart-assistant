package com.aqaraassistant.app.location

import org.junit.Assert.assertEquals
import org.junit.Test

class HomeLocationFormatsTest {

    @Test
    fun formatsCityAndDistrict() {
        assertEquals("北京 海淀", HomeLocationFormats.cityDistrict("北京市", "海淀区"))
        assertEquals("上海", HomeLocationFormats.cityDistrict("上海", "上海"))
    }
}