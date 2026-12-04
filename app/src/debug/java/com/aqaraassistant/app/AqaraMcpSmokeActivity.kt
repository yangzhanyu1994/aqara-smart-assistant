package com.aqaraassistant.app

import android.app.ActivityManager
import android.app.ApplicationExitInfo
import android.os.Bundle
import android.view.View
import android.view.WindowManager
import java.io.File
import java.text.Normalizer
import java.util.concurrent.atomic.AtomicBoolean
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import host.ToolId
import host.ToolResult
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import mcp.AqaraMcp
import mcp.AqaraLightChange
import mcp.AqaraLightDiscovery
import mcp.AqaraLightEndpoint
import mcp.AqaraLightPowerController
import mcp.AqaraLightProblem
import mcp.AqaraLightReading
import mcp.AqaraPower
import mcp.AqaraReadReply
import mcp.McpAuthorization
import mcp.McpCredentialProvider
import mcp.McpDiscoveryException
import mcp.McpRuntime
import mcp.SdkMcpSessionFactory

/** Manual debug acceptance only. No intent may supply credentials or initiate a device operation. */
class AqaraMcpSmokeActivity : ComponentActivity() {
    private val lifetime = SupervisorJob()
    private val work = CoroutineScope(lifetime + Dispatchers.Main.immediate)
    private var running: Job? = null
    private var client: McpRuntime? = null
    private var credential: SmokeSecret? = null
    private var lightController: AqaraLightPowerController? = null

