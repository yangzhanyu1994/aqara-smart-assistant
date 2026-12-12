package mcp

import host.ToolId
import host.ToolResult
import java.net.URI
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class McpSecurityHardeningTest {

    @Test
    fun argumentValidatorRejectsMissingRequiredWrongTypeAndOutOfRange() {
        val schema = buildJsonObject {
            put("type", "object")
            putJsonObject("properties") {
                putJsonObject("brightness") {
                    put("type", "integer")
                    put("minimum", 1)
                    put("maximum", 100)
                }
                putJsonObject("action") {
                    put("type", "string")
                    put("enum", buildJsonArray { add(JsonPrimitive("on")); add(JsonPrimitive("off")) })
                }
            }
            put("required", buildJsonArray { add(JsonPrimitive("action")) })
        }.toString()

        assertNull(
            McpArgumentValidator.validate(
                buildJsonObject { put("action", "on"); put("brightness", 80) },
                schema,
            ),
        )
        assertNotNull(
            McpArgumentValidator.validate(
                buildJsonObject { put("brightness", 80) },
                schema,
            ),
        )
        assertNotNull(
            McpArgumentValidator.validate(
                buildJsonObject { put("action", "on"); put("brightness", 150) },
                schema,
            ),
        )
        assertNotNull(
            McpArgumentValidator.validate(
                buildJsonObject { put("action", "explode") },
                schema,
            ),
        )
    }

    @Test
    fun payloadInspectorGuardsDeepNestingAndInspectsEmbeddedTextJson() {
        var deep: JsonElement = JsonPrimitive("ok")
        repeat(40) {
            deep = buildJsonObject { put("nested", deep) }
        }
        assertTrue(McpToolPayloadInspector.indicatesFailure(deep))

        val embeddedFailure = buildJsonObject {
            put("isError", false)
            put(
                "content",
                buildJsonArray {
                    add(
                        buildJsonObject {
                            put("type", "text")
                            put("text", """```json
{"outputs":{"code":"ERROR.DeviceOffline","message":"device offline"}}
```""")
                        },
                    )
                },
            )
        }
        assertTrue(McpToolPayloadInspector.indicatesFailure(embeddedFailure))

        val normalOk = buildJsonObject {
            put("isError", false)
            put("message", "操作成功")
        }
        assertFalse(McpToolPayloadInspector.indicatesFailure(normalOk))
    }

    @Test
    fun mcpRuntimeRejectsInvalidArgumentsBeforeTransport() = runBlocking {
        var calls = 0
        val schema = buildJsonObject {
            put("type", "object")
            putJsonObject("properties") {
                putJsonObject("device_ids") {
                    put("type", "array")
                    put("minItems", 1)
                }
            }
            put("required", buildJsonArray { add(JsonPrimitive("device_ids")) })
        }
        val session = object : McpSession {
            override suspend fun listTools(cursor: String?) =
                McpToolPage(listOf(McpTool("device_status_control", "", schema)))

            override suspend fun callTool(name: String, arguments: JsonObject): McpToolReply {
                calls++
                return McpToolReply(JsonPrimitive("ok"))
            }

            override suspend fun close() = Unit
        }
        val runtime = McpRuntime(
            factory = McpSessionFactory { _, _ -> session },
            authorization = McpAuthorization { _, _ -> true },
        )
        runtime.register(McpServerConfig("aqara", URI("https://aqara.invalid/mcp")))
        val failure = assertIs<ToolResult.Failure>(
            runtime.invoke(ToolId("aqara", "device_status_control"), """{"device_ids":[]}"""),
        )
        assertEquals("invalid_arguments", failure.code)
        assertEquals(0, calls)
    }

    @Test
    fun setPowerVerifiedSendsSingleWriteAndNeverFalsifiesOnMismatchOrMissingReadback() = runBlocking {
        // Case 1: 写入被确认但回读始终仍为 off -> 必须判定 STATE_MISMATCH，且只发 1 次写命令
        val mismatchSession = ScriptedAqaraSession(
            statusReplies = ArrayDeque(
                listOf(
                    statusReply("ep-1", "{'on_off': 'off'}"),
                    statusReply("ep-1", "{'on_off': 'off'}"),
                    statusReply("ep-1", "{'on_off': 'off'}"),
                ),
            ),
        )
        val mismatchController = AqaraDeviceController(
            factory = McpSessionFactory { _, _ -> mismatchSession },
            credentials = McpCredentialProvider { "tok" },
        )
        val mismatchResult = mismatchController.setPowerVerified("ep-1", AqaraPower.ON)
        assertEquals(DeviceVerifyOutcome.STATE_MISMATCH, mismatchResult.outcome)
        assertEquals(1, mismatchSession.writeCount)
        assertNull(mismatchController.setPower("ep-1", AqaraPower.ON))

        // Case 2: 写入被确认且设备未上报 on_off -> 诚实返回 SUBMITTED_UNCONFIRMED
        val noPowerSession = ScriptedAqaraSession(
            statusReplies = ArrayDeque(listOf(statusReply("ep-1", "{'online_offline': 'online'}"))),
        )
        val noPowerController = AqaraDeviceController(
            factory = McpSessionFactory { _, _ -> noPowerSession },
            credentials = McpCredentialProvider { "tok" },
        )
        val unconfirmedResult = noPowerController.setPowerVerified("ep-1", AqaraPower.ON)
        assertEquals(DeviceVerifyOutcome.SUBMITTED_UNCONFIRMED, unconfirmedResult.outcome)
        assertEquals(1, noPowerSession.writeCount)

        // Case 3: 第 2 次只读回读状态已变为 on -> 返回 VERIFIED
        val verifiedSession = ScriptedAqaraSession(
            statusReplies = ArrayDeque(
                listOf(
                    statusReply("ep-1", "{'on_off': 'off'}"),
                    statusReply("ep-1", "{'on_off': 'on'}"),
                ),
            ),
        )
        val verifiedController = AqaraDeviceController(
            factory = McpSessionFactory { _, _ -> verifiedSession },
            credentials = McpCredentialProvider { "tok" },
        )
        val verifiedResult = verifiedController.setPowerVerified("ep-1", AqaraPower.ON)
        assertEquals(DeviceVerifyOutcome.VERIFIED, verifiedResult.outcome)
        assertEquals(1, verifiedSession.writeCount)
        assertEquals(AqaraPower.ON, verifiedResult.actualStatus?.power)
    }

    @Test
    fun batchStatusReadsOnceAndNeverAssignsSingleReturnedRowToMissingDevice() = runBlocking {
        val session = ScriptedAqaraSession(ArrayDeque(listOf(statusReply("ep-1", "{'on_off': 'on'}"))))
        val controller = AqaraDeviceController(
            factory = McpSessionFactory { _, _ -> session },
            credentials = McpCredentialProvider { "tok" },
        )
        try {
            val statuses = controller.readStatuses(listOf("ep-1", "ep-2"))
            assertEquals(setOf("ep-1"), statuses.keys)
            assertEquals(AqaraPower.ON, statuses["ep-1"]?.power)
            assertNull(statuses["ep-2"])
            assertEquals(1, session.readCount)
            assertEquals(0, session.writeCount)
        } finally {
            controller.close()
        }
    }

    @Test
    fun oneSessionAndReadForThreeSettings() = runBlocking {
        val status = "{'on_off': 'on', 'brightness': '10', 'color_temperature': '5000K'}"
        val session = ScriptedAqaraSession(ArrayDeque(listOf(statusReply("ep-1", status))))
        var connections = 0
        val controller = AqaraDeviceController(McpSessionFactory { _, _ -> connections++; session }, McpCredentialProvider { "tok" })
        try {
            val result = controller.turnOnWithSettingsVerified("ep-1", 10, 5000, { true })
            assertEquals(DeviceVerifyOutcome.VERIFIED, result.outcome)
            assertEquals(listOf("on_off", "brightness", "color_temperature"), session.attributes)
            assertEquals(1, session.readCount)
            assertEquals(1, connections)
        } finally { controller.close() }
    }

    @Test
    fun noRepeatWritesOrFalseConfirmationOnIncompleteRead() = runBlocking {
        val session = ScriptedAqaraSession(ArrayDeque(listOf(
            statusReply("ep-2", "{'on_off': 'on', 'brightness': '10', 'color_temperature': '5000K'}"),
            statusReply("ep-1", "{'on_off': 'on', 'brightness': '10'}"),
        )))
        val controller = AqaraDeviceController(McpSessionFactory { _, _ -> session }, McpCredentialProvider { "tok" })
        try {
            val result = controller.turnOnWithSettingsVerified("ep-1", 10, 5000, { true })
            assertEquals(DeviceVerifyOutcome.SUBMITTED_UNCONFIRMED, result.outcome)
            assertEquals(3, session.writeCount)
            assertEquals(2, session.readCount)
            val stopped = controller.turnOnWithSettingsVerified("ep-1", 10, null, { session.writeCount < 4 })
            assertEquals(DeviceVerifyOutcome.FAILED, stopped.outcome)
            assertEquals(4, session.writeCount)
        } finally { controller.close() }
    }

    private fun statusReply(epId: String, statusStr: String): McpToolReply = McpToolReply(
        buildJsonObject {
            put(
                "structuredContent",
                buildJsonObject {
                    put(
                        "outputs",
                        buildJsonArray {
                            add(buildJsonArray { add(JsonPrimitive("endpoint id")); add(JsonPrimitive("status")) })
                            add(buildJsonArray { add(JsonPrimitive(epId)); add(JsonPrimitive(statusStr)) })
                        },
                    )
                },
            )
            put("isError", false)
        },
    )

    private class ScriptedAqaraSession(
        private val statusReplies: ArrayDeque<McpToolReply>,
    ) : McpSession {
        val attributes = mutableListOf<String>()
        var writeCount = 0
            private set
        var readCount = 0
            private set

        override suspend fun listTools(cursor: String?): McpToolPage = McpToolPage(
            listOf("device_base_inquiry", "device_status_inquiry", "device_status_control")
                .map { McpTool(it, "", JsonObject(emptyMap())) },
        )

        override suspend fun callTool(name: String, arguments: JsonObject): McpToolReply = when (name) {
            "device_status_control" -> {
                attributes.add((arguments.getValue("attribute") as JsonPrimitive).content)
                writeCount++
                McpToolReply(
                    buildJsonObject {
                        put("structuredContent", buildJsonObject { put("message", "success"); put("code", 0) })
                        put("isError", false)
                    },
                )
            }
            "device_status_inquiry" -> {
                readCount++
                statusReplies.removeFirstOrNull() ?: McpToolReply(JsonObject(emptyMap()))
            }
            else -> McpToolReply(JsonObject(emptyMap()))
        }

        override suspend fun close() = Unit
    }
}
