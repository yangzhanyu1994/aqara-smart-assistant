package com.aqaraassistant.agent

import com.aqaraassistant.llm.LlmCapabilities
import com.aqaraassistant.llm.LlmEvent
import com.aqaraassistant.llm.LlmFinishReason
import com.aqaraassistant.llm.LlmGateway
import com.aqaraassistant.llm.LlmMessage
import com.aqaraassistant.llm.LlmRequest
import com.aqaraassistant.llm.LlmToolDefinition
import com.aqaraassistant.llm.LlmToolProposal
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class SmartHomeAgentOrchestratorTest {

    private fun sampleTools(): List<LlmToolDefinition> = listOf(
        LlmToolDefinition("list_home_devices", "查询设备", JsonObject(emptyMap())),
        LlmToolDefinition("control_light", "控制灯光", JsonObject(emptyMap())),
        LlmToolDefinition("run_scene", "执行场景", JsonObject(emptyMap())),
        LlmToolDefinition("create_ai_scene", "创建场景", JsonObject(emptyMap())),
        LlmToolDefinition("create_automation", "创建定时", JsonObject(emptyMap())),
        LlmToolDefinition("propose_local_automation", "自动化草案", JsonObject(emptyMap())),
        LlmToolDefinition("get_current_time", "当前时间", JsonObject(emptyMap())),
        LlmToolDefinition("read_calendar_events", "日历日程", JsonObject(emptyMap())),
        LlmToolDefinition("list_calendars", "日历列表", JsonObject(emptyMap())),
        LlmToolDefinition("get_current_location", "当前位置", JsonObject(emptyMap())),
        LlmToolDefinition("save_memory_fact", "保存记忆", JsonObject(emptyMap())),
        LlmToolDefinition("query_memory_graph", "检索记忆", JsonObject(emptyMap())),
        LlmToolDefinition("aqara__device_status_inquiry", "查询状态", JsonObject(emptyMap())),
        LlmToolDefinition("aqara__device_status_control", "控制设备", JsonObject(emptyMap())),
        LlmToolDefinition("aqara__scene_run", "运行场景", JsonObject(emptyMap())),
        LlmToolDefinition("aqara__device_firmware_upgrade", "固件升级", JsonObject(emptyMap())),
    )

    @Test
    fun toolSelectorCapsLocalModelToolBudgetAndPrioritizesRelevantTools() {
        val selected = ToolSelector.selectToolsForPrompt(
            prompt = "我要睡觉了，帮我检查一下家里还有哪些设备需要关闭",
            allTools = sampleTools(),
            isLocalModel = true,
            maxLocalTools = 8,
        )
        assertTrue(selected.size <= 8)
        assertTrue(selected.any { it.name == "list_home_devices" })
        assertTrue(selected.any { it.name == "control_light" })
        assertTrue(selected.any { it.name == "aqara__device_status_inquiry" })
    }

    @Test
    fun toolSelectorReturnsZeroToolsForSmallTalkAndSubsetsControlIntents() {
        val smallTalk = ToolSelector.selectToolsForPrompt(
            prompt = "你好，今天过得怎么样？",
            allTools = sampleTools(),
            isLocalModel = true,
            maxLocalTools = 4,
        )
        assertTrue(smallTalk.isEmpty())

        val control = ToolSelector.selectToolsForPrompt(
            prompt = "打开客厅主灯",
            allTools = sampleTools(),
            isLocalModel = true,
            maxLocalTools = 4,
        )
        assertTrue(control.size in 1..4)
        assertTrue(control.any { it.name == "control_light" || it.name == "aqara__device_status_control" })
    }

    @Test
    fun toolSelectorKeepsNonLightControlAvailableWithFourToolBudget() {
        for (prompt in listOf("空调调到26度", "关闭客厅窗帘", "开启风扇", "打开插座")) {
            val selected = ToolSelector.selectToolsForPrompt(
                prompt = prompt,
                allTools = sampleTools(),
                isLocalModel = true,
                maxLocalTools = 4,
            )
            assertTrue(selected.size <= 4, prompt)
            assertEquals("aqara__device_status_control", selected.first().name, prompt)
            assertTrue(selected.any { it.name == "aqara__device_status_inquiry" }, prompt)
        }
    }

    @Test
    fun blocksFabricatedSuccessClaimWhenZeroToolsCalledButAllowsQuestions() = runBlocking {
        // 1) 显式要求开灯调亮度，但模型未调用任何工具却口头宣称“已打开” -> 必须被拦截降级
        val lyingGateway = object : LlmGateway {
            override fun stream(request: LlmRequest): Flow<LlmEvent> = flow {
                emit(LlmEvent.TextDelta("客厅主灯已打开，亮度调节至50%。"))
                emit(LlmEvent.Finished(LlmFinishReason.STOP))
            }
        }
        val orchestrator = SmartHomeAgentOrchestrator(
            gateway = lyingGateway,
            executor = AgentToolExecutor { _, _ -> ToolExecutionOutcome.Failed("should not run") },
            config = AgentConfig(isLocalModel = true),
        )
        val blocked = orchestrator.run(
            modelName = "minicpm-v-4.7-1b",
            messages = listOf(LlmMessage.User("帮我打开客厅主灯，亮度调节到50%")),
            selectedTools = emptyList(),
        )
        assertEquals(AgentExecutionStatus.FAILED, blocked.status)
        assertTrue(blocked.reply.contains("未调用任何设备控制工具"))

        // 2) 纯提问“哪些灯是开着的”或“你能帮我控制设备吗”不应被误拦截
        val questionGateway = object : LlmGateway {
            override fun stream(request: LlmRequest): Flow<LlmEvent> = flow {
                emit(LlmEvent.TextDelta("客厅主灯当前是关闭状态。"))
                emit(LlmEvent.Finished(LlmFinishReason.STOP))
            }
        }
        val questionResult = SmartHomeAgentOrchestrator(
            gateway = questionGateway,
            executor = AgentToolExecutor { _, _ -> ToolExecutionOutcome.Failed("unused") },
            config = AgentConfig(isLocalModel = true),
        ).run(
            modelName = "minicpm-v-4.7-1b",
            messages = listOf(LlmMessage.User("看下家里哪些灯是开着的")),
            selectedTools = sampleTools(),
        )
        assertEquals(AgentExecutionStatus.SUCCESS, questionResult.status)
    }

    @Test
    fun executesBedtimeCheckMultiStepLoopAndReportsVerifiedSuccess() = runBlocking {
        var turn = 0
        val gateway = object : LlmGateway {
            override val capabilities = LlmCapabilities(supportsTools = true, isLocal = true)
            override fun stream(request: LlmRequest): Flow<LlmEvent> = flow {
                turn++
                when (turn) {
                    1 -> {
                        emit(LlmEvent.ToolProposed(LlmToolProposal("c1", "list_home_devices", JsonObject(emptyMap()))))
                        emit(LlmEvent.Finished(LlmFinishReason.TOOL_CALLS))
                    }
                    2 -> {
                        emit(
                            LlmEvent.ToolProposed(
                                LlmToolProposal(
                                    "c2",
                                    "control_light",
                                    buildJsonObject { put("device_name", "客厅主灯"); put("action", "off") },
                                ),
                            ),
                        )
                        emit(LlmEvent.Finished(LlmFinishReason.TOOL_CALLS))
                    }
                    else -> {
                        emit(LlmEvent.TextDelta("已检查并核实客厅主灯已关闭，祝你晚安。"))
                        emit(LlmEvent.Finished(LlmFinishReason.STOP))
                    }
                }
            }
        }
        val executor = AgentToolExecutor { proposal, _ ->
            when (proposal.name) {
                "list_home_devices" -> ToolExecutionOutcome.Success("客厅主灯：已开启", verified = true)
                "control_light" -> ToolExecutionOutcome.Success("「客厅主灯」：已关闭", verified = true)
                else -> ToolExecutionOutcome.Failed("unexpected")
            }
        }
        val orchestrator = SmartHomeAgentOrchestrator(gateway, executor, AgentConfig(isLocalModel = true))
        val result = orchestrator.run(
            modelName = "minicpm5-2b",
            messages = listOf(LlmMessage.User("我要睡觉了，帮我检查一下家里还有哪些设备需要关闭")),
            selectedTools = sampleTools().take(8),
        )
        assertEquals(AgentExecutionStatus.SUCCESS, result.status)
        assertEquals(2, result.traces.size)
        assertTrue(result.reply.contains("客厅主灯已关闭"))
    }

    @Test
    fun preventsFalseSuccessClaimWhenDeviceControlFailsOrUnknown() = runBlocking {
        var turn = 0
        val gateway = object : LlmGateway {
            override fun stream(request: LlmRequest): Flow<LlmEvent> = flow {
                turn++
                if (turn == 1) {
                    emit(
                        LlmEvent.ToolProposed(
                            LlmToolProposal(
                                "c1",
                                "control_light",
                                buildJsonObject { put("device_name", "客厅灯"); put("action", "off") },
                            ),
                        ),
                    )
                    emit(LlmEvent.Finished(LlmFinishReason.TOOL_CALLS))
                } else {
                    // 模拟模型试图虚报“已为您关好客厅灯”
                    emit(LlmEvent.TextDelta("好的，已为您关好客厅灯。"))
                    emit(LlmEvent.Finished(LlmFinishReason.STOP))
                }
            }
        }
        val executor = AgentToolExecutor { _, _ ->
            ToolExecutionOutcome.Failed("设备离线，状态未改变")
        }
        val orchestrator = SmartHomeAgentOrchestrator(gateway, executor)
        val result = orchestrator.run(
            modelName = "deepseek-chat",
            messages = listOf(LlmMessage.User("关客厅灯")),
            selectedTools = sampleTools(),
        )
        assertEquals(AgentExecutionStatus.FAILED, result.status)
        assertTrue(result.reply.contains("状态核查提示"))
        assertTrue(result.reply.contains("未成功") || result.reply.contains("不一致"))
    }

    @Test
    fun pausesForHighRiskConfirmationAndBlocksRetryingUnknownOutcomeWrites() = runBlocking {
        // 1) High-risk pause
        val highRiskGateway = object : LlmGateway {
            override fun stream(request: LlmRequest): Flow<LlmEvent> = flow {
                emit(LlmEvent.ToolProposed(LlmToolProposal("c1", "aqara__device_firmware_upgrade", JsonObject(emptyMap()))))
                emit(LlmEvent.Finished(LlmFinishReason.TOOL_CALLS))
            }
        }
        val highRiskExecutor = AgentToolExecutor { proposal, _ ->
            ToolExecutionOutcome.NeedsConfirmation(
                PendingConfirmation("conf-1", proposal.name, "固件升级", "高风险固件操作", proposal.arguments, "升级固件"),
            )
        }
        val highRiskResult = SmartHomeAgentOrchestrator(highRiskGateway, highRiskExecutor).run(
            modelName = "minicpm5-2b",
            messages = listOf(LlmMessage.User("升级固件")),
            selectedTools = sampleTools(),
        )
        assertEquals(AgentExecutionStatus.NEEDS_CONFIRMATION, highRiskResult.status)
        assertNotNull(highRiskResult.pendingConfirmation)

        // 2) Unknown outcome write must not be retried blindly
        var turn = 0
        var execCalls = 0
        val retryGateway = object : LlmGateway {
            override fun stream(request: LlmRequest): Flow<LlmEvent> = flow {
                turn++
                if (turn <= 2) {
                    emit(
                        LlmEvent.ToolProposed(
                            LlmToolProposal(
                                "c$turn",
                                "control_light",
                                buildJsonObject { put("device_name", "客厅灯"); put("action", "off") },
                            ),
                        ),
                    )
                    emit(LlmEvent.Finished(LlmFinishReason.TOOL_CALLS))
                } else {
                    emit(LlmEvent.TextDelta("设备执行结果未知，请手动确认。"))
                    emit(LlmEvent.Finished(LlmFinishReason.STOP))
                }
            }
        }
        val retryExecutor = AgentToolExecutor { _, _ ->
            execCalls++
            ToolExecutionOutcome.OutcomeUnknown("网络超时，结果未知")
        }
        val retryResult = SmartHomeAgentOrchestrator(retryGateway, retryExecutor).run(
            modelName = "minicpm5-2b",
            messages = listOf(LlmMessage.User("关灯")),
            selectedTools = sampleTools(),
        )
        assertEquals(1, execCalls)
        assertEquals(AgentExecutionStatus.OUTCOME_UNKNOWN, retryResult.status)
        assertTrue(retryResult.traces.any { it.status == "BLOCKED_RETRY" })
    }

    @Test
    fun rejectsReopeningALightAndStopsBeforeTheFifthRound() = runBlocking {
        var turns = 0
        val executed = mutableListOf<String>()
        val gateway = object : LlmGateway {
            override fun stream(request: LlmRequest): Flow<LlmEvent> = flow {
                turns++
                val proposal = when (turns) {
                    1 -> LlmToolProposal("c1", "control_light", buildJsonObject {
                        put("device_name", "客厅射灯")
                        put("action", "off")
                    })
                    2 -> LlmToolProposal("c2", "list_home_devices", JsonObject(emptyMap()))
                    3 -> LlmToolProposal("c3", "control_light", buildJsonObject {
                        put("device_name", "客厅主灯")
                        put("action", "off")
                    })
                    4 -> LlmToolProposal("c4", "control_light", buildJsonObject {
                        put("device_name", "客厅射灯")
                        put("action", "on")
                    })
                    else -> LlmToolProposal("c5", "control_light", buildJsonObject {
                        put("device_name", "客厅灯带")
                        put("action", "off")
                    })
                }
                emit(LlmEvent.ToolProposed(proposal))
                emit(LlmEvent.Finished(LlmFinishReason.TOOL_CALLS))
            }
        }
        val orchestrator = SmartHomeAgentOrchestrator(
            gateway = gateway,
            executor = AgentToolExecutor { proposal, _ ->
                val action = proposal.arguments["action"]?.toString().orEmpty()
                executed += "${proposal.name}:$action"
                ToolExecutionOutcome.Success("ok", verified = true)
            },
            config = AgentConfig(maxRounds = 5, isLocalModel = true),
        )
        val result = orchestrator.run(
            modelName = "MiniCPM-V-4.7-1B",
            messages = listOf(
                LlmMessage.User("打开客厅射灯，亮度2%，色温3000K"),
                LlmMessage.Assistant("「客厅射灯」：已开启，亮度已调至 2%，色温已调至 3000K"),
                LlmMessage.User("关闭客厅所有灯"),
            ),
            selectedTools = sampleTools(),
        )
        assertEquals(4, turns)
        assertEquals(listOf("control_light:\"off\"", "list_home_devices:", "control_light:\"off\""), executed)
        assertTrue(executed.none { it.substringAfter(':').contains("on") })
        assertTrue(result.traces.any { it.status == "DENIED_CONTRADICTION" })
        assertTrue(result.reply.contains("阻止"))
        assertEquals(AgentExecutionStatus.PARTIAL_SUCCESS, result.status)
    }

    @Test
    fun scopedBrightnessUsesModelOnceAndReportsVerifiedToolResult() = runBlocking {
        val userText = "把客厅所有灯亮度都调到100%，打开。"
        val tool = RoomLightLevelIntent.toolDefinition()
        val args = buildJsonObject { put("room", "客厅"); put("brightness", 100) }
        var rounds = 0
        var calls = 0
        var shownBeforeReadback = false
        val gateway = object : LlmGateway {
            override fun stream(request: LlmRequest): Flow<LlmEvent> = flow {
                rounds++
                assertEquals(listOf(tool.name), request.tools.map { it.name })
                assertEquals(userText, (request.messages.last() as LlmMessage.User).text)
                emit(LlmEvent.TextDelta("全部已经开启"))
                emit(LlmEvent.ToolProposed(LlmToolProposal("a", tool.name, args)))
                emit(LlmEvent.ToolProposed(LlmToolProposal("b", tool.name, args)))
                emit(LlmEvent.Finished(LlmFinishReason.TOOL_CALLS))
            }
        }
        val result = SmartHomeAgentOrchestrator(gateway, AgentToolExecutor { proposal, _ ->
            calls++
            assertEquals(args, proposal.arguments)
            ToolExecutionOutcome.SubmittedUnconfirmed("主灯已开启且亮度 100%；灯带暂未确认。")
        }).run("MiniCPM-cloud", listOf(LlmMessage.User(userText)), listOf(tool),
            onTextDelta = { _, _ -> shownBeforeReadback = true })
        assertEquals(1, rounds)
        assertEquals(1, calls)
        assertTrue(!shownBeforeReadback)
        assertEquals(AgentExecutionStatus.PARTIAL_SUCCESS, result.status)
        assertEquals("主灯已开启且亮度 100%；灯带暂未确认。", result.reply)
    }

    @Test
    fun scopedLightCannotUseRawMcpAndDoesNotRepeatUnknownWrite() = runBlocking {
        val tool = RoomLightLevelIntent.toolDefinition()
        val args = buildJsonObject { put("room", "客厅"); put("brightness", 100) }
        val gateway = object : LlmGateway {
            override fun stream(request: LlmRequest): Flow<LlmEvent> = flow {
                emit(LlmEvent.ToolProposed(LlmToolProposal("raw", "aqara__fuzzy_device_batch_control", args)))
                emit(LlmEvent.ToolProposed(LlmToolProposal("a", tool.name, args)))
                emit(LlmEvent.ToolProposed(LlmToolProposal("b", tool.name, args)))
                emit(LlmEvent.Finished(LlmFinishReason.TOOL_CALLS))
            }
        }
        val writes = mutableListOf<String>()
        val result = SmartHomeAgentOrchestrator(gateway, AgentToolExecutor { proposal, _ ->
            writes += proposal.name
            ToolExecutionOutcome.OutcomeUnknown("开灯调光未确认，请读回状态。")
        }).run("MiniCPM-cloud", listOf(LlmMessage.User("把客厅所有灯开到100%")), listOf(tool))
        assertEquals(listOf(tool.name), writes)
        assertTrue(result.traces.any { it.status == "DENIED" })
        assertEquals(AgentExecutionStatus.OUTCOME_UNKNOWN, result.status)
    }

    @Test
    fun scopedLightNeverClaimsSuccessWithoutVerifiedToolExecution() = runBlocking {
        val tool = BulkLightIntent.toolDefinition()
        val gateway = object : LlmGateway {
            override fun stream(request: LlmRequest): Flow<LlmEvent> = flow {
                emit(LlmEvent.TextDelta("已打开客厅所有的灯。"))
                emit(LlmEvent.Finished(LlmFinishReason.STOP))
            }
        }
        var shown = false
        val result = SmartHomeAgentOrchestrator(gateway, AgentToolExecutor { _, _ ->
            error("No tool was proposed")
        }).run("MiniCPM-cloud", listOf(LlmMessage.User("全部打开客厅所有的灯。")), listOf(tool),
            onTextDelta = { _, _ -> shown = true })
        assertEquals(AgentExecutionStatus.FAILED, result.status)
        assertTrue(result.reply.contains("未向设备发送指令"))
        assertTrue(!shown)
    }

    @Test
    fun batchPowerToolCompletesInOneRound() = runBlocking {
        var turns = 0
        var calls = 0
        val gateway = object : LlmGateway {
            override fun stream(request: LlmRequest): Flow<LlmEvent> = flow {
                turns++
                if (turns == 1) {
                    emit(LlmEvent.ToolProposed(LlmToolProposal(
                        "c1",
                        "set_devices_power",
                        buildJsonObject { put("room", "客厅"); put("power", "off") },
                    )))
                    emit(LlmEvent.Finished(LlmFinishReason.TOOL_CALLS))
                } else {
                    emit(LlmEvent.ToolProposed(LlmToolProposal(
                        "c2",
                        "control_light",
                        buildJsonObject { put("device_name", "客厅射灯"); put("action", "on") },
                    )))
                    emit(LlmEvent.Finished(LlmFinishReason.TOOL_CALLS))
                }
            }
        }
        val orchestrator = SmartHomeAgentOrchestrator(
            gateway = gateway,
            executor = AgentToolExecutor { _, _ ->
                calls++
                ToolExecutionOutcome.Success("已关闭客厅的灯：主灯、灯带、射灯。", verified = true)
            },
            config = AgentConfig(maxRounds = 5, isLocalModel = true),
        )
        val tools = sampleTools() + LlmToolDefinition("set_devices_power", "批量开关", JsonObject(emptyMap()))
        val result = orchestrator.run(
            modelName = "MiniCPM-V-4.7-1B",
            messages = listOf(LlmMessage.User("关闭客厅所有灯")),
            selectedTools = tools,
        )
        assertEquals(1, turns)
        assertEquals(1, calls)
        assertEquals("已关闭客厅的灯：主灯、灯带、射灯。", result.reply)
        assertEquals(AgentExecutionStatus.SUCCESS, result.status)
    }

    @Test
    fun failedBatchPowerDoesNotContinueTheLoop() = runBlocking {
        var turns = 0
        val gateway = object : LlmGateway {
            override fun stream(request: LlmRequest): Flow<LlmEvent> = flow {
                turns++
                if (turns == 1) {
                    emit(LlmEvent.ToolProposed(LlmToolProposal(
                        "c1",
                        "set_devices_power",
                        buildJsonObject { put("room", "客厅"); put("power", "off") },
                    )))
                    emit(LlmEvent.Finished(LlmFinishReason.TOOL_CALLS))
                } else {
                    emit(LlmEvent.ToolProposed(LlmToolProposal(
                        "c2",
                        "control_light",
                        buildJsonObject { put("device_name", "客厅射灯"); put("action", "on") },
                    )))
                    emit(LlmEvent.Finished(LlmFinishReason.TOOL_CALLS))
                }
            }
        }
        val orchestrator = SmartHomeAgentOrchestrator(
            gateway = gateway,
            executor = AgentToolExecutor { _, _ ->
                ToolExecutionOutcome.Failed("已关闭客厅的灯：主灯、灯带。未能确认：射灯（回读仍为开启）。")
            },
            config = AgentConfig(maxRounds = 5, isLocalModel = true),
        )
        val tools = sampleTools() + LlmToolDefinition("set_devices_power", "批量开关", JsonObject(emptyMap()))
        val result = orchestrator.run(
            modelName = "MiniCPM-V-4.7-1B",
            messages = listOf(LlmMessage.User("关闭客厅所有灯")),
            selectedTools = tools,
        )
        assertEquals(1, turns)
        assertTrue(result.reply.contains("射灯"))
        assertTrue(result.reply.contains("未能确认"))
        assertEquals(AgentExecutionStatus.PARTIAL_SUCCESS, result.status)
    }

    @Test
    fun supportsCancellationWithoutSwallowingCancellationException() = runBlocking {
        val slowGateway = object : LlmGateway {
            override fun stream(request: LlmRequest): Flow<LlmEvent> = flow {
                delay(5_000L)
                emit(LlmEvent.Finished(LlmFinishReason.STOP))
            }
        }
        val orchestrator = SmartHomeAgentOrchestrator(slowGateway, AgentToolExecutor { _, _ -> ToolExecutionOutcome.Failed("no") })
        val job = async {
            orchestrator.run("m", listOf(LlmMessage.User("hi")), sampleTools())
        }
        delay(100L)
        job.cancel()
        val cancelled = try {
            job.await()
            false
        } catch (_: CancellationException) {
            true
        }
        assertTrue(cancelled)
    }
}
