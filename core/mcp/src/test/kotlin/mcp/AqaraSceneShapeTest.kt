package mcp

import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlin.test.*

class AqaraSceneShapeTest {
    @Test fun returnsOnlyFixedSchemaCodesAndRejectsConflicts() {
        val raw = """{"outputs":[["scene_id","sceneName","Sensitive custom label"],["real-ish-id","Private scene","Hidden value"]]}"""
        val shape = inspectAqaraSceneShape(raw)
        assertEquals(AqaraSceneShape(SceneReplyShape.TABLE, setOf(SceneShapeField.SCENE_ID, SceneShapeField.SCENE_NAME)), shape)
        for (value in listOf("real-ish-id", "Private scene", "Sensitive custom label", "Hidden value")) {
            assertFalse(value in shape.toString())
        }
        assertEquals(SceneReplyShape.UNRECOGNIZED, inspectAqaraSceneShape(
            """{"outputs":[],"structuredContent":{"outputs":{}}}""",
        ).shape)
        assertEquals(SceneReplyShape.UNRECOGNIZED, inspectAqaraSceneShape("[".repeat(300) + "]".repeat(300)).shape)
        assertEquals(SceneReplyShape.UNRECOGNIZED, inspectAqaraSceneShape(" ".repeat(96_001)).shape)
    }

    @Test fun permitsExactlyTheSceneInquiryAndClosesTheSession() = runTest {
        val calls = mutableListOf<String>()
        var closed = false
        val session = object : McpSession {
            override suspend fun listTools(cursor: String?) = McpToolPage(
                listOf("scene_base_inquiry", "scene_run").map { McpTool(it, "fixture", JsonObject(emptyMap())) },
            )
            override suspend fun callTool(name: String, arguments: JsonObject): McpToolReply {
                assertEquals(JsonObject(emptyMap()), arguments)
                calls += name
                return McpToolReply(Json.parseToJsonElement("""{"outputs":[]}"""))
            }
            override suspend fun close() { closed = true }
        }
        val shape = AqaraSceneShapeProbe(McpSessionFactory { _, _ -> session }, McpCredentialProvider { "fixture" }).read()
        assertEquals(SceneReplyShape.ARRAY, shape.shape)
        assertEquals(listOf("scene_base_inquiry"), calls)
        assertTrue(closed)
    }
}
