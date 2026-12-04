package mcp

import host.ToolId
import host.ToolResult
import java.net.URI
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

class McpRuntimeTest {
    @Test fun routesSameNameToIsolatedServersAndDoesNotExposeCredentials() = runBlocking {
        val sessions = mapOf(
            "alpha" to FakeSession(reply = McpToolReply(JsonPrimitive("a"))),
            "beta" to FakeSession(reply = McpToolReply(JsonPrimitive("b"))),
        )
        val connected = mutableMapOf<String, String?>()
        val audit = mutableListOf<McpAuditEvent>()
        val runtime = McpRuntime(
            factory = McpSessionFactory { config, token ->
                connected[config.serverId] = token
                sessions.getValue(config.serverId)
            },
            credentials = McpCredentialProvider { "secret-$it" },
            authorization = McpAuthorization { _, _ -> true },
            audit = { audit.add(it) },
        )
        runtime.register(config("alpha"))
        runtime.register(config("beta"))
        assertEquals(listOf(ToolId("alpha", "status"), ToolId("beta", "status")), runtime.discover().map { it.id })
        assertEquals(ToolResult.Success("\"a\""), runtime.invoke(ToolId("alpha", "status"), """{"x":123}"""))
        assertEquals(
            ToolResult.Success("\"b\""),
            runtime.invoke(ToolId("beta", "status"), """{"x":{"y":[1,2]}}"""),
        )
        assertEquals(mapOf<String, String?>("alpha" to "secret-alpha", "beta" to "secret-beta"), connected.toMap())
        assertEquals("""{"x":{"y":[1,2]}}""", sessions.getValue("beta").lastArgs?.toString())
        assertEquals(1, sessions.getValue("alpha").callCount)
        assertEquals(1, sessions.getValue("beta").callCount)
        assertFalse(audit.toString().contains("secret"))
        assertTrue(runtime.unregister("alpha"))
        assertEquals("unknown_server", assertIs<ToolResult.Failure>(runtime.invoke(ToolId("alpha", "status"), "{}")).code)
        assertEquals(1, sessions.getValue("alpha").closeCount)
    }

    @Test fun defaultPolicyDoesNotConnectEvenForKnownServer() = runBlocking {
        var attempts = 0
        val runtime = McpRuntime(factory = McpSessionFactory { _, _ -> attempts++; FakeSession() })
        runtime.register(config("alpha"))
        assertEquals("not_authorized", assertIs<ToolResult.Failure>(runtime.invoke(ToolId("alpha", "status"), "{}")).code)
        assertEquals(
            "invalid_arguments", assertIs<ToolResult.Failure>(runtime.invoke(ToolId("alpha", "status"), "[]")).code,
        )
        assertEquals(0, attempts)
    }

    @Test fun boundsPaginationAndRejectsDuplicateNamesAndRepeatedCursor() = runBlocking {
        val session = FakeSession(pages = { cursor ->
            when (cursor) {
                null -> McpToolPage(listOf(tool("one")), "repeat")
                else -> McpToolPage(listOf(tool("two")), "repeat")
            }
        })
        val duplicate = FakeSession(pages = { cursor -> McpToolPage(listOf(tool("duplicate")), if (cursor == null) "next" else null) })
        val limited = FakeSession(pages = { cursor ->
            McpToolPage(listOf(tool(cursor ?: "first")), if (cursor == null) "second" else "third")
        })
        val unsafe = FakeSession(pages = { McpToolPage(listOf(tool("unsafe\nname"))) })
        val sessions = mapOf("repeated" to session, "duplicate" to duplicate, "limited" to limited, "unsafe" to unsafe)
        val runtime = McpRuntime(
            factory = McpSessionFactory { cfg, _ -> sessions.getValue(cfg.serverId) },
            maxPages = 2,
        )
        for (id in sessions.keys) {
            runtime.register(config(id))
            assertEquals("invalid_discovery", assertFailsWith<McpDiscoveryException> { runtime.discoverServer(id) }.failureCode)
            assertEquals(1, sessions.getValue(id).closeCount)
        }
        assertEquals(listOf(null, "repeat"), session.requestedCursors)
    }

