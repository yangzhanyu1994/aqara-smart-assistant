package com.aqaraassistant.app

import android.Manifest
import android.app.Application
import kotlin.coroutines.coroutineContext
import android.content.pm.PackageManager
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.TextButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import coil.ImageLoader
import coil.compose.rememberAsyncImagePainter
import coil.decode.SvgDecoder
import com.aqaraassistant.app.assistant.V3AssistantMode
import com.aqaraassistant.app.assistant.V3AssistantScreen
import com.aqaraassistant.app.assistant.V3AssistantUiState
import com.aqaraassistant.app.home.*
import com.aqaraassistant.app.voice.AndroidPcmMicrophone
import com.aqaraassistant.app.voice.AndroidPcmPlayback
import com.aqaraassistant.app.voice.VoiceStartDecision
import com.aqaraassistant.app.voice.decideVoiceStart
import com.aqaraassistant.voice.DeviceExecutor
import com.aqaraassistant.voice.DeviceOutcome
import com.aqaraassistant.voice.DoubaoRealtimeAsr
import com.aqaraassistant.voice.DoubaoStreamingTts
import com.aqaraassistant.voice.SpokenSentenceBuffer
import com.aqaraassistant.voice.VoiceHost
import com.aqaraassistant.voice.VoiceResolution
import com.aqaraassistant.voice.VoiceResolver
import com.aqaraassistant.voice.VoiceState
import com.aqaraassistant.app.security.ProviderSecretStore
import com.aqaraassistant.app.settings.V3CredentialStatus
import com.aqaraassistant.app.settings.V3SettingsScreen
import com.aqaraassistant.app.settings.V3SettingsUiState
import com.aqaraassistant.designsystem.V3Destination
import host.LocalExecutionAttempt
import host.LocalExecutionHistory
import com.aqaraassistant.llm.DeepSeekGateway
import com.aqaraassistant.llm.GeminiTextGateway
import com.aqaraassistant.llm.LlmGateway
import com.aqaraassistant.llm.LlmFinishReason
import com.aqaraassistant.app.security.GeminiTextCredential
import com.aqaraassistant.app.settings.TextProvider
import com.aqaraassistant.llm.ExactChineseLightCommand
import com.aqaraassistant.llm.LocalDeviceKind
import com.aqaraassistant.llm.LocalDeviceTarget
import com.aqaraassistant.llm.LocalLightPower
import com.aqaraassistant.app.voice.VoiceLightConsent
import com.aqaraassistant.app.voice.voiceStatusForDisplay
import com.aqaraassistant.app.voice.runVoiceLightWithReadback
import com.aqaraassistant.llm.LlmEvent
import com.aqaraassistant.llm.LlmException
import com.aqaraassistant.llm.LlmMessage
import com.aqaraassistant.llm.LlmRequest
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import mcp.AqaraCatalogId
import mcp.AqaraCatalogLight
import mcp.AqaraLightPowerController
import mcp.AqaraPower
import mcp.AqaraSceneShapeProbe
import mcp.AqaraSceneShape
import mcp.SceneReplyShape
import mcp.AqaraLightEndpoint
import mcp.AqaraLightDiscovery
import mcp.AqaraLightReading
import mcp.AqaraLightChange
import mcp.AqaraLightProblem
import mcp.AqaraCatalogProblem
import mcp.AqaraCatalogResult
import mcp.AqaraCatalogSnapshot
import mcp.AqaraCatalogHome
import mcp.AqaraHomeCatalog
import mcp.AqaraMcp
import mcp.McpCredentialProvider
import mcp.SdkMcpSessionFactory

/** M2 connection path. Secret values never enter UI state or any LLM context. */
data class V3LocalHomeState(
    val home: V3HomeUiState = V3HomeUiState(),
    val aqara: V3CredentialStatus = V3CredentialStatus.NotConfigured,
    val deepSeek: V3CredentialStatus = V3CredentialStatus.NotConfigured,
    val gemini: V3CredentialStatus = V3CredentialStatus.NotConfigured,
    val textProvider: TextProvider = TextProvider.DeepSeek,
    val voiceStt: V3CredentialStatus = V3CredentialStatus.NotConfigured,
    val voiceTts: V3CredentialStatus = V3CredentialStatus.NotConfigured,
    val connectionHint: String? = null,
    val loading: Boolean = false,
    val savingAqara: Boolean = false,
    val aqaraHomeChoices: List<AqaraCatalogHome> = emptyList(),
    val assistantMode: V3AssistantMode = V3AssistantMode.Idle,
    val assistantText: String? = null,
    val assistantHint: String? = null,
) {
    override fun toString() = "V3LocalHomeState(redacted)"
}

class V3LocalHomeModel(application: Application) : AndroidViewModel(application) {
    private val secrets = ProviderSecretStore(application)
    private val mutable = MutableStateFlow(V3LocalHomeState())
    val state = mutable.asStateFlow()
    private var refresh: Job? = null
    private var sceneProbeJob: Job? = null
    private var sceneProbeEpoch = 0L
    private val sceneShape = MutableStateFlow<V3SceneShapeStatus>(V3SceneShapeStatus.Idle)
    internal val sceneShapeStatus = sceneShape.asStateFlow()
    private var aqaraChange: Job? = null
    private var deepSeekChange: Job? = null
    private var geminiChange: Job? = null
    private var assistantTurn: Job? = null
    private val voiceChanges = mutableMapOf<String, Job>()

    private val lightMutable = MutableStateFlow<V3LightPowerUi?>(null)
    internal val lightState = lightMutable.asStateFlow()
    private val historyMutable = MutableStateFlow(LocalExecutionHistory())
    internal val executionHistory = historyMutable.asStateFlow()
    private var lightTargets = emptyMap<String, LightBinding>()
    private var voiceLightRequest: VoiceLightRequest? = null
    private val pendingVoiceLight = MutableStateFlow<VoiceLightReview?>(null)
    internal val voiceLightReview = pendingVoiceLight.asStateFlow()
    private var voiceLightSequence = 0L
    @Volatile private var foreground = false
    private val azMicrophone = AndroidPcmMicrophone(application) { foreground }
    private val azPlayback = AndroidPcmPlayback()
    private val azVoice = VoiceHost(
        scope = viewModelScope,
        stt = DoubaoRealtimeAsr { localSpeechKey(VOICE_STT) },
        tts = DoubaoStreamingTts(
            endpoint = DoubaoStreamingTts.OFFICIAL_ENDPOINT,
            speaker = "zh_female_vv_uranus_bigtts",
        ) { localSpeechKey(VOICE_TTS) },
        resolver = VoiceResolver { heard -> resolveVoiceTurn(heard) },
        executor = DeviceExecutor(::executeVoiceLight),
        output = azPlayback,
    )
    internal val voiceState = azVoice.state
    private val showVoice = MutableStateFlow(false)
    internal val voiceVisible = showVoice.asStateFlow()
    private val micFinished = MutableStateFlow(false)
    internal val voiceInputFinished = micFinished.asStateFlow()
    private var micTurn: AndroidPcmMicrophone.Turn? = null
    private var voicePrepare: Job? = null
    private var voiceStartEpoch = 0L
    private val preparingVoice = MutableStateFlow(false)
    internal val voicePreparing = preparingVoice.asStateFlow()
    private var lightJob: Job? = null
    private var writeJob: Job? = null
    private var session: LightSession? = null

