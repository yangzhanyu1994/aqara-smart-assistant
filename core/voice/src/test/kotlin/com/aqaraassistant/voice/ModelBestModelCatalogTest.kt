package com.aqaraassistant.voice

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer

class ModelBestModelCatalogTest {

    @Test
    fun classifyExtractsRealtimeAndTtsPreferences(): Unit {
        val classified = ModelBestModelCatalog.classify(
            listOf(
                "MiniCPM4.1-8B",
                "VoxCPM2",
                "MiniCPM-o-4.5-Realtime",
                "MiniCPM-o-5-Realtime",
            ),
        )
        assertEquals(listOf("MiniCPM-o-4.5-Realtime", "MiniCPM-o-5-Realtime"), classified.realtimeIds)
        assertEquals("MiniCPM-o-5-Realtime", classified.preferredO5Id)
        assertEquals("MiniCPM-o-4.5-Realtime", classified.preferredO45Id)
        assertEquals("VoxCPM2", classified.preferredTtsId)
        assertTrue(ModelBestModelCatalog.isO5ModelId("MiniCPM-o5-Realtime"))
        assertTrue(ModelBestModelCatalog.isO5ModelId("MiniCPM-o-5-Realtime"))
        assertFalse(ModelBestModelCatalog.isO5ModelId("MiniCPM-o-4.5-Realtime"))
    }

    @Test
    fun fetchAvailableModelsParsesListAndErrors(): Unit = runBlocking {
        val server = MockWebServer()
        server.start()
        try {
            server.enqueue(
                MockResponse()
                    .setResponseCode(200)
                    .setBody("""{"object":"list","data":[{"id":"VoxCPM2"},{"id":"MiniCPM-o-4.5-Realtime"}]}"""),
            )
            server.enqueue(
                MockResponse()
                    .setResponseCode(401)
                    .setBody("""{"error":{"code":"invalid_api_key","message":"无效密钥"}}"""),
            )

            val catalog = ModelBestModelCatalog(OkHttpClient())
            val baseUrl = server.url("").toString().trimEnd('/')

            val ok = catalog.fetchAvailableModels("mb-test-key", baseUrl)
            assertTrue(ok.isSuccess)
            val discovered = ok.getOrThrow()
            assertEquals(listOf("MiniCPM-o-4.5-Realtime"), discovered.realtimeIds)
            assertEquals("VoxCPM2", discovered.preferredTtsId)
            val req = server.takeRequest()
            assertEquals("Bearer mb-test-key", req.getHeader("Authorization"))
            assertEquals("/v1/models", req.path)

            val err = catalog.fetchAvailableModels("bad-key", baseUrl)
            assertTrue(err.isFailure)
            val msg = err.exceptionOrNull()?.message.orEmpty()
            assertTrue(msg.contains("401"))
            assertTrue(msg.contains("无效密钥"))
        } finally {
            server.shutdown()
        }
    }
}
