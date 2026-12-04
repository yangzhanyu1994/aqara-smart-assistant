package mcp

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse

class AqaraReadReplyTest {
    @Test fun recognizesOfficialOpenApiStyleRoomAndDeviceWrappersInText() {
        val room = text("""{"code":0,"result":{"data":[{"positionId":"fixture-room","positionName":"Fixture room"}]}}""")
        val device = text("""{"code":0,"result":{"data":[{"did":"fixture-device","deviceName":"Fixture lamp"}]}}""")
        assertEquals(AqaraReadReply.Outcome.RECOGNIZED, AqaraReadReply.recognize(room, AqaraReadReply.Kind.ROOM).outcome)
        assertEquals(AqaraReadReply.Outcome.RECOGNIZED, AqaraReadReply.recognize(device, AqaraReadReply.Kind.DEVICE).outcome)
        assertEquals(AqaraReadReply.Outcome.UNRECOGNIZED, AqaraReadReply.recognize(room, AqaraReadReply.Kind.DEVICE).outcome)
    }

    @Test fun handlesFencedJsonAndMultipleMcpTextBlocks() {
        val fenced = "~~~json\n{\"result\":{\"homes\":[{\"id\":1,\"name\":\"fixture\"}]}}\n~~~".replace('~', '\u0060')
        val response = text("Fixture information.", fenced)
        assertEquals(AqaraReadReply.Result(AqaraReadReply.Outcome.RECOGNIZED, "H-T-L"),
            AqaraReadReply.recognize(response, AqaraReadReply.Kind.HOME))
    }

    @Test fun selectsStructuredPayloadAndDoesNotReturnValues() {
        val response = """{"structuredContent":{"result":{"payload":{"devices":[{"device_id":"never-share-me","name":"Private fixture"}]}}},"content":[]}"""
        val result = AqaraReadReply.recognize(response, AqaraReadReply.Kind.DEVICE)
        assertEquals(AqaraReadReply.Result(AqaraReadReply.Outcome.RECOGNIZED, "D-S-L"), result)
        assertFalse(result.toString().contains("never-share-me"))
    }

    @Test fun keepsExplicitErrorsEmptyListsAndUnrecognizedShapesDistinct() {
        val kind = AqaraReadReply.Kind.HOME
        assertEquals(AqaraReadReply.Outcome.SERVICE_ERROR,
            AqaraReadReply.recognize(text("""{"code":401,"result":{"homes":[]}}"""), kind).outcome)
        assertEquals(AqaraReadReply.Outcome.EMPTY,
            AqaraReadReply.recognize(text("""{"code":0,"result":{"homes":[]}}"""), kind).outcome)
        assertEquals(AqaraReadReply.Result(AqaraReadReply.Outcome.UNRECOGNIZED, "H-T-P"),
            AqaraReadReply.recognize(text("Private fixture text that must never be returned"), kind))
        assertEquals(AqaraReadReply.Outcome.UNRECOGNIZED,
            AqaraReadReply.recognize(text("""{"data":[{"id":"generic","name":"generic"}]}"""), kind).outcome)
    }

    @Test fun refusesExcessiveNestingAndDoesNotLetAnEmptySiblingMaskMalformedData() {
        val kind = AqaraReadReply.Kind.ROOM
        val tooDeep = "[".repeat(120) + "0" + "]".repeat(120)
        assertEquals(AqaraReadReply.Outcome.UNRECOGNIZED, AqaraReadReply.recognize(text(tooDeep), kind).outcome)
        val response = text("""{"data":{"rooms":[{"position_name":"missing id"}],"items":[]}}""")
        assertEquals(AqaraReadReply.Result(AqaraReadReply.Outcome.UNRECOGNIZED, "R-T-A"),
            AqaraReadReply.recognize(response, kind))
    }

    @Test fun recognizesTheObservedAqaraOutputsTableWithoutReturningHomeCells() {
        val shape = """{"structuredContent":{"message":"Tool execution succeeded","outputs":[["home name","home id"],["local fixture","fixture-private-id"]],"trace_id":"fixture"},"content":[],"isError":false}"""
        val result = AqaraReadReply.recognize(shape, AqaraReadReply.Kind.HOME)
        assertEquals(AqaraReadReply.Result(AqaraReadReply.Outcome.RECOGNIZED, "H-S-L"), result)
        assertFalse(result.toString().contains("fixture-private-id"))
        assertEquals(AqaraReadReply.Outcome.UNRECOGNIZED,
            AqaraReadReply.recognize(shape, AqaraReadReply.Kind.ROOM).outcome)
    }

    @Test fun recognizesTheObservedEndpointIdDeviceTable() {
        val wrapped = """{"result":{"message":"Tool execution succeeded","outputs":[["endpoint id","endpoint name","device name","device type","position name","position id"],["fixture-endpoint","fixture channel","fixture device","Light","fixture room","fixture room id"]]}}"""
        val reply = AqaraReadReply.recognize(text(wrapped), AqaraReadReply.Kind.DEVICE)
        assertEquals(AqaraReadReply.Result(AqaraReadReply.Outcome.RECOGNIZED, "D-T-L"), reply)
    }

    @Test fun recognizesMultipleHomeChoiceInsteadOfTreatingItAsAnUnrecognizedList() {
        val shape = """{"structuredContent":{"result":{"message":"Tool call failed","outputs":{"code":"ERROR.MultiHomesNeedChoice","message":"fixture"}}},"isError":false}"""
        assertEquals(AqaraReadReply.Result(AqaraReadReply.Outcome.HOME_SELECTION_REQUIRED, "R-S-C"),
            AqaraReadReply.recognize(shape, AqaraReadReply.Kind.ROOM))
        assertEquals(AqaraReadReply.Result(AqaraReadReply.Outcome.HOME_SELECTION_REQUIRED, "D-S-C"),
            AqaraReadReply.recognize(shape, AqaraReadReply.Kind.DEVICE))
    }

    private fun text(vararg blocks: String): String = buildJsonObject {
        put("isError", false)
        put("content", JsonArray(blocks.map { block -> buildJsonObject {
            put("type", JsonPrimitive("text"))
            put("text", JsonPrimitive(block))
        } }))
    }.toString()
}
