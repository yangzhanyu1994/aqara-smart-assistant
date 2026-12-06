package mcp

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

class McpToolPayloadInspectorTest {
    @Test
    fun detectsNestedBusinessErrorWhenProtocolFlagFalse() {
        val payload = Json.parseToJsonElement(
            """{"structuredContent":{"result":{"message":"Tool call failed","outputs":{"code":"ERROR.MultiHomesNeedChoice","message":"pick home"}}},"isError":false}""",
        )
        assertTrue(McpToolPayloadInspector.indicatesFailure(payload))
    }

    @Test
    fun acceptsPlainSuccessShape() {
        val ok = buildJsonObject {
            put("message", JsonPrimitive("success"))
            put("isError", JsonPrimitive(false))
        }
        assertFalse(McpToolPayloadInspector.indicatesFailure(ok))
    }

    @Test
    fun detectsTopLevelIsError() {
        val bad = buildJsonObject { put("isError", JsonPrimitive(true)) }
        assertTrue(McpToolPayloadInspector.indicatesFailure(bad))
    }
}