    private data class LightBinding(
        val target: V3LightTarget,
        val light: AqaraCatalogLight,
        val homeIds: Set<AqaraCatalogId>,
        val uniqueSpokenAlias: Boolean,
    ) {
        override fun toString() = "LightBinding(redacted)"
    }

    internal class VoiceLightReview(val label: String, internal val consent: VoiceLightConsent) {
        override fun toString() = "VoiceLightReview(redacted)"
    }

    private class VoiceLightRequest(
        val commandId: String,
        val key: String,
        val binding: LightBinding,
        val desired: AqaraPower,
    ) {
        override fun toString() = "VoiceLightRequest(redacted)"
    }

    private class LightSession(
        val controller: AqaraLightPowerController,
        val endpoint: AqaraLightEndpoint,
        val basis: V3LightConfirmation,
        val binding: LightBinding,
    )

    fun setForeground(active: Boolean) {
        foreground = active
        if (!active) {
            closeSceneShape()
            clearLight()
            cancelAssistant()
        }
    }

    private suspend fun localSpeechKey(provider: String): String? = withContext(Dispatchers.IO) {
        (secrets.load(provider) as? ProviderSecretStore.ReadResult.Available)?.value
    }

    internal fun hasMicrophonePermission(): Boolean =
        getApplication<Application>().checkSelfPermission(Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED

    private fun voiceStartDecision(confirmed: Boolean, checkPreparing: Boolean): VoiceStartDecision =
        decideVoiceStart(
            confirmed = confirmed,
            foreground = foreground,
            micPermission = hasMicrophonePermission(),
            keyConfiguration = state.value.voiceConfigured(),
            busy = voiceState.value.isVoiceRunning() || assistantTurn?.isActive == true ||
                voiceChanges.values.any { it.isActive } || (checkPreparing && voicePrepare?.isActive == true),
        )

    internal fun startVoice(confirmed: Boolean) {
        if (voiceStartDecision(confirmed, checkPreparing = true) != VoiceStartDecision.Ready) return
        val epoch = ++voiceStartEpoch
        preparingVoice.value = true
        voicePrepare = viewModelScope.launch {
            try {
                val credentialsAvailable = listOf(VOICE_STT, VOICE_TTS, "deepseek")
                    .all { provider -> !localSpeechKey(provider).isNullOrBlank() }
                ensureActive()
                if (voiceStartEpoch != epoch ||
                    voiceStartDecision(confirmed, checkPreparing = false) != VoiceStartDecision.Ready
                ) return@launch
                if (!credentialsAvailable) {
                    showVoice.value = false
                    mutable.update { it.copy(assistantHint = "本机语音凭证不可用，请到「我的」检查配置。") }
                    return@launch
                }
                val turn = azMicrophone.newTurn()
                micTurn = turn
                micFinished.value = false
                showVoice.value = true
                mutable.update { it.copy(assistantText = null, assistantHint = null) }
                azVoice.start(turn.frames)
            } finally {
                if (voiceStartEpoch == epoch) preparingVoice.value = false
            }
        }
    }

    internal fun finishOrInterruptVoice() {
        if (voiceState.value is VoiceState.Listening && !micFinished.value) {
            micFinished.value = true
            micTurn?.finishInput()
        } else interruptVoice()
    }

    internal fun interruptVoice() {
        ++voiceStartEpoch
        voicePrepare?.cancel()
        voicePrepare = null
        preparingVoice.value = false
        pendingVoiceLight.value?.consent?.respond(false)
        pendingVoiceLight.value = null
        voiceLightRequest = null
        azVoice.interrupt()
        micTurn = null
        micFinished.value = false
        mutable.update { it.copy(assistantText = null, assistantHint = null) }
    }

    override fun onCleared() {
        azVoice.interrupt()
        azPlayback.close()
        super.onCleared()
    }

    private suspend fun resolveVoiceTurn(heard: String): VoiceResolution {
        coroutineContext.ensureActive()
        val requested = heard.removePrefix("请")
        val isLightCommand = requested.startsWith("打开") || requested.startsWith("关闭")
        if (!isLightCommand) return VoiceResolution.StreamingReply(streamVoiceReply(heard))
        // Only the final transcript is examined together with local catalog names. No tool,
        // household data, or recognized local command is passed to the language model.
        val candidates = lightTargets.mapNotNull { (key, binding) ->
            if (binding.uniqueSpokenAlias) LocalDeviceTarget(key, binding.target.name, LocalDeviceKind.LIGHT) else null
        }
        val local = ExactChineseLightCommand.match(heard, candidates)
            ?: return VoiceResolution.Reply("没有找到能唯一确认的灯具。没有发送设备命令。")
        val key = local.target.localId
        val binding = lightTargets[key]?.takeIf { it.uniqueSpokenAlias }
            ?: return VoiceResolution.Reply("灯具信息已变化。没有发送设备命令。")
        if (!foreground || refresh?.isActive == true || aqaraChange?.isActive == true || writeJob?.isCompleted == false)
            return VoiceResolution.Reply("目前无法核实灯具情况。没有发送设备命令。")
        val commandId = (++voiceLightSequence).toString()
        val desired = if (local.desired == LocalLightPower.ON) AqaraPower.ON else AqaraPower.OFF
        voiceLightRequest = VoiceLightRequest(commandId, key, binding, desired)
        return VoiceResolution.DeviceRequest(commandId)
    }

    internal fun answerVoiceLight(review: VoiceLightReview, allowed: Boolean) {
        if (pendingVoiceLight.value === review && foreground &&
            voiceState.value is VoiceState.AwaitingDeviceResult
        ) {
            review.consent.respond(allowed)
            pendingVoiceLight.value = null
        }
    }

    private fun stillCurrent(request: VoiceLightRequest): Boolean =
        foreground && voiceLightRequest === request && lightTargets[request.key] === request.binding &&
            refresh?.isActive != true && aqaraChange?.isActive != true && writeJob?.isCompleted != false

    private suspend fun executeVoiceLight(resolution: VoiceResolution.DeviceRequest): DeviceOutcome {
        val request = voiceLightRequest?.takeIf { it.commandId == resolution.commandId && stillCurrent(it) }
            ?: return DeviceOutcome.REJECTED
        var controller: AqaraLightPowerController? = null
        var review: VoiceLightReview? = null
        try {
            val stored = withContext(Dispatchers.IO) { secrets.load("aqara") }
            if (stored !is ProviderSecretStore.ReadResult.Available || !stillCurrent(request)) return DeviceOutcome.REJECTED
            val credentials = McpCredentialProvider { id -> if (id == AqaraMcp.serverId) stored.value else null }
            val active = AqaraLightPowerController(SdkMcpSessionFactory(receiveServerEvents = false), credentials)
            controller = active
            val discovery = active.discover() as? AqaraLightDiscovery.Ready ?: return DeviceOutcome.REJECTED
            val endpoint = request.binding.target.match(discovery.endpoints)
                ?.takeIf { it.matchesCatalogId(request.binding.light.id) } ?: return DeviceOutcome.REJECTED
            return runVoiceLightWithReadback(
                controller = active,
                endpoint = endpoint,
                desired = request.desired,
                current = { stillCurrent(request) },
                confirm = { expected ->
                    val consent = VoiceLightConsent()
                    val shown = VoiceLightReview(V3LightConfirmation(request.binding.target, expected).label, consent)
                    review = shown
                    pendingVoiceLight.value = shown
                    try {
                        withTimeoutOrNull(30_000) { consent.awaitApproval() } == true
                    } finally {
                        consent.respond(false)
                        if (pendingVoiceLight.value === shown) pendingVoiceLight.value = null
                    }
                },
                revalidate = { bindingStillSelected(request.binding, credentials, uniqueVoiceName = true) },
                record = { attempt -> historyMutable.update { it.recordManualDeviceControl(attempt) } },
            )
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            coroutineContext.ensureActive()
            return DeviceOutcome.REJECTED // Discovery or connection setup; no dispatch here.
        } finally {
            review?.consent?.respond(false)
            if (pendingVoiceLight.value === review) pendingVoiceLight.value = null
            if (voiceLightRequest === request) voiceLightRequest = null
            withContext(NonCancellable) { controller?.close() }
        }
    }

    private fun streamVoiceReply(heard: String) = channelFlow {
        val completed = withTimeoutOrNull(25_000) {
            require(heard.length in 1..2000 && !Regex("(?i)sk-[a-z0-9_-]{12,}").containsMatchIn(heard))
            val key = localSpeechKey("deepseek") ?: error("Voice text provider is not configured")
            val model = DeepSeekGateway { key }
            try {
                val reply = SpokenSentenceBuffer()
                var complete = false
                model.stream(LlmRequest(
                    model = "deepseek-flash",
                    messages = listOf(
                        LlmMessage.System("你是纯对话助手。此语音模式无权查看或操作家居设备，绝不声称已执行任何设备命令。回复简短，适合朗读。"),
                        LlmMessage.User(heard),
                    ),
                )).collect { event ->
                    check(!complete) { "Unexpected voice data after completion" }
                    when (event) {
                        is LlmEvent.TextDelta -> for (sentence in reply.add(event.text)) send(sentence)
                        is LlmEvent.Finished -> complete = true
                        is LlmEvent.ToolProposed -> error("Tools are not permitted in voice chat")
                    }
                }
                coroutineContext.ensureActive()
                check(complete) { "Voice text response was not complete" }
                for (sentence in reply.finish()) send(sentence)
            } finally {
                model.close()
            }
            true
        }
        check(completed == true) { "Voice model timed out" }
    }

    fun clearLight() {
        lightMutable.value = null
        lightJob?.cancel()
        lightJob = null
        writeJob?.cancel()
        val old = session
        session = null
        if (old != null) viewModelScope.launch(start = CoroutineStart.UNDISPATCHED) {
            withContext(NonCancellable) { old.controller.close() }
        }
    }

    private suspend fun bindingStillSelected(
        binding: LightBinding, credentials: McpCredentialProvider, uniqueVoiceName: Boolean = false,
    ): Boolean {
        val catalog = AqaraHomeCatalog(SdkMcpSessionFactory(receiveServerEvents = false), credentials)
        return try {
            val snapshot = (catalog.refresh() as? AqaraCatalogResult.Ready)?.snapshot ?: return false
            snapshot.stillContainsLight(binding.homeIds, binding.light) &&
                (!uniqueVoiceName || snapshot.devices.count { it.deviceName == binding.target.name } == 1)
        } finally {
            withContext(NonCancellable) { catalog.close() }
        }
    }

    fun openLight(key: String) {
        if (!foreground || writeJob?.isCompleted == false || aqaraChange?.isActive == true || refresh?.isActive == true) return
        clearLight()
        val binding = lightTargets[key]
        if (binding == null) {
            lightMutable.value = V3LightPowerUi(key, hint = "此灯具未能唯一识别，不可控制。")
            return
        }
        lightMutable.value = V3LightPowerUi(key, busy = true, hint = "正在读取这盏灯的实时状态…")
        lightJob = viewModelScope.launch {
            var controller: AqaraLightPowerController? = null
            try {
                val stored = withContext(Dispatchers.IO) { secrets.load("aqara") }
                if (stored !is ProviderSecretStore.ReadResult.Available) {
                    lightMutable.value = V3LightPowerUi(key, hint = "请先在本机保存 Aqara Token。")
                    return@launch
                }
                val credentials = McpCredentialProvider { id -> if (id == AqaraMcp.serverId) stored.value else null }
                val active = AqaraLightPowerController(
                    factory = SdkMcpSessionFactory(receiveServerEvents = false),
                    credentials = credentials,
                )
                controller = active
                val discovered = active.discover()
                ensureActive()
                val endpoint = (discovered as? AqaraLightDiscovery.Ready)?.endpoints
                    ?.let(binding.target::match)?.takeIf { it.matchesCatalogId(binding.light.id) }
                if (endpoint == null) {
                    val hint = when {
                        discovered is AqaraLightDiscovery.Ready -> "灯具名称、端点和房间未能唯一匹配，不可控制。"
                        (discovered as? AqaraLightDiscovery.Unavailable)?.problem == AqaraLightProblem.HOME_SELECTION_REQUIRED ->
                            "请先在 Aqara 中选择家庭；不会自动切换。"
                        else -> "无法核实该灯具端点，不可控制。"
                    }
                    lightMutable.value = V3LightPowerUi(key, hint = hint)
                    return@launch
                }
                val reading = active.read(endpoint)
                ensureActive()
                if (reading is AqaraLightReading.Ready) {
                    session = LightSession(active, endpoint, V3LightConfirmation(binding.target, reading.power), binding)
                    controller = null
                    lightMutable.value = V3LightPowerUi(key, power = reading.power, ready = true)
                } else lightMutable.value = V3LightPowerUi(key, hint = "无法核实实时状态，不可控制。")
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                ensureActive()
                lightMutable.value = V3LightPowerUi(key, hint = "无法核实实时状态，不可控制。")
            } finally {
                withContext(NonCancellable) { controller?.close() }
            }
        }
    }

    fun requestLightPower(key: String) {
        val ui = lightMutable.value ?: return
        val active = session ?: return
        if (foreground && ui.key == key && ui.ready && ui.pending == null)
            lightMutable.value = ui.copy(pending = active.basis.copy())
    }

    fun cancelLightPower() {
        lightMutable.update { it?.copy(pending = null) }
    }

    internal fun confirmLightPower(key: String, approval: V3LightConfirmation) {
        val ui = lightMutable.value ?: return
        val active = session ?: return
        if (!foreground || ui.key != key || !ui.ready || ui.pending !== approval || active.basis != approval ||
            lightTargets[key] != active.binding || aqaraChange?.isActive == true || writeJob?.isCompleted == false
        ) return
        session = null
        lightMutable.value = V3LightPowerUi(key, busy = true, hint = "正在执行一次，并单独读取结果…")
        writeJob = viewModelScope.launch(start = CoroutineStart.UNDISPATCHED) {
            var attempt = LocalExecutionAttempt.PRE_DISPATCH
            try {
                val stored = withContext(Dispatchers.IO) { secrets.load("aqara") }
                val credentials = McpCredentialProvider { id ->
                    if (id == AqaraMcp.serverId && stored is ProviderSecretStore.ReadResult.Available) stored.value else null
                }
                val stillSelected = stored is ProviderSecretStore.ReadResult.Available && bindingStillSelected(active.binding, credentials)
                ensureActive()
                if (!stillSelected) {
                    lightMutable.value = V3LightPowerUi(key, hint = "无法核实当前家庭中仍是原灯具，未发送开关命令。")
                    return@launch
                }
                // Cancellation or an exception past this point cannot establish that nothing was sent.
                attempt = LocalExecutionAttempt.DELIVERY_UNKNOWN
                val result = active.controller.setPower(active.endpoint, approval.expected, approval.desired)
                attempt = when (result) {
                    is AqaraLightChange.Verified -> LocalExecutionAttempt.READBACK_VERIFIED
                    is AqaraLightChange.NotSent -> LocalExecutionAttempt.PROVIDER_CONFIRMED_NOT_SENT
                    is AqaraLightChange.NotVerified -> LocalExecutionAttempt.DELIVERY_UNKNOWN
                }
                ensureActive()
                lightMutable.value = when (result) {
                    is AqaraLightChange.Verified -> V3LightPowerUi(key, power = result.power)
                    is AqaraLightChange.NotSent -> V3LightPowerUi(key, hint = "未发送开关命令。请先重新读取状态。")
                    is AqaraLightChange.NotVerified -> V3LightPowerUi(
                        key, power = result.observed, hint = "未能确认命令成功；不会重试或自动撤销。",
                    )
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                ensureActive()
                lightMutable.value = V3LightPowerUi(key, hint = "未能确认命令结果；不会重试。")
            } finally {
                historyMutable.update { it.recordManualDeviceControl(attempt) }
                withContext(NonCancellable) { active.controller.close() }
            }
        }
    }

    private companion object {
        const val VOICE_STT = "doubao-stt"
        const val VOICE_TTS = "doubao-tts"
    }

    init {
        viewModelScope.launch {
            val (stt, tts) = withContext(Dispatchers.IO) {
                credentialStatus(secrets.load(VOICE_STT)) to credentialStatus(secrets.load(VOICE_TTS))
            }
            mutable.update {
                it.copy(
                    voiceStt = if (VOICE_STT !in voiceChanges) stt else it.voiceStt,
                    voiceTts = if (VOICE_TTS !in voiceChanges) tts else it.voiceTts,
                )
            }
        }
        viewModelScope.launch {
            val initial = withContext(Dispatchers.IO) {
                Triple(credentialStatus(secrets.load("aqara")), credentialStatus(secrets.load("deepseek")),
                    credentialStatus(secrets.load("gemini")))
            }
            mutable.update { current ->
                current.copy(
                    aqara = if (aqaraChange == null) initial.first else current.aqara,
                    deepSeek = if (deepSeekChange == null) initial.second else current.deepSeek,
                    gemini = if (geminiChange == null) initial.third else current.gemini,
                )
            }
        }
    }

    fun saveAqara(token: String) = changeCredential("aqara", token)

    fun saveDeepSeek(key: String) = changeCredential("deepseek", key)
    fun removeAqara() = changeCredential("aqara", null)
    fun removeDeepSeek() = changeCredential("deepseek", null)

    fun saveGemini(model: String, key: String) {
        val entry = GeminiTextCredential.create(model, key) ?: return
        updateGemini(entry)
    }

    fun removeGemini() = updateGemini(null)

    internal fun chooseTextProvider(provider: TextProvider) {
        if (!foreground || (provider == TextProvider.Gemini &&
            (state.value.gemini !in usableVoiceCredentials || geminiChange?.isActive == true))
        ) return
        cancelAssistant()
        mutable.update { it.copy(textProvider = provider) }
    }

    private fun updateGemini(entry: GeminiTextCredential?) {
        if (geminiChange?.isActive == true) return
        cancelAssistant()
        geminiChange = viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                if (entry == null) secrets.remove("gemini") else secrets.save("gemini", entry.encode())
            }
            val status = when (result) {
                ProviderSecretStore.WriteResult.Saved -> V3CredentialStatus.SavedLocally
                ProviderSecretStore.WriteResult.Removed -> V3CredentialStatus.NotConfigured
                else -> V3CredentialStatus.Unavailable
            }
            mutable.update {
                it.copy(gemini = status, textProvider = if (status == V3CredentialStatus.SavedLocally)
                    it.textProvider else TextProvider.DeepSeek)
            }
        }
    }
    fun saveVoiceStt(key: String) = changeVoiceCredential(VOICE_STT, key)
    fun saveVoiceTts(key: String) = changeVoiceCredential(VOICE_TTS, key)
    fun removeVoiceStt() = changeVoiceCredential(VOICE_STT, null)
    fun removeVoiceTts() = changeVoiceCredential(VOICE_TTS, null)

