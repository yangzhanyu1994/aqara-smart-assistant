package mcp

import java.util.concurrent.atomic.AtomicReference
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody

class DisableStandaloneMcpStreamTest {
    @Test fun blocksOptionalGetLocallyButLeavesPostAndHeadersUnchanged() {
        val forwarded = AtomicReference<Request?>()
        val http = OkHttpClient.Builder()
            .addInterceptor(DisableStandaloneMcpStream)
            .addInterceptor { chain ->
                val request = chain.request()
                forwarded.set(request)
                Response.Builder()
                    .request(request)
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("fixture")
                    .header("Content-Type", "text/event-stream")
                    .body("data: fixture".toResponseBody())
                    .build()
            }
            .build()
        val base = Request.Builder()
            .url("https://mcp.example.invalid/open/mcp")
            .header("Authorization", "Bearer fixture-token")
        http.newCall(base.get().build()).execute().use { assertEquals(405, it.code) }
        assertNull(forwarded.get(), "The optional GET must not reach the configured service")

        http.newCall(base.post("{}".toRequestBody()).build()).execute().use {
            assertEquals(200, it.code)
            assertEquals("text/event-stream", it.header("Content-Type"))
        }
        assertEquals("POST", forwarded.get()?.method)
        assertEquals("Bearer fixture-token", forwarded.get()?.header("Authorization"))
    }
}