    // Do not use rememberSaveable, SavedStateHandle, or a persistent store for these values.
    private var tokenInput by mutableStateOf("")
    private var priorExitHint by mutableStateOf<String?>(null)
    private var safeNames by mutableStateOf(emptyList<String>())
    private var namesTotal by mutableStateOf(0)
    private var allowedReads by mutableStateOf(emptySet<ReadCheck>())
    private var busy by mutableStateOf(false)
    private var closing by mutableStateOf(false)
    private var connected by mutableStateOf(false)
    private var status by mutableStateOf("未连接。请输入从 Aqara Agent 获取的 Bearer Token。")
    private var lights by mutableStateOf(emptyList<LightChoice>())
    private var selectedLight by mutableStateOf<LightChoice?>(null)
    private var selectedPower by mutableStateOf<AqaraPower?>(null)
    private var pendingChange by mutableStateOf<PendingChange?>(null)
    private var writingLight = false
    private var lightStatus by mutableStateOf(LIGHT_IDLE)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        enableEdgeToEdge()
        priorExitHint = recentExitHint()
        installCrashMarker(File(noBackupFilesDir, "mcp-debug-exit"))
        probeStage = "idle"
        window.decorView.importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS
        setContent {
            MaterialTheme {
                Surface(Modifier.fillMaxSize()) {
                    Column(
                        Modifier.safeDrawingPadding().verticalScroll(rememberScrollState()).padding(20.dp),
                        verticalArrangement = Arrangement.spacedBy(14.dp),
                    ) {
                        Text("Aqara MCP 验证 · M1 Debug", style = MaterialTheme.typography.headlineSmall)
                        Text("这是工程验证页，不是 V3 正式界面。Token 只在本次连接期间保留在内存。切到后台会断开并清除灯具列表。")
                        if (!connected && !busy && !closing) {
                            OutlinedTextField(
                                value = tokenInput,
                                onValueChange = { if (it.length <= 8_192) tokenInput = it },
                                label = { Text("Bearer Token") },
                                modifier = Modifier.fillMaxWidth(),
                                singleLine = true,
                                visualTransformation = PasswordVisualTransformation(),
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                            )
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(
                                enabled = !connected && !busy && !closing && tokenInput.isNotBlank(),
                                onClick = ::connect,
                            ) { Text("连接并发现工具") }
                            OutlinedButton(enabled = !closing && (connected || busy), onClick = { disconnect() }) {
                                Text("断开")
                            }
                        }
                        priorExitHint?.let { Text(it) }
                        Text(status)
                        if (connected) {
                            Text("发现工具：$namesTotal")
                            if (safeNames.isNotEmpty()) Text(safeNames.joinToString("、"))
                            if (namesTotal > safeNames.size) Text("其余工具名不显示。")
                            for (check in ReadCheck.entries) {
                                Button(
                                    enabled = check in allowedReads && !busy && !closing && pendingChange == null,
                                    onClick = { read(check) },
                                ) {
                                    Text("只读查询${check.label}")
                                }
                            }
                            LightControls()
                        }
                    }
                }
            }
        }
    }

    @Composable
    private fun LightControls() {
        val ready = !busy && !closing && pendingChange == null
        Text("单灯开关验证", style = MaterialTheme.typography.titleMedium)
        Text("仅在此页显示灯具名称和房间。不记录设备标识，不切换家庭。发送开关前会单独确认。")
        OutlinedButton(enabled = ready, onClick = ::loadLights) { Text("加载可控灯具") }
        Text(lightStatus)
        if (lights.isNotEmpty()) {
            LazyColumn(Modifier.heightIn(max = 240.dp)) {
                items(lights) { choice ->
                    OutlinedButton(
                        enabled = ready && selectedLight !== choice,
                        onClick = { selectLight(choice) },
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text(choice.label) }
                }
            }
        }
        selectedLight?.let { choice ->
            Text("已选：${choice.label}")
            Text(selectedPower?.let { "已读取状态：${it.label}" } ?: "未读取当前状态")
            OutlinedButton(enabled = ready, onClick = { readLight(choice) }) { Text("读取灯具状态") }
            selectedPower?.let { current ->
                val desired = if (current == AqaraPower.ON) AqaraPower.OFF else AqaraPower.ON
                Button(enabled = ready, onClick = { proposeChange(choice, current, desired) }) {
                    Text(desired.action)
                }
            }
        }
        pendingChange?.let { change ->
            AlertDialog(
                onDismissRequest = { if (pendingChange === change) pendingChange = null },
                title = { Text("确认${change.desired.action}？") },
                text = {
                    Text("灯具：${change.choice.label}\n上次读取：${change.expected.label}\n本次操作：${change.desired.action}\n仅授权本次操作。")
                },
                confirmButton = {
                    TextButton(onClick = { confirmChange(change) }) { Text("确认${change.desired.action}") }
                },
                dismissButton = {
                    TextButton(onClick = { if (pendingChange === change) pendingChange = null }) { Text("取消") }
                },
            )
        }
    }

    private fun loadLights() {
        val secret = credential ?: return
        if (!canUseLights()) return
        clearLightUi()
        val controller = lightController ?: AqaraLightPowerController(
            factory = SdkMcpSessionFactory(receiveServerEvents = false),
            credentials = McpCredentialProvider { id ->
                check(id == AqaraMcp.serverId) { "Unexpected MCP credential request" }
                secret.read()
            },
        ).also { lightController = it }
        lightStatus = "正在查找当前家庭内可兼容的灯具…"
        runLightOperation(controller, "未能加载兼容灯具；未发送开关指令。") {
            when (val result = controller.discover()) {
                is AqaraLightDiscovery.Ready -> {
                    if (lightController !== controller) return@runLightOperation
                    val choices = result.endpoints.mapNotNull { it.asChoice() }
                    // Never ask a user to approve an indistinguishable light by showing an ID.
                    lights = choices.groupBy { it.label.lowercase() }.values.mapNotNull { it.singleOrNull() }
                    lightStatus = when {
                        lights.isEmpty() -> "没有可明确识别的兼容灯具；未发送开关指令。"
                        lights.size < result.endpoints.size -> "请选择一盏灯；重名或无清晰名称的灯具已隐藏。"
                        else -> "请选择一盏灯，再读取状态。"
                    }
                }
                is AqaraLightDiscovery.Unavailable -> if (lightController === controller) {
                    lightStatus = when (result.problem) {
                        AqaraLightProblem.HOME_SELECTION_REQUIRED ->
                            "请先在 Aqara 中选定家庭，再加载灯具。本页不会切换家庭。"
                        AqaraLightProblem.AMBIGUOUS_TARGET ->
                            "服务返回的灯具无法唯一识别；未发送开关指令。"
                        else -> "未能确认兼容灯具；未发送开关指令。"
                    }
                }
            }
        }
    }

    private fun selectLight(choice: LightChoice) {
        if (!canUseLights() || lights.none { it === choice }) return
        selectedLight = choice
        selectedPower = null
        lightStatus = "请读取所选灯具的状态。"
    }

    private fun readLight(choice: LightChoice) {
        val controller = lightController ?: return
        if (!canUseLights() || selectedLight !== choice) return
        selectedPower = null
        lightStatus = "正在读取所选灯具的状态…"
        runLightOperation(controller, "未能确认灯具状态；未发送开关指令。") {
            val result = controller.read(choice.endpoint)
            if (lightController !== controller || selectedLight !== choice) return@runLightOperation
            when (result) {
                is AqaraLightReading.Ready -> {
                    selectedPower = result.power
                    lightStatus = "已读取状态。要修改开关，请先确认。"
                }
                is AqaraLightReading.Unavailable -> lightStatus = when (result.problem) {
                    AqaraLightProblem.OFFLINE -> "灯具离线；未发送开关指令。"
                    AqaraLightProblem.TARGET_CHANGED -> "所选灯具已变化。请重新加载灯具；未发送开关指令。"
                    else -> "未能确认灯具状态；未发送开关指令。"
                }
            }
        }
    }

    private fun proposeChange(choice: LightChoice, expected: AqaraPower, desired: AqaraPower) {
        if (!canUseLights() || selectedLight !== choice || selectedPower != expected || expected == desired) return
        pendingChange = PendingChange(choice, expected, desired)
    }

    private fun confirmChange(change: PendingChange) {
        val controller = lightController ?: return
        if (pendingChange !== change) return
        // Consume the dialog before calling the isolated controller. A second tap is not authorization.
        pendingChange = null
        if (!canUseLights() || selectedLight !== change.choice || selectedPower != change.expected) return
        selectedPower = null
        writingLight = true
        lightStatus = "正在复核状态；若状态未改变，仅发送一次指令，然后独立回读…"
        runLightOperation(controller, "操作结果未能确认；不会自动重试。请手动读取状态。") {
            val result = controller.setPower(change.choice.endpoint, change.expected, change.desired)
            if (lightController !== controller || selectedLight !== change.choice) return@runLightOperation
            // Even a verified operation requires a fresh explicit read before another change.
            lightStatus = when (result) {
                is AqaraLightChange.Verified -> "独立回读已确认：${result.power.label}。"
                is AqaraLightChange.NotSent -> when (result.problem) {
                    AqaraLightProblem.STATE_CHANGED -> "灯具状态已变化，未发送指令。请重新读取状态。"
                    AqaraLightProblem.TARGET_CHANGED -> "所选灯具已变化，未发送指令。请重新加载灯具。"
                    AqaraLightProblem.OFFLINE -> "灯具离线，未发送指令。"
                    else -> "未发送开关指令。请重新读取状态后再决定是否操作。"
                }
                is AqaraLightChange.NotVerified -> result.observed?.let {
                    "未能确认操作成功；独立回读为${it.label}。不会自动重试。"
                } ?: "操作结果未能独立确认；不会自动重试。请手动读取状态。"
            }
        }
    }

    private fun canUseLights() = connected && !busy && !closing && pendingChange == null

    private fun runLightOperation(
        controller: AqaraLightPowerController,
        failureMessage: String,
        operation: suspend () -> Unit,
    ) {
        busy = true
        probeStage = "read"
        running = work.launch {
            try {
                operation()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                if (lightController === controller) lightStatus = failureMessage
            } finally {
                if (lightController === controller) {
                    writingLight = false
                    busy = false
                    probeStage = "ready"
                }
            }
        }
    }

    private fun clearLightUi() {
        lights = emptyList()
        selectedLight = null
        selectedPower = null
        pendingChange = null
        lightStatus = LIGHT_IDLE
    }

    private fun AqaraLightEndpoint.asChoice(): LightChoice? {
        val device = cleanLabel(deviceName) ?: return null
        val room = if (roomName.isBlank()) null else cleanLabel(roomName) ?: return null
        val channel = (cleanLabel(endpointName) ?: return null).takeUnless { it == device }
        val label = listOfNotNull(room, device, channel).joinToString(" / ")
        return LightChoice(this, label)
    }

    private fun cleanLabel(raw: String?): String? {
        if (raw == null || raw.length > 160) return null
        return Normalizer.normalize(raw, Normalizer.Form.NFKC)
            .filterNot { Character.isISOControl(it) || Character.getType(it) == Character.FORMAT.toInt() }
            .trim().takeIf { it.isNotBlank() && it.length <= 80 }
    }

    private val AqaraPower.label get() = if (this == AqaraPower.ON) "开" else "关"
    private val AqaraPower.action get() = if (this == AqaraPower.ON) "开灯" else "关灯"

    private class LightChoice(val endpoint: AqaraLightEndpoint, val label: String)
    private class PendingChange(val choice: LightChoice, val expected: AqaraPower, val desired: AqaraPower)

    private fun connect() {
        if (client != null || busy || closing) return
        val chars = tokenInput.trim().toCharArray()
        tokenInput = ""
        if (chars.isEmpty() || chars.any { it !in '!'..'~' }) {
            chars.fill('\u0000')
            status = "Token 格式无效。请输入原始凭证，不要添加 Bearer 前缀。"
            return
        }
        val secret = SmokeSecret(chars)
        credential = secret
        val runtime = McpRuntime(
            factory = SdkMcpSessionFactory(receiveServerEvents = false),
            credentials = McpCredentialProvider { id ->
                check(id == AqaraMcp.serverId) { "Unexpected MCP credential request" }
                secret.read()
            },
            authorization = McpAuthorization { id, arguments ->
                arguments.isEmpty() && allowedReads.any { it.toolId == id } &&
                    AqaraMcp.readOnlyPolicy().permits(id, arguments)
            },
        )
        runtime.register(AqaraMcp.config())
        client = runtime
        busy = true
        probeStage = "discover"
        status = "正在连接 Aqara 并发现工具…"
        running = work.launch {
            try {
                val tools = try {
                    runtime.discoverServer(AqaraMcp.serverId)
                } finally {
                    // This diagnostic does not need a live background session while the user reads the page.
                    runtime.unregister(AqaraMcp.serverId)
                }
                if (client !== runtime) return@launch
                namesTotal = tools.size
                // Tool/server content is not assumed safe; render only known public names.
                safeNames = tools.map { it.id.name }.filter { it in PUBLIC_READ_TOOLS }.distinct()
                allowedReads = ReadCheck.entries.filter { check ->
                    tools.singleOrNull { it.id == check.toolId }?.inputSchemaJson
                        ?.let { explicitlyAllowsEmptyObject(it, check.optionalParameters) } == true
                }.toSet()
                probeStage = "ready"
                connected = true
                status = if (allowedReads.isNotEmpty()) {
                    "工具发现成功。验证页保持打开；每次点击才建立短连接并发出只读查询。"
                } else {
                    "工具发现成功，但未发现符合空参数条件的受支持工具；未启用查询。"
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: McpDiscoveryException) {
                if (client === runtime) {
                    closeAfterFailure(runtime, when (e.failureCode) {
                        "timeout" -> "工具发现超时，未执行任何工具。请检查网络后重连。"
                        "invalid_discovery" -> "服务返回无法接受的工具定义，已断开。"
                        else -> "连接或工具发现失败。请检查 Token 有效期及网络后重连。"
                    })
                }
            } catch (_: Exception) {
                if (client === runtime) closeAfterFailure(runtime, "连接失败，未执行任何工具。")
            } finally {
                if (client === runtime) busy = false
            }
        }
    }

    private fun read(check: ReadCheck) {
        val runtime = client ?: return
        if (!connected || check !in allowedReads || busy || closing || pendingChange != null) return
        busy = true
        probeStage = "read"
        status = "正在向 Aqara 发送一次只读${check.label}查询…"
        running = work.launch {
            try {
                val label = when (val reply = readOnce(runtime, check)) {
                    is ToolResult.Success -> withContext(Dispatchers.Default) {
                        recognizeList(reply.contentJson, check)
                    }
                    is ToolResult.Failure -> when (reply.code) {
                        "outcome_unknown", "timeout" -> "查询超时或结果未确认；未执行设备控制。"
                        "tool_error" -> "Aqara 返回只读查询错误；未展示服务原文。"
                        "schema_changed" -> "工具定义已变化；未发送查询。请断开后重新发现。"
                        else -> "未能确认${check.label}查询结果。"
                    }
                }
                if (client === runtime) status = label
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                if (client === runtime) status = "未能确认${check.label}查询结果。"
            } finally {
                if (client === runtime) {
                    probeStage = "ready"
                    busy = false
                }
            }
        }
    }

    private suspend fun readOnce(runtime: McpRuntime, check: ReadCheck): ToolResult {
        runtime.register(AqaraMcp.config())
        return try {
            val currentSchema = runtime.discoverServer(AqaraMcp.serverId)
                .singleOrNull { it.id == check.toolId }?.inputSchemaJson
            if (currentSchema == null || !explicitlyAllowsEmptyObject(currentSchema, check.optionalParameters)) {
                ToolResult.Failure("schema_changed", "The current tool no longer accepts this test.")
            } else {
                runtime.invoke(check.toolId, "{}")
            }
        } finally {
            runtime.unregister(AqaraMcp.serverId)
        }
    }

    private fun recentExitHint(): String? {
        val exit = runCatching {
            getSystemService(ActivityManager::class.java)
                ?.getHistoricalProcessExitReasons(packageName, 0, 1)
                ?.firstOrNull()
        }.getOrNull() ?: return null
        val ageMillis = System.currentTimeMillis() - exit.timestamp
        if (ageMillis !in 0L..600_000L) return null
        return when (exit.reason) {
            ApplicationExitInfo.REASON_CRASH -> {
                val code = readCrashMarker(File(noBackupFilesDir, "mcp-debug-exit"), exit.timestamp)
                "诊断：Android 记录到最近一次运行崩溃（${code ?: "A1"}）。"
            }
            ApplicationExitInfo.REASON_CRASH_NATIVE -> "诊断：Android 记录到最近一次原生进程崩溃（A2）。"
            ApplicationExitInfo.REASON_ANR -> "诊断：Android 记录到最近一次应用无响应（A3）。"
            ApplicationExitInfo.REASON_LOW_MEMORY -> "诊断：Android 因内存不足结束了最近一次进程（A4）。"
            else -> null
        }
    }

    private suspend fun closeAfterFailure(runtime: McpRuntime, message: String) {
        status = message
        probeStage = "idle"
        credential?.clear()
        credential = null
        allowedReads = emptySet()
        clearLightUi()
        connected = false
        closing = true
        try {
            runtime.unregister(AqaraMcp.serverId)
        } finally {
            if (client === runtime) {
                client = null
                running = null
                busy = false
                closing = false
            }
        }
    }

    private fun disconnect() {
        probeStage = "idle"
        tokenInput = ""
        credential?.clear()
        credential = null
        allowedReads = emptySet()
        safeNames = emptyList()
        namesTotal = 0
        connected = false
        val wasWriting = writingLight
        writingLight = false
        clearLightUi()
        val oldLightController = lightController
        lightController = null
        val previous = client ?: return
        val task = running
        client = null
        running = null
        busy = false
        closing = true
        status = if (wasWriting) {
            "已断开并清除凭证。先前的开关操作结果不明；重连后请手动读取状态。"
        } else {
            "已断开，已清除输入凭证。"
        }
        work.launch {
            try {
                task?.cancelAndJoin()
                try {
                    oldLightController?.close()
                } finally {
                    previous.unregister(AqaraMcp.serverId)
                }
            } finally {
                closing = false
            }
        }
    }

    override fun onStop() {
        disconnect()
        super.onStop()
    }

    override fun onDestroy() {
        disconnect()
        lifetime.complete()
        super.onDestroy()
    }

    private class SmokeSecret(private val chars: CharArray) {
        @Synchronized fun read(): String {
            check(chars.firstOrNull() != '\u0000') { "MCP credential is no longer available" }
            return String(chars)
        }
        @Synchronized fun clear() = chars.fill('\u0000')
    }

    private enum class ReadCheck(
        val label: String, val toolName: String, val kind: AqaraReadReply.Kind,
        val optionalParameters: Set<String> = emptySet(),
    ) {
        HOME("家庭", "all_homes_inquiry", AqaraReadReply.Kind.HOME),
        ROOM("房间", "position_base_inquiry", AqaraReadReply.Kind.ROOM),
        DEVICE("设备", "device_base_inquiry", AqaraReadReply.Kind.DEVICE, setOf("position_ids", "device_types"));

        val toolId: ToolId get() = ToolId(AqaraMcp.serverId, toolName)
    }

    private companion object {
        const val LIGHT_IDLE = "尚未加载兼容灯具。"
        private val markerInstalled = AtomicBoolean(false)
        @Volatile private var probeStage = "idle"
        private val validMarker = Regex("A1-(idle|discover|ready|read)-(ui|runtime|sdk|http|other)-[0-9]{1,5}")

        // Debug-only breadcrumb: never serialize throwables, messages, input, or stack traces.
        private fun installCrashMarker(file: File) {
            val prior = Thread.getDefaultUncaughtExceptionHandler() ?: return
            if (!markerInstalled.compareAndSet(false, true)) return
            Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
                try {
                    val frame = throwable.stackTrace.firstOrNull()
                    val owner = frame?.className.orEmpty()
                    val category = when {
                        owner.startsWith("com.aqaraassistant.app.") || owner.startsWith("androidx.compose.") -> "ui"
                        owner.startsWith("mcp.") -> "runtime"
                        owner.startsWith("io.modelcontextprotocol.") -> "sdk"
                        owner.startsWith("okhttp3.") || owner.startsWith("io.ktor.") -> "http"
                        else -> "other"
                    }
                    val line = frame?.lineNumber?.takeIf { it in 1..99999 } ?: 0
                    file.writeText("${System.currentTimeMillis()}|A1-$probeStage-$category-$line")
                } catch (_: Exception) {
                    // Let Android's original crash handler run even if the breadcrumb cannot be written.
                } finally {
                    prior.uncaughtException(thread, throwable)
                }
            }
        }

        private fun readCrashMarker(file: File, exitTimestamp: Long): String? = runCatching {
            if (file.length() !in 1L..100L) return@runCatching null
            val parts = file.readText().split('|', limit = 2)
            val markerTime = parts.getOrNull(0)?.toLongOrNull() ?: return@runCatching null
            val code = parts.getOrNull(1) ?: return@runCatching null
            code.takeIf { validMarker.matches(it) && kotlin.math.abs(exitTimestamp - markerTime) < 60_000 }
        }.getOrNull()

        val PUBLIC_READ_TOOLS = setOf(
            "all_homes_inquiry", "position_base_inquiry", "device_base_inquiry",
            "device_status_inquiry", "scene_base_inquiry", "automation_base_inquiry",
        )

        // Only accept the documented shape as projected by the SDK; complex schemas fail closed.
        fun explicitlyAllowsEmptyObject(source: String, optionalParameters: Set<String>): Boolean {
            if (source.length > 32_768) return false
            val schema = runCatching { Json.parseToJsonElement(source) as? JsonObject }.getOrNull() ?: return false
            if (schema["type"] != JsonPrimitive("object") ||
                schema.keys.any { it !in setOf("type", "properties", "required", "\$defs", "\$schema", "additionalProperties") }) {
                return false
            }
            val properties = schema["properties"]
            if (properties != null && (properties !is JsonObject || properties.keys.any { it !in optionalParameters })) return false
            if (schema["required"]?.let { it !is JsonArray || it.isNotEmpty() } == true) return false
            return schema["\$defs"]?.let { it is JsonObject && it.isEmpty() } ?: true
        }

        private fun recognizeList(source: String, check: ReadCheck): String {
            val outcome = AqaraReadReply.recognize(source, check.kind)
            return when (outcome.outcome) {
                AqaraReadReply.Outcome.RECOGNIZED ->
                    "已识别${check.label}列表；未显示任何详情，未执行设备控制。"
                AqaraReadReply.Outcome.EMPTY ->
                    "已识别为空的${check.label}列表（${outcome.code}）；未确认能读取非空数据。"
                AqaraReadReply.Outcome.HOME_SELECTION_REQUIRED ->
                    "Aqara 检测到多个家庭，需要先选择家庭（${outcome.code}）。此测试入口不会更改家庭设置。"
                AqaraReadReply.Outcome.SERVICE_ERROR ->
                    "服务返回错误（${outcome.code}）；未显示服务原文。"
                AqaraReadReply.Outcome.UNRECOGNIZED ->
                    "收到工具响应但仍无法识别${check.label}列表（${outcome.code}）。这个代码不含家庭数据。"
            }
        }
    }
}