    private fun changeVoiceCredential(provider: String, secret: String?) {
        interruptVoice()
        showVoice.value = false
        voiceChanges[provider]?.cancel()
        voiceChanges[provider] = viewModelScope.launch {
            val status = withContext(Dispatchers.IO) {
                when {
                    secret == null -> secrets.remove(provider)
                    secret.length in 1..512 && secret.all { it in '!'..'~' } -> secrets.save(provider, secret)
                    else -> ProviderSecretStore.WriteResult.InvalidInput
                }.let { written ->
                    if (written == ProviderSecretStore.WriteResult.InvalidInput ||
                        written == ProviderSecretStore.WriteResult.Unavailable) V3CredentialStatus.Unavailable
                    else credentialStatus(secrets.load(provider))
                }
            }
            ensureActive()
            mutable.update {
                if (provider == VOICE_STT) it.copy(voiceStt = status) else it.copy(voiceTts = status)
            }
        }
    }

    private fun changeCredential(provider: String, secret: String?) {
        if (provider == "aqara") {
            if (aqaraChange?.isActive == true) return
            closeSceneShape()
            clearLight()
            lightTargets = emptyMap()
            refresh?.cancel()
            mutable.update { it.copy(home = V3HomeUiState(), loading = false, savingAqara = true, connectionHint = null, aqaraHomeChoices = emptyList()) }
        } else {
            deepSeekChange?.cancel()
            cancelAssistant()
        }
        val job = viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                if (secret == null) secrets.remove(provider) else secrets.save(provider, secret.trim())
            }
            val status = when (result) {
                ProviderSecretStore.WriteResult.Saved -> V3CredentialStatus.SavedLocally
                ProviderSecretStore.WriteResult.Removed -> V3CredentialStatus.NotConfigured
                else -> V3CredentialStatus.Unavailable
            }
            mutable.update { current ->
                if (provider == "aqara") current.copy(
                    aqara = status,
                    savingAqara = false,
                    connectionHint = when (result) {
                        ProviderSecretStore.WriteResult.Saved -> "凭据已保存，可以测试连接。"
                        ProviderSecretStore.WriteResult.Removed -> null
                        else -> "无法更新本机凭据，请重试。"
                    },
                )
                else current.copy(deepSeek = status)
            }
        }
        if (provider == "aqara") aqaraChange = job else deepSeekChange = job
    }

    internal fun closeSceneShape() {
        ++sceneProbeEpoch
        sceneProbeJob?.cancel()
        sceneProbeJob = null
        sceneShape.value = V3SceneShapeStatus.Idle
    }

    internal fun checkSceneShape() {
        if (!foreground || state.value.aqara != V3CredentialStatus.Verified ||
            state.value.home.home == null || sceneProbeJob?.isActive == true ||
            refresh?.isActive == true || aqaraChange?.isActive == true ||
            voiceState.value.isVoiceRunning() || writeJob?.isCompleted == false
        ) return
        val epoch = ++sceneProbeEpoch
        sceneShape.value = V3SceneShapeStatus.Reading
        sceneProbeJob = viewModelScope.launch {
            val result = try {
                val stored = withContext(Dispatchers.IO) { secrets.load("aqara") }
                ensureActive()
                if (!foreground || sceneProbeEpoch != epoch) return@launch
                if (stored is ProviderSecretStore.ReadResult.Available) {
                    val credentials = McpCredentialProvider { id -> if (id == AqaraMcp.serverId) stored.value else null }
                    AqaraSceneShapeProbe(SdkMcpSessionFactory(receiveServerEvents = false), credentials).read()
                } else AqaraSceneShape(SceneReplyShape.UNAVAILABLE)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                AqaraSceneShape(SceneReplyShape.UNAVAILABLE)
            }
            ensureActive()
            if (foreground && sceneProbeEpoch == epoch) sceneShape.value = V3SceneShapeStatus.Report(result)
        }
    }

    fun refreshAqara() = refreshAqara(null)

    fun selectAqaraHome(home: AqaraCatalogHome) {
        if (foreground && home in state.value.aqaraHomeChoices) refreshAqara(home)
    }

    private fun refreshAqara(home: AqaraCatalogHome?) {
        if (refresh?.isActive == true || aqaraChange?.isActive == true) return
        closeSceneShape()
        clearLight()
        lightTargets = emptyMap()
        refresh = viewModelScope.launch {
            mutable.update {
                it.copy(
                    loading = true,
                    aqaraHomeChoices = emptyList(),
                    connectionHint = if (home == null) "正在同步家庭…" else "正在选择家庭并同步…",
                )
            }
            val stored = withContext(Dispatchers.IO) { secrets.load("aqara") }
            if (stored !is ProviderSecretStore.ReadResult.Available) {
                mutable.update { it.copy(aqara = credentialStatus(stored), loading = false, connectionHint = "请先在本机保存 Aqara Token。") }
                return@launch
            }
            val catalog = AqaraHomeCatalog(
                factory = SdkMcpSessionFactory(receiveServerEvents = false),
                credentials = McpCredentialProvider { id -> if (id == AqaraMcp.serverId) stored.value else null },
            )
            val result = try {
                if (home != null && !catalog.selectHome(home)) {
                    mutable.update {
                        it.copy(
                            loading = false,
                            aqara = V3CredentialStatus.SavedLocally,
                            connectionHint = "未能确认家庭选择。请先测试连接，重新读取当前家庭。",
                        )
                    }
                    return@launch
                }
                catalog.refresh()
            } finally {
                withContext(NonCancellable) { catalog.close() }
            }
            ensureActive()
            val snapshot = (result as? AqaraCatalogResult.Ready)?.snapshot
            val projected = snapshot?.let(::toUiState)
            lightTargets = projected?.second.orEmpty()
            mutable.update { old ->
                when (result) {
                    is AqaraCatalogResult.Ready -> old.copy(
                        home = projected?.first ?: V3HomeUiState(),
                        aqara = V3CredentialStatus.Verified, loading = false,
                        connectionHint = "家庭已同步。当前尚未读取设备的实时状态。",
                    )
                    is AqaraCatalogResult.Unavailable -> old.copy(
                        home = V3HomeUiState(),
                        aqara = V3CredentialStatus.SavedLocally, loading = false,
                        aqaraHomeChoices = if (result.problem == AqaraCatalogProblem.HOME_SELECTION_REQUIRED)
                            result.homes else emptyList(),
                        connectionHint = when (result.problem) {
                            AqaraCatalogProblem.HOME_SELECTION_REQUIRED -> if (result.homes.isEmpty())
                                "Aqara 要求选择家庭，暂未返回家庭列表。请重试。"
                            else "已读取家庭列表。请选择要连接的家庭。"
                            AqaraCatalogProblem.SERVICE_ERROR -> "Aqara 服务返回错误。请检查密钥是否有效后重试。"
                            AqaraCatalogProblem.UNRECOGNIZED_REPLY, AqaraCatalogProblem.INCONSISTENT_REPLY ->
                                "Aqara 返回的家庭数据无法识别，可以重试。"
                            AqaraCatalogProblem.UNAVAILABLE -> "暂时无法连接 Aqara，凭据已保留，可以重试。"
                        },
                    )
                }
            }
        }
    }

    fun sendText(input: String) {
        val prompt = input.trim()
        if (!foreground || assistantTurn?.isActive == true || voiceState.value.isVoiceRunning() ||
            voicePrepare?.isActive == true
        ) return
        val selected = state.value.textProvider
        if (state.value.textCredential() !in usableVoiceCredentials ||
            (selected == TextProvider.Gemini && geminiChange?.isActive == true) ||
            (selected == TextProvider.DeepSeek && deepSeekChange?.isActive == true)
        ) return
        showVoice.value = false
        if (prompt.isBlank() || prompt.length > 2000 ||
            Regex("(?i)(sk-[a-z0-9_-]{12,}|AIza[a-z0-9_-]{20,})").containsMatchIn(prompt)) {
            mutable.update { it.copy(assistantMode = V3AssistantMode.Error, assistantText = null,
                assistantHint = "请输入不含密钥、且不超过 2000 字的消息。") }
            return
        }
        assistantTurn = viewModelScope.launch {
            mutable.update { it.copy(assistantMode = V3AssistantMode.Processing, assistantText = null,
                assistantHint = "正在向 ${selected.label} 发送你输入的文字…") }
            val stored = withContext(Dispatchers.IO) { secrets.load(selected.storageKey) }
            ensureActive()
            val secret = (stored as? ProviderSecretStore.ReadResult.Available)?.value
            val gemini = if (selected == TextProvider.Gemini) secret?.let { GeminiTextCredential.decode(it) } else null
            if (secret == null || (selected == TextProvider.Gemini && gemini == null)) {
                mutable.update { it.copy(assistantMode = V3AssistantMode.Error,
                    assistantHint = "请到「我的」重新保存 ${selected.label} 配置。") }
                return@launch
            }
            var owned: AutoCloseable? = null
            try {
                val client: LlmGateway = if (gemini != null) GeminiTextGateway { gemini.key }.also { owned = it }
                else DeepSeekGateway { secret }.also { owned = it }
                val buffer = StringBuilder()
                var finish: LlmFinishReason? = null
                client.stream(LlmRequest(model = gemini?.model ?: "deepseek-flash",
                    messages = listOf(LlmMessage.User(prompt)))).collect { event ->
                    when (event) {
                        is LlmEvent.TextDelta -> {
                            val remaining = 4000 - buffer.length
                            if (remaining > 0) buffer.append(event.text.take(remaining))
                            mutable.update { it.copy(assistantText = buffer.toString()) }
                        }
                        is LlmEvent.ToolProposed -> error("Tools are not enabled in text chat")
                        is LlmEvent.Finished -> finish = event.reason
                    }
                }
                ensureActive()
                if (finish == LlmFinishReason.STOP && buffer.isNotBlank()) {
                    mutable.update {
                        val verified = if (selected == TextProvider.Gemini) it.copy(gemini = V3CredentialStatus.Verified)
                            else it.copy(deepSeek = V3CredentialStatus.Verified)
                        verified.copy(assistantMode = V3AssistantMode.Idle, assistantHint = "只发送了你输入的文字。")
                    }
                } else {
                    mutable.update { it.copy(assistantMode = V3AssistantMode.Error,
                        assistantHint = if (finish == LlmFinishReason.FILTERED) "模型未返回可显示的回复。"
                        else "模型回复未完整结束，请手动重试。",
                        assistantText = if (finish == LlmFinishReason.FILTERED) null else it.assistantText) }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: LlmException) {
                val hint = when (e.httpStatus) {
                    401, 403 -> "${selected.label} 未接受这枚 Key，请检查本机配置。"
                    402 -> "${selected.label} 提示额度不足。"
                    429 -> "${selected.label} 请求受限，请稍后手动重试。"
                    else -> "模型回复未完成，请检查连接和模型名称后手动重试。"
                }
                mutable.update { it.copy(assistantMode = V3AssistantMode.Error, assistantHint = hint) }
            } catch (_: Exception) {
                mutable.update { it.copy(assistantMode = V3AssistantMode.Error, assistantHint = "模型回复未完成。") }
            } finally {
                owned?.close()
            }
        }
    }

    fun cancelAssistant() {
        interruptVoice()
        showVoice.value = false
        assistantTurn?.cancel()
        assistantTurn = null
        mutable.update { it.copy(assistantMode = V3AssistantMode.Idle, assistantText = null, assistantHint = null) }
    }

    fun selectRoom(id: String) {
        clearLight()
        mutable.update { old ->
            val home = old.home.home ?: return@update old
            if (home.rooms.none { it.id == id }) return@update old
            old.copy(home = old.home.copy(home = home.copy(selectedRoomId = id)))
        }
    }

    private fun credentialStatus(result: ProviderSecretStore.ReadResult): V3CredentialStatus = when (result) {
        is ProviderSecretStore.ReadResult.Available -> V3CredentialStatus.SavedLocally
        ProviderSecretStore.ReadResult.Missing -> V3CredentialStatus.NotConfigured
        else -> V3CredentialStatus.Unavailable
    }

    private fun toUiState(snapshot: AqaraCatalogSnapshot): Pair<V3HomeUiState, Map<String, LightBinding>> {
        if (snapshot.homes.isEmpty()) return V3HomeUiState() to emptyMap()
        val home = snapshot.currentHome
        val targets = mutableMapOf<String, LightBinding>()
        val homeIds = snapshot.homes.map { it.id }.toSet()
        val rooms = snapshot.rooms.mapIndexed { roomIndex, room ->
            val devices = snapshot.devices.filter { it.room?.id == room.id }.mapIndexedNotNull { i, device ->
                val kind = when (device.deviceType.lowercase().filter(Char::isLetterOrDigit)) {
                    "airconditioner", "airconditioning", "ac" -> V3HomeDeviceKind.AirConditioner
                    "light", "lightstrip", "lighting" -> V3HomeDeviceKind.Light
                    "windowcovering", "curtain", "blind" -> V3HomeDeviceKind.Curtain
                    "outlet", "plug", "socket" -> V3HomeDeviceKind.Outlet
                    else -> null
                } ?: return@mapIndexedNotNull null
                val key = "room-$roomIndex-device-$i"
                if (device is AqaraCatalogLight && device.deviceName.isNotBlank() &&
                    device.endpointName.isNotBlank() && room.name.isNotBlank()
                ) targets[key] = LightBinding(
                    V3LightTarget(device.deviceName, device.endpointName, room.name), device, homeIds,
                    uniqueSpokenAlias = snapshot.devices.count { it.deviceName == device.deviceName } == 1,
                )
                V3HomeDevice(id = key, kind = kind, name = device.deviceName,
                    status = "未读取实时状态")
            }
            V3HomeRoom(id = "room-$roomIndex", name = room.name, devices = devices)
        }
        val counts = targets.values.groupingBy { it.target }.eachCount()
        return V3HomeUiState(home = V3HomeSummary(
            name = home?.name ?: "Aqara 当前家庭",
            rooms = rooms,
            selectedRoomId = rooms.firstOrNull()?.id,
        )) to targets.filterValues { counts[it.target] == 1 }
    }
}

