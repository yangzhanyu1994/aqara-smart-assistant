package com.aqaraassistant.app

import android.app.ActivityManager
import android.app.ApplicationExitInfo
import android.os.Bundle
import android.view.View
import android.view.WindowManager
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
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
import mcp.AqaraReadReply
import mcp.McpAuthorization
import mcp.McpCredentialProvider
import mcp.McpDiscoveryException
import mcp.McpRuntime
import mcp.SdkMcpSessionFactory

/** Manual debug acceptance only. No intents supply credentials, and no device writes exist here. */
class AqaraMcpSmokeActivity : ComponentActivity() {
    private val lifetime = SupervisorJob()
    private val work = CoroutineScope(lifetime + Dispatchers.Main.immediate)
    private var running: Job? = null
    private var client: McpRuntime? = null
    private var credential: SmokeSecret? = null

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
                        Text("Aqara MCP 验证 R4", style = MaterialTheme.typography.headlineSmall)
                        Text("仅 Debug。Token 只在本次连接期间保留在内存；不会保存、记录或显示家庭数据。切到后台会断开。")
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
                                Button(enabled = check in allowedReads && !busy && !closing, onClick = { read(check) }) {
                                    Text("只读查询${check.label}")
                                }
                            }
                        }
                    }
                }
            }
        }
    }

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
        if (!connected || check !in allowedReads || busy || closing) return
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
        val previous = client ?: return
        val task = running
        client = null
        running = null
        busy = false
        closing = true
        status = "已断开，已清除输入凭证。"
        work.launch {
            try {
                task?.cancelAndJoin()
                previous.unregister(AqaraMcp.serverId)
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
