package com.aqaraassistant.app.custommcp

import java.net.SocketTimeoutException
import kotlin.test.Test
import kotlin.test.assertTrue

class CustomMcpConnectErrorsTest {

    @Test
    fun mapsTimeoutAndAuth() {
        assertTrue(CustomMcpConnectErrors.format(SocketTimeoutException("timed out")).contains("超时"))
        assertTrue(
            CustomMcpConnectErrors.format(IllegalStateException("HTTP 401 Unauthorized")).contains("401"),
        )
        assertTrue(
            CustomMcpConnectErrors.format(IllegalStateException("HTTP 404")).contains("404"),
        )
    }
}