private val usableVoiceCredentials = setOf(V3CredentialStatus.SavedLocally, V3CredentialStatus.Verified)

private fun V3LocalHomeState.textCredential() = if (textProvider == TextProvider.Gemini) gemini else deepSeek

private fun V3LocalHomeState.voiceConfigured(): Boolean =
    deepSeek in usableVoiceCredentials && voiceStt in usableVoiceCredentials && voiceTts in usableVoiceCredentials

private fun VoiceState.isVoiceRunning(): Boolean = when (this) {
    is VoiceState.Listening, is VoiceState.Resolving, is VoiceState.Speaking, is VoiceState.AwaitingDeviceResult -> true
    else -> false
}

class MainActivity : ComponentActivity() {
    private lateinit var model: V3LocalHomeModel
    private var microphoneGranted by mutableStateOf(false)

    override fun onResume() {
        super.onResume()
        microphoneGranted = model.hasMicrophonePermission()
        model.setForeground(true)
    }

    override fun onPause() {
        model.setForeground(false)
        super.onPause()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Keep system status icons readable over the dark V3 artwork, independent of host theme.
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
        )
        model = ViewModelProvider(this)[V3LocalHomeModel::class.java]
        setContent {
            MaterialTheme(colorScheme = darkColorScheme()) {
                val screen by model.state.collectAsState()
                val voice by model.voiceState.collectAsState()
                val voiceLightReview by model.voiceLightReview.collectAsState()
                val voiceVisible by model.voiceVisible.collectAsState()
                val inputFinished by model.voiceInputFinished.collectAsState()
                val voicePreparing by model.voicePreparing.collectAsState()
                val voiceActive = voiceVisible && voice.isVoiceRunning()
                var voiceNotice by remember { mutableStateOf(false) }
                val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
                    microphoneGranted = granted // Never start recording from a permission callback.
                }
                val light by model.lightState.collectAsState()
                val history by model.executionHistory.collectAsState()
                val sceneShape by model.sceneShapeStatus.collectAsState()
                var destination by remember { mutableStateOf(V3Destination.Home) }
                var openedDevice by remember { mutableStateOf<String?>(null) }
                var openedScenes by remember { mutableStateOf(false) }
                val context = LocalContext.current.applicationContext
                val loader = remember(context) {
                    ImageLoader.Builder(context).components { add(SvgDecoder.Factory()) }.build()
                }
                DisposableEffect(loader) { onDispose { loader.shutdown() } }
                val thumb = rememberAsyncImagePainter("file:///android_asset/v3_switch_thumb.svg", imageLoader = loader)
                val navigate: (V3Destination) -> Unit = { target ->
                    model.closeSceneShape()
                    model.clearLight()
                    if (destination == V3Destination.Assistant && target != V3Destination.Assistant) {
                        voiceNotice = false
                        model.cancelAssistant()
                    }
                    openedDevice = null
                    openedScenes = false
                    destination = target
                }
                if (voiceNotice && destination == V3Destination.Assistant) {
                    AlertDialog(
                        onDismissRequest = { voiceNotice = false },
                        title = { Text("开始一次云端语音对话？") },
                        text = { Text("麦克风音频发给豆包识别；普通对话转写交给 DeepSeek。精确匹配的灯具指令留在本机，需另行确认；设备结果用豆包播报。退出页面即停止，但不会撤销已发出的命令。") },
                        confirmButton = { TextButton(onClick = {
                            voiceNotice = false
                            model.startVoice(confirmed = true)
                        }) { Text("开始录音") } },
                        dismissButton = { TextButton(onClick = { voiceNotice = false }) { Text("取消") } },
                    )
                }
                val review = voiceLightReview
                if (review != null && destination == V3Destination.Assistant && voice is VoiceState.AwaitingDeviceResult) {
                    AlertDialog(
                        onDismissRequest = { model.answerVoiceLight(review, false) },
                        title = { Text("确认语音灯具操作？") },
                        text = { Text(review.label) },
                        confirmButton = { TextButton(onClick = { model.answerVoiceLight(review, true) }) { Text("确认一次") } },
                        dismissButton = { TextButton(onClick = { model.answerVoiceLight(review, false) }) { Text("取消") } },
                    )
                }
                val selectedDevice = screen.home.home?.rooms?.flatMap { room ->
                    room.devices.map { room.name to it }
                }?.singleOrNull { it.second.id == openedDevice }
                BackHandler(enabled = openedScenes || openedDevice != null || destination != V3Destination.Home) {
                    navigate(V3Destination.Home)
                }
                val backdrop = painterResource(R.drawable.v3_room)
                when {
                    openedScenes -> V3SceneScreen(
                        state = V3SceneUiState.AwaitingCatalog,
                        onBack = { model.closeSceneShape(); openedScenes = false },
                        onSelectDestination = navigate,
                        shapeStatus = sceneShape,
                        shapeEnabled = screen.aqara == V3CredentialStatus.Verified && screen.home.home != null,
                        onCheckShape = model::checkSceneShape,
                    )
                    destination == V3Destination.Profile -> V3SettingsScreen(
                        uiState = V3SettingsUiState(
                            homeLabel = screen.home.home?.name,
                            aqara = screen.aqara, deepSeek = screen.deepSeek,
                            gemini = screen.gemini, textProvider = screen.textProvider,
                            voiceStt = screen.voiceStt, voiceTts = screen.voiceTts,
                            aqaraConnectionHint = screen.connectionHint,
                            aqaraBusy = screen.loading || screen.savingAqara,
                            aqaraHomeChoices = screen.aqaraHomeChoices,
                            manualExecutionEntries = history.entries,
                        ),
                        onSelectDestination = navigate,
                        onSaveAqara = model::saveAqara, onRemoveAqara = model::removeAqara,
                        onSaveDeepSeek = model::saveDeepSeek, onRemoveDeepSeek = model::removeDeepSeek,
                        onSaveGemini = model::saveGemini, onRemoveGemini = model::removeGemini,
                        onChooseTextProvider = model::chooseTextProvider,
                        onSaveVoiceStt = model::saveVoiceStt, onRemoveVoiceStt = model::removeVoiceStt,
                        onSaveVoiceTts = model::saveVoiceTts, onRemoveVoiceTts = model::removeVoiceTts,
                        onChooseAqaraHome = model::selectAqaraHome,
                        onTestAqara = if (screen.loading) null else model::refreshAqara,
                    )
                    destination == V3Destination.Assistant -> V3AssistantScreen(
                        state = V3AssistantUiState(
                            mode = if (!voiceVisible) screen.assistantMode else when (voice) {
                                is VoiceState.Listening -> if (inputFinished) V3AssistantMode.Processing else V3AssistantMode.Listening
                                is VoiceState.Resolving, is VoiceState.AwaitingDeviceResult -> V3AssistantMode.Processing
                                is VoiceState.Speaking -> V3AssistantMode.Speaking
                                is VoiceState.Failed -> V3AssistantMode.Error
                                else -> V3AssistantMode.Idle
                            },
                            connectionLabel = if (voiceVisible) "语音对话 · DeepSeek" else when (screen.textCredential()) {
                                V3CredentialStatus.Verified -> "${screen.textProvider.label} 已验证"
                                V3CredentialStatus.SavedLocally -> "${screen.textProvider.label} Key 已保存"
                                else -> "${screen.textProvider.label} 尚未配置"
                            },
                            headline = if (voiceVisible) null
                                else if (screen.assistantMode == V3AssistantMode.Processing) "正在回复" else "智能助手",
                            detail = if (voiceVisible) (voice as? VoiceState.Listening)?.interim else screen.assistantText,
                            statusLabel = if (voicePreparing) {
                                "正在核对本机语音配置"
                            } else if (!voiceVisible) {
                                screen.assistantHint ?: "仅发送你输入的文字，不附带家庭数据"
                            } else voiceStatusForDisplay(voice, inputFinished),
                            voiceEnabled = !voicePreparing && screen.voiceConfigured() &&
                                screen.assistantMode != V3AssistantMode.Processing,
                            microphonePermissionGranted = microphoneGranted,
                            voiceSessionActive = voiceActive,
                            voiceEndLabel = if (voice is VoiceState.Listening && !inputFinished) "结束录音" else "打断",
                            textEntryEnabled = !voiceActive && !voicePreparing && screen.assistantMode != V3AssistantMode.Processing &&
                                screen.textCredential() in usableVoiceCredentials,
                        ),
                        roomBackdrop = backdrop,
                        orb = painterResource(R.drawable.v3_orb),
                        onStartVoice = { voiceNotice = true },
                        onRequestMicrophonePermission = { permission.launch(Manifest.permission.RECORD_AUDIO) },
                        onEndVoice = model::finishOrInterruptVoice,
                        onSetMuted = {},
                        onInterruptVoice = model::interruptVoice,
                        onSendMessage = model::sendText,
                    )
                    selectedDevice?.second?.kind == V3HomeDeviceKind.AirConditioner -> V3ThermostatPanel(
                        assets = V3ThermostatAssets(
                            background = backdrop,
                            ring = rememberAsyncImagePainter("file:///android_asset/thermostat_ring.svg", imageLoader = loader),
                            activeTick = rememberAsyncImagePainter("file:///android_asset/thermostat_tick_active.svg", imageLoader = loader),
                            inactiveTick = rememberAsyncImagePainter("file:///android_asset/thermostat_tick_inactive.svg", imageLoader = loader),
                        ), onBack = { openedDevice = null }, onNavigate = navigate
                    )
                    selectedDevice?.second?.kind == V3HomeDeviceKind.Light -> {
                        val key = selectedDevice.second.id
                        val state = light?.takeIf { it.key == key }
                        Column(Modifier.fillMaxSize()) {
                            Column(Modifier.fillMaxWidth().safeDrawingPadding().padding(horizontal = 20.dp)) {
                                Text(state?.power?.reading ?: "实时电源状态：未知")
                                state?.hint?.let { Text(it) }
                                if (state?.ready == true) {
                                    TextButton(onClick = { model.requestLightPower(key) }) {
                                        Text(state.power?.opposite?.action ?: "确认电源操作")
                                    }
                                } else if (state?.busy != true) {
                                    TextButton(onClick = { model.openLight(key) }) { Text("读取实时状态") }
                                }
                            }
                            V3LightPanel(
                                assets = V3LightAssets(
                                    background = backdrop, lamp = painterResource(R.drawable.v3_pendant),
                                    brightnessThumb = rememberAsyncImagePainter("file:///android_asset/brightness_thumb.svg", imageLoader = loader),
                                    spectrumThumb = rememberAsyncImagePainter("file:///android_asset/spectrum_thumb.svg", imageLoader = loader),
                                ), onBack = { model.clearLight(); openedDevice = null }, onNavigate = navigate,
                                state = V3LightState(roomName = selectedDevice.first, name = selectedDevice.second.name),
                                modifier = Modifier.weight(1f),
                            )
                        }
                        state?.pending?.let { approval ->
                            AlertDialog(
                                onDismissRequest = model::cancelLightPower,
                                title = { Text("确认${approval.desired.action}") },
                                text = { Text(approval.label) },
                                confirmButton = {
                                    TextButton(onClick = { model.confirmLightPower(key, approval) }) {
                                        Text("确认${approval.desired.action}")
                                    }
                                },
                                dismissButton = {
                                    TextButton(onClick = model::cancelLightPower) { Text("取消") }
                                },
                            )
                        }
                    }
                    selectedDevice?.second?.kind == V3HomeDeviceKind.Curtain -> V3CurtainPanel(
                        background = backdrop, onBack = { openedDevice = null }, onNavigate = navigate,
                        state = V3CurtainState(name = selectedDevice.second.name),
                    )
                    else -> V3HomeScreen(
                        uiState = screen.home, toggleThumb = thumb,
                        onSelectRoom = model::selectRoom, onToggleDevice = { _, _ -> },
                        onSelectDestination = navigate,
                        onOpenScenes = { model.clearLight(); openedDevice = null; openedScenes = true },
                        onOpenDevice = { key ->
                            openedDevice = key
                            if (screen.home.home?.rooms?.flatMap { it.devices }?.singleOrNull { it.id == key }
                                    ?.kind == V3HomeDeviceKind.Light
                            ) model.openLight(key)
                        },
                    )
                }
            }
        }
    }
}