    @Test fun postSendTimeoutIsNotRetriedAndLazilyReopens() = runBlocking {
        val slow = FakeSession(onCall = { awaitCancellation() })
        val fresh = FakeSession()
        val attached = mutableListOf<FakeSession>()
        val runtime = McpRuntime(
            factory = McpSessionFactory { _, _ -> (if (attached.isEmpty()) slow else fresh).also(attached::add) },
            authorization = McpAuthorization { _, _ -> true },
            timeoutMillis = 300,
        )
        runtime.register(config("alpha"))
        val target = ToolId("alpha", "status")
        assertEquals("outcome_unknown", assertIs<ToolResult.Failure>(runtime.invoke(target, "{}")).code)
        assertEquals(1, slow.callCount)
        assertEquals(1, slow.closeCount)
        assertEquals(1, attached.size)
        assertIs<ToolResult.Success>(runtime.invoke(target, "{}"))
        assertEquals(listOf(slow, fresh), attached)
        assertEquals(1, fresh.callCount)
    }

    @Test fun callerCancellationPropagatesAndNeverRetries() = runBlocking {
        val started = CompletableDeferred<Unit>()
        val slow = FakeSession(onCall = { started.complete(Unit); awaitCancellation() })
        val audit = mutableListOf<McpAuditEvent>()
        val runtime = McpRuntime(
            factory = McpSessionFactory { _, _ -> slow },
            authorization = McpAuthorization { _, _ -> true },
            audit = { audit.add(it) },
        )
        runtime.register(config("alpha"))
        val attempt = async { runtime.invoke(ToolId("alpha", "status"), "{}") }
        started.await()
        attempt.cancelAndJoin()
        assertTrue(attempt.isCancelled)
        assertEquals(1, slow.callCount)
        assertEquals(1, slow.closeCount)
        assertEquals("cancelled_outcome_unknown", audit.single().outcome)
    }

    @Test fun transportAndToolFailuresDoNotLeakPayloads() = runBlocking {
        val evil = FakeSession(pages = { throw McpDiscoveryException("secret-upstream") })
        val device = FakeSession(reply = McpToolReply(JsonPrimitive("secret-upstream"), isError = true))
        val audit = mutableListOf<McpAuditEvent>()
        val runtime = McpRuntime(
            factory = McpSessionFactory { config, _ -> if (config.serverId == "alpha") evil else device },
            authorization = McpAuthorization { _, _ -> true },
            audit = { audit.add(it) },
        )
        runtime.register(config("alpha"))
        runtime.register(config("beta"))
        val thrown = assertFailsWith<McpDiscoveryException> { runtime.discoverServer("alpha") }
        assertEquals("transport_failure", thrown.failureCode)
        assertFalse(thrown.toString().contains("secret-upstream"))
        assertEquals(null, thrown.cause)
        val error = assertIs<ToolResult.Failure>(runtime.invoke(ToolId("beta", "status"), "{}"))
        assertEquals("tool_error", error.code)
        assertFalse(error.toString().contains("secret-upstream"))
        assertFalse(audit.toString().contains("secret-upstream"))
    }

    @Test fun rejectsUnsafeEndpointsAndDoesNotPrintEndpoint() {
        listOf(
            "http://home.invalid/mcp", "https://user:pass@home.invalid/mcp",
            "https://home.invalid/mcp?token=secret", "https://home.invalid/mcp#secret",
        ).forEach { assertFailsWith<IllegalArgumentException> { McpServerConfig("alpha", URI(it)) } }
        assertFalse(McpServerConfig("alpha", URI("https://home.invalid/secret-path")).toString().contains("secret-path"))
    }

    private class FakeSession(
        private val pages: (String?) -> McpToolPage = { McpToolPage(listOf(tool())) },
        private val reply: McpToolReply = McpToolReply(JsonPrimitive("ok")),
        private val onCall: suspend () -> Unit = {},
    ) : McpSession {
        val requestedCursors = mutableListOf<String?>()
        var lastArgs: JsonObject? = null
            private set
        var callCount = 0
            private set
        var closeCount = 0
            private set

        override suspend fun listTools(cursor: String?): McpToolPage = pages(cursor.also(requestedCursors::add))

        override suspend fun callTool(name: String, arguments: JsonObject): McpToolReply {
            callCount++
            lastArgs = arguments
            onCall()
            return reply
        }

        override suspend fun close() { closeCount++ }
    }

    companion object {
        private fun config(name: String) = McpServerConfig(name, URI("https://$name.invalid/mcp"))
        private fun tool(name: String = "status") = McpTool(name, "", JsonObject(emptyMap()))
    }
